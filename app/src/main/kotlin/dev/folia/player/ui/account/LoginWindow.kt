package dev.folia.player.ui.account

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.folia.domain.account.LoginMethodKind
import dev.folia.domain.account.LoginPhase
import dev.folia.domain.account.LoginScene
import dev.folia.domain.account.ProviderAccount
import dev.folia.domain.account.RowLead
import dev.folia.domain.account.RowStatus
import dev.folia.domain.account.loginScene
import dev.folia.domain.account.orderRows
import dev.folia.domain.account.rowLeadsTo
import dev.folia.domain.account.rowStatus
import dev.folia.player.ui.kit.FoliaIconButton
import dev.folia.player.ui.kit.FoliaTextField
import dev.folia.player.ui.kit.FoliaTextButton
import dev.folia.player.ui.kit.foliaClickable
import dev.folia.player.ui.kit.foliaTap
import dev.folia.player.ui.theme.FoliaSpacing
import dev.folia.player.ui.theme.FoliaTheme
import dev.folia.player.ui.theme.FoliaType
import kotlinx.coroutines.delay

/**
 * 登录窗口（对应 sonnet `components/login/LoginHost.tsx` + `window/LoginScreen`）。
 *
 * 两栏：左边一列平台（顺序按 [orderRows]：正在用的 → 已登录 → 登录失效 → 其余按注册序），
 * 右边是选中那一行的内容。窗口只有一种关法：右上角关闭 / 点遮罩 / 返回键，关的时候
 * 正在进行的登录会停掉（[AccountViewModel.closeLogin]）。
 *
 * 这一版能真正走通的登录只有 Navidrome 的账号密码表单；扫码与浏览器两幅按平台声明的
 * 登录方式渲染，平台没声明就如实说"未提供"，不画一个假的二维码。
 */
