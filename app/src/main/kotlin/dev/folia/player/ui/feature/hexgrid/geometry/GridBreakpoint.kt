package dev.folia.player.ui.feature.hexgrid.geometry

import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * 布局断点与半径派生（契约 10 号 §3）——**纯 Kotlin，禁止任何 Compose / Android 依赖**。
 *
 * 四档断点表来自 `useGridViewLayout.ts`；半径派生常量
 * （clipRadius 追加 200px、renderBufferFactor 0.75、可见性缓冲 96px）
 * 放在 `ui/theme/FoliaHexGrid.kt`，由视图层传入。
 */

/** 四档断点卡片盒（§3.1，单位 CSS px；08 号规范 1 px = 1 dp）。 */
data class GridCardBox(
    val cardWidth: Float,
    val cardHeight: Float,
    val spacingX: Float,
    val spacingY: Float,
    val maxDistance: Float,
    val lodStart: Float,
    val lodEnd: Float,
)

/** 四档断点表（resolveGridViewCardBox，按视口宽选档）。 */
fun resolveGridViewCardBox(viewportWidth: Float): GridCardBox = when {
    viewportWidth < 768f -> GridCardBox(
        cardWidth = 180f, cardHeight = 280f, spacingX = 205f, spacingY = 270f,
        maxDistance = 420f, lodStart = 280f, lodEnd = 320f,
    )
    viewportWidth < 1440f -> GridCardBox(
        cardWidth = 220f, cardHeight = 330f, spacingX = 250f, spacingY = 320f,
        maxDistance = 500f, lodStart = 340f, lodEnd = 385f,
    )
    viewportWidth < 2000f -> GridCardBox(
        cardWidth = 250f, cardHeight = 375f, spacingX = 285f, spacingY = 365f,
        maxDistance = 580f, lodStart = 400f, lodEnd = 450f,
    )
    else -> GridCardBox(
        cardWidth = 280f, cardHeight = 420f, spacingX = 320f, spacingY = 410f,
        maxDistance = 660f, lodStart = 450f, lodEnd = 510f,
    )
}

/**
 * 方卡盒（§3.3，major `gridCardLayout.ts`）：side = round(√(w·h))；
 * spacingX = round(spacingX · side/w)、spacingY = round(spacingY · side/h)
 * （两个比例相乘 ≈ 1，径向密度不变，maxDistance/lod 不需要调整）。
 *
 * 间距和 side 一样四舍五入：不取整时每轴差 0–1px，会随环数累积成一圈错位
 * （major 对 side 与 spacing 都做 Math.round，不是只 round side）。
 */
fun squareGridCardBox(box: GridCardBox): GridCardBox {
    val side = sqrt(box.cardWidth * box.cardHeight).roundToInt().toFloat()
    val ratioX = side / box.cardWidth
    val ratioY = side / box.cardHeight
    return box.copy(
        cardWidth = side,
        cardHeight = side,
        spacingX = (box.spacingX * ratioX).roundToInt().toFloat(),
        spacingY = (box.spacingY * ratioY).roundToInt().toFloat(),
    )
}

/**
 * 横竖屏比例适配（Android 补充：可按比例缩小布局，不能把桌面断点原样塞进矮视口）：
 * 焦点卡高 = cardHeight × focusScale；若它超过视口高度的 [FOCUS_CARD_HEIGHT_FRACTION]，
 * 把**整只卡盒**（卡宽/卡高/间距/maxDistance/lodStart/lodEnd）等比缩小。
 *
 * 为什么整只缩小而不是只改 maxDistance：衰减距离、间距、LOD 都是相对卡盒定的，
 * 只改其中一个会让「卡片在屏幕上的密度 / 渐隐位置」与 major 的断点比例失配；等比缩小
 * 保留 major 的断点比例与衰减关系，maxDistance 仍是（缩放后的）卡盒自带值。
 * 竖屏手机（390×844）与平板（800×600）不触发；800×360 这类横屏手机会触发，
 * 焦点卡不再几乎占满整个视口高度。
 *
 * @param focusScale 焦点卡缩放（FoliaHexGrid.centerScale = 1.1），由调用方传，几何层不依赖 theme。
 */
