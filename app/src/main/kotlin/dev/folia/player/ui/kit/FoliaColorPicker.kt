package dev.folia.player.ui.kit

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.folia.domain.color.HexColor
import dev.folia.domain.color.Hsv
import dev.folia.player.ui.theme.FoliaRadius
import dev.folia.player.ui.theme.FoliaSpacing
import dev.folia.player.ui.theme.FoliaTheme

/**
 * 取色器（对应 sonnet `settings/kit/ColorPicker.tsx`）。
 *
 * 四段，自上而下：
 * 1. 饱和度 × 明度面板（`Brush` 两层叠出来的原版同一张图），拖或点都能取色；
 * 2. 色相条（六段渐变），拖或点选色相；
 * 3. HEX 输入（同步显示当前值，六位或三位缩写都收）；
 * 4. 可选色板（最多 12 个）。
 *
 * 与 sonnet 的差异只在交互节奏：拖动时只动本地手柄（面板跟手），松手才 [onChange] 落盘——
 * 安卓上每次拖动都写 DataStore 会卡住面板，而原版也是靠 `useColorPreviewThrottle` 节流的。
 */
@Composable
fun FoliaColorPicker(
    value: String,
    onChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    swatches: List<String> = emptyList(),
    areaHeight: Dp = 140.dp,
) {
    val colors = FoliaTheme.colors
    val currentRgb = HexColor.parse(value) ?: HexColor.parse(HexColor.FALLBACK)!!
    var hsv by remember(value) { mutableStateOf(HexColor.toHsv(currentRgb)) }
    var hexText by remember(value) { mutableStateOf(HexColor.format(currentRgb).uppercase()) }

    /** 本地只动手柄；[commit] 为真时（松手 / 点按）才写回设置。 */
    fun place(next: Hsv, commit: Boolean) {
        hsv = next
        val rgb = HexColor.fromHsv(next)
        hexText = HexColor.format(rgb).uppercase()
        if (commit) onChange(HexColor.format(rgb))
    }

    Column(modifier = modifier.fillMaxWidth()) {

        // ---- 饱和度 × 明度 ----
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxWidth()
                .height(areaHeight)
                .clip(RoundedCornerShape(FoliaRadius.md))
                .border(1.dp, colors.line2, RoundedCornerShape(FoliaRadius.md)),
        ) {
            val widthPx = with(LocalDensity.current) { maxWidth.toPx() }
            val heightPx = with(LocalDensity.current) { areaHeight.toPx() }
            Canvas(
                modifier = Modifier
                    .fillMaxSize()
                    .pointerInput(Unit) {
                        detectTapGestures { offset ->
                            place(
                                hsv.copy(
                                    saturation = (offset.x / widthPx).coerceIn(0f, 1f),
                                    value = (1f - offset.y / heightPx).coerceIn(0f, 1f),
                                ),
                                commit = true,
                            )
                        }
                    }
                    .pointerInput(Unit) {
                        detectDragGestures(
                            onDragEnd = { onChange(HexColor.format(HexColor.fromHsv(hsv))) },
                        ) { change, _ ->
                            change.consume()
                            place(
                                hsv.copy(
                                    saturation = (change.position.x / widthPx).coerceIn(0f, 1f),
                                    value = (1f - change.position.y / heightPx).coerceIn(0f, 1f),
                                ),
                                commit = false,
                            )
                        }
                    },
            ) {
                drawRect(Brush.horizontalGradient(listOf(Color.White, argb(HexColor.hueColor(hsv.hue)))))
                drawRect(Brush.verticalGradient(listOf(Color.Transparent, Color.Black)))
            }
            // 手柄：白圈，深浅底上都看得见。
            Box(
                modifier = Modifier
                    .offset(
                        x = maxWidth * hsv.saturation - 8.dp,
                        y = areaHeight * (1f - hsv.value) - 8.dp,
                    )
                    .size(16.dp)
                    .clip(CircleShape)
                    .border(2.dp, Color.White, CircleShape),
            )
        }

        Spacer(Modifier.height(FoliaSpacing.sm))

        // ---- 色相条 ----
        val hueColors = listOf(0f, 60f, 120f, 180f, 240f, 300f, 360f).map { argb(HexColor.hueColor(it)) }
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(12.dp)
                .clip(RoundedCornerShape(6.dp))
                .pointerInput(Unit) {
                    fun pick(x: Float, commit: Boolean) {
                        val fraction = (x / size.width.toFloat()).coerceIn(0f, 1f)
                        place(hsv.copy(hue = fraction * 360f), commit)
                    }
                    detectTapGestures { pick(it.x, commit = true) }
                }
                .pointerInput(Unit) {
                    detectDragGestures(
                        onDragEnd = { onChange(HexColor.format(HexColor.fromHsv(hsv))) },
                    ) { change, _ ->
                        change.consume()
                        val fraction = (change.position.x / size.width.toFloat()).coerceIn(0f, 1f)
                        place(hsv.copy(hue = fraction * 360f), commit = false)
                    }
                },
        ) {
            Canvas(Modifier.fillMaxSize()) {
                drawRect(Brush.horizontalGradient(hueColors))
            }
            BoxWithConstraints(Modifier.fillMaxSize()) {
                Box(
                    modifier = Modifier
                        .offset(x = (maxWidth * (hsv.hue / 360f)).coerceIn(0.dp, maxWidth - 4.dp))
                        .width(4.dp)
                        .height(12.dp)
                        .background(Color.White),
                )
            }
        }

        Spacer(Modifier.height(FoliaSpacing.sm))

        // ---- HEX ----
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                modifier = Modifier
                    .size(28.dp)
                    .clip(RoundedCornerShape(6.dp))
                    .background(argb(currentRgb))
                    .border(1.dp, colors.line2, RoundedCornerShape(6.dp)),
            )
            Spacer(Modifier.width(FoliaSpacing.sm))
            FoliaTextField(
                value = hexText,
                onValueChange = { text ->
                    val cleaned = text.uppercase().filter { it == '#' || it in "0123456789ABCDEF" }.take(7)
                    hexText = cleaned
                    val rgb = HexColor.parse(cleaned) ?: return@FoliaTextField
                    hsv = HexColor.toHsv(rgb)
                    onChange(HexColor.format(rgb))
                },
                modifier = Modifier.weight(1f),
                placeholder = "#161419",
                keyboardType = KeyboardType.Ascii,
            )
        }

        if (swatches.isNotEmpty()) {
            Spacer(Modifier.height(FoliaSpacing.sm))
            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(FoliaSpacing.xs),
            ) {
                swatches.take(12).forEach { swatch ->
                    val rgb = HexColor.parse(swatch) ?: return@forEach
                    val selected = HexColor.parse(value) == rgb
                    Box(
                        modifier = Modifier
                            .size(28.dp)
                            .clip(RoundedCornerShape(6.dp))
                            .background(argb(rgb))
                            .border(
                                width = if (selected) 2.dp else 1.dp,
                                color = if (selected) colors.accent else colors.line2,
                                shape = RoundedCornerShape(6.dp),
                            )
                            .foliaClickable {
                                val picked = HexColor.toHsv(rgb)
                                hsv = picked
                                hexText = HexColor.format(rgb).uppercase()
                                onChange(HexColor.format(rgb))
                            },
                    )
                }
            }
        }
    }
}

/** `0xRRGGBB` → 不透明 Compose 颜色（`Color(Int)` 把 Int 当 ARGB，直接传会变成透明）。 */
private fun argb(rgb: Int): Color = Color(0xFF000000.toInt() or rgb)
