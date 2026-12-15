package dev.folia.player.ui.player.lyric.hanabi

import dev.folia.domain.lyrics.hanabi.BlockStyle
import dev.folia.domain.lyrics.hanabi.BurstEvent
import dev.folia.domain.lyrics.hanabi.HanabiEase
import dev.folia.domain.lyrics.hanabi.HanabiLine
import dev.folia.domain.lyrics.hanabi.HanabiPalette
import dev.folia.domain.lyrics.hanabi.HanabiRandom
import dev.folia.domain.lyrics.hanabi.HanabiTextLayout
import dev.folia.domain.lyrics.hanabi.LaunchEvent
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

// ─── 拼贴件类型（对应上游 `collage/collagePlan.ts` 的类型定义） ────────────

enum class HanabiStickerShape(val key: String) {
    HEART("heart"), STAR("star"), SPARKLE("sparkle"), FLOWER("flower"),
    CLOUD("cloud"), RIBBON("ribbon"), CAT("cat"), BUBBLE("bubble"),
}

enum class HanabiTapePattern(val key: String) { STRIPE("stripe"), DOT("dot"), CHECK("check") }

enum class HanabiPatchPattern(val key: String) { GRID("grid"), DOTS("dots"), GINGHAM("gingham"), PLAIN("plain") }

/** 装饰带：电影胶片（齿孔 + 一格格粉彩画面）、剪切线（剪刀剪过去留下虚线）、蕾丝花边（波浪边 + 孔眼）。 */
enum class HanabiStripStyle(val key: String) { FILM("film"), CUT("cut"), LACE("lace") }

enum class HanabiEchoAxis(val key: String) { X("x"), Y("y") }

/** 图标贴纸的图形（上游取主题的 lucide 图标，这里内置同族的线框图形，取不到退回花）。 */
enum class HanabiIconKind(val key: String) {
    FLOWER("flower"), STAR("star"), HEART("heart"), SPARKLE("sparkle"), NOTE("note"), CLOUD("cloud");

    companion object {
        fun of(name: String): HanabiIconKind = when (name.lowercase()) {
            "heart" -> HEART
            "star" -> STAR
            "sparkle" -> SPARKLE
            "music", "note", "music2", "music3", "music4" -> NOTE
            "cloud" -> CLOUD
            else -> FLOWER
        }
    }
}

/**
 * PV 拼贴（上游 `collage/`，四个文件全量移植）：日系动漫 PV 的手帐感。
 *
 * 斜跨画面的装饰带（电影胶片、剪刀剪出的剪切线、蕾丝花边）、重复的空心字、带白边的模切贴纸、
 * 胶带、格子纸片、小窗口、编号标签；烟花开花时蹦出来的图标贴纸、升空尾迹上的小图标、
 * 间奏与开场往上飘的贴纸气球、开场「now playing」标题卡。件都摆在字组包围盒外面或字的后面，不挡字。
 *
 * 本文件是「计划」（纯数据，可在后台线程算）；逐帧摆姿态见 [HanabiCollageView]，
 * 纹理见 [HanabiCollageTextures]，整单元层见 [HanabiUnitCollage]。
 */
object HanabiCollage {

    enum class Recipe(val key: String) {
        SCRAPBOOK("scrapbook"), STRIPS("strips"), ECHO("echo"), WINDOW("window"),
        STICKERBOMB("stickerbomb"), QUIET("quiet"), BRIDGE("bridge"), OPENING("opening"),
    }

    abstract class Item {
        abstract val at: Double
        abstract val exitAt: Double
        abstract val exitDuration: Double
    }

    class Strip(
        val style: HanabiStripStyle,
        val x: Double,
        val y: Double,
        val length: Double,
        val thickness: Double,
        val rotation: Double,
        val color: Int,
        /** 图案沿带子走的速度（像素 / 秒，带方向）。 */
        val speed: Double,
        /** 从哪一端擦出（剪切线是剪刀从这一端剪过去）。 */
        val from: Int,
        override val at: Double,
        override val exitAt: Double,
        override val exitDuration: Double,
    ) : Item()

    class Echo(
        val x: Double,
        val y: Double,
        val width: Double,
        val height: Double,
        val rotation: Double,
        val text: String,
        val color: Int,
        val size: Double,
        /** 重复方向：x 横排成一行、y 竖着摞成一列。 */
        val axis: HanabiEchoAxis,
        val speed: Double,
        val alpha: Double,
        override val at: Double,
        override val exitAt: Double,
        override val exitDuration: Double,
    ) : Item()

