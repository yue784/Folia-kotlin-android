package dev.folia.player.ui.kit

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import dev.folia.player.ui.icons.FoliaIcons
import dev.folia.player.ui.theme.FoliaTheme
import dev.folia.player.ui.theme.LocalReducedMotion
import kotlinx.coroutines.launch

/**
 * 一颗「定位正在播放」按钮在页面上的投影（取代原先的本地 `BravaisWallLocateState`）。
 *
 * 是否显示由宿主决定（首页只在当前页有正在播放的那首时给，集合 / 歌单 / Lattice 有当前曲就给）；
 * 是否点亮 [isHere]、是否在等回答 [isSeeking] 来自统一 locator 服务 / 页面自身数据。
 */
@Immutable
data class GridLocateUi(
    val isHere: Boolean,
    val isSeeking: Boolean = false,
    val title: String = "在这一页定位正在播放的歌",
    val onClick: () -> Unit,
)

/**
 * 40dp 圆形「定位正在播放」按钮（逐项对齐 major `GridLocateButton.tsx` + `index.css .locate-*`）：
 *
 * - 40dp 圆、玻璃底（夜间黑 40% / 日光白 70%）、10dp 投影、18dp 准星（[FoliaIcons.Crosshair]，
 *   复用上游 lucide 图标，不自绘 glyph）；
 * - [isHere] 时准星用强调色点亮；
 * - 每次点按：外圈扩散一次（520ms，scale 1→1.9、opacity .9→0）+ 准星转动落定（420ms，
 *   rotate -90°→0、scale .6→1，带一点过冲）；
 * - [isSeeking]（这一页正在被问）：外圈持续呼吸（1100ms 循环，scale 1→1.9、opacity .9→0）；
 * - 降级动效：不播扩散 / 转动，呼吸圈停在静态（opacity .9）。
 *
 * 可访问性：整颗按钮是 Button，读屏名 = [GridLocateUi.title]；在等回答时附带状态说明。
 */
@Composable
fun GridLocateButton(
    ui: GridLocateUi,
    modifier: Modifier = Modifier,
) {
    GridLocateButton(
        isHere = ui.isHere,
        isSeeking = ui.isSeeking,
        title = ui.title,
        onClick = ui.onClick,
        modifier = modifier,
    )
}

@Composable
fun GridLocateButton(
    isHere: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    title: String = "在这一页定位正在播放的歌",
    isSeeking: Boolean = false,
) {
    val colors = FoliaTheme.colors
    val reducedMotion = LocalReducedMotion.current
    var presses by remember { mutableIntStateOf(0) }
    val ringProgress = remember { Animatable(0f) }
    val markProgress = remember { Animatable(0f) }
    // 初始就是「动画已结束」状态：presses == 0 不画扩散圈、准星保持静止。
    LaunchedEffect(presses) {
        if (presses == 0 || reducedMotion) return@LaunchedEffect
        ringProgress.snapTo(0f)
        markProgress.snapTo(0f)
        // 上游两段并行动画：外圈扩散 520ms、准星转动落定 420ms。
        kotlinx.coroutines.coroutineScope {
            launch {
                ringProgress.animateTo(
                    targetValue = 1f,
                    animationSpec = tween(
                        durationMillis = 520,
                        easing = CubicBezierEasing(0.2f, 0.7f, 0.2f, 1f),
                    ),
                )
            }
            launch {
                markProgress.animateTo(
                    targetValue = 1f,
                    animationSpec = tween(
                        durationMillis = 420,
                        easing = CubicBezierEasing(0.3f, 1.3f, 0.4f, 1f),
                    ),
                )
            }
        }
    }
    LaunchedEffect(reducedMotion) {
        if (reducedMotion) {
            ringProgress.snapTo(1f)
            markProgress.snapTo(1f)
        }
    }

    val accent = colors.accent
    val tint = if (isHere) accent else colors.primary.copy(alpha = 0.72f)
    val container = if (colors.isDark) Color.Black.copy(alpha = 0.40f) else Color.White.copy(alpha = 0.70f)

    Box(modifier = modifier.size(40.dp), contentAlignment = Alignment.Center) {
        // 等待回答时的持续呼吸圈（在按钮下面向外扩散，不参与命中）。
        if (isSeeking) {
            if (reducedMotion) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .border(1.dp, accent.copy(alpha = 0.90f), CircleShape),
                )
            } else {
                val transition = rememberInfiniteTransition(label = "locateSeeking")
                val progress by transition.animateFloat(
                    initialValue = 0f,
                    targetValue = 1f,
                    animationSpec = infiniteRepeatable(
                        animation = tween(
                            durationMillis = 1100,
                            easing = CubicBezierEasing(0.2f, 0.7f, 0.2f, 1f),
                        ),
                        repeatMode = RepeatMode.Restart,
                    ),
                    label = "locateSeekingProgress",
                )
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .graphicsLayer {
                            val scale = 1f + 0.9f * progress
                            scaleX = scale
                            scaleY = scale
                            alpha = 0.9f * (1f - progress)
                        }
                        .border(1.dp, accent, CircleShape),
                )
            }
        }
        // 点击扩散圈（每次按下重播；画在按钮下面但不被裁切）。
        if (!reducedMotion && presses > 0) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        val p = ringProgress.value
                        val scale = 1f + 0.9f * p
                        scaleX = scale
                        scaleY = scale
                        alpha = 0.9f * (1f - p)
                    }
                    .border(1.dp, accent, CircleShape),
            )
        }
        Box(
            modifier = Modifier
                .size(40.dp)
                .shadow(
                    elevation = 10.dp,
                    shape = CircleShape,
                    clip = false,
                    ambientColor = Color.Black.copy(alpha = 0.24f),
                    spotColor = Color.Black.copy(alpha = 0.24f),
                )
                .clip(CircleShape)
                .background(container)
                .foliaClickable {
                    presses += 1
                    onClick()
                }
                .semantics {
                    role = Role.Button
                    contentDescription = title
                    if (isSeeking) stateDescription = "正在定位"
                },
            contentAlignment = Alignment.Center,
        ) {
            val p = if (reducedMotion) 1f else markProgress.value
            val animateMark = !reducedMotion && presses > 0 && p < 1f
            Icon(
                imageVector = FoliaIcons.Crosshair,
                contentDescription = null,
                tint = tint,
                modifier = Modifier
                    .size(18.dp)
                    .graphicsLayer {
                        if (animateMark) {
                            rotationZ = -90f * (1f - p)
                            val scale = 0.6f + 0.4f * p
                            scaleX = scale
                            scaleY = scale
                            transformOrigin = TransformOrigin(0.5f, 0.5f)
                        }
                    },
            )
        }
    }
}
