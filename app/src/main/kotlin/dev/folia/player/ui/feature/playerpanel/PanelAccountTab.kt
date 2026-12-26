package dev.folia.player.ui.feature.playerpanel

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.folia.domain.account.RowStatus
import dev.folia.domain.account.rowStatus
import dev.folia.player.integration.CoverRepository
import dev.folia.player.ui.account.AccountViewModel
import dev.folia.player.ui.account.AudioQuality
import dev.folia.player.ui.icons.FoliaIcons
import dev.folia.player.ui.kit.FoliaSelect
import dev.folia.player.ui.kit.FoliaSelectOption
import dev.folia.player.ui.theme.FoliaTheme

/**
 * 音质页签（对齐 major `panelTab/AccountTab.tsx`）：
 *
 * - 已登录：40dp 圆形头像（无图用 `User 18`，右下角 16dp 平台角标）+ 昵称行（14/20 semibold，
 *   `vipType` 非 0 时带 `Crown 14` 警告色）+ 副行「平台名 · ID: 短账号」（12/18 t2，ID 超过 12 位截断加 …）
 *   + 右侧登出钮（`LogOut 17`）；
 * - 未登录 / 登录失效：`PanelRow` +「去主页登录」按钮（打开登录窗口并回到主页）；
 * - 分组线；
 * - 默认音质：`PanelRow` + 下拉选择（面板在底部，列表向上弹）。
 *
 * 本端没有「同步数据」与「播放链」读数，按「删多余、不做假 UI」不画。
 */
@Composable
fun PanelAccountTab(
    modifier: Modifier = Modifier,
    onNavigateHome: () -> Unit = {},
    accountViewModel: AccountViewModel = hiltViewModel(),
) {
    val colors = FoliaTheme.colors
    val state by accountViewModel.state.collectAsStateWithLifecycle()
    val active = state.rows.firstOrNull { it.providerId == state.activeProviderId }
    val status = active?.let { rowStatus(it) }
    val signedIn = status == RowStatus.SIGNED_IN
    val ranOut = status == RowStatus.RAN_OUT
    val user = active?.user?.takeIf { signedIn }

    Column(modifier = modifier.fillMaxWidth()) {
        if (active != null && user != null) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 4.dp, bottom = 4.dp, start = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                AccountAvatarRow(
                    avatarUrl = user.avatarUrl,
                    providerShortName = active.shortName,
                    modifier = Modifier.padding(end = 12.dp),
                )
                Column(modifier = Modifier.weight(1f)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(6.dp),
                    ) {
                        Text(
                            text = user.nickname.ifBlank { active.displayName },
                            color = colors.primary,
                            fontSize = 14.sp,
                            lineHeight = 20.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false),
                        )
                        if (user.vipType != null && user.vipType != 0) {
                            Icon(
                                imageVector = FoliaIcons.Crown,
                                contentDescription = "会员",
                                tint = colors.warn,
                                modifier = Modifier.size(14.dp),
                            )
                        }
                    }
                    Text(
                        text = "${active.displayName} · ID: ${shortAccountId(user.id)}",
                        color = colors.textSecondary,
                        fontSize = 12.sp,
                        lineHeight = 18.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                PanelIconButton(
                    icon = FoliaIcons.ExitToApp,
                    contentDescription = "退出登录",
                    onClick = { accountViewModel.signOut(state.activeProviderId) },
                    size = PanelSize.m,
                    iconSize = 17.dp,
                )
            }
        } else {
            PanelRow(
                label = if (ranOut) "登录状态已失效，请重新登录" else "游客模式",
            ) {
                PanelButton(
                    text = "去主页登录",
                    onClick = {
                        accountViewModel.openLogin(if (ranOut) active?.providerId else null)
                        onNavigateHome()
                    },
                )
            }
        }

        PanelGroupLine()

        PanelRow(label = "默认音质") {
            FoliaSelect(
                value = state.quality,
                options = AudioQuality.LEVELS.map { (value, label) -> FoliaSelectOption(value, label) },
                onSelect = { accountViewModel.setQuality(it) },
                contentDescription = "默认音质",
                preferAbove = true,
            )
        }
    }
}

@Composable
private fun AccountAvatarRow(
    avatarUrl: String?,
    providerShortName: String,
    modifier: Modifier = Modifier,
) {
    val colors = FoliaTheme.colors
    val avatar by produceState<Bitmap?>(initialValue = null, key1 = avatarUrl) {
        value = avatarUrl?.takeIf { it.isNotBlank() }?.let { CoverRepository.loadUrl(it, 128) }
    }
    Box(modifier = modifier.size(40.dp)) {
        val bitmap = avatar
        if (bitmap != null) {
            Image(
                bitmap = bitmap.asImageBitmap(),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.size(40.dp).clip(CircleShape).background(colors.fill),
            )
        } else {
            Box(
                modifier = Modifier.size(40.dp).clip(CircleShape).background(colors.fill),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = FoliaIcons.Person,
                    contentDescription = null,
                    tint = colors.textTertiary,
                    modifier = Modifier.size(18.dp),
                )
            }
        }
        // 平台角标：16dp 圆，外圈 2dp 窗口底色（major `shadow-[0_0_0_2px_var(--st-win)]`）。
        Box(
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .offset(x = 3.dp, y = 3.dp)
                .size(20.dp)
                .clip(CircleShape)
                .background(colors.window),
            contentAlignment = Alignment.Center,
        ) {
            Box(
                modifier = Modifier
                    .size(16.dp)
                    .clip(CircleShape)
                    .background(colors.fill2),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = providerShortName.take(1),
                    color = colors.textSecondary,
                    fontSize = 9.sp,
                    lineHeight = 11.sp,
                    maxLines = 1,
                )
            }
        }
    }
}

/** major `shortAccountId`：只保留前 12 位，长 ID 后加省略号；短数字 ID 原样。 */
private fun shortAccountId(id: String): String =
    if (id.length <= 12) id else id.take(12) + "..."
