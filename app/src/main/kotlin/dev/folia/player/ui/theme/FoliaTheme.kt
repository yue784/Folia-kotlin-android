package dev.folia.player.ui.theme

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import kotlinx.coroutines.delay
import dev.folia.domain.model.FoliaTheme as DomainFoliaTheme
import dev.folia.domain.model.ThemeColorMath
import dev.folia.domain.model.ThemeMode
import dev.folia.domain.model.DualTheme
import dev.folia.domain.model.WordColor
import dev.folia.domain.model.forMode

/** 运行时颜色 Token 注入点：UI 只读 `FoliaTheme.colors.*`，不直接构造颜色。 */
val LocalFoliaColors = staticCompositionLocalOf { FoliaColors.from(DomainFoliaTheme.MIDNIGHT) }

/**
 * 当前生效主题的词色表（主题的 `wordColors`，与上游一致）。
 *
 * 播放页歌词通过参数显式传入；队列拼贴 / 电台卡 / 歌词墙这类复用 `FoliaTheme` 的 Composable
 * 没有主题参数，从 composition local 读取，保证同一份词色在所有歌词表面生效。
 */
val LocalFoliaWordColors = staticCompositionLocalOf { emptyList<WordColor>() }

/** 供 Composable 内便捷读取（等价于 LocalFoliaColors.current）。 */
object FoliaTheme {
    val colors: FoliaColors
        @Composable
        @ReadOnlyComposable
        get() = LocalFoliaColors.current
}

/** 按模式解析出实际生效的主题数据。SYSTEM 时跟系统深浅。 */
@Composable
fun resolveTheme(mode: ThemeMode): DomainFoliaTheme {
    val systemDark = isSystemInDarkTheme()
    val dark = when (mode) {
        ThemeMode.SYSTEM -> systemDark
        ThemeMode.DARK -> true
        ThemeMode.LIGHT -> false
    }
    return if (dark) DomainFoliaTheme.MIDNIGHT else DomainFoliaTheme.DAYLIGHT
}

/**
 * 把 domain 主题投影成 Material3 色方案——只服务 Material3 内置组件（Slider / TextField / Dialog）。
 * 我们自己的组件一律读 [FoliaTheme.colors]，不读 MaterialTheme.colorScheme，避免两套语义打架。
 */
private fun schemeFor(colors: FoliaColors): ColorScheme {
    val base = if (colors.isDark) {
        darkColorScheme(primary = colors.accent)
    } else {
        lightColorScheme(primary = colors.accent)
    }
    // 用补间中的颜色构造，Material3 内置组件（Slider / TextField / Dialog）才和
    // 自研组件同步渐变；直接给目标主题会让它们在切换瞬间跳色。
    return base.copy(
        primary = colors.accent,
        onPrimary = colors.onAccent,
        secondary = colors.secondary,
        onSecondary = colors.primary,
        background = colors.background,
        onBackground = colors.primary,
        surface = colors.surface,
        onSurface = colors.primary,
        surfaceVariant = colors.surfaceVariant,
        onSurfaceVariant = colors.primary.copy(alpha = 0.6f),
        outline = colors.outline,
        outlineVariant = colors.outline,
    )
}

/**
 * 把 [target] 的每一档颜色补间过去（sonnet AppShell 的 `transition-colors duration-500`）。
 *
 * 主题切换只发生在设置里，频率极低；25 条颜色动画在 500ms 内驱动一次重组，代价可以忽略。
 * 「降低动态效果」时由调用方跳过（直接给目标色），与全站动效开关一致。
 */
/** 主题整体过渡时长（sonnet `transition-colors duration-500`，略放缓到 600 更柔和）。 */
private const val THEME_FADE_MILLIS = 600

/** 单档颜色的补间（主题切换用）。 */
@Composable
private fun fadeTo(value: Color, label: String): Color =
    animateColorAsState(
        targetValue = value,
        animationSpec = tween(durationMillis = THEME_FADE_MILLIS, easing = FastOutSlowInEasing),
        label = label,
    ).value

/**
 * 深/浅**分支标记**的翻转时机（不是颜色本身）。
 *
 * 全站有 20 多处 `if (colors.isDark) 深色玻璃 else 浅色玻璃`、纹理浓度、投影强度。
 * 这些是选型而不是插值，没办法补间：如果让它在切换第一帧就翻，视觉上会「先闪一下
 * 另一套玻璃，再等背景慢慢变」——这就是用户说的「黑白切换太生硬」。
 *
 * 做法：等颜色过渡走到半程（背景已到中间调）再翻，突变幅度被前后渐变接住；
 * 往回切时同理。降动效模式直接翻（此时本来就不该有过渡）。
 */
