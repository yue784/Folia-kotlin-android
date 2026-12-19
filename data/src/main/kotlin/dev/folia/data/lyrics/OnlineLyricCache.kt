package dev.folia.data.lyrics

import android.content.Context
import dev.folia.domain.lyrics.ParsedLyricLine
import dev.folia.domain.lyrics.ParsedLyricWord
import dev.folia.domain.lyrics.ParsedLyrics
import dev.folia.domain.model.OnlineLyricsResult
import dev.folia.domain.model.TimedLine
import dev.folia.domain.lyrics.toTimedLines
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest

/**
 * 在线歌词的磁盘缓存（`filesDir/lyric-cache/<sha256>.json`）。
 *
 * 对应上游「先读缓存再后台刷新」：`OnlineMusicRepository` 命中时立刻返回，刷新写回缓存；
 * 缓存保存完整 [OnlineLyricsResult]（逐字 words / 翻译 / 罗马音 / 纯音乐标记 / 来源平台），
 * 下次播放同一首或同一次本地匹配直接命中。
 */
class OnlineLyricCache(context: Context) {

    private val dir = File(context.filesDir, "lyric-cache")

    fun read(key: String): OnlineLyricsResult? {
        val file = fileOf(key)
        if (!file.isFile) return null
        return runCatching {
            val root = JSONObject(file.readText(Charsets.UTF_8))
            val parsed = root.optJSONObject("parsed")?.let(::parseParsed)
            val lyrics = root.optJSONArray("lyrics")?.let { array ->
                buildList {
                    for (i in 0 until array.length()) {
                        val line = array.optJSONObject(i) ?: continue
                        add(TimedLine(line.optLong("timeMs"), line.optString("text")))
                    }
                }
            } ?: parsed?.toTimedLines()
            OnlineLyricsResult(
                lyrics = lyrics,
                isPureMusic = root.optBoolean("isPureMusic", false),
                sourceProviderId = root.optString("sourceProviderId").takeIf { it.isNotBlank() },
                parsed = parsed,
            )
        }.getOrNull()
    }

    fun write(key: String, result: OnlineLyricsResult) {
        if (!result.isPureMusic && result.lyrics.isNullOrEmpty() && result.parsed?.lines.isNullOrEmpty()) return
        runCatching {
            dir.mkdirs()
            val root = JSONObject().apply {
                put("isPureMusic", result.isPureMusic)
                result.sourceProviderId?.let { put("sourceProviderId", it) }
                result.parsed?.let { put("parsed", parsedToJson(it)) }
                result.lyrics?.let { lines ->
                    put("lyrics", JSONArray().apply {
                        lines.forEach { line ->
                            put(JSONObject().apply { put("timeMs", line.timeMs); put("text", line.text) })
                        }
                    })
                }
            }
            val file = fileOf(key)
            val tmp = File(dir, file.name + ".tmp")
            tmp.writeText(root.toString(), Charsets.UTF_8)
            if (!tmp.renameTo(file)) {
                file.writeText(root.toString(), Charsets.UTF_8)
                tmp.delete()
            }
        }
    }

    private fun fileOf(key: String): File {
        val digest = MessageDigest.getInstance("SHA-256").digest(key.toByteArray(Charsets.UTF_8))
        val name = digest.joinToString("") { "%02x".format(it) }
        return File(dir, "$name.json")
    }

    private fun parsedToJson(parsed: ParsedLyrics): JSONObject = JSONObject().apply {
        put("isWordByWord", parsed.isWordByWord)
        put("lines", JSONArray().apply {
            parsed.lines.forEach { line ->
                put(JSONObject().apply {
                    put("startMs", line.startMs)
                    put("endMs", line.endMs)
                    put("text", line.text)
                    line.translation?.let { put("translation", it) }
                    line.romanization?.let { put("romanization", it) }
                    line.songPart?.let { put("songPart", it) }
                    if (line.isChorus) put("isChorus", true)
                    line.wordSegments?.let { put("wordSegments", JSONArray(it)) }
                    line.autoWordSegments?.let { put("autoWordSegments", JSONArray(it)) }
                    put("words", JSONArray().apply {
                        line.words.forEach { word ->
                            put(JSONObject().apply {
                                put("text", word.text)
                                put("startMs", word.startMs)
                                put("endMs", word.endMs)
                            })
                        }
                    })
                })
            }
        })
    }

    private fun parseParsed(obj: JSONObject): ParsedLyrics {
        val array = obj.optJSONArray("lines") ?: JSONArray()
        val lines = ArrayList<ParsedLyricLine>(array.length())
        for (i in 0 until array.length()) {
            val line = array.optJSONObject(i) ?: continue
            val wordsArray = line.optJSONArray("words") ?: JSONArray()
            val words = ArrayList<ParsedLyricWord>(wordsArray.length())
            for (w in 0 until wordsArray.length()) {
                val word = wordsArray.optJSONObject(w) ?: continue
                words += ParsedLyricWord(
                    text = word.optString("text"),
                    startMs = word.optLong("startMs"),
                    endMs = word.optLong("endMs"),
                )
            }
            lines += ParsedLyricLine(
                startMs = line.optLong("startMs"),
                endMs = line.optLong("endMs"),
                text = line.optString("text"),
                translation = line.optString("translation").takeIf { it.isNotBlank() && !line.isNull("translation") },
                romanization = line.optString("romanization").takeIf { it.isNotBlank() && !line.isNull("romanization") },
                words = words,
                songPart = line.optString("songPart").takeIf { it.isNotBlank() && !line.isNull("songPart") },
                isChorus = line.optBoolean("isChorus", false),
                wordSegments = line.optJSONArray("wordSegments")?.let { arr ->
                    buildList {
                        for (k in 0 until arr.length()) {
                            arr.opt(k)?.toString()?.takeIf { it.isNotEmpty() }?.let(::add)
                        }
                    }
                },
                autoWordSegments = line.optJSONArray("autoWordSegments")?.let { arr ->
                    buildList {
                        for (k in 0 until arr.length()) {
                            arr.opt(k)?.toString()?.takeIf { it.isNotEmpty() }?.let(::add)
                        }
                    }
                },
            )
        }
        return ParsedLyrics(lines = lines, isWordByWord = obj.optBoolean("isWordByWord", false))
    }
}
