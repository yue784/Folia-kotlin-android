package dev.folia.player.ui.player.lyric.lumiere

import dev.folia.domain.lyrics.lumiere.LightDrive
import dev.folia.domain.lyrics.lumiere.LightRig
import dev.folia.domain.lyrics.lumiere.LumiereCatalog
import dev.folia.domain.lyrics.lumiere.LumiereLayoutShot
import dev.folia.domain.lyrics.lumiere.LumierePalette
import dev.folia.domain.lyrics.lumiere.LumiereParagraph
import dev.folia.domain.lyrics.lumiere.LumiereProfile
import dev.folia.domain.lyrics.lumiere.LumiereRng
import dev.folia.domain.lyrics.lumiere.LumiereSceneTuning
import dev.folia.domain.lyrics.lumiere.LumiereSection
import dev.folia.domain.lyrics.lumiere.LumiereShot
import dev.folia.domain.lyrics.lumiere.LumiereTextMeasurer
import dev.folia.domain.lyrics.lumiere.LumiereTransform
import dev.folia.domain.lyrics.lumiere.LumiereBurstTrigger
import dev.folia.domain.lyrics.lumiere.IconAvoidRegion
import dev.folia.domain.lyrics.lumiere.buildShotIconArts
import dev.folia.domain.lyrics.lumiere.ResolvedBeam
import dev.folia.domain.lyrics.lumiere.Rgb
import dev.folia.domain.model.WordColor
import dev.folia.domain.lyrics.lumiere.blendLumiereRig
import dev.folia.domain.lyrics.lumiere.burstLightBoost
import dev.folia.domain.lyrics.lumiere.capBurstBoost
import dev.folia.domain.lyrics.lumiere.createLumiereCamera
import dev.folia.domain.lyrics.lumiere.lumiereClamp01
import dev.folia.domain.lyrics.lumiere.lumiereSmooth
import dev.folia.domain.lyrics.lumiere.lumiereTypographyOfLine
import dev.folia.domain.lyrics.lumiere.mixRgb
import dev.folia.domain.lyrics.lumiere.planLumiereBursts
import dev.folia.domain.lyrics.lumiere.resolveBeams
import dev.folia.domain.lyrics.lumiere.resolveLumiereLeadShot
import dev.folia.gl.GlFlexBatch
import dev.folia.gl.GlTextAtlas
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * 一个场景单元（一个段落里的连续镜头）的画面。移植自上游 `lumiere/scene.ts`。
 *
 * 七层叠放：
 *   图形组（bloom）：光场 → 背景分词碎片 → 星空 → 线稿 → 浮尘
 *   素材插入层（空）
 *   文字组（bloom）：十字爆闪 → 窗口里的几行字
 *   前景：散景
 *
 * 这里只负责「画到当前绑定的帧缓冲」；两组 bloom 与合成由 [LumiereView] 管。
 */
