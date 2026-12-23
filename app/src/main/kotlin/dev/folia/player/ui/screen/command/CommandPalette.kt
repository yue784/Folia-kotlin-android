package dev.folia.player.ui.screen.command

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import dev.folia.domain.model.AppCommand
import dev.folia.domain.model.CommandSearch
import dev.folia.player.ui.icons.FoliaIcons
import dev.folia.player.ui.kit.FoliaEmptyState
import dev.folia.player.ui.kit.FoliaIconButton
import dev.folia.player.ui.kit.FoliaListGroup
import dev.folia.player.ui.kit.FoliaListRow
import dev.folia.player.ui.kit.FoliaTextButton
import dev.folia.player.ui.kit.FoliaTextField
import dev.folia.player.ui.kit.foliaTap
import dev.folia.player.ui.theme.FoliaRadius
import dev.folia.player.ui.theme.FoliaSpacing
import dev.folia.player.ui.theme.FoliaTheme
import dev.folia.player.ui.theme.FoliaType
import dev.folia.player.ui.theme.LocalReducedMotion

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
 *
 * 交互对齐 major command-palette：顶部居中浮层（宽屏 900 + 右侧预览、窄屏 92%）、圆角 16、
 * `window` 底 + `line2` 描边 + 投影、遮罩点外部关闭；搜索框用 [FoliaTextField]（自动聚焦），
 * 结果按 `command.section` 分组、卡片列表行用 [FoliaListRow]；↑↓ 换选中、回车执行、Esc/返回关闭、
 * 空闲态用 [FoliaEmptyState]；底部显示当前作用域（分组）与快捷键提示。
 * 打开时在遮罩根套 `WindowInsets.safeDrawing`：横竖屏、状态栏 / 手势区 / 软键盘都不会盖住面板。
 */
