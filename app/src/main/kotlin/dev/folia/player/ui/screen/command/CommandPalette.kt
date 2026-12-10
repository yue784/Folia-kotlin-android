package dev.folia.player.ui.screen.command

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardReturn
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import dev.folia.domain.model.AppCommand
import dev.folia.domain.model.CommandSearch
import dev.folia.player.ui.kit.foliaTap
import dev.folia.player.ui.theme.FoliaRadius
import dev.folia.player.ui.theme.FoliaSpacing
import dev.folia.player.ui.theme.FoliaTheme
import dev.folia.player.ui.theme.FoliaType
import dev.folia.player.ui.theme.LocalReducedMotion
import dev.folia.player.ui.icons.FoliaIcons

/**
 * 命令 + 它真正要做的事。UI 只发意图，动作由调用方注入（见 `AppNav` 的组装）。
 *
 * [surface] = 选中即预览的实时面板（对齐 sonnet 的 30 个 surface）：音量、队列、睡眠定时、
 * 网格外观、资料库外观、动态效果。不改变"点行即执行"的主路径，只是让用户在按下去之前
 * 先看见当前值并就地调整。
 */
@Immutable
data class CommandEntry(
    val command: AppCommand,
    val run: () -> Unit,
    val surface: (@Composable () -> Unit)? = null,
    /**
     * 点行后是否关面板。选择器类命令（叠色、墙面透光）不关：用户多半要在预览里接着调，
     * 每点一次就重开面板等于把"就地调"这件事废掉。
     */
    val dismissOnRun: Boolean = true,
)

/**
 * 命令面板（契约 01 号 command-palette）。
 *
 * Android 没有 Cmd+K，入口放在**播放页 Chrome 的「命令」按钮**与**首页标题长按**：
 * 触屏用户不需要记快捷键，但仍需要一个"什么都能找到"的地方。
 *
 * 只显示 [entries] 里真实存在的命令；搜不到就是没有，不做"敬请期待"的占位项。
 */
@Composable
fun CommandPalette(
    entries: List<CommandEntry>,
    onDismiss: () -> Unit,
) {
    val colors = FoliaTheme.colors
    val reducedMotion = LocalReducedMotion.current
    var query by remember { mutableStateOf("") }
    val results = remember(entries, query) {
        CommandSearch.filter(entries.map { it.command }, query)
            .mapNotNull { command -> entries.firstOrNull { it.command.id == command.id } }
    }
    // 预览选中项：默认选中第一条带 surface 的命令（打开就有东西看，不必先摸索）。
    var previewId by remember {
        mutableStateOf(entries.firstOrNull { it.surface != null }?.command?.id)
    }
    val preview = results.firstOrNull { it.command.id == previewId } ?: results.firstOrNull { it.surface != null }
    val focusRequester = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current

    LaunchedEffect(Unit) {
        focusRequester.requestFocus()
        keyboard?.show()
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false,
        ),
    ) {
        Box(
            Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.5f))
                .foliaTap(onClick = onDismiss),
            contentAlignment = Alignment.TopCenter,
        ) {
            BoxWithConstraints(Modifier.fillMaxWidth()) {
                val wide = maxWidth >= 720.dp
                val panelWidth = if (wide) 900.dp else maxWidth * 0.92f
                Column(
                    Modifier
                        .padding(top = 88.dp)
                        .widthIn(max = panelWidth)
                        .fillMaxWidth(if (wide) 1f else 0.92f)
                        .clip(RoundedCornerShape(FoliaRadius.window))
                        .background(colors.window)
                        .border(1.dp, colors.line2, RoundedCornerShape(FoliaRadius.window))
                        // 吃掉点击，避免点到卡片上时把面板关掉
                        .foliaTap(onClick = {}),
                ) {
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .padding(horizontal = FoliaSpacing.lg, vertical = FoliaSpacing.md),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            imageVector = FoliaIcons.Search,
                            contentDescription = null,
                            tint = colors.textTertiary,
                            modifier = Modifier.size(18.dp),
                        )
                        Box(Modifier.weight(1f).padding(horizontal = FoliaSpacing.md)) {
                            if (query.isEmpty()) {
                                Text(
                                    text = "搜索命令、设置、页面…",
                                    color = colors.textTertiary,
                                    fontSize = FoliaType.rowEmphasis,
                                )
                            }
                            BasicTextField(
                                value = query,
                                onValueChange = { query = it },
                                singleLine = true,
                                textStyle = TextStyle(color = colors.primary, fontSize = FoliaType.rowEmphasis),
                                cursorBrush = SolidColor(colors.accent),
                                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Go),
                                keyboardActions = KeyboardActions(
                                    onGo = {
                                        results.firstOrNull()?.let {
                                            it.run()
                                            onDismiss()
                                        }
                                    },
                                ),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .focusRequester(focusRequester),
                            )
                        }
                        Text(
                            text = "${results.size}",
                            color = colors.textTertiary,
                            fontSize = FoliaType.tag,
                        )
                    }

                    Box(Modifier.fillMaxWidth().height(1.dp).background(colors.line))

                    if (wide) {
                        Row(Modifier.fillMaxWidth().heightIn(max = 520.dp)) {
                            CommandList(
                                results = results,
                                modifier = Modifier.weight(1f),
                                previewId = previewId,
                                onPreview = { previewId = it },
                                onRun = { entry ->
                                    entry.run()
                                    if (entry.dismissOnRun) onDismiss()
                                },
                            )
                            if (preview?.surface != null) {
                                Box(Modifier.width(1.dp).fillMaxHeight().background(colors.line))
                                SurfacePane(
                                    title = preview.command.title,
                                    modifier = Modifier.width(320.dp),
                                ) { preview.surface() }
                            }
                        }
                    } else {
                        CommandList(
                            results = results,
                            modifier = Modifier.fillMaxWidth().heightIn(max = 320.dp),
                            previewId = previewId,
                            onPreview = { previewId = it },
                            onRun = { entry ->
                                entry.run()
                                if (entry.dismissOnRun) onDismiss()
                            },
                        )
                        if (preview?.surface != null) {
                            Box(Modifier.fillMaxWidth().height(1.dp).background(colors.line))
                            SurfacePane(
                                title = preview.command.title,
                                // 预览栏限高：面板本身不再长高，超出的部分在栏内滚。
                                modifier = Modifier.fillMaxWidth().heightIn(max = 260.dp),
                            ) { preview.surface() }
                        }
                    }

                    Spacer(Modifier.height(FoliaSpacing.xs))
                    Text(
                        text = if (reducedMotion) "点一条执行 · 点「预览」看当前值" else "点一条执行 · 回车执行第一条 · 点「预览」看当前值",
                        color = colors.textTertiary,
                        fontSize = FoliaType.tag,
                        modifier = Modifier.padding(horizontal = FoliaSpacing.lg, vertical = FoliaSpacing.sm),
                    )
                }
            }
        }
    }
}

