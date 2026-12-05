package dev.folia.domain.model

/**
 * 集合来源（对齐 sonnet `GridViewCollectionDescriptor['source']`，`collection.contract.ts:14`）。
 */
enum class LibraryCollectionSource { ONLINE, LOCAL, NAVIDROME, CLOUD }

/**
 * 集合描述符 —— 集合导航栈的载荷（契约 04 §1）。
 *
 * 对应 sonnet `GridViewCollectionDescriptor`（`collection.contract.ts:14-118`）的四路联合：
 * 在线 / 本地 / Navidrome / 云（AI 主题）。
 *
 * ## 与首页卡的区别（重要）
 * 本类型**不是**首页卡 `dev.folia.player.state.home.HomeCard`——后者是「首页一张卡」的视图模型，
 * 本类型是「集合导航栈里一层」的描述符。两者职责不同，不要混用（契约 04 §7 尾注）。
 * `HomeCard` 保留作首页卡模型；打开集合时由宿主把它转成 [LibraryCollectionDescriptor] 压栈。
 */
sealed interface LibraryCollectionDescriptor {
    val source: LibraryCollectionSource

    /** 集合 id（本地是实体 id 字符串）。 */
    val id: String

    /** 显示名。 */
    val name: String

    /** 本地 = `LocalLibraryGroup['type']`；Navidrome = album/playlist/artist/random/favorites；在线 = 任意。 */
    val type: String

    val coverUrl: String?
    val description: String?
    val trackCount: Int?
    val albumCount: Int?
    val isOwned: Boolean?
    val isLiked: Boolean?

    /**
     * 在线集合（`source:'online'`，**必带 [providerId]**）。
     * 身份判等要用 providerId：不同平台的同名 id 必须区分。
     */
    data class Online(
        override val id: String,
        override val name: String,
        override val type: String,
        val providerId: String,
        override val coverUrl: String? = null,
        override val description: String? = null,
        override val trackCount: Int? = null,
        override val albumCount: Int? = null,
        override val isOwned: Boolean? = null,
        override val isLiked: Boolean? = null,
        // —— 在线专辑元信息（各类型可选，契约 04 §1.2）——
        val publishedAt: String? = null,
        val publisher: String? = null,
        val playCount: Long? = null,
        val updatedAt: String? = null,
        val albumArtist: String? = null,
        val albumYear: String? = null,
        val albumGenre: String? = null,
        val albumDuration: Long? = null,
        val albumCompany: String? = null,
        val albumPublishTime: String? = null,
    ) : LibraryCollectionDescriptor {
        override val source: LibraryCollectionSource get() = LibraryCollectionSource.ONLINE
    }

    /**
     * 本地集合（`source:'local'`，**必带 [songIds]**）。
     */
    data class Local(
        override val id: String,
        override val name: String,
        override val type: String,
        /** 曲目 id 列表（必填，契约 04 §1.3）。 */
        val songIds: List<String>,
        /** 合并后的实体 id。 */
        val entityId: String? = null,
        val playlistId: String? = null,
        val isVirtual: Boolean = false,
        /**
         * MediaStore 专辑 id（-1 = 无封面）。
         *
         * sonnet 走 [coverUrl]（Web 端有 URL），安卓本地库只有 MediaStore 的数值专辑 id，
         * 封面由 `ContentResolver.loadThumbnail` 按 id 取。这里**不改** [coverUrl] 的语义
         * （仍是「自定义/在线封面地址」），只额外携带安卓原生取图所需的 id。
         */
        val coverAlbumId: Long = -1L,
        /** 由曲目推的自动封面（与 [coverUrl] 区分）。 */
        val automaticCoverUrl: String? = null,
        override val coverUrl: String? = null,
        override val description: String? = null,
        override val trackCount: Int? = null,
        override val albumCount: Int? = null,
        override val isOwned: Boolean? = null,
        override val isLiked: Boolean? = null,
    ) : LibraryCollectionDescriptor {
        override val source: LibraryCollectionSource get() = LibraryCollectionSource.LOCAL
    }

    /**
     * Navidrome 集合（`source:'navidrome'`）。
     */
    data class Navidrome(
        override val id: String,
        override val name: String,
        override val type: String,
        override val coverUrl: String? = null,
        override val description: String? = null,
        override val trackCount: Int? = null,
        override val albumCount: Int? = null,
        override val isOwned: Boolean? = null,
        override val isLiked: Boolean? = null,
    ) : LibraryCollectionDescriptor {
        override val source: LibraryCollectionSource get() = LibraryCollectionSource.NAVIDROME
    }

    /**
     * 云集合（`source:'cloud'`，AI 主题，type 固定 `playlist`）。
     */
    data class Cloud(
        override val id: String,
        override val name: String,
        override val coverUrl: String? = null,
        override val description: String? = null,
        override val trackCount: Int? = null,
        override val albumCount: Int? = null,
        override val isOwned: Boolean? = null,
        override val isLiked: Boolean? = null,
    ) : LibraryCollectionDescriptor {
        override val source: LibraryCollectionSource get() = LibraryCollectionSource.CLOUD
        override val type: String get() = "playlist"
    }
}

/**
 * 集合身份（对齐 sonnet `collectionKey`，`collectionIdentity.ts` + `collection.contract.ts:116-118`）：
 * - 在线集合：`source+providerId+type+id`（必须带 providerId，否则不同平台的同名 id 会撞）；
 * - 其余：`source+type+id`。
 *
 * 导航栈的一切判等（栈顶相同 / 倒数第二层相同 / 面包屑项）都用它，不用描述符的其它字段。
 */
val LibraryCollectionDescriptor.collectionKey: String
    get() = when (this) {
        is LibraryCollectionDescriptor.Online -> "online|$providerId|$type|$id"
        is LibraryCollectionDescriptor.Local -> "local|$type|$id"
        is LibraryCollectionDescriptor.Navidrome -> "navidrome|$type|$id"
        is LibraryCollectionDescriptor.Cloud -> "cloud|$type|$id"
    }
