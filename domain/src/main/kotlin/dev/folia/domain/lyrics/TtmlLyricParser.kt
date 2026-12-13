package dev.folia.domain.lyrics

import java.io.StringReader
import javax.xml.parsers.DocumentBuilderFactory
import org.w3c.dom.Element
import org.w3c.dom.Node
import org.xml.sax.InputSource

/**
 * TTML 歌词解析（Apple Music 风格的逐字歌词常用此格式）。
 *
 * 说明：上游用 `@applemusic-like-lyrics/ttml`（第三方库）解析，本模块无法引入该依赖，
 * 这里按 **TTML 计时文本核心**自行解析：每个 `<p begin end>` 为一行、其下 `<span begin end>`
 * 为逐字。这是 W3C TTML 的标准结构，不是臆造的私有约定；TTML 的其余扩展（ruby、背景样式等）
 * 与歌词时间轴无关，未处理。解析失败一律返回空结果，不抛异常。
 *
 * 逐字时间的关键约定：**`<span>` 的 `end` 可以缺省**（Apple 的文件几乎都只写 `begin`，
 * 结束时间由下一个 span 隐含）。缺省时必须按「下一个字的开始 → 行尾」补出来，
 * 否则每个字都成了零时长窗口：逐字高亮只闪一下，而整行的「最后一个字唱完」会退化成
 * 「最后一个字开始唱」，退场因此提前到还没唱完的时候——表现就是字被直接甩飞。
 */
internal object TtmlLyricParser {

    /** 没有 `<p end>`、也没有下一行时，给这一行一个合理的默认停留。 */
    private const val DEFAULT_LINE_MS = 5_000L

    private class WordDraft(val text: String, val startMs: Long, val endMs: Long?)

    private class LineDraft(
        val startMs: Long,
        /** `<p end>`（或 `begin + dur`）；缺省为 null，交给下一行补。 */
        val endMs: Long?,
        val text: String,
        val words: List<WordDraft>,
        val songPart: String?,
    )

    fun parse(content: String): ParsedLyrics {
        val document = runCatching {
            val factory = DocumentBuilderFactory.newInstance().apply {
                isNamespaceAware = true
                // 不联网取值，避免解析外部实体。
                setFeature("http://apache.org/xml/features/disallow-doctype-decl", true)
            }
            factory.newDocumentBuilder()
                .parse(InputSource(StringReader(content.removePrefix("\uFEFF"))))
        }.getOrNull() ?: return ParsedLyrics(emptyList(), false)

        val paragraphs = ArrayList<Element>()
        collectByLocalName(document.documentElement, "p", paragraphs)

        val drafts = paragraphs.mapNotNull { p ->
            val startMs = parseTtmlTime(p.getAttribute("begin")) ?: return@mapNotNull null
            val text = p.textContent.orEmpty().replace(Regex("\\s+"), " ").trim()
            if (text.isEmpty()) return@mapNotNull null

            val spans = ArrayList<WordDraft>()
            collectWordSpans(p, spans)

            LineDraft(
                startMs = startMs,
                endMs = elementEnd(p),
                text = text,
                words = spans.sortedBy { it.startMs },
                songPart = songPartOf(p),
            )
        }.sortedBy { it.startMs }

        val lines = drafts.mapIndexed { index, draft ->
            // 行尾：显式 end 优先；没有就用下一行的开始；两者都没有时按最后一个字兜底。
            val nextStart = drafts.getOrNull(index + 1)?.startMs
            val hasBoundary = draft.endMs != null || nextStart != null
            val provisionalEnd = maxOf(
                draft.endMs ?: nextStart ?: (draft.startMs + DEFAULT_LINE_MS),
                draft.startMs + 1,
            )

            val words = ArrayList<ParsedLyricWord>(draft.words.size)
            draft.words.forEachIndexed { i, word ->
                // 缺省 end：下一个字的开始 → 行尾；再夹在行尾之内，避免坏数据把行拉长。
                val inferred = draft.words.getOrNull(i + 1)?.startMs ?: provisionalEnd
                val rawEnd = word.endMs ?: inferred
                val end = maxOf(minOf(rawEnd, provisionalEnd).coerceAtLeast(word.startMs), word.startMs + 1)
                words += ParsedLyricWord(word.text, word.startMs, end)
            }
            // 没有段落边界可依时，别让整行凭空多停留 5 秒：用最后一个字自己的结束时刻。
            val lineEnd = if (hasBoundary) provisionalEnd else {
                maxOf(words.lastOrNull()?.endMs ?: provisionalEnd, draft.startMs + 1)
            }

            // 词与正文对不上（同一个 <p> 里混了翻译 / 罗马音）时退回整行均分：
            // 宁可不要逐字，也不要把时间轴按错误的字位切开。
            val joined = words.joinToString("") { it.text }.filterNot { it.isWhitespace() }
            val plain = draft.text.filterNot { it.isWhitespace() }
            val timedWords = if (words.isNotEmpty() && joined == plain) {
                words
            } else {
                LyricTiming.buildTimedWords(draft.text, draft.startMs, lineEnd)
            }

            ParsedLyricLine(
                startMs = draft.startMs,
                endMs = maxOf(lineEnd, timedWords.lastOrNull()?.endMs ?: lineEnd),
                text = draft.text,
                words = timedWords,
                songPart = draft.songPart,
                isChorus = draft.songPart?.trim()?.lowercase() == "chorus",
            )
        }

        return ParsedLyrics(lines = lines, isWordByWord = lines.any { it.words.isNotEmpty() })
    }

