package dev.folia.player.ui.screen.ponder

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.folia.domain.ponder.PonderCategory
import dev.folia.domain.ponder.PonderLibrary
import dev.folia.domain.ponder.PonderTarget
import dev.folia.player.ui.feature.ponder.PonderViewModel
import dev.folia.player.ui.icons.FoliaIcons
import dev.folia.player.ui.kit.FoliaIconButton
import dev.folia.player.ui.kit.FoliaTextButton
import dev.folia.player.ui.kit.foliaClickable
import dev.folia.player.ui.theme.FoliaRadius
import dev.folia.player.ui.theme.FoliaSpacing
import dev.folia.player.ui.theme.FoliaTheme
import dev.folia.player.ui.theme.FoliaType

/**
 * 教程目录：按分类列出全部思索教程。
 *
 * 这里**不隐藏看过的教程**：看过的只是不再冒新提示，目录里仍然可以随时重看——
 * 「已看过」是提示策略，不是访问权限。
 */
@Composable
fun PonderLibraryScreen(
    onBack: () -> Unit,
    onStart: (String) -> Unit,
    viewModel: PonderViewModel = hiltViewModel(),
) {
    val colors = FoliaTheme.colors
    val seen by viewModel.seen.collectAsStateWithLifecycle()

    Column(Modifier.fillMaxSize().background(colors.background)) {
        Row(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = FoliaSpacing.md, vertical = FoliaSpacing.sm),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            FoliaIconButton(
                icon = FoliaIcons.ArrowBack,
                contentDescription = "返回",
                onClick = onBack,
            )
            Column(Modifier.weight(1f).padding(horizontal = FoliaSpacing.sm)) {
                Text(
                    text = "思索",
                    color = colors.primary,
                    fontSize = FoliaType.headline,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    text = "交互式引导：选一个主题，按步骤看这一块怎么用",
                    color = colors.textTertiary,
                    fontSize = FoliaType.hint,
                )
            }
            FoliaTextButton(text = "重置已读", onClick = viewModel::resetSeen)
        }

        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = androidx.compose.foundation.layout.PaddingValues(
                start = FoliaSpacing.md,
                end = FoliaSpacing.md,
                bottom = FoliaSpacing.xxl,
            ),
            verticalArrangement = Arrangement.spacedBy(FoliaSpacing.sm),
        ) {
            PonderLibrary.byCategory().forEach { (category, targets) ->
                item(key = "header-${category.name}") {
                    CategoryHeader(category, targets.size)
                }
                items(targets, key = { it.id }) { target ->
                    TargetCard(
                        target = target,
                        seen = target.id in seen,
                        onStart = { onStart(target.id) },
                    )
                }
            }
        }
    }
}

@Composable
private fun CategoryHeader(category: PonderCategory, count: Int) {
    Row(
        Modifier.fillMaxWidth().padding(top = FoliaSpacing.lg, bottom = FoliaSpacing.xs),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = category.label,
            color = FoliaTheme.colors.textSecondary,
            fontSize = FoliaType.groupTitle,
            fontWeight = FontWeight.SemiBold,
        )
        Spacer(Modifier.weight(1f))
        Text(
            text = "$count 个主题",
            color = FoliaTheme.colors.textTertiary,
            fontSize = FoliaType.tag,
        )
    }
}

@Composable
private fun TargetCard(target: PonderTarget, seen: Boolean, onStart: () -> Unit) {
    val colors = FoliaTheme.colors
    Row(
        Modifier
            .fillMaxWidth()
            .background(colors.surface, RoundedCornerShape(FoliaRadius.xl))
            .foliaClickable(onClick = onStart)
            .padding(FoliaSpacing.md),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = target.title,
                    color = colors.primary,
                    fontSize = FoliaType.rowEmphasis,
                    fontWeight = FontWeight.SemiBold,
                )
                if (seen) {
                    Spacer(Modifier.padding(horizontal = 4.dp))
                    Text("已读", color = colors.textTertiary, fontSize = FoliaType.tag)
                }
            }
            Spacer(Modifier.height(2.dp))
            Text(
                text = target.summary,
                color = colors.textSecondary,
                fontSize = FoliaType.hint,
                lineHeight = FoliaType.hintLineHeight,
            )
            Spacer(Modifier.height(4.dp))
            Text(
                text = "${target.chapters.size} 章 · ${target.stepCount} 步",
                color = colors.textTertiary,
                fontSize = FoliaType.tag,
            )
        }
        Spacer(Modifier.padding(horizontal = FoliaSpacing.xs))
        Box(
            Modifier
                .background(colors.accent, RoundedCornerShape(percent = 50))
                .padding(horizontal = 14.dp, vertical = 8.dp),
        ) {
            Text(
                text = if (seen) "重看" else "开始",
                color = colors.onAccent,
                fontSize = FoliaType.tag,
                fontWeight = FontWeight.Medium,
            )
        }
    }
}
