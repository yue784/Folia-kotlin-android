package dev.folia.domain.lyrics.tune

import dev.folia.domain.lyrics.ParsedLyricLine
import dev.folia.domain.model.WordColor
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min

/** 纸色与墨色（上游 `display.ts` 的 `Palette`）：0..1 RGB，`light` 表示纸面够亮、accent 需要压暗。 */
class TunePalette(
    val paper: DoubleArray,
    val ink: DoubleArray,
    val light: Boolean,
)

private fun paletteChannels(color: String?, fallback: DoubleArray): DoubleArray {
    val parsed = if (color != null) TuneColorMath.parseColorChannels(color) else null
    return if (parsed != null) {
        doubleArrayOf(parsed.r / 255.0, parsed.g / 255.0, parsed.b / 255.0)
    } else {
        fallback.copyOf()
    }
}

/** 上游 `runtime.ts` 的 `palette(theme)`：纸色取主题背景色，墨色取主文字色，缺省深底浅字。 */
fun tunePalette(backgroundColor: String?, primaryColor: String?): TunePalette {
    val paper = paletteChannels(backgroundColor, doubleArrayOf(0.11, 0.11, 0.11))
    val ink = paletteChannels(primaryColor, doubleArrayOf(0.87, 0.87, 0.87))
    val luma = 0.2126 * paper[0] + 0.7152 * paper[1] + 0.0722 * paper[2]
    return TunePalette(paper, ink, luma > 0.5)
}

/** 上游 `normalizeFontWeight`：夹到 100..900 并按 10 取整，非法返回 null。 */
fun normalizeTuneFontWeight(raw: Int?): Int? {
    if (raw == null) return null
    val clamped = min(900, max(100, raw))
    return TuneMath.jsRound(clamped / 10.0) * 10
}

/** 上游 `resolveThemeFontWeight(theme, fallback)`。 */
fun resolveTuneFontWeight(raw: Int?, fallback: Int = 500): Int = normalizeTuneFontWeight(raw) ?: fallback

/** 每一帧由宿主（Compose / GL 线程）快照的运行时输入（上游 `RuntimeProps` + 音频与节拍实时量）。 */
data class TuneProps(
    /** 播放位置（秒）。 */
    val now: Double,
    val paused: Boolean,
    val staticMode: Boolean,
    val scene: TuneSceneChoice,
    val character: TuneCharacter,
    val keywordColors: Boolean,
    val showText: Boolean,
    /** 主题背景色 css 字符串（对应 `theme.backgroundColor`）。 */
    val paperCss: String?,
    /** 主题主文字色 css 字符串（对应 `theme.primaryColor`）。 */
    val inkCss: String?,
    val wordColors: List<WordColor>,
    /** 主题字重（未归一化；null 走默认 500）。 */
    val themeWeight: Int?,
    val lyricsFontScale: Double,
    /** 顶部留给和声行的像素数（无和声时 0）。 */
    val reserveTop: Double,
    val transparent: Boolean,
    val calm: Boolean,
    /** 0..255，对应上游 `audioPower.get()`。 */
    val power: Double,
    /** 0..255，对应上游 `audioBands.bass.get()`。 */
    val bass: Double,
    /** 分析器有信号（对应 `!spectrum || spectrum.length > 0`）。 */
    val signal: Boolean,
    /** 节拍表（只在 `playingBeat` 时使用）；null 表示按低音起音估拍。 */
    val beats: List<TuneBeatMark>?,
    val heard: Double,
    /** 随拍跳跃强度（效果未播放时为 1）。 */
    val lift: Double,
    val playingBeat: Boolean,
)

/**
 * 调谐运行时（上游 `tune/runtime.ts` 的 1:1 移植）：两个时钟（场景 30fps 整格步进、banner 逐帧滑动）、
 * 换场景 800ms 溶解、心情 / 小动作 / 装饰 / 场景字符 / 角色 sprite。
 *
 * 引擎不持有任何 GL/Android 对象：每帧由宿主调用 [tick]，再从只读输出里取网格数据、角色像素、
 * 歌词布局与横幅绘制所需信息，上传纹理并绘制。
 */