@Composable
fun LoginWindow(accountViewModel: AccountViewModel) {
    val state by accountViewModel.state.collectAsStateWithLifecycle()
    val draft by accountViewModel.draft.collectAsStateWithLifecycle()
    val colors = FoliaTheme.colors

    val rows = orderRows(state.rows, state.activeProviderId)
    val active = rows.firstOrNull { it.providerId == state.login.providerId }
    val status = active?.let { rowStatus(it) }
    val lead = status?.let { rowLeadsTo(it) }
    val scene = loginScene(
        lead = lead,
        phase = state.login.phase,
        inBrowser = false,
        failed = state.login.failure != null || state.login.phase == LoginPhase.ERROR,
        hasLoginForm = active?.methods?.any { it.kind == LoginMethodKind.PASSWORD } == true,
    )

    // 登录成功的动画：0.9s 后自己收尾并关窗。
    LaunchedEffect(state.login.done) {
        if (state.login.done) {
            delay(900)
            accountViewModel.doneEnded()
            accountViewModel.closeLogin()
        }
    }

    Dialog(
        onDismissRequest = { accountViewModel.closeLogin() },
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(colors.background.copy(alpha = 0.6f))
                .foliaTap { accountViewModel.closeLogin() },
            contentAlignment = Alignment.Center,
        ) {
            BoxWithConstraints(Modifier.padding(24.dp)) {
                val width = minOf(maxWidth, 760.dp)
                Row(
                    modifier = Modifier
                        .width(width)
                        .heightIn(max = 560.dp)
                        .clip(RoundedCornerShape(20.dp))
                        .background(colors.card)
                        .border(1.dp, colors.line, RoundedCornerShape(20.dp))
                        // 点卡片本身不该关窗：把点击消费掉。
                        .foliaTap { },
                ) {
                    PlatformColumn(
                        rows = rows,
                        activeProviderId = state.activeProviderId,
                        chosenId = state.login.providerId,
                        onChoose = { accountViewModel.openLogin(it) },
                        modifier = Modifier
                            .width(232.dp)
                            .fillMaxHeight()
                            .background(colors.side),
                    )
                    Box(Modifier.weight(1f)) {
                        Column(
                            Modifier
                                .fillMaxWidth()
                                .heightIn(max = 560.dp)
                                .padding(horizontal = 24.dp, vertical = 20.dp),
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    text = sceneTitle(scene, active),
                                    color = colors.primary,
                                    fontSize = 18.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f),
                                )
                                FoliaIconButton(
                                    icon = Icons.Filled.Close,
                                    contentDescription = "关闭登录窗口",
                                    onClick = { accountViewModel.closeLogin() },
                                    tint = colors.textTertiary,
                                )
                            }
                            Spacer(Modifier.height(12.dp))
                            if (state.login.done) {
                                Box(Modifier.fillMaxWidth().padding(top = 24.dp), contentAlignment = Alignment.Center) {
                                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                        LoginDoneMark()
                                        Spacer(Modifier.height(12.dp))
                                        Text(
                                            text = "登录成功",
                                            color = colors.primary,
                                            fontSize = FoliaType.rowEmphasis,
                                            fontWeight = FontWeight.SemiBold,
                                        )
                                    }
                                }
                                return@Column
                            }
                            when (scene) {
                                LoginScene.FORM -> LoginForm(
                                    draft = draft,
                                    submitting = state.login.submitting,
                                    failure = state.login.failure,
                                    detail = state.login.detail,
                                    onUrl = { value -> accountViewModel.updateDraft { it.copy(url = value) } },
                                    onUser = { value -> accountViewModel.updateDraft { it.copy(username = value) } },
                                    onPassword = { value -> accountViewModel.updateDraft { it.copy(password = value) } },
                                    onSubmit = {
                                        accountViewModel.submitPassword(draft.url, draft.username, draft.password)
                                    },
                                )

                                LoginScene.ACCOUNT -> AccountPane(
                                    account = active,
                                    onSignOut = {
                                        active?.let { accountViewModel.signOut(it.providerId) }
                                    },
                                )

                                LoginScene.ACCOUNTLESS -> HintPane(
                                    text = "这个平台不需要登录：打开就能搜、能播。",
                                )

                                LoginScene.METHODS -> HintPane(text = "这个平台提供多种登录方式，选择一种开始。")
                                LoginScene.BROWSER_READY -> HintPane(text = "在浏览器里打开登录页，确认后回到这里。")
                                LoginScene.PREPARING -> HintPane(text = "正在准备登录…")
                                LoginScene.CODE -> HintPane(
                                    text = "这个平台还没有接入扫码登录协议，暂时不能在这里登录。",
                                )

                                LoginScene.BROWSER -> HintPane(text = "等浏览器里确认…")
                                LoginScene.SCANNED -> HintPane(text = "已扫码，请在手机上确认。")
                                LoginScene.READING -> HintPane(text = "已确认，正在读取账号…")
                                LoginScene.CHECKING -> HintPane(text = "账号读到了，正在做登录后检查…")
                                LoginScene.SETUP -> HintPane(text = "这个平台的配置清单还没做。")
                                LoginScene.FAILED -> Column {
                                    HintPane(
                                        text = state.login.failure?.hint() ?: "登录没有成功",
                                        tone = colors.error,
                                        detail = state.login.detail,
                                    )
                                    Spacer(Modifier.height(16.dp))
                                    FoliaTextButton(
                                        text = "重新填写",
                                        onClick = { accountViewModel.clearFailure() },
                                        color = colors.primary,
                                        container = colors.fill,
                                        horizontalPadding = 16.dp,
                                        verticalPadding = 8.dp,
                                    )
                                }

                                LoginScene.NONE -> HintPane(text = "左边选一个平台。")
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PlatformColumn(
    rows: List<ProviderAccount>,
    activeProviderId: String,
    chosenId: String?,
    onChoose: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = FoliaTheme.colors
    Column(modifier = modifier.padding(vertical = 16.dp)) {
        Text(
            text = "平台",
            color = colors.textTertiary,
            fontSize = FoliaType.tag,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
        )
        rows.forEach { row ->
            val status = rowStatus(row)
            val chosen = row.providerId == chosenId
            val clickable = rowLeadsTo(status) != null
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 2.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(if (chosen) colors.fill else colors.side)
                    .foliaTap(enabled = clickable) { onChoose(row.providerId) }
                    .padding(horizontal = 8.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(28.dp)
                        .clip(CircleShape)
                        .background(colors.raise),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = row.displayName.take(1).uppercase(),
                        color = colors.primary,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
                Column(Modifier.weight(1f)) {
                    Text(
                        text = row.displayName,
                        color = if (clickable) colors.primary else colors.textTertiary,
                        fontSize = FoliaType.row,
                        fontWeight = if (row.providerId == activeProviderId) FontWeight.SemiBold else FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = rowStatusLabel(status, row),
                        color = if (status == RowStatus.RAN_OUT) colors.warn else colors.textTertiary,
                        fontSize = FoliaType.tag,
                        maxLines = 1,
                    )
                }
            }
        }
    }
}

private fun rowStatusLabel(status: RowStatus, row: ProviderAccount): String = when (status) {
    RowStatus.SIGNED_IN -> row.user?.nickname ?: "已登录"
    RowStatus.RAN_OUT -> "登录已过期"
    RowStatus.SIGNED_OUT -> "未登录"
    RowStatus.ACCOUNTLESS -> "免登录"
    RowStatus.OFF -> "这台设备上用不了"
    RowStatus.CHECKING -> "检查中…"
}

private fun sceneTitle(scene: LoginScene, row: ProviderAccount?): String {
    val name = row?.displayName ?: "登录"
    return when (scene) {
        LoginScene.NONE -> "登录"
        LoginScene.ACCOUNT, LoginScene.ACCOUNTLESS -> name
        LoginScene.FORM -> "登录 $name"
        LoginScene.METHODS -> "选择登录方式"
        LoginScene.FAILED -> "没有登录成功"
        else -> name
    }
}

@Composable
private fun LoginForm(
    draft: NavidromeDraft,
    submitting: Boolean,
    failure: dev.folia.domain.account.PasswordLoginError?,
    detail: String?,
    onUrl: (String) -> Unit,
    onUser: (String) -> Unit,
    onPassword: (String) -> Unit,
    onSubmit: () -> Unit,
) {
    val colors = FoliaTheme.colors
    Column(
        verticalArrangement = Arrangement.spacedBy(FoliaSpacing.md),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Text(
            text = "用 Navidrome（Subsonic）服务器的账号登录。地址形如 http://192.168.1.10:4533。",
            color = colors.textSecondary,
            fontSize = FoliaType.hint,
            lineHeight = FoliaType.hintLineHeight,
        )
        FoliaTextField(
            value = draft.url,
            onValueChange = onUrl,
            label = "服务器地址",
            placeholder = "http://",
            keyboardType = KeyboardType.Uri,
            enabled = !submitting,
        )
        FoliaTextField(
            value = draft.username,
            onValueChange = onUser,
            label = "用户名",
            enabled = !submitting,
        )
        FoliaTextField(
            value = draft.password,
            onValueChange = onPassword,
            label = "密码",
            isPassword = true,
            keyboardType = KeyboardType.Password,
            enabled = !submitting,
        )
        if (failure != null) {
            Text(
                text = failure.hint(),
                color = colors.error,
                fontSize = FoliaType.hint,
                lineHeight = FoliaType.hintLineHeight,
            )
            if (!detail.isNullOrBlank()) {
                Text(
                    text = detail,
                    color = colors.textTertiary,
                    fontSize = FoliaType.tag,
                )
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(FoliaSpacing.sm)) {
            FoliaTextButton(
                text = if (submitting) "正在登录…" else "登录",
                onClick = onSubmit,
                enabled = !submitting,
                color = colors.onAccent,
                container = colors.accent,
                horizontalPadding = 20.dp,
                verticalPadding = 10.dp,
            )
        }
    }
}

@Composable
private fun AccountPane(
    account: ProviderAccount?,
    onSignOut: () -> Unit,
) {
    val colors = FoliaTheme.colors
    val user = account?.user
    Column(verticalArrangement = Arrangement.spacedBy(FoliaSpacing.md)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Box(
                modifier = Modifier
                    .size(44.dp)
                    .clip(CircleShape)
                    .background(colors.raise),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = (user?.nickname ?: account?.displayName.orEmpty()).take(1).uppercase(),
                    color = colors.primary,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.SemiBold,
                )
            }
            Column {
                Text(
                    text = user?.nickname ?: account?.displayName.orEmpty(),
                    color = colors.primary,
                    fontSize = FoliaType.rowEmphasis,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    text = "${account?.displayName.orEmpty()} · 已登录",
                    color = colors.textSecondary,
                    fontSize = FoliaType.hint,
                )
            }
        }
        FoliaTextButton(
            text = "登出",
            onClick = onSignOut,
            color = colors.error,
            container = colors.fill,
            horizontalPadding = 16.dp,
            verticalPadding = 9.dp,
        )
    }
}

@Composable
private fun HintPane(
    text: String,
    tone: androidx.compose.ui.graphics.Color? = null,
    detail: String? = null,
) {
    val colors = FoliaTheme.colors
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            text = text,
            color = tone ?: colors.textSecondary,
            fontSize = FoliaType.row,
            lineHeight = FoliaType.rowLineHeight,
        )
        if (!detail.isNullOrBlank()) {
            Text(text = detail, color = colors.textTertiary, fontSize = FoliaType.tag)
        }
    }
}

/** 登录成功的对勾（窗口关闭前的那一帧）。 */
@Composable
fun LoginDoneMark(modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .size(56.dp)
            .clip(CircleShape)
            .background(FoliaTheme.colors.ok.copy(alpha = 0.16f)),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = Icons.Filled.Check,
            contentDescription = null,
            tint = FoliaTheme.colors.ok,
            modifier = Modifier.size(28.dp),
        )
    }
}
