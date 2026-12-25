package dev.folia.player.ui.screen.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import dev.folia.player.ui.feature.hexgrid.geometry.CubeCoord
import dev.folia.player.ui.feature.hexgrid.geometry.HexFrameOptions
import dev.folia.player.ui.feature.hexgrid.geometry.HexGridCoord
import dev.folia.player.ui.feature.hexgrid.geometry.computeHexCardFrame
import dev.folia.player.ui.theme.FoliaHexGrid
import dev.folia.player.ui.theme.FoliaTheme
import kotlin.math.min
import kotlin.math.roundToInt

/** 设置预览用的 7 个示例封面（major `SAMPLE_COVERS` 镜像）。 */
private val SAMPLE_COVERS = listOf(
    Color(0xFF6D5A8C),
    Color(0xFF3F6F7A),
    Color(0xFFA8664B),
    Color(0xFF56745A),
    Color(0xFF8A4F5D),
    Color(0xFF4D5F8F),
    Color(0xFF8C7A45),
)

private const val PREVIEW_CARD_COUNT = 7
private const val PREVIEW_CARD_GAP = 10f
private const val PREVIEW_DESIGN_HEIGHT = 90f
private const val PREVIEW_DESIGN_WIDTH = 66f
private const val PREVIEW_SQUARE_SIDE = 78f

/**
 * 设置 → 主页与歌单 → 网格卡片：七张卡横向排开的实时预览（对应 major
 * `GridCardsPreview`）。首尾两张在预览的最远处、中间一张在中心，尺寸与透明度直接调用
 * `computeHexCardFrame`——预览不会和墙上真实衰减逻辑各说各话。
 *
 * Android 适配：桌面设计宽 7 × 66 + 6 × 10 = 522，手机设置内容区只有约 300–340dp。
 * 整条预览按可用宽度等比例缩小（不裁掉两端卡片），高度固定 136 与 major 一致；
 * 同时保留 `fullBleed && square` 的方形卡（78×78）分支。
 */
@Composable
fun GridCardsPreview(
    minScale: Float,
    minOpacity: Float,
    fullBleedCover: Boolean,
    squareCards: Boolean,
    modifier: Modifier = Modifier,
) {
    val colors = FoliaTheme.colors
    val square = fullBleedCover && squareCards
    val designWidth = (if (square) PREVIEW_SQUARE_SIDE else PREVIEW_DESIGN_WIDTH) * PREVIEW_CARD_COUNT +
        PREVIEW_CARD_GAP * (PREVIEW_CARD_COUNT - 1)
    val designHeight = if (square) PREVIEW_SQUARE_SIDE else PREVIEW_DESIGN_HEIGHT
    val density = LocalDensity.current

    BoxWithConstraints(modifier = modifier.fillMaxSize()) {
        // 两侧各留 12dp，卡片不贴预览框边。
        val usable = (maxWidth.value - 24f).coerceAtLeast(1f)
        val fit = min(1f, usable / designWidth)
        val cardWidth = (if (square) PREVIEW_SQUARE_SIDE else PREVIEW_DESIGN_WIDTH) * fit
        val cardHeight = designHeight * fit
        val gap = PREVIEW_CARD_GAP * fit
        val pitch = cardWidth + gap
        val middle = (PREVIEW_CARD_COUNT - 1) / 2f
        val options = remember(minScale, minOpacity, cardWidth, cardHeight, pitch, fullBleedCover, squareCards) {
            HexFrameOptions(
                maxDistance = (middle * pitch).coerceAtLeast(1f),
                clipRadius = Float.MAX_VALUE,
                viewportHalfWidth = Float.MAX_VALUE / 4f,
                viewportHalfHeight = Float.MAX_VALUE / 4f,
                cardHalfWidth = cardWidth / 2f,
                cardHalfHeight = cardHeight / 2f,
                visibilityBuffer = 0f,
                centerScale = FoliaHexGrid.centerScale,
                minScale = minScale,
                minOpacity = minOpacity,
                lodStart = 0f,
                lodEnd = 0f,
                playRevealRadius = 1f,
                playMinScale = 0.8f,
                zCenter = FoliaHexGrid.zCenter,
                zFalloff = FoliaHexGrid.zFalloff,
            )
        }
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            for (index in 0 until PREVIEW_CARD_COUNT) {
                val frame = computeHexCardFrame(
                    HexGridCoord(
                        index = index,
                        cube = CubeCoord(0, 0, 0),
                        baseX = (index - middle) * pitch,
                        baseY = 0f,
                    ),
                    dragX = 0f,
                    dragY = 0f,
                    options = options,
                )
                val color = SAMPLE_COVERS[index % SAMPLE_COVERS.size]
                val shape = RoundedCornerShape(6.dp)
                Box(
                    modifier = Modifier
                        .align(Alignment.Center)
                        .zIndex(frame.zIndex.toFloat())
                        .graphicsLayer {
                            translationX = with(density) { frame.centerX.dp.toPx() }
                            translationY = with(density) { frame.centerY.dp.toPx() }
                            scaleX = frame.scale
                            scaleY = frame.scale
                            alpha = frame.opacity
                        }
                        .width(cardWidth.dp)
                        .height(cardHeight.dp)
                        .shadow(2.dp, shape)
                        .border(1.dp, colors.line, shape)
                        .clip(shape)
                        .background(colors.card),
                ) {
                    if (fullBleedCover) {
                        Box(
                            Modifier
                                .fillMaxWidth()
                                .height(cardHeight.dp)
                                .background(color),
                        )
                        Box(
                            Modifier
                                .fillMaxSize()
                                .background(
                                    Brush.verticalGradient(
                                        listOf(
                                            Color.Transparent,
                                            Color.Black.copy(alpha = 0.20f),
                                            Color.Black.copy(alpha = 0.55f),
                                        ),
                                    ),
                                ),
                        )
                    } else {
                        Box(
                            Modifier
                                .fillMaxWidth()
                                .height((designHeight * 0.666f * fit).dp)
                                .background(color),
                        )
                    }
                    // 底部两行假文字（major: 第一行 80% 宽 / 第二行 60% 宽）
                    Box(
                        Modifier
                            .align(Alignment.BottomStart)
                            .fillMaxWidth()
                            .padding(horizontal = 8.dp, vertical = 8.dp),
                    ) {
                        val line = if (fullBleedCover) Color.White else colors.primary
                        Box(
                            Modifier
                                .fillMaxWidth(0.8f)
                                .height(4.dp)
                                .clip(RoundedCornerShape(percent = 50))
                                .background(line.copy(alpha = 0.80f)),
                        )
                        Box(
                            Modifier
                                .padding(top = 6.dp)
                                .fillMaxWidth(0.6f)
                                .height(4.dp)
                                .clip(RoundedCornerShape(percent = 50))
                                .background(line.copy(alpha = 0.35f)),
                        )
                    }
                }
            }
        }
    }
}

