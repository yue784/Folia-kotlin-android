package dev.folia.player.ui.account

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.folia.player.ui.kit.FoliaSettingRow
import dev.folia.player.ui.kit.FoliaStatus
import dev.folia.player.ui.kit.FoliaStatusTone
import dev.folia.player.ui.kit.FoliaSettingsGroup
import dev.folia.player.ui.kit.FoliaTextField
import dev.folia.player.ui.kit.FoliaTextButton
import dev.folia.player.ui.kit.FoliaToggle
import dev.folia.player.ui.theme.FoliaSpacing
import dev.folia.player.ui.theme.FoliaTheme
import dev.folia.player.ui.theme.FoliaType

/**
 * 设置 → 连接 → Navidrome（对应 sonnet `integration/NavidromeRows.tsx`）。
 *
 * 四行：开关、服务器地址、用户名、密码；最后一行是连接状态 + 清除 + 测试连接。
 * **测试成功即保存**（与 sonnet 的 `testNavidromeConnection` 一致）——一个"保存"按钮
 * 会让用户在测试与保存之间反复确认，而这里要确认的只有一件事：能不能连上。
 *
 * 密码不回显：已保存时占位符写"已保存"，留空表示不改。
 */
@Composable
fun NavidromeSettingsSection(
    accountViewModel: AccountViewModel,
    first: Boolean = true,
) {
    val state by accountViewModel.state.collectAsStateWithLifecycle()
    val draft by accountViewModel.draft.collectAsStateWithLifecycle()
    val test by accountViewModel.test.collectAsStateWithLifecycle()
    val colors = FoliaTheme.colors
    val saved = state.navidrome

    FoliaSettingsGroup(title = "Navidrome", first = first) {
        FoliaSettingRow(
            title = "连接到 Navidrome",
            subtitle = "自建的 Subsonic 音乐服务器：登录后它出现在搜索来源里",
        ) {
            FoliaToggle(
                checked = saved.enabled,
                onCheckedChange = { accountViewModel.setNavidromeEnabled(it) },
            )
        }
        if (saved.enabled || draft.url.isNotBlank()) {
            FoliaSettingRow(title = "服务器地址", sub = true, stacked = true) {
                FoliaTextField(
                    value = draft.url,
                    onValueChange = { accountViewModel.updateDraft { d -> d.copy(url = it) } },
                    placeholder = "http://192.168.1.10:4533",
                    keyboardType = KeyboardType.Uri,
                )
            }
            FoliaSettingRow(title = "用户名", sub = true, stacked = true) {
                FoliaTextField(
                    value = draft.username,
                    onValueChange = { accountViewModel.updateDraft { d -> d.copy(username = it) } },
                )
            }
            FoliaSettingRow(title = "密码", sub = true, stacked = true) {
                FoliaTextField(
                    value = draft.password,
                    onValueChange = { accountViewModel.updateDraft { d -> d.copy(password = it) } },
                    placeholder = if (saved.config?.password?.isNotBlank() == true) "已保存，留空表示不改" else "",
                    isPassword = true,
                    keyboardType = KeyboardType.Password,
                )
            }
            FoliaSettingRow(
                // 状态用带色点的 Status（对应 IntegrationPage.tsx 的 <Status tone=…>）：
                // 点给出"好/警告/坏"，文字自己说清楚是什么状态。
                titleContent = {
                    FoliaStatus(
                        text = when {
                            test.testing -> "正在测试…"
                            test.ok == true -> "连接成功"
                            test.ok == false -> "连接失败"
                            saved.signedIn -> "已保存连接"
                            else -> "还没有连接"
                        },
                        tone = when {
                            test.testing -> FoliaStatusTone.NEUTRAL
                            test.ok == true -> FoliaStatusTone.OK
                            test.ok == false -> FoliaStatusTone.ERROR
                            saved.authExpired -> FoliaStatusTone.WARN
                            else -> FoliaStatusTone.NEUTRAL
                        },
                    )
                },
                subtitle = test.detail
                    ?: test.failure?.hint()
                    ?: test.serverLabel
                    ?: saved.config?.let { config ->
                        if (saved.authExpired) "服务器要求重新登录" else config.baseUrl
                    },
                sub = true,
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(FoliaSpacing.sm),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (saved.config != null) {
                        FoliaTextButton(
                            text = "清除",
                            onClick = { accountViewModel.clearNavidrome() },
                            color = colors.error,
                            container = colors.fill,
                            horizontalPadding = 12.dp,
                            verticalPadding = 7.dp,
                        )
                    }
                    FoliaTextButton(
                        text = if (test.testing) "测试中…" else "测试连接",
                        onClick = {
                            accountViewModel.testNavidrome(draft.url, draft.username, draft.password)
                        },
                        enabled = !test.testing && draft.url.isNotBlank() && draft.username.isNotBlank(),
                        color = colors.onAccent,
                        container = colors.accent,
                        horizontalPadding = 14.dp,
                        verticalPadding = 7.dp,
                    )
                }
            }
            if (test.ok == false && !test.detail.isNullOrBlank()) {
                Text(
                    text = test.detail.orEmpty(),
                    color = colors.textTertiary,
                    fontSize = FoliaType.tag,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = FoliaSpacing.md, vertical = 4.dp),
                )
            }
        }
    }
}