    class Patch(
        val x: Double,
        val y: Double,
        val width: Double,
        val height: Double,
        val rotation: Double,
        val color: Int,
        val pattern: HanabiPatchPattern,
        /** 深色卡片（字没有色块时用，保证白字看得清）。 */
        val dark: Boolean,
        override val at: Double,
        override val exitAt: Double,
        override val exitDuration: Double,
    ) : Item()

    class Window(
        val x: Double,
        val y: Double,
        val width: Double,
        val height: Double,
        val rotation: Double,
        val bar: Double,
        val title: String,
        override val at: Double,
        override val exitAt: Double,
        override val exitDuration: Double,
    ) : Item()

    class Sticker(
        val shape: HanabiStickerShape,
        val x: Double,
        val y: Double,
        val size: Double,
        val rotation: Double,
        val color: Int,
        /** 对话框贴纸里的字。 */
        val label: String?,
        /** 在字底色块前面（front）还是后面（back）。 */
        val front: Boolean,
        override val at: Double,
        override val exitAt: Double,
        override val exitDuration: Double,
    ) : Item()

    class Tape(
        val x: Double,
        val y: Double,
        val length: Double,
        val width: Double,
        val rotation: Double,
        val color: Int,
        val pattern: HanabiTapePattern,
        override val at: Double,
        override val exitAt: Double,
        override val exitDuration: Double,
    ) : Item()

    class Label(
        val x: Double,
        val y: Double,
        val text: String,
        val color: Int,
        val size: Double,
        val rotation: Double,
        override val at: Double,
        override val exitAt: Double,
        override val exitDuration: Double,
    ) : Item()

    /** 开场标题卡里的曲名大字：弹出后轻轻上下浮动。 */
    class Headline(
        val x: Double,
        val y: Double,
        val text: String,
        val color: Int,
        val size: Double,
        val rotation: Double,
        override val at: Double,
        override val exitAt: Double,
        override val exitDuration: Double,
    ) : Item()

    /** 图标贴纸：开花一瞬蹦出、停一会儿、往上飘着淡出。 */
    class Pop(
        val icon: String,
        val x: Double,
        val y: Double,
        val color: Int,
        val size: Double,
        val rotation: Double,
        val duration: Double,
        override val at: Double,
    ) : Item() {
        override val exitAt: Double get() = at + duration
        override val exitDuration: Double get() = 0.35
    }

    /** 升空的小图标：跟着尾迹的头往上走、一路转着，到顶淡出。 */
    class Whoosh(
        val icon: String,
        val fromX: Double,
        val fromY: Double,
        val toX: Double,
        val toY: Double,
        val color: Int,
        val size: Double,
        val duration: Double,
        override val at: Double,
    ) : Item() {
        override val exitAt: Double get() = at + duration + 0.2
        override val exitDuration: Double get() = 0.35
    }

    /** 间奏 / 开场的贴纸气球：从画面下面一路飘上去。 */
    class Floater(
        val shape: HanabiStickerShape,
        val x: Double,
        val y: Double,
        val rise: Double,
        val size: Double,
        val color: Int,
        val sway: Double,
        val duration: Double,
        override val at: Double,
    ) : Item() {
        override val exitAt: Double get() = at + duration * 0.82
        override val exitDuration: Double get() = duration * 0.18
    }

    class Plan(val recipe: Recipe?, val items: List<Item>) {
        val end: Double get() = items.maxOfOrNull { item ->
            when (item) {
                is Pop -> item.at + item.duration
                is Floater -> item.at + item.duration
                is Whoosh -> item.at + item.duration + 0.55
                else -> item.exitAt + item.exitDuration
            }
        } ?: 0.0
    }

    /** 歌曲开头的间奏镜头：放「now playing」标题卡（曲名 + 艺人）。 */
    class Opening(val title: String, val artist: String?)

    class Input(
        val seed: String,
        val family: String,
        val isBridge: Boolean,
        val block: BlockStyle?,
        /** 镜头在单元里的序号（编号标签用）。 */
        val shotNumber: Int,
        /** 字组静止时的包围盒；间奏为文字区。 */
        val bounds: HanabiTextLayout.Bounds,
        /** 镜头定格时画面在镜头容器里的范围。 */
        val screen: HanabiTextLayout.Bounds,
        /** time 时刻画面在镜头容器里的范围（镜头边界前后世界在上升，开花时镜头可能还没落定）。 */
        val screenAt: ((Double) -> HanabiTextLayout.Bounds)?,
        val unit: Double,
        val palette: HanabiPalette,
        val enterAt: Double,
        val exitAt: Double,
        val exitDuration: Double,
        val start: Double,
        val end: Double,
        /** 这一句里最像关键词的词（重复字用）；没有为 null。 */
        val keyword: String?,
        /** 整首歌的字样（曲名、HANABI…）：没有关键词时重复字用它。 */
        val motifs: List<String>,
        val bursts: List<BurstEvent>,
        val launches: List<LaunchEvent>,
        /** tuning.collage（0..2）。 */
        val amount: Double,
        val previous: Recipe?,
        val opening: Opening? = null,
        val icons: List<String> = emptyList(),
    )

