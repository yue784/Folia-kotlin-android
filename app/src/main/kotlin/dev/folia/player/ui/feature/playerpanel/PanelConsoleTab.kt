package dev.folia.player.ui.feature.playerpanel

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.folia.domain.model.AudioChain
import dev.folia.domain.model.ChainStageState
import dev.folia.domain.model.PlaybackSnapshot
import dev.folia.domain.model.PlaybackStatus
import dev.folia.domain.model.ToneEdit
import dev.folia.player.tone.ToneViewModel
import dev.folia.player.ui.kit.FoliaTextButton
import dev.folia.player.ui.kit.FoliaToggle
import dev.folia.player.ui.theme.FoliaRadius
import dev.folia.player.ui.theme.FoliaSpacing
import dev.folia.player.ui.theme.FoliaTheme
import dev.folia.player.ui.theme.FoliaType

/**
 * 链路内容：把引擎里真实存在的那条 DSP 链原样摊开（调音台 Sheet 的「播放」页）。
 *
 * 这里没有「压缩器 / 混响 / 饱和 / 母带」这些 sonnet 的面板——引擎的注册表里没有它们，
 * 画出来就是假控件。能做的、也确实是玩家最需要的是另一件事：
 * **看见链的形状，并逐节旁路**（A/B 对比某一节到底带来了什么）。
 *
 * 数据全部来自 [AudioChain]（纯函数）与 [PlaybackSnapshot]（引擎快照），
 * 本文件不做任何音频计算。
 */
@Composable
internal fun ConsoleChainContent(
    snapshot: PlaybackSnapshot,
    modifier: Modifier = Modifier,
    toneViewModel: ToneViewModel = hiltViewModel(),
) {
    val colors = FoliaTheme.colors
    val prescription by toneViewModel.state.collectAsStateWithLifecycle()
    val stages = remember(prescription) { AudioChain.stateOf(prescription) }
    val activeCount = stages.count { it.active }

    // 滚动由 UnifiedPanel 的统一内容区负责（外面已有 verticalScroll）。
    // 这里再套一层会让内层在无穷高度约束下测量，直接抛 CheckScrollableContainerConstraints。
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(FoliaSpacing.sm),
    ) {
        ChainReadout(
            activeCount = activeCount,
            total = stages.size,
            snapshot = snapshot,
        )

        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = if (prescription.passthrough) "原声直通中" else "处理中",
                color = if (prescription.passthrough) colors.textTertiary else colors.accent,
                fontSize = FoliaType.hint,
                fontWeight = FontWeight.Medium,
                modifier = Modifier.weight(1f),
            )
            FoliaTextButton(
                text = if (prescription.passthrough) "接入整链" else "直通对比",
                onClick = { toneViewModel.dispatch(ToneEdit.SetPassthrough(!prescription.passthrough)) },
            )
        }

        stages.forEachIndexed { index, state ->
            ChainStageRow(
                index = index + 1,
                state = state,
                onToggle = { enabled ->
                    toneViewModel.dispatch(ToneEdit.SetStageEnabled(state.stage, enabled))
                },
                // 直通时整链不参与：开关仍然可点（它会顺手解开直通），
                // 但用压暗表达"现在听到的不是这一格"。
                dimmed = prescription.passthrough,
            )
        }

        Spacer(Modifier.height(FoliaSpacing.xs))
        Text(
            text = "关掉一节 = 把它归中性，引擎的 is_neutral 会跳过这个模块；" +
                "直通时整链在触碰缓冲区之前就返回，输出逐位等于原文件。",
            color = colors.textTertiary,
            fontSize = FoliaType.tag,
            lineHeight = FoliaType.tagLineHeight,
        )
    }
}

/** 顶部读数：现在有多少节在参与、输出延迟、欠载次数、播放状态。 */
@Composable
private fun ChainReadout(activeCount: Int, total: Int, snapshot: PlaybackSnapshot) {
    val colors = FoliaTheme.colors
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(FoliaRadius.lg))
            .background(colors.primary.copy(alpha = 0.05f))
            .padding(horizontal = FoliaSpacing.md, vertical = FoliaSpacing.sm),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Row(verticalAlignment = Alignment.Bottom) {
            Text(
                text = "$activeCount",
                color = colors.primary,
                fontSize = FoliaType.headline,
                fontWeight = FontWeight.Bold,
            )
            Text(
                text = " / $total 节参与",
                color = colors.textSecondary,
                fontSize = FoliaType.tag,
                modifier = Modifier.padding(bottom = 4.dp),
            )
            Spacer(Modifier.weight(1f))
            Text(
                text = statusLabel(snapshot.status),
                color = colors.textSecondary,
                fontSize = FoliaType.tag,
            )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(FoliaSpacing.md)) {
            ReadoutItem("输出延迟", "${snapshot.latencyMs} ms")
            ReadoutItem("欠载", "${snapshot.xruns}")
            ReadoutItem("队列", if (snapshot.queueSize == 0) "空" else "${snapshot.queueIndex + 1}/${snapshot.queueSize}")
        }
    }
}

@Composable
private fun ReadoutItem(label: String, value: String) {
    val colors = FoliaTheme.colors
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(text = label, color = colors.textTertiary, fontSize = FoliaType.tag)
        Spacer(Modifier.width(4.dp))
        Text(text = value, color = colors.textSecondary, fontSize = FoliaType.tag, fontWeight = FontWeight.Medium)
    }
}

@Composable
private fun ChainStageRow(
    index: Int,
    state: ChainStageState,
    onToggle: (Boolean) -> Unit,
    dimmed: Boolean,
) {
    val colors = FoliaTheme.colors
    val alpha = if (dimmed) 0.55f else 1f
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(FoliaRadius.md))
            .background(colors.primary.copy(alpha = if (state.active) 0.07f else 0.03f))
            .padding(horizontal = FoliaSpacing.sm, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = index.toString().padStart(2, '0'),
            color = colors.textTertiary.copy(alpha = alpha),
            fontSize = FoliaType.tag,
            modifier = Modifier.width(18.dp),
        )
        Column(modifier = Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = state.stage.label,
                    color = colors.primary.copy(alpha = alpha),
                    fontSize = FoliaType.row,
                    fontWeight = if (state.active) FontWeight.SemiBold else FontWeight.Normal,
                )
                Spacer(Modifier.width(6.dp))
                if (state.active) {
                    Box(
                        Modifier
                            .size(5.dp)
                            .clip(RoundedCornerShape(percent = 50))
                            .background(colors.accent.copy(alpha = 0.9f)),
                    )
                }
            }
            Text(
                text = state.detail,
                color = colors.textTertiary.copy(alpha = alpha),
                fontSize = FoliaType.tag,
            )
        }
        if (state.adjustable) {
            FoliaToggle(
                checked = state.active,
                onCheckedChange = onToggle,
            )
        } else {
            Text(
                text = "固定",
                color = colors.textTertiary,
                fontSize = FoliaType.tag,
            )
        }
    }
}

private fun statusLabel(status: PlaybackStatus): String = when (status) {
    PlaybackStatus.IDLE -> "空闲"
    PlaybackStatus.PREPARING -> "装载中"
    PlaybackStatus.PLAYING -> "播放中"
    PlaybackStatus.PAUSED -> "已暂停"
    PlaybackStatus.ENDED -> "已结束"
    PlaybackStatus.ERROR -> "出错"
}
