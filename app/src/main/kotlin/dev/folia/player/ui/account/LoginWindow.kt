package dev.folia.player.ui.account

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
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
import dev.folia.player.ui.util.QrBitmap
import kotlinx.coroutines.delay
import dev.folia.player.ui.icons.FoliaIcons

/**
 * 登录窗口（对应 sonnet `components/login/LoginHost.tsx` + `window/LoginScreen`）。
 *
 * 两栏：左边一列平台（顺序按 [orderRows]：正在用的 → 已登录 → 登录失效 → 其余按注册序），
 * 右边是选中那一行的内容。窗口只有一种关法：右上角关闭 / 点遮罩 / 返回键，关的时候
 * 正在进行的登录会停掉（[AccountViewModel.closeLogin]）。
 *
 * 能真正走通的登录：Navidrome 的账号密码表单，以及网易云 / 酷狗的扫码登录（二维码由
 * [AccountViewModel] 取来、本地编码，扫码状态由轮询推进）；平台没声明登录方式就不画入口。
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
                .background(colors.background.copy(alpha = 0.72f))
                .foliaTap { accountViewModel.closeLogin() },
            contentAlignment = Alignment.Center,
        ) {
            BoxWithConstraints(
                modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 28.dp),
                contentAlignment = Alignment.Center,
            ) {
                // 窗口版面照 sonnet 的 `window/LoginWindow`：宽版面 772 宽、左栏固定 212；
                // 窗口比它窄时（手机全都是）左栏整列不画，平台改成顶上横着滚的一排小胶囊，
                // 正文拿整张卡片的宽度。之前给手机的左栏留了 232dp，二维码被挤成一条缝，
                // 平台名反倒占了小半个窗 —— 比例就是这么反过来的。
                val wide = maxWidth >= 800.dp
                val cardWidth = if (wide) minOf(maxWidth, 772.dp) else maxWidth
                val shape = RoundedCornerShape(20.dp)
                val card = Modifier
                    .width(cardWidth)
                    .heightIn(max = minOf(maxHeight, if (wide) 560.dp else 620.dp))
                    .clip(shape)
                    .background(colors.card)
                    .border(1.dp, colors.line, shape)
                    // 点卡片本身不该关窗：把点击消费掉。
                    .foliaTap { }

                if (wide) {
                    Row(card) {
                        PlatformColumn(
                            rows = rows,
                            activeProviderId = state.activeProviderId,
                            chosenId = state.login.providerId,
                            onChoose = { accountViewModel.openLogin(it) },
                            modifier = Modifier
                                .width(212.dp)
                                .fillMaxHeight()
                                .background(colors.side),
                        )
                        LoginPane(
                            accountViewModel = accountViewModel,
                            state = state,
                            draft = draft,
                            scene = scene,
                            active = active,
                            compact = false,
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight()
                                .padding(start = 24.dp, end = 24.dp, top = 20.dp, bottom = 20.dp),
                        )
                    }
                } else {
                    LoginPane(
                        accountViewModel = accountViewModel,
                        state = state,
                        draft = draft,
                        scene = scene,
                        active = active,
                        compact = true,
                        modifier = card.padding(horizontal = 16.dp, vertical = 14.dp),
                    )
                }
            }
        }
    }
}

/**
 * 窗口右半边（窄版面时就是整张卡片）：标题、平台那一排、以及当前这一步的内容。
 *
 * [compact] 是手机竖屏的版面：平台从左边一列挪到顶上横着滚的一排（sonnet 的 `lie='row'`），
 * 正文因此能拿到接近整窗的宽度，二维码才有地方放大。
 */
@Composable
private fun LoginPane(
    accountViewModel: AccountViewModel,
    state: AccountUiState,
    draft: NavidromeDraft,
    scene: LoginScene,
    active: ProviderAccount?,
    compact: Boolean,
    modifier: Modifier = Modifier,
) {
    val colors = FoliaTheme.colors
    Column(
        modifier = modifier.verticalScroll(rememberScrollState()),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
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
                icon = FoliaIcons.Close,
                contentDescription = "关闭登录窗口",
                onClick = { accountViewModel.closeLogin() },
                tint = colors.textTertiary,
            )
        }

        if (compact) {
            Spacer(Modifier.height(8.dp))
            PlatformStrip(
                rows = orderRows(state.rows, state.activeProviderId),
                chosenId = state.login.providerId,
                onChoose = { accountViewModel.openLogin(it) },
            )
            Spacer(Modifier.height(12.dp))
            Box(Modifier.fillMaxWidth().height(1.dp).background(colors.line))
            Spacer(Modifier.height(14.dp))
        } else {
            Spacer(Modifier.height(12.dp))
        }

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
                providerId = state.login.providerId,
                draft = draft,
                submitting = state.login.submitting,
                failure = state.login.failure,
                detail = state.login.detail,
                onUrl = { value -> accountViewModel.updateDraft { it.copy(url = value) } },
                onUser = { value -> accountViewModel.updateDraft { it.copy(username = value) } },
                onPassword = { value -> accountViewModel.updateDraft { it.copy(password = value) } },
                onSubmit = {
                    accountViewModel.submitLogin(draft.url, draft.username, draft.password)
                },
            )

            LoginScene.ACCOUNT -> AccountPane(
                account = active,
                // 只有扫码平台有「重新问一次昵称 / 会员」的接口：
                // Navidrome 与飞牛是自建服务，资料就是你填的那两栏。
                canRefresh = active?.providerId in setOf(
                    AccountViewModel.NETEASE_PROVIDER_ID,
                    AccountViewModel.KUGOU_PROVIDER_ID,
                    AccountViewModel.QQ_PROVIDER_ID,
                ),
                refreshing = state.refreshingProfile,
                onRefresh = {
                    active?.let { accountViewModel.refreshProfile(it.providerId) }
                },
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
            LoginScene.CODE -> QrPane(
                qrUrl = state.login.qrUrl,
                qrImage = state.login.qrImage,
                hint = state.login.qrHint ?: "打开手机 App，扫码登录",
                expired = state.login.qrExpired,
                // 窄版面把二维码放到 240dp：这一块就是整个窗口的主角，缩手缩脚反而扫不出来。
                maxSide = if (compact) 240.dp else 220.dp,
                onRefresh = { accountViewModel.refreshQr() },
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

            LoginScene.NONE -> HintPane(text = "选一个平台开始。")
        }
    }
}

