package dev.folia.player.ui.player.lyric.hanabi

import dev.folia.domain.lyrics.hanabi.BurstEvent
import dev.folia.domain.lyrics.hanabi.HanabiBeat
import dev.folia.domain.lyrics.hanabi.BurstKind
import dev.folia.domain.lyrics.hanabi.BurstSpec
import dev.folia.domain.lyrics.hanabi.HanabiCatalog
import dev.folia.domain.lyrics.hanabi.HanabiColor
import dev.folia.domain.lyrics.hanabi.HanabiQuality
import dev.folia.domain.lyrics.hanabi.HanabiRenderQuality
import dev.folia.domain.lyrics.hanabi.HanabiEase
import dev.folia.domain.lyrics.hanabi.HanabiLine
import dev.folia.domain.lyrics.hanabi.HanabiLayoutProfile
import dev.folia.domain.lyrics.hanabi.HanabiPalette
import dev.folia.domain.lyrics.hanabi.HanabiProfile
import dev.folia.domain.lyrics.hanabi.ParagraphMood
import dev.folia.domain.lyrics.hanabi.HanabiProgram
import dev.folia.domain.lyrics.hanabi.HanabiProgramCompiler
import dev.folia.domain.lyrics.hanabi.HanabiRandom
import dev.folia.domain.lyrics.hanabi.HanabiTextLayout
import dev.folia.domain.lyrics.hanabi.HanabiTimeline
import dev.folia.domain.lyrics.hanabi.HanabiTransitions
import dev.folia.domain.lyrics.hanabi.HanabiTuning
import android.opengl.GLES20
import dev.folia.domain.lyrics.hanabi.LaunchEvent
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** 单元里的一个镜头（预设已经套进 profile）。 */
class HanabiSceneShot(
    val id: String,
    val profile: HanabiProfile,
    val startTime: Double,
    val endTime: Double,
    val isBridge: Boolean,
    /** 镜头的文字（切片拼成的一行）；间奏为 null。 */
    val line: HanabiLine?,
)

/**
 * 一个场景单元（一个段落）：世界整体上升，每个镜头在世界里各自的高度上组装
 * 烟花（主烟花、被唱到的烟花、升空尾迹）、装饰件、字底色块与字。
 *
 * 层级（对应上游 `scene.ts` 的容器树）：
 *   scene：镜头内运镜（stage）→ 环境层 back → 世界旋转（spin）→ 世界上升（world）
 *   → 每个镜头反向转回自己的角度（holder）→ 烟花 → 装饰 back → 字底色块 → 字 → 装饰 front
 *   → 环境层 front
 * 场景视图（转场的透明度 / 缩放 / 位移）由调用方套在 [draw] 之外，与运镜互不覆盖。
 *
 * 全部由构建参数与时间决定；排版与事件在后台线程先算好，字形栅格到出画面时才做。
 */