    // ─── 常量 ────────────────────────────────────────────────────────────

    /** 每个族偏好的配方（前面的权重大）。 */
    private val FAMILY_RECIPES: Map<String, List<Recipe>> = mapOf(
        "uchiage" to listOf(Recipe.STRIPS, Recipe.SCRAPBOOK, Recipe.STICKERBOMB),
        "kiku" to listOf(Recipe.ECHO, Recipe.STRIPS, Recipe.WINDOW),
        "botan" to listOf(Recipe.STICKERBOMB, Recipe.SCRAPBOOK, Recipe.WINDOW),
        "yanagi" to listOf(Recipe.QUIET, Recipe.ECHO),
        "senrin" to listOf(Recipe.STICKERBOMB, Recipe.STRIPS, Recipe.SCRAPBOOK),
        "hoshikuzu" to listOf(Recipe.WINDOW, Recipe.QUIET, Recipe.STICKERBOMB),
        "obi" to listOf(Recipe.STRIPS, Recipe.SCRAPBOOK, Recipe.ECHO),
        "senko" to listOf(Recipe.WINDOW, Recipe.ECHO, Recipe.STRIPS),
        "senkohanabi" to listOf(Recipe.QUIET, Recipe.SCRAPBOOK),
        "shakudama" to listOf(Recipe.ECHO, Recipe.STRIPS, Recipe.STICKERBOMB),
    )

    /** 日系可爱 PV 的糖果色：贴纸、胶带、色带都从这里和镜头调色板的粉彩版里取。 */
    val CANDY: IntArray = HanabiCollageTextures.HANABI_CANDY
    const val CANDY_INK: Int = HanabiCollageTextures.HANABI_CANDY_INK
    const val DEEP_CARD: Int = HanabiCollageTextures.HANABI_DEEP_CARD

    /** 图标贴纸的描边色：比糖果色深一档，白边上看得清。 */
    val ICON_INKS: IntArray = intArrayOf(0xff5fa2, 0x3fb2ff, 0xffa31a, 0x9b6bff, 0x2ec9a0)

    private val BUBBLE_LABELS = listOf("♡", "!!", "♪", "LOVE", "yay!", "(≧▽≦)", "☆彡")
    private val WINDOW_TITLES = listOf("♡ hanabi.exe", "♪ lyric.txt", "✦ night_sky.png", "☆ summer.mp3", "♡ kirakira.app")

    private val SHAPES = listOf(
        HanabiStickerShape.HEART, HanabiStickerShape.STAR, HanabiStickerShape.SPARKLE,
        HanabiStickerShape.FLOWER, HanabiStickerShape.CLOUD, HanabiStickerShape.RIBBON, HanabiStickerShape.CAT,
    )
    private val STRIP_STYLES = HanabiStripStyle.values().toList()

    /** 各样式带子的粗细（占画面短边）：胶片要放得下齿孔与画面格，剪切线细。 */
    private fun stripThickness(style: HanabiStripStyle): Double = when (style) {
        HanabiStripStyle.FILM -> 0.075
        HanabiStripStyle.CUT -> 0.045
        HanabiStripStyle.LACE -> 0.06
    }

    /** 调色板颜色的粉彩版：往白里混，保持色相。 */
    fun pastel(color: Int, amount: Double = 0.45): Int {
        fun mix(a: Int, b: Int): Int = (a + (b - a) * amount).roundToInt().coerceIn(0, 255)
        return (mix((color shr 16) and 255, 255) shl 16) or
            (mix((color shr 8) and 255, 255) shl 8) or
            mix(color and 255, 255)
    }

    private val LATIN = Regex("^[A-Za-z0-9'’\\- ]+$")
    private val WORD_BREAK = Regex("[\\s,，。、!！?？—…·:：;；()（）\\[\\]【】\"'“”]+")