class LumiereSceneGl(
    val paragraph: LumiereParagraph,
    private val widthPx: Int,
    private val heightPx: Int,
    private val sprites: LumiereSprites,
    private val atlas: GlTextAtlas,
    private val raster: LumiereGlyphRaster,
    private val measurer: LumiereTextMeasurer,
    private val seed: String,
    private val tuning: LumiereSceneTuning,
    private val palette: LumierePalette,
    /** 这一段的画面（上游 `paragraph.opening`：第一段或与上一段间隔够久才播星空点亮开场）。 */
    private val opening: Boolean,
    private val sections: List<LumiereSection>? = null,
    private val animationIntensity: String? = null,
    private val wordColors: List<WordColor> = emptyList(),
    private val themeIcons: List<String> = emptyList(),
    /** 背景歌词碎片专用的图集与栅格器：不与窗口字形争用同一张图集。 */
    private val echoAtlas: GlTextAtlas = atlas,
    private val echoRaster: LumiereGlyphRaster = raster,
    /** 当前画布像素 / 逻辑像素（与上游 renderResolution 同口径），用于限制背景空心字的栅格倍率。 */
    private val renderRatio: Double = 1.0,
) {

    /** 一帧计算出来的共享状态。 */
    class Frame(
        val time: Double,
        val local: Double,
        /** 入场淡入 × 熄灯收光（上游 `scene.ts` 的 `enter * exit`）。 */
        val intensity: Double,
        /** 熄灯（lights-out）转场窗口内的收光系数，其余转场恒为 1。 */
        val exit: Double,
        val beams: List<ResolvedBeam>,
        val rig: LightRig,
        val color: Rgb,
        val boost: Double,
        val ignite: Double,
        val camera: LumiereTransform,
        val fogScale: Double,
        val glareScale: Double,
    )

    private val aspect = if (heightPx > 0) widthPx.toDouble() / heightPx else 1.0
    private val shots: List<LumiereShot> = paragraph.shots
    private val baseLine = paragraph.lineIndices.firstOrNull() ?: 0

    /** 镜头覆盖的行（本段落内的局部下标）。 */
    private val shotLines: List<List<Int>> = shots.map { shot -> shot.lineIndices.map { it - baseLine } }

    private val lead: LumiereProfile = resolveLumiereLeadShot(
        shots.mapIndexed { index, shot -> LumiereLayoutShot(LumiereCatalog.profileOf(shot.kind), shotLines[index]) },
    ).profile

    private val rigs: List<LightRig> = shots.mapIndexed { index, shot ->
        LumiereCatalog.profileOf(shot.kind).light(
            dev.folia.domain.lyrics.lumiere.RigContext(aspect) { LumiereRng("$seed:$index:${shot.kind}:light").next() },
        )
    }

    private val lineArts: List<LumiereLineArt> = shots.mapIndexed { index, shot ->
        LumiereLineArt(
            heightPx = heightPx,
            spec = LumiereCatalog.profileOf(shot.kind).lineArt(
                dev.folia.domain.lyrics.lumiere.RigContext(aspect) { LumiereRng("$seed:$index:${shot.kind}:art").next() },
            ),
            starTexture = sprites.star,
        )
    }

    private val iconArts: List<LumiereLineArt> = if (tuning.themeIcons && !tuning.textOnly) {
        val names = LumiereLucide.resolveNames(themeIcons).filter { LumiereLucide.polylines(it) != null }
        if (names.isEmpty()) {
            emptyList()
        } else {
            buildShotIconArts(
                names = names,
                enabled = true,
                shotKinds = shots.map { it.kind },
                seed = seed,
                aspect = aspect,
                avoid = IconAvoidRegion(
                    cx = lead.region.cx * aspect,
                    cy = lead.region.cy,
                    w = lead.region.w * aspect,
                    h = lead.region.h,
                ),
                polylineOf = { LumiereLucide.polylines(it) },
            ).map { LumiereLineArt(heightPx, it, sprites.star) }
        }
    } else {
        emptyList()
    }

    private val motes: LumiereMotes = LumiereMotes(
        widthPx = widthPx,
        heightPx = heightPx,
        seed = "$seed:motes",
        spec = lead.motes.copy(count = Math.round(lead.motes.count * tuning.moteAmount).toInt()),
        texture = sprites.dot,
    )

    private val unitDuration = paragraph.endTime - paragraph.startTime
    private val canOpen = opening && unitDuration >= 2 && !tuning.textOnly
    private val starfallSpec = lead.starfall?.let { spec ->
        if (canOpen) spec.copy(opening = min(spec.opening, max(0.8, unitDuration * 0.4))) else spec
    }
    private val starfall: LumiereStarfall? = starfallSpec?.let {
        LumiereStarfall(
            widthPx = widthPx,
            heightPx = heightPx,
            seed = seed,
            spec = it,
            dotTex = sprites.dot,
            starTex = sprites.star,
            streakTex = sprites.streak,
        )
    }

    /** 段内后续单元没有开场，星空一开始就是落定的。 */
    private val starOffset = if (starfallSpec != null && !canOpen) starfallSpec.opening + 20 else 0.0
    private val ignition = if (canOpen && starfallSpec != null) LumiereStarfall.ignition(starfallSpec) else 0.0

    private val echo: LumiereEcho? = if (tuning.echo > 0 && !tuning.textOnly) {
        LumiereEcho(
            widthPx = widthPx,
            heightPx = heightPx,
            lines = paragraph.lines,
            seed = seed,
            sizeRatio = lead.echo?.size ?: 0.34,
            opacity = tuning.echo,
            raster = echoRaster,
            atlas = echoAtlas,
            measurer = measurer,
            resolution = renderRatio,
        )
    } else {
        null
    }

    /** 熄灯转场：段落自己的收光窗口（上游 `lumiereUnit.ts` 只把 lights-out 的段落转成 fadeOut）。 */
    private val fadeOut = paragraph.transitionOut?.takeIf {
        it.kind == dev.folia.domain.lyrics.lumiere.LumiereTransitionKind.LIGHTS_OUT
    }

    private val window: LumiereWindow = LumiereWindow(
        geometry = dev.folia.domain.lyrics.lumiere.LumiereWindowGeometry(
            widthPx = widthPx.toDouble(),
            heightPx = heightPx.toDouble(),
            lines = paragraph.lines,
            heroPx = lead.heroSize * heightPx,
            // 上游 `scene.ts` 的窗口区域是 `cx * aspect / w * aspect`：光位里的 region 以
            // **高度** 为单位（画框 band 也是），而画布横向要按宽高比铺开。
            // 漏掉这一步时，横屏（aspect≈2.2）文字区只剩左侧 1/aspect 宽——整块字挤在左边。
            region = dev.folia.domain.lyrics.lumiere.Region(
                cx = lead.region.cx * aspect,
                cy = lead.region.cy,
                w = lead.region.w * aspect,
                h = lead.region.h,
            ),
            typography = lead.typography,
            typographyOfLine = lumiereTypographyOfLine(
                shots.mapIndexed { index, shot -> dev.folia.domain.lyrics.lumiere.LumiereLayoutShot(LumiereCatalog.profileOf(shot.kind), shotLines[index]) },
            ),
            decay = lead.decay.copy(strength = lead.decay.strength * tuning.decay),
            neighbors = tuning.windowNeighbors,
            measurer = measurer,
            seed = seed,
            alwaysFly = tuning.trails,
        ),
        raster = raster,
        sprites = sprites,
        atlas = atlas,
        heroPx = lead.heroSize * heightPx,
        widthPx = widthPx,
        heightPx = heightPx,
        wordColors = if (tuning.keywordColors) wordColors else emptyList(),
    )

    private val burstColors = HashMap<LumiereBurstTrigger, Rgb>()

    private val burstTriggers: List<LumiereBurstTrigger> = shots.flatMapIndexed { shotIndex, shot ->
        val profile = LumiereCatalog.profileOf(shot.kind)
        val spec = profile.burst ?: return@flatMapIndexed emptyList()
        val covered = shotLines[shotIndex].toSet()
        planLumiereBursts(
            spec = spec,
            lineCount = paragraph.lines.size,
            glyphTimesOf = { lineIndex -> if (covered.contains(lineIndex)) window.glyphTimes(lineIndex) else emptyList() },
            seed = "$seed:$shotIndex",
        ).map { trigger ->
            val color = mixRgb(palette.light, spec.tint, 0.85)
            LumiereBurstTrigger(
                lineIndex = trigger.lineIndex,
                glyphIndex = trigger.glyphIndex,
                time = trigger.time,
                size = trigger.size * spec.size,
                dy = trigger.dy,
            ).also { burstColors[it] = color }
        }
    }.sortedBy { it.time }

    private val crossBurst = LumiereCrossBurst(sprites)
    private val burstEvents = ArrayList<LumiereCrossBurst.Event>(14)

    private val frontMotes: LumiereMotes? = run {
        val front = lead.front ?: return@run null
        if (!tuning.frontBokeh || tuning.textOnly) return@run null
        LumiereMotes(
            widthPx = widthPx,
            heightPx = heightPx,
            seed = "$seed:front",
            spec = front,
            texture = sprites.bokeh,
        )
    }

    private val camera = createLumiereCamera(
        width = widthPx.toDouble(),
        height = heightPx.toDouble(),
        camera = lead.camera,
        startTime = paragraph.startTime,
        endTime = paragraph.endTime,
        sections = sections,
        animationIntensity = animationIntensity,
    )

    /** 当前帧。 */
    var frame: Frame? = null
        private set

    /** 时刻 time 的镜头序号。 */
    private fun activeShot(time: Double): Int {
        var index = 0
        for (i in shots.indices) if (shots[i].startTime <= time) index = i
        return index
    }

    fun update(time: Double, bass: Double = 0.0, treble: Double = 0.0, power: Double = 0.0) {
        val local = time - paragraph.startTime
        // 开场各段交叠：光柱在点亮前 0.4 秒就开始慢慢升起、1.6 秒才到满。
        val enter = if (canOpen) lumiereSmooth((local - ignition + 0.4) / 1.6) else 1.0
        val ignite = if (canOpen && local >= ignition) 1.8 * Math.exp(-(local - ignition) / 0.35) else 0.0
        // 熄灯收光：光、线稿、浮尘、字一起渐暗，暗场底留着（上游 `scene.ts` 的 fadeOut → exit）。
        val exit = fadeOut?.let { out ->
            1.0 - lumiereSmooth((time - out.startTime) / max(out.endTime - out.startTime, 0.05))
        } ?: 1.0
        val intensity = enter * exit

        // 正在进行的爆闪（最多 14 个），以及它们给整个光场的一下提亮。
        burstEvents.clear()
        var boost = 0.0
        for (trigger in burstTriggers) {
            val age = time - trigger.time
            if (age < 0 || age > dev.folia.domain.lyrics.lumiere.LUMIERE_BURST_DURATION) continue
            boost += burstLightBoost(age)
            if (burstEvents.size < 14) {
                val anchor = window.glyphAnchor(trigger.lineIndex, trigger.glyphIndex, time) ?: continue
                val baseColor = burstColors[trigger] ?: palette.light
                val keyword = window.keywordColor(trigger.lineIndex, trigger.glyphIndex)
                val color = if (keyword != null) {
                    mixRgb(baseColor, lumiereKeywordLight(palette.light, keyword, 0.7), 0.8)
                } else {
                    baseColor
                }
                burstEvents += LumiereCrossBurst.Event(
                    age = age,
                    x = anchor.first,
                    y = anchor.second + anchor.third * trigger.dy,
                    length = anchor.third * trigger.size,
                    color = color,
                )
            }
        }
        boost = capBurstBoost(boost)

        val response = tuning.audioResponse
        val index = activeShot(time)
        val sinceShot = time - shots[index].startTime
        val handoff = if (index > 0) lumiereSmooth(sinceShot / HANDOFF) else 1.0
        val glareK = if (index > 0) easeInOutCubic(sinceShot / GLARE_MOVE) else 1.0
        fun drive(shotIndex: Int, weight: Double) = LightDrive(
            intensity = intensity * tuning.lightIntensity * (1 + boost) * weight,
            bass = min(1.0, bass) * response,
            color = palette.light,
            local = time - shots[shotIndex].startTime,
        )
        var beams: List<ResolvedBeam> = resolveBeams(rigs[index], time, aspect, drive(index, handoff))
        var rig = rigs[index]
        if (handoff < 1 && index > 0) {
            val previous = resolveBeams(rigs[index - 1], time, aspect, drive(index - 1, 1 - handoff))
            beams = (beams + previous).sortedByDescending { it.intensity }.take(dev.folia.domain.lyrics.lumiere.LUMIERE_MAX_BEAMS)
        }
        if ((handoff < 1 || glareK < 1) && index > 0) {
            rig = blendLumiereRig(rigs[index - 1], rig, handoff, glareK)
        }

        frame = Frame(
            time = time,
            local = local,
            intensity = intensity,
            exit = exit,
            beams = beams,
            rig = rig,
            color = palette.light,
            boost = boost,
            ignite = ignite,
            camera = camera(time),
            // 整体响度让烟雾浓一点（最多 +20%）。
            fogScale = tuning.fogDensity * (1 + boost * 0.5) * (1 + 0.2 * min(1.0, power) * response),
            glareScale = intensity * tuning.lightIntensity * (1 + boost * 1.5 + ignite),
        )
    }

    private val cameraAffineBuffer = FloatArray(6)

    /**
     * 当前帧的舞台变换（上游 `scene.ts:398-402` 把整个 stage 容器套一个 pivot/pos/scale/rotation）。
     *
     * 光场着色器自己做逆变换，精灵批则用这个正变换：两者必须同源，否则「雾在动、字不动」。
     */
    fun cameraAffine(): FloatArray {
        val camera = frame?.camera ?: run {
            cameraAffineBuffer.fill(0f)
            cameraAffineBuffer[0] = 1f
            cameraAffineBuffer[3] = 1f
            return cameraAffineBuffer
        }
        val c = cos(camera.rotation)
        val s = sin(camera.rotation)
        val a = camera.scale * c
        val b = camera.scale * s
        val cc = -camera.scale * s
        val d = camera.scale * c
        cameraAffineBuffer[0] = a.toFloat()
        cameraAffineBuffer[1] = b.toFloat()
        cameraAffineBuffer[2] = cc.toFloat()
        cameraAffineBuffer[3] = d.toFloat()
        cameraAffineBuffer[4] = (camera.x - (camera.pivotX * a + camera.pivotY * cc)).toFloat()
        cameraAffineBuffer[5] = (camera.y - (camera.pivotX * b + camera.pivotY * d)).toFloat()
        return cameraAffineBuffer
    }

    /** 光场（单独一个全屏 pass，不经过精灵批）。 */
    fun drawField(field: LumiereLightField) {
        val f = frame ?: return
        if (tuning.textOnly) return
        field.draw(
            LumiereLightField.Frame(
                beams = f.beams,
                rig = f.rig,
                time = f.time,
                fogScale = f.fogScale,
                color = Triple(f.color.r, f.color.g, f.color.b),
                glareScale = f.glareScale,
                octaves = tuning.fogOctaves,
                textRegion = LumiereLightField.TextRegion(
                    cx = lead.region.cx,
                    cy = lead.region.cy,
                    w = lead.region.w,
                    h = lead.region.h,
                ),
                camera = f.camera,
            ),
        )
    }

    /** 图形组：背景碎片 → 星空 → 线稿 → 浮尘。 */
    fun drawGraphics(batch: GlFlexBatch, treble: Double = 0.0) {
        val f = frame ?: return
        if (tuning.textOnly) return
        batch.blend(true)
        echo?.draw(batch, f.time, f.beams, f.color, lumiereSmooth(f.local / 1.2) * f.exit)
        starfall?.draw(batch, f.local + starOffset, f.time, f.beams, f.color, f.exit)
        // 线稿：每个镜头提前 0.6 秒开始描，镜头结束后 0.8 秒淡出。
        if (tuning.lineArt) {
            for (i in shots.indices) {
                val begin = if (i == 0) paragraph.startTime + ignition - 0.6 else shots[i].startTime - 0.6
                val out = if (i == shots.size - 1) 1.0 else 1 - lumiereSmooth((f.time - shots[i].endTime) / 0.8)
                val base = lumiereSmooth((f.time - begin) / 1.2) * out * f.exit
                val fade = base * (LumiereCatalog.profileOf(shots[i].kind).artGain)
                if (fade <= 0.003) continue
                lineArts[i].draw(batch, f.time, (f.time - begin) / 3.6, fade, f.beams, f.color)
            }
        }
        // 主题图标跟着同一个镜头的节奏（不乘线稿的亮度倍率）。
        for (i in iconArts.indices) {
            val begin = if (i == 0) paragraph.startTime + ignition - 0.6 else shots[i].startTime - 0.6
            val out = if (i == shots.size - 1) 1.0 else 1 - lumiereSmooth((f.time - shots[i].endTime) / 0.8)
            val base = lumiereSmooth((f.time - begin) / 1.2) * out * f.exit
            if (base <= 0.003) continue
            iconArts[i].draw(batch, f.time, (f.time - begin) / 3.6, base, f.beams, f.color)
        }
        // 高频让浮尘闪得更亮（最多 +50%）。
        motes.draw(batch, f.time, f.beams, f.color, f.exit * (1 + 0.5 * min(1.0, treble) * tuning.audioResponse))
    }

    /** 在当前上下文中提前把少量新字栅格进图集（GL 线程调用，供视图在空帧预热）。 */
    fun prewarmGlyphs(budget: Int = 2): Int = window.prewarmGlyphs(budget)

    /** 提前把快要出现（或正在漂）的背景空心字栅格出来，把巨型字形摊到前面的帧里。 */
    fun prewarmEcho(time: Double, budget: Int = 1): Int = echo?.prewarm(time, budget) ?: 0

    /** 文字组：十字爆闪 → 窗口里的几行字。 */
    fun drawText(batch: GlFlexBatch) {
        val f = frame ?: return
        if (burstEvents.isNotEmpty()) {
            batch.blend(true)
            crossBurst.draw(batch, burstEvents)
        }
        window.draw(
            batch = batch,
            time = f.time,
            beams = f.beams,
            litColor = palette.lit,
            unlitColor = palette.unlit,
            unlitAlpha = tuning.unlitOpacity,
            intensity =             lumiereSmooth(f.local / 0.6) * f.exit,
            hideTrails = tuning.hideTrails,
        )
    }

    /** 前景：散景。 */
    fun drawFront(batch: GlFlexBatch) {
        val f = frame ?: return
        if (tuning.textOnly) return
        val front = frontMotes ?: return
        batch.blend(true)
        front.draw(batch, f.time, f.beams, f.color, f.exit)
    }

    /** 释放：这个单元不持有独立 GL 资源（纹理与图集由视图共享），只断开引用。 */
    fun release() {
        frame = null
    }

    private companion object {
        /** 镜头边界处光位交叉渐变多久（秒）。 */
        const val HANDOFF = 0.9

        /** 光源（眩光）从上一个光位的位置移到新位置用多久（秒）。 */
        const val GLARE_MOVE = 1.6

        fun easeInOutCubic(value: Double): Double {
            val t = lumiereClamp01(value)
            return if (t < 0.5) 4 * t * t * t else 1 - Math.pow(-2 * t + 2, 3.0) / 2
        }
    }
}