    /** 收集逐字 span：带 `begin` 的 span 就是一个字 / 词；没带 `begin` 的只往下找。 */
    private fun collectWordSpans(node: Node, out: MutableList<WordDraft>) {
        val children = node.childNodes
        for (i in 0 until children.length) {
            val child = children.item(i)
            if (child.nodeType != Node.ELEMENT_NODE) continue
            val element = child as? Element ?: continue
            val isSpan = element.localName.equals("span", ignoreCase = true) ||
                element.nodeName.equals("span", ignoreCase = true)
            val start = if (isSpan) parseTtmlTime(element.getAttribute("begin")) else null
            val text = element.textContent.orEmpty()
            if (start != null) {
                if (text.isNotEmpty()) out += WordDraft(text, start, elementEnd(element))
            } else {
                // 包裹层（div / 不带时间的 span）继续往里找。
                collectWordSpans(element, out)
            }
        }
    }

    /** 元素的结束时刻：`end` 属性优先，其次 `begin + dur`。 */
    private fun elementEnd(element: Element): Long? {
        parseTtmlTime(element.getAttribute("end"))?.let { return it }
        val begin = parseTtmlTime(element.getAttribute("begin")) ?: return null
        val dur = parseTtmlTime(element.getAttribute("dur")) ?: return null
        return begin + dur
    }

    private fun songPartOf(p: Element): String? {
        // 段落标记（上游 `ttmlConversion.ts:145-192`）：songPart == "chorus" 置 isChorus。
        // 属性按 localName 匹配（itunes:songPart / folia:songPart 等命名空间变体都认）。
        val attrs = p.attributes ?: return null
        for (k in 0 until attrs.length) {
            val attr = attrs.item(k) as? org.w3c.dom.Attr ?: continue
            if (attr.localName.equals("songPart", ignoreCase = true)) {
                return attr.value.trim().takeIf { it.isNotEmpty() }
            }
        }
        return null
    }

    private fun collectByLocalName(node: Node, localName: String, out: MutableList<Element>) {
        if (node.nodeType == Node.ELEMENT_NODE) {
            val element = node as Element
            if (element.localName.equals(localName, ignoreCase = true) ||
                (!element.hasAttributes() && element.nodeName.equals(localName, ignoreCase = true))
            ) {
                out.add(element)
            }
        }
        val children = node.childNodes
        for (i in 0 until children.length) {
            collectByLocalName(children.item(i), localName, out)
        }
    }

    /** TTML 时间表达式：`hh:mm:ss.mmm` / `mm:ss.mmm` / `ss.mmm`（可带 s/ms/m/h 单位）。 */
    private fun parseTtmlTime(raw: String?): Long? {
        val value = raw?.trim().orEmpty()
        if (value.isEmpty()) return null

        val withUnit = Regex("^(\\d+(?:\\.\\d+)?)(ms|h|m|s|f|t)$").matchEntire(value)
        if (withUnit != null) {
            val number = withUnit.groupValues[1].toDoubleOrNull() ?: return null
            return when (withUnit.groupValues[2]) {
                "ms" -> number.toLong()
                "s" -> (number * 1000).toLong()
                "m" -> (number * 60_000).toLong()
                "h" -> (number * 3_600_000).toLong()
                else -> null // 帧/滴答需要 frameRate 上下文，不处理
            }
        }

        val parts = value.split(":")
        val seconds = when (parts.size) {
            3 -> parts[0].toLong() * 3600 + parts[1].toLong() * 60 + parts[2].toDouble()
            2 -> parts[0].toLong() * 60 + parts[1].toDouble()
            1 -> parts[0].toDoubleOrNull() ?: return null
            else -> return null
        }
        return (seconds * 1000).toLong()
    }
}
