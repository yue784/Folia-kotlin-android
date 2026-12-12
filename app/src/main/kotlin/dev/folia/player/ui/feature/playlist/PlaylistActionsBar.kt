package dev.folia.player.ui.feature.playlist

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.folia.domain.ponder.PonderAnchorIds
import dev.folia.player.ui.feature.ponder.ponderAnchor
import dev.folia.player.ui.kit.foliaClickable
import dev.folia.player.ui.theme.FoliaSpacing
import dev.folia.player.ui.theme.FoliaTheme
import dev.folia.player.ui.theme.FoliaType

/**
 * 歌单页签上方的操作条：新建 / 导入（grid 首页）。
 *
 * 动作本身由 [PlaylistActionsHost] 提供；这里只负责把它摆成一行。
 */
@Composable
fun PlaylistActionsBar(onCreated: (String) -> Unit) {
    val colors = FoliaTheme.colors

    PlaylistActionsHost(onCreated = onCreated) { actions ->
        Row(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = FoliaSpacing.md, vertical = FoliaSpacing.xs),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(FoliaSpacing.xs),
        ) {
            Text(
                text = "歌单",
                color = colors.textSecondary,
                fontSize = FoliaType.groupTitle,
                fontWeight = FontWeight.SemiBold,
            )
            Spacer(Modifier.weight(1f))
            ActionChip(
                text = "新建",
                modifier = Modifier.ponderAnchor(PonderAnchorIds.PLAYLIST_CREATE),
                onClick = actions.create,
            )
            ActionChip(
                text = "导入",
                modifier = Modifier.ponderAnchor(PonderAnchorIds.PLAYLIST_IMPORT),
                onClick = actions.importPlaylist,
            )
        }
    }
}

@Composable
private fun ActionChip(text: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val colors = FoliaTheme.colors
    Text(
        text = text,
        color = colors.primary,
        fontSize = FoliaType.tag,
        modifier = modifier
            .background(colors.fill2, RoundedCornerShape(percent = 50))
            .foliaClickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 6.dp),
    )
}