class HanabiScene private constructor(
    val width: Double,
    val height: Double,
    val timeline: HanabiTimeline.Timeline,
    private val shots: List<BuiltShot>,
    private val ambient: HanabiAmbient?,
    private val unitCollage: HanabiUnitCollage?,
    private val graphicsEnabled: Boolean,
    /** tuning.glow（0..2）：烟花层的辉光强度，0 = 不挂。 */
    private val glowAmount: Double,
    /** tuning.sparkAmount（0..2）：烟花粒子数量倍率，对齐上游 `fireworks.ts` 的 `options.amount`。 */
    private val sparkAmount: Double,
    /** 拼贴纹理的像素密度（上游 createCollageTextureCache 的 resolution）。 */
    private val collageScale: Double = 2.0,
    /** 画质档（上游 tuning.renderQuality）：只影响烟花辉光的分辨率/级数与环境粒子数量。 */
    private val renderQuality: HanabiRenderQuality = HanabiRenderQuality.FULL,
) {

    /** 烟花辉光的画质参数（上游 hanabiTuning.ts 的 resolveHanabiGlowQuality）：满画质跟渲染分辨率。 */
    private val glowQuality = HanabiQuality.resolveGlowQuality(width, height, 1.0, renderQuality)

    private class BuiltShot(
        val shot: HanabiSceneShot,
        val timing: HanabiTimeline.ShotTiming,
        val palette: HanabiPalette,
        val text: HanabiText?,
        val ornaments: List<HanabiOrnament>,
        val bursts: List<BurstEvent>,
        val launches: List<LaunchEvent>,
        val bounds: HanabiTextLayout.Bounds,
        val lifeStart: Double,
        val lifeEnd: Double,
        /** 拼贴计划（纯数据，构建期算好）；显示件在第一次画到时才建。 */
        val collagePlan: HanabiCollage.Plan?,
    ) {
        var fireworks: HanabiFireworks? = null
        var collage: HanabiCollageView? = null
    }

    /** 提前备好字形（GL 线程）：只备马上要出场的镜头，一次一行，返回是否真的做了事。 */
    /**
     * 提前备好字形（GL 线程）：只备马上要出场的镜头，一次一行，返回是否真的做了事。
     *
     * 已经走远的行把纹理还掉——一行一张纹理，不回收的话整段几十行会一直占着显存。
     * 回头跳播时 [HanabiText.release] 之后还能重新 [HanabiText.prepare]，不会画不出字。
     */
    fun prepare(time: Double): Boolean {
        for (item in shots) {
            val text = item.text ?: continue
            if (time > item.lifeEnd + RELEASE_AFTER || time < item.lifeStart - RELEASE_BEFORE) {
                text.release()
                continue
            }
            if (time > item.lifeEnd || time < item.lifeStart - PREPARE_AHEAD) continue
            if (text.prepare()) return true
        }
        return false
    }

    /**
     * 画一帧。
     *
     * @param offset 镜头运镜（画面中心为原点的推近 / 摆动 / 震动）。
     * @param frame 段落转场（透明度 / 缩放 / 纵向位移 / 旋转），套在整个单元外面。
     */
    fun draw(
        time: Double,
        batch: HanabiBatch,
        textures: IntArray,
        atlas: Int,
        frame: HanabiTransitions.Frame,
        offset: HanabiTimeline.CameraOffset,
    ) {
        val stage = stageAt(time, frame, offset)
        val alpha = frame.alpha.coerceIn(0.0, 1.0).toFloat()
        if (alpha <= 0.002) return
        batch.alpha = alpha

        try {
            val collageTextures = collageTexturesOrCreate()
            if (graphicsEnabled) ambient?.drawBack(time, stage.rise, batch, stage.sceneMatrix)
            if (collageTextures != null) {
                unitCollage?.drawBack(time, stage.rise, batch, stage.sceneMatrix, collageTextures)
            }

            // 烟花层：上游每个镜头的烟花层各挂一个 bloom（mg/glow.ts），滤镜跟着该镜头烟花层的
            // 包围盒走、各自独立提取 / 降采样 / 合成。这里按镜头分别跑一遍离屏辉光链（与上游每镜头
            // filter 同构，不同镜头的烟花不会互相串光），画质档决定离屏分辨率与降采样级数；
            // 层序仍是烟花在所有字与装饰件之下。
            val glowLayer = if (graphicsEnabled && glowAmount > 0.01) glowOrCreate() else null
            var sceneFbo = 0
            if (glowLayer != null) {
                val bound = IntArray(1)
                GLES20.glGetIntegerv(GLES20.GL_FRAMEBUFFER_BINDING, bound, 0)
                sceneFbo = bound[0]
            }
            for (item in shots) {
                val visible = time >= item.lifeStart && time <= item.lifeEnd
                if (!visible) continue
                if (item.fireworks == null) {
                    item.fireworks = HanabiFireworks(
                        textures, min(width, height), item.palette,
                        // 上游 `fireworks.ts` 用 `Math.max(0, tuning.sparkAmount)`；之前写死 1.0，
                        // 「烟花数量」这一档调参等于没接上。
                        amount = sparkAmount, maxParticles = SHOT_PARTICLES,
                    )
                }
                val hasFireworks = item.bursts.isNotEmpty() || item.launches.isNotEmpty()
                if (glowLayer != null && hasFireworks) {
                    batch.flushNow()
                    glowLayer.ensureSize(width.toInt(), height.toInt(), glowQuality.scale)
                    glowLayer.begin()
                    item.fireworks?.draw(time, item.bursts, item.launches, batch, stage.shot(item))
                    batch.flushNow()
                    val glowTexture = glowLayer.end(GLOW_THRESHOLD, GLOW_KNEE)
                    // 走 combine（原图 + 辉光 + 峰值压缩 + 预乘叠回），与上游 `mg/glow.ts` 挂 filter 的
                    // 结果等价：烟花层的原图与光晕在**同一次**合成里处理，超过 1 的亮部按最大通道整体缩回，
                    // 只让一小部分转白。降档时辉光层画小了，这里按场景帧缓冲的尺寸铺满回去。
                    glowLayer.composite(
                        glowTexture,
                        strength = GLOW_STRENGTH * glowAmount,
                        tint = GLOW_TINT,
                        frameBuffer = sceneFbo,
                        opaqueSource = true,
                        destWidth = width.toInt(),
                        destHeight = height.toInt(),
                    )
                    batch.blend(false)
                } else {
                    item.fireworks?.draw(time, item.bursts, item.launches, batch, stage.shot(item))
                }
            }

            for (item in shots) {
                val visible = time >= item.lifeStart && time <= item.lifeEnd
                if (!visible) continue
                drawShot(item, time, batch, textures, atlas, stage.shot(item), collageTextures)
            }

            if (graphicsEnabled) ambient?.drawFront(time, stage.rise, batch, stage.sceneMatrix)
            if (collageTextures != null) {
                unitCollage?.drawFront(time, stage.rise, batch, stage.sceneMatrix, collageTextures)
            }
        } finally {
            batch.alpha = 1f
        }
    }

    /** 烟花层的辉光（GL 线程懒建；整段复用同一套目标，但每个镜头各跑一遍独立辉光链）。 */
    private fun glowOrCreate(): HanabiBloom {
        glow?.let { return it }
        val created = HanabiBloom(HanabiQuality.glowLevels(glowQuality.levelDrop))
        glow = created
        return created
    }

    /** 拼贴纹理与字一样要在 GL 线程建：第一次画到时才建，之后整段共用一份。 */
    private fun collageTexturesOrCreate(): HanabiCollageTextures? {
        if (!graphicsEnabled) return null
        collageTextures?.let { return it }
        val created = HanabiCollageTextures(collageTypeface, collageScale)
        collageTextures = created
        return created
    }

    /**
     * 一帧里所有镜头共用的外层变换。
     *
     * 绘制（[draw]）与诊断（[probe]）都从这里取，绝不各算一套——之前 probe 走的是
     * 「区域中心 + 世界高度 + 上升」的简化路径，跳过了运镜与自转，于是测试全绿、
     * 真机上却整块错位：两边算的根本不是同一个矩阵。
     */
    private inner class FrameStage(
        val cx: Double,
        val cy: Double,
        val rise: Double,
        /** 运镜 + 段落转场。环境星点用它：它们不跟着世界上升与自转。 */
        val sceneMatrix: HanabiMatrix,
        /** 容器坐标 → 屏幕坐标：上升 → 世界自转 → 运镜 → 段落转场。 */
        val world: HanabiMatrix,
    ) {
        /** 某个镜头的容器坐标 → 屏幕坐标。 */
        fun shot(item: BuiltShot): HanabiMatrix {
            val region = item.shot.profile.region
            val pivotY = cy + item.timing.worldY
            // 上游 holder 的 pivot 与 position 同为 (w/2, h/2 + worldY)，平移相消，只剩绕该点的反向自转。
            val holder = HanabiMatrix.about(cx, pivotY, 1.0, -item.timing.spin, cx, pivotY)
            return HanabiMatrix
                .translate(region.cx * width, region.cy * height + item.timing.worldY)
                .then(holder)
                .then(world)
        }
    }

    private fun stageAt(
        time: Double,
        frame: HanabiTransitions.Frame,
        offset: HanabiTimeline.CameraOffset,
    ): FrameStage {
        val cx = width / 2
        val cy = height / 2
        // 段落转场：绕画面中心缩放 / 旋转，再纵向平移。
        val layer = HanabiMatrix.about(cx, cy, frame.scale, frame.rotation, cx, cy + frame.y * height)
        // 运镜：绕画面中心推近 / 摆动 / 震动。
        val camera = HanabiMatrix.about(cx, cy, offset.scale, offset.rotation, cx + offset.dx, cy + offset.dy)
        val sceneMatrix = camera.then(layer)
        val rise = timeline.rise(time)
        // 世界：先上升，再绕画面中心自转，最后套运镜与转场。
        val spinMatrix = HanabiMatrix.about(cx, cy, 1.0, timeline.spin(time), cx, cy)
        val world = HanabiMatrix.translate(0.0, rise).then(spinMatrix).then(sceneMatrix)
        return FrameStage(cx, cy, rise, sceneMatrix, world)
    }

    private fun drawShot(
        item: BuiltShot,
        time: Double,
        batch: HanabiBatch,
        textures: IntArray,
        atlas: Int,
        matrix: HanabiMatrix,
        collageTextures: HanabiCollageTextures?,
    ) {
        // 装饰件（印章里的字）用全局图集；歌词行走自己的行纹理，两者互不影响。
        val glyphs = currentGlyphs ?: return
        val painter = HanabiPainter(batch, matrix, atlas, glyphs, textures)
        batch.blend(false)
        for (ornament in item.ornaments) {
            if (ornament.layer.key != "back") continue
            batch.blend(false)
            ornament.draw(time, painter)
        }
        // 拼贴 back：装饰带、重复字、纸片、窗口、后层贴纸（在字底色块后面）。
        val collage = collageViewOf(item, collageTextures)
        collage?.drawBack(time, batch, matrix)
        batch.blend(false)
        item.text?.draw(time, batch, matrix)
        for (ornament in item.ornaments) {
            if (ornament.layer.key != "front") continue
            batch.blend(false)
            ornament.draw(time, painter)
        }
        // 拼贴 front：贴纸、胶带、标签、图标贴纸（在字前面，但都摆在字组外面）。
        collage?.drawFront(time, batch, matrix)
        batch.blend(false)
    }

    /** 一个镜头的拼贴显示件：第一次画到时建（纹理在 GL 线程）。 */
    private fun collageViewOf(item: BuiltShot, textures: HanabiCollageTextures?): HanabiCollageView? {
        val plan = item.collagePlan ?: return null
        if (textures == null) return null
        item.collage?.let { return it }
        val created = HanabiCollageView(plan, textures)
        item.collage = created
        return created
    }

    private var currentGlyphs: HanabiGlyphs? = null

    /** 拼贴纹理缓存与它用的字体：GL 线程懒建，整段共用一份。 */
    private var collageTextures: HanabiCollageTextures? = null
    private var collageTypeface: android.graphics.Typeface? = null
    private var collageBoundTypeface: android.graphics.Typeface? = null

    /** 烟花层的辉光（上游 `mg/glow.ts`：热芯 + 宽光晕）。 */
    private var glow: HanabiBloom? = null

    fun setGlyphs(glyphs: HanabiGlyphs) {
        currentGlyphs = glyphs
    }

    /**
     * 绑定字体：每行歌词的字形纹理由字体决定（GL 线程）。
     *
     * 传字体而不是图集，是因为文字行不再共用图集——一行一张私有纹理，
     * 行与行之间不会互相挤占、也不会因为别的行重建图集而失效。
     */
    fun bindTypeface(typeface: android.graphics.Typeface) {
        // 拼贴里的圆体以固定圆体族为主、主题字体为回落（上游 createCollageTextureCache 的 fallbackFont）。
        if (collageBoundTypeface !== typeface) {
            collageBoundTypeface = typeface
            collageTypeface = typeface
            collageTextures?.release()
            collageTextures = null
        }
        for (item in shots) item.text?.bindTypeface(typeface)
    }

    /** 整段不再需要：释放每行的字形纹理与拼贴纹理（GL 线程）。 */
    fun release() {
        for (item in shots) item.text?.release()
        collageTextures?.release()
        collageTextures = null
        glow?.release()
        glow = null
        for (item in shots) item.collage = null
        currentGlyphs = null
    }

    /**
     * 一个镜头在某一时刻的可见性摘要。诊断与单元测试共用，不参与绘制。
     *
     * 回答的是「这一刻到底有没有东西该出现在屏幕上、出现在哪里」：只有背景而没有歌词时，
     * 用它可以把「镜头不在场」「字全透明」「字落在屏幕外」三种情况分开——
     * 这三种在真机上看起来完全一样，但修法毫不相干。
     */
    class ShotProbe(
        val shotId: String,
        /** 这个镜头的存活区间是否覆盖该时刻。 */
        val live: Boolean,
        /** 已入场且不透明的字数。 */
        val visibleGlyphs: Int,
        /** 其中落点在屏幕内的字数。 */
        val onScreenGlyphs: Int,
        val totalGlyphs: Int,
        /** 可见字的屏幕坐标包围盒（无可见字时为 null）。 */
        val screenBounds: DoubleArray?,
        /** 此刻在燃烧、且中心落在屏幕内的烟花朵数。 */
        val burstsOnScreen: Int,
        /** 此刻在燃烧的烟花总朵数。 */
        val burstsTotal: Int,
    )

    fun probe(time: Double, frame: HanabiTransitions.Frame = HanabiTransitions.Frame()): List<ShotProbe> {
        val stage = stageAt(time, frame, timeline.camera(time))
        return shots.map { item ->
            val matrix = stage.shot(item)
            val anchors = item.text?.anchors(time).orEmpty()
            var visible = 0
            var onScreen = 0
            var minX = Double.POSITIVE_INFINITY
            var minY = Double.POSITIVE_INFINITY
            var maxX = Double.NEGATIVE_INFINITY
            var maxY = Double.NEGATIVE_INFINITY
            for (a in anchors) {
                if (a.alpha <= 0.002) continue
                visible += 1
                // 与绘制完全同一个矩阵：运镜、世界自转、镜头自转、段落转场全都算进去。
                val x = matrix.applyX(a.x, a.y)
                val y = matrix.applyY(a.x, a.y)
                if (x in 0.0..width && y in 0.0..height) onScreen += 1
                minX = min(minX, x)
                minY = min(minY, y)
                maxX = max(maxX, x)
                maxY = max(maxY, y)
            }
            // 烟花：只看此刻真的在燃烧的那几朵，中心落进屏幕才算「看得见」。
            var burstsTotal = 0
            var burstsOnScreen = 0
            for (b in item.bursts) {
                if (time < b.at || time > b.at + b.spec.duration) continue
                burstsTotal += 1
                val bx = matrix.applyX(b.x, b.y)
                val by = matrix.applyY(b.x, b.y)
                if (bx in 0.0..width && by in 0.0..height) burstsOnScreen += 1
            }
            ShotProbe(
                shotId = item.shot.id,
                live = time >= item.lifeStart && time <= item.lifeEnd,
                visibleGlyphs = visible,
                onScreenGlyphs = onScreen,
                totalGlyphs = anchors.size,
                screenBounds = if (visible > 0) doubleArrayOf(minX, minY, maxX, maxY) else null,
                burstsOnScreen = burstsOnScreen,
                burstsTotal = burstsTotal,
            )
        }
    }

    val endOfScene: Double get() = shots.maxOfOrNull { it.lifeEnd } ?: 0.0

    companion object {

        /** 一个镜头烟花精灵池的上限（同时可见的镜头一般不超过两个）。 */
        const val SHOT_PARTICLES = 750

        /** 烟花层辉光的参数（上游 `mg/glow.ts` 的 BASE）：阈值低、光晕宽，才有「热芯」。 */
        const val GLOW_STRENGTH = 1.1
        const val GLOW_THRESHOLD = 0.2
        const val GLOW_KNEE = 0.25
        val GLOW_TINT = floatArrayOf(1f, 0.96f, 0.9f)

        /** 镜头出场前多少秒开始备（画字形图集）。 */
        const val PREPARE_AHEAD = 1.5

        /** 镜头走完之后多久把行纹理还掉；转场里旧段还在画，留一点余量。 */
        const val RELEASE_AFTER = 2.0

        /** 镜头到来之前多久不建纹理（跳播时不要一次性把整段的纹理都建出来）。 */
        const val RELEASE_BEFORE = 3.0

        /** 被唱到的烟花、碎成火花的退场，一个镜头最多放多少朵。 */
        const val MAX_SUNG_BURSTS = 28
        const val MAX_DISSOLVE_BURSTS = 24

        /** 退场碎成火花时，每个字心放的小火花。 */
        val DISSOLVE_SPARK = BurstSpec(
            kind = BurstKind.BOTAN, count = 10, radius = 0.03, duration = 0.65,
            colors = listOf(0, 1, 2), trail = 0.25, twinkle = 0.6,
        )

        /** 间奏的连发里轮换的烟花。 */
        val BRIDGE_KINDS = listOf(
            BurstKind.MINE, BurstKind.SENRIN, BurstKind.KIKU, BurstKind.BOTAN,
            BurstKind.RING, BurstKind.CROSSETTE, BurstKind.WILLOW_RING, BurstKind.STROBE,
        )

        private fun distantRateOf(shots: List<HanabiSceneShot>) =
            shots.sumOf { shot ->
                when (shot.profile.mood) {
                    ParagraphMood.QUIET -> 0.08
                    ParagraphMood.NEUTRAL -> 0.2
                    ParagraphMood.LOUD -> 0.35
                }
            } / max(shots.size, 1)

        /** 整首歌的旋转方向（按程序种子定）：每段从这个方向起转，段落转场也朝它转。 */
        fun spinDirection(programSeed: String): Double =
            if (abs(HanabiRandom.hashSeed("$programSeed:spin-direction")) % 2 == 0) 1.0 else -1.0

        /**
         * 一个段落 → 一个场景。段落里的镜头列表、每行的切片都由编译器给好。
         * 纯 CPU：排版、事件、装饰件全部在这里算完，可以在后台线程调。
         */
        fun build(
            program: HanabiProgram,
            index: Int,
            width: Double,
            height: Double,
            theme: HanabiColor.ThemeColors,
            tuning: HanabiTuning,
            textures: IntArray,
            fontScale: Double,
            opening: HanabiCollage.Opening? = null,
            beatsMs: List<Long> = emptyList(),
            downbeatsMs: List<Long> = emptyList(),
            beatBurstsStrength: Double = 0.0,
            typeface: android.graphics.Typeface? = null,
            density: Float = 2f,
            layout: HanabiLayoutProfile? = null,
            icons: List<String> = emptyList(),
        ): HanabiScene {
            val paragraph = program.paragraphs.getOrNull(index) ?: return empty(width, height)
            val seed = "${program.seed}:${paragraph.id}"
            val lineMap = paragraph.lineIndices.zip(paragraph.lines).toMap()
            val shotData = paragraph.shots.map { shot ->
                HanabiSceneShot(
                    id = shot.id,
                    profile = HanabiProgramCompiler.resolveShotProfile(shot),
                    startTime = shot.startTime,
                    endTime = shot.endTime,
                    isBridge = shot.isBridge,
                    line = if (shot.isBridge) null else HanabiProgramCompiler.shotLine(lineMap, shot.slices),
                )
            }.ifEmpty {
                listOf(
                    HanabiSceneShot(
                        id = paragraph.id,
                        profile = HanabiProgramCompiler.resolveShotProfile(
                            dev.folia.domain.lyrics.hanabi.HanabiShot(
                                id = paragraph.id, kind = "", slices = emptyList(),
                                startTime = paragraph.startTime, endTime = paragraph.endTime,
                                lyricEndTime = paragraph.lyricEndTime, isBridge = true,
                            ),
                        ),
                        startTime = paragraph.startTime,
                        endTime = paragraph.endTime,
                        isBridge = true,
                        line = null,
                    ),
                )
            }
            val beatShells = HanabiBeat.shells(
                beatsMs, downbeatsMs, seed, beatBurstsStrength,
            )
            return build(
                shotData, width, height, seed, program.seed, theme, tuning, textures,
                fontScale, paragraph.startTime, paragraph.endTime, paragraph.transitionOut?.startTime,
                spinDirection(program.seed),
                if (index == 0) opening else null,
                beatShells,
                typeface,
                density,
                layout,
                icons,
            )
        }

        private fun empty(width: Double, height: Double): HanabiScene {
            val timeline = HanabiTimeline.build(emptyList(), HanabiTimeline.Options(0.0, 0.0, height, 1.0, 1.0))
            return HanabiScene(width, height, timeline, emptyList(), null, null, true, 0.0, 1.0)
        }

        @Suppress("LongParameterList")
        fun build(
            sourceShots: List<HanabiSceneShot>,
            width: Double,
            height: Double,
            seed: String,
            programSeed: String,
            theme: HanabiColor.ThemeColors,
            tuning: HanabiTuning,
            textures: IntArray,
            fontScale: Double,
            startTime: Double,
            endTime: Double,
            exitStart: Double?,
            spinDir: Double,
            opening: HanabiCollage.Opening? = null,
            beatShells: List<HanabiBeat.Shell> = emptyList(),
            typeface: android.graphics.Typeface? = null,
            density: Float = 2f,
            layout: HanabiLayoutProfile? = null,
            icons: List<String> = emptyList(),
        ): HanabiScene {
            // 横竖屏布局档位：不显式给时按视口宽高自判（竖屏档恒等上游，横屏档只收宽屏敏感参数）。
            val profile = layout ?: HanabiLayoutProfile.resolve(width.toInt(), height.toInt())
            val shots = if (profile.regionScale == 1.0 && profile.textTiltScale == 1.0) {
                sourceShots
            } else {
                sourceShots.map { shot ->
                    val region = shot.profile.region
                    val text = shot.profile.text
                    HanabiSceneShot(
                        id = shot.id,
                        profile = shot.profile.copy(
                            region = if (profile.regionScale != 1.0) {
                                region.copy(w = region.w * profile.regionScale, h = region.h * profile.regionScale)
                            } else {
                                region
                            },
                            text = if (profile.textTiltScale != 1.0) {
                                text.copy(tilt = text.tilt * profile.textTiltScale)
                            } else {
                                text
                            },
                        ),
                        startTime = shot.startTime,
                        endTime = shot.endTime,
                        isBridge = shot.isBridge,
                        line = shot.line,
                    )
                }
            }
            val unit = min(width, height)
            val graphicsOn = !tuning.textOnly
            val motion = theme.motion.coerceAtLeast(0.0)
            val keywords = if (theme.wordColors.isEmpty()) null else HanabiColor.Keywords(theme.wordColors)

            val paletteCache = HashMap<String, HanabiPalette>()
            fun paletteOf(profile: HanabiProfile): HanabiPalette = paletteCache.getOrPut(profile.palette.key) {
                HanabiColor.resolvePalette(profile.palette, theme, tuning.colorMode)
            }

            val timelineShots = shots.map { shot ->
                val sung = sungRange(shot.line, shot.isBridge)
                HanabiTimeline.TimelineShot(
                    startTime = shot.startTime,
                    endTime = shot.endTime,
                    firstSung = sung[0],
                    lastSungEnd = sung[1],
                    isBridge = shot.isBridge,
                    camera = shot.profile.camera,
                )
            }
            val (spinAngles, spinDrift) = HanabiTimeline.planSpin(
                durations = shots.map { it.endTime - it.startTime },
                amount = if (graphicsOn) max(0.0, tuning.spin) else 0.0,
                direction = spinDir,
                random = HanabiRandom.rng("$programSeed:spin"),
            )
            val timeline = HanabiTimeline.build(
                timelineShots,
                HanabiTimeline.Options(
                    unitStart = startTime,
                    unitEnd = endTime,
                    height = height,
                    riseSpeed = if (graphicsOn) max(0.0, tuning.riseSpeed) else 0.0,
                    motion = motion * max(0.0, tuning.textMotion),
                    exitStart = exitStart,
                    spinAngles = spinAngles,
                    spinDrift = spinDrift,
                    cameraScale = profile.cameraScale,
                ),
            )

            // 随拍烟花归属：每拍只属于它发生时刻所在的镜头（上游 timeline.shotAt）。
            val beatByShot = List(shots.size) { ArrayList<HanabiBeat.Shell>() }
            for (shell in beatShells) {
                if (shell.t < startTime || shell.t > endTime) continue
                val owner = timeline.shotAt(shell.t)
                if (owner in beatByShot.indices) beatByShot[owner].add(shell)
            }

            val lead = shots.firstOrNull()
            val ambient = if (graphicsOn && tuning.ambient > 0 && lead != null) {
                HanabiAmbient(
                    textures = textures,
                    width = width,
                    height = height,
                    seed = "$seed:ambient",
                    palette = paletteOf(lead.profile),
                    startTime = startTime,
                    endTime = endTime,
                    densityIn = min(2.0, tuning.ambient) * HanabiQuality.ambientScale(tuning.renderQuality),
                    distantBursts = distantRateOf(shots),
                    unit = unit,
                )
            } else {
                null
            }

            var previousRecipe: HanabiCollage.Recipe? = null
            val built = shots.mapIndexed { index, shot ->
                val timing = timeline.shots[index]
                val palette = paletteOf(shot.profile)
                val region = shot.profile.region
                val text = if (shot.line != null && !shot.isBridge) {
                    HanabiText(
                        width = width,
                        height = height,
                        regionWidth = region.w * width,
                        regionHeight = region.h * height,
                        spec = shot.profile.text.copy(heroSize = shot.profile.text.heroSize),
                        palette = palette,
                        line = shot.line,
                        seed = "$seed:${shot.id}:text",
                        enterAt = timing.enterAt,
                        exitAt = timing.exitAt,
                        exitDuration = timing.exitDuration,
                        motion = max(0.0, tuning.textMotion),
                        blockOpacity = min(1.0, max(0.0, tuning.blockOpacity)),
                        keyword = keywords,
                        fontScale = fontScale,
                        typeface = typeface,
                    )
                } else {
                    null
                }
                val bounds = text?.bounds ?: HanabiTextLayout.Bounds(
                    x = -region.w * width / 2, y = -region.h * height / 2,
                    width = region.w * width, height = region.h * height,
                )
                val mains = ArrayList<BurstEvent>()
                val collageLaunches = ArrayList<LaunchEvent>()
                val events = if (graphicsOn) {
                    planShotEvents(
                        shot = shot, index = index, timing = timing, palette = palette, text = text,
                        region = region, seed = seed, width = width, height = height, unit = unit,
                        tuning = tuning, timeline = timeline, beatShells = beatByShot[index],
                        mains = mains, collageLaunches = collageLaunches,
                    )
                } else {
                    emptyList<BurstEvent>() to emptyList<LaunchEvent>()
                }
                val (bursts, launches) = events
                val launchesForCollage = collageLaunches.toList()
                val ornaments = if (graphicsOn && tuning.ornamentAmount > 0) {
                    shot.profile.ornaments.mapIndexed { k, spec ->
                        HanabiOrnamentFactory.create(
                            spec = spec,
                            width = width,
                            height = height,
                            seed = "$seed:${shot.id}:ornament$k",
                            palette = palette,
                            bounds = bounds,
                            anchorsAt = { time -> text?.anchors(time) ?: emptyAnchors },
                            enterAt = timing.enterAt,
                            exitAt = timing.exitAt,
                            exitDuration = timing.exitDuration,
                            amount = min(2.0, tuning.ornamentAmount),
                            textures = textures,
                        )
                    }
                } else {
                    emptyList()
                }
                val burstEnd = bursts.maxOfOrNull { it.at + it.spec.duration } ?: Double.NEGATIVE_INFINITY
                val launchEnd = launches.maxOfOrNull { it.at + it.duration + 0.7 } ?: Double.NEGATIVE_INFINITY
                // 拼贴计划：纯数据，构建期一次算好（显示件与纹理到画的时候才建）。
                val collagePlan = if (graphicsOn && tuning.collage > 0) {
                    HanabiCollage.plan(
                        HanabiCollage.Input(
                            seed = "$seed:${shot.id}",
                            family = shot.profile.family,
                            isBridge = shot.isBridge,
                            block = shot.profile.text.block,
                            shotNumber = index,
                            bounds = bounds,
                            screen = HanabiTextLayout.Bounds(-region.cx * width, -region.cy * height, width, height),
                            screenAt = { t ->
                                val rise = timeline.rise(t)
                                HanabiTextLayout.Bounds(
                                    -region.cx * width,
                                    -(region.cy * height + timing.worldY + rise),
                                    width, height,
                                )
                            },
                            unit = unit,
                            palette = palette,
                            enterAt = timing.enterAt,
                            exitAt = timing.exitAt,
                            exitDuration = timing.exitDuration,
                            start = shot.startTime,
                            end = shot.endTime,
                            keyword = HanabiCollage.pickKeyword(shot.line),
                            motifs = listOf("HANABI", "花火"),
                            bursts = mains,
                            launches = launchesForCollage,
                            amount = min(2.0, tuning.collage),
                            previous = previousRecipe,
                            opening = if (index == 0 && shot.isBridge) opening else null,
                            icons = icons,
                        ),
                    )
                } else {
                    null
                }
                previousRecipe = collagePlan?.recipe ?: previousRecipe
                BuiltShot(
                    shot = shot,
                    timing = timing,
                    palette = palette,
                    text = text,
                    ornaments = ornaments,
                    bursts = bursts,
                    launches = launches,
                    bounds = bounds,
                    lifeStart = min(timing.launchAt, timing.enterAt) - 0.25,
                    lifeEnd = maxOf(
                        timing.exitAt + timing.exitDuration + 0.3,
                        burstEnd + 0.05,
                        launchEnd,
                        (collagePlan?.end ?: Double.NEGATIVE_INFINITY) + 0.05,
                    ),
                    collagePlan = collagePlan,
                )
            }

            // 整单元一份的拼贴层：网点底纹 + 左缘竖排胶片。
            val unitCollage = if (graphicsOn && tuning.collage > 0 && lead != null) {
                HanabiUnitCollage(
                    width = width,
                    height = height,
                    seed = seed,
                    paper = paletteOf(lead.profile).paper,
                    amount = min(2.0, tuning.collage),
                    startTime = startTime,
                )
            } else {
                null
            }

            return HanabiScene(
                width, height, timeline, built, ambient, unitCollage, graphicsOn,
                glowAmount = min(2.0, tuning.glow),
                sparkAmount = min(2.0, max(0.0, tuning.sparkAmount)),
                collageScale = min(2.0, max(1.0, density.toDouble())),
                renderQuality = tuning.renderQuality,
            )
        }

        private val emptyAnchors: List<HanabiText.Anchor> = emptyList()

        /** 一行里第一个字被唱到 / 最后一个字唱完的时刻；间奏为 null。 */
        private fun sungRange(line: HanabiLine?, isBridge: Boolean): Array<Double?> {
            if (isBridge || line == null) return arrayOf(null, null)
            val words = line.words.filter { it.text.trim().isNotEmpty() }
            if (words.isEmpty()) return arrayOf(line.start, line.renderEnd)
            return arrayOf(words.first().start, words.maxOf { it.end })
        }

        /** 从一串里等距取不超过 max 个。 */
        private fun <T> thin(items: List<T>, max: Int): List<T> {
            if (items.size <= max) return items
            val step = items.size.toDouble() / max
            return (0 until max).map { items[(it * step).toInt()] }
        }

        /**
         * 一个镜头的烟花：主烟花（文字入场时开，burstAt 决定位置，带升空尾迹）、
         * 被唱到的字各放一朵小花、碎成火花的退场；间奏镜头是一串スターマイン / 千輪。
         */
        @Suppress("LongParameterList", "CyclomaticComplexMethod")
        private fun planShotEvents(
            shot: HanabiSceneShot,
            index: Int,
            timing: HanabiTimeline.ShotTiming,
            palette: HanabiPalette,
            text: HanabiText?,
            region: dev.folia.domain.lyrics.hanabi.HanabiRegion,
            seed: String,
            width: Double,
            height: Double,
            unit: Double,
            tuning: HanabiTuning,
            timeline: HanabiTimeline.Timeline,
            beatShells: List<HanabiBeat.Shell>,
            mains: MutableList<BurstEvent>,
            collageLaunches: MutableList<LaunchEvent>,
        ): Pair<List<BurstEvent>, List<LaunchEvent>> {
            val profile = shot.profile
            val random = HanabiRandom.rng("$seed:${shot.id}:$index:events")
            val bursts = ArrayList<BurstEvent>()
            val launches = ArrayList<LaunchEvent>()
            fun locate(sx: Double, sy: Double, time: Double): DoubleArray {
                val rise = timeline.rise(time)
                return doubleArrayOf(
                    sx - region.cx * width,
                    sy - (region.cy * height + timing.worldY + rise),
                )
            }
            val launchColor = palette.glow
            val withLaunch = profile.launch && tuning.launches

            /** 从画面底边升到 (x, y)（镜头坐标），到达时刻 = arrive。 */
            fun launchTo(x: Double, y: Double, arrive: Double, key: String) {
                val at = arrive - HanabiTimeline.LAUNCH_DURATION
                val bottom = locate(0.0, height * 1.03, at)[1]
                val event = LaunchEvent(
                    fromX = x + (random() - 0.5) * width * 0.08,
                    fromY = max(bottom, y + height * 0.2),
                    toX = x,
                    toY = y,
                    at = at,
                    duration = HanabiTimeline.LAUNCH_DURATION,
                    color = launchColor,
                    seed = "$seed:${shot.id}:$key:launch",
                )
                launches += event
                collageLaunches += event
            }

            class Shape(val squash: Double, val rotation: Double)

            fun shape(spec: BurstSpec): Shape = if (spec.kind == BurstKind.RING || spec.kind == BurstKind.WILLOW_RING ||
                spec.kind == BurstKind.HEART || spec.kind == BurstKind.STAR
            ) {
                Shape(
                    squash = if (spec.kind == BurstKind.RING) 0.4 + random() * 0.5 else 1.0,
                    rotation = (random() - 0.5) * 0.6,
                )
            } else {
                Shape(1.0, 0.0)
            }

            /**
             * 随拍开花：把落在本镜头时间窗里的拍，按画面比例换算进镜头容器坐标。
             * 小节第一拍照样从画面底边升空、正好在拍上开花。
             */
            fun appendBeat() {
                if (beatShells.isEmpty()) return
                for (shell in beatShells) {
                    val p = locate(shell.sx * width, shell.sy * height, shell.t)
                    bursts += BurstEvent(
                        x = p[0], y = p[1], at = shell.t, spec = shell.spec, seed = shell.seed, scale = 1.0,
                    )
                    if (shell.launch && tuning.launches) {
                        val at = shell.t - HanabiTimeline.LAUNCH_DURATION
                        val bottom = locate(shell.sx * width, height * 1.03, at)
                        launches += LaunchEvent(
                            fromX = p[0],
                            fromY = max(bottom[1], p[1] + height * 0.2),
                            toX = p[0],
                            toY = p[1],
                            at = at,
                            duration = HanabiTimeline.LAUNCH_DURATION,
                            color = palette.glow,
                            seed = "${shell.seed}:launch",
                        )
                    }
                }
                bursts.sortBy { it.at }
            }


            if (shot.isBridge) {
                // 间奏：スターマイン / 千輪 连发，沿画面随机高处开，每朵都有尾迹。
                val from = timing.start + 0.15
                val to = timing.end - 0.3
                val duration = max(0.0, to - from)
                val count = max(1, min(10, (duration / 0.75).roundToInt()))
                val kinds = ArrayList<BurstKind>()
                profile.burst?.let { kinds += it.kind }
                kinds += BRIDGE_KINDS
                for (k in 0 until count) {
                    val at = from + (if (count == 1) 0.0 else (k.toDouble() / (count - 1)) * duration * 0.85) + random() * 0.12
                    val kind = kinds[(random() * kinds.size).toInt().coerceIn(0, kinds.size - 1)]
                    val spec = HanabiCatalog.burstPreset(kind, listOf(k % 5, (k + 1) % 5, (k + 2) % 5))
                    if (kind == BurstKind.MINE) {
                        val p = locate(width * (0.2 + random() * 0.6), height * 0.94, at)
                        bursts += BurstEvent(
                            x = p[0], y = p[1], at = at, spec = spec,
                            seed = "$seed:${shot.id}:b$k", scale = 0.8 + random() * 0.3,
                        )
                        continue
                    }
                    val p = locate(width * (0.15 + random() * 0.7), height * (0.14 + random() * 0.34), at)
                    val s = shape(spec)
                    bursts += BurstEvent(
                        x = p[0], y = p[1], at = at, spec = spec,
                        seed = "$seed:${shot.id}:b$k", scale = 0.55 + random() * 0.4,
                        squash = s.squash, rotation = s.rotation,
                    )
                    if (tuning.launches) launchTo(p[0], p[1], at, "b$k")
                }
                mains += bursts
                appendBeat()
                return bursts to launches
            }

            val bounds = text?.bounds ?: HanabiTextLayout.Bounds(
                x = -region.w * width / 2, y = -region.h * height / 2,
                width = region.w * width, height = region.h * height,
            )
            val centerX = bounds.x + bounds.width / 2
            val centerY = bounds.y + bounds.height / 2

            // 主烟花。
            val main = profile.burst
            if (main != null) {
                val radius = main.radius * unit
                val at = timing.enterAt
                val key = "$seed:${shot.id}:main"
                val minY = height * 0.12 - region.cy * height
                val maxX = width * 0.42
                val points = ArrayList<DoubleArray>()
                if (main.kind == BurstKind.MINE) {
                    // スターマイン 从画面底边往上喷。
                    val xs = if (profile.burstAt.key == "sides") listOf(0.25, 0.75) else listOf(0.3 + random() * 0.4)
                    xs.forEachIndexed { k, x ->
                        points += doubleArrayOf(x * width - region.cx * width, height * 0.94 - region.cy * height, at + k * 0.15)
                    }
                } else if (profile.burstAt.key == "behind") {
                    points += doubleArrayOf(centerX + (random() - 0.5) * bounds.width * 0.15, centerY - radius * 0.15, at)
                } else if (profile.burstAt.key == "above") {
                    points += doubleArrayOf(centerX + (random() - 0.5) * bounds.width * 0.3, max(minY, bounds.y - radius * 0.45), at)
                } else if (profile.burstAt.key == "sides") {
                    val dx = min(maxX, bounds.width / 2 + radius * 0.35)
                    points += doubleArrayOf(centerX - dx, max(minY, centerY - radius * 0.3), at)
                    points += doubleArrayOf(centerX + dx, max(minY, centerY - radius * 0.3), at + 0.15)
                } else {
                    // sky：画面上方随机的高处（按镜头定格时的画面换算）。
                    val settled = timing.enterAt + 0.6
                    val p = locate(width * (0.2 + random() * 0.6), height * (0.12 + random() * 0.22), settled)
                    points += doubleArrayOf(p[0], p[1], at)
                }
                points.forEachIndexed { k, point ->
                    val x = max(-region.cx * width + width * 0.06, min(width * (1 - region.cx) - width * 0.06, point[0]))
                    val s = shape(main)
                    val mainEvent = BurstEvent(
                        x = x, y = point[1], at = point[2], spec = main,
                        seed = "$key$k", scale = 1.0, squash = s.squash, rotation = s.rotation,
                    )
                    bursts += mainEvent
                    mains += mainEvent
                    if (withLaunch && main.kind != BurstKind.MINE) launchTo(x, point[1], point[2], "main$k")
                }
            }

            if (text != null) {
                val glyphsAtEnter = text.anchors(timing.enterAt)
                val glyphs = glyphsAtEnter.mapIndexed { k, anchor -> k to anchor }.filter { !it.second.blank }
                // 被唱到的字各放一朵小花。
                val sung = profile.sungBurst
                if (sung != null) {
                    val candidates = glyphs.filter { it.second.sungAt >= timing.enterAt && it.second.sungAt < timing.exitAt }
                    thin(candidates, MAX_SUNG_BURSTS).forEachIndexed { n, pair ->
                        val (k, anchor) = pair
                        val now = text.anchors(anchor.sungAt).getOrNull(k) ?: anchor
                        val colors = if (sung.colors.isNotEmpty()) sung.colors.indices.map { j -> sung.colors[(j + n) % sung.colors.size] } else listOf(n)
                        bursts += BurstEvent(
                            x = now.x,
                            y = now.y - now.size * 0.1,
                            at = anchor.sungAt,
                            spec = sung.copy(colors = colors),
                            seed = "$seed:${shot.id}:sung$k",
                            scale = max(0.6, min(1.6, now.size / (unit * 0.1))),
                        )
                    }
                }
                // 碎成火花的退场：每个字心放一朵小火花。
                if (profile.text.exit.key == "dissolve") {
                    val chosen = thin(glyphs, MAX_DISSOLVE_BURSTS)
                    val step = min(0.05, (timing.exitDuration * 0.6) / max(chosen.size, 1))
                    chosen.forEachIndexed { n, pair ->
                        val (k, _) = pair
                        val at = timing.exitAt + n * step
                        val now = text.anchors(at).getOrNull(k) ?: return@forEachIndexed
                        bursts += BurstEvent(
                            x = now.x, y = now.y, at = at, spec = DISSOLVE_SPARK,
                            seed = "$seed:${shot.id}:dissolve$k", scale = 1.0,
                        )
                    }
                }
            }

            appendBeat()
            bursts.sortBy { it.at }
            return bursts to launches
        }
    }
}
