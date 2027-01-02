package dev.folia.player.ui.kit

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import dev.folia.player.ui.icons.FoliaIcons
import dev.folia.player.ui.theme.FoliaTheme
import kotlinx.coroutines.launch

/** 弹窗宽度档（对应 major `Sheet.tsx:35-41`）。 */
enum class FoliaSheetSize(val width: Dp) {
    /** 问题 / 短通知 */
    S(400.dp),

    /** 有自己内容的弹窗 */
    M(600.dp),

    /** 工作窗口 */
    L(880.dp),

    /** 双栏工作窗口 */
    XL(1160.dp),

    /** 左侧带一栏的弹窗 */
    Side(772.dp),
}

/** 弹窗按钮：淡底 / 强调色 / 危险（红底）。对应 major `SheetButton`。 */
enum class FoliaSheetButtonVariant { Fill, Primary, Danger }

/**
 * 当前打开中的弹窗计数（对应 sonnet `document.querySelector('[data-folia-themed-overlay]')`）。
 *
 * 启动时的自动更新提示靠它判断「有没有别的大弹窗开着」——同时开两个弹窗只会让人
 * 不知道该先关谁。所有 [FoliaSheet] 进出都经过这里，不必在几个弹窗之间传状态。
 */
object FoliaDialogTracker {
    private val openCount = java.util.concurrent.atomic.AtomicInteger(0)

    /** 是否有任意 [FoliaSheet] 正开着。 */
    fun isAnyOpen(): Boolean = openCount.get() > 0

    internal fun onOpened() {
        openCount.incrementAndGet()
    }

    internal fun onClosed() {
        openCount.updateAndGet { count -> maxOf(0, count - 1) }
    }
}

/**
 * 通用弹窗底座（对应 major `shared/Sheet.tsx` + `ThemedDialog.tsx`）。
 *
 * 遮罩：浅 `rgba(24,18,12,.36)` / 深 `rgba(0,0,0,.52)`；面板居中、圆角 16、底 `window`、
 * 1px `line2` 描边、投影 `0 36px 90px rgba(0,0,0,.26/.6)`、最大高 `min(720, 屏高-32)`、屏宽-32；
 * 可用区域先扣掉 `WindowInsets.safeDrawing`（状态栏 / 导航手势区 / 刘海 / 软键盘），手机横竖屏、
 * 小屏与输入法弹起时面板都不被遮挡也不会溢出；
 * 标题 16/32 semibold、关闭钮 32×32 圆角 8、正文左右 24、底部按钮 32/圆角 8/px12。
 * 关闭方式：右上角 X、点遮罩、系统返回；[closeDisabled] 时三条都拦下（X 仍可点但只是变暗）。
 * 打开时焦点进面板（[autoFocus]）；[FoliaTextInputDialog] 可用 `autoFocus=false` 自己把焦点交给输入框。
 */
