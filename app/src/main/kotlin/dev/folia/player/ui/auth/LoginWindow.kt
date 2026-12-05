package dev.folia.player.ui.auth

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.PhoneAndroid
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.folia.player.ui.auth.OnlineAuthViewModel.Phase
import dev.folia.player.ui.kit.foliaClickable
import dev.folia.player.ui.theme.FoliaAuth
import dev.folia.player.ui.theme.FoliaTheme

/**
 * 扫码登录窗口（sonnet `LoginWindow.tsx` + `Sheet.tsx` 的 `side` 档）。
 *
 * 手机上一律是**窄版面**（`LoginWindow.tsx:26-36` 的 `useNarrow`：视口 < 804px 即为窄）：
 * 平台那一列横到上面、二维码块站到话的上面。桌面版的左侧 212px 平台列在手机上不存在，
 * 所以这里直接按窄版面排版，不做那个永远不会触发的宽版面分支。
 *
 * 规格全部取源码：窗口 772 宽 / 420 静止高 / `rounded-2xl` / 页头 `pl-6 pr-4 pt-4` /
 * 内容 `px-6 pt-3 pb-5` / 码块 200 里放 176 的图 / 遮罩暗 0.52、日光 0.36。
 */
@Composable
fun LoginWindow(
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: OnlineAuthViewModel = hiltViewModel(),
) {
    val phase by viewModel.phase.collectAsStateWithLifecycle()
    val colors = FoliaTheme.colors
    val shape = RoundedCornerShape(FoliaAuth.windowRadius)

    // 遮罩（Sheet.tsx:98 `overlayTokens`）：日光带一点暖，暗色是纯黑。
    val scrim = if (colors.isDark) {
        Color.Black.copy(alpha = 0.52f)
    } else {
        Color(0xFF18120C).copy(alpha = 0.36f)
    }

    fun close() {
        viewModel.dismiss()
        onClose()
    }

    // 底下的主界面还活着（它自己也注册了 BackHandler），这里必须显式接管，
    // 否则返回键会退到底层那一屏而不是关窗。
    BackHandler { close() }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(scrim),
    ) {
        // 遮罩自身可点关闭；窗口再用 pointerInput 吞掉自己的点击，避免点内容误关。
        Box(
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(Unit) { detectTapGestures { close() } },
        )

        // 横屏 / 小屏：窗口 420 的静止高可能超过可用高度，所以整层可滚；
        // `heightIn(min = 视口高)` 让内容不足时仍然垂直居中（直接用滚动容器会失去 Center）。
        BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
            val viewportHeight = maxHeight
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = viewportHeight)
                    .verticalScroll(rememberScrollState())
                    .padding(FoliaAuth.overlayPadding),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Column(
                    modifier = Modifier
                        // 先收窄上限再铺满：顺序反了会得到「最小宽 = 父宽」的死约束。
                        .widthIn(max = FoliaAuth.windowWidth)
                        .fillMaxWidth()
                        // 420dp 静止高（Sheet.tsx:48）：内容少时窗口也不该缩成一张卡片，
                        // 否则「窗」的体量感没了，页头与内容会挤成一坨。
                        .heightIn(min = FoliaAuth.windowRestHeight)
                        .clip(shape)
                        .background(colors.window)
                        .border(FoliaAuth.hairline, colors.line2, shape)
                        .pointerInput(Unit) { detectTapGestures { } },
                ) {
                    LoginHeader(
                        title = "登录到 ${viewModel.providerName}",
                        onClose = ::close,
                    )
                    LoginBody(
                        phase = phase,
                        onRefresh = viewModel::refresh,
                        onClose = ::close,
                        onSignOut = viewModel::signOut,
                    )
                }
            }
        }
    }
}

/** 页头（Sheet.tsx:433-456）：平台记号 + 标题 + 关闭钮。 */
@Composable
private fun LoginHeader(
    title: String,
    onClose: () -> Unit,
) {
    val colors = FoliaTheme.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(
                start = FoliaAuth.headerPaddingStart,
                end = FoliaAuth.headerPaddingEnd,
                top = FoliaAuth.headerPaddingTop,
            ),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        PlatformMark(size = FoliaAuth.titleLead)
        Spacer(Modifier.size(FoliaAuth.titleLeadGap))
        Text(
            text = title,
            color = colors.primary,
            fontSize = FoliaAuth.sheetTitle,
            lineHeight = FoliaAuth.sheetTitleLineHeight,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
        )
        Spacer(Modifier.weight(1f))
        Box(
            modifier = Modifier
                .size(FoliaAuth.closeButton)
                .clip(RoundedCornerShape(FoliaAuth.closeButtonRadius))
                .foliaClickable(onClick = onClose),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = Icons.Filled.Close,
                contentDescription = "关闭",
                tint = colors.textSecondary,
                modifier = Modifier.size(FoliaAuth.closeIcon),
            )
        }
    }
}

/** 内容（LoginWindow.tsx:162-169 的窄版面）：码块在上，话与按钮在下。 */
@Composable
private fun LoginBody(
    phase: Phase,
    onRefresh: () -> Unit,
    onClose: () -> Unit,
    onSignOut: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = FoliaAuth.bodyPaddingH)
            .padding(top = FoliaAuth.bodyPaddingTop, bottom = FoliaAuth.bodyPaddingBottom),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(FoliaAuth.narrowGap),
    ) {
        LoginTile(phase)
        LoginMessage(phase, onRefresh, onClose, onSignOut)
    }
}

/**
 * 二维码 / 状态那一块（`LoginTile.tsx:127`）：200×200、`rounded-xl`。
 *
 * 有码时底色必须是白的 —— 码画在深色上扫不出来，这一点在两种主题里都一样
 * （`LoginTile.tsx:96` 的注释专门写了这句）。
 */