fun fitGridViewCardBoxToViewport(
    box: GridCardBox,
    viewportHeight: Float,
    focusScale: Float,
): GridCardBox {
    if (viewportHeight <= 0f || box.cardHeight <= 0f || focusScale <= 0f) return box
    val maxCardHeight = viewportHeight * FOCUS_CARD_HEIGHT_FRACTION
    val focusCardHeight = box.cardHeight * focusScale
    if (focusCardHeight <= maxCardHeight) return box
    val factor = maxCardHeight / focusCardHeight
    return box.copy(
        cardWidth = box.cardWidth * factor,
        cardHeight = box.cardHeight * factor,
        spacingX = box.spacingX * factor,
        spacingY = box.spacingY * factor,
        maxDistance = box.maxDistance * factor,
        lodStart = box.lodStart * factor,
        lodEnd = box.lodEnd * factor,
    )
}

/** 焦点卡在视口高度里最多占的比例（超过则整只卡盒等比缩小；见 [fitGridViewCardBoxToViewport]）。 */
private const val FOCUS_CARD_HEIGHT_FRACTION = 0.70f

/** 拖拽边界（§5.2 dragBounds）：相机位移 dragX/dragY 的合法区间。 */
data class DragBounds(
    val left: Float,
    val right: Float,
    val top: Float,
    val bottom: Float,
) {
    fun clampX(value: Float): Float = value.coerceIn(left, right)
    fun clampY(value: Float): Float = value.coerceIn(top, bottom)

    companion object {
        val Zero = DragBounds(0f, 0f, 0f, 0f)
    }
}

/** 布局全景（§3.2 半径派生结果 + 盒参数）。 */
data class HexWallLayout(
    val box: GridCardBox,
    /** √((W/2)² + (H/2)²)。 */
    val viewportRadius: Float,
    /** viewportRadius + cardRadius + clipRadiusExtra。 */
    val clipRadius: Float,
    /** clipRadius + max(Sx, Sy) × renderBufferFactor。 */
    val renderRadius: Float,
    /** ceil(renderRadius / min(Sx, Sy)) + 1。 */
    val renderRing: Int,
)

/** 半径派生（§3.2，顺序固定，后项依赖前项）。 */
fun deriveHexWallLayout(
    box: GridCardBox,
    containerWidth: Float,
    containerHeight: Float,
    /** Token：clipRadius 追加量（200px 防快速拖拽 pop-in）。 */
    clipRadiusExtra: Float,
    /** Token：renderRadius 缓冲系数（0.75）。 */
    renderBufferFactor: Float,
): HexWallLayout {
    val halfW = containerWidth / 2f
    val halfH = containerHeight / 2f
    val viewportRadius = sqrt(halfW * halfW + halfH * halfH)
    val cardRadius = sqrt(box.cardWidth * box.cardWidth + box.cardHeight * box.cardHeight) / 2f
    val clipRadius = viewportRadius + cardRadius + clipRadiusExtra
    val renderRadius = clipRadius + max(box.spacingX, box.spacingY) * renderBufferFactor
    // major `GridView.tsx:379`：Math.ceil(renderRadius / min(spacing)) + 1。
    // 截断会在边缘少挂一环卡（快速拖拽时边缘露白），必须向上取整。
    val renderRing = ceil(renderRadius / min(box.spacingX, box.spacingY)).toInt() + 1
    return HexWallLayout(box, viewportRadius, clipRadius, renderRadius, renderRing)
}

/**
 * 拖拽边界（§5.2）：遍历全部 baseX/baseY 求极值，
 * buffer = max(0, 容器半边长 − 2·spacing)；left = −maxX − bufferX，其余对称。
 */
fun computeDragBounds(
    coords: List<HexGridCoord>,
    containerWidth: Float,
    containerHeight: Float,
    box: GridCardBox,
): DragBounds {
    if (coords.isEmpty()) return DragBounds.Zero
    var minX = Float.MAX_VALUE
    var maxX = -Float.MAX_VALUE
    var minY = Float.MAX_VALUE
    var maxY = -Float.MAX_VALUE
    for (c in coords) {
        if (c.baseX < minX) minX = c.baseX
        if (c.baseX > maxX) maxX = c.baseX
        if (c.baseY < minY) minY = c.baseY
        if (c.baseY > maxY) maxY = c.baseY
    }
    val bufferX = max(0f, containerWidth / 2f - 2f * box.spacingX)
    val bufferY = max(0f, containerHeight / 2f - 2f * box.spacingY)
    return DragBounds(
        left = -maxX - bufferX,
        right = -minX + bufferX,
        top = -maxY - bufferY,
        bottom = -minY + bufferY,
    )
}
