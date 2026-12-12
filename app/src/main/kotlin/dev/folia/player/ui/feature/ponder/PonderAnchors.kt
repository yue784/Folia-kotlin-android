package dev.folia.player.ui.feature.ponder

import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.composed

/**
 * 可教锚点的登记表。
 *
 * 教程要「框住某个控件」，就需要知道它现在在屏幕上的矩形。Compose 没有 DOM 选择器，
 * 所以由控件自己在布局完成后把矩形交上来（[ponderAnchor]），覆盖层只读这张表。
 *
 * 为什么用 `mutableStateMapOf` 而不是普通 Map：覆盖层要在布局变化（旋转、分栏、键盘）
 * 之后重新画洞，必须能被观察到。写入前做一次近似比较，避免「布局 → 写状态 → 重组 →
 * 再布局」的抖动。
 */
class PonderAnchors {

    val rects = mutableStateMapOf<String, Rect>()

    fun put(id: String, rect: Rect) {
        if (rect.width <= 0f || rect.height <= 0f) return
        val previous = rects[id]
        if (previous != null && previous.isNearlyEqual(rect)) return
        rects[id] = rect
    }

    fun remove(id: String) {
        rects.remove(id)
    }

    fun rectOf(id: String): Rect? = rects[id]

    private fun Rect.isNearlyEqual(other: Rect): Boolean =
        kotlin.math.abs(left - other.left) < 0.5f &&
            kotlin.math.abs(top - other.top) < 0.5f &&
            kotlin.math.abs(right - other.right) < 0.5f &&
            kotlin.math.abs(bottom - other.bottom) < 0.5f
}

/** 没有 PonderHost 时（预览、独立测试）为 null，控件照常渲染，只是不登记锚点。 */
val LocalPonderAnchors = compositionLocalOf<PonderAnchors?> { null }

/**
 * 把一个 Compose 控件登记为可教锚点。
 *
 * 用法：`Modifier.ponderAnchor(PonderAnchorIds.HOME_TABS)`。
 * 锚点只影响教程覆盖层，不改变点击、长按、语义，也不增加一个可聚焦节点。
 */
fun Modifier.ponderAnchor(id: String): Modifier = composed {
    val anchors = LocalPonderAnchors.current
    if (anchors == null) return@composed this
    onGloballyPositioned { coordinates ->
        anchors.put(id, coordinates.boundsInRoot())
    }
}
