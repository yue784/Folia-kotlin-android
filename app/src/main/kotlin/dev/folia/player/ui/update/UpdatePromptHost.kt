package dev.folia.player.ui.update

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.folia.player.platform.AppUpdateCheckResult
import dev.folia.player.ui.kit.FoliaDialogTracker
import dev.folia.player.ui.kit.FoliaSheetSize
import dev.folia.player.ui.kit.FoliaThemedDialog
import dev.folia.player.ui.kit.foliaClickable
import dev.folia.player.ui.theme.FoliaTheme
import kotlinx.coroutines.delay

// 启动后的自动更新提示（对照 sonnet `hooks/useStartupUpdatePrompt.ts`）：
// 拉一次版本清单，有新版本就弹窗让用户下载 / 安装。
//
// 三个刻意的选择（与 sonnet 一致）：
//   · 启动先缓 STARTUP_DELAY_MS 一拍。刚起来那下网络可能还没就绪，立刻查容易拿到一个假的失败；
//     也避免和后面的引导弹窗一起糊上来。
//   · 有别的大弹窗开着就等。同时开两个弹窗只会让人不知道该先关谁。
//   · 失败静默。检查不到更新是常态（限流、离线），这个时候弹个错误属于添堵 ——
//     「没有更新」和「查不到更新」对用户是同一个结果，想查的人去设置页手点。
//
// 「忽略此版本」写 SharedPreferences：忽略了 0.2.2，出 0.2.3 时照样会提示。
// 它只关自动提示，设置页里那个面板仍然能手动装。

private const val STARTUP_DELAY_MS = 4_000L
private const val BUSY_RETRY_MS = 1_500L
private const val MAX_BUSY_RETRIES = 20

/**
 * 挂在导航根上的启动更新提示宿主。只负责「什么时候弹」，弹窗本身与设置页共用 [AndroidUpdatePanel]。
 */
@Composable
fun UpdatePromptHost(viewModel: UpdateViewModel = hiltViewModel()) {
    var promptOpen by remember { mutableStateOf(false) }
    val state by viewModel.state.collectAsStateWithLifecycle()
    val available = state.result as? AppUpdateCheckResult.UpdateAvailable

    LaunchedEffect(Unit) {
        delay(STARTUP_DELAY_MS)
        var attempt = 0
        while (attempt <= MAX_BUSY_RETRIES) {
            if (FoliaDialogTracker.isAnyOpen()) {
                attempt += 1
                delay(BUSY_RETRY_MS)
                continue
            }
            try {
                val snapshot = viewModel.state.value
                // 用户在设置页已经手点过检查了（在延迟窗口内），就别再拉一遍清单。
                val result = snapshot.result ?: viewModel.requestCheck()
                if (result is AppUpdateCheckResult.UpdateAvailable &&
                    !viewModel.isVersionIgnored(result.release.version)
                ) {
                    promptOpen = true
                }
            } catch (error: kotlinx.coroutines.CancellationException) {
                throw error
            } catch (error: Exception) {
                // 失败不弹窗，理由见文件头。
            }
            break
        }
    }

    if (available != null) {
        AppUpdatePromptDialog(
            viewModel = viewModel,
            open = promptOpen,
            onClose = { promptOpen = false },
            onIgnore = {
                viewModel.ignoreVersion(available.release.version)
                promptOpen = false
            },
        )
    }
}

/**
 * 启动时发现新版本的提示（对照 sonnet `AppUpdatePromptDialog.tsx`）。
 *
 * 弹窗里不再另写一套按钮 —— 直接复用更新面板：检查、下载、进度、安装、发布页、更新内容
 * 在两处长得一模一样，也共用同一份状态。弹窗只多两件事：新版本的标题，和「忽略此版本」。
 */
@Composable
fun AppUpdatePromptDialog(
    viewModel: UpdateViewModel,
    open: Boolean,
    onClose: () -> Unit,
    onIgnore: () -> Unit,
    modifier: Modifier = Modifier,
) {
    FoliaThemedDialog(
        open = open,
        onDismissRequest = onClose,
        title = "发现新版本",
        modifier = modifier,
        description = "有新版本可以安装。不想装就点「忽略此版本」，这个版本号之后不会再自动提示。",
        size = FoliaSheetSize.S,
        footer = {
            PromptGhostButton(text = "忽略此版本", onClick = onIgnore)
            PromptGhostButton(text = "以后再说", onClick = onClose)
        },
    ) {
        AndroidUpdatePanel(viewModel = viewModel)
    }
}

/** 弹窗脚部的轻按钮（对应 sonnet 的 `rounded-xl px-3 py-2 text-sm` 幽灵按钮）。 */
@Composable
private fun PromptGhostButton(text: String, onClick: () -> Unit) {
    val colors = FoliaTheme.colors
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(12.dp))
            .foliaClickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 8.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            color = colors.textSecondary,
            fontSize = 14.sp,
            lineHeight = 20.sp,
            fontWeight = FontWeight.Medium,
        )
    }
}
