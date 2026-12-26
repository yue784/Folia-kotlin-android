package dev.folia.player.ui.kit

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties
import dev.folia.domain.model.PlayerControlSlotAction
import dev.folia.player.ui.icons.FoliaIcons
import dev.folia.player.ui.theme.FoliaTheme
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * 胶囊槽位原地更换浮层（移植上游 `PlayerControlSlotPicker.tsx`）：
 * - 296 宽、`rounded-3xl p-2`（24dp 圆角 + 8dp 内边距）玻璃浮层，底边停在锚点顶边上方 12dp（`ANCHOR_GAP_PX`）；
 * - 水平方向以锚点中心居中，并夹在视口安全区内（`VIEWPORT_MARGIN_PX = 8`）；
 * - 4 列动作网格（15 项），当前动作 `bg-current/12` 高亮，另一侧槽位正放的动作带「在另一侧」小字（选它 = 互换）；
 * - 底部一行「更多设置…」通往 设置 › 播放控制；
 * - 点浮层外或返回键收起（Popup focusable，系统处理）。
 *
 * 安卓横竖屏适配：
 * - 锚点用真实窗口坐标（[anchorBounds] = 胶囊 / 槽位按钮的 `boundsInWindow`），不再用固定高度从屏幕底反推，
 *   这样展开态（有无快捷栏、隐藏进度条）和系统栏 / 挖孔场景下都停在胶囊正上方；
 * - 上方空间不足时自动翻到锚点下方，或按上方可用高度限高并在层内滚动；
 * - 矮屏（横屏 / 小窗）改用 5 列、加宽到 360 并收紧纵向内边距，减少滚动距离。
 */