    /**
     * 一句里最像关键词的词（重复空心字、色带用）：很短的句子（≤ 5 个字）整句；
     * 否则取最长的词（2–10 个字），拉丁字母转大写（PV 里的英文装饰字都是大写）。
     */
    fun pickKeyword(line: HanabiLine?): String? {
        if (line == null) return null
        val text = line.text.trim()
        if (text.isEmpty()) return null
        val graphemes = HanabiText.splitGraphemes(text).filter { it.isNotBlank() }
        fun shout(word: String): String = if (LATIN.matches(word)) word.uppercase() else word
        if (graphemes.size in 2..5) return shout(text)
        var best: String? = null
        var bestLength = 0
        val parts = ArrayList<String>()
        for (w in line.words) if (w.text.isNotBlank()) parts += w.text
        if (parts.isEmpty()) {
            for (part in text.split(WORD_BREAK)) if (part.isNotBlank()) parts += part
        }
        for (part in parts) {
            val word = part.trim()
            if (word.isEmpty()) continue
            if (!HanabiText.isWordLike(word)) continue
            val len = HanabiText.splitGraphemes(word).size
            if (len !in 2..10) continue
            if (len > bestLength) {
                best = word
                bestLength = len
            }
        }
        return best?.let(::shout)
    }

    /** 挑配方：族偏好里避开上一个镜头的配方；间奏固定 bridge；数量为 0 时没有。 */
    private fun chooseRecipe(family: String, isBridge: Boolean, previous: Recipe?, random: () -> Double): Recipe {
        if (isBridge) return Recipe.BRIDGE
        val preferred = FAMILY_RECIPES[family] ?: listOf(Recipe.SCRAPBOOK, Recipe.STRIPS, Recipe.STICKERBOMB)
        val choices = preferred.filter { it != previous }
        val list = if (choices.isNotEmpty()) choices else preferred
        // 越靠前权重越大：权重 n, n-1, …, 1。
        val total = list.size * (list.size + 1) / 2.0
        var roll = random() * total
        for (index in list.indices) {
            roll -= (list.size - index).toDouble()
            if (roll < 0) return list[index]
        }
        return list[0]
    }

    /** 数量倍率下的件数：0 时 0，其余至少 [minimum]。 */
    private fun countOf(base: Double, amount: Double, minimum: Int = 1): Int =
        if (amount <= 0) 0 else max(minimum, Math.round(base * amount).toInt())

    // ─── 计划 ────────────────────────────────────────────────────────────

