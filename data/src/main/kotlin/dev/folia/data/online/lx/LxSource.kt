package dev.folia.data.online.lx

import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

/**
 * 一份「洛雪自定义音源」（用户从社区导入的 JS 脚本）。
 *
 * 与内置平台的区别：脚本不提供搜索，只负责**给一首已知的歌取地址 / 歌词 / 封面**。
 * 所以它的价值是「补内置源取不到的那部分」——酷我的版权曲目没有免费直链，
 * 换一个音源脚本往往就有。
 *
 * [platforms] 是脚本 `send('inited', {sources})` 声明的平台（kw / kg / tx / wy …），
 * 空表示还没成功加载过。
 */
data class LxSource(
    val id: String,
    val name: String,
    val version: String = "",
    val author: String = "",
    val description: String = "",
    val homepage: String = "",
    val script: String,
    val enabled: Boolean = true,
    val sourceUrl: String? = null,
    val importedAt: Long = 0L,
    /** 最近一次加载 / 取地址失败的原因；成功时清空。 */
    val lastError: String? = null,
    val platforms: List<String> = emptyList(),
)

/** 导入失败的原因（直接给用户看，所以文案要说清下一步做什么）。 */
class LxSourceException(message: String) : Exception(message)

/**
 * 脚本的静态处理：规整、抽头信息、做基本校验。
 *
 * 全部是纯函数，不执行脚本——执行在 [LxScriptRuntime]。分开的理由：导入时就要能
 * 告诉用户「这不是音源脚本」，而不是等运行时超时 15 秒再说。
 */
object LxSourceParser {

    private val HEADER = Regex("@(\\w+)\\s+(.+)")
    private val BLOCK = Regex("/\\*\\*([\\s\\S]*?)\\*/")

    /** `{ name, script }` 这类 JSON 包装先剥掉；纯 JS 原样返回。 */
    fun normalize(raw: String): String {
        val text = raw.trim().removePrefix("\uFEFF")
        if (!text.startsWith("{") || !text.endsWith("}")) return text
        val json = runCatching { JSONObject(text) }.getOrNull() ?: return text
        listOf("script", "source", "code", "js", "rawScript").forEach { key ->
            val script = json.optString(key)
            if (script.length > 0) return script
        }
        return text
    }

    /**
     * 基本合法性检查（不执行）。
     *
     * 刻意**不**要求字面量 `globalThis.lx`：社区里大量音源是混淆过的，
     * `globalThis['\x6c\x78']` 才是 lx。真正的判定交给运行时——跑完有没有 `inited` 才算数。
     */
    fun validate(code: String) {
        val text = code.trim()
        // 先认网页：返回一页 HTML 是最常见的失败（网址填成了音源主页），
        // 那句提示比「内容过短」有用得多。
        if (Regex("^\\s*<(!doctype|html)", RegexOption.IGNORE_CASE).containsMatchIn(text)) {
            throw LxSourceException("拿到的是一个网页，不是音源脚本。确认链接指向 .js 文件。")
        }
        if (text.length < 40) {
            throw LxSourceException("脚本内容过短，看起来不是有效的洛雪音源。")
        }
        val looksLikeSource = listOf("globalThis", "EVENT_NAMES", "request", "send", "lx.")
            .any { text.contains(it) }
        if (!looksLikeSource) {
            throw LxSourceException("没有发现洛雪音源的特征（globalThis / EVENT_NAMES / request / send），这不是自定义音源脚本。")
        }
    }

    /** 从头部块注释里抽 `@name` / `@version` / `@author` / `@homepage` / `@description`。 */
    fun header(code: String): LxSource = run {
        val head = code.take(4000)
        val block = BLOCK.find(head)?.groupValues?.getOrNull(1) ?: head
        var name = ""
        var version = ""
        var author = ""
        var homepage = ""
        var description = ""
        HEADER.findAll(block).forEach { match ->
            val value = match.groupValues[2].trim()
            when (match.groupValues[1]) {
                "name" -> name = value.take(48)
                "version" -> version = value.take(32)
                "author" -> author = value.take(48)
                "homepage" -> homepage = value.take(256)
                "description" -> description = value.take(80)
            }
        }
        LxSource(
            id = UUID.randomUUID().toString(),
            name = name.ifBlank { "未命名音源" },
            version = version,
            author = author,
            description = description,
            homepage = homepage,
            script = code,
        )
    }

    fun encode(sources: List<LxSource>): String {
        val array = JSONArray()
        sources.forEach { source ->
            array.put(
                JSONObject()
                    .put("id", source.id)
                    .put("name", source.name)
                    .put("version", source.version)
                    .put("author", source.author)
                    .put("description", source.description)
                    .put("homepage", source.homepage)
                    .put("script", source.script)
                    .put("enabled", source.enabled)
                    .put("sourceUrl", source.sourceUrl ?: "")
                    .put("importedAt", source.importedAt)
                    .put("lastError", source.lastError ?: "")
                    .put("platforms", JSONArray(source.platforms)),
            )
        }
        return array.toString()
    }

    fun decode(text: String?): List<LxSource> {
        if (text.isNullOrBlank()) return emptyList()
        val array = runCatching { JSONArray(text) }.getOrNull() ?: return emptyList()
        return (0 until array.length()).mapNotNull { index ->
            val item = array.optJSONObject(index) ?: return@mapNotNull null
            val script = item.optString("script")
            if (script.isBlank()) return@mapNotNull null
            val platforms = item.optJSONArray("platforms")?.let { list ->
                (0 until list.length()).map { list.optString(it) }.filter { it.isNotBlank() }
            }.orEmpty()
            LxSource(
                id = item.optString("id").ifBlank { UUID.randomUUID().toString() },
                name = item.optString("name").ifBlank { "未命名音源" },
                version = item.optString("version"),
                author = item.optString("author"),
                description = item.optString("description"),
                homepage = item.optString("homepage"),
                script = script,
                enabled = item.optBoolean("enabled", true),
                sourceUrl = item.optString("sourceUrl").takeIf { it.isNotBlank() },
                importedAt = item.optLong("importedAt", 0L),
                lastError = item.optString("lastError").takeIf { it.isNotBlank() },
                platforms = platforms,
            )
        }
    }
}
