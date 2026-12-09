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
import dev.folia.player.integration.RemoteCoverLoader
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
 * hex 墙封面缓存（契约 §13.2 D5 的处置）：
 * **按 renderedIndexes 预加载**，替代旧 GridCard 逐卡 produceState 的模式。
 *
 * 两条通道并存，都是同一份快照状态：
 * - [bitmaps]：按专辑 id（本地 MediaStore 或在线合成 id），走统一的 [load]；
 * - [urlBitmaps]：按远端 URL 直取（在线歌 `Track.coverUrl` 直传，绕开合成 id）。
 *
 * - 失败集合也进快照状态，失败后用固定占位色，不再无限重试；
 * - in-flight 去重保证同一 albumId / URL 只有一个加载协程。
 */
class HexCoverCache(private val load: suspend (Long, Int) -> Bitmap?) {
    private var scope: CoroutineScope? = null
    private val inflight = mutableSetOf<Long>()
    private val inflightUrls = mutableSetOf<String>()

    /** 已就绪的封面（albumId → Bitmap），快照状态。 */
    val bitmaps: SnapshotStateMap<Long, Bitmap> = mutableStateMapOf()

    /** 已就绪的远端封面（url → Bitmap），快照状态。 */
    val urlBitmaps: SnapshotStateMap<String, Bitmap> = mutableStateMapOf()

    /** 已尝试且失败的 albumId（用固定占位色）。SnapshotStateMap 兼作可观察 Set。 */
    val failed: SnapshotStateMap<Long, Unit> = mutableStateMapOf()

    /** 已尝试且失败的远端 URL。 */
    val urlFailed: SnapshotStateMap<String, Unit> = mutableStateMapOf()

    /** 挂到组合生命周期作用域（HexGridView 的 LaunchedEffect）。 */
    fun attach(scope: CoroutineScope) {
        this.scope = scope
    }

    /** 批量预加载（按 visibleIndexes 的封面集合调用）。 */
    fun preload(albumIds: Collection<Long>, sizePx: Int) {
        val target = scope ?: return
        for (id in albumIds) {
            if (id < 0 || bitmaps.containsKey(id) || inflight.contains(id) || failed.containsKey(id)) continue
            inflight.add(id)
            target.launch {
                val bitmap = runCatching { load(id, sizePx) }.getOrNull()
                if (bitmap != null) {
                    bitmaps[id] = bitmap
                } else {
                    failed[id] = Unit
                }
                inflight.remove(id)
            }
        }
    }

    /** 按远端 URL 批量预加载（在线歌直传封面地址的兜底通道）。 */
    fun preloadUrls(urls: Collection<String>, sizePx: Int) {
        val target = scope ?: return
        for (url in urls) {
            if (url.isBlank() || urlBitmaps.containsKey(url) || inflightUrls.contains(url) || urlFailed.containsKey(url)) continue
            inflightUrls.add(url)
            target.launch {
                val bitmap = runCatching { RemoteCoverLoader.load(url, sizePx) }.getOrNull()
                if (bitmap != null) {
                    urlBitmaps[url] = bitmap
                } else {
                    urlFailed[url] = Unit
                }
                inflightUrls.remove(url)
            }
        }
    }
}