    /** 一个镜头的拼贴。确定性：同样的输入（含 seed）永远同样的件。 */
    fun plan(input: Input): Plan {
        if (input.amount <= 0) return Plan(null, emptyList())
        val random = HanabiRandom.rng("${input.seed}:collage")
        val recipe = if (input.isBridge && input.opening != null) {
            Recipe.OPENING
        } else {
            chooseRecipe(input.family, input.isBridge, input.previous, random)
        }
        val bounds = input.bounds
        val screen = input.screen
        val unit = input.unit
        val amount = input.amount
        val items = ArrayList<Item>(32)
        val exitAt = input.exitAt
        val exitDuration = input.exitDuration

        val candy = ArrayList<Int>(CANDY.size + 2)
        CANDY.forEach { candy += it }
        candy += pastel(input.palette.accent)
        candy += pastel(input.palette.sparks.getOrElse(1) { input.palette.accent })
        fun candyColor(): Int = candy[min(candy.size - 1, (random() * candy.size).toInt())]

        /** 画面左缘留给竖排跑马灯与画框朱印的宽度。 */
        val railGap = unit * 0.14
        val cx = bounds.x + bounds.width / 2
        val cy = bounds.y + bounds.height / 2
        val sx = screen.x + screen.width / 2
        fun clampX(x: Double, pad: Double): Double =
            HanabiEase.clamp(x, screen.x + railGap * 0.5 + pad, screen.x + screen.width - pad)
        fun clampY(y: Double, pad: Double): Double =
            HanabiEase.clamp(y, screen.y + pad, screen.y + screen.height - pad)
        fun signed(): Double = if (random() < 0.5) -1.0 else 1.0
        fun <T> pick(list: List<T>): T = list[min(list.size - 1, (random() * list.size).toInt())]

        val motifs = if (input.motifs.isNotEmpty()) input.motifs else listOf("HANABI", "花火")
        fun motif(): String = pick(motifs)

        fun sticker(
            shape: HanabiStickerShape,
            x: Double,
            y: Double,
            size: Double,
            delay: Double,
            front: Boolean = true,
            label: String? = null,
        ): Sticker = Sticker(
            shape = shape,
            x = clampX(x, size * 0.6),
            y = clampY(y, size * 0.6),
            size = size,
            rotation = (random() - 0.5) * 0.7,
            color = candyColor(),
            label = label,
            front = front,
            at = input.enterAt + delay,
            exitAt = exitAt,
            exitDuration = exitDuration,
        )

        /** 包围盒四角往外的落点（0=左上、1=右上、2=右下、3=左下）。 */
        fun corner(index: Int, out: Double): DoubleArray {
            val dx = if (index == 0 || index == 3) -1.0 else 1.0
            val dy = if (index < 2) -1.0 else 1.0
            return doubleArrayOf(
                (if (dx < 0) bounds.x else bounds.x + bounds.width) + dx * out,
                (if (dy < 0) bounds.y else bounds.y + bounds.height) + dy * out * 0.6,
            )
        }

        /** 一条斜跨画面的装饰带，摆在字组上方或下方（在字后面）。 */
        fun strip(style: HanabiStripStyle, side: Int, delay: Double): Strip {
            val thickness = max(if (style == HanabiStripStyle.CUT) 14.0 else 18.0, unit * stripThickness(style))
            val gap = unit * 0.05 + thickness / 2
            // 放不下就压回画面里（带子在字后面，压到字也不挡）。
            val y = clampY(if (side < 0) bounds.y - gap else bounds.y + bounds.height + gap, thickness)
            return Strip(
                style = style,
                x = sx,
                y = y,
                length = hypot(screen.width, screen.height) * 1.25,
                thickness = thickness,
                rotation = side * (0.06 + random() * 0.1),
                color = candyColor(),
                speed = signed() * unit * (if (style == HanabiStripStyle.FILM) 0.12 else 0.05) * (0.8 + random() * 0.4),
                from = if (signed() < 0) -1 else 1,
                at = input.enterAt + delay,
                exitAt = exitAt,
                exitDuration = exitDuration,
            )
        }

        fun echo(axis: HanabiEchoAxis, side: Int, alpha: Double): Echo? {
            val text = (input.keyword ?: motif()).trim()
            if (text.isEmpty()) return null
            val size = unit * (if (axis == HanabiEchoAxis.X) 0.13 else 0.11)
            if (axis == HanabiEchoAxis.X) {
                val y = if (side < 0) bounds.y - size * 0.75 else bounds.y + bounds.height + size * 0.75
                return Echo(
                    x = sx,
                    y = clampY(y, size * 0.5),
                    width = screen.width * 1.3,
                    height = size * 1.25,
                    rotation = (random() - 0.5) * 0.08,
                    text = text,
                    color = if (random() < 0.5) input.palette.paper else candyColor(),
                    size = size,
                    axis = axis,
                    speed = side * unit * 0.07,
                    alpha = alpha,
                    at = input.enterAt - 0.15,
                    exitAt = exitAt,
                    exitDuration = exitDuration,
                )
            }
            val width = size * max(1.0, text.length.toDouble()) * 0.9 + size * 0.4
            val free = (screen.width - bounds.width) / 2
            val raw = if (side < 0) bounds.x - width * 0.55 else bounds.x + bounds.width + width * 0.55
            // 两侧放不下就贴在画面边上（在字后面，淡）；左边让开竖排跑马灯与画框的朱印。
            val x = if (free > width * 0.6) raw else if (side < 0) Double.NEGATIVE_INFINITY else Double.POSITIVE_INFINITY
            return Echo(
                x = HanabiEase.clamp(
                    x,
                    screen.x + railGap + width * 0.5,
                    screen.x + screen.width - unit * 0.06 - width * 0.5,
                ),
                y = cy,
                width = width,
                height = screen.height * 1.3,
                rotation = 0.0,
                text = text,
                color = if (random() < 0.5) input.palette.paper else candyColor(),
                size = size,
                axis = axis,
                speed = side * unit * 0.06,
                alpha = alpha,
                at = input.enterAt - 0.15,
                exitAt = exitAt,
                exitDuration = exitDuration,
            )
        }

        fun patch(pad: Double, offset: Double, pattern: HanabiPatchPattern, delay: Double): Patch {
            val dark = input.block == null || input.block == BlockStyle.NONE ||
                input.block == BlockStyle.OUTLINE || input.block == BlockStyle.MARKER
            return Patch(
                x = cx + offset * signed(),
                y = cy + offset * signed() * 0.6,
                width = bounds.width + pad * 2,
                height = bounds.height + pad * 2,
                rotation = (random() - 0.5) * 0.09,
                color = if (dark) DEEP_CARD else candyColor(),
                pattern = pattern,
                dark = dark,
                at = input.enterAt + delay,
                exitAt = exitAt,
                exitDuration = exitDuration,
            )
        }

        fun tape(index: Int, delay: Double, around: HanabiTextLayout.Bounds): Tape {
            val length = unit * (0.12 + random() * 0.04)
            val x = if (index == 0 || index == 3) around.x else around.x + around.width
            val y = if (index < 2) around.y else around.y + around.height
            val diagonal = if (index == 0 || index == 2) -1.0 else 1.0
            return Tape(
                x = x,
                y = y,
                length = length,
                width = length * 0.3,
                rotation = diagonal * (0.62 + random() * 0.2),
                color = candyColor(),
                pattern = pick(listOf(HanabiTapePattern.STRIPE, HanabiTapePattern.DOT, HanabiTapePattern.CHECK)),
                at = input.enterAt + delay,
                exitAt = exitAt,
                exitDuration = exitDuration,
            )
        }

        fun label(delay: Double): Label {
            val size = max(12.0, unit * 0.026)
            val number = (input.shotNumber + 1).toString().padStart(2, '0')
            val text = if (random() < 0.5) {
                "No.$number"
            } else {
                "#$number ${pick(listOf("♪", "♡", "✦"))}"
            }
            val at = corner(3, size * 0.4)
            return Label(
                x = clampX(at[0] + size * 2.2, size * 3),
                y = clampY(at[1] + size * 0.9, size),
                text = text,
                color = candyColor(),
                size = size,
                rotation = (random() - 0.5) * 0.2,
                at = input.enterAt + delay,
                exitAt = exitAt,
                exitDuration = exitDuration,
            )
        }

        fun stickerSize(): Double = unit * (0.065 + random() * 0.04)

        when (recipe) {
            Recipe.SCRAPBOOK -> {
                val pad = unit * 0.045
                val card = patch(
                    pad, unit * 0.012,
                    pick(listOf(HanabiPatchPattern.GRID, HanabiPatchPattern.DOTS, HanabiPatchPattern.GINGHAM)),
                    -0.12,
                )
                items += patch(pad * 0.6, unit * 0.04, HanabiPatchPattern.PLAIN, -0.2)
                items += card
                val around = HanabiTextLayout.Bounds(
                    card.x - card.width / 2, card.y - card.height / 2, card.width, card.height,
                )
                val first = (random() * 2).toInt()
                items += tape(first, 0.05, around)
                items += tape(first + 2, 0.12, around)
                for (k in 0 until countOf(1.5, amount)) {
                    val at = corner((first + 1 + k * 2) % 4, unit * 0.03)
                    items += sticker(pick(SHAPES), at[0], at[1], stickerSize(), 0.25 + k * 0.1)
                }
                items += label(0.3)
            }

            Recipe.STRIPS -> {
                val side = if (random() < 0.5) -1 else 1
                // 两条不同样式的带子：一条在字上方、一条在字下方。
                val first = pick(STRIP_STYLES)
                items += strip(first, side, -0.1)
                if (amount >= 0.75) items += strip(pick(STRIP_STYLES.filter { it != first }), -side, 0.05)
                for (k in 0 until countOf(2.0, amount)) {
                    val at = corner((k * 2 + (if (side < 0) 1 else 0)) % 4, unit * 0.04)
                    val shape = if (k % 2 == 0) HanabiStickerShape.SPARKLE else HanabiStickerShape.STAR
                    items += sticker(shape, at[0], at[1], stickerSize() * 0.85, 0.2 + k * 0.12)
                }
            }

            Recipe.ECHO -> {
                val vertical = screen.width - bounds.width > unit * 0.5
                val axis = if (vertical) HanabiEchoAxis.Y else HanabiEchoAxis.X
                echo(axis, -1, 0.3)?.let { items += it }
                if (amount >= 0.75) echo(axis, 1, 0.3)?.let { items += it }
                val at = corner(1, unit * 0.04)
                items += sticker(HanabiStickerShape.BUBBLE, at[0], at[1], stickerSize() * 1.6, 0.3, true, pick(BUBBLE_LABELS))
            }

            Recipe.WINDOW -> {
                val pad = unit * 0.05
                val bar = max(16.0, unit * 0.04)
                val width = bounds.width + pad * 2
                val height = bounds.height + pad * 2 + bar
                items += Window(
                    x = cx,
                    y = cy - bar / 2,
                    width = width,
                    height = height,
                    rotation = (random() - 0.5) * 0.05,
                    bar = bar,
                    title = pick(WINDOW_TITLES),
                    at = input.enterAt - 0.18,
                    exitAt = exitAt,
                    exitDuration = exitDuration,
                )
                for (k in 0 until countOf(2.0, amount)) {
                    val at = corner(if (k == 0) 0 else 2, unit * 0.035)
                    items += sticker(pick(SHAPES), at[0], at[1], stickerSize(), 0.25 + k * 0.12)
                }
            }

            Recipe.STICKERBOMB -> {
                val count = countOf(4.0, amount, 2)
                for (k in 0 until count) {
                    val at = corner(k % 4, unit * (0.03 + 0.03 * (k / 4)))
                    val jitter = unit * 0.03
                    items += sticker(
                        pick(SHAPES),
                        at[0] + (random() - 0.5) * jitter,
                        at[1] + (random() - 0.5) * jitter,
                        stickerSize(),
                        0.15 + k * 0.08,
                    )
                }
                val at = corner((random() * 4).toInt() % 4, unit * 0.09)
                items += sticker(HanabiStickerShape.BUBBLE, at[0], at[1], stickerSize() * 1.5, 0.4, true, pick(BUBBLE_LABELS))
            }

            Recipe.QUIET -> {
                echo(HanabiEchoAxis.X, if (random() < 0.5) -1 else 1, 0.16)?.let { items += it }
                val at = corner((random() * 4).toInt() % 4, unit * 0.03)
                items += sticker(HanabiStickerShape.SPARKLE, at[0], at[1], stickerSize() * 0.7, 0.35)
            }

            Recipe.OPENING -> {
                // 歌曲开头的标题卡：一个糖果色小窗口，里面是曲名大字，下面挂艺人标签，四周贴纸；镜头结束前收起。
                val opening = input.opening!!
                val leaveAt = max(input.start + 1.2, input.end - 0.7)
                val leaveDuration = 0.5
                val titleLength = max(4, opening.title.length)
                val titleSize = min(unit * 0.11, screen.width * 0.5 / (titleLength * 0.62))
                val width = min(
                    screen.width * 0.72,
                    max(unit * 0.6, titleSize * opening.title.length * 0.7 + unit * 0.2),
                )
                val bar = max(16.0, unit * 0.045)
                val height = titleSize * 1.9 + bar + (if (opening.artist != null) unit * 0.06 else 0.0)
                val y = screen.y + screen.height * 0.42
                val at = input.start + 0.25
                items += Window(
                    x = sx, y = y, width = width, height = height, rotation = -0.02,
                    bar = bar, title = "♪ now playing",
                    at = at, exitAt = leaveAt, exitDuration = leaveDuration,
                )
                items += Headline(
                    x = sx,
                    y = y + bar / 2 - (if (opening.artist != null) unit * 0.02 else 0.0),
                    text = opening.title,
                    color = candyColor(),
                    size = titleSize,
                    rotation = -0.03,
                    at = at + 0.18,
                    exitAt = leaveAt,
                    exitDuration = leaveDuration,
                )
                if (opening.artist != null) {
                    items += Label(
                        x = sx,
                        y = y + height / 2 - unit * 0.045,
                        text = opening.artist,
                        color = candyColor(),
                        size = max(12.0, unit * 0.028),
                        rotation = 0.02,
                        at = at + 0.4,
                        exitAt = leaveAt,
                        exitDuration = leaveDuration,
                    )
                }
                val card = HanabiTextLayout.Bounds(sx - width / 2, y - height / 2, width, height)
                for (k in 0..3) {
                    val x = if (k == 0 || k == 3) card.x else card.x + card.width
                    val cornerY = if (k < 2) card.y else card.y + card.height
                    val shape = pick(
                        listOf(
                            HanabiStickerShape.HEART, HanabiStickerShape.STAR,
                            HanabiStickerShape.RIBBON, HanabiStickerShape.SPARKLE,
                        ),
                    )
                    items += Sticker(
                        shape = shape,
                        x = x,
                        y = cornerY,
                        size = unit * 0.075,
                        rotation = (random() - 0.5) * 0.7,
                        color = candyColor(),
                        label = null,
                        front = true,
                        at = at + 0.3 + k * 0.08,
                        exitAt = leaveAt,
                        exitDuration = leaveDuration,
                    )
                }
                val floaters = countOf(5.0, amount, 2)
                for (k in 0 until floaters) {
                    items += Floater(
                        shape = pick(
                            listOf(HanabiStickerShape.HEART, HanabiStickerShape.STAR, HanabiStickerShape.SPARKLE),
                        ),
                        x = screen.x + screen.width * (0.1 + random() * 0.8),
                        y = screen.y + screen.height * 1.08,
                        rise = screen.height * (1.25 + random() * 0.3),
                        size = unit * (0.045 + random() * 0.04),
                        color = candyColor(),
                        at = input.start + 0.6 + (k.toDouble() / floaters) * max(0.5, input.end - input.start - 1.5),
                        sway = unit * (0.02 + random() * 0.03),
                        duration = 3.4 + random() * 1.4,
                    )
                }
            }

            Recipe.BRIDGE -> {
                val film = strip(HanabiStripStyle.FILM, 1, 0.0)
                items += Strip(
                    style = film.style,
                    x = film.x,
                    y = screen.y + screen.height * (0.62 + random() * 0.12),
                    length = film.length,
                    thickness = film.thickness,
                    rotation = film.rotation,
                    color = film.color,
                    speed = film.speed,
                    from = film.from,
                    at = input.start + 0.1,
                    exitAt = film.exitAt,
                    exitDuration = film.exitDuration,
                )
                val floaters = countOf(7.0, amount, 3)
                val span = max(0.5, input.end - input.start)
                for (k in 0 until floaters) {
                    val at = input.start + (k.toDouble() / floaters) * span * 0.8 + random() * 0.3
                    items += Floater(
                        shape = pick(
                            listOf(
                                HanabiStickerShape.HEART, HanabiStickerShape.STAR,
                                HanabiStickerShape.SPARKLE, HanabiStickerShape.FLOWER,
                            ),
                        ),
                        x = screen.x + screen.width * (0.08 + random() * 0.84),
                        y = screen.y + screen.height * 1.08,
                        rise = screen.height * (1.25 + random() * 0.3),
                        size = unit * (0.05 + random() * 0.05),
                        color = candyColor(),
                        at = at,
                        sway = unit * (0.02 + random() * 0.03),
                        duration = 3.2 + random() * 1.6,
                    )
                }
            }
        }

        // 图标贴纸：主烟花开花的一瞬（间奏的连发隔一发一个，最多 5 个）。开场标题卡占着画面中间，那个镜头不放。
        val icons = input.icons.ifEmpty { listOf("flower") }
        var iconTurn = (random() * icons.size).toInt() % icons.size
        fun nextIcon(): String = icons[iconTurn++ % icons.size]
        val mains = input.bursts
        val popped = when {
            recipe == Recipe.OPENING -> emptyList()
            input.isBridge -> mains.filterIndexed { index, _ -> index % 2 == 0 }.take(5)
            else -> mains.take(1)
        }
        for (burst in popped) {
            if (random() > min(1.0, 0.55 + 0.35 * amount)) continue
            val size = unit * (if (input.isBridge) 0.1 else 0.115) * (0.9 + random() * 0.25)
            // 按图标弹出之后那一刻的画面算：镜头还在落下时，按定格画面算的位置可能还在画面上方。
            val view = input.screenAt?.invoke(burst.at + 0.35) ?: screen
            val halfWidth = size * 0.6
            val left = view.x + railGap * 0.5 + halfWidth
            val right = view.x + view.width - halfWidth - size * 0.3
            val top = view.y + size * 0.8
            val bottom = view.y + view.height * 0.8
            // 不压字：先试字组左右两侧（靠烟花那一边优先）、齐字组上缘，再试字组正上方；都放不下才夹回画面里。
            val preferRight = if (input.isBridge) burst.x > sx else burst.x >= cx
            val radius = burst.spec.radius * unit * burst.scale
            fun beside(dir: Int): DoubleArray = doubleArrayOf(
                if (dir > 0) bounds.x + bounds.width + halfWidth + size * 0.3 else bounds.x - halfWidth - size * 0.3,
                bounds.y + size * 0.2,
            )
            val candidates: List<DoubleArray> = if (input.isBridge) {
                listOf(doubleArrayOf(burst.x + (if (preferRight) 1 else -1) * radius * 0.45, burst.y - radius * 0.35))
            } else {
                listOf(
                    beside(if (preferRight) 1 else -1),
                    beside(if (preferRight) -1 else 1),
                    doubleArrayOf(cx + (random() - 0.5) * bounds.width * 0.3, bounds.y - size * 0.75),
                )
            }
            fun fits(p: DoubleArray): Boolean = p[0] >= left && p[0] <= right && p[1] >= top && p[1] <= bottom
            val spot = candidates.firstOrNull(::fits) ?: candidates[0]
            items += Pop(
                icon = nextIcon(),
                x = HanabiEase.clamp(spot[0], left, max(left, right)),
                y = HanabiEase.clamp(spot[1], top, max(top, bottom)),
                color = pick(ICON_INKS.toList()),
                size = size,
                rotation = (if (preferRight) 1 else -1) * (0.08 + random() * 0.18),
                at = burst.at + 0.04,
                duration = 1.3,
            )
        }

        // 升空的小图标：只跟主烟花的尾迹，最多两条。
        for (launch in input.launches.take(2)) {
            if (random() > 0.45 + 0.25 * amount) continue
            items += Whoosh(
                icon = nextIcon(),
                fromX = launch.fromX,
                fromY = launch.fromY,
                toX = launch.toX,
                toY = launch.toY,
                color = pick(ICON_INKS.toList()),
                size = max(18.0, unit * 0.055),
                at = launch.at,
                duration = launch.duration,
            )
        }

        return Plan(recipe, items)
    }
}
