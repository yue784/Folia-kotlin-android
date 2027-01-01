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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.folia.player.ui.icons.FoliaIcons
import dev.folia.player.ui.kit.FoliaBackdrop
import dev.folia.player.ui.kit.FoliaGlassBox
import dev.folia.player.ui.kit.FoliaIconButton
import dev.folia.player.ui.theme.FoliaPanelColors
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
 * 「定位正在播放」的共享状态（major 的 `locatePlaying` + `GridLocateButton` + `useBravaisLocate`）。
 *
 * 分工：
 * - `BravaisStage` 负责写 [visible] / [isHere]（当前曲在不在这一面墙的磁贴里），并监听 [attempt]
 *   把当前曲所在的磁贴展开成聚焦卡、镜头居中过去（复用 Stage 自己的 pan / reflow）；
 * - `HomePlayerBar` 负责画工具按钮正上方那颗 40dp 圆形定位按钮，按下调 [locate]；
 * - 集合 / 歌单 / 探索页可以读 [attempt] 做「有过滤先清过滤」，读 [status] 接到缝的状态行，
 *   并用 [reportStatus] 写「列表未加载完」这类只有页面知道的原因（对齐 major `resolveLocateStep`）。
 *
 * 首页只在当前曲确实在当前页的墙上时给按钮（`currentCardId` 为空 → [visible] 为 false，不画）；
 * 集合 / 歌单 / 探索只要有当前曲就画（[visible]），当前墙没有这首时也能按：
 * 按下后 Stage 等待页面清过滤 / 卡片到达，仍找不到再写 [status]「这里没有正在播放的歌」。
 */
@Stable
class BravaisWallLocateState {
    /** 当前曲就在这面墙上（按钮点亮）。 */
    var isHere by mutableStateOf(false)
        internal set

    /** 这一层给不给定位按钮（有当前曲且这一层参与定位）。 */
    var visible by mutableStateOf(false)
        internal set

    /** 定位尝试计数：每次按下（visible 时，哪怕当前曲不在墙上）+1；Stage / 宿主屏据此响应。 */
    var attempt by mutableIntStateOf(0)
        internal set

    /**
     * 当前要显示的定位反馈（major `status.playingSongNotHere / playingSongListUnread` 的墙面版）：
     * 集合 / 歌单 / 探索把它接到缝的状态行（`seamModel.status`）。
     * 成功定位 / 换歌 / 没有当前曲时清空；页面可用 [reportStatus] 写「列表尚未读取完全」等。
     */
    var status: String? by mutableStateOf(null)
        internal set

    /** 宿主写 / 清一句定位反馈；传 null 清空。 */
    fun reportStatus(text: String?) {
        status = text
    }

    /** 定位按钮按下：只要这一层给按钮就记一次尝试（不在墙上也记，由页面 / Stage 回答「这里没有」）。 */
    fun locate() {
        if (visible) attempt += 1
    }
}

/** 「这里没有」与「列表尚未读完」两句反馈（major `status.playingSongNotHere / playingSongListUnread` 的 zh-CN）。 */
const val BRAVAIS_LOCATE_NOT_HERE = "这里没有正在播放的歌"
const val BRAVAIS_LOCATE_UNREADABLE = "歌单卡片尚未读取完全，无法定位"

/** 在屏幕里记一份定位状态，同时交给 `BravaisStage`（写状态 + 执行）与 `HomePlayerBar`（画按钮）。 */
@Composable
fun rememberBravaisWallLocateState(): BravaisWallLocateState = remember { BravaisWallLocateState() }

/**
 * 工具按钮正上方的 40dp 圆形定位按钮（major `GridLocateButton` 的墙面用法，与 Lattice / 集合页同一颗）。
 *
 * 外观：40dp 圆、玻璃底（夜间黑 40% / 日光白 70%）、10dp 投影、18dp 准星图标；当前曲在这面墙上时
 * 图标用强调色点亮，不在时仍可按下（集合页由定位器回答「这里没有」——与 major `GridLocateButton`
 * 只有 `isHere` 决定色、不禁用一致），说明用可访问名给出；首页当前页没有这首时不画（Stage 写 `visible = false`）。
 */
@Composable
fun WallLocateButton(
    isHere: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    backdrop: FoliaBackdrop? = null,
) {
    val colors = FoliaTheme.colors
    val label = if (enabled) "定位正在播放" else "当前没有可定位的播放歌曲"
    // 上游 `GridLocateButton`：`shadow-lg backdrop-blur-md bg-black/40`（日光 `bg-white/70`）。
    FoliaGlassBox(
        backdrop = backdrop,
        blurRadius = FoliaPanelColors.ROUND_BLUR_DP.dp,
        fill = if (colors.isDark) {
            FoliaPanelColors.capsuleDark.copy(alpha = FoliaPanelColors.ROUND_ALPHA_DARK)
        } else {
            FoliaPanelColors.capsuleLight.copy(alpha = FoliaPanelColors.ROUND_ALPHA_LIGHT)
        },
        fallbackFill = if (colors.isDark) FoliaPanelColors.solidDark else FoliaPanelColors.solidLight,
        shape = CircleShape,
        shadowElevation = 10.dp,
        shadowColor = Color.Black.copy(alpha = 0.24f),
        modifier = modifier.size(40.dp),
    ) {
        FoliaIconButton(
            icon = FoliaIcons.Crosshair,
            contentDescription = label,
            onClick = onClick,
            enabled = enabled,
            size = 40.dp,
            iconSize = 18.dp,
            tint = if (isHere) colors.accent else colors.primary.copy(alpha = 0.72f),
            container = Color.Transparent,
            circular = true,
            minTouchTarget = false,
        )
    }
}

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
