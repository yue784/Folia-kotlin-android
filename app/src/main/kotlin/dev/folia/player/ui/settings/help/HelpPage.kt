package dev.folia.player.ui.settings.help

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Lightbulb
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import dev.folia.player.platform.AppUpdate
import dev.folia.player.platform.SystemActions
import dev.folia.player.ui.kit.FoliaSettingRow
import dev.folia.player.ui.kit.FoliaSettingsGroup
import dev.folia.player.ui.kit.FoliaTextButton
import dev.folia.player.ui.kit.foliaClickable
import dev.folia.player.ui.kit.foliaTap
import dev.folia.player.ui.theme.FoliaControl
import dev.folia.player.ui.theme.FoliaRadius
import dev.folia.player.ui.theme.FoliaSize
import dev.folia.player.ui.theme.FoliaSpacing
import dev.folia.player.ui.theme.FoliaTheme
import dev.folia.player.ui.theme.FoliaType
import dev.folia.player.ui.update.AndroidUpdatePanel
import dev.folia.player.ui.update.UpdateViewModel
import dev.folia.player.ui.icons.FoliaIcons

/**
 * 帮助页（对照 `HelpPage.tsx`）。侧栏脚部的固定入口，不属于任何设置分组。
 *
 * **和原版的差异三处，都是因为安卓端没有对应的东西**（已登记在契约 00 §十一）：
 * 1. 「思索帮助页」是应用内的交互教程页面，kt 没有这套页面，这里换成同位置的「项目主页」外链；
 * 2. 「遇到问题？」是对话入口，kt 没有对应服务，这一行不画——画一个点了不说话的按钮
 *    比没有这一行更糟；
 * 3. 「键盘快捷键 / 播放页面控制」两栏不画：本应用是纯触摸端，没有全局键位表。
 *
 * 其余每一行都能真的按：版本号读自 PackageManager，复制真的进剪贴板，检查更新真的问 GitHub。
 */
