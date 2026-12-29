package dev.folia.player.ui.theme

import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import dev.folia.player.ui.feature.hexgrid.geometry.HexWallMotion
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * 网格主题（Grid suite）动效真源：参数全部逐条取自 `chthollyphile/folia-major` v0.8.6。
 *
 * 相机/惯性物理在 `ui/feature/hexgrid/geometry/HexWallMotion.kt`（纯 Kotlin），
 * 转场曲线与时长在 `domain/model/GridMorph.kt`；这里只放 Compose 侧共用的
 * 曲线、时长与各组面板/浮层的进出场过渡，供首页、集合、歌手、目录共用，
 * 避免各屏各写一份 350ms / 180ms 的近似值。
 */
object FoliaGridMotion {
    /** `gridSearchPanelMotion.ts` / `GridView.tsx:1879` / `GridMap.tsx:1101`：`[0.16, 1, 0.3, 1]`。 */
    val panelEase = CubicBezierEasing(0.16f, 1f, 0.3f, 1f)

    /** `morphFlyIn.ts` / `morphFlight.ts`：`[0.32, 0.72, 0, 1]`。 */
    val flightEase = CubicBezierEasing(0.32f, 0.72f, 0f, 1f)

    /** `GridView.tsx:1201` 普通卡片入场：`[0.22, 1, 0.36, 1]`。 */
    val cardEnterEase = CubicBezierEasing(0.22f, 1f, 0.36f, 1f)

    /** `GridView.tsx:1195` 卡片退场：`[0.4, 0, 0.2, 1]`。 */
    val cardExitEase = CubicBezierEasing(0.4f, 0f, 0.2f, 1f)

    /** `GridView.tsx:222` 曲目移除：`[0.22, 0.8, 0.24, 1]`。 */
    val trackRemovalEase = CubicBezierEasing(0.22f, 0.8f, 0.24f, 1f)

    /** `collectionMorphStore.ts:251` 页面退出：`[0.4, 0, 1, 1]`。 */
    val pageExitEase = CubicBezierEasing(0.4f, 0f, 1f, 1f)

    /** 页面进入（`GridView.tsx:1645` 无 transition 的 Framer 默认 easeInOut）。 */
    val pageEnterEase = CubicBezierEasing(0.42f, 0f, 0.58f, 1f)

    /** `standInHandover.ts` 替身翻出：`[0.4, 0, 1, 1]`。 */
    val turnAwayEase = CubicBezierEasing(0.4f, 0f, 1f, 1f)

    /** CSS `ease-out`（`standInHandover.ts` 淡出、`ArtistGridView.tsx:1108` 简介 opacity）。 */
    val easeOut = CubicBezierEasing(0f, 0f, 0.58f, 1f)

    /** `GridView.tsx:1879` / `GridMap.tsx:1101` Cut-in 信息面板与侧栏：350ms、±60px、scale 0.95。 */
    const val PANEL_MS = 350
    const val PANEL_SLIDE_PX = 60
    const val PANEL_INITIAL_SCALE = 0.95f

    /** `gridSearchPanelMotion.ts` 过滤搜索浮层：340ms、y −64→0、退出 y −32。 */
    const val SEARCH_PANEL_MS = 340
    const val SEARCH_PANEL_ENTER_Y_PX = -64
    const val SEARCH_PANEL_EXIT_Y_PX = -32

    /** `Grid3D.tsx:626` 紧凑档组名切换：160ms easeOut、y ±8；气泡 y ±6。 */
    const val HEADER_MS = 160

    /** `GridViewTabs.tsx:103` 激活项文字淡入：180ms、延迟 60ms；`Grid3DHomeTabs.tsx:52` 文字色 300ms。 */
    const val TAB_LABEL_MS = 180
    const val TAB_LABEL_DELAY_MS = 60
    const val TAB_TEXT_COLOR_MS = 300

