package dev.folia.player.ui.settings

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.folia.data.online.lx.LxSource
import dev.folia.player.ui.kit.FoliaTextButton
import dev.folia.player.ui.kit.FoliaToggle
import dev.folia.player.ui.theme.FoliaRadius
import dev.folia.player.ui.theme.FoliaSpacing
import dev.folia.player.ui.theme.FoliaTheme
import dev.folia.player.ui.theme.FoliaType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 设置 → 连接 → 洛雪音源。
 *
 * 这一页不是「设置项」，所以不走 [SettingsSchema] 的 spec 渲染：音源是一张会变的列表，
 * 每一条有自己的状态（启用 / 最近一次错误 / 支持哪些平台），用通用控件拼不出来。
 *
 * 文案里把**风险**说清楚：脚本是用户主动导入的第三方代码，跑在应用内的 JS 环境里。
 * 这与在洛雪客户端里导入是同一件事，但不能假装它没有风险。
 */
@Composable
fun LxSourceSettings(
    viewModel: LxSourceViewModel = hiltViewModel(),
) {
    val colors = FoliaTheme.colors
    val sources by viewModel.sources.collectAsStateWithLifecycle()
    val busy by viewModel.busy.collectAsStateWithLifecycle()
    val message by viewModel.message.collectAsStateWithLifecycle()

    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var url by rememberSaveable { mutableStateOf("") }
    var pasteOpen by rememberSaveable { mutableStateOf(false) }
    var pasted by rememberSaveable { mutableStateOf("") }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val text = withContext(Dispatchers.IO) {
                runCatching {
                    context.contentResolver.openInputStream(uri)?.use { it.readBytes().toString(Charsets.UTF_8) }
                }.getOrNull()
            }
            if (text.isNullOrBlank()) {
                // 不是文本、或系统没给读权限。别把这种情况报成「内容是空的」——那是两回事。
                viewModel.reportProblem("这个文件读不出来：不是文本，或者没有读取权限")
            } else {
                viewModel.importFromText(text)
            }
        }
    }

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(FoliaSpacing.sm),
    ) {
        Text(
            text = "洛雪音源",
            color = colors.onSurface,
            fontSize = FoliaType.rowEmphasis,
            fontWeight = FontWeight.SemiBold,
        )
        Text(
            text = "洛雪本身不带版权曲库：它读各家网页端的公开接口。自定义音源是一段 JS 脚本，" +
                "在你播放某首歌时负责把地址算出来——内置接口拿不到直链的版权曲目，往往靠它补上。",
            color = colors.textSecondary,
            fontSize = FoliaType.hint,
            lineHeight = FoliaType.hintLineHeight,
        )
        Text(
            text = "脚本会在应用内的 JS 环境里运行，只能访问网络与几个工具函数（摘要 / 加解密 / 压缩），" +
                "碰不到你的文件和账号。但它仍是第三方代码——只导入你信任来源的音源。",
            color = colors.textTertiary,
            fontSize = FoliaType.tag,
            lineHeight = FoliaType.tagLineHeight,
        )

        message?.let { current ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(
                        (if (current.isError) colors.error else colors.primary).copy(alpha = 0.10f),
                        RoundedCornerShape(FoliaRadius.lg),
                    )
                    .padding(horizontal = FoliaSpacing.md, vertical = FoliaSpacing.sm),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = current.text,
                    color = if (current.isError) colors.error else colors.onSurface,
                    fontSize = FoliaType.hint,
                    modifier = Modifier.weight(1f),
                )
                FoliaTextButton(text = "知道了", onClick = viewModel::clearMessage)
            }
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .border(1.dp, colors.line, RoundedCornerShape(FoliaRadius.lg))
                .padding(FoliaSpacing.md),
            verticalArrangement = Arrangement.spacedBy(FoliaSpacing.sm),
        ) {
            Text(
                text = "导入",
                color = colors.onSurface,
                fontSize = FoliaType.hint,
                fontWeight = FontWeight.Medium,
            )
            OutlinedTextField(
                value = url,
                onValueChange = { url = it },
                singleLine = true,
                enabled = !busy,
                label = { Text("音源网址（.js）") },
                modifier = Modifier.fillMaxWidth(),
            )
            Row(horizontalArrangement = Arrangement.spacedBy(FoliaSpacing.xs)) {
                FoliaTextButton(
                    text = if (busy) "导入中…" else "从网址导入",
                    onClick = { viewModel.importFromUrl(url) },
                    enabled = !busy && url.isNotBlank(),
                )
                FoliaTextButton(text = "粘贴脚本", onClick = { pasteOpen = true }, enabled = !busy)
                FoliaTextButton(text = "从文件", onClick = { picker.launch(arrayOf("*/*")) }, enabled = !busy)
            }
        }

        if (sources.isEmpty()) {
            Text(
                text = "还没有导入任何音源。导入后，洛雪这一路在取不到免费直链时会自动用它。",
                color = colors.textTertiary,
                fontSize = FoliaType.tag,
                lineHeight = FoliaType.tagLineHeight,
                modifier = Modifier.padding(vertical = FoliaSpacing.sm),
            )
        } else {
            sources.forEach { source ->
                SourceRow(
                    source = source,
                    busy = busy,
                    onEnabled = { viewModel.setEnabled(source.id, it) },
                    onRetry = { viewModel.retry(source.id) },
                    onRemove = { viewModel.remove(source.id) },
                )
            }
        }

        Spacer(Modifier.height(FoliaSpacing.lg))
    }

    if (pasteOpen) {
        AlertDialog(
            onDismissRequest = { pasteOpen = false },
            title = { Text("粘贴音源脚本") },
            text = {
                OutlinedTextField(
                    value = pasted,
                    onValueChange = { pasted = it },
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 120.dp, max = 260.dp),
                    placeholder = { Text("把 .js 的内容整段粘进来") },
                    label = { Text("脚本内容") },
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        pasteOpen = false
                        viewModel.importFromText(pasted)
                        pasted = ""
                    },
                    enabled = pasted.isNotBlank() && !busy,
                ) { Text("导入") }
            },
            dismissButton = {
                TextButton(onClick = { pasteOpen = false }) { Text("取消") }
            },
        )
    }
}

