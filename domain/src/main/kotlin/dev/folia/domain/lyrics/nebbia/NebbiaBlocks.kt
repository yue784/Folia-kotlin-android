package dev.folia.domain.lyrics.nebbia

import kotlin.math.max

/**
 * 上游 `src/components/visualizer/nebbia/nebbiaBlocks.ts` 的移植：按「字数 + 时长」给词打分，
 * 分最高的是主词（hero）放大，次高的是副主词（semi）略大，单字虚词缩小；词多的句子把相邻词并成块。
 * 块可以横排或竖排量尺寸（竖排时中日文逐字往下，拉丁词整个转 90°）。坐标单位都是基准字号 1。
 */
object NebbiaBlocks {

    private val CJK = Regex("[\u3040-\u30FF\u3400-\u9FFF\uF900-\uFAFF\uAC00-\uD7AF]")
    private val PUNCT = Regex("^[，。、！？!?,.・…]$")
    private val TURN_IN_VERTICAL = Regex("[\u30FC\u2014\uFF5E\u301C\u2026\\-]")
    private val KATAKANA = Regex("^[\u30A0-\u30FF]$")
    private val PARTICLES: Set<Char> =
        "的了着过吗呢吧啊呀嘛之与和是也都就还又被把给のがをにはへとでやもねよなかしてたっ".toSet()

    enum class Role { HERO, SEMI, SUPPORT, PARTICLE }

    val ROLE_SCALE: Map<Role, Double> = mapOf(
        Role.HERO to 2.0, Role.SEMI to 1.35, Role.SUPPORT to 1.0, Role.PARTICLE to 0.78,
    )

    /** 快歌的主次差小一点，读起来更稳。 */
    val ROLE_SCALE_FAST: Map<Role, Double> = mapOf(
        Role.HERO to 1.55, Role.SEMI to 1.18, Role.SUPPORT to 1.0, Role.PARTICLE to 0.85,
    )

    /** 同一行（列）里词与词之间、行与行之间的空。 */
    const val FLOW_GAP = 0.3
    const val STACK_GAP = 0.32

    fun isWideChar(ch: String): Boolean = Regex("[\u3000-\u9FFF\uFF00-\uFFEF]").containsMatchIn(ch)

    /** 横排时一个字占的宽度（× 字号）。 */
    fun advanceOf(ch: String): Double = when {
        ch.startsWith("icon:") -> 1.1
        ch == " " -> 0.32
        Regex("[，。、・．]").containsMatchIn(ch) -> 0.5
        isWideChar(ch) -> 1.0
        Regex("[il.,'!|:;]").containsMatchIn(ch) -> 0.3
        Regex("[mwMW]").containsMatchIn(ch) -> 0.72
        else -> 0.5
    }

    /** 标点粘到前一个词上；分词器把一串片假名切开的再并回去。 */
    fun mergeWords(chars: List<NebbiaChar>, words: List<List<Int>>): List<List<Int>> {
        fun isKata(w: List<Int>) = w.all { KATAKANA.matches(chars[it].ch) }
        val out = ArrayList<List<Int>>()
        for (w in words) {
            val last = out.lastOrNull()
            val punctuated = w.all { PUNCT.matches(chars[it].ch) }
            val joinedKana = last != null && isKata(w) && isKata(last) && w.first() == last.last() + 1
            if (last != null && (punctuated || joinedKana)) {
                out[out.size - 1] = last + w
            } else {
                out.add(w.toList())
            }
        }
        return out
    }

    // 商籁同款打分：字数（最多 8）× 14 + 时长（最多 2.5 秒）× 18
    private fun scoreWord(chars: List<NebbiaChar>, w: List<Int>): Double {
        val len = w.count { chars[it].ch.isNotBlank() }
        val t0 = chars[w.first()].t
        val last = chars[w.last()]
        return minOf(len, 8) * 14.0 + clamp(last.t + last.d - t0, 0.0, 2.5) * 18.0
    }

    /** 每个词的角色：主词一个；词数 ≥ 4 时挑一个离主词至少隔一个词、分数 ≥ 主词 35% 的副主词；单字虚词缩小。 */
    fun assignRoles(chars: List<NebbiaChar>, words: List<List<Int>>): List<Role> {
        val scores = words.map { scoreWord(chars, it) }
        var hero = 0
        scores.forEachIndexed { i, s -> if (s > scores[hero]) hero = i }
        var semi = -1
        if (words.size >= 4) {
            words.forEachIndexed { i, w ->
                if (i == hero || kotlin.math.abs(i - hero) < 2 || w.size < 2 || scores[i] < scores[hero] * 0.35) return@forEachIndexed
                if (semi < 0 || scores[i] > scores[semi]) semi = i
            }
        }
        return words.mapIndexed { i, w ->
            when {
                i == hero && words.size > 1 -> Role.HERO
                i == semi -> Role.SEMI
                w.size == 1 && PARTICLES.contains(chars[w.first()].ch.singleOrNull().orZero()) -> Role.PARTICLE
                else -> Role.SUPPORT
            }
        }
    }

    private fun Char?.orZero(): Char = this ?: '\u0000'

    data class BlockWord(val idx: List<Int>, val scale: Double, val cjk: Boolean)
    data class Block(val role: Role, val words: List<BlockWord>)