@Composable
fun FoliaSheet(
    open: Boolean,
    onDismissRequest: () -> Unit,
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    headerActions: (@Composable () -> Unit)? = null,
    size: FoliaSheetSize = FoliaSheetSize.M,
    /** 正文自己滚动（如列表），弹窗不再整体滚动——与 major `ThemedDialog fill` 同义。 */
    fill: Boolean = false,
    footer: (@Composable () -> Unit)? = null,
    footerNote: (@Composable () -> Unit)? = null,
    closeDisabled: Boolean = false,
    closeDisabledTitle: String? = null,
    closeLabel: String = "关闭",
    autoFocus: Boolean = true,
    content: @Composable ColumnScope.() -> Unit,
) {
    if (!open) return
    DisposableEffect(Unit) {
        FoliaDialogTracker.onOpened()
        onDispose { FoliaDialogTracker.onClosed() }
    }
    val colors = FoliaTheme.colors
    val panelShape = RoundedCornerShape(16.dp)
    val scrim = if (colors.isDark) {
        Color.Black.copy(alpha = 0.52f)
    } else {
        Color(0xFF18120C).copy(alpha = 0.36f)
    }
    val shadowAlpha = if (colors.isDark) 0.60f else 0.26f
    val focusRequester = remember { FocusRequester() }

    Dialog(
        onDismissRequest = { if (!closeDisabled) onDismissRequest() },
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false,
            dismissOnClickOutside = false,
            dismissOnBackPress = true,
        ),
    ) {
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .background(scrim)
                // 安全区 + 软键盘：面板只排在状态栏 / 手势区 / 刘海 / 输入法之上，横竖屏和小屏都不被盖住。
                // 遮罩仍铺满整个窗口（background 在 padding 之前）；面板宽高按安全区后的可用尺寸计算。
                .windowInsetsPadding(WindowInsets.safeDrawing)
                // 点遮罩关闭；面板内部自己消费点击（见下），所以点面板不会关。
                .foliaTap { if (!closeDisabled) onDismissRequest() },
        ) {
            val panelWidth = minOf(size.width, (maxWidth - 32.dp).coerceAtLeast(0.dp))
            val panelMaxHeight = minOf(720.dp, (maxHeight - 32.dp).coerceAtLeast(0.dp))
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Column(
                    modifier = modifier
                        .width(panelWidth)
                        .heightIn(max = panelMaxHeight)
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
                        .foliaTap { }
                        .focusRequester(focusRequester)
                        .focusable(),
                ) {
                    // ---- 头部 ----
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 24.dp, end = 16.dp, top = 16.dp),
                        verticalAlignment = Alignment.Top,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = title,
                                color = colors.primary,
                                fontSize = 16.sp,
                                lineHeight = 32.sp,
                                fontWeight = FontWeight.SemiBold,
                            )
                            if (subtitle != null) {
                                Text(
                                    text = subtitle,
                                    color = colors.textSecondary,
                                    fontSize = 12.sp,
                                    lineHeight = 18.sp,
                                    modifier = Modifier.padding(top = 2.dp),
                                )
                            }
                        }
                        if (headerActions != null) {
                            Box(
                                modifier = Modifier.heightIn(min = 32.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                headerActions()
                            }
                        }
                        Box(
                            modifier = Modifier
                                .size(32.dp)
                                .alpha(if (closeDisabled) 0.40f else 1f)
                                .clip(RoundedCornerShape(8.dp))
                                .foliaClickable { if (!closeDisabled) onDismissRequest() }
                                .semantics {
                                    role = Role.Button
                                    contentDescription = if (closeDisabled) {
                                        closeDisabledTitle ?: closeLabel
                                    } else {
                                        closeLabel
                                    }
                                },
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                imageVector = FoliaIcons.Close,
                                contentDescription = null,
                                tint = colors.textSecondary,
                                modifier = Modifier.size(16.dp),
                            )
                        }
                    }

                    // ---- 正文 ----
                    Column(
                        modifier = Modifier
                            .weight(1f, fill = fill)
                            .then(
                                if (fill) {
                                    Modifier
                                } else {
                                    Modifier.verticalScroll(rememberScrollState())
                                },
                            )
                            .padding(
                                start = 24.dp,
                                end = 24.dp,
                                top = 4.dp,
                                bottom = if (size == FoliaSheetSize.S) 12.dp else 16.dp,
                            ),
                        content = content,
                    )

                    // ---- 底部 ----
                    if (footer != null || footerNote != null) {
                        if (size != FoliaSheetSize.S) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(1.dp)
                                    .background(colors.line),
                            )
                        }
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(
                                    start = 16.dp,
                                    end = 16.dp,
                                    top = if (size == FoliaSheetSize.S) 4.dp else 12.dp,
                                    bottom = 16.dp,
                                ),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            if (footerNote != null) {
                                Box(modifier = Modifier.weight(1f)) { footerNote() }
                            } else {
                                Spacer(Modifier.weight(1f))
                            }
                            if (footer != null) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    footer()
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    // 打开时把焦点交给面板（autoFocus=false 时由调用方自己指定初始焦点）。
    LaunchedEffect(Unit) {
        if (autoFocus) runCatching { focusRequester.requestFocus() }
    }
}

/**
 * 带标题 / 描述 / 内容的弹窗（对应 major `ThemedDialog.tsx`）。尺寸默认 s（400 宽）。
 */
@Composable
fun FoliaThemedDialog(
    open: Boolean,
    onDismissRequest: () -> Unit,
    title: String,
    modifier: Modifier = Modifier,
    description: String? = null,
    size: FoliaSheetSize = FoliaSheetSize.S,
    fill: Boolean = false,
    closeDisabled: Boolean = false,
    closeDisabledTitle: String? = null,
    headerActions: (@Composable () -> Unit)? = null,
    footer: (@Composable () -> Unit)? = null,
    footerNote: (@Composable () -> Unit)? = null,
    autoFocus: Boolean = true,
    content: @Composable ColumnScope.() -> Unit = {},
) {
    FoliaSheet(
        open = open,
        onDismissRequest = onDismissRequest,
        title = title,
        modifier = modifier,
        headerActions = headerActions,
        size = size,
        fill = fill,
        footer = footer,
        footerNote = footerNote,
        closeDisabled = closeDisabled,
        closeDisabledTitle = closeDisabledTitle,
        autoFocus = autoFocus,
    ) {
        if (description != null) {
            Text(
                text = description,
                color = FoliaTheme.colors.textSecondary,
                fontSize = 13.sp,
                lineHeight = 21.sp,
                modifier = Modifier.padding(bottom = 14.dp),
            )
        }
        content()
    }
}