@Composable
fun FoliaSlotPicker(
    title: String,
    current: PlayerControlSlotAction,
    other: PlayerControlSlotAction,
    iconFor: (PlayerControlSlotAction) -> ImageVector,
    labelFor: (PlayerControlSlotAction) -> String,
    onSelect: (PlayerControlSlotAction) -> Unit,
    onOpenSettings: () -> Unit,
    onDismiss: () -> Unit,
    /** 锚点矩形（窗口坐标 px）：胶囊或槽位按钮的 `boundsInWindow()`。 */
    anchorBounds: Rect,
) {
    val colors = FoliaTheme.colors
    val isDark = colors.isDark
    val surface = capsuleGlassSurface(isDark)
    val configuration = LocalConfiguration.current
    val density = LocalDensity.current
    val layoutDirection = LocalLayoutDirection.current
    val safeDrawing = WindowInsets.safeDrawing
    val screenWidthDp = configuration.screenWidthDp
    // 矮屏（横屏 / 分屏小窗）标记：加密到 5 列并加宽，压缩纵向间距。
    val dense = configuration.screenHeightDp < 480
    val columns = if (dense) 5 else 4
    val maxPickerWidth = if (dense) 360 else 296
    val widthDp = minOf(maxPickerWidth, screenWidthDp - 16).coerceAtLeast(200)
    val ink = if (isDark) Color(0xFFF4F4F5) else Color(0xFF18181B)

    // 锚点在窗口里的真实位置；还没量出来（例如首帧）就不画，等布局回调刷新后再出现。
    val anchorReady = anchorBounds.height > 0f && anchorBounds.width > 0f

    val safeTopPx = safeDrawing.getTop(density).toFloat()
    val safeBottomPx = safeDrawing.getBottom(density).toFloat()
    val safeLeftPx = safeDrawing.getLeft(density, layoutDirection).toFloat()
    val safeRightPx = safeDrawing.getRight(density, layoutDirection).toFloat()
    val gapPx = with(density) { 12.dp.toPx() }
    val gutterPx = with(density) { 8.dp.toPx() }
    val view = LocalView.current
    val windowWidthPx = view.rootView.width.takeIf { it > 0 }
        ?: with(density) { configuration.screenWidthDp.dp.toPx() }.toInt()
    val windowHeightPx = view.rootView.height.takeIf { it > 0 }
        ?: with(density) { configuration.screenHeightDp.dp.toPx() }.toInt()

    // 锚点上方 / 下方到安全区的可用高度：优先上方（上游 bottom = viewportHeight - anchor.top + 12），
    // 上方放不下且下方更宽裕时翻到下方，两边都放不下就限高 + 滚动。
    val aboveRoomPx = if (anchorReady) {
        max(anchorBounds.top - gapPx - (safeTopPx + gutterPx), 0f)
    } else {
        0f
    }
    val belowRoomPx = if (anchorReady) {
        max((windowHeightPx - safeBottomPx - gutterPx) - (anchorBounds.bottom + gapPx), 0f)
    } else {
        0f
    }
    val availableHeightDp = with(density) {
        (windowHeightPx - safeTopPx - safeBottomPx - gutterPx * 2).toDp()
    }.coerceAtLeast(0.dp)
    val roomHeightDp = with(density) { max(aboveRoomPx, belowRoomPx).toDp() }
    val maxHeightDp = (if (roomHeightDp > 0.dp) roomHeightDp else availableHeightDp)
        .coerceAtMost(availableHeightDp)

    if (!anchorReady) return

    val anchorTopPx = anchorBounds.top
    val anchorBottomPx = anchorBounds.bottom
    val anchorCenterXPx = anchorBounds.center.x
    val positionProvider = remember(
        anchorTopPx,
        anchorBottomPx,
        anchorCenterXPx,
        windowWidthPx,
        windowHeightPx,
        safeTopPx,
        safeBottomPx,
        safeLeftPx,
        safeRightPx,
        gapPx,
        gutterPx,
    ) {
        object : PopupPositionProvider {
            override fun calculatePosition(
                anchorBounds: IntRect,
                windowSize: IntSize,
                layoutDirection: LayoutDirection,
                popupContentSize: IntSize,
            ): IntOffset {
                val widthPx = popupContentSize.width.toFloat()
                val heightPx = popupContentSize.height.toFloat()
                val minTop = safeTopPx + gutterPx
                val maxBottom = (if (windowSize.height > 0) windowSize.height else windowHeightPx) -
                    safeBottomPx - gutterPx

                val aboveTop = anchorTopPx - gapPx - heightPx
                val fitsAbove = aboveTop >= minTop
                val belowTop = anchorBottomPx + gapPx
                val fitsBelow = belowTop + heightPx <= maxBottom
                val useAbove = fitsAbove || !fitsBelow
                val rawTop = if (useAbove) aboveTop else belowTop
                val top = rawTop.coerceIn(minTop, max(minTop, maxBottom - heightPx))

                val minLeft = safeLeftPx + gutterPx
                val maxLeft = max(
                    minLeft,
                    (if (windowSize.width > 0) windowSize.width else windowWidthPx) -
                        safeRightPx - gutterPx - widthPx,
                )
                val left = (anchorCenterXPx - widthPx / 2f).coerceIn(minLeft, maxLeft)
                return IntOffset(left.roundToInt(), top.roundToInt())
            }
        }
    }

    Popup(
        popupPositionProvider = positionProvider,
        onDismissRequest = onDismiss,
        properties = PopupProperties(focusable = true),
    ) {
        // 独立窗口（Popup）拿不到宿主窗口的录制图层，按 API 31+ 的窗口背景模糊（blur-behind）还原
        // 上游 `backdrop-blur-xl`；拿不到时退回更实的底色。
        val windowBlur = rememberWindowBlurBehind(CapsuleBlurRadius)
        val shape = RoundedCornerShape(24.dp)
        FoliaGlassBox(
            backdrop = null,
            blurRadius = CapsuleBlurRadius,
            fill = surface.fill,
            fallbackFill = if (windowBlur) surface.fill else surface.fallbackFill,
            shape = shape,
            borderColor = surface.edge,
            borderWidth = 1.dp,
            shadowElevation = CapsuleShadowElevation,
            shadowColor = Color.Black.copy(alpha = 0.25f),
            modifier = Modifier
                .width(widthDp.dp)
                .heightIn(max = maxHeightDp),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(8.dp),
            ) {
            Text(
                text = title,
                color = ink.copy(alpha = 0.55f),
                fontSize = 11.sp,
                fontWeight = FontWeight.Medium,
                modifier = Modifier.padding(start = 8.dp, end = 8.dp, top = 4.dp, bottom = 6.dp),
            )
            PlayerControlSlotAction.entries.chunked(columns).forEach { row ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    row.forEach { action ->
                        SlotPickerOption(
                            action = action,
                            icon = iconFor(action),
                            label = labelFor(action),
                            isCurrent = action == current,
                            isOther = action == other,
                            ink = ink,
                            dense = dense,
                            modifier = Modifier.weight(1f),
                            onClick = { onSelect(action) },
                        )
                    }
                    repeat(columns - row.size) {
                        Box(Modifier.weight(1f))
                    }
                }
            }
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 4.dp)
                    .height(1.dp)
                    .background(ink.copy(alpha = 0.08f)),
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .foliaClickable(onClick = onOpenSettings)
                    .padding(horizontal = 12.dp, vertical = 8.dp)
                    .alpha(0.60f),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    imageVector = FoliaIcons.Settings2,
                    contentDescription = null,
                    tint = ink,
                    modifier = Modifier.size(14.dp),
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = "更多设置…",
                    color = ink,
                    fontSize = 12.sp,
                )
            }
            }
        }
    }
}

@Composable
private fun SlotPickerOption(
    action: PlayerControlSlotAction,
    icon: ImageVector,
    label: String,
    isCurrent: Boolean,
    isOther: Boolean,
    ink: Color,
    dense: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(16.dp))
            .background(if (isCurrent) ink.copy(alpha = 0.12f) else Color.Transparent)
            .foliaClickable(onClick = onClick)
            .padding(horizontal = 4.dp, vertical = if (dense) 6.dp else 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Icon(
            imageVector = icon,
            contentDescription = label,
            tint = ink.copy(alpha = if (isCurrent) 1f else 0.70f),
            modifier = Modifier.size(if (dense) 17.dp else 18.dp),
        )
        Text(
            text = label,
            color = ink.copy(alpha = if (isCurrent) 1f else 0.65f),
            fontSize = 10.5.sp,
            lineHeight = 12.sp,
            fontWeight = if (isCurrent) FontWeight.SemiBold else FontWeight.Normal,
            textAlign = TextAlign.Center,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.fillMaxWidth(),
        )
        if (isOther) {
            Text(
                text = "在另一侧",
                color = ink.copy(alpha = 0.45f),
                fontSize = 9.sp,
                lineHeight = 10.sp,
                maxLines = 1,
            )
        }
    }
}