/**
 * 窄版面的平台排（sonnet `PlatformColumn` 的 `lie='row'`）：一行小胶囊，横着滚。
 *
 * 每个胶囊只有一个记号 + 名字（36dp 高），选中的填实强调色。比左边一整列省下三分之二宽度，
 * 省下的都给了二维码。
 */
@Composable
private fun PlatformStrip(
    rows: List<ProviderAccount>,
    chosenId: String?,
    onChoose: (String) -> Unit,
) {
    val colors = FoliaTheme.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        rows.forEach { row ->
            val status = rowStatus(row)
            val chosen = row.providerId == chosenId
            val clickable = rowLeadsTo(status) != null
            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(percent = 50))
                    .background(if (chosen) colors.fill2 else colors.fill)
                    .foliaTap(enabled = clickable) { onChoose(row.providerId) }
                    .padding(horizontal = 10.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(20.dp)
                        .clip(CircleShape)
                        .background(colors.raise),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = row.displayName.take(1).uppercase(),
                        color = colors.primary,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
                Text(
                    text = row.displayName,
                    color = when {
                        chosen -> colors.primary
                        clickable -> colors.textSecondary
                        else -> colors.textTertiary
                    },
                    fontSize = 12.sp,
                    fontWeight = if (chosen) FontWeight.SemiBold else FontWeight.Medium,
                    maxLines = 1,
                )
            }
        }
    }
}

/**
 * 扫码登录的二维码面板（[LoginScene.CODE]）。
 *
 * 二维码内容由 ViewModel 给出（`https://music.163.com/login?codekey=…`），这里只负责编码成位图并画出来。
 * 位图用 [remember] 按 qrUrl 缓存：轮询只改 phase，不会每帧重编码。
 */
