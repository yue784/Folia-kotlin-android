package dev.folia.player.integration

import kotlin.math.abs

/**
 * 在线封面 → 合成专辑 id 的全局映射（全工程**唯一**一份）。
 *
 * 为什么需要：播放页 / 队列 / 胶囊 / 播放条 / 网格卡这些组件只收 `loadCover(albumId, px)`，
 * 拿不到 `Track.coverUrl`。而在线歌没有 MediaStore 专辑 id，于是用一个「抬到
 * MediaStore 够不到的范围」的合成 id 作桥：曲目入集合时登记 `albumId -> url`，
 * [CoverRepository]（以及 [AppCoverLoader]）命中合成 id 就改走远端封面。
 *
 * 合成 id 只由 URL 决定（同图同 id），多处登记不会打架；[CoverRepository] 解析合成 id 后
 * 按 URL 作缓存 key（`url:<url>@<sizePx>`），所以同一张图不论经合成 id 还是直接传 URL 来取，
 * 都会命中同一份缓存。
 */
object OnlineCoverStore {

    /** 合成 id 起点：高于 MediaStore 可能给出的任何专辑 id。 */
    private const val BASE = 700_000_000_000L
    private const val RANGE = 10_000_000L

    private val urls = HashMap<Long, String>()

    /** 登记一个远端封面，返回它的合成专辑 id。 */
    @Synchronized
    fun albumIdFor(url: String): Long {
        val id = BASE + abs(url.hashCode().toLong()) % RANGE
        urls[id] = url
        return id
    }

    /** 合成 id 对应的远端封面地址；不是合成 id 返回 null。 */
    @Synchronized
    fun urlFor(albumId: Long): String? = urls[albumId]

    /** 是否是本存储分配出的合成 id（而非 MediaStore 专辑 id）。 */
    fun isSynthetic(albumId: Long): Boolean = albumId >= BASE
}