    private fun isCjkWord(chars: List<NebbiaChar>, w: List<Int>) =
        w.all { CJK.containsMatchIn(chars[it].ch) || PUNCT.matches(chars[it].ch) }

    /** 把词并成至多 [maxBlocks] 块：虚词先并到前一块；还多就把相邻、都不是主次词、合起来最短的两块并起来。 */
    fun makeBlocks(
        chars: List<NebbiaChar>,
        words: List<List<Int>>,
        roles: List<Role>,
        scales: Map<Role, Double>,
        maxBlocks: Int,
    ): List<Block> {
        val blocks = ArrayList<Block>()
        words.forEachIndexed { i, w ->
            val role = roles[i]
            val word = BlockWord(w, scales.getValue(role), isCjkWord(chars, w))
            val last = blocks.lastOrNull()
            if (role == Role.PARTICLE && last != null && last.role != Role.HERO && last.role != Role.SEMI) {
                blocks[blocks.size - 1] = last.copy(words = last.words + word)
            } else {
                blocks.add(Block(role, listOf(word)))
            }
        }
        fun len(b: Block) = b.words.sumOf { it.idx.size }
        fun strong(b: Block) = b.role == Role.HERO || b.role == Role.SEMI
        while (blocks.size > maxBlocks) {
            var bi = -1
            var best = Int.MAX_VALUE
            for (i in 0 until blocks.size - 1) {
                if (strong(blocks[i]) || strong(blocks[i + 1])) continue
                val l = len(blocks[i]) + len(blocks[i + 1])
                if (l < best) {
                    best = l
                    bi = i
                }
            }
            if (bi < 0) break
            blocks[bi] = Block(Role.SUPPORT, blocks[bi].words + blocks[bi + 1].words)
            blocks.removeAt(bi + 1)
        }
        return blocks
    }

    data class MeasureItem(val k: Int, val off: Double, val s: Double, val rot: Double, val punct: Boolean)
    data class Measured(val dir: Char, val items: List<MeasureItem>, val w: Double, val h: Double)
    data class PlacedItem(val k: Int, val x: Double, val y: Double, val s: Double, val rot: Double)

    private fun gapOf(a: BlockWord, b: BlockWord) = if (a.cjk && b.cjk) 0.04 else 0.24

    /** 笔画多的字单独放大（10 笔起，19 笔以上到 1.25 倍），字号小也看得清；本来就大的词放大得少。 */
    fun complexScale(ch: String, scale: Double, strokes: NebbiaStrokeCount): Double {
        val n = strokes.count(ch)
        return 1.0 + 0.25 * clamp((n - 9) / 10.0, 0.0, 1.0) / max(1.0, scale)
    }

    /** 量一块：'h' 横排，'v' 竖排。[items] 是沿排列方向各字的偏移。 */
    fun measureBlock(
        block: Block,
        chars: List<NebbiaChar>,
        dir: Char,
        strokes: NebbiaStrokeCount,
    ): Measured {
        val items = ArrayList<MeasureItem>()
        var pen = 0.0
        var thick = 0.0
        block.words.forEachIndexed { wi, w ->
            if (wi > 0) {
                pen += gapOf(block.words[wi - 1], w) * (if (dir == 'v' && w.cjk) 0.0 else 1.0)
            }
            for (k in w.idx) {
                val ch = chars[k].ch
                val vertCjk = dir == 'v' && w.cjk
                val a = if (vertCjk) {
                    if (PUNCT.matches(ch)) 0.55 else 1.02
                } else {
                    advanceOf(ch)
                }
                val rot = if (dir == 'v' && (!w.cjk || TURN_IN_VERTICAL.containsMatchIn(ch))) {
                    Math.PI / 2
                } else {
                    0.0
                }
                val s = w.scale * (if (w.cjk) complexScale(ch, w.scale, strokes) else 1.0)
                items.add(MeasureItem(k, pen + a * s / 2, s, rot, vertCjk && PUNCT.matches(ch)))
                pen += a * s
                thick = max(thick, s)
            }
        }
        return if (dir == 'h') Measured('h', items, pen, thick) else Measured('v', items, thick, pen)
    }

    /** 量好的块放到中心 (cx, cy)：横排底边对齐，竖排中线对齐，竖排的句读点放在格子右上。 */
    fun emitBlock(m: Measured, cx: Double, cy: Double, out: MutableList<PlacedItem>) {
        for (it in m.items) {
            if (m.dir == 'h') {
                out.add(PlacedItem(it.k, cx - m.w / 2 + it.off, cy + m.h / 2 - it.s / 2, it.s, 0.0))
            } else {
                out.add(
                    PlacedItem(
                        k = it.k,
                        x = cx + (if (it.punct) it.s * 0.3 else 0.0),
                        y = cy - m.h / 2 + it.off - (if (it.punct) it.s * 0.2 else 0.0),
                        s = it.s,
                        rot = it.rot,
                    ),
                )
            }
        }
    }

    fun hasTurned(m: Measured): Int = if (m.items.any { it.rot != 0.0 }) 1 else 0

    private fun clamp(value: Double, min: Double, max: Double): Double =
        kotlin.math.max(min, kotlin.math.min(max, value))
}