/** 弹窗底部按钮（对应 major `SheetButton`）：高 32、圆角 8、左右 12、13sp、禁用 .40、按压 .97。 */
@Composable
fun FoliaSheetButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    variant: FoliaSheetButtonVariant = FoliaSheetButtonVariant.Fill,
    enabled: Boolean = true,
    focusRequester: FocusRequester? = null,
) {
    val colors = FoliaTheme.colors
    val container = when (variant) {
        FoliaSheetButtonVariant.Fill -> colors.fill
        FoliaSheetButtonVariant.Primary -> colors.accent
        FoliaSheetButtonVariant.Danger -> colors.error
    }
    val contentColor = when (variant) {
        FoliaSheetButtonVariant.Fill -> colors.primary
        FoliaSheetButtonVariant.Primary -> colors.onAccent
        FoliaSheetButtonVariant.Danger -> if (colors.isDark) Color(0xFF1B1012) else Color.White
    }
    Box(
        modifier = modifier
            .then(if (focusRequester != null) Modifier.focusRequester(focusRequester) else Modifier)
            .height(32.dp)
            .alpha(if (enabled) 1f else 0.40f)
            .clip(RoundedCornerShape(8.dp))
            .background(container)
            .foliaClickable(enabled = enabled, onClick = onClick)
            .semantics { role = Role.Button }
            .padding(horizontal = 12.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            color = contentColor,
            fontSize = 13.sp,
            lineHeight = 18.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
        )
    }
}

/**
 * 确认弹窗（对应 major `ConfirmDialog.tsx`）：`s` 宽；取消 + 确认（danger 时红底，初始焦点落在取消）。
 */
@Composable
fun FoliaConfirmDialog(
    open: Boolean,
    title: String,
    onConfirm: () -> Unit,
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier,
    description: String? = null,
    confirmText: String = "确认",
    cancelText: String = "取消",
    danger: Boolean = false,
    closeDisabled: Boolean = false,
) {
    val cancelFocus = remember { FocusRequester() }
    val confirmFocus = remember { FocusRequester() }
    LaunchedEffect(open) {
        if (open) {
            runCatching {
                (if (danger) cancelFocus else confirmFocus).requestFocus()
            }
        }
    }
    FoliaThemedDialog(
        open = open,
        onDismissRequest = onDismissRequest,
        title = title,
        modifier = modifier,
        description = description,
        size = FoliaSheetSize.S,
        closeDisabled = closeDisabled,
        autoFocus = false,
        footer = {
            FoliaSheetButton(
                text = cancelText,
                onClick = onDismissRequest,
                enabled = !closeDisabled,
                focusRequester = cancelFocus,
            )
            FoliaSheetButton(
                text = confirmText,
                onClick = onConfirm,
                variant = if (danger) FoliaSheetButtonVariant.Danger else FoliaSheetButtonVariant.Primary,
                enabled = !closeDisabled,
                focusRequester = confirmFocus,
            )
        },
    )
}

/**
 * 单行输入弹窗（对应 major `TextInputDialog.tsx`）：
 * 输入框高 36、自动聚焦、Enter 提交、空串不提交、提交中禁用按钮与关闭；`onConfirm` 返回后才关闭。
 */
@Composable
fun FoliaTextInputDialog(
    open: Boolean,
    title: String,
    initialValue: String = "",
    onConfirm: suspend (String) -> Unit,
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier,
    description: String? = null,
    placeholder: String = "",
    confirmLabel: String = "保存",
    cancelLabel: String = "取消",
) {
    var value by remember { mutableStateOf(initialValue) }
    var submitting by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val fieldFocus = remember { FocusRequester() }
    val trimmed = value.trim()

    LaunchedEffect(open) {
        if (open) {
            value = initialValue
            submitting = false
            runCatching { fieldFocus.requestFocus() }
        }
    }

    fun submit() {
        if (submitting || trimmed.isEmpty()) return
        submitting = true
        scope.launch {
            try {
                onConfirm(trimmed)
                onDismissRequest()
            } finally {
                submitting = false
            }
        }
    }

    FoliaThemedDialog(
        open = open,
        onDismissRequest = onDismissRequest,
        title = title,
        modifier = modifier,
        description = description,
        size = FoliaSheetSize.S,
        closeDisabled = submitting,
        autoFocus = false,
        footer = {
            FoliaSheetButton(
                text = cancelLabel,
                onClick = onDismissRequest,
                enabled = !submitting,
            )
            FoliaSheetButton(
                text = confirmLabel,
                onClick = { submit() },
                variant = FoliaSheetButtonVariant.Primary,
                enabled = !submitting && trimmed.isNotEmpty(),
            )
        },
    ) {
        FoliaTextField(
            value = value,
            onValueChange = { value = it },
            modifier = Modifier.fillMaxWidth(),
            placeholder = placeholder,
            enabled = !submitting,
            height = 36.dp,
            onDone = { submit() },
            contentDescription = title,
            focusRequester = fieldFocus,
        )
    }
}