/** 数值显示成整数百分比（滑杆右侧与预览共用）。 */
internal fun percentText(value: Float): String = "${(value * 100f).roundToInt()}%"


/**
 * 首页卡片样式（grid3d_card_style）的选择示意：三张卡里中间那张在前，
 * 左边「图片」用纯封面、右边「卡片」用相纸框 + 两行标题（major `HomeCardStylePicture`）。
 */
@Composable
fun HomeCardStylePicture(style: String, modifier: Modifier = Modifier) {
    val colors = FoliaTheme.colors
    val covers = listOf(SAMPLE_COVERS[1], SAMPLE_COVERS[2], SAMPLE_COVERS[0])
    Row(
        modifier = modifier.fillMaxSize(),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        covers.forEachIndexed { index, color ->
            val front = index == 1
            if (style == "image") {
                Box(
                    Modifier
                        .size(if (front) 40.dp else 30.dp)
                        .alpha(if (front) 1f else 0.55f)
                        .clip(RoundedCornerShape(6.dp))
                        .background(color),
                )
            } else {
                val side = if (front) 30.dp else 22.dp
                Column(
                    Modifier
                        .alpha(if (front) 1f else 0.55f)
                        .clip(RoundedCornerShape(5.dp))
                        .background(colors.raise)
                        .padding(3.dp),
                ) {
                    Box(
                        Modifier
                            .size(side)
                            .clip(RoundedCornerShape(3.dp))
                            .background(color),
                    )
                    Box(
                        Modifier
                            .padding(top = 3.dp)
                            .width(side * 0.75f)
                            .height(2.dp)
                            .clip(RoundedCornerShape(percent = 50))
                            .background(colors.primary.copy(alpha = 0.8f)),
                    )
                    Box(
                        Modifier
                            .padding(top = 2.dp)
                            .width(side * 0.5f)
                            .height(2.dp)
                            .clip(RoundedCornerShape(percent = 50))
                            .background(colors.primary.copy(alpha = 0.35f)),
                    )
                }
            }
            if (index < covers.lastIndex) Spacer(Modifier.width(6.dp))
        }
    }
}