@Composable
private fun CommandList(
    results: List<CommandEntry>,
    modifier: Modifier = Modifier,
    previewId: String?,
    onPreview: (String) -> Unit,
    onRun: (CommandEntry) -> Unit,
) {
    val colors = FoliaTheme.colors
    if (results.isEmpty()) {
        Box(modifier.padding(vertical = 40.dp), contentAlignment = Alignment.Center) {
            Text("没有这条命令", color = colors.textTertiary, fontSize = FoliaType.row)
        }
        return
    }
    LazyColumn(modifier, contentPadding = PaddingValues(vertical = FoliaSpacing.xs)) {
        items(results, key = { it.command.id }) { entry ->
            val index = results.indexOf(entry)
            val showSection = index == 0 || results[index - 1].command.section != entry.command.section
            Column {
                if (showSection) {
                    Text(
                        text = entry.command.section,
                        color = colors.textTertiary,
                        fontSize = FoliaType.tag,
                        modifier = Modifier.padding(
                            start = FoliaSpacing.lg,
                            top = FoliaSpacing.sm,
                            bottom = 2.dp,
                        ),
                    )
                }
                CommandRow(
                    command = entry.command,
                    selected = entry.command.id == previewId,
                    hasSurface = entry.surface != null,
                    onClick = { onRun(entry) },
                    onPreview = { onPreview(entry.command.id) },
                )
            }
        }
    }
}

@Composable
private fun SurfacePane(
    title: String,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    val colors = FoliaTheme.colors
    Column(
        modifier
            .background(colors.surface.copy(alpha = 0.6f))
            // 取色器 + 滑块这类 surface 比预览栏高，窄屏上必须能滚，不然下半截被裁掉。
            .verticalScroll(rememberScrollState())
            .padding(FoliaSpacing.lg),
    ) {
        Text(
            text = title,
            color = colors.textTertiary,
            fontSize = FoliaType.tag,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Spacer(Modifier.height(FoliaSpacing.sm))
        content()
    }
}

@Composable
private fun CommandRow(
    command: AppCommand,
    selected: Boolean,
    hasSurface: Boolean,
    onClick: () -> Unit,
    onPreview: () -> Unit,
) {
    val colors = FoliaTheme.colors
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = FoliaSpacing.xs)
            .clip(RoundedCornerShape(12.dp))
            .background(if (selected) colors.primary.copy(alpha = 0.08f) else Color.Transparent)
            .foliaTap(onClick = onClick)
            .padding(horizontal = FoliaSpacing.md, vertical = FoliaSpacing.sm),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(FoliaSpacing.md),
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                text = command.title,
                color = colors.primary,
                fontSize = FoliaType.rowEmphasis,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (command.detail.isNotEmpty()) {
                Text(
                    text = command.detail,
                    color = colors.textTertiary,
                    fontSize = FoliaType.tag,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (hasSurface) {
            Text(
                text = "预览",
                color = if (selected) colors.accent else colors.textTertiary,
                fontSize = FoliaType.tag,
                modifier = Modifier
                    .clip(RoundedCornerShape(percent = 50))
                    .background(colors.primary.copy(alpha = if (selected) 0.10f else 0.05f))
                    .foliaTap(onClick = onPreview)
                    .padding(horizontal = 8.dp, vertical = 3.dp),
            )
        }
        Icon(
            imageVector = FoliaIcons.KeyboardReturn,
            contentDescription = null,
            tint = colors.textTertiary.copy(alpha = 0.5f),
            modifier = Modifier.size(14.dp),
        )
    }
}
