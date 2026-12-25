package dev.folia.player.ui.feature.bravais

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.slideInVertically
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.folia.player.ui.theme.FoliaTheme

// 墙面 Chrome 的共享类型与空墙说明（对应 major BravaisStageChrome / BravaisWallHint / WallBackButton）。
// 定位按钮、工具按钮的摆放由 BravaisStage（状态）与 HomePlayerBar（按钮 + 面板 + 浮岛）共同完成：
// 这里只放两边都要用的状态与空墙大字，避免互相 import 屏幕层。

/**
 * 空墙上的说明（major `BravaisWallHint` 的文案模型）。
 *
 * [title] 是墙上那段淡色大字，[body] 是下面更小的一行说明；两者写法与 major 的
 * `libraryBravaisHome.wallHint.*` 对齐（未连在线平台 / 登录过期 / 还没导入本地音乐）。
 * 只有 `BravaisStage` 的 `items` 为空时才画；别的空墙（空歌单、过滤无匹配）不传这个。
 */
data class BravaisWallHint(
    val title: String,
    val body: String? = null,
)

/**
 * 空墙说明层（major `BravaisWallHint` + `bravais.css .bravais-wall-hint`）。
 *
 * 画在墙与手势层之上、缝之下（由 `BravaisStage` 直接排在墙层之后），不接指针（拖动 / 点空白照常落到墙上）。
 * 区域由 Stage 按「缝两侧较宽（或较高）的一边」算好传进来；`items` 空时淡入、恢复内容时淡出，
 * 淡出途中保留上一条文字（major 的 `lastWallHintRef`）。
 */
@Composable
internal fun BravaisWallHintOverlay(
    hint: BravaisWallHint?,
    shown: Boolean,
    leftDp: Float,
    topDp: Float,
    widthDp: Float,
    heightDp: Float,
    viewportWidthDp: Float,
    /** 横缝（视口上下分开）时把上下留白收窄成 major 的 32 / 96。 */
    horizontalSeam: Boolean,
    reducedMotion: Boolean,
    modifier: Modifier = Modifier,
) {
    if (hint == null) return
    val colors = FoliaTheme.colors
    val fade by animateFloatAsState(
        targetValue = if (shown) 1f else 0f,
        animationSpec = tween(durationMillis = if (reducedMotion) 0 else 320),
        label = "bravaisWallHint",
    )
    // 外框就是「较宽那一边」的区间；留白与字号都对齐 bravais.css / bravaisSeamRow.css。
    val sidePad = (viewportWidthDp * 0.04f).coerceIn(20f, 64f)
    val topPad = if (horizontalSeam) 32f else 72f
    val bottomPad = if (horizontalSeam) 96f else 112f
    val titlePx = (viewportWidthDp * 0.032f).coerceIn(24f, 48f)
    val bodyPx = (viewportWidthDp * 0.011f).coerceIn(13f, 16f)

    Box(
        modifier = modifier
            .offset(x = leftDp.dp, y = topDp.dp)
            .width(widthDp.dp)
            .height(heightDp.dp)
            .alpha(fade)
            .padding(start = sidePad.dp, end = sidePad.dp, top = topPad.dp, bottom = bottomPad.dp),
        contentAlignment = Alignment.Center,
    ) {
        // 换了一条说明：新文字从头淡入（key 变化重建入场动画）；同一条不重放。
        key(hint.title, hint.body) {
            val visibleState = remember {
                MutableTransitionState(false).apply { targetState = true }
            }
            AnimatedVisibility(
                visibleState = visibleState,
                enter = fadeIn(tween(durationMillis = if (reducedMotion) 0 else 500)) +
                    slideInVertically(tween(durationMillis = if (reducedMotion) 0 else 500)) { 6 },
            ) {
                Column(
                    modifier = Modifier.widthIn(max = 448.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(
                        text = hint.title,
                        color = colors.primary.copy(alpha = 0.22f),
                        fontSize = titlePx.sp,
                        lineHeight = (titlePx * 1.18f).sp,
                        letterSpacing = (-0.01f * titlePx).sp,
                        fontWeight = FontWeight.Bold,
                        textAlign = TextAlign.Center,
                    )
                    val body = hint.body
                    if (!body.isNullOrBlank()) {
                        Spacer(Modifier.height((bodyPx * 0.9f).dp))
                        Text(
                            text = body,
                            color = colors.primary.copy(alpha = 0.36f),
                            fontSize = bodyPx.sp,
                            lineHeight = (bodyPx * 1.65f).sp,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.widthIn(max = 480.dp),
                        )
                    }
                }
            }
        }
    }
}
