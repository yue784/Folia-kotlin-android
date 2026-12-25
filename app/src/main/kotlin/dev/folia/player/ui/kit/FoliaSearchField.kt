package dev.folia.player.ui.kit

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Icon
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
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.folia.player.ui.icons.FoliaIcons
import dev.folia.player.ui.theme.FoliaTheme

/**
 * 网格页头 / 集合过滤用的玻璃胶囊搜索框（对应 major 首页的
 * `rounded-full py-2 pl-10 pr-4 text-sm` 输入框与 `HomeSearchHistory` 的锚点）。
 *
 * 与设置页的 [FoliaTextField] 分开：设置输入框是 32dp、圆角 8、实底；网格搜索是
 * 40dp、整圆、半透明底 + 发丝边、前置放大镜。上游本来就有两套形态，硬合并会两头都不像。
 *
 * - [onFocusChange] 给搜索历史面板用（聚焦展开、失焦收起由调用方结合面板点击判断）；
 * - [loading] 时前置放大镜换成旋转指示；
 * - [leadingIcon] 可换成返回箭头（紧凑档搜索层）；
 * - [trailing] 留给清空 / 收起按钮（首页紧凑搜索层）；不存在时为空；
 * - [onSubmit] 对应 IME Search / 点放大镜；[autoFocus] 用于紧凑搜索层展开后直接聚焦。
 */
@Composable
fun FoliaSearchField(
    value: String,
    onValueChange: (String) -> Unit,
    onSubmit: () -> Unit,
    modifier: Modifier = Modifier,
    placeholder: String = "",
    onFocusChange: ((Boolean) -> Unit)? = null,
    onLeadingClick: (() -> Unit)? = null,
    loading: Boolean = false,
    leadingIcon: ImageVector = FoliaIcons.Search,
    trailing: (@Composable () -> Unit)? = null,
    enabled: Boolean = true,
    height: Dp = 40.dp,
    fontSize: TextUnit = 14.sp,
    leadingIconSize: Dp = 16.dp,
    container: Color? = null,
    border: Color? = null,
    focusedBorder: Color? = null,
    autoFocus: Boolean = false,
    focusRequester: FocusRequester? = null,
    contentDescription: String? = null,
) {
    val colors = FoliaTheme.colors
    val shape = RoundedCornerShape(percent = 50)
    val restContainer = container ?: colors.primary.copy(alpha = 0.05f)
    val restBorder = border ?: colors.primary.copy(alpha = 0.10f)
    val activeBorder = focusedBorder ?: colors.primary.copy(alpha = 0.20f)
    val focusManager = LocalFocusManager.current
    var focused by remember { mutableStateOf(false) }
    val fallbackRequester = remember { FocusRequester() }
    val requester = focusRequester ?: fallbackRequester
    LaunchedEffect(autoFocus) {
        if (autoFocus) {
            runCatching { requester.requestFocus() }
        }
    }
    BasicTextField(
        value = value,
        onValueChange = onValueChange,
        enabled = enabled,
        singleLine = true,
        textStyle = TextStyle(color = colors.primary, fontSize = fontSize),
        cursorBrush = SolidColor(colors.accent),
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        keyboardActions = KeyboardActions(onSearch = {
            onSubmit()
            focusManager.clearFocus()
        }),
        modifier = modifier
            .fillMaxWidth()
            .height(height)
            .focusRequester(requester)
            .onFocusChanged {
                if (focused != it.isFocused) {
                    focused = it.isFocused
                    onFocusChange?.invoke(it.isFocused)
                }
            },
        decorationBox = { inner ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(height)
                    .clip(shape)
                    .background(restContainer)
                    .border(1.dp, if (focused) activeBorder else restBorder, shape)
                    .padding(horizontal = if (trailing == null) 14.dp else 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                val leadingClick = onLeadingClick
                val leadingModifier = if (leadingClick != null) {
                    Modifier
                        .size(28.dp)
                        .foliaClickable(enabled = enabled, onClick = leadingClick)
                } else {
                    Modifier.size(28.dp)
                }
                Box(leadingModifier, contentAlignment = Alignment.Center) {
                    when {
                        loading -> FoliaSpinner(
                            size = leadingIconSize,
                            strokeWidth = 1.5.dp,
                            color = colors.primary.copy(alpha = 0.4f),
                        )
                        else -> Icon(
                            imageVector = leadingIcon,
                            contentDescription = contentDescription,
                            tint = colors.primary.copy(alpha = 0.4f),
                            modifier = Modifier.size(leadingIconSize),
                        )
                    }
                }
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .padding(start = 4.dp),
                ) {
                    if (value.isEmpty() && placeholder.isNotEmpty()) {
                        Text(
                            text = placeholder,
                            color = colors.primary.copy(alpha = 0.4f),
                            fontSize = fontSize,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    inner()
                }
                if (trailing != null) {
                    Row(
                        modifier = Modifier.padding(start = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        trailing()
                    }
                }
            }
        },
    )
}
