package dev.folia.player.ui.feature.hexgrid.state

import android.graphics.Bitmap
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.SnapshotStateMap
import dev.folia.player.integration.CoverRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/**
 * hex 墙相机与焦点状态（契约 10 号 §5.1 / §11）。
 *
 * 状态持有者红线（§11）：相机位移、焦点下标**必须放在状态持有者**，
 * 由 `rememberHexGridCamera` 的 Saver（StateHolder 机制）在配置变更 / 进程重建后恢复；
 * 禁止散落在 Composable 的 `rememberSaveable` 里（§13.2 D4）。
 *
 * 视图（`view/HexGridView.kt`）只读 [dragX]/[dragY]/[focusedIndex]、
 * 经 [setDrag]/[commitFocusedIndex] 写入，不持有别的可变相机状态（§13.4）。
 */
@Stable
class HexGridCameraState internal constructor(
    initialDragX: Float,
    initialDragY: Float,
    initialFocusedIndex: Int,
    /** Saver 恢复 = true：首轮定位（§5.6 shouldApplyInitialGridFocus）必须跳过。 */
    val restored: Boolean,
) {
    /** 相机位移：世界坐标 = (−dragX, −dragY)（§5.1）。 */
    var dragX by mutableFloatStateOf(initialDragX)
        private set
    var dragY by mutableFloatStateOf(initialDragY)
        private set

    /** 已提交的焦点下标（§5.5：拖拽帧只写 [nearestIndexRef]，停下才提交到这里）。 */
    var focusedIndex by mutableIntStateOf(initialFocusedIndex)
        private set

    /**
     * 拖拽帧期间的最近卡（ref 语义，普通字段，不触发重组）。
     * 由 HexGridView 的 derivedState 跟踪；提交时使用。
     */
    internal var nearestIndexRef: Int = initialFocusedIndex

    /** 相机写入的唯一入口（边界 clamp 由调用方算好）。 */
    fun setDrag(x: Float, y: Float) {
        dragX = x
        dragY = y
    }

    /** commitFocusedIndex（§5.5）：立即写 ref + 提交。 */
    fun commitFocusedIndex(index: Int) {
        nearestIndexRef = index
        focusedIndex = index
    }

    companion object {
        /** 布局恢复记录体（§5.6）：{ focusedIndex, dragX, dragY }。 */
        val Saver: Saver<HexGridCameraState, List<Float>> = Saver(
            save = { listOf(it.dragX, it.dragY, it.focusedIndex.toFloat()) },
            restore = {
                HexGridCameraState(
                    initialDragX = it[0],
                    initialDragY = it[1],
                    initialFocusedIndex = it[2].roundToInt(),
                    restored = true,
                )
            },
        )
    }
}

/**
 * 按集合键记忆一台相机（§5.6 存储键 = "folia_gridview_state:v2:<key>" 的 Android 等价：
 * `rememberSaveable` 自定义 key，随 StateHolder 在配置变更/进程重建后恢复）。
 */
@Composable
fun rememberHexGridCamera(collectionKey: String): HexGridCameraState =
    rememberSaveable(key = "folia_gridview_state:v2:$collectionKey", saver = HexGridCameraState.Saver) {
        HexGridCameraState(initialDragX = 0f, initialDragY = 0f, initialFocusedIndex = -1, restored = false)
    }

/**
 * hex 墙封面预加载适配器（契约 §13.2 D5 的处置；D4 后**不再是独立缓存**）：
 * **按 renderedIndexes 预加载**，替代旧 GridCard 逐卡 produceState 的模式。
 *
 * 真正的封面读取/缓存（字节 LRU、in-flight 去重、失败集合）都在进程级
 * [dev.folia.player.integration.CoverRepository]；这里只保留「可见窗口 → 位图」的
 * Compose 快照状态，供 PolaroidCard 等渲染用（同一张 Bitmap，不会再解码一份）：
 * - [bitmaps]：本地专辑 id → 位图，走注入的 `loadCover`（同一份 CoverRepository）；
 * - [urlBitmaps]：远端 URL → 位图，直接调 [CoverRepository.loadUrl]（url@size key），
 *   所以和首页卡 / 详情页对同一 URL 的加载共享缓存与 in-flight。
 *
 * - [failed] / [urlFailed] 是 UI 状态：失败后显示固定占位并停止旋转图标，不再无限重试；
 * - 调度表 preloading / preloadingUrls 只是避免同一可见窗口重复 launch，
 *   真正的请求去重在 CoverRepository 里。
 */
