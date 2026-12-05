package dev.folia.player.ui.feature.home

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.folia.player.state.home.HomeTab
import dev.folia.player.ui.kit.foliaClickable
import dev.folia.player.ui.theme.FoliaRadius
import dev.folia.player.ui.theme.FoliaSpacing
import dev.folia.player.ui.theme.FoliaTheme
import dev.folia.player.ui.theme.FoliaType

/**
 * 首页页头（Grid3D.tsx:408-825）：
 * 三等分布局（左标题+设置钮 / 中一级页签胶囊 / 右搜索框），py-8 px-4。
 * 紧凑档推拉门 / 页签菜单 / 扫描气泡是桌面窗口行为，移动端不适用（差异表 H4）。
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun HomeHeader(
    activeTab: HomeTab,
    onTabSelected: (HomeTab) -> Unit,
    searchQuery: String,
    onSearchQueryChange: (String) -> Unit,
    onSearchSubmit: () -> Unit,
    onOpenSettings: () -> Unit,
    /** 命令面板（长按标题打开）：触屏没有 Cmd+K，标题是最稳的隐藏入口。 */
    onOpenCommands: () -> Unit = {},
    /** 已登录的账号；null = 游客，入口显示「登录」。 */
    authUser: dev.folia.domain.model.OnlineAuthUser? = null,
    /** 点账号胶囊：打开扫码登录窗口（sonnet `SwitcherPill` 的唯一动作）。 */
    onOpenLogin: () -> Unit = {},
    /** 平台支持扫码登录时才画入口；不支持就整块不出现，不画一个点了没反应的按钮。 */
    showAccount: Boolean = true,
    modifier: Modifier = Modifier,
    /** 媒体库扫描中（契约 21 号 §1.4 的进度环；原型是百分比 conic-gradient，这里用不定长弧）。 */
    scanning: Boolean = false,
) {
    val colors = FoliaTheme.colors
    val isDaylight = !colors.isDark
    // 移动端两行布局（差异表 H4）：PC 三等分单行在手机宽度下会把页签挤扁（"本地"截断成"…"），
    // 第一行放标题+设置+搜索，第二行页签独占整行居中。
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = FoliaSpacing.lg, vertical = FoliaSpacing.xxl),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            // 左：标题 + 设置钮（PC text-2xl bold opacity-90；图标 20px）
            Text(
                text = "Folia",
                color = colors.primary.copy(alpha = 0.9f),
                fontSize = FoliaType.homeTitle,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.combinedClickable(
                    onClick = {},
                    onLongClick = onOpenCommands,
                ),
            )
            Icon(
                imageVector = Icons.Filled.Settings,
                contentDescription = "设置",
                tint = colors.primary.copy(alpha = 0.9f),
                modifier = Modifier
                    .padding(start = FoliaSpacing.lg)
                    .size(FoliaSizeSettings.icon)
                    .clip(FoliaRadius.pill)
                    .foliaClickable(onClick = onOpenSettings)
                    .padding(FoliaSizeSettings.iconInner),
            )

            // 扫描进度环：真正在扫时才出现，转一圈 1.1s（契约 21 号 §1.4）。
            if (scanning) {
                ScanningRing()
            }

            Spacer(Modifier.size(FoliaSpacing.md))

            // 右：搜索框。
            // 宽度按 Grid3D.tsx 的 `w-full md:w-56` 走：手机上是**弹性全宽**，桌面档才固定 224。
            // 这里没有桌面档（单栏手机布局），所以取 weight —— 页头还多了账号胶囊，
            // 写死 224 会把整行挤出屏幕。
            HomeSearchField(
                query = searchQuery,
                onQueryChange = onSearchQueryChange,
                onSubmit = onSearchSubmit,
                placeholder = if (activeTab == HomeTab.LOCAL) "搜索本地歌曲..." else "搜索歌单...",
                rest = if (isDaylight) colors.primary.copy(alpha = 0.05f) else Color.White.copy(alpha = 0.05f),
                focused = if (isDaylight) colors.primary.copy(alpha = 0.1f) else Color.White.copy(alpha = 0.1f),
                modifier = Modifier.weight(1f),
            )

            if (showAccount) {
                Spacer(Modifier.size(FoliaSpacing.sm))

                // 账号入口（SwitcherPill）：未登录画平台记号 + 「登录」，登录后画头像 + 昵称。
                dev.folia.player.ui.auth.HomeAccountPill(
                    user = authUser,
                    onOpenLogin = onOpenLogin,
                )
            }
        }

        // 第二行：一级页签胶囊独占整行
        Box(
            Modifier
                .fillMaxWidth()
                .padding(top = FoliaSpacing.md),
            contentAlignment = Alignment.Center,
        ) {
            HomeTabBar(active = activeTab, onSelect = onTabSelected)
        }
    }
}

/** 扫描进度环：不定长弧（90°）+ 1.1s 匀速旋转（契约 21 号 §1.4 的 conic-gradient 进度环）。 */
@Composable
private fun ScanningRing() {
    val colors = FoliaTheme.colors
    val transition = rememberInfiniteTransition(label = "scanning")
    val angle by transition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1100, easing = LinearEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "scanningAngle",
    )
    Box(
        modifier = Modifier
            .padding(start = FoliaSpacing.md)
            .size(20.dp)
            .graphicsLayer { rotationZ = angle },
        contentAlignment = Alignment.Center,
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            drawArc(
                color = colors.accent,
                startAngle = -90f,
                sweepAngle = 90f,
                useCenter = false,
                style = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round),
            )
        }
    }
}

/** 页头图标尺寸（PC Settings size={20} + p-2 热区）。 */
private object FoliaSizeSettings {
    val icon = 36.dp
    val iconInner = 8.dp
    val iconGlyph = 20.dp
}

@Composable
private fun HomeSearchField(
    query: String,
    onQueryChange: (String) -> Unit,
    onSubmit: () -> Unit,
    placeholder: String,
    rest: Color,
    focused: Color,
    modifier: Modifier = Modifier,
) {
    val colors = FoliaTheme.colors
    BasicTextField(
        value = query,
        onValueChange = onQueryChange,
        singleLine = true,
        textStyle = TextStyle(color = colors.primary, fontSize = FoliaType.rowEmphasis),
        cursorBrush = SolidColor(colors.primary),
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        keyboardActions = KeyboardActions(onSearch = { onSubmit() }),
        decorationBox = { inner ->
            Row(
                Modifier
                    .fillMaxWidth()
                    .clip(FoliaRadius.pill)
                    .background(rest)
                    .border(1.dp, colors.line, FoliaRadius.pill)
                    .padding(horizontal = FoliaSpacing.lg, vertical = FoliaSpacing.sm),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    imageVector = Icons.Filled.Search,
                    contentDescription = null,
                    tint = colors.primary.copy(alpha = 0.4f),
                    modifier = Modifier.size(FoliaSizeSettings.iconGlyph),
                )
                Box(Modifier.padding(start = FoliaSpacing.md)) {
                    if (query.isEmpty()) {
                        Text(
                            text = placeholder,
                            color = colors.primary.copy(alpha = 0.4f),
                            fontSize = FoliaType.rowEmphasis,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    inner()
                }
            }
        },
        modifier = modifier,
    )
}