@Composable
fun HelpPage(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val colors = FoliaTheme.colors
    val updateViewModel: UpdateViewModel = hiltViewModel()

    val versionName = remember {
        runCatching {
            context.packageManager.getPackageInfo(context.packageName, 0).versionName
        }.getOrNull() ?: "未知"
    }
    val versionCode = remember {
        runCatching {
            @Suppress("DEPRECATION")
            context.packageManager.getPackageInfo(context.packageName, 0).versionCode
        }.getOrNull()
    }
    val versionLine = buildString {
        append("Folia $versionName")
        if (versionCode != null) append(" · build $versionCode")
        append(" · android")
    }

    var contributorsOpen by remember { mutableStateOf(false) }

    Column(modifier = modifier.fillMaxWidth()) {

        // ---- 两张入口卡（HelpPage.tsx:107-122）----
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = FoliaSpacing.lg),
            horizontalArrangement = Arrangement.spacedBy(FoliaSpacing.md),
        ) {
            EntryCard(
                icon = FoliaIcons.AutoAwesome,
                title = "版本更新",
                line = "在浏览器里看这个版本带来的变化",
                onClick = { SystemActions.openUrl(context, AppUpdate.RELEASES_PAGE) },
                modifier = Modifier.weight(1f),
            )
            EntryCard(
                icon = FoliaIcons.Lightbulb,
                title = "项目主页",
                line = "源码、问题反馈与使用说明",
                onClick = { SystemActions.openUrl(context, AppUpdate.REPOSITORY_PAGE) },
                modifier = Modifier.weight(1f),
            )
        }

        // 原版的「键盘快捷键 / 播放页面控制」两栏整块不画：这是纯安卓触摸端，
        // 没有外接键盘的键位表，列出来的一行行都按不动，属于假信息。

        // ---- 支持（HelpPage.tsx:148-154，在线帮助那一行按说明不画）----
        FoliaSettingsGroup(title = "遇到问题？", first = true) {
            FoliaSettingRow(
                title = "QQ 自助交流群",
                subtitle = "$QQ_GROUP · 点击复制群号",
                first = true,
                onClick = { SystemActions.copyText(context, "QQ 群号", QQ_GROUP) },
            ) {
                Icon(
                    imageVector = FoliaIcons.ContentCopy,
                    contentDescription = null,
                    tint = colors.textTertiary,
                    modifier = Modifier.size(14.dp),
                )
            }
        }

        // ---- 关于（HelpPage.tsx:156-194）----
        FoliaSettingsGroup(title = "版本") {
            FoliaSettingRow(
                title = "版本",
                subtitle = versionLine,
                first = true,
                onClick = { SystemActions.copyText(context, "版本", versionLine) },
            ) {
                Icon(
                    imageVector = FoliaIcons.ContentCopy,
                    contentDescription = "复制版本信息",
                    tint = colors.textTertiary,
                    modifier = Modifier.size(14.dp),
                )
            }

            // 版本更新面板（`AndroidUpdatePanel.tsx`）：检查 / 下载进度 / 下载 / 安装全在这一块里，
            // 与启动时的更新弹窗共用同一份状态（UpdateCenter）。
            AndroidUpdatePanel(viewModel = updateViewModel)

            FoliaSettingRow(
                title = "项目：",
                subtitle = "yue784/folia-kotlin-android",
                onClick = { SystemActions.openUrl(context, AppUpdate.REPOSITORY_PAGE) },
            ) {
                FoliaTextButton(
                    text = "打开仓库",
                    onClick = { SystemActions.openUrl(context, AppUpdate.REPOSITORY_PAGE) },
                    color = colors.onAccent,
                    container = colors.accent,
                    horizontalPadding = 12.dp,
                    verticalPadding = 6.dp,
                )
            }

            // 上游 `Row label={iconLabel(Users, t('help.contributors'))}`：左侧 16dp 次要色图标 + 标题，整行点开。
            FoliaSettingRow(
                titleContent = {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(FoliaControl.iconLabelGap),
                    ) {
                        Icon(
                            imageVector = FoliaIcons.Users,
                            contentDescription = null,
                            tint = colors.textSecondary,
                            modifier = Modifier.size(FoliaSize.panelTabIcon),
                        )
                        Text(
                            text = "贡献者",
                            color = colors.primary,
                            fontSize = FoliaType.rowEmphasis,
                            lineHeight = FoliaType.rowLineHeight,
                            fontWeight = FontWeight.Medium,
                        )
                    }
                },
                onClick = { contributorsOpen = true },
            )
        }
    }

    if (contributorsOpen) {
        ContributorsScreen(onDismiss = { contributorsOpen = false })
    }
}

/** 入口卡：图标 + 标题 + 一行说明 + 右箭头，整卡可点（`HelpPage.tsx:54-69`）。 */
@Composable
private fun EntryCard(
    icon: ImageVector,
    title: String,
    line: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = FoliaTheme.colors
    val shape = RoundedCornerShape(FoliaRadius.xl)
    Row(
        modifier = modifier
            .heightIn(min = 72.dp)
            .clip(shape)
            .background(colors.card)
            .foliaTap(onClick = onClick)
            .padding(horizontal = FoliaSpacing.md, vertical = FoliaSpacing.sm),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(FoliaSpacing.sm),
    ) {
        Box(
            modifier = Modifier
                .size(40.dp)
                .clip(RoundedCornerShape(FoliaRadius.sm))
                .background(colors.fill),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = colors.primary,
                modifier = Modifier.size(18.dp),
            )
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                color = colors.primary,
                fontSize = FoliaType.rowEmphasis,
                lineHeight = FoliaType.rowLineHeight,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(2.dp))
            Text(
                text = line,
                color = colors.textSecondary,
                fontSize = FoliaType.hint,
                lineHeight = FoliaType.hintLineHeight,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Icon(
            imageVector = FoliaIcons.ChevronRight,
            contentDescription = null,
            tint = colors.textTertiary,
            modifier = Modifier.size(16.dp),
        )
    }
}

/** QQ 群号（`qqCommunity.ts:4`，只在帮助页声明一份）。 */
private const val QQ_GROUP = "1109744014"
