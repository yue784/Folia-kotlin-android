package dev.folia.domain.model

import dev.folia.domain.lyrics.MiniJson
import dev.folia.domain.lyrics.MiniJsonWriter
import java.net.URL

/**
 * 播放页背景类型 —— 对应上游 `defineVisualizerBackground` 注册表里的四种内置背景
 * （`backgrounds/<mode>/entry.tsx`）：order 与上游一致（common 10 / monet 20 / url 40 / sora 50）。
 *
 * 上游注册表里还有 latent / nomand，本端按约定只保留这四种；未知/缺失值回落到默认 [COMMON]。
 */
enum class BackgroundMode(val key: String, val order: Int, val label: String) {
    COMMON("common", 10, "通用"),
    MONET("monet", 20, "莫奈"),
    URL("url", 40, "嵌入"),
    SORA("sora", 50, "空"),
    ;

    companion object {
        /** 按上游 order 排列的清单（设置卡 PictureGrid 与面板步进顺序）。 */
        val ORDERED: List<BackgroundMode> = entries.sortedBy { it.order }
        val DEFAULT: BackgroundMode = COMMON

        fun fromKey(key: String?): BackgroundMode? = entries.firstOrNull { it.key == key }

        /** 上游 `resolveVisualizerBackgroundMode`：未知/缺失回落到默认。 */
        fun resolve(key: String?): BackgroundMode = fromKey(key) ?: DEFAULT
    }
}

/** 背景相关的设置键（与上游 `localStorage` 键逐字同名）。 */
object BackgroundKeys {
    const val MODE = "visualizer_background_mode"
    const val OPACITY = "background_opacity"
    const val DISABLE_VIGNETTE = "disable_visualizer_vignette"
    const val DISABLE_GEOMETRIC = "disable_visualizer_geometric_background"
    const val USE_COVER_COLOR_BG = "use_cover_color_bg"
    const val SORA_TUNING = "sora_background_tuning"
    const val URL_LIST = "url_background_list"
    const val URL_SELECTED_ID = "url_background_selected_id"
    const val MONET_TUNING = "monet_background_tuning"

    /** 莫奈背景图（本地 content:// 或 file:// URI，Android 侧替代上游的 blob 图片对象）。 */
    const val MONET_IMAGE = "monet_background_image"
}

/** 背景层通用偏好（上游 `VisualizerBackgroundConfig` 的 `common` + 当前选中的 mode）。 */
data class BackgroundPreferences(
    val mode: BackgroundMode = BackgroundMode.DEFAULT,
    /** 封面色彩层之上那层主题底色的不透明度（上游默认 0.75）。 */
    val backgroundOpacity: Float = 0.75f,
    val useCoverColorBg: Boolean = false,
    val disableVignette: Boolean = false,
    val disableGeometricBackground: Boolean = false,
) {
    companion object {
        val DEFAULT = BackgroundPreferences()

        fun fromSettings(settings: Map<String, String>): BackgroundPreferences = BackgroundPreferences(
            mode = BackgroundMode.resolve(settings[BackgroundKeys.MODE]),
            backgroundOpacity = settings[BackgroundKeys.OPACITY]
                ?.toFloatOrNull()?.takeIf { it.isFinite() }?.coerceIn(0f, 1f)
                ?: DEFAULT.backgroundOpacity,
            useCoverColorBg = settings[BackgroundKeys.USE_COVER_COLOR_BG]?.let { it == "true" } ?: DEFAULT.useCoverColorBg,
            disableVignette = settings[BackgroundKeys.DISABLE_VIGNETTE]?.let { it == "true" } ?: DEFAULT.disableVignette,
            disableGeometricBackground = settings[BackgroundKeys.DISABLE_GEOMETRIC]?.let { it == "true" }
                ?: DEFAULT.disableGeometricBackground,
        )
    }
}

/**
 * 星空背景调参（上游 `SoraBackgroundTuning`），存于 `sora_background_tuning` JSON。
 */
data class SoraBackgroundTuning(
    /** 完全空白：不挂星空画布，只画纯色底（夜间黑 / 日间白）。 */
    val blank: Boolean = false,
) {
    fun toJson(): String = MiniJsonWriter.stringify(linkedMapOf("blank" to blank))

    companion object {
        val DEFAULT = SoraBackgroundTuning()

        /** 上游 `resolveStoredSoraBackgroundTuning`：只接受布尔值，其它一律默认。 */
        fun fromJson(raw: String?): SoraBackgroundTuning {
            val obj = parseObject(raw) ?: return DEFAULT
            val blank = obj["blank"]
            return SoraBackgroundTuning(blank = blank is Boolean && blank)
        }

        fun fromSettings(settings: Map<String, String>): SoraBackgroundTuning =
            fromJson(settings[BackgroundKeys.SORA_TUNING])
    }
}

/** 嵌入背景的一条记录（上游 `UrlBackgroundItem`）。 */
data class UrlBackgroundItem(
    val id: String,
    val url: String,
    val note: String,
)

