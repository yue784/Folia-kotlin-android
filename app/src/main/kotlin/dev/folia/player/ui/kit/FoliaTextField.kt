package dev.folia.player.ui.kit

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.folia.player.ui.theme.FoliaRadius
import dev.folia.player.ui.theme.FoliaTheme

/**
 * 设计系统的单行输入框（对应 major `settings/kit/TextField.tsx`）。
 *
 * 表面：高 32、圆角 8、底 `fill`、1px 透明边框（聚焦换 accent）、13px、左右 10；
 * placeholder 用 `t3`；禁用整体 .40；密码用 [PasswordVisualTransformation]。
 * 标签可选（旧调用仍传 label，画在输入框上方 12sp）；新代码建议由 Row/调用方给标签。
 *
 * 兼容 major 的提交语义：传 [onCommit] 时，离开焦点或 IME Done 才提交一次（值未改不提交、
 * 外部改值不提交）。输入法组词期间 Enter 不会误触发提交（用 ImeAction.Done 而非 keyCode 229）。
 */
@Composable
fun FoliaTextField(
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    label: String? = null,
    placeholder: String = "",
    isPassword: Boolean = false,
    enabled: Boolean = true,
    keyboardType: KeyboardType = KeyboardType.Text,
    singleLine: Boolean = true,
    height: Dp = 32.dp,
    onCommit: (() -> Unit)? = null,
    /** IME 完成/回车时总是触发（不要求值改过）；弹窗提交用它。 */
    onDone: (() -> Unit)? = null,
    leadingIcon: ImageVector? = null,
    imeAction: ImeAction = if (onCommit != null || onDone != null) ImeAction.Done else ImeAction.Default,
    contentDescription: String? = null,
    focusRequester: FocusRequester? = null,
) {
    val colors = FoliaTheme.colors
    val shape = RoundedCornerShape(FoliaRadius.md)
    val focusManager = LocalFocusManager.current
    var focused by remember { mutableStateOf(false) }
    // onCommit：记下进入时的值；只有用户在这之后改过且值不同才提交一次。
    var baseline by remember { mutableStateOf(value) }
    var typed by remember { mutableStateOf(false) }

    fun finish() {
        if (onCommit != null && typed && baseline != value) {
            baseline = value
            typed = false
            onCommit()
        }
    }

    Column(modifier = modifier.fillMaxWidth()) {
        if (label != null) {
            Text(
                text = label,
                color = colors.textSecondary,
                fontSize = 12.sp,
                lineHeight = 18.sp,
                modifier = Modifier.padding(bottom = 6.dp),
            )
        }
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .then(if (singleLine) Modifier.height(height) else Modifier.heightIn(min = height))
                .alpha(if (enabled) 1f else 0.40f)
                .clip(shape)
                .background(colors.fill)
                .border(1.dp, if (focused) colors.accent else Color.Transparent, shape)
                .padding(horizontal = 10.dp, vertical = if (singleLine) 0.dp else 6.dp),
            contentAlignment = if (singleLine) Alignment.CenterStart else Alignment.TopStart,
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (leadingIcon != null) {
                    Icon(
                        imageVector = leadingIcon,
                        contentDescription = null,
                        tint = colors.textTertiary,
                        modifier = Modifier.size(14.dp),
                    )
                    Spacer(Modifier.width(6.dp))
                }
                Box(modifier = Modifier.weight(1f)) {
                    if (value.isEmpty() && placeholder.isNotEmpty()) {
                        Text(
                            text = placeholder,
                            color = colors.textTertiary,
                            fontSize = 13.sp,
                            lineHeight = 18.sp,
                            maxLines = 1,
                        )
                    }
                    BasicTextField(
                        value = value,
                        onValueChange = {
                            typed = true
                            onValueChange(it)
                        },
                        enabled = enabled,
                        singleLine = singleLine,
                        textStyle = TextStyle(
                            color = colors.primary,
                            fontSize = 13.sp,
                            lineHeight = 18.sp,
                        ),
                        cursorBrush = SolidColor(colors.accent),
                        visualTransformation = if (isPassword) {
                            PasswordVisualTransformation()
                        } else {
                            VisualTransformation.None
                        },
                        keyboardOptions = KeyboardOptions(keyboardType = keyboardType, imeAction = imeAction),
                        keyboardActions = KeyboardActions(
                            onDone = {
                                onDone?.invoke()
                                finish()
                                focusManager.clearFocus()
                            },
                            onGo = {
                                onDone?.invoke()
                                finish()
                                focusManager.clearFocus()
                            },
                            onSend = {
                                onDone?.invoke()
                                finish()
                                focusManager.clearFocus()
                            },
                            onSearch = {
                                onDone?.invoke()
                                finish()
                                focusManager.clearFocus()
                            },
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .then(
                                if (focusRequester != null) {
                                    Modifier.focusRequester(focusRequester)
                                } else {
                                    Modifier
                                },
                            )
                            .onFocusChanged { state ->
                                if (state.isFocused && !focused) {
                                    // 进入焦点：以上一次已提交的值为基准，重新开始一次编辑。
                                    baseline = value
                                    typed = false
                                }
                                if (focused && !state.isFocused) {
                                    finish()
                                }
                                focused = state.isFocused
                            }
                            .then(
                                if (contentDescription != null) {
                                    Modifier.semantics { this.contentDescription = contentDescription }
                                } else {
                                    Modifier
                                },
                            ),
                    )
                }
            }
        }
    }
}