@Composable
private fun rememberDarkBranch(target: Boolean): Boolean {
    val reduced = LocalReducedMotion.current
    var branch by remember { mutableStateOf(target) }
    LaunchedEffect(target, reduced) {
        if (branch == target) return@LaunchedEffect
        if (reduced) {
            branch = target
            return@LaunchedEffect
        }
        delay(THEME_FADE_MILLIS / 2L)
        branch = target
    }
    return branch
}

@Composable
private fun animatedFoliaColors(target: FoliaColors): FoliaColors {
    return FoliaColors(
        background = fadeTo(target.background, "bg"),
        surface = fadeTo(target.surface, "surface"),
        surfaceVariant = fadeTo(target.surfaceVariant, "surfaceVariant"),
        primary = fadeTo(target.primary, "primary"),
        onSurface = fadeTo(target.onSurface, "onSurface"),
        accent = fadeTo(target.accent, "accent"),
        secondary = fadeTo(target.secondary, "secondary"),
        outline = fadeTo(target.outline, "outline"),
        onAccent = fadeTo(target.onAccent, "onAccent"),
        window = fadeTo(target.window, "window"),
        side = fadeTo(target.side, "side"),
        card = fadeTo(target.card, "card"),
        menu = fadeTo(target.menu, "menu"),
        raise = fadeTo(target.raise, "raise"),
        knob = fadeTo(target.knob, "knob"),
        preview = fadeTo(target.preview, "preview"),
        ok = fadeTo(target.ok, "ok"),
        warn = fadeTo(target.warn, "warn"),
        error = fadeTo(target.error, "error"),
        textSecondary = fadeTo(target.textSecondary, "textSecondary"),
        textTertiary = fadeTo(target.textTertiary, "textTertiary"),
        line = fadeTo(target.line, "line"),
        line2 = fadeTo(target.line2, "line2"),
        fill = fadeTo(target.fill, "fill"),
        fill2 = fadeTo(target.fill2, "fill2"),
        track = fadeTo(target.track, "track"),
        coverPlaceholder = fadeTo(target.coverPlaceholder, "coverPlaceholder"),
        // 分支标记不过渡：与 sonnet 一致（CSS 只过渡颜色属性，isDark 立刻生效）。
        isDark = target.isDark,
    )
}

/**
 * Folia 主题外壳：提供 FoliaColors + MaterialTheme。
 *
 * [accentHex] 是「按歌曲自动切换主题」生成的强调色（`#RRGGBB`）。它只覆盖本帧的 accent，
 * 不影响持久化的主题模式；null 时原样使用内置主题。
 */
@Composable
fun FoliaThemeRoot(
    mode: ThemeMode,
    accentHex: String? = null,
    dualTheme: DualTheme? = null,
    content: @Composable () -> Unit,
) {
    val base = resolveTheme(mode)
    // 自定义 / 歌曲生成（封面取色）的双主题覆盖内置主题：按当前解析出的明暗选 light / dark；
    // 没有双主题时才退回内置主题 + 强调色覆盖（旧的封面取色路径）。
    val theme = androidx.compose.runtime.remember(base, accentHex, dualTheme) {
        if (dualTheme != null) {
            dualTheme.forMode(isDark = base.isDark, id = dualTheme.light.provider.lowercase())
        } else if (accentHex == null) {
            base
        } else {
            runCatching {
                val rgb = ThemeColorMath.parse(accentHex)
                base.copy(accent = 0xFF000000L or (rgb.toLong() and 0xFFFFFFL))
            }.getOrDefault(base)
        }
    }
    val target = FoliaColors.from(theme)
    // 主题切换的颜色过渡（契约 12 §1.2）；降低动态效果时直接换色。
    val animated = if (LocalReducedMotion.current) target else animatedFoliaColors(target)
    // 深/浅选型标记晚半程翻，避免「先闪一套玻璃、再慢慢变色」。
    val branchDark = rememberDarkBranch(target.isDark)
    val colors = if (animated.isDark == branchDark) animated else animated.copy(isDark = branchDark)
    androidx.compose.runtime.CompositionLocalProvider(
        LocalFoliaColors provides colors,
        LocalFoliaWordColors provides theme.wordColors,
    ) {
        MaterialTheme(colorScheme = schemeFor(colors), content = content)
    }
}