/**
 * 嵌入背景的校验 / 清洗 / 编解码 —— 逐条对应上游 `src/utils/urlBackground.ts` 与
 * `backgrounds/url/settings.ts` 的存储语义。
 */
object UrlBackground {
    /** 上游 `normalizeUrlBackgroundUrl`：trim、无协议补 https://、只接受 http/https，返回 href。 */
    fun normalizeUrl(value: String?): String? {
        val trimmed = value?.trim().orEmpty()
        if (trimmed.isEmpty()) return null
        val candidate = if (trimmed.contains("://")) trimmed else "https://$trimmed"
        return try {
            val parsed = URL(candidate)
            when (parsed.protocol) {
                "http", "https" -> parsed.toExternalForm()
                else -> null
            }
        } catch (_: Exception) {
            null
        }
    }

    /** 上游 `sanitizeUrlBackgroundItem`：id 非空、url 合法、note 为空时回落 url。 */
    fun sanitizeItem(id: String?, url: String?, note: String?): UrlBackgroundItem? {
        val cleanId = id?.trim().orEmpty()
        val cleanUrl = normalizeUrl(url) ?: return null
        if (cleanId.isEmpty()) return null
        val cleanNote = note?.trim().orEmpty().ifEmpty { cleanUrl }
        return UrlBackgroundItem(id = cleanId, url = cleanUrl, note = cleanNote)
    }

    fun sanitizeItem(raw: Any?): UrlBackgroundItem? {
        val item = raw as? Map<*, *> ?: return null
        return sanitizeItem(
            id = item["id"] as? String,
            url = item["url"] as? String,
            note = item["note"] as? String,
        )
    }

    /** 上游 `sanitizeUrlBackgroundList`：逐条清洗，按 id 去重。 */
    fun sanitizeList(raw: Any?): List<UrlBackgroundItem> {
        val list = raw as? List<*> ?: return emptyList()
        val out = ArrayList<UrlBackgroundItem>()
        val seen = HashSet<String>()
        for (entry in list) {
            val item = sanitizeItem(entry) ?: continue
            if (!seen.add(item.id)) continue
            out += item
        }
        return out
    }

    /** 上游 `mergeUrlBackgroundList`：按 id 合并（已有项保留，更新 url/note，新项追加）。 */
    fun mergeList(current: List<UrlBackgroundItem>, incoming: Any?): List<UrlBackgroundItem> {
        val merged = LinkedHashMap<String, UrlBackgroundItem>()
        current.forEach { merged[it.id] = it }
        val list = incoming as? List<*> ?: return merged.values.toList()
        for (entry in list) {
            val sanitized = sanitizeItem(entry) ?: continue
            val existing = merged[sanitized.id]
            merged[sanitized.id] = (existing ?: UrlBackgroundItem(sanitized.id, sanitized.url, sanitized.note))
                .copy(url = sanitized.url, note = sanitized.note)
        }
        return merged.values.toList()
    }

    fun parseList(raw: String?): List<UrlBackgroundItem> {
        if (raw.isNullOrBlank()) return emptyList()
        val parsed = try {
            MiniJson.parse(raw)
        } catch (_: Exception) {
            return emptyList()
        }
        return sanitizeList(parsed)
    }

    fun encodeList(items: List<UrlBackgroundItem>): String = MiniJsonWriter.stringify(
        items.map { linkedMapOf("id" to it.id, "url" to it.url, "note" to it.note) },
    )

    fun fromSettings(settings: Map<String, String>): List<UrlBackgroundItem> =
        parseList(settings[BackgroundKeys.URL_LIST])

    fun selectedIdFromSettings(settings: Map<String, String>): String? =
        settings[BackgroundKeys.URL_SELECTED_ID]?.takeIf { it.isNotBlank() }

    /** 列表里选中的那一项；选中 id 缺失或不在列表里时为空。 */
    fun selectedItem(items: List<UrlBackgroundItem>, selectedId: String?): UrlBackgroundItem? =
        selectedId?.let { id -> items.firstOrNull { it.id == id } }
}

/** 解析 JSON 对象字符串；失败或不是对象返回 null。 */
internal fun parseJsonObjectOrNull(raw: String?): Map<*, *>? {
    if (raw.isNullOrBlank()) return null
    return try {
        MiniJson.parse(raw) as? Map<*, *>
    } catch (_: Exception) {
        null
    }
}

private fun parseObject(raw: String?): Map<*, *>? = parseJsonObjectOrNull(raw)

/** 生成与上游同形的嵌入背景 id：`url-bg-<毫秒时间戳>-<6 位随机>`。 */
fun generateUrlBackgroundId(nowMs: Long = System.currentTimeMillis()): String {
    val alphabet = "abcdefghijklmnopqrstuvwxyz0123456789"
    val suffix = buildString(6) {
        repeat(6) { append(alphabet[(Math.random() * alphabet.length).toInt().coerceIn(0, alphabet.length - 1)]) }
    }
    return "url-bg-$nowMs-$suffix"
}