@Composable
private fun QrPane(
    qrUrl: String?,
    qrImage: ByteArray?,
    hint: String,
    expired: Boolean,
    onRefresh: () -> Unit,
    maxSide: Dp = 220.dp,
) {
    val colors = FoliaTheme.colors
    // QQ 的二维码是服务端给的 PNG，直接解码；网易云/酷狗给的是文本，本地编码。
    val bitmap = remember(qrUrl, qrImage) {
        when {
            qrImage != null -> runCatching {
                android.graphics.BitmapFactory.decodeByteArray(qrImage, 0, qrImage.size)?.asImageBitmap()
            }.getOrNull()
            qrUrl != null -> runCatching { QrBitmap.encode(qrUrl, 512).asImageBitmap() }.getOrNull()
            else -> null
        }
    }
    Column(
        modifier = Modifier.fillMaxWidth().padding(vertical = 20.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        // 二维码跟着可用宽度走，但不超过 maxSide：手机上这一块就是窗口的主角，桌面版维持 220dp。
        BoxWithConstraints(
            modifier = Modifier.fillMaxWidth(),
            contentAlignment = Alignment.Center,
        ) {
            val qrSide = minOf(maxSide, maxWidth)
            Box(
                modifier = Modifier
                    .size(qrSide)
                    .clip(RoundedCornerShape(14.dp))
                    .background(Color.White),
                contentAlignment = Alignment.Center,
            ) {
                when {
                    expired -> Text(
                        text = "二维码已过期",
                        color = Color(0xFF888888),
                        fontSize = 13.sp,
                    )
                    bitmap != null -> Image(
                        bitmap = bitmap,
                        contentDescription = "登录二维码",
                        // QQ 给的是 111px 的二值 PNG，放大时不能让系统做双线性插值：
                        // 糊掉的二维码手机扫不出来（网易云自己编码的 512px 位图没这个问题）。
                        filterQuality = if (qrImage != null) FilterQuality.None else FilterQuality.Low,
                        modifier = Modifier.size(qrSide - 20.dp),
                    )
                    else -> Text(
                        text = "正在生成二维码…",
                        color = Color(0xFF888888),
                        fontSize = 13.sp,
                    )
                }
            }
        }
        Spacer(Modifier.height(16.dp))
        Text(
            text = hint,
            color = colors.primary.copy(alpha = 0.8f),
            fontSize = FoliaType.row,
            textAlign = TextAlign.Center,
        )
        if (expired) {
            Spacer(Modifier.height(14.dp))
            FoliaTextButton(
                text = "刷新二维码",
                onClick = onRefresh,
                color = colors.primary,
                container = colors.fill,
                horizontalPadding = 16.dp,
                verticalPadding = 8.dp,
            )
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
    compact: Boolean = false,
) {
    val colors = FoliaTheme.colors
    Column(modifier = modifier.padding(vertical = 16.dp)) {
        Text(
            text = "平台",
            color = colors.textTertiary,
            fontSize = FoliaType.tag,
            modifier = Modifier.padding(horizontal = if (compact) 12.dp else 16.dp, vertical = 6.dp),
        )
        rows.forEach { row ->
            val status = rowStatus(row)
            val chosen = row.providerId == chosenId
            val clickable = rowLeadsTo(status) != null
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = if (compact) 6.dp else 8.dp, vertical = 2.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(if (chosen) colors.fill else colors.side)
                    .foliaTap(enabled = clickable) { onChoose(row.providerId) }
                    .padding(
                        horizontal = if (compact) 6.dp else 8.dp,
                        vertical = if (compact) 8.dp else 10.dp,
                    ),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(if (compact) 8.dp else 10.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(if (compact) 24.dp else 28.dp)
                        .clip(CircleShape)
                        .background(colors.raise),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = row.displayName.take(1).uppercase(),
                        color = colors.primary,
                        fontSize = if (compact) 12.sp else 13.sp,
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
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                val vipType = row.user?.vipType ?: 0
                if (vipType > 0) VipBadge(row.user?.vipLabel ?: "VIP")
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
internal fun LoginForm(
    providerId: String?,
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
    val feiniu = providerId == AccountViewModel.FEINIU_PROVIDER_ID
    Column(
        verticalArrangement = Arrangement.spacedBy(FoliaSpacing.md),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Text(
            text = if (feiniu) {
                "登录你自己 NAS 上的飞牛音乐：第一栏填局域网地址（如 192.168.1.10:5666），" +
                    "人在外面时填 FN ID（一串短码）。"
            } else {
                "用 Navidrome（Subsonic）服务器的账号登录。地址形如 http://192.168.1.10:4533。"
            },
            color = colors.textSecondary,
            fontSize = FoliaType.hint,
            lineHeight = FoliaType.hintLineHeight,
        )
        FoliaTextField(
            value = draft.url,
            onValueChange = onUrl,
            label = if (feiniu) "地址 / FN ID" else "服务器地址",
            placeholder = if (feiniu) "192.168.1.10:5666 或 abcd1234" else "http://",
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
    canRefresh: Boolean,
    refreshing: Boolean,
    onRefresh: () -> Unit,
    onSignOut: () -> Unit,
) {
    val colors = FoliaTheme.colors
    val user = account?.user
    val vipExpire = remember(user?.vipExpireAt) {
        user?.vipExpireAt?.takeIf { it > 0 }?.let { millis ->
            java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.getDefault())
                .format(java.util.Date(millis))
        }
    }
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
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        text = user?.nickname ?: account?.displayName.orEmpty(),
                        color = colors.primary,
                        fontSize = FoliaType.rowEmphasis,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    val vipType = user?.vipType ?: 0
                    if (vipType > 0) VipBadge(user?.vipLabel ?: "VIP")
                }
                Text(
                    text = buildString {
                        append(account?.displayName.orEmpty())
                        append(" · 已登录")
                        if (vipExpire != null) append(" · 会员至 $vipExpire")
                    },
                    color = colors.textSecondary,
                    fontSize = FoliaType.hint,
                )
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(FoliaSpacing.sm)) {
            if (canRefresh) {
                FoliaTextButton(
                    text = if (refreshing) "刷新中…" else "刷新会员状态",
                    onClick = onRefresh,
                    enabled = !refreshing,
                    color = colors.primary,
                    container = colors.fill,
                    horizontalPadding = 16.dp,
                    verticalPadding = 9.dp,
                )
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
}

/** 会员标签：金棕色小胶囊，和主题色区分开（「是不是会员」不该靠文字读）。 */
@Composable
private fun VipBadge(label: String) {
    val colors = FoliaTheme.colors
    Text(
        text = label,
        color = colors.warn,
        fontSize = FoliaType.tag,
        fontWeight = FontWeight.SemiBold,
        maxLines = 1,
        modifier = Modifier
            .clip(RoundedCornerShape(4.dp))
            .background(colors.warn.copy(alpha = 0.14f))
            .padding(horizontal = 5.dp, vertical = 1.dp),
    )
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
            imageVector = FoliaIcons.Check,
            contentDescription = null,
            tint = FoliaTheme.colors.ok,
            modifier = Modifier.size(28.dp),
        )
    }
}