@Composable
private fun SourceRow(
    source: LxSource,
    busy: Boolean,
    onEnabled: (Boolean) -> Unit,
    onRetry: () -> Unit,
    onRemove: () -> Unit,
) {
    val colors = FoliaTheme.colors
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(colors.fill2.copy(alpha = 0.45f), RoundedCornerShape(FoliaRadius.lg))
            .padding(horizontal = FoliaSpacing.md, vertical = FoliaSpacing.sm),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = source.name,
                    color = colors.onSurface,
                    fontSize = FoliaType.hint,
                    fontWeight = FontWeight.Medium,
                )
                val meta = buildList {
                    if (source.version.isNotBlank()) add("v${source.version}")
                    if (source.author.isNotBlank()) add(source.author)
                    if (source.platforms.isNotEmpty()) add(source.platforms.joinToString(" / "))
                }.joinToString(" · ")
                if (meta.isNotBlank()) {
                    Text(
                        text = meta,
                        color = colors.textTertiary,
                        fontSize = FoliaType.tag,
                    )
                }
            }
            FoliaToggle(checked = source.enabled, onCheckedChange = onEnabled, enabled = !busy)
        }
        source.lastError?.let { error ->
            Text(
                text = error,
                color = colors.error,
                fontSize = FoliaType.tag,
                lineHeight = FoliaType.tagLineHeight,
            )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(FoliaSpacing.xs)) {
            FoliaTextButton(text = "重试", onClick = onRetry, enabled = !busy)
            FoliaTextButton(text = "删除", onClick = onRemove, enabled = !busy, color = colors.error)
        }
    }
}
