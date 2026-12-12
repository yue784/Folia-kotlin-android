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
 */
internal object TtmlLyricParser {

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

        val lines = paragraphs.mapNotNull { p ->
            val startMs = parseTtmlTime(p.getAttribute("begin")) ?: return@mapNotNull null
            val endMs = parseTtmlTime(p.getAttribute("end"))
            val text = p.textContent.orEmpty().replace(Regex("\\s+"), " ").trim()
            if (text.isEmpty()) return@mapNotNull null

            val words = ArrayList<ParsedLyricWord>()
            val children = p.childNodes
            for (i in 0 until children.length) {
                val node = children.item(i)
                if (node.nodeType != Node.ELEMENT_NODE) continue
                val element = node as? Element ?: continue
                if (!element.localName.equals("span", ignoreCase = true)) continue
                val wStart = parseTtmlTime(element.getAttribute("begin")) ?: continue
                val wEnd = parseTtmlTime(element.getAttribute("end"))
                val wText = element.textContent.orEmpty()
                if (wText.isEmpty()) continue
                words.add(ParsedLyricWord(wText, wStart, wEnd ?: wStart))
            }

            val lineEnd = maxOf(endMs ?: words.lastOrNull()?.endMs ?: (startMs + 5_000), startMs + 1)
            // 段落标记（上游 `ttmlConversion.ts:145-192`）：songPart == "chorus" 置 isChorus。
            // 属性按 localName 匹配（itunes:songPart / folia:songPart 等命名空间变体都认）。
            val songPart = p.attributes?.let { attrs ->
                var found: String? = null
                for (k in 0 until attrs.length) {
                    val attr = attrs.item(k) as? org.w3c.dom.Attr ?: continue
                    if (attr.localName.equals("songPart", ignoreCase = true)) {
                        found = attr.value
                        break
                    }
                }
                found?.trim()?.takeIf { it.isNotEmpty() }
            }
            ParsedLyricLine(
                startMs = startMs,
                endMs = lineEnd,
                text = text,
                words = words.ifEmpty { LyricTiming.buildTimedWords(text, startMs, lineEnd) },
                songPart = songPart,
                isChorus = songPart?.trim()?.lowercase() == "chorus",
            )
        }.sortedBy { it.startMs }

        return ParsedLyrics(lines = lines, isWordByWord = lines.any { it.words.isNotEmpty() })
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