    /** `GridViewTabs.tsx:41` / `Grid3DHomeTabs.tsx:58` 的 spring(460, 36, 0.9) 换算成 Compose 参数。 */
    val tabSpringDampingRatio: Float = HexWallMotion.TAB_SPRING_DAMPING /
        (2f * sqrt(HexWallMotion.TAB_SPRING_STIFFNESS * HexWallMotion.TAB_SPRING_MASS))
    val tabSpringStiffness: Float = HexWallMotion.TAB_SPRING_STIFFNESS / HexWallMotion.TAB_SPRING_MASS

    private fun <T> panelSpec(): FiniteAnimationSpec<T> = tween(PANEL_MS, easing = panelEase)

    /** CSS px 与 1dp 的换算（08 号规范 1 CSS px = 1 dp），避免在高密度屏把 60dp 缩成 20dp。 */
    @Composable
    private fun dpToPx(dp: Int): Int = with(LocalDensity.current) { dp.dp.toPx().roundToInt() }

    /** 左侧 Cut-in 信息面板（`GridView.tsx:1876-1879` / `GridMap.tsx:1098-1101`）。 */
    @Composable
    fun leftPanelEnter(): EnterTransition {
        val slide = dpToPx(PANEL_SLIDE_PX)
        return fadeIn(panelSpec()) +
            slideInHorizontally(panelSpec()) { -slide } +
            scaleIn(panelSpec(), initialScale = PANEL_INITIAL_SCALE)
    }

    @Composable
    fun leftPanelExit(): ExitTransition {
        val slide = dpToPx(PANEL_SLIDE_PX)
        return fadeOut(panelSpec()) +
            slideOutHorizontally(panelSpec()) { -slide } +
            scaleOut(panelSpec(), targetScale = PANEL_INITIAL_SCALE)
    }

    /** 右侧曲目侧栏（与左面板镜像，60dp 同幅）。 */
    @Composable
    fun rightPanelEnter(): EnterTransition {
        val slide = dpToPx(PANEL_SLIDE_PX)
        return fadeIn(panelSpec()) +
            slideInHorizontally(panelSpec()) { slide } +
            scaleIn(panelSpec(), initialScale = PANEL_INITIAL_SCALE)
    }

    @Composable
    fun rightPanelExit(): ExitTransition {
        val slide = dpToPx(PANEL_SLIDE_PX)
        return fadeOut(panelSpec()) +
            slideOutHorizontally(panelSpec()) { slide } +
            scaleOut(panelSpec(), targetScale = PANEL_INITIAL_SCALE)
    }

    /** 顶部过滤搜索浮层（`gridSearchPanelMotion.ts`）。 */
    @Composable
    fun searchPanelEnter(): EnterTransition {
        val y = dpToPx(-SEARCH_PANEL_ENTER_Y_PX)
        return fadeIn(tween(SEARCH_PANEL_MS, easing = panelEase)) +
            slideInVertically(tween(SEARCH_PANEL_MS, easing = panelEase)) { -y }
    }

    @Composable
    fun searchPanelExit(): ExitTransition {
        val y = dpToPx(-SEARCH_PANEL_EXIT_Y_PX)
        return fadeOut(tween(SEARCH_PANEL_MS, easing = panelEase)) +
            slideOutVertically(tween(SEARCH_PANEL_MS, easing = panelEase)) { -y }
    }

    /**
     * 页头弹出气泡（`Grid3D.tsx:459-462` / `:623-626` / `:713` / `:804`）：160ms、y ±6/±8（dp 换算）。
     * 菜单与搜索历史只有 `duration: 0.16`，走 Framer 默认 easeInOut（传 [pageEnterEase]）。
     */
    @Composable
    fun headerPopupEnter(yDp: Int = -6, easing: Easing = cardEnterEase): EnterTransition {
        val y = dpToPx(yDp)
        return fadeIn(tween(HEADER_MS, easing = easing)) +
            slideInVertically(tween(HEADER_MS, easing = easing)) { y }
    }

    @Composable
    fun headerPopupExit(yDp: Int = -6, easing: Easing = cardEnterEase): ExitTransition {
        val y = dpToPx(yDp)
        return fadeOut(tween(HEADER_MS, easing = easing)) +
            slideOutVertically(tween(HEADER_MS, easing = easing)) { y }
    }
}
