package dev.folia.domain.locator

import dev.folia.domain.model.LibraryCollectionDescriptor
import dev.folia.domain.model.Track

/**
 * 「定位正在播放」的纯规则（对齐 major `src/components/app/playing-song-locator/`）：
 * - [PlaybackSource] / [LocateRequest]：来源与等待回答的请求（数据形状与 sonnet 一致）；
 * - [playbackSourceOf]：当前队列还算不算「从这张集合开始播的」；
 * - [resolveLocateStep]：被问到的页面如何作答（在 / 清过滤 / 等 / 不在 / 读不全）。
 *
 * 状态流转（source 何时写、请求何时问、谁丢弃请求）在 app 层的 locator 服务里；
 * 这里只放可在 JVM 单测里钉死的判定。
 */

/** 队列的来源：从哪张集合的页面开始播，以及当时那条队列由哪些歌组成。 */
data class PlaybackSource(
    val collection: LibraryCollectionDescriptor,
    /** 发起时队列里每首歌的 key（本端为 `Track.id`，在线 `online:<providerId>:<mediaId>`）。 */
    val songKeys: Set<String>,
)

/**
 * 向某张页面提出的一个问题（[collectionKey] 是页面 key；墙用自己的 key）。
 *
 * [waits]：页面是被打开来回答这个问题的（等还没到的曲目）；页面自己的按钮则是 false，立即作答。
 */
data class LocateRequest(
    val nonce: Int,
    val collectionKey: String,
    val songKey: String,
    val waits: Boolean,
)

/** 页面的回答：找到了 / 不在这里 / 列表还不全，说不清。 */
enum class LocateAnswer { HERE, NOT_HERE, UNREAD }

sealed interface LocateStep {
    data class Answer(val answer: LocateAnswer) : LocateStep
    /** 有过滤可能把歌藏住了：清掉过滤，再看一次。 */
    data object Unfilter : LocateStep
    /** 卡片还在路上，而这一个问题是等待型：等它们。 */
    data object Wait : LocateStep
}

/**
 * 页面拿到「歌在不在我的卡片里 / 我有没有过滤 / 请求等不等 / 卡片还在不在来 / 读失败没有」后的下一步。
 * 逐行对齐 sonnet `resolveLocateStep.ts`。
 */
fun resolveLocateStep(
    isHere: Boolean,
    isFiltered: Boolean,
    waits: Boolean,
    cardsStillArriving: Boolean,
    hasReadFailed: Boolean,
): LocateStep {
    if (isHere) return LocateStep.Answer(LocateAnswer.HERE)
    if (isFiltered) return LocateStep.Unfilter
    if (waits && cardsStillArriving) return LocateStep.Wait
    return LocateStep.Answer(
        if (!cardsStillArriving && !hasReadFailed) LocateAnswer.NOT_HERE else LocateAnswer.UNREAD,
    )
}

/**
 * 当前播放还算不算这张集合的：队列里每一首（外加当前曲）都是发起时那批歌。
 * 队列被替换、混入外来歌之后就不再是，`locatePlayingSong` 也就没有可打开的页面。
 */
fun playbackSourceOf(
    source: PlaybackSource?,
    queue: List<Track>,
    song: Track?,
): LibraryCollectionDescriptor? = playbackSourceOf(source, queue, song?.id)

/** 同上，只按当前曲 key 判定（android 服务只持有曲目 id，避免为此保留整首 Track）。 */
fun playbackSourceOf(
    source: PlaybackSource?,
    queue: List<Track>,
    songKey: String?,
): LibraryCollectionDescriptor? {
    if (source == null || songKey == null) return null
    if (songKey !in source.songKeys) return null
    if (!queue.all { it.id in source.songKeys }) return null
    return source.collection
}

/**
 * 队列接管判定：发起时记下的「当时的队列（引用）」「当时的当前曲」，以及新队列。
 *
 * 返回 true = 应提交 [PlaybackSource]（或 null）；false = 继续等。
 * 另由调用方处理「被拒 / 被顶掉」：当前曲换成不在 songKeys 里的另一首（且不是发起时那首）就丢弃。
 */
data class AskedQueue(
    val collection: LibraryCollectionDescriptor?,
    val songKeys: Set<String>,
    /** 发起时的队列实例（引用相等才算「播放器还没换队列」）。 */
    val queueRef: List<Track>,
    /** 发起时正在播的歌 key（null = 当时没在播）。 */
    val playing: String?,
) {
    /** 当前曲是外来的、且不同于发起时那首：这次请求被拒或被顶掉了。 */
    fun shouldDrop(currentSongKey: String): Boolean =
        currentSongKey !in songKeys && currentSongKey != playing

    /** 播放器还没接受新队列（同一条队列实例，或新队列混了外来歌）：继续等。 */
    fun shouldWait(queueNow: List<Track>, sameQueueInstance: Boolean): Boolean =
        sameQueueInstance || !queueNow.all { it.id in songKeys }
}