@Composable
fun CommandPalette(
    entries: List<CommandEntry>,
    onDismiss: () -> Unit,
) {
    val colors = FoliaTheme.colors
    val reducedMotion = LocalReducedMotion.current
    var query by remember { mutableStateOf("") }
    val results = remember(entries, query) { filterEntries(entries, query) }
    // 选中项：默认第一条带预览的命令（打开就有东西看，不必先摸索）；↑↓ 在结果里循环。
    var activeIndex by remember {
        mutableStateOf(entries.indexOfFirst { it.surface != null }.coerceAtLeast(0))
    }
    val preview = results.getOrNull(activeIndex)?.takeIf { it.surface != null }
        ?: results.firstOrNull { it.surface != null }
    val focusRequester = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    val listState = rememberLazyListState()
    // FoliaTextField 的 IME 完成会清焦点；命令不关面板时补一次聚焦，键盘不会莫名收起。
    var refocusTick by remember { mutableStateOf(0) }

    fun updateQuery(next: String) {
        query = next
        activeIndex = filterEntries(entries, next).indexOfFirst { it.surface != null }.coerceAtLeast(0)
    }

    fun runEntry(entry: CommandEntry) {
        entry.run()
        if (entry.dismissOnRun) onDismiss()
    }

    fun executeActive() {
        val entry = results.getOrNull(activeIndex) ?: results.firstOrNull() ?: return
        runEntry(entry)
    }

    fun moveActive(step: Int) {
        if (results.isEmpty()) return
        val current = activeIndex.coerceIn(0, results.lastIndex)
        activeIndex = (current + step + results.size) % results.size
    }

    LaunchedEffect(Unit) {
        runCatching { focusRequester.requestFocus() }
        keyboard?.show()
    }
    LaunchedEffect(refocusTick) {
        if (refocusTick > 0) {
            runCatching { focusRequester.requestFocus() }
            keyboard?.show()
        }
    }
    LaunchedEffect(results) {
        if (activeIndex !in results.indices) {
            activeIndex = results.indexOfFirst { it.surface != null }.coerceAtLeast(0)
        }
    }
    // 方向键换了选中项、或输入把列表筛短了：把选中行滚回视野。
    LaunchedEffect(activeIndex, query, results) {
        if (activeIndex in results.indices) {
            listState.animateScrollToItem(activeIndex)
        }
    }

    val panelShape = RoundedCornerShape(FoliaRadius.window)
    val scrim = if (colors.isDark) {
        Color.Black.copy(alpha = 0.52f)
    } else {
        Color(0xFF18120C).copy(alpha = 0.36f)
    }
    val shadowAlpha = if (colors.isDark) 0.60f else 0.26f
    val activeSection = results.getOrNull(activeIndex)?.command?.section ?: "全部"
    val keyHint = if (reducedMotion) {
        "点一条执行 · ↑↓ 选择"
    } else {
        "↑↓ 选择 · 回车执行 · 点一条执行 · Esc 关闭"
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
                .background(scrim)
                // 安全区 + 软键盘：面板排在状态栏 / 手势区 / 刘海 / 输入法之上。
                .windowInsetsPadding(WindowInsets.safeDrawing)
                .foliaTap(onClick = onDismiss),
            contentAlignment = Alignment.TopCenter,
        ) {
            BoxWithConstraints(Modifier.fillMaxWidth()) {
                val wide = maxWidth >= 720.dp
                // 竖屏顶部留白；横屏 / 很矮的屏收紧，给列表和预览留高度。
                val topGap = if (maxHeight < 480.dp) 16.dp else 72.dp
                val panelWidth = if (wide) 900.dp else maxWidth * 0.92f
                val panelMaxHeight = (maxHeight - 8.dp).coerceAtLeast(120.dp)
                Column(
                    Modifier
                        .heightIn(max = panelMaxHeight)
                        .padding(top = topGap)
                        .widthIn(max = panelWidth)
                        .fillMaxWidth(if (wide) 1f else 0.92f)
                        .shadow(
                            elevation = 24.dp,
                            shape = panelShape,
                            clip = false,
                            ambientColor = Color.Black.copy(alpha = shadowAlpha),
                            spotColor = Color.Black.copy(alpha = shadowAlpha),
                        )
                        .clip(panelShape)
                        .background(colors.window)
                        .border(1.dp, colors.line2, panelShape)
                        // 吃掉点击，避免点到卡片上时把面板关掉
                        .foliaTap(onClick = {})
                        .onPreviewKeyEvent { event ->
                            if (event.type == KeyEventType.KeyDown && event.key == Key.Escape) {
                                onDismiss()
                                true
                            } else {
                                false
                            }
                        },
                ) {
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .padding(horizontal = FoliaSpacing.lg, vertical = FoliaSpacing.md)
                            // 键位只在搜索框所在行生效：焦点进到预览面板的滑杆等控件时，方向键归它们。
                            .onPreviewKeyEvent { event ->
                                if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                                when (event.key) {
                                    Key.DirectionDown -> {
                                        moveActive(1)
                                        true
                                    }

                                    Key.DirectionUp -> {
                                        moveActive(-1)
                                        true
                                    }

                                    Key.Enter -> {
                                        executeActive()
                                        true
                                    }

                                    else -> false
                                }
                            },
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        FoliaTextField(
                            value = query,
                            onValueChange = { updateQuery(it) },
                            modifier = Modifier.weight(1f),
                            placeholder = "搜索命令、设置、页面…",
                            leadingIcon = FoliaIcons.Search,
                            height = 40.dp,
                            imeAction = ImeAction.Go,
                            contentDescription = "搜索命令",
                            focusRequester = focusRequester,
                            onDone = {
                                val entry = results.getOrNull(activeIndex) ?: results.firstOrNull()
                                if (entry != null) {
                                    runEntry(entry)
                                    if (!entry.dismissOnRun) refocusTick += 1
                                } else {
                                    refocusTick += 1
                                }
                            },
                        )
                        if (query.isNotEmpty()) {
                            Spacer(Modifier.width(FoliaSpacing.xs))
                            FoliaIconButton(
                                icon = FoliaIcons.Close,
                                contentDescription = "清空搜索",
                                onClick = { updateQuery("") },
                                size = 24.dp,
                                iconSize = 14.dp,
                                tint = colors.textTertiary,
                                minTouchTarget = false,
                            )
                        }
                        Spacer(Modifier.width(FoliaSpacing.sm))
                        Text(
                            text = "${results.size}",
                            color = colors.textTertiary,
                            fontSize = FoliaType.tag,
                        )
                    }

                    Box(Modifier.fillMaxWidth().height(1.dp).background(colors.line))

                    if (results.isEmpty()) {
                        FoliaEmptyState(
                            message = "没有这条命令",
                            modifier = Modifier.fillMaxWidth().height(200.dp),
                        )
                    } else if (wide) {
                        Row(Modifier.fillMaxWidth().heightIn(max = 520.dp)) {
                            CommandList(
                                results = results,
                                modifier = Modifier.weight(1f),
                                listState = listState,
                                activeIndex = activeIndex,
                                onPreview = { activeIndex = it },
                                onRun = { entry -> runEntry(entry) },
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
                            listState = listState,
                            activeIndex = activeIndex,
                            onPreview = { activeIndex = it },
                            onRun = { entry -> runEntry(entry) },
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

                    Row(
                        Modifier
                            .fillMaxWidth()
                            .padding(horizontal = FoliaSpacing.lg, vertical = FoliaSpacing.sm),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "作用域：$activeSection · ${results.size} 条 · $keyHint",
                            color = colors.textTertiary,
                            fontSize = FoliaType.tag,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
    }
}

/** 命令搜索 + 保持命令目录里的原对象（同一份 run / surface）。 */
private fun filterEntries(entries: List<CommandEntry>, query: String): List<CommandEntry> {
    val commands = CommandSearch.filter(entries.map { it.command }, query)
    return commands.mapNotNull { command -> entries.firstOrNull { it.command.id == command.id } }
}

@Composable
private fun CommandList(
    results: List<CommandEntry>,
    modifier: Modifier = Modifier,
    listState: LazyListState,
    activeIndex: Int,
    onPreview: (Int) -> Unit,
    onRun: (CommandEntry) -> Unit,
) {
    val colors = FoliaTheme.colors
    FoliaListGroup(modifier = modifier) {
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxWidth(),
            contentPadding = PaddingValues(vertical = FoliaSpacing.xs),
        ) {
            itemsIndexed(results, key = { _, entry -> entry.command.id }) { index, entry ->
                val showSection = index == 0 || results[index - 1].command.section != entry.command.section
                if (showSection) {
                    Text(
                        text = entry.command.section,
                        color = colors.textTertiary,
                        fontSize = FoliaType.tag,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(
                            start = FoliaSpacing.lg,
                            top = FoliaSpacing.sm,
                            bottom = 2.dp,
                        ),
                    )
                }
                CommandRow(
                    command = entry.command,
                    selected = index == activeIndex,
                    hasSurface = entry.surface != null,
                    onClick = { onRun(entry) },
                    onPreview = { onPreview(index) },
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
    FoliaListRow(
        title = command.title,
        subtitle = command.detail.takeIf { it.isNotEmpty() },
        titleWeight = FontWeight.Medium,
        modifier = Modifier
            .padding(horizontal = FoliaSpacing.xs)
            .clip(RoundedCornerShape(12.dp))
            .background(if (selected) colors.primary.copy(alpha = 0.08f) else Color.Transparent),
        trailing = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(FoliaSpacing.sm),
            ) {
                if (hasSurface) {
                    FoliaTextButton(
                        text = "预览",
                        onClick = onPreview,
                        color = if (selected) colors.accent else colors.textTertiary,
                        container = colors.primary.copy(alpha = if (selected) 0.10f else 0.05f),
                        corner = 12.dp,
                        horizontalPadding = 8.dp,
                        verticalPadding = 3.dp,
                    )
                }
                Icon(
                    imageVector = FoliaIcons.KeyboardReturn,
                    contentDescription = null,
                    tint = colors.textTertiary.copy(alpha = 0.5f),
                    modifier = Modifier.size(14.dp),
                )
            }
        },
        onClick = onClick,
    )
}