class TuneEngine(
    private val font: TunePixelFont,
    initialSeed: String,
    initialLines: List<ParsedLyricLine>,
) {

    companion object {
        const val SCENE_FPS = 30
        const val WIPE_MS = 800.0

        /** 上游 `sceneId(song, choice)`：自动按歌曲种子挑场景，固定选择跨歌保持。 */
        fun sceneId(seed: String, choice: TuneSceneChoice): Int =
            if (choice == TuneSceneChoice.AUTO) {
                (TuneMath.hashVisualizerSeed(seed) % 4L).toInt()
            } else {
                choice.sceneIndex
            }
    }

    var seed: String = initialSeed
        private set
    var lines: List<ParsedLyricLine> = initialLines
        private set

    private val mood = TuneMoodEngine()
    private var cues: List<TuneCue> = TuneMoodEngine.lyricCues(initialLines)
    private var pet: TunePet = createTunePet(initialSeed)
    private var prepared: List<TunePreparedLine> = TuneLyrics.prepareLyrics(initialLines, font)
    private var doingNow: TuneDoing? = null
    private var petNow = 0.0

    private var elapsed = 0.0
    /** 角色剧本自己的时钟：安静段落心情暂停走路时停住。 */
    private var walk = 0.0
    private var holding = false
    private var since = Double.POSITIVE_INFINITY

    /** 当前场景（0..3）；-1 表示尚未按输入初始化。 */
    private var scene = -1
    private var previous = 0
    /** 换场景的时刻（毫秒）；负无穷表示无溶解。 */
    private var changed = Double.NEGATIVE_INFINITY
    private var lastChoice: TuneSceneChoice? = null

    private var grid: TuneGrid? = null
    private var back: TuneGrid? = null
    private var plan: TuneLyricPlan? = null
    private var key = ""
    private var top = 0
    private var weightResolved = 500

    private var themeKey: Triple<String?, String?, List<WordColor>>? = null
    private var keyed = true

    // ─── 对外只读输出 ─────────────────────────────────────────────────────────

    var cols: Int = 1
        private set
    var rows: Int = 1
        private set
    var cellWidth: Double = 1.0
        private set
    var cellHeight: Double = 1.0
        private set

    var palette: TunePalette = tunePalette(null, null)
        private set
    var tones: TuneTones = TuneKeywords.keywordTones(emptyList(), initialLines, palette.paper, palette.ink, true)
        private set

    var layout: List<TuneLyricLayout> = emptyList()
        private set

    /** 当前字符网格的 RGBA8 字节（宽 cols 高 rows），供宿主上传 `uCells`。 */
    val gridData: ByteArray? get() = grid?.data

    /** 网格内容版本：每次场景帧重画后自增（宿主据此重新上传 `uCells`）。 */
    var gridVersion: Int = 0
        private set

    /** 歌词层重建代际：网格重建（尺寸 / 字重 / 顶部留白变化）时自增，宿主据此清空横幅贴图缓存。 */
    var lyricGeneration: Int = 0
        private set

    /** 角色 sprite 像素（48×48 ARGB）与位置；每次场景帧重画后版本自增。 */
    val actorPixels: IntArray = IntArray(48 * 48)
    var actorAnchor: Int = 22
        private set
    var actorX: Double = 0.0
        private set
    var actorY: Double = 0.0
        private set
    var actorVersion: Int = 0
        private set
    var transparent: Boolean = false
        private set
    var character: TuneCharacter = TuneCharacter.ORIGINAL
        private set
    val weight: Int get() = weightResolved
    val weightNorm: Double get() = (weightResolved - 500) / 1000.0
    val bannerHeight: Int get() = font.height
    val planHeight: Int get() = plan?.height ?: font.height

    private val actorCanvas = TuneCanvas(48, 48)
    private var forceSceneFrame = true

    /** 换歌（上游 `swap`）：重建歌词与时间线、按种子重选场景、重置心情与小动作。 */
    fun setSong(nextSeed: String, nextLines: List<ParsedLyricLine>, wallMs: Double) {
        seed = nextSeed
        lines = nextLines
        val choice = lastChoice ?: TuneSceneChoice.AUTO
        val next = sceneId(nextSeed, choice)
        if (scene == -1) {
            scene = next
            previous = next
            changed = Double.NEGATIVE_INFINITY
            TuneShownScene.reportShownScene(this, next)
        } else {
            pick(next, wallMs)
        }
        prepared = TuneLyrics.prepareLyrics(nextLines, font)
        cues = TuneMoodEngine.lyricCues(nextLines)
        // 让下一帧重算 palette / tones（line 文本变了，关键词命中范围要重建）。
        themeKey = null
        mood.reset()
        pet.reset(TuneMath.hashVisualizerSeedBits("$nextSeed:pet"))
        val g = grid
        if (g != null) {
            plan = TuneLyrics.planLyrics(prepared, g, font.height, top)
            lyricGeneration++
        }
        forceSceneFrame = true
    }

    /** 上游 `pick`：溶解到另一个场景；同一个场景保持原样。 */
    private fun pick(next: Int, wallMs: Double) {
        if (next == scene) return
        previous = scene
        scene = next
        changed = wallMs
        TuneShownScene.reportShownScene(this, next)
    }

    /**
     * 推进一帧（上游 `tick` + `refresh`）。
     *
     * @param deltaMs 距上一显示帧的毫秒数
     * @param wallMs 墙钟毫秒（`SystemClock.elapsedRealtime()`），用于换场景溶解
     */
    fun tick(deltaMs: Double, wallMs: Double, props: TuneProps, viewWidth: Int, viewHeight: Int) {
        val delta = deltaMs / 1000.0
        var due = false
        var dt = 0.0
        if (!props.paused) {
            since += delta
            due = since >= 1.0 / SCENE_FPS - 0.004
            if (due) {
                dt = if (since == Double.POSITIVE_INFINITY) 0.0 else since
                if (!props.staticMode) {
                    elapsed += dt
                    if (!holding) walk += dt
                }
                since = 0.0
            }
        }

        // 场景选择变化（设置面板切换 / 快速切换）：上游在 refresh 里 pick，这里同样只在变化时计算。
        if (props.scene != lastChoice || scene == -1) {
            lastChoice = props.scene
            val next = sceneId(seed, props.scene)
            if (scene == -1) {
                scene = next
                previous = next
                changed = Double.NEGATIVE_INFINITY
            } else {
                pick(next, wallMs)
            }
        }

        val refreshed = refreshIfNeeded(props, viewWidth, viewHeight)
        val sceneToo = due || refreshed || forceSceneFrame
        if (sceneToo) forceSceneFrame = false

        frame(sceneToo, dt, props, wallMs)
    }

    private fun refreshIfNeeded(props: TuneProps, viewWidth: Int, viewHeight: Int): Boolean {
        val w = max(1, viewWidth)
        val h = max(1, viewHeight)
        val weight = resolveTuneFontWeight(props.themeWeight, 500)
        val scale = min(1.35, max(0.65, props.lyricsFontScale))
        val cell = maxOf(w / 380.0, h / 360.0, min(w, h) * scale / 120.0)
        val nextCols = max(1, TuneMath.jsRound(w / cell))
        val nextRows = max(1, TuneMath.jsRound(h / (2 * cell)))
        val nextTop = ceil(props.reserveTop / (h / nextRows.toDouble())).toInt()
        val next = "$nextCols/$nextRows/$weight/$nextTop"
        if (key == next && grid != null) return false
        // 先构建新的一套，失败也不会破坏旧的一套（与上游相同的顺序）。
        val nextGrid = TuneGrid(nextCols, nextRows)
        val nextPlan = TuneLyrics.planLyrics(prepared, nextGrid, font.height, nextTop)
        grid = nextGrid
        back = TuneGrid(nextCols, nextRows)
        plan = nextPlan
        cols = nextCols
        rows = nextRows
        cellWidth = w.toDouble() / nextCols
        cellHeight = h.toDouble() / nextRows
        weightResolved = weight
        top = nextTop
        key = next
        lyricGeneration++
        return true
    }

    private data class Felt(
        val pose: TunePose,
        val beat: Double,
        val hold: Boolean,
        val kind: TuneMoodKind,
        val trick: TuneDoing?,
        val finalPose: TunePose,
    )

    /** 心情 + 小动作（上游 `feel`）：返回叠好小动作的姿态、拍计数、是否暂停走路。 */
    private fun feel(props: TuneProps, now: Double, dt: Double): Felt {
        val actAt = TuneStageScript.actAt(scene, walk)
        val act = actAt.first
        val left = actAt.second
        val moved = pace(props, now, dt, act)
        // seek（与心情同样检测）：把小动作收起来，重新看播放头下的那一句。
        if (now < petNow - 0.5 || now > petNow + 3) pet.seek()
        petNow = now
        val hands = act == "listen" || act == "look"
        val index = currentLineIndex(now)
        val sung = if (index >= 0 && index < lines.size) lines[index] else null
        val trick = pet.step(
            TunePetInput(
                dt = if (props.paused) 0.0 else dt,
                act = act,
                left = left,
                standing = moved.kind != TuneMoodKind.SIT,
                // 音乐自己的动作，画出来的地方：角色跳的时候也跳（自由停点、吉他），手空着时挥手和指向。
                busy = moved.pose.air > 0 ||
                    ((hands || act == "guitar") && moved.kind == TuneMoodKind.JUMP) ||
                    (hands && (moved.kind == TuneMoodKind.WAVE || moved.pose.arms == TuneArms.POINT)),
                calm = props.calm,
                still = props.staticMode,
                character = props.character.id,
                line = if (sung != null && now >= sung.startMs / 1000.0 && now < sung.endMs / 1000.0) {
                    TunePetLine(index, sung.text)
                } else {
                    null
                },
            ),
        )
        doingNow = trick
        val finalPose = tunePerform(moved.pose, trick, hands)
        return Felt(moved.pose, moved.beat, moved.hold, moved.kind, trick, finalPose)
    }

    /** 只有心情：音乐的与歌词的动作（上游 `pace`）。 */
    private fun pace(props: TuneProps, now: Double, dt: Double, act: String): TuneMoodFrame {
        if (props.staticMode) return TuneMoodFrame(TUNE_REST_POSE, 0.0, false, TuneMoodKind.IDLE)
        val playing = props.playingBeat
        val beats = if (playing) props.beats else null
        return mood.step(
            TuneHearing(
                now = now,
                dt = if (props.paused) 0.0 else dt,
                power = props.power,
                bass = props.bass,
                signal = props.signal,
                beats = if (beats != null && beats.size > 1) beats else null,
                heard = if (playing) props.heard else now,
                lift = if (playing) props.lift else 1.0,
                calm = props.calm,
            ),
            cues,
            act,
        )
    }

    private fun frame(sceneToo: Boolean, dt: Double, props: TuneProps, wallMs: Double) {
        val now = max(0.0, props.now)
        val nextThemeKey = Triple(props.paperCss, props.inkCss, props.wordColors)
        if (nextThemeKey != themeKey || props.keywordColors != keyed) {
            themeKey = nextThemeKey
            keyed = props.keywordColors
            palette = tunePalette(props.paperCss, props.inkCss)
            tones = TuneKeywords.keywordTones(props.wordColors, lines, palette.paper, palette.ink, keyed)
        }
        val g = grid ?: return
        val p = plan ?: return
        val showing = props.showText
        layout = if (showing) TuneLyrics.layoutLyrics(p, g.cols, now, currentLineIndex(now)) else emptyList()
        if (sceneToo) {
            if (props.paused || props.staticMode) changed = Double.NEGATIVE_INFINITY
            val progress = (wallMs - changed) / WIPE_MS
            val felt = feel(props, now, dt)
            holding = felt.hold
            var actor = TuneScenes.drawScene(g, scene, elapsed, walk, felt.finalPose, felt.trick)
            TuneDecorations.decorate(g, actor, props.character)
            TuneEffects.drawEffects(g, actor, props.character, felt.beat)
            val backGrid = back
            if (progress < 1 && backGrid != null) {
                // 旧场景的角色保持站立姿态：姿态按新场景的动作算。
                val old = TuneScenes.drawScene(backGrid, previous, elapsed, walk, TUNE_REST_POSE)
                TuneDecorations.decorate(backGrid, old, props.character)
                g.wipe(backGrid, progress)
                if (progress < 0.5) actor = old
            }
            // 清掉的格宽足够让横幅走到下一场景帧之前都不会露在旧字符上。
            TuneLyrics.clearLyrics(g, layout, p.height, 1 + ceil(p.speed / SCENE_FPS).toInt())
            gridVersion++

            val outline = if (palette.light) {
                val r = TuneMath.jsRound(palette.ink[0] * 255.0)
                val gr = TuneMath.jsRound(palette.ink[1] * 255.0)
                val b = TuneMath.jsRound(palette.ink[2] * 255.0)
                // 上游 `rgb(r g b / 0.4)`：alpha = 0.4 -> 102 (0x66)。
                (0x66 shl 24) or (r shl 16) or (gr shl 8) or b
            } else {
                null
            }
            actorAnchor = TuneActor.paintActor(actorCanvas, actor, felt.beat, props.character, outline)
            System.arraycopy(actorCanvas.pixels, 0, actorPixels, 0, actorPixels.size)
            actorX = actor.x
            actorY = actor.y
            transparent = props.transparent
            character = props.character
            actorVersion++
        }
    }

    /** 播放头下的当前行下标（与 `findLineIndex` 同语义）；没有时 -1。 */
    private fun currentLineIndex(now: Double): Int {
        val clock = floor(now * 1000.0).toLong()
        var lo = 0
        var hi = lines.lastIndex
        var ans = -1
        while (lo <= hi) {
            val mid = (lo + hi) ushr 1
            if (lines[mid].startMs <= clock) {
                ans = mid
                lo = mid + 1
            } else {
                hi = mid - 1
            }
        }
        return ans
    }
}

/**
 * 上游 `shownScene.ts`：渲染器上报当前展示的场景 id，供快捷控件在「自动」下算下一场景。
 * 播放页（非预览）优先于预览；同级取最近一次上报（与上游 Map 的插入顺序语义一致）。
 */
object TuneShownScene {
    private data class Entry(val scene: Int, val preview: Boolean)
    private val shown = LinkedHashMap<Any, Entry>()

    @Synchronized
    fun reportShownScene(owner: Any, scene: Int, preview: Boolean = false) {
        shown.remove(owner)
        shown[owner] = Entry(scene, preview)
    }

    @Synchronized
    fun withdrawShownScene(owner: Any) {
        shown.remove(owner)
    }

    @Synchronized
    fun getShownScene(): Int? {
        var latest: Int? = null
        var latestPreview: Int? = null
        for (entry in shown.values) {
            if (entry.preview) latestPreview = entry.scene else latest = entry.scene
        }
        return latest ?: latestPreview
    }
}
