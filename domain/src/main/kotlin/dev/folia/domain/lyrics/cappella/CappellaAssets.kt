package dev.folia.domain.lyrics.cappella

import java.net.URLDecoder
import java.net.URLEncoder

/** 群唱头像来源（上游 `CappellaAvatarSource`）。 */
enum class CappellaAvatarSource(val key: String) {
    /** 用当前曲目封面按 3×3 网格裁切（上游默认）。 */
    COVER("cover"),
    /** 内置头像图集。 */
    BUILTIN("builtin"),
    /** 无头像图，走主题渐变兜底。 */
    COLOR("color"),
    /** 用户导入的自定义头像包（为空时回退内置）。 */
    CUSTOM("custom");

    companion object {
        fun fromKey(raw: String?): CappellaAvatarSource =
            entries.firstOrNull { it.key == raw } ?: COVER
    }
}

/** 自定义头像 / 表情包里的一个条目（文件存于应用私有目录，[id] 即文件名）。 */
data class CappellaPackImage(
    val id: String,
    val name: String,
)

/**
 * 群唱设置（上游 `CappellaTuning`）。
 *
 * - `showEmoMessages`：间奏 `......` 换成表情图，并在行尾随机追加表情回应；
 * - `emojiPackSource`：`builtin`（内置 9 张）/ `custom`（用户表情包）；
 * - `avatarSource`：头像来源（见 [CappellaAvatarSource]）。
 */
data class CappellaTuning(
    val showEmoMessages: Boolean = true,
    val emojiPackSource: String = EMOJI_SOURCE_BUILTIN,
    val avatarSource: CappellaAvatarSource = CappellaAvatarSource.COVER,
    val customAvatarImages: List<CappellaPackImage> = emptyList(),
    val customEmojiImages: List<CappellaPackImage> = emptyList(),
) {
    /**
     * 上游 `VisualizerCappella.tsx:61-73` 的兜底：指定的自定义包若为空，回退默认来源。
     */
    fun resolved(): CappellaTuning = copy(
        emojiPackSource = if (emojiPackSource == EMOJI_SOURCE_CUSTOM && customEmojiImages.isNotEmpty()) {
            EMOJI_SOURCE_CUSTOM
        } else {
            EMOJI_SOURCE_BUILTIN
        },
        avatarSource = when (avatarSource) {
            CappellaAvatarSource.CUSTOM -> if (customAvatarImages.isNotEmpty()) {
                CappellaAvatarSource.CUSTOM
            } else {
                CappellaAvatarSource.COVER
            }
            else -> avatarSource
        },
    )

    companion object {
        const val EMOJI_SOURCE_BUILTIN = "builtin"
        const val EMOJI_SOURCE_CUSTOM = "custom"
        val DEFAULT = CappellaTuning()
    }
}

/**
 * 自定义头像 / 表情包的存储编解码：`\n` 分隔条目，条目内 `id|name`（字段做 URL 编码，
 * 与 `TemperaStyleCodec` 同一套扁平字符串格式，domain 不依赖 JSON 库）。
 */
object CappellaStyleCodec {

    private const val MAX_PACK_IMAGES = 64

    fun encodePack(images: List<CappellaPackImage>): String =
        images.take(MAX_PACK_IMAGES).joinToString("\n") { image ->
            URLEncoder.encode(image.id, "UTF-8") + "|" + URLEncoder.encode(image.name, "UTF-8")
        }

    fun decodePack(raw: String?): List<CappellaPackImage> {
        if (raw.isNullOrEmpty()) return emptyList()
        val out = ArrayList<CappellaPackImage>()
        for (entry in raw.split('\n')) {
            if (out.size >= MAX_PACK_IMAGES) break
            val parts = entry.split('|')
            if (parts.size < 2) continue
            val id = runCatching { URLDecoder.decode(parts[0], "UTF-8") }.getOrNull().orEmpty()
            if (id.isEmpty()) continue
            val name = runCatching { URLDecoder.decode(parts[1], "UTF-8") }.getOrNull()
                ?.takeIf { it.isNotEmpty() } ?: id
            out += CappellaPackImage(id, name)
        }
        return out
    }
}

/**
 * 群唱头像 / 表情的稳定选取（上游 `avatarImages.ts` / `emoImages.ts` 的纯逻辑部分）。
 *
 * 同一首歌每次渲染都得到同一组头像与表情：哈希是 FNV-1a（逐 UTF-16 码元），
 * 种子形如 `${seed}|${side}|${length}`。
 */
object CappellaMath {

    const val AVATAR_GRID_SIZE = 3
    val LEFT_AVATAR_INDICES = intArrayOf(0, 3, 6, 1, 4)
    const val RIGHT_AVATAR_INDEX = 8
    const val INTERLUDE_TEXT = "......"
    const val SHORT_LINE_CHAR_LIMIT = 12

    /** 头像网格下标：右侧恒为 8；左侧按 `LEFT_AVATAR_INDICES[avatarIndex % 5]`。 */
    fun avatarGridIndex(avatarIndex: Int, isRight: Boolean): Int =
        if (isRight) RIGHT_AVATAR_INDEX else LEFT_AVATAR_INDICES[Math.floorMod(avatarIndex, LEFT_AVATAR_INDICES.size)]

    /** 3×3 网格裁切下某格左上角在归一化坐标里的比例（col/3, row/3）。 */
    fun avatarGridCell(avatarIndex: Int): Pair<Int, Int> {
        val safe = Math.floorMod(avatarIndex, AVATAR_GRID_SIZE * AVATAR_GRID_SIZE)
        return (safe % AVATAR_GRID_SIZE) to (safe / AVATAR_GRID_SIZE)
    }

    fun hashString(input: String): Int {
        var hash = 2166136261u
        input.forEach { ch ->
            hash = hash xor ch.code.toUInt()
            hash *= 16777619u
        }
        return hash.toInt()
    }

    fun seededUnit(vararg parts: Any?): Double {
        val joined = parts.joinToString("|") { it?.toString() ?: "null" }
        // JS 的 `>>> 0`：无符号解释。
        val unsigned = hashString(joined).toUInt().toDouble()
        return unsigned / 4294967295.0
    }

    fun seededIndex(seed: String, side: String, length: Int): Int {
        if (length <= 0) return 0
        val unsigned = hashString("$seed|$side|$length").toUInt()
        return (unsigned % length.toUInt()).toInt()
    }

    /**
     * `pickStableBuiltinAvatarImage`：
     * - 右侧从整池按 `seed|right|len` 取一个稳定头像；
     * - 左侧先剔除右侧那张，再按 `avatarIndex + 左侧偏移` 在剩余池里取。
     */
    fun <T> pickStableAvatar(
        pool: List<T>,
        avatarIndex: Int,
        isRight: Boolean,
        seed: String,
    ): T? {
        if (pool.isEmpty()) return null
        val rightIndex = seededIndex(seed, "right", pool.size)
        if (isRight) return pool[rightIndex]
        val leftPool = pool.filterIndexed { index, _ -> index != rightIndex }
        if (leftPool.isEmpty()) return pool[rightIndex]
        val offset = seededIndex(seed, "left", leftPool.size)
        val resolved = Math.floorMod(avatarIndex + offset, leftPool.size)
        return leftPool[resolved]
    }

    /** `pickStableEmoImage`：`floor(seededUnit(...) * len) % len`。 */
    fun pickStableEmoIndex(
        poolSize: Int,
        vararg seedParts: Any?,
    ): Int {
        if (poolSize <= 0) return -1
        val unit = seededUnit(*seedParts)
        return Math.floor(unit * poolSize).toInt() % poolSize
    }
}