class HexCoverCache(private val load: suspend (Long, Int) -> Bitmap?) {
    private var scope: CoroutineScope? = null
    private val preloading = mutableSetOf<Long>()
    private val preloadingUrls = mutableSetOf<String>()

    /** 已就绪的封面（albumId → Bitmap），快照状态。 */
    val bitmaps: SnapshotStateMap<Long, Bitmap> = mutableStateMapOf()

    /** 已就绪的远端封面（url → Bitmap），快照状态。 */
    val urlBitmaps: SnapshotStateMap<String, Bitmap> = mutableStateMapOf()

    /** 已尝试且失败的 albumId（用固定占位色）。SnapshotStateMap 兼作可观察 Set。 */
    val failed: SnapshotStateMap<Long, Unit> = mutableStateMapOf()

    /** 已尝试且失败的远端 URL。 */
    val urlFailed: SnapshotStateMap<String, Unit> = mutableStateMapOf()

    /** 挂到组合生命周期作用域（HexGridView 的持久 scope，不随可见窗口变化取消）。 */
    fun attach(scope: CoroutineScope) {
        this.scope = scope
    }

    /** 组合离开时解绑；只有仍是当前 scope 才清（防止新旧 scope 乱序）。 */
    fun detach(scope: CoroutineScope) {
        if (this.scope === scope) this.scope = null
    }

    /** 批量预加载（按 visibleIndexes 的封面集合调用）。 */
    fun preload(albumIds: Collection<Long>, sizePx: Int) {
        val target = scope ?: return
        for (id in albumIds) {
            if (id < 0 || bitmaps.containsKey(id) || failed.containsKey(id)) continue
            if (!preloading.add(id)) continue
            target.launch {
                try {
                    val bitmap = loadOrNull { load(id, sizePx) }
                    if (bitmap != null) {
                        bitmaps[id] = bitmap
                    } else {
                        failed[id] = Unit
                    }
                } finally {
                    preloading.remove(id)
                }
            }
        }
    }

    /**
     * 按远端 URL 批量预加载（在线歌直传封面地址的通道）。
     * 直接走共享 [CoverRepository]（缓存 key = `url:<url>@<sizePx>`），与首页卡 / 详情页
     * 对同一 URL 的加载共用缓存与 in-flight；不再直连 RemoteCoverLoader。
     */
    fun preloadUrls(urls: Collection<String>, sizePx: Int) {
        val target = scope ?: return
        for (url in urls) {
            if (url.isBlank() || urlBitmaps.containsKey(url) || urlFailed.containsKey(url)) continue
            if (!preloadingUrls.add(url)) continue
            target.launch {
                try {
                    val bitmap = loadOrNull { CoverRepository.loadUrl(url, sizePx) }
                    if (bitmap != null) {
                        urlBitmaps[url] = bitmap
                    } else {
                        urlFailed[url] = Unit
                    }
                } finally {
                    preloadingUrls.remove(url)
                }
            }
        }
    }

    /**
     * 按当前可见窗口裁剪本地位图映射：只额外保留可见项 + [extra] 张余量。
     * 位图本体由共享 [CoverRepository] 的字节 LRU 管理；这里若不裁剪，会把逛过的整条集合
     * （512px 约 1MB/张）的强引用一直攥在内存里，越逛越涨并挤掉 LRU 的淘汰意义。
     */
    fun retainVisible(visibleAlbumIds: Set<Long>, visibleUrls: Set<String>, extra: Int = 12) {
        trimBitmaps(bitmaps, visibleAlbumIds, extra)
        trimBitmaps(urlBitmaps, visibleUrls, extra)
    }

    private fun <K> trimBitmaps(map: SnapshotStateMap<K, Bitmap>, visible: Set<K>, extra: Int) {
        val limit = visible.size + extra
        if (map.size <= limit) return
        var excess = map.size - limit
        for (key in map.keys.toList()) {
            if (excess <= 0) break
            if (key !in visible && map.remove(key) != null) excess--
        }
    }

    /** 取图取消不算失败（进组合离开 / 窗口变化不写 failed），其它异常按失败处理。 */
    private suspend fun loadOrNull(block: suspend () -> Bitmap?): Bitmap? = try {
        block()
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: Throwable) {
        null
    }
}
