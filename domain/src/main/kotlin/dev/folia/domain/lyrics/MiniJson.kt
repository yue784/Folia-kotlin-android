package dev.folia.domain.lyrics

/**
 * 极小的 JSON 解析器（只服务 `LyricParsers` 的 KRC `[language:...]` 内嵌歌词容器）。
 *
 * domain 是纯 Kotlin 模块，不依赖 `org.json`（Android 才有）也不引第三方 JSON 库；
 * 这里支持的正是标准 JSON 的子集：对象 / 数组 / 字符串（含转义与 `\uXXXX`）/ 数字 / 布尔 / null。
 */
object MiniJson {

    fun parse(text: String): Any? {
        val parser = Parser(text)
        parser.skipWhitespace()
        val value = parser.readValue()
        parser.skipWhitespace()
        if (!parser.atEnd()) error("JSON 末尾有多余内容")
        return value
    }

    private class Parser(private val source: String) {
        private var index = 0

        fun atEnd(): Boolean = index >= source.length

        fun skipWhitespace() {
            while (index < source.length && source[index].isWhitespace()) index++
        }

        fun readValue(): Any? {
            skipWhitespace()
            if (atEnd()) error("JSON 意外结束")
            return when (val ch = source[index]) {
                '{' -> readObject()
                '[' -> readArray()
                '"' -> readString()
                't' -> readLiteral("true", true)
                'f' -> readLiteral("false", false)
                'n' -> readLiteral("null", null)
                else -> if (ch == '-' || ch.isDigit()) readNumber() else error("JSON 非法字符 '$ch'")
            }
        }

        private fun expect(ch: Char) {
            if (atEnd() || source[index] != ch) error("JSON 期望 '$ch'")
            index++
        }

        private fun readLiteral(literal: String, value: Any?): Any? {
            if (!source.startsWith(literal, index)) error("JSON 非法字面量")
            index += literal.length
            return value
        }

        private fun readObject(): Map<String, Any?> {
            expect('{')
            val out = LinkedHashMap<String, Any?>()
            skipWhitespace()
            if (!atEnd() && source[index] == '}') {
                index++
                return out
            }
            while (true) {
                skipWhitespace()
                if (atEnd() || source[index] != '"') error("JSON 对象的键必须是字符串")
                val key = readString()
                skipWhitespace()
                expect(':')
                out[key] = readValue()
                skipWhitespace()
                if (atEnd()) error("JSON 对象未闭合")
                when (source[index]) {
                    ',' -> index++
                    '}' -> {
                        index++
                        return out
                    }
                    else -> error("JSON 对象分隔符非法")
                }
            }
        }

        private fun readArray(): List<Any?> {
            expect('[')
            val out = ArrayList<Any?>()
            skipWhitespace()
            if (!atEnd() && source[index] == ']') {
                index++
                return out
            }
            while (true) {
                out += readValue()
                skipWhitespace()
                if (atEnd()) error("JSON 数组未闭合")
                when (source[index]) {
                    ',' -> index++
                    ']' -> {
                        index++
                        return out
                    }
                    else -> error("JSON 数组分隔符非法")
                }
            }
        }

        private fun readString(): String {
            expect('"')
            val out = StringBuilder()
            while (true) {
                if (atEnd()) error("JSON 字符串未闭合")
                val ch = source[index++]
                when (ch) {
                    '"' -> return out.toString()
                    '\\' -> {
                        if (atEnd()) error("JSON 转义未完成")
                        when (val escaped = source[index++]) {
                            '"' -> out.append('"')
                            '\\' -> out.append('\\')
                            '/' -> out.append('/')
                            'b' -> out.append('\b')
                            'f' -> out.append('\u000C')
                            'n' -> out.append('\n')
                            'r' -> out.append('\r')
                            't' -> out.append('\t')
                            'u' -> {
                                if (index + 4 > source.length) error("JSON \\u 转义无效")
                                val hex = source.substring(index, index + 4)
                                index += 4
                                out.append(hex.toInt(16).toChar())
                            }
                            else -> error("JSON 未知转义 '\\$escaped'")
                        }
                    }
                    else -> out.append(ch)
                }
            }
        }

        private fun readNumber(): Number {
            val start = index
            if (source[index] == '-') index++
            while (index < source.length && source[index].isDigit()) index++
            var isFloat = false
            if (index < source.length && source[index] == '.') {
                isFloat = true
                index++
                while (index < source.length && source[index].isDigit()) index++
            }
            if (index < source.length && (source[index] == 'e' || source[index] == 'E')) {
                isFloat = true
                index++
                if (index < source.length && (source[index] == '+' || source[index] == '-')) index++
                while (index < source.length && source[index].isDigit()) index++
            }
            val raw = source.substring(start, index)
            return if (isFloat) raw.toDouble() else raw.toLongOrNull() ?: raw.toDouble()
        }
    }
}

/** 最小 JSON 编码器：只覆盖设置值会出现的类型（对象 / 数组 / 字符串 / 数字 / 布尔 / null）。 */
object MiniJsonWriter {
    fun stringify(value: Any?): String {
        val out = StringBuilder()
        write(out, value)
        return out.toString()
    }

    private fun write(out: StringBuilder, value: Any?) {
        when (value) {
            null -> out.append("null")
            is Boolean -> out.append(if (value) "true" else "false")
            is String -> writeString(out, value)
            is Number -> {
                val d = value.toDouble()
                if (!d.isFinite()) {
                    out.append("null")
                } else {
                    out.append(value.toString())
                }
            }
            is Map<*, *> -> {
                out.append('{')
                var first = true
                for ((key, item) in value) {
                    if (!first) out.append(',')
                    first = false
                    writeString(out, key.toString())
                    out.append(':')
                    write(out, item)
                }
                out.append('}')
            }
            is Iterable<*> -> {
                out.append('[')
                var first = true
                for (item in value) {
                    if (!first) out.append(',')
                    first = false
                    write(out, item)
                }
                out.append(']')
            }
            else -> writeString(out, value.toString())
        }
    }

    private fun writeString(out: StringBuilder, text: String) {
        out.append('"')
        for (ch in text) {
            when (ch) {
                '"' -> out.append("\\\"")
                '\\' -> out.append("\\\\")
                '\n' -> out.append("\\n")
                '\r' -> out.append("\\r")
                '\t' -> out.append("\\t")
                '\b' -> out.append("\\b")
                '\u000C' -> out.append("\\f")
                else -> {
                    if (ch < ' ') {
                        out.append("\\u")
                        out.append(ch.code.toString(16).padStart(4, '0'))
                    } else {
                        out.append(ch)
                    }
                }
            }
        }
        out.append('"')
    }
}