@Composable
private fun LoginTile(phase: Phase) {
    val colors = FoliaTheme.colors
    val shape = RoundedCornerShape(FoliaAuth.tileRadius)
    val code = (phase as? Phase.Waiting)?.imageDataUrl
    val image = remember(code) { decodeImageDataUrl(code) }
    val onWhite = image != null

    Box(
        modifier = Modifier
            .size(FoliaAuth.tileSize)
            .clip(shape)
            .background(if (onWhite) Color.White else colors.card)
            .border(FoliaAuth.hairline, colors.line, shape),
        contentAlignment = Alignment.Center,
    ) {
        when {
            image != null -> Image(
                bitmap = image,
                contentDescription = "登录二维码",
                contentScale = ContentScale.Fit,
                modifier = Modifier.size(FoliaAuth.codeSize),
            )

            phase is Phase.Preparing -> Box(contentAlignment = Alignment.Center) {
                CircularProgressIndicator(
                    modifier = Modifier.size(FoliaAuth.tileRing),
                    strokeWidth = FoliaAuth.ringStroke,
                    color = FoliaAuth.kugouMark,
                )
                PlatformMark(size = FoliaAuth.tileRingMark)
            }

            phase is Phase.Scanned -> {
                Icon(
                    imageVector = Icons.Filled.PhoneAndroid,
                    contentDescription = null,
                    tint = colors.primary,
                    modifier = Modifier.size(FoliaAuth.tilePicture / 2),
                )
            }

            phase is Phase.Reading -> CircularProgressIndicator(
                modifier = Modifier.size(FoliaAuth.tileRing),
                strokeWidth = FoliaAuth.ringStroke,
                color = FoliaAuth.kugouMark,
            )

            phase is Phase.SignedIn -> AccountPicture(
                user = phase.user,
                size = FoliaAuth.tilePicture,
            )

            phase is Phase.Failed -> Icon(
                imageVector = if (phase.message.contains("过期")) Icons.Filled.Refresh else Icons.Filled.ErrorOutline,
                contentDescription = null,
                tint = colors.textSecondary,
                modifier = Modifier.size(FoliaAuth.tilePicture / 2),
            )

            phase is Phase.Waiting || phase is Phase.Idle -> PlatformMark(size = FoliaAuth.tileMark)

            else -> Icon(
                imageVector = Icons.Filled.Person,
                contentDescription = null,
                tint = colors.textSecondary.copy(alpha = 0.62f),
                modifier = Modifier.size(FoliaAuth.tilePicture / 2),
            )
        }
    }
}

/** 标题、说明与操作（`LoginMessage.tsx:114-166`）。 */
@Composable
private fun LoginMessage(
    phase: Phase,
    onRefresh: () -> Unit,
    onClose: () -> Unit,
    onSignOut: () -> Unit,
) {
    val colors = FoliaTheme.colors
    val title: String
    val note: String?
    when (phase) {
        Phase.Idle -> {
            title = "扫码登录"
            note = "登录后可用酷狗的会员曲库与账号歌单"
        }
        Phase.Preparing -> {
            title = "正在获取二维码…"
            note = "请稍候"
        }
        is Phase.Waiting -> {
            title = "用酷狗 App 扫码"
            note = "打开酷狗音乐 → 右上角「+」→ 扫一扫；扫完请在手机上确认"
        }
        Phase.Scanned -> {
            title = "已扫码，请在手机上确认"
            note = null
        }
        Phase.Reading -> {
            title = "正在读取账号…"
            note = null
        }
        is Phase.SignedIn -> {
            title = phase.user.nickname
            note = if (phase.user.vip) "酷狗会员 · 已登录" else "已登录"
        }
        is Phase.Failed -> {
            title = "登录未完成"
            note = phase.message
        }
    }

    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            text = title,
            color = colors.primary,
            fontSize = FoliaAuth.messageTitle,
            lineHeight = FoliaAuth.messageTitleLineHeight,
            fontWeight = FontWeight.SemiBold,
            textAlign = TextAlign.Center,
        )
        if (note != null) {
            Text(
                text = note,
                color = colors.textSecondary,
                fontSize = FoliaAuth.messageNote,
                lineHeight = FoliaAuth.messageNoteLineHeight,
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(top = FoliaAuth.noteTopGap),
            )
        }

        val actions: @Composable () -> Unit = {
            when (phase) {
                is Phase.Failed -> AuthButton("刷新二维码", primary = true, onClick = onRefresh)
                is Phase.Waiting -> AuthButton("刷新", primary = false, onClick = onRefresh)
                is Phase.SignedIn -> {
                    AuthButton("完成", primary = true, onClick = onClose)
                    AuthButton("退出登录", primary = false, onClick = onSignOut)
                }
                else -> Unit
            }
        }
        Row(
            modifier = Modifier.padding(top = FoliaAuth.actionTopGap),
            horizontalArrangement = Arrangement.spacedBy(FoliaAuth.actionGap),
        ) {
            actions()
        }
    }
}

/** 窗口内的按钮（`Sheet.tsx:493-499` 的 `SheetButton`）。 */
@Composable
private fun AuthButton(
    label: String,
    primary: Boolean,
    onClick: () -> Unit,
) {
    val colors = FoliaTheme.colors
    Box(
        modifier = Modifier
            .height(FoliaAuth.actionButtonHeight)
            .clip(RoundedCornerShape(FoliaAuth.actionButtonRadius))
            .background(if (primary) colors.accent else colors.fill)
            .foliaClickable(onClick = onClick)
            .padding(horizontal = FoliaAuth.actionButtonPaddingH),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            color = if (primary) colors.onAccent else colors.primary,
            fontSize = FoliaAuth.actionText,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
        )
    }
}
