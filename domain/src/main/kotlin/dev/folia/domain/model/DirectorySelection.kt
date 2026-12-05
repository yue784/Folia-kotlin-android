package dev.folia.domain.model

/**
 * 目录页（GridMap）的批选状态（sonnet `library/core/directory` 的 selection 语义）。
 *
 * 为什么放在 domain：批选是**纯集合运算**——切换一项、全选当前可见项、清空、按选中顺序
 * 解析成曲目列表。把它留在 Compose 里会不可测，而"全选后播放"的曲序（按卡片顺序、跨集合去重）
 * 恰恰是最容易出错的一处。
 *
 * 与 sonnet 的差异：sonnet 的 selection 存的是条目对象（带 rawCollection），本端只存稳定 key
 * （`source|type|id`），因为目录页每次重组都会重建描述符对象，引用相等不可靠。
 */
data class DirectorySelection(val keys: Set<String> = emptySet()) {

    val count: Int get() = keys.size
    val isEmpty: Boolean get() = keys.isEmpty()

    fun contains(key: String): Boolean = key in keys

    fun toggle(key: String): DirectorySelection =
        if (key in keys) copy(keys = keys - key) else copy(keys = keys + key)

    /** 全选：只并入 [available]（当前筛选/在场项），已选的保留——与 sonnet 的 select-all 同义。 */
    fun selectAll(available: Collection<String>): DirectorySelection =
        copy(keys = keys + available)

    fun clear(): DirectorySelection = DirectorySelection()

    /** 只留下仍然在场的 key：集合被重扫移除后，选中集不能残留幽灵项。 */
    fun retain(available: Collection<String>): DirectorySelection =
        if (keys.all { it in available }) this else copy(keys = keys.intersect(available.toSet()))
}

/** 目录卡的稳定 key：`source|type|id`，与导航栈 `collectionKey` 同源规则。 */
fun LibraryCollectionDescriptor.Local.batchKey(): String = "${source.name}|$type|$id"

/**
 * 批量动作的曲目解析（sonnet `resolveDirectoryBatchCapabilities` + `batchContext.items`）。
 *
 * 规则：
 * - **按目录卡片顺序**（专辑 + 歌手的排序结果）依次展开各集合的曲目，而不是按选中顺序；
 * - **按曲目 id 去重**：歌手集合包含其专辑的全部曲目，全选时同一首歌只出现一次；
 * - 曲目表里查不到的 id 直接跳过（曲库刚被重扫时可能对不上），不产生空占位。
 */
fun resolveDirectoryBatchTracks(
    descriptors: List<LibraryCollectionDescriptor.Local>,
    selection: DirectorySelection,
    tracksById: Map<String, Track>,
): List<Track> {
    if (selection.isEmpty) return emptyList()
    val seen = HashSet<String>()
    val out = ArrayList<Track>()
    descriptors.forEach { descriptor ->
        if (!selection.contains(descriptor.batchKey())) return@forEach
        descriptor.songIds.forEach { id ->
            val track = tracksById[id] ?: return@forEach
            if (seen.add(id)) out.add(track)
        }
    }
    return out
}
