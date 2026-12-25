package dev.folia.player.ui.feature.bravais

import android.graphics.Bitmap
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.withFrameNanos
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import dev.folia.domain.model.BravaisFrame
import dev.folia.domain.model.BravaisLayoutStyle
import dev.folia.domain.model.BravaisFrameGeometry
import dev.folia.domain.model.BravaisMetrics
import dev.folia.domain.model.BravaisReflow
import dev.folia.domain.model.BravaisMotion
import dev.folia.domain.model.BravaisScalePolicy
import dev.folia.domain.model.BravaisSeamAxis
import dev.folia.domain.model.BravaisSeamLevel
import dev.folia.domain.model.BravaisSeamTarget
import dev.folia.domain.model.BravaisSeamSpec
import dev.folia.domain.model.BravaisSeamVariant
import dev.folia.domain.model.BravaisSlot
import dev.folia.domain.model.BravaisSurface
import dev.folia.domain.model.BravaisTexture
import dev.folia.domain.model.BravaisTileKind
import dev.folia.domain.model.BravaisWall
import dev.folia.domain.model.BravaisWorldPoint
import dev.folia.domain.model.LibraryWallLook
import dev.folia.domain.model.LibraryWallLookState
import dev.folia.domain.model.LibraryWallLookRules
import dev.folia.domain.locator.LocateAnswer
import dev.folia.domain.locator.LocateRequest
import dev.folia.domain.locator.LocateStep
import dev.folia.domain.locator.resolveLocateStep
import dev.folia.player.ui.gesture.WallPanMotion
import dev.folia.player.integration.RemoteCoverLoader
import dev.folia.player.ui.kit.FoliaCover
import dev.folia.player.ui.kit.foliaClickable
import dev.folia.player.ui.kit.foliaTap
import dev.folia.player.ui.kit.sampleCoverFor
import dev.folia.player.ui.theme.FoliaRadius
import dev.folia.player.ui.theme.FoliaTheme
import dev.folia.player.ui.theme.LocalWallLights
import kotlinx.coroutines.delay
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.roundToInt
import kotlin.math.sin
import dev.folia.player.ui.icons.FoliaIcons
import dev.folia.player.ui.kit.FoliaIconButton
import dev.folia.player.ui.insets.LocalPhoneInsets

/**
 * bravais 墙面（契约 12 号 + 13 号 · B10 修正 + 交互修正）。
 *
 * **缝在屏幕正中间**：它开在一条块边界上，锚点左边的 slot 进左半墙、右边的进右半墙，
 * 两半墙各让开半个开口（加半个 gap），缝画在中间。
 *
 * **一个世界层**：块底板与磁贴（卡片）在同一层，共用同一份 transform；卡片就是墙这个 slot 网格里的槽位。
 * 倾斜绕「缝的右缘 + 视口半高」转，两半墙与缝一起转——是同一张纸。
 *
 * **缝骑在世界坐标上**（seamPlan）：拖动墙时锚点不动、相机动，缝在屏幕上跟着移；
 * 靠近视口边缘时开口被挤窄（宽度与内容透明度一起收），出屏即合拢（[BravaisFrame.collapsed]），
 * 屏幕侧边出现一枚竖排标签——点它在当前视口重新裂开。
 *
 * 层序（从后到前）：
 * 1. 背景（实色档的光晕，屏幕固定）；
 * 2. 倾斜层里的左半墙、右半墙；
 * 3. 手势层（拖动平移、点击命中磁贴）；
 * 4. 缝层（**在手势层之上**：缝里的按钮才点得到；缝矩形之外照常拖墙）；
 * 5. 收起时的边缘标签。
 */
@Composable
fun BravaisStage(
    items: List<BravaisCardUi>,
    look: LibraryWallLookState,
    loadCover: suspend (Long, Int) -> Bitmap?,
    onSelectItem: (BravaisCardUi) -> Unit,
    surface: BravaisSurface,
    seamLevel: BravaisSeamLevel,
    modifier: Modifier = Modifier,
    seamLabel: String = "",
    reducedMotion: Boolean = dev.folia.player.ui.theme.LocalReducedMotion.current,
    /** 正在播放的卡 id：非它一律「熄灯」压到 82%（契约 18 号 §5.1 `.is-lights-out`）。null = 不熄灯。 */
    currentCardId: String? = null,
    /** 精简装饰档（`.is-performance`）：去噪点、去暗角、去大投影，保低端 GPU 帧率。 */
    performanceMode: Boolean = dev.folia.player.ui.theme.LocalPerformanceMode.current,
    /** 首页动态背景（倾斜）：`disable_home_dynamic_background` 关掉时整层不转。 */
    dynamicBackground: Boolean = true,
    /**
     * 展开的曲目卡上叠一层自定义内容（队列拼贴用它画歌词）。只在「曲目卡 + 已展开 + id 命中」
     * 时绘制。传 null（默认，首页 / 集合页）时完全不影响原样。
     * [worldScale] 是墙的缩放：字号按屏幕 dp 给、除以它还原到世界单位。
     */
    expandedOverlay: (@Composable (cardId: String, worldScale: Float) -> Unit)? = null,
    /**
     * 自动展开的曲目卡 id（队列拼贴用）：变化时把显示它的槽位就地展开成播放卡。
     * null（默认，首页 / 集合页）不自动展开；用户点卡仍可自由展开 / 收起。
     */
    autoExpandCardId: String? = null,
    /** 同一张卡重复点「定位」时递增，驱动镜头再次居中（PR #67 B10）。 */
    autoExpandNonce: Int = 0,
    /**
     * 页面内本地聚焦（首页 / 列表单击定位）：变化时把这张卡展开并居中枢，不受 [followPlayingSong]
     * 与进墙首帧规则限制。与全局 locator 请求（[locateRequest]）是两条独立入口，互不覆盖。
     */
    localFocusCardId: String? = null,
    /** 同一张卡重复点定位时递增。 */
    localFocusNonce: Int = 0,
    /**
     * 切歌时是否把镜头带到正在播的那张卡（sonnet `autoFocusOnSongChange`，默认开）。
     * 关掉后不主动聚焦、也不替用户展开——与 sonnet `useLatticePlaybackFocus` 一致：
     * 那个 hook 在开关关闭时直接 return，连进墙那次也不摆相机。
     */
    followPlayingSong: Boolean = true,
    /**
     * 基准缩放档的取数来源：首页 / 集合页用 [BravaisScalePolicy.BRAVAIS]（0.52 / 0.64 / 0.76，与 major 0.8.4 一致），
     * 队列拼贴（歌词墙）用 [BravaisScalePolicy.LATTICE]（0.52 / 0.64 / 0.76，且短边 < 480 压回竖屏档）。
     * 两套数是 sonnet 里两个文件各自的实际行为，不是这里另造的。
     */
    scalePolicy: BravaisScalePolicy = BravaisScalePolicy.BRAVAIS,
    /**
     * 墙面排布风格。默认 [BravaisLayoutStyle.GRID]（sonnet 原版：模板线性递推、块内序号直连），
     * 首页书脊与歌单 / 专辑 / 本地网格都走它。队列拼贴传 [BravaisLayoutStyle.SCATTER]，
     * 那是「同一套图案别按 4×2 块周期复读」的错落排布，只属于歌词墙。
     */
    layoutStyle: BravaisLayoutStyle = BravaisLayoutStyle.GRID,
    /** 展开卡底部的播放控件（队列拼贴传 Lattice 的 transport + 进度条）。位置按 sonnet 的
     *  `.lattice-poster-controls`（左 32 / 右 24 / 底 28，世界 dp）摆放。 */
    expandedChrome: (@Composable (cardId: String, worldScale: Float) -> Unit)? = null,
    seam: @Composable BoxScope.() -> Unit = {},
    /** 缝目标（宽度 / 形态 / 轴）。null = 用当前 surface、等级与墙面方向偏好自算（major `resolveSeamTarget`）。 */
    seamTarget: BravaisSeamTarget? = null,
    /** 边缘标签被点时由宿主在当前视口重开缝；null = Stage 自己把最近的块边界带到正中。 */
    onRestoreSeam: (() -> Unit)? = null,
    // ---- 聚焦卡动作（Bravais 表面；Lattice 走 expandedChrome，不读这些）----
    /** 播放键：普通曲目 = 播放；正在播放的那首 = 由调用方决定暂停 / 继续（`togglesCurrent`）。双击曲目也走它。 */
    onPlayItem: (BravaisCardUi) -> Unit = {},
    /** 正在播放的那张卡上按播放键：暂停 / 继续。不给时退回到 onPlayItem（由宿主自行判断是否当前曲）。 */
    onTogglePlayback: (() -> Unit)? = null,
    onEnqueueItem: (BravaisCardUi) -> Unit = {},
    /** 正在播放的那张卡上的「进入」按钮；null = 不显示。 */
    onEnterPlayer: (() -> Unit)? = null,
    onOpenArtistItem: (BravaisCardUi, Int) -> Unit = { _, _ -> },
    onOpenAlbumItem: (BravaisCardUi) -> Unit = {},
    onCollectItem: (BravaisCardUi) -> Unit = {},
    onSaveToPlaylistItem: (BravaisCardUi) -> Unit = {},
    /** 聚焦卡右上角「⋯」菜单条目（major `actions.menuFor`）；空 = 不显示 ⋯。 */
    focusMenu: (BravaisCardUi) -> List<BravaisMenuItem> = { emptyList() },
    /** 当前是否正在播放（正在播放的聚焦卡上，播放键画成暂停 / 继续）。 */
    isPlaying: Boolean = false,
    /** 宿主提供了播放开关：正在播放的那张卡上，播放键改为暂停 / 继续。 */
    togglesCurrent: Boolean = true,
    /** 管理隐藏视图（首页目录树面板开着）：歌单类磁贴常驻眼睛按钮。对应 major `.is-managing-hidden`。 */
    managingHidden: Boolean = false,
    /** 磁贴右上角眼睛 / X 的回调（字段缺省时不会画出来）。 */
    onToggleHiddenItem: (BravaisCardUi) -> Unit = {},
    onRemoveItem: (BravaisCardUi) -> Unit = {},
    /** 已喜欢的卡片 id（本地 track id / 在线 `online:<provider>:<mediaId>`）；聚焦卡的喜欢按钮点亮。 */
    likedCardIds: Set<String> = emptySet(),
    /** 这张卡能不能写喜欢（本地恒可；在线看平台 likes 能力；首页集合卡不可）。 */
    canLikeItem: (BravaisCardUi) -> Boolean = { false },
    /** 聚焦卡上按喜欢 / 取消喜欢。 */
    onLikeItem: (BravaisCardUi) -> Unit = {},
    /** 左上角隐藏式返回（major `WallBackButton`）：非首页层 / 首页有正在播时可回到播放页；null = 不画。 */
    onBack: (() -> Unit)? = null,
    backContentDescription: String = "返回",
    /**
     * 空墙说明（major `BravaisWallHint`）：[items] 为空时在「缝两侧较宽（或较高）的一边」画一段淡色大字。
     * null = 不画（空歌单 / 过滤无匹配这类没有说明的空墙）。淡出途中保留上一条文字。
     */
    wallHint: BravaisWallHint? = null,
    // ---- 统一「定位正在播放」（major useBravaisLocate / GridLocateButton）----
    /** 全局 locator 的当前请求（null = 没有）。 */
    locateRequest: LocateRequest? = null,
    /** 这一层应答的页面 key（集合 / 歌单 / Lattice 墙）；null = 这一层不参与应答（首页层）。 */
    locatePageKey: String? = null,
    /** 页面是否正被过滤把目标歌藏住（Step.Unfilter 时调 [onClearLocateFilter]）。 */
    isLocateFiltered: Boolean = false,
    onClearLocateFilter: () -> Unit = {},
    /** 卡片是否还在路上（等回答型请求会等它；页面按钮型立刻作答）。 */
    locateCardsStillArriving: Boolean = false,
    /** 列表读取是否失败 / 不完整（回答「尚未读取完全，无法定位」）。 */
    locateHasReadFailed: Boolean = false,
    /** 应答回调（接到全局 locator 的 answerLocateRequest）。 */
    onLocateAnswer: (nonce: Int, answer: LocateAnswer) -> Unit = { _, _ -> },
    /** 列表悬停联动：墙上哪张磁贴要套联动描边（major `linkedKey`，列表 hover → 墙）。 */
    linkedCardId: String? = null,
    /** 墙上鼠标悬停的磁贴 id（null = 不在任何磁贴上）；仅列表打开且对应当前层时由宿主传入（墙 → 列表）。 */
    onWallHover: ((String?) -> Unit)? = null,
) {
    val colors = FoliaTheme.colors
    val isDark = colors.isDark
    val density = LocalDensity.current.density

    BoxWithConstraints(modifier = modifier.fillMaxSize().clipToBounds()) {
        val widthDp = constraints.maxWidth / density
        val heightDp = constraints.maxHeight / density
        // 基准档；用户捏合产生的是「相对基准档的倍率」，夹在 0.45~2.6（契约 22 号 §4.2）。
        val baseScale = remember(widthDp, heightDp, scalePolicy) {
            BravaisMetrics.scaleFor(widthDp, heightDp, scalePolicy)
        }
        var zoom by rememberSaveable(surface) { mutableStateOf(1f) }
        val scale = baseScale * zoom
        val reserved = remember(look.look, look.windowsPerBlock) {
            LibraryWallLookRules.visibleWindows(look.look, look.windowsPerBlock)
        }
        // 缝目标（宽度 / 形态 / 轴）：优先用宿主投影的 seamTarget；没给时按 surface、等级、方向偏好自算
        // （major `resolveSeamTarget`）。竖屏默认横缝（AUTO），宽缝 / 面板 / 表单总是竖缝。
        val portraitWall = LibraryWallLookRules.isPortraitWall(widthDp, heightDp)
        val seamHorizontal = LibraryWallLookRules.resolveSeamHorizontal(look.seamDirection, portraitWall)
        val resolvedTarget = seamTarget ?: BravaisSeamSpec.resolveTarget(
            surface = surface,
            level = seamLevel,
            viewportWidthDp = widthDp,
            horizontal = seamHorizontal,
            homeWide = look.homeWideSeam,
        )
        val seamAxis = resolvedTarget.axis
        val targetOpenWidth = resolvedTarget.width
        // 契约 18 号 §4.2：缝开口 0.36s、两半墙让位 0.42s，两条补间错开收尾（差 0.06s 看得见）。
        val seamEasing = remember { CubicBezierEasing(0.4f, 0f, 0.2f, 1f) }
        val reflowEasing = remember {
            CubicBezierEasing(
                BravaisMotion.REFLOW_EASING[0],
                BravaisMotion.REFLOW_EASING[1],
                BravaisMotion.REFLOW_EASING[2],
                BravaisMotion.REFLOW_EASING[3],
            )
        }
        val seamOpen by animateFloatAsState(
            targetValue = targetOpenWidth,
            animationSpec = tween(
                durationMillis = if (reducedMotion) 0 else BravaisMotion.SEAM_TWEEN_MS,
                easing = seamEasing,
            ),
            label = "bravaisSeamOpen",
        )
        val cameraOpen by animateFloatAsState(
            targetValue = targetOpenWidth,
            animationSpec = tween(
                durationMillis = if (reducedMotion) 0 else BravaisMotion.CAMERA_TWEEN_MS,
                easing = seamEasing,
            ),
            label = "bravaisSeamCamera",
        )
        // 契约 18 号 §4.3：入 0.95s + 延迟 0.12s，出 0.5s，缓动 [.45,0,.2,1]；
        // 降级动效 / 有限拼贴时不倾斜；横缝、面板与搜索框保持端正（major `resolveBravaisTiltPage`）。
        val tiltAllowed = dynamicBackground &&
            seamAxis == BravaisSeamAxis.X &&
            resolvedTarget.variant != BravaisSeamVariant.PANEL &&
            resolvedTarget.variant != BravaisSeamVariant.SEARCH &&
            !(surface == BravaisSurface.COLLECTION && !look.collectionTilt) &&
            !(surface == BravaisSurface.HOME && look.homeFinite)
        val tiltTarget = if (!tiltAllowed) {
            0f
        } else {
            BravaisMotion.resolveTiltDeg(
                baseDeg = BravaisSeamSpec.tiltDeg(surface),
                reducedMotion = reducedMotion,
            )
        }
        val tiltEasing = remember { CubicBezierEasing(0.45f, 0f, 0.2f, 1f) }
        val tilt by animateFloatAsState(
            targetValue = tiltTarget,
            animationSpec = tween(
                durationMillis = if (reducedMotion) 0 else BravaisMotion.tiltDurationMs(tiltTarget),
                delayMillis = if (reducedMotion) 0 else BravaisMotion.tiltDelayMs(tiltTarget),
                easing = tiltEasing,
            ),
            label = "bravaisTilt",
        )

        // 视图中心（世界 dp）：拖动改它，相机 = lineX − center.x × scale。
        // 换 surface（首页 ↔ 歌单）重新裂开在中间，不带着上一层拖出去的锚点。
        var centerX by rememberSaveable(surface) { mutableStateOf(0f) }
        var centerY by rememberSaveable(surface) { mutableStateOf(0f) }
        // 缝锚点（世界 dp 的块边界）：骑在世界坐标上，拖动时不变，缝跟着世界走。
        // 竖缝用 anchorX（块列边界），横缝用 anchorY（块行边界）。
        var anchorX by rememberSaveable(surface) { mutableStateOf<Float?>(null) }
        var anchorY by rememberSaveable(surface) { mutableStateOf<Float?>(null) }

        // 首次展开：锚点取离视图中心最近的块边界，相机让位把缝带到正中（blockSeamPlan 的居中结果）。
        if (targetOpenWidth > 0f) {
            if (seamAxis == BravaisSeamAxis.X && anchorX == null) {
                val boundary = BravaisFrameGeometry.nearestSeamBoundaryX(centerX)
                anchorX = boundary
                centerX = boundary
            }
            if (seamAxis == BravaisSeamAxis.Y && anchorY == null) {
                val boundary = BravaisFrameGeometry.nearestSeamBoundaryY(centerY)
                anchorY = boundary
                centerY = boundary
            }
        }

        // 相机补间（sonnet `panTo`：BRAVAIS_CAMERA_TWEEN_S = 0.42s）。
        // `centerX/centerY` 仍是「相机此刻的中心」；自动定位时把起点/终点交给这组状态插值，
        // 拖动则先接管当前插值位置、再弃掉补间——手动操作永远优先，不会和动画抢 center。
        var panFrom by remember(surface) { mutableStateOf<BravaisWorldPoint?>(null) }
        var panTarget by remember(surface) { mutableStateOf<BravaisWorldPoint?>(null) }
        val panProgress = remember(surface) { Animatable(1f) }
        val panning = panFrom != null && panTarget != null

        val center = if (panning) {
            val from = panFrom ?: BravaisWorldPoint(centerX, centerY)
            val to = panTarget ?: from
            BravaisWorldPoint(
                from.x + (to.x - from.x) * panProgress.value,
                from.y + (to.y - from.y) * panProgress.value,
            )
        } else {
            BravaisWorldPoint(centerX, centerY)
        }
        // 手势层读这两个：拖动/缩放的接管逻辑在 pointerInput 里，闭包只认最新的。
        val liveCenter by rememberUpdatedState(center)
        val takeOverPan by rememberUpdatedState {
            if (panFrom != null) {
                centerX = liveCenter.x
                centerY = liveCenter.y
                panFrom = null
                panTarget = null
            }
        }

        LaunchedEffect(panTarget) {
            val target = panTarget ?: return@LaunchedEffect
            panProgress.snapTo(0f)
            panProgress.animateTo(
                targetValue = 1f,
                animationSpec = tween(
                    durationMillis = if (reducedMotion) 0 else BravaisMotion.CAMERA_TWEEN_MS,
                    easing = seamEasing,
                ),
            )
            // 只在自己仍是当前目标时收尾：连续切歌时新目标已经把旧的取消了。
            if (panTarget == target) {
                centerX = target.x
                centerY = target.y
                panFrom = null
                panTarget = null
            }
        }
        // 缝贴边时的安全边距：横缝不能开到状态栏 / 手势区里（竖缝不能贴到刘海），否则内容点不到。
        // 平板 / 手机横屏时 LocalPhoneInsets 整体 bypass 归零，所以这里额外直读 displayCutout，
        // 保证横屏挖孔下缝不会钻到刘海下面。
        val safeInsets = LocalPhoneInsets.current
        val seamLayoutDirection = LocalLayoutDirection.current
        val seamEdge = with(LocalDensity.current) {
            val safePx = if (seamAxis == BravaisSeamAxis.Y) {
                maxOf(
                    safeInsets.top, safeInsets.bottom,
                    WindowInsets.displayCutout.getTop(this),
                    WindowInsets.displayCutout.getBottom(this),
                )
            } else {
                maxOf(
                    safeInsets.left, safeInsets.right,
                    WindowInsets.displayCutout.getLeft(this, seamLayoutDirection),
                    WindowInsets.displayCutout.getRight(this, seamLayoutDirection),
                )
            }
            maxOf(BravaisFrameGeometry.SEAM_EDGE_MARGIN, safePx.toDp().value + 8f)
        }
        val frame = BravaisFrameGeometry.compute(
            center = center,
            anchorX = if (targetOpenWidth > 0f) anchorX else null,
            anchorY = if (targetOpenWidth > 0f) anchorY else null,
            axis = seamAxis,
            viewWidth = widthDp,
            viewHeight = heightDp,
            scale = scale,
            // 缝用 0.36s 时钟、相机让位用 0.42s 时钟；扫码窗口与竖轨都以视觉帧为准。
            openWidth = seamOpen,
            contentWidth = targetOpenWidth,
            cameraOpenWidth = cameraOpen,
            edge = seamEdge,
        )

        // 聚焦卡展开（契约 18 号 §4.7 D7）：块内 12 张卡按让位表重排，块外不动。
        // 展开只对「曲目卡」生效（首页的专辑/歌单卡是进层，不展开）。
        var expandedSlotKey by remember(surface) { mutableStateOf<String?>(null) }
        // 让位表要一直留到「收回动画走完」才撤：收起时先把 12 张卡插回原位，再清空。
        var reflowSlotKey by remember(surface) { mutableStateOf<String?>(null) }
        val reflowProgress = remember { Animatable(0f) }
        LaunchedEffect(expandedSlotKey) {
            val target = expandedSlotKey
            if (target != null) {
                reflowSlotKey = target
                reflowProgress.animateTo(1f, tween(BravaisMotion.REFLOW_MS, easing = reflowEasing))
            } else {
                reflowProgress.animateTo(0f, tween(BravaisMotion.REFLOW_MS, easing = reflowEasing))
                reflowSlotKey = null
            }
        }

        val plan = remember(
            items, look.look, reserved, center.x, center.y, anchorX, anchorY, frame, widthDp, heightDp,
            reflowSlotKey, expandedSlotKey, reflowProgress.value,
        ) {
            buildPlan(
                items = items,
                look = look.look,
                reservedPerBlock = reserved,
                center = center,
                anchorX = anchorX,
                anchorY = anchorY,
                frame = frame,
                widthDp = widthDp,
                heightDp = heightDp,
                reflowSlotKey = reflowSlotKey,
                expandedSlotKey = expandedSlotKey,
                reflowProgress = reflowProgress.value,
                layoutStyle = layoutStyle,
            )
        }

        // ---- 磁贴展开 + 镜头居中（自动跟随、列表单击定位、统一 locator 应答共用）----
        // 展开卡在块里是 6×6，比它原来的槽位大——相机要对准「展开后」的中心
        // （sonnet `panTo(layout.grown(instance))` 做的同一件事），照原槽位居中会明显偏出画面。
        fun revealCard(cardId: String, instant: Boolean, moveCamera: Boolean = true) {
            val itemIndex = items.indexOfFirst { it.id == cardId }
            if (itemIndex < 0) return
            val onScreen = (plan.left + plan.right).firstOrNull { it.card?.id == cardId }?.slot
            val target = onScreen ?: BravaisWall.nearestSlotFor(
                itemIndex = itemIndex,
                itemCount = items.size,
                reservedPerBlock = reserved,
                nearX = centerX,
                nearY = centerY,
                style = layoutStyle,
            ) ?: return
            val slotIndex = BravaisWall.blockSlots(target.column, target.row, layoutStyle)
                .indexOfFirst { it.key == target.key }
            val grown = BravaisReflow.expandedRect(target.column, target.row, slotIndex, layoutStyle)
            val focusX = if (grown != null) {
                target.column * BravaisMetrics.blockWidth +
                    grown.x * BravaisMetrics.PITCH +
                    (grown.cols * BravaisMetrics.PITCH - BravaisMetrics.GAP) / 2f
            } else {
                target.centerX
            }
            val focusY = if (grown != null) {
                target.row * BravaisMetrics.blockHeight +
                    grown.y * BravaisMetrics.PITCH +
                    (grown.rows * BravaisMetrics.PITCH - BravaisMetrics.GAP) / 2f
            } else {
                target.centerY
            }
            expandedSlotKey = target.key
            if (!moveCamera) return
            val targetX = if (anchorX != null) {
                // 开着缝的墙（集合页）相机由缝锚点决定，锚点也要跟着挪。
                BravaisFrameGeometry.nearestSeamBoundaryX(focusX).also { anchorX = it }
            } else {
                focusX
            }
            if (instant) {
                centerX = targetX
                centerY = focusY
            } else {
                // 从「此刻画面上的位置」起步，不从 centerX 起步：上一次补间还没走完时
                // centerX 仍是旧起点，直接从它开始会让画面往回跳。
                panFrom = center
                panTarget = BravaisWorldPoint(targetX, focusY)
            }
        }

        // 队列拼贴 / 列表定位（autoExpandCardId + autoExpandNonce）：展开显示这张卡的槽位；
        // 切歌跟随受 followPlayingSong 管（关掉时也记下已处理过），列表单击定位不受它限制。
        var lastAutoExpand by remember(surface) { mutableStateOf<String?>(null) }
        var lastAutoExpandNonce by remember(surface) { mutableIntStateOf(0) }
        LaunchedEffect(autoExpandCardId, autoExpandNonce, items.size) {
            val id = autoExpandCardId
            if (id == null || (id == lastAutoExpand && autoExpandNonce == lastAutoExpandNonce)) return@LaunchedEffect
            // 进墙第一次 = 之前一首都没处理过；要在更新 lastAutoExpand **之前**算。
            val isEntry = lastAutoExpand == null
            lastAutoExpand = id
            lastAutoExpandNonce = autoExpandNonce
            if (!followPlayingSong) return@LaunchedEffect
            if (items.none { it.id == id }) return@LaunchedEffect
            val onScreen = (plan.left + plan.right).firstOrNull { it.card?.id == id }?.slot
            // 首次进墙一定居中；之后只有当前曲不在视口里才挪镜头（用户拖看别处不被反复拽回）。
            revealCard(id, instant = isEntry, moveCamera = isEntry || onScreen == null)
        }

        // 页面内本地聚焦（首页 / 列表单击定位）：每次 nonce/id 变化都展开并居中枢。
        LaunchedEffect(localFocusCardId, localFocusNonce, items.size) {
            val id = localFocusCardId ?: return@LaunchedEffect
            if (localFocusNonce <= 0) return@LaunchedEffect
            if (items.none { it.id == id }) return@LaunchedEffect
            revealCard(id, instant = reducedMotion, moveCamera = true)
        }

        // 统一 locator 请求应答（集合 / 歌单 / 墙同一套 resolveLocateStep）：
        // 有过滤先清过滤；等回答的请求在卡片未到齐时先等；找到就展开 + 居中枢并回答 true；
        // 找不到按列表是否完整回答 false / 'unread'（全局提示由 locator 服务统一发）。
        LaunchedEffect(
            locateRequest,
            locatePageKey,
            items,
            isLocateFiltered,
            locateCardsStillArriving,
            locateHasReadFailed,
            reducedMotion,
        ) {
            val req = locateRequest ?: return@LaunchedEffect
            val pageKey = locatePageKey ?: return@LaunchedEffect
            if (req.collectionKey != pageKey) return@LaunchedEffect
            val isHere = items.any { it.id == req.songKey }
            when (val step = resolveLocateStep(
                isHere = isHere,
                isFiltered = isLocateFiltered,
                waits = req.waits,
                cardsStillArriving = locateCardsStillArriving,
                hasReadFailed = locateHasReadFailed,
            )) {
                is LocateStep.Answer -> {
                    if (step.answer == LocateAnswer.HERE) {
                        revealCard(req.songKey, instant = reducedMotion, moveCamera = true)
                    }
                    onLocateAnswer(req.nonce, step.answer)
                }

                LocateStep.Unfilter -> onClearLocateFilter()
                LocateStep.Wait -> Unit
            }
        }

        // 契约 18 号 §4.1：换页签 / suite / 透光档 / 窗数 / 搜索进出 → 整墙翻牌波次。
        // 只由这几项驱动；滚动换内容不翻牌（否则每次滑动整墙都在闪）。
        val flipKey = FlipKey(surface, look.look, look.windowsPerBlock)
        var flipEpoch by remember { mutableIntStateOf(0) }
        var lastFlipKey by remember { mutableStateOf(flipKey) }
        LaunchedEffect(flipKey) {
            if (lastFlipKey != flipKey) {
                lastFlipKey = flipKey
                flipEpoch += 1
            }
        }

        // 根节点底：实色档画墙面 + 光晕（屏幕固定，不随墙/倾斜走）。
        Canvas(modifier = Modifier.fillMaxSize()) {
            if (look.look == LibraryWallLook.SOLID) {
                drawRect(color = colors.background)
                drawRect(
                    Brush.radialGradient(
                        colors = listOf(
                            colors.accent.copy(alpha = BravaisTexture.HALO_PRIMARY_ALPHA),
                            Color.Transparent,
                        ),
                        center = Offset(
                            size.width * BravaisTexture.HALO_PRIMARY_X,
                            size.height * BravaisTexture.HALO_PRIMARY_Y,
                        ),
                        radius = size.maxDimension * BravaisTexture.HALO_PRIMARY_RADIUS,
                    ),
                )
                drawRect(
                    Brush.radialGradient(
                        colors = listOf(
                            colors.secondary.copy(alpha = BravaisTexture.HALO_SECONDARY_ALPHA),
                            Color.Transparent,
                        ),
                        center = Offset(
                            size.width * BravaisTexture.HALO_SECONDARY_X,
                            size.height * BravaisTexture.HALO_SECONDARY_Y,
                        ),
                        radius = size.maxDimension * BravaisTexture.HALO_SECONDARY_RADIUS,
                    ),
                )
            }
            // 暗角：78% 起压到 100%（`wall.css` 根节点的 radial-gradient）；透明档不压、精简档不画。
            if (!performanceMode && look.look != LibraryWallLook.CLEAR) {
                drawRect(
                    Brush.radialGradient(
                        0f to Color.Transparent,
                        BravaisTexture.VIGNETTE_START to Color.Transparent,
                        1f to Color.Black.copy(alpha = BravaisTexture.vignetteAlpha(isDark)),
                        center = Offset(size.width / 2f, size.height / 2f),
                        radius = size.maxDimension * 0.72f,
                    ),
                )
            }
        }

        // 海报底色：`mix(bg 88%, ink)`，日光 `mix(bg 94%, ink)`（契约 18 号 §5.1）。
        val posterTint = lerp(colors.background, colors.primary, BravaisTexture.posterTint(isDark))

        // 手势：整面墙是一个交互面（拖动平移、点击命中磁贴）。
        // 层级：手势层在墙**之下**、缝之下。指针命中是独占的——某个 pointerInput 节点命中后，
        // 同位置的兄弟节点收不到事件，跟「是否 consume」无关。墙层里的展开卡控件（队列拼贴的
        // transport）是有 clickable 的节点，所以墙必须盖在手势层上面，控件才拿得到点击；
        // 卡身没有 pointerInput，点它仍会落到这一层，拖动 / 选卡不受影响。
        val currentPlan = rememberUpdatedState(plan)
        val currentFrame = rememberUpdatedState(frame)
        val currentTilt = rememberUpdatedState(tilt)
        val currentOnSelect = rememberUpdatedState(onSelectItem)
        val currentWallHover = rememberUpdatedState(onWallHover)
        // 播放键 / 双击：正在播放的那首走 onTogglePlayback（暂停 / 继续），其余走 onPlayItem。
        val playOrToggle: (BravaisCardUi) -> Unit = { card ->
            if (togglesCurrent && card.id == currentCardId && onTogglePlayback != null) {
                onTogglePlayback.invoke()
            } else {
                onPlayItem(card)
            }
        }
        val currentOnPlay = rememberUpdatedState(playOrToggle)
        // 双击曲目磁贴直接播放（major #834）：只在 Bravais 聚焦卡上生效；Lattice 仍走原来的
        // 「第二下收起并播放」。按 slot 记上一次点击的时间。
        var lastTapSlotKey by remember(surface) { mutableStateOf<String?>(null) }
        var lastTapAtMs by remember(surface) { mutableStateOf(0L) }
        // 聚焦卡要的动作 / 状态收成一份，传给墙里的每张磁贴（只有展开的那张会读）。
        val focusHost = BravaisFocusHost(
            isPlaying = isPlaying,
            togglesCurrent = togglesCurrent,
            enterAvailable = onEnterPlayer != null,
            onPlay = playOrToggle,
            onEnter = { onEnterPlayer?.invoke() },
            onEnqueue = onEnqueueItem,
            onOpenArtist = onOpenArtistItem,
            onOpenAlbum = onOpenAlbumItem,
            onCollect = onCollectItem,
            onSaveToPlaylist = onSaveToPlaylistItem,
            menu = focusMenu,
            onToggleHidden = onToggleHiddenItem,
            onRemove = onRemoveItem,
            likedCardIds = likedCardIds,
            canLike = canLikeItem,
            onLike = onLikeItem,
        )
        val currentFocusHost = rememberUpdatedState(focusHost)
        val currentCard = rememberUpdatedState(currentCardId)
        // 松手惯性（契约 22 号 §4.1，真源 wallPanMotion.ts）：指数衰减，时间常数 280ms。
        val inertiaScope = rememberCoroutineScope()
        var inertiaJob by remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }
        Box(
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(baseScale, surface, reducedMotion) {
                    awaitEachGesture {
                        // 新手势开始：正在滑行的墙立刻停住，不跟手指抢。
                        inertiaJob?.cancel()
                        inertiaJob = null
                        val down = awaitFirstDown(requireUnconsumed = false)
                        // 命中用的几何必须在**按下那一刻**定格：相机补间 / 松手惯性 / 捏合回弹
                        // 都会在手指按住期间继续移动墙。用抬起时的 rect 去配按下的点，
                        // 就是「点这里、展开的是隔壁那张」——墙在动的时候尤其明显。
                        val pressedPlan = currentPlan.value
                        val pressedFrame = currentFrame.value
                        val pressedTilt = currentTilt.value
                        // 指针表 + 按下顺序：捏合取「最早按下的两根」，第三根不换锚点（契约 §4.3）。
                        val pointerOrder = mutableListOf(down.id)
                        val positions = mutableMapOf(down.id to down.position)
                        var dragging = false
                        var pinching = false
                        var pinchActive = false
                        var prevPinchDist = 0f
                        var travel = 0f
                        // 速度采样：只保留最后一段位移/时间，松手时换算成 px/s。
                        var lastSampleTime = down.uptimeMillis
                        var releaseTimeMs = 0L
                        var vx = 0f
                        var vy = 0f

                        fun earliestTwo(): Pair<Offset, Offset>? {
                            if (pointerOrder.size < 2) return null
                            val a = positions[pointerOrder[0]] ?: return null
                            val b = positions[pointerOrder[1]] ?: return null
                            return a to b
                        }

                        while (true) {
                            val event = awaitPointerEvent()
                            // 新按下的手指补进表（含第三根），已存在的更新位置。
                            event.changes.forEach { c ->
                                if (c.pressed) {
                                    if (!positions.containsKey(c.id)) pointerOrder.add(c.id)
                                    positions[c.id] = c.position
                                }
                            }
                            val pressedCount = event.changes.count { it.pressed }

                            if (pressedCount >= 2) {
                                // 第二指按下：中断单指拖，进入捏合；此后即使捏不动也不让单指接手。
                                if (!pinching) {
                                    pinching = true
                                    dragging = false
                                }
                                val pair = earliestTwo()
                                if (pair != null) {
                                    val dist = (pair.first - pair.second).getDistance()
                                    if (dist >= WallPanMotion.MIN_PINCH_DISTANCE_PX) {
                                        if (!pinchActive) {
                                            pinchActive = true
                                            prevPinchDist = dist
                                        } else if (prevPinchDist > 0f) {
                                            val factor = dist / prevPinchDist
                                            val newZoom = (zoom * factor).coerceIn(
                                                WallPanMotion.MIN_ZOOM_FACTOR,
                                                WallPanMotion.MAX_ZOOM_FACTOR,
                                            )
                                            if (newZoom != zoom) {
                                                takeOverPan()
                                                val anchor = (pair.first + pair.second) / 2f
                                                val oldScale = baseScale * zoom
                                                val newScale = baseScale * newZoom
                                                // 锚点缩放：手势中心压住的世界点整个手势里跟着手指走。
                                                val worldX = centerX + (anchor.x - size.width / 2f) / (oldScale * density)
                                                val worldY = centerY + (anchor.y - size.height / 2f) / (oldScale * density)
                                                zoom = newZoom
                                                centerX = worldX - (anchor.x - size.width / 2f) / (newScale * density)
                                                centerY = worldY - (anchor.y - size.height / 2f) / (newScale * density)
                                            }
                                            prevPinchDist = dist
                                        }
                                    }
                                }
                                event.changes.forEach { it.consume() }
                            } else if (pressedCount == 1 && !pinching) {
                                val change = event.changes.firstOrNull { it.id == down.id && it.pressed }
                                if (change != null) {
                                    val delta = change.positionChange()
                                    travel += delta.getDistance()
                                    if (!dragging && travel > WallPanMotion.DRAG_THRESHOLD_PX) dragging = true
                                    if (dragging) {
                                        // 手动拖动立刻从补间手里接过相机（停在当前插值位置，不跳回起点）。
                                        takeOverPan()
                                        // 手指拖墙，墙跟手走：屏幕 px → 世界 dp（除以 scale × density），中心反向移动。
                                        val liveScale = baseScale * zoom
                                        centerX -= delta.x / (liveScale * density)
                                        centerY -= delta.y / (liveScale * density)
                                        val dtMs = change.uptimeMillis - lastSampleTime
                                        if (dtMs > 0) {
                                            vx = delta.x / dtMs * 1000f
                                            vy = delta.y / dtMs * 1000f
                                            lastSampleTime = change.uptimeMillis
                                        }
                                        change.consume()
                                    }
                                }
                            }

                            // 抬起的指针移出表；抬一根后剩一根继续平移（dragging=true 防误触磁贴，契约 §4.3-5）。
                            event.changes.forEach { c ->
                                if (!c.pressed) {
                                    positions.remove(c.id)
                                    pointerOrder.remove(c.id)
                                }
                            }
                            if (pinching && pressedCount == 1 && pointerOrder.size == 1) {
                                dragging = true
                            }
                            if (event.changes.none { it.pressed }) {
                                releaseTimeMs = event.changes.firstOrNull()?.uptimeMillis ?: lastSampleTime
                                break
                            }
                        }

                        // 松手滑行：拖过、没在捏、不是「停住了一会儿才松手」、速度够，才起惯性。
                        if (dragging && !pinching && !reducedMotion) {
                            // 最后一次移动距松手超过 80ms：手指其实已经停住，不再滑行。
                            val fresh = releaseTimeMs > 0L &&
                                releaseTimeMs - lastSampleTime <= WallPanMotion.STALE_RELEASE_MS
                            val speed = kotlin.math.hypot(vx, vy)
                            if (fresh && WallPanMotion.canCoast(speed)) {
                                val total = WallPanMotion.projectedDistance(speed)
                                val dirX = if (speed > 0f) vx / speed else 0f
                                val dirY = if (speed > 0f) vy / speed else 0f
                                takeOverPan()
                                val startX = centerX
                                val startY = centerY
                                val liveScale = baseScale * zoom
                                inertiaJob = inertiaScope.launch {
                                    val begin = withFrameNanos { it }
                                    while (isActive) {
                                        val now = withFrameNanos { it }
                                        val elapsedMs = (now - begin) / 1_000_000f
                                        val fraction = WallPanMotion.distanceFraction(elapsedMs)
                                        val distance = total * fraction
                                        centerX = startX - distance * dirX / (liveScale * density)
                                        centerY = startY - distance * dirY / (liveScale * density)
                                        if (total * (1f - fraction) < WallPanMotion.INERTIA_REST_DELTA) break
                                    }
                                }
                            }
                        }

                        // 非拖非捏才算点击：命中磁贴（点在缝上不算）。
                        if (!dragging && !pinching) {
                            // 墙层整体绕「缝右缘 + 视口半高」转了 pressedTilt 度（graphicsLayer），
                            // 而手势层不在那个旋转里。不把点反向旋回去，倾斜越狠、离轴越远偏得越多
                            // （艺人墙 -10° 在屏幕边缘能差出小半张卡）。
                            val tap = unrotateForHit(
                                point = Offset(down.position.x / density, down.position.y / density),
                                tiltDeg = pressedTilt,
                                pivotX = pressedFrame.tiltPivotX,
                                pivotY = pressedFrame.tiltPivotY,
                            )
                            val x = tap.x
                            val y = tap.y
                            val f = pressedFrame
                            // 竖缝：点落在缝的屏幕 x 区间里；横缝：落在缝的屏幕 y 区间里。
                            val inSeam = f.seamVisible && if (f.axis == BravaisSeamAxis.X) {
                                x >= f.seamLeft && x <= f.seamLeft + f.seamWidth
                            } else {
                                y >= f.seamTop && y <= f.seamTop + f.seamHeight
                            }
                            if (!inSeam) {
                                val tiles = pressedPlan.left + pressedPlan.right
                                val hit = tiles.lastOrNull { it.card != null && it.rect.contains(Offset(x, y)) }
                                val card = hit?.card
                                when {
                                    // 曲目卡：第一下就地展开（块内让位）。
                                    // 已展开时：Lattice（expandedChrome != null）保持原行为——收起并播放；
                                    // Bravais 聚焦卡本体不播放，只有 320ms 内的双击才由 onPlayItem 播放。
                                    card != null && card.isTrack -> {
                                        val now = down.uptimeMillis
                                        if (card.removable) {
                                            // 删除模式：点磁贴不展开聚焦卡（移出用 X）；双击照常播放。
                                            expandedSlotKey = null
                                            if (lastTapSlotKey == hit.slot.key && now - lastTapAtMs in 0..320L) {
                                                if (!(card.id == currentCard.value && currentFocusHost.value.isPlaying)) {
                                                    currentOnPlay.value(card)
                                                }
                                            }
                                            lastTapSlotKey = hit.slot.key
                                            lastTapAtMs = now
                                        } else if (expandedSlotKey == hit.slot.key) {
                                            if (expandedChrome != null) {
                                                expandedSlotKey = null
                                                currentOnSelect.value(card)
                                            } else if (lastTapSlotKey == hit.slot.key && now - lastTapAtMs in 0..320L) {
                                                // 双击正在播放且正在响的那首不暂停（major #834）。
                                                if (!(card.id == currentCard.value && currentFocusHost.value.isPlaying)) {
                                                    currentOnPlay.value(card)
                                                }
                                                lastTapAtMs = now
                                            }
                                        } else {
                                            expandedSlotKey = hit.slot.key
                                            lastTapSlotKey = hit.slot.key
                                            lastTapAtMs = now
                                        }
                                    }
                                    // 集合卡（歌单 / 专辑 / 文件夹）：直接进层。
                                    card != null -> {
                                        expandedSlotKey = null
                                        currentOnSelect.value(card)
                                    }
                                    // 点空白处：收起聚焦卡。
                                    else -> expandedSlotKey = null
                                }
                            }
                        }
                    }
                }
                // 鼠标悬停命中（列表 ↔ 墙联动）：只看鼠标移动、不消费事件，不碰触屏 / 拖动 / 控件。
                .pointerInput(surface, onWallHover != null) {
                    if (onWallHover == null) return@pointerInput
                    awaitPointerEventScope {
                        var lastHovered: String? = null
                        while (true) {
                            val event = awaitPointerEvent(PointerEventPass.Initial)
                            val mouse = event.type == PointerEventType.Exit ||
                                event.changes.any { it.type == PointerType.Mouse }
                            if (!mouse) continue
                            if (currentWallHover.value == null) {
                                lastHovered = null
                                continue
                            }
                            val hovered = if (event.type == PointerEventType.Exit) {
                                null
                            } else {
                                val pos = event.changes.firstOrNull()?.position
                                if (pos == null) {
                                    null
                                } else {
                                    val pt = unrotateForHit(
                                        point = Offset(pos.x / density, pos.y / density),
                                        tiltDeg = currentTilt.value,
                                        pivotX = currentFrame.value.tiltPivotX,
                                        pivotY = currentFrame.value.tiltPivotY,
                                    )
                                    val f = currentFrame.value
                                    val inSeam = f.seamVisible && if (f.axis == BravaisSeamAxis.X) {
                                        pt.x >= f.seamLeft && pt.x <= f.seamLeft + f.seamWidth
                                    } else {
                                        pt.y >= f.seamTop && pt.y <= f.seamTop + f.seamHeight
                                    }
                                    if (inSeam) {
                                        null
                                    } else {
                                        val planNow = currentPlan.value
                                        (planNow.left + planNow.right)
                                            .lastOrNull { it.card != null && it.rect.contains(Offset(pt.x, pt.y)) }
                                            ?.card?.id
                                    }
                                }
                            }
                            if (hovered != lastHovered) {
                                lastHovered = hovered
                                currentWallHover.value?.invoke(hovered)
                            }
                        }
                    }
                },
        )

        // 墙层：画在手势层之上（控件优先命中）；整层倾斜，两半墙共用一个，绕「缝的右缘 + 视口半高」。
        // 整层旋转：两半墙共用一个倾斜，绕「缝的右缘 + 视口半高」。
        Box(
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer {
                    rotationZ = tilt
                    transformOrigin = TransformOrigin(
                        if (size.width > 0f) frame.tiltPivotX * density / size.width else 0.5f,
                        if (size.height > 0f) frame.tiltPivotY * density / size.height else 0.5f,
                    )
                },
        ) {
            WallLayer(
                tiles = plan.left,
                plates = plan.leftPlates,
                transformX = frame.first.x,
                transformY = frame.first.y,
                scale = scale,
                coverBackground = posterTint,
                loadCover = loadCover,
                flipEpoch = flipEpoch,
                reducedMotion = reducedMotion,
                currentCardId = currentCardId,
                performanceMode = performanceMode,
                isDark = isDark,
                wallLook = look.look,
                stackEdges = look.collectionStackEdges,
                managingHidden = managingHidden,
                focusHost = focusHost,
                linkedCardId = linkedCardId,
                expandedOverlay = expandedOverlay,
                expandedChrome = expandedChrome,
            )
            WallLayer(
                tiles = plan.right,
                plates = plan.rightPlates,
                transformX = frame.second.x,
                transformY = frame.second.y,
                scale = scale,
                coverBackground = posterTint,
                loadCover = loadCover,
                flipEpoch = flipEpoch,
                reducedMotion = reducedMotion,
                currentCardId = currentCardId,
                performanceMode = performanceMode,
                isDark = isDark,
                wallLook = look.look,
                stackEdges = look.collectionStackEdges,
                managingHidden = managingHidden,
                focusHost = focusHost,
                linkedCardId = linkedCardId,
                staggerBase = plan.left.size,
                expandedOverlay = expandedOverlay,
                expandedChrome = expandedChrome,
            )
        }

        // 空墙说明（major `BravaisWallHint`）：items 为空时在「缝两侧较宽（或较高）的一边」画一段淡色大字。
        // 画在两半墙之上、缝之下（与返回按钮同一段层序，不接指针）；淡出途中留着上一条文字（major `lastWallHintRef`）。
        var lastHint by remember { mutableStateOf<BravaisWallHint?>(null) }
        SideEffect { if (wallHint != null) lastHint = wallHint }
        val hintShown = items.isEmpty() && wallHint != null
        val hint = wallHint ?: lastHint
        if (hint != null) {
            // 横向区间（major `wallHintSpan`）：竖缝看两侧哪边宽；横缝看上下哪边高；缝不在屏上时是整个视口。
            var hintLeft = 0f
            var hintTop = 0f
            var hintWidth = widthDp
            var hintHeight = heightDp
            if (frame.seamVisible && frame.axis == BravaisSeamAxis.X) {
                val seamLeft = frame.seamLeft.coerceIn(0f, widthDp)
                val seamRight = (frame.seamLeft + frame.seamWidth).coerceIn(0f, widthDp)
                val leftRoom = seamLeft
                val rightRoom = widthDp - seamRight
                if (rightRoom >= leftRoom) {
                    hintLeft = seamRight
                    hintWidth = rightRoom
                } else {
                    hintLeft = 0f
                    hintWidth = leftRoom
                }
            } else if (frame.seamVisible && frame.axis == BravaisSeamAxis.Y) {
                val seamTop = frame.seamTop.coerceIn(0f, heightDp)
                val seamBottom = (frame.seamTop + frame.seamHeight).coerceIn(0f, heightDp)
                val topRoom = seamTop
                val bottomRoom = heightDp - seamBottom
                if (bottomRoom >= topRoom) {
                    hintTop = seamBottom
                    hintHeight = bottomRoom
                } else {
                    hintTop = 0f
                    hintHeight = topRoom
                }
            }
            BravaisWallHintOverlay(
                hint = hint,
                shown = hintShown,
                leftDp = hintLeft,
                topDp = hintTop,
                widthDp = hintWidth,
                heightDp = hintHeight,
                viewportWidthDp = widthDp,
                horizontalSeam = frame.seamVisible && frame.axis == BravaisSeamAxis.Y,
                reducedMotion = reducedMotion,
            )
        }

        // 左上角返回（major `WallBackButton`）：40dp 圆形玻璃钮，贴状态栏下 14dp / 左 16dp；
        // 画在墙与手势层之上、缝之下（竖缝正好开在左上角时让缝自己的返回在上面）。
        if (onBack != null) {
            val densityScope = LocalDensity.current
            val layoutDirection = LocalLayoutDirection.current
            val topPad = maxOf(
                WindowInsets.statusBars.asPaddingValues().calculateTopPadding(),
                with(densityScope) { WindowInsets.displayCutout.getTop(densityScope).toDp() },
            )
            val leftPad = maxOf(
                with(densityScope) {
                    WindowInsets.statusBars.getLeft(densityScope, layoutDirection).toDp()
                },
                with(densityScope) {
                    WindowInsets.displayCutout.getLeft(densityScope, layoutDirection).toDp()
                },
            )
            Box(
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(start = leftPad + 16.dp, top = topPad + 14.dp)
                    .zIndex(2f),
            ) {
                FoliaIconButton(
                    icon = FoliaIcons.ChevronLeft,
                    contentDescription = backContentDescription,
                    onClick = onBack,
                    size = 40.dp,
                    iconSize = 20.dp,
                    tint = colors.primary.copy(alpha = 0.88f),
                    container = if (isDark) Color.White.copy(alpha = 0.08f) else Color.Black.copy(alpha = 0.05f),
                    circular = true,
                    minTouchTarget = false,
                )
            }
        }

        // 缝层：与墙同一个倾斜（纵缝绕缝右缘 + 半高；横缝不倾斜），但**画在手势层之上**，
        // 缝里的页签 / 按钮才点得到。容器只占缝的矩形：缝外的区域照常命中下面的手势层。
        if (frame.seamVisible) {
            // 缝内容按「未挤窄的开口宽」排版（翻转不重排），多出来的两侧被容器裁掉，随宽度淡出。
            val layoutSize = targetOpenWidth
            if (frame.axis == BravaisSeamAxis.Y) {
                // 横缝：一道横跨视口的横条，内容高度按目标开口排、垂直居中；不倾斜。
                Box(
                    modifier = Modifier
                        .offset(y = frame.seamTop.dp)
                        .height(frame.seamHeight.dp)
                        .fillMaxWidth()
                        .shadow(
                            if (performanceMode) 8.dp else BravaisTexture.SEAM_SHADOW_RADIUS_DP.dp,
                            RectangleShape,
                        )
                        .clipToBounds(),
                ) {
                    Box(
                        modifier = Modifier
                            .offset(y = ((frame.seamHeight - layoutSize) / 2f).dp)
                            .height(layoutSize.dp)
                            .fillMaxWidth()
                            .alpha(frame.contentOpacity),
                    ) {
                        seam()
                    }
                }
            } else {
                Box(
                    modifier = Modifier
                        .offset(x = frame.seamLeft.dp)
                        .width(frame.seamWidth.dp)
                        .fillMaxHeight()
                        .graphicsLayer {
                            rotationZ = tilt
                            // 转轴在缝自己的坐标里就是右缘、半高（缝落定时不随拖动变）。
                            transformOrigin = TransformOrigin(1f, 0.5f)
                        }
                        .shadow(
                            if (performanceMode) 8.dp else BravaisTexture.SEAM_SHADOW_RADIUS_DP.dp,
                            RectangleShape,
                        )
                        .clipToBounds(),
                ) {
                    Box(
                        modifier = Modifier
                            .offset(x = ((frame.seamWidth - layoutSize) / 2f).dp)
                            .width(layoutSize.dp)
                            .fillMaxHeight()
                            .alpha(frame.contentOpacity),
                    ) {
                        seam()
                    }
                }
            }
        }

        // 收起（被拖出屏 / 折叠到侧边）：屏幕侧边一枚竖排标签（横缝恒在左侧），点它重开当前视口。
        // hidden 等级（目标开口 0）与 collapsed 都出标签；major `BravaisFrameInput.hidden`。
        val seamHidden = targetOpenWidth <= 0f
        if ((frame.collapsed || seamHidden) && seamLabel.isNotBlank()) {
            val onLeft = frame.axis == BravaisSeamAxis.Y || frame.collapsedSideLeft
            val paper = lerp(colors.background, colors.primary, BravaisTexture.SEAM_PAPER_TINT)
            val tabShape = if (onLeft) {
                RoundedCornerShape(topEnd = FoliaRadius.sm, bottomEnd = FoliaRadius.sm)
            } else {
                RoundedCornerShape(topStart = FoliaRadius.sm, bottomStart = FoliaRadius.sm)
            }
            Box(
                modifier = Modifier
                    .align(if (onLeft) Alignment.CenterStart else Alignment.CenterEnd)
                    .heightIn(max = maxHeight * 0.6f)
                    .widthIn(min = 30.dp)
                    .shadow(12.dp, tabShape)
                    .clip(tabShape)
                    .background(paper)
                    .foliaTap {
                        if (onRestoreSeam != null) {
                            onRestoreSeam.invoke()
                        } else {
                            // 在当前视口重新裂开（reopenHere）：取最近的块边界，相机让位把它带到正中。
                            when (frame.axis) {
                                BravaisSeamAxis.X -> {
                                    val boundary = BravaisFrameGeometry.nearestSeamBoundaryX(centerX)
                                    anchorX = boundary
                                    centerX = boundary
                                }
                                BravaisSeamAxis.Y -> {
                                    val boundary = BravaisFrameGeometry.nearestSeamBoundaryY(centerY)
                                    anchorY = boundary
                                    centerY = boundary
                                }
                            }
                        }
                    }
                    .padding(horizontal = 8.dp, vertical = 14.dp),
                contentAlignment = Alignment.Center,
            ) {
                VerticalText(
                    text = seamLabel,
                    color = colors.primary,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.ExtraBold,
                    lineHeight = (13f * 1.2f).sp,
                )
            }
        }
    }
}

/** 聚焦卡要的动作 / 状态：Stage 收一次，沿墙层传给每张磁贴（只有展开的那张会读）。 */
internal class BravaisFocusHost(
    val isPlaying: Boolean,
    val togglesCurrent: Boolean,
    val enterAvailable: Boolean,
    val onPlay: (BravaisCardUi) -> Unit,
    val onEnter: () -> Unit,
    val onEnqueue: (BravaisCardUi) -> Unit,
    val onOpenArtist: (BravaisCardUi, Int) -> Unit,
    val onOpenAlbum: (BravaisCardUi) -> Unit,
    val onCollect: (BravaisCardUi) -> Unit,
    val onSaveToPlaylist: (BravaisCardUi) -> Unit,
    val menu: (BravaisCardUi) -> List<BravaisMenuItem>,
    val onToggleHidden: (BravaisCardUi) -> Unit,
    val onRemove: (BravaisCardUi) -> Unit,
    val likedCardIds: Set<String> = emptySet(),
    val canLike: (BravaisCardUi) -> Boolean = { false },
    val onLike: (BravaisCardUi) -> Unit = {},
)

/** 一张磁贴的落位：世界 slot（place 用）+ 屏幕矩形（命中用，dp）。 */
private data class BravaisTile(
    val slot: BravaisSlot,
    val card: BravaisCardUi?,
    val kind: BravaisTileKind,
    val seeThrough: Boolean,
    val rect: Rect,
    /** 聚焦卡（`is-expanded`）：6×6 块内展开，内容换大字号版。 */
    val isExpanded: Boolean = false,
)

/** 一块墙的底板（世界 dp）+ 挖洞的窗位。 */
private data class BravaisPlate(
    val left: Float,
    val top: Float,
    val width: Float,
    val height: Float,
    val holes: List<Rect>,
)

private data class BravaisPlan(
    val left: List<BravaisTile>,
    val right: List<BravaisTile>,
    val leftPlates: List<BravaisPlate>,
    val rightPlates: List<BravaisPlate>,
)

/** 视口外多渲染的世界距离（bravaisConstants.BRAVAIS_OVERSCAN）：倾斜后转进来的角也有磁贴。 */
private const val OVERSCAN_WORLD = 420f

/**
 * 屏幕 dp → 墙自己的坐标 dp：把整层的 `rotationZ` 反向转回去。
 *
 * 绘制时两层墙一起被转了 [tiltDeg]（origin 在 `tiltPivot`），但手势层不在那个旋转里，
 * 它拿到的是原始屏幕坐标。tile 的 `rect` 是「旋转前」的坐标，所以命中前必须先反旋转，
 * 否则倾斜的墙（集合 -4°、艺人 -10°）越靠边点得越偏。
 */
private fun unrotateForHit(point: Offset, tiltDeg: Float, pivotX: Float, pivotY: Float): Offset {
    if (tiltDeg == 0f) return point
    val rad = Math.toRadians(-tiltDeg.toDouble())
    val c = cos(rad).toFloat()
    val s = sin(rad).toFloat()
    val dx = point.x - pivotX
    val dy = point.y - pivotY
    return Offset(
        x = pivotX + dx * c - dy * s,
        y = pivotY + dx * s + dy * c,
    )
}

/**
 * 世界场的裁剪：只排视口里的块（外加 overscan），块内 12 个 slot 按模板落位、按锚点分左右。
 * 屏幕矩形 = 世界 × scale + 各自半墙的 transform（左 / 右）。
 */
private fun buildPlan(
    items: List<BravaisCardUi>,
    look: LibraryWallLook,
    reservedPerBlock: Int,
    center: BravaisWorldPoint,
    anchorX: Float?,
    anchorY: Float?,
    frame: BravaisFrame,
    widthDp: Float,
    heightDp: Float,
    reflowSlotKey: String? = null,
    expandedSlotKey: String? = null,
    reflowProgress: Float = 0f,
    layoutStyle: BravaisLayoutStyle = BravaisLayoutStyle.GRID,
): BravaisPlan {
    val scale = frame.scale
    if (scale <= 0f || widthDp <= 0f || heightDp <= 0f) return BravaisPlan(emptyList(), emptyList(), emptyList(), emptyList())

    // getViewWorldBounds + seam 放宽（竖缝放宽左右、横缝放宽上下）+ overscan。
    val seamSlack = if (frame.axis == BravaisSeamAxis.X) frame.seamWidth else frame.seamHeight
    val worldLeft = center.x - (widthDp / 2f + if (frame.axis == BravaisSeamAxis.X) seamSlack else 0f) / scale - OVERSCAN_WORLD
    val worldRight = center.x + (widthDp / 2f + if (frame.axis == BravaisSeamAxis.X) seamSlack else 0f) / scale + OVERSCAN_WORLD
    val worldTop = center.y - (heightDp / 2f + if (frame.axis == BravaisSeamAxis.Y) seamSlack else 0f) / scale - OVERSCAN_WORLD
    val worldBottom = center.y + (heightDp / 2f + if (frame.axis == BravaisSeamAxis.Y) seamSlack else 0f) / scale + OVERSCAN_WORLD

    val blockWidth = BravaisMetrics.blockWidth
    val blockHeight = BravaisMetrics.blockHeight
    val columnFrom = floor(worldLeft / blockWidth).toInt()
    val columnTo = floor(worldRight / blockWidth).toInt()
    val rowFrom = floor(worldTop / blockHeight).toInt()
    val rowTo = floor(worldBottom / blockHeight).toInt()

    val leftTiles = ArrayList<BravaisTile>(32)
    val rightTiles = ArrayList<BravaisTile>(32)
    val leftPlates = ArrayList<BravaisPlate>(4)
    val rightPlates = ArrayList<BravaisPlate>(4)
    val drawsPlates = BravaisWall.drawsPlates(look)

    // 必须画出来、哪怕相机还没挪过去的块：展开卡与让位表所在的那一块。
    // 入口定位是「先摆相机，同一帧里展开」，若这块被视口裁掉，让位表就找不到 slot，
    // 卡片会先以原尺寸闪一下。把它钉进遍历范围并跳过屏幕裁剪，两步就能同帧生效——
    // 不必再 `withFrameNanos {}` 等一帧让相机生效（那是在赌重组时序）。
    val pinnedBlocks = listOfNotNull(reflowSlotKey, expandedSlotKey).mapNotNullTo(HashSet()) { key ->
        val parts = key.split(',')
        val column = parts.getOrNull(0)?.toIntOrNull() ?: return@mapNotNullTo null
        val row = parts.getOrNull(1)?.toIntOrNull() ?: return@mapNotNullTo null
        column to row
    }

    val blocks = ArrayList<Pair<Int, Int>>((columnTo - columnFrom + 1) * (rowTo - rowFrom + 1) + pinnedBlocks.size)
    for (row in rowFrom..rowTo) for (column in columnFrom..columnTo) blocks += column to row
    for ((column, row) in pinnedBlocks) {
        if (column !in columnFrom..columnTo || row !in rowFrom..rowTo) blocks += column to row
    }

    for ((column, row) in blocks) {
        val isPinned = column to row in pinnedBlocks
        val slots = BravaisWall.blockSlots(column, row, layoutStyle)
        val mask = if (reservedPerBlock > 0) BravaisWall.reservedMask(column, row, reservedPerBlock) else null
        val holes = ArrayList<Rect>(4)
        // 竖缝按块列 x 分左右；横缝按块行 y 分上下（first = 上 / 左，second = 下 / 右）。
        val blockIsLeft = BravaisFrameGeometry.isFirstHalf(
            column * blockWidth,
            row * blockHeight,
            anchorX,
            anchorY,
            frame.axis,
        )
        val layerX = if (blockIsLeft) frame.first.x else frame.second.x
        val layerY = if (blockIsLeft) frame.first.y else frame.second.y

        // 展开卡在这一块里吗？在的话取该块的让位表，按进度把 12 张卡从原位插值到让位位。
        val expandedIndex = if (reflowSlotKey != null) {
            slots.indexOfFirst { it.key == reflowSlotKey }
        } else {
            -1
        }
        val reflow = if (expandedIndex >= 0) {
            BravaisReflow.reflow(column, row, expandedIndex, layoutStyle)
        } else {
            null
        }

        slots.forEachIndexed { slotIndex, slot ->
            val target = reflow?.getOrNull(slotIndex)
            val t = if (target != null) reflowProgress.coerceIn(0f, 1f) else 0f
            // 让位表的单位是格，换算成世界 dp；未展开时 t=0，仍是原 slot。
            val placed = if (target != null && t > 0f) {
                val targetX = column * blockWidth + target.x * BravaisMetrics.PITCH
                val targetY = row * blockHeight + target.y * BravaisMetrics.PITCH
                val targetW = target.cols * BravaisMetrics.PITCH - BravaisMetrics.GAP
                val targetH = target.rows * BravaisMetrics.PITCH - BravaisMetrics.GAP
                slot.copy(
                    x = slot.x + (targetX - slot.x) * t,
                    y = slot.y + (targetY - slot.y) * t,
                    width = slot.width + (targetW - slot.width) * t,
                    height = slot.height + (targetH - slot.height) * t,
                )
            } else {
                slot
            }
            val rect = Rect(
                left = placed.x * scale + layerX,
                top = placed.y * scale + layerY,
                right = (placed.x + placed.width) * scale + layerX,
                bottom = (placed.y + placed.height) * scale + layerY,
            )
            if (!isPinned && (rect.right < 0f || rect.left > widthDp || rect.bottom < 0f || rect.top > heightDp)) return@forEachIndexed

            val index = BravaisWall.itemIndex(slot, items.size, reservedPerBlock, wrapOffset = 0, style = layoutStyle)
            val card = index?.let(items::getOrNull)
            val reserved = mask?.getOrNull(slot.slotIndex) == true
            val kind = BravaisWall.tileKind(hasItem = card != null, reserved = reserved)
            val seeThrough = BravaisWall.isSeeThrough(look, kind) && slot.key != expandedSlotKey
            if (BravaisWall.isPlateHole(kind, seeThrough)) {
                holes += Rect(
                    left = placed.x,
                    top = placed.y,
                    right = placed.x + placed.width,
                    bottom = placed.y + placed.height,
                )
            }
            val tile = BravaisTile(
                slot = placed,
                card = card,
                kind = kind,
                seeThrough = seeThrough,
                rect = rect,
                isExpanded = slot.key == expandedSlotKey,
            )
            if (blockIsLeft) leftTiles += tile else rightTiles += tile
        }

        // 展开卡画在本半墙最上层（`.is-expanded` 的 z-index 20）。
        if (expandedIndex >= 0) {
            val targetList = if (blockIsLeft) leftTiles else rightTiles
            val at = targetList.indexOfLast { it.isExpanded }
            if (at >= 0 && at != targetList.lastIndex) targetList.add(targetList.removeAt(at))
        }

        if (drawsPlates && look != LibraryWallLook.CLEAR) {
            val plate = BravaisPlate(
                left = column * blockWidth,
                top = row * blockHeight,
                width = blockWidth - BravaisMetrics.GAP,
                height = blockHeight - BravaisMetrics.GAP,
                holes = holes,
            )
            if (blockIsLeft) leftPlates += plate else rightPlates += plate
        }
    }
    return BravaisPlan(leftTiles, rightTiles, leftPlates, rightPlates)
}

/**
 * 一半墙的世界层：graphicsLayer 做「translate + scale（transform-origin 0,0）」，即屏幕 = 世界 × scale + 平移。
 * 磁贴与块底板按世界坐标 place，缩放交给这一层，文字不再手动乘 scale。
 */
@Composable
private fun WallLayer(
    tiles: List<BravaisTile>,
    plates: List<BravaisPlate>,
    transformX: Float,
    transformY: Float,
    scale: Float,
    coverBackground: Color,
    loadCover: suspend (Long, Int) -> Bitmap?,
    flipEpoch: Int,
    reducedMotion: Boolean,
    currentCardId: String?,
    performanceMode: Boolean,
    isDark: Boolean,
    wallLook: LibraryWallLook,
    stackEdges: Boolean,
    managingHidden: Boolean,
    focusHost: BravaisFocusHost,
    linkedCardId: String? = null,
    staggerBase: Int = 0,
    expandedOverlay: (@Composable (cardId: String, worldScale: Float) -> Unit)? = null,
    expandedChrome: (@Composable (cardId: String, worldScale: Float) -> Unit)? = null,
) {
    val density = LocalDensity.current.density
    val colors = FoliaTheme.colors

    Box(
        modifier = Modifier
            .fillMaxSize()
            .graphicsLayer {
                translationX = transformX * density
                translationY = transformY * density
                scaleX = scale
                scaleY = scale
                transformOrigin = TransformOrigin(0f, 0f)
            },
    ) {
        // 块底板：透光档的「墙面」由它铺，窗位挖洞（磁贴之下、同一世界层）。
        if (plates.isNotEmpty()) {
            val plateColor = lerp(colors.background, colors.primary, 0.12f)
            Canvas(modifier = Modifier.fillMaxSize()) {
                val path = Path().apply { fillType = PathFillType.EvenOdd }
                plates.forEach { plate ->
                    path.addRect(
                        Rect(
                            left = plate.left * density,
                            top = plate.top * density,
                            right = (plate.left + plate.width) * density,
                            bottom = (plate.top + plate.height) * density,
                        ),
                    )
                    plate.holes.forEach { hole ->
                        path.addRect(
                            Rect(
                                left = hole.left * density,
                                top = hole.top * density,
                                right = hole.right * density,
                                bottom = hole.bottom * density,
                            ),
                        )
                    }
                }
                drawPath(path = path, color = plateColor)
            }
        }

        // 磁贴：按世界坐标摆放（这一层再 scale，文字保持世界尺寸）。
        Layout(
            content = {
                tiles.forEachIndexed { index, tile ->
                    key(tile.slot.key) {
                        BravaisTileFace(
                            tile = tile,
                            coverBackground = coverBackground,
                            loadCover = loadCover,
                            flipEpoch = flipEpoch,
                            reducedMotion = reducedMotion,
                            staggerIndex = staggerBase + index,
                            currentCardId = currentCardId,
                            isDark = isDark,
                            expanded = tile.isExpanded,
                            worldScale = scale,
                            wallLook = wallLook,
                            stackEdges = stackEdges,
                            managingHidden = managingHidden,
                            focusHost = focusHost,
                            linkedCardId = linkedCardId,
                            expandedOverlay = expandedOverlay,
                            expandedChrome = expandedChrome,
                        )
                    }
                }
            },
            modifier = Modifier.fillMaxSize(),
        ) { measurables, constraints ->
            val placeables = measurables.mapIndexed { index, measurable ->
                val tile = tiles[index]
                measurable.measure(
                    Constraints.fixed(
                        width = (tile.slot.width * density).roundToInt().coerceAtLeast(1),
                        height = (tile.slot.height * density).roundToInt().coerceAtLeast(1),
                    ),
                )
            }
            layout(constraints.maxWidth, constraints.maxHeight) {
                placeables.forEachIndexed { index, placeable ->
                    val slot = tiles[index].slot
                    placeable.place(
                        x = (slot.x * density).roundToInt(),
                        y = (slot.y * density).roundToInt(),
                    )
                }
            }
        }
    }
}

/**
 * 置灰 + 半透明（管理隐藏 / 批量未选中的磁贴，major 约 45% 的压暗）：
 * 整张磁贴先去饱和（ColorMatrix saturation 0，经 saveLayer 套一次），再整体 0.45 透明度。
 */
private fun Modifier.bravaisDimmed(): Modifier = this
    .alpha(0.45f)
    .drawWithContent {
        drawContext.canvas.saveLayer(
            Rect(0f, 0f, size.width, size.height),
            Paint().apply {
                colorFilter = ColorFilter.colorMatrix(
                    ColorMatrix().apply { setToSaturation(0f) },
                )
            },
        )
        drawContent()
        drawContext.canvas.restore()
    }

/** 磁贴的三种面：内容 / 空画框 / 窗。 */
@Composable
private fun BravaisTileFace(
    tile: BravaisTile,
    coverBackground: Color,
    loadCover: suspend (Long, Int) -> Bitmap?,
    flipEpoch: Int,
    reducedMotion: Boolean,
    staggerIndex: Int,
    currentCardId: String?,
    isDark: Boolean,
    expanded: Boolean,
    worldScale: Float,
    wallLook: LibraryWallLook,
    stackEdges: Boolean,
    managingHidden: Boolean,
    focusHost: BravaisFocusHost,
    linkedCardId: String? = null,
    expandedOverlay: (@Composable (cardId: String, worldScale: Float) -> Unit)? = null,
    expandedChrome: (@Composable (cardId: String, worldScale: Float) -> Unit)? = null,
) {
    val colors = FoliaTheme.colors
    val density = LocalDensity.current.density
    val densityScope = LocalDensity.current
    // 墙面灯光（面板里的「开灯 / 关灯」）：关灯才盖熄灯层，正在播放的那张豁免。
    val lightsOn = LocalWallLights.current
    // 状态栏 / 挖孔高度（dp）：聚焦卡贴近屏幕顶部时，右上角那排快捷按钮额外下移，避免压在状态栏下面。
    val statusBarTopDp = maxOf(
        WindowInsets.statusBars.asPaddingValues().calculateTopPadding().value,
        with(densityScope) { WindowInsets.displayCutout.getTop(densityScope).toDp().value },
    )

    // 翻牌（契约 18 号 §4.1）：绕 Y 轴转到 90° → 换内容 → 转回，150 + 210ms。
    // 波次让每张磁贴错开 24ms；降级档不错开、换成 180ms 淡入淡出（§4.4）。
    val spin = remember { Animatable(0f) }
    val fade = remember { Animatable(1f) }
    var shownCard by remember { mutableStateOf(tile.card) }
    var flipping by remember { mutableStateOf(false) }

    LaunchedEffect(flipEpoch) {
        if (flipEpoch == 0) return@LaunchedEffect
        flipping = true
        if (reducedMotion) {
            fade.animateTo(0f, tween(BravaisMotion.REDUCED_FADE_MS / 2))
            shownCard = tile.card
            fade.animateTo(1f, tween(BravaisMotion.REDUCED_FADE_MS / 2))
        } else {
            delay(BravaisMotion.waveDelayMs(staggerIndex, false).toLong())
            spin.animateTo(90f, tween(BravaisMotion.FLIP_OUT_MS, easing = FlipOutEase))
            shownCard = tile.card
            spin.animateTo(0f, tween(BravaisMotion.FLIP_IN_MS, easing = FlipInEase))
        }
        flipping = false
    }
    // 非翻牌期间内容直接跟随：滚动换卡不翻牌，只换画面。
    SideEffect { if (!flipping) shownCard = tile.card }
    // 管理隐藏 / 批量未选中（major `.is-hidden`）：整张磁贴去色 + 半透明；熄灯 / 当前描边等其它层照旧。
    val dimmed = shownCard?.dimmed == true
    // 列表悬停联动（major `.is-linked`）：只在非展开卡上描环（`:not(.is-focused)`）。
    val isLinked = !expanded && linkedCardId != null && shownCard?.id == linkedCardId

    Box(
        modifier = Modifier
            .fillMaxSize()
            .then(if (dimmed) Modifier.bravaisDimmed() else Modifier)
            .graphicsLayer {
                if (reducedMotion) {
                    alpha = fade.value
                } else {
                    rotationY = spin.value
                    // 透视别太狠：距离越大越接近正交投影（默认 8×density 会明显梯形）。
                    cameraDistance = 16f * density
                }
            },
    ) {
        when (tile.kind) {
            // 空画框：只有一道主色 7% 的发丝线，内部透明（bravais.css .is-wall 的 inset 1px）。
            BravaisTileKind.WALL -> Box(
                modifier = Modifier
                    .fillMaxSize()
                    .border(0.5.dp, colors.primary.copy(alpha = 0.07f)),
            )

            BravaisTileKind.WINDOW -> Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.radialGradient(
                            colors = listOf(colors.accent.copy(alpha = 0.10f), Color.Transparent),
                        ),
                    ),
            )

            else -> {
                val card = shownCard
                if (card != null) {
                    // 卡面字号对齐 sonnet：CSS 的 clamp(22px, 2vw, 36px) 是上限，WallTitle 再按
                    // 海报列宽收小 —— 这里用「22 封顶、按卡宽收」的等价写法，小卡不挤。
                    val cardW = tile.slot.width
                    val typeTitle = minOf(22f, cardW * 0.11f)
                    val typeSub = minOf(13f, cardW * 0.075f)
                    // 展开卡标题（sonnet `.is-expanded .lattice-poster-copy strong`）：
                    // 手机档媒体查询写死 44px；宽屏是 clamp(48px, 6vw, 82px)。
                    val screenW = LocalConfiguration.current.screenWidthDp
                    val compactScreen = screenW < 640
                    val expandedTitle = if (compactScreen) {
                        44f
                    } else {
                        (screenW * 0.06f).coerceIn(48f, 82f)
                    }
                    // 展开的当前卡把整块标题让给歌词（sonnet: `expanded && isCurrent` 时
                    // 用 LatticeLyrics 替换 lattice-poster-copy）。
                    val lyricsInsteadOfCopy = expanded && expandedOverlay != null && card.id == currentCardId
                    val isCurrent = card.id == currentCardId
                    // 磁贴形态（major `bravaisTileForm`）：歌手 = 双色调人像；集合（歌单 / 专辑 / 文件夹 /
                    // 在线歌单 / 其它非动作卡）= 叠页边；曲目 = 普通海报。
                    val isPortrait = card.kind == BravaisCardKind.ARTIST
                    val isStack = card.action == BravaisCardAction.OPEN &&
                        card.kind != BravaisCardKind.TRACK &&
                        card.kind != BravaisCardKind.ARTIST
                    // 熄灯（`.is-lights-out`）：关灯时非当前、非聚焦卡压黑 82%（日光也压黑）；全透明档不涂黑，
                    // 只把标题与徽标压到 0.28（major `bravaisAppearance.css`）。
                    // is-linked 与 is-current / is-expanded 一样豁免熄灯、压字、双色调、叠页边（major 各 CSS）。
                    val lightsOut = !lightsOn && !isCurrent && !expanded && !isLinked
                    val textAlpha = if (lightsOut && wallLook == LibraryWallLook.CLEAR) 0.28f else 1f
                    val duoLight = colors.accent
                    val duoDark = if (isDark) {
                        lerp(colors.background, duoLight, 0.12f)
                    } else {
                        lerp(colors.primary, duoLight, 0.18f)
                    }
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .bravaisStackEdges(
                                enabled = stackEdges && isStack,
                                background = colors.background,
                                ink = colors.primary,
                                dimmed = lightsOut && wallLook != LibraryWallLook.CLEAR,
                            )
                            .background(coverBackground),
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .bravaisPortraitDuo(
                                    enabled = isPortrait && !isCurrent && !expanded && !isLinked && !tile.seeThrough,
                                    light = duoLight,
                                    dark = duoDark,
                                ),
                        ) {
                            if (!tile.seeThrough) {
                                FoliaCover(
                                    key = if (!card.coverUrl.isNullOrBlank()) card.coverUrl else card.coverAlbumId,
                                    load = {
                                        when {
                                            // 在线歌单只有远端地址；本地卡才有 MediaStore 专辑 id。
                                            !card.coverUrl.isNullOrBlank() -> RemoteCoverLoader.load(card.coverUrl, 512)
                                            card.coverAlbumId >= 0 -> loadCover(card.coverAlbumId, 512)
                                            else -> null
                                        }
                                    },
                                    modifier = Modifier.fillMaxSize(),
                                    contentDescription = card.name,
                                    placeholder = sampleCoverFor(card.id),
                                )
                            }
                        }
                        // 压暗层（sonnet `wall.css` + `Lattice.css`）：
                        // 普通卡 5%(34%) / 24%(56%) / 92%(100%)；
                        // 展开卡 底段 86%→62%(14%)→26%(30%)→0(46%)，再叠一道水平 88%→50%(52%)→8%。
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(
                                    if (expanded) {
                                        Brush.verticalGradient(
                                            0f to Color.Black.copy(alpha = 0.86f),
                                            0.14f to Color.Black.copy(alpha = 0.62f),
                                            0.30f to Color.Black.copy(alpha = 0.26f),
                                            0.46f to Color.Transparent,
                                            1f to Color.Transparent,
                                        )
                                    } else {
                                        Brush.verticalGradient(
                                            0.34f to Color.Black.copy(alpha = 0.05f),
                                            0.56f to Color.Black.copy(alpha = 0.24f),
                                            1f to Color.Black.copy(alpha = 0.92f),
                                        )
                                    },
                                ),
                        )
                        if (expanded) {
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .background(
                                        Brush.horizontalGradient(
                                            0f to Color.Black.copy(alpha = 0.88f),
                                            0.52f to Color.Black.copy(alpha = 0.50f),
                                            1f to Color.Black.copy(alpha = 0.08f),
                                        ),
                                    ),
                            )
                        }

                        // 熄灯：非当前、非聚焦卡压黑 82%（日光也压黑）；CLEAR 档不涂黑、只把标题/徽标压到 0.28。
                        // 对应 `wall.css .lattice-poster-lights-out` + `bravaisAppearance.css` 的豁免。
                        if (lightsOut && wallLook != LibraryWallLook.CLEAR) {
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .background(Color.Black.copy(alpha = BravaisTexture.LIGHTS_OUT_OPACITY)),
                            )
                        }

                        // 左上角类型 / 序号徽标；特殊集合换强调色底（`bravaisTileMarks.tsx`）。
                        BravaisTileBadge(
                            card = card,
                            current = isCurrent,
                            alpha = textAlpha,
                            modifier = Modifier.align(Alignment.TopStart),
                        )

                        // 右上角标记：隐藏眼睛 / 删除 X / 批量选中勾（字段缺省时不画）。
                        if (card.hideable || card.removable || card.selected) {
                            BravaisTileMarks(
                                card = card,
                                showEye = managingHidden,
                                onToggleHidden = { focusHost.onToggleHidden(card) },
                                onRemove = { focusHost.onRemove(card) },
                                modifier = Modifier.fillMaxSize(),
                            )
                        }

                        // 标题 / 歌手（`wall.css .lattice-poster-copy`）：
                        //  · 普通卡 left/right/bottom 17、gap 5、clamp(22,2vw,36)·0.96/-0.045em、3 行，歌手 13/78%；
                        //  · 当前卡（带歌词）换成 `LatticeLyrics.css` 的 `.lattice-lyric-metadata`
                        //    —— 手机 top 112 / right 32（左沿用 17）、22px·1.2 单行 + 13px 歌手 + 2 间距；
                        //  · 其它展开卡 left/right 32、bottom 220（手机）/ 152（宽屏）、
                        //    44px（手机）/ clamp(48,6vw,82)·0.95 · 宽 76% · 2 行、歌手 17。
                        val copyModifier = when {
                            lyricsInsteadOfCopy -> Modifier
                                .align(Alignment.TopStart)
                                .padding(
                                    start = 17.dp,
                                    end = if (compactScreen) 32.dp else 100.dp,
                                    top = if (compactScreen) 112.dp else 74.dp,
                                )

                            expanded -> Modifier
                                .align(Alignment.BottomStart)
                                .padding(
                                    start = 32.dp,
                                    end = 32.dp,
                                    bottom = if (compactScreen) 220.dp else 152.dp,
                                )
                                .fillMaxWidth(0.76f)

                            else -> Modifier
                                .align(Alignment.BottomStart)
                                .padding(start = 17.dp, end = 17.dp, bottom = 17.dp)
                        }
                        val titleSize = when {
                            lyricsInsteadOfCopy -> 22f
                            expanded -> expandedTitle
                            isPortrait -> typeTitle * 1.3f
                            else -> typeTitle
                        }
                        // Bravais 的聚焦卡由 BravaisFocusCard 接管左下文字区；这里只在非聚焦卡 / Lattice 展开卡时画旧标题块。
                        if (!(expanded && expandedChrome == null)) {
                            Column(
                                modifier = copyModifier.alpha(textAlpha),
                                verticalArrangement = Arrangement.spacedBy(
                                    when {
                                        lyricsInsteadOfCopy -> 2.dp
                                        expanded -> 7.dp
                                        else -> 5.dp
                                    },
                                ),
                            ) {
                                Text(
                                    text = card.name,
                                    color = Color.White,
                                    fontSize = titleSize.sp,
                                    lineHeight = (titleSize * (when {
                                        lyricsInsteadOfCopy -> 1.2f
                                        expanded -> 0.95f
                                        else -> 0.96f
                                    })).sp,
                                    letterSpacing = ((if (isPortrait) -0.05f else -0.045f) * titleSize).sp,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = when {
                                        lyricsInsteadOfCopy -> 1
                                        expanded -> 2
                                        else -> 3
                                    },
                                    overflow = TextOverflow.Ellipsis,
                                )
                                // 歌手（portrait）：名字 1.3×，副标题隐藏（major `bravaisTileKinds.css`）。
                                if (!isPortrait) {
                                    Text(
                                        text = card.subtitle,
                                        color = Color.White.copy(alpha = 0.78f),
                                        fontSize = when {
                                            lyricsInsteadOfCopy -> 13f
                                            expanded -> 17f
                                            else -> typeSub
                                        }.sp,
                                        fontWeight = FontWeight.Medium,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                        }

                        // 展开卡底部控件（`.lattice-poster-controls`：left 32 / right 24 / bottom 28）。
                        // 队列拼贴从这里接上真正的 transport + 进度条；Bravais 表面走下面的 BravaisFocusCard。
                        if (expanded && expandedChrome != null) {
                            Box(
                                modifier = Modifier
                                    .align(Alignment.BottomStart)
                                    .fillMaxWidth()
                                    .padding(start = 32.dp, end = 24.dp, bottom = 28.dp),
                            ) {
                                expandedChrome(card.id, worldScale)
                            }
                        }
                        // Bravais 聚焦卡（Bravais 表面 expandedChrome == null）：标题 + 歌手/专辑/时长 +
                        // 底部动作行（播放/进入/入队）+ 右上收藏/歌单 + ⋯ 菜单。
                        if (expanded && expandedChrome == null) {
                            BravaisFocusCard(
                                card = card,
                                current = isCurrent,
                                isPlaying = focusHost.isPlaying,
                                queued = card.queued,
                                togglesCurrent = focusHost.togglesCurrent,
                                enterAvailable = focusHost.enterAvailable,
                                menu = focusHost.menu(card),
                                onPlay = { focusHost.onPlay(card) },
                                onEnter = focusHost.onEnter,
                                onEnqueue = { focusHost.onEnqueue(card) },
                                onOpenArtist = { index -> focusHost.onOpenArtist(card, index) },
                                onOpenAlbum = { focusHost.onOpenAlbum(card) },
                                onCollect = { focusHost.onCollect(card) },
                                onSaveToPlaylist = { focusHost.onSaveToPlaylist(card) },
                                liked = card.id in focusHost.likedCardIds,
                                likeable = focusHost.canLike(card),
                                onLike = { focusHost.onLike(card) },
                                topSafeDp = ((statusBarTopDp - tile.rect.top + 8f).coerceIn(0f, 40f)) /
                                    worldScale.coerceAtLeast(0.1f),
                            )
                        }

                        // 歌词（`LatticeLyrics.css .lattice-lyrics`）：手机 `inset: 160px 24px 164px`，
                        // 宽屏 `128px 24px 110px`。歌词由调用方画，位置严格按这两组数给。
                        if (expanded && expandedOverlay != null) {
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .padding(
                                        start = 24.dp,
                                        end = 24.dp,
                                        top = if (compactScreen) 160.dp else 128.dp,
                                        bottom = if (compactScreen) 164.dp else 110.dp,
                                    ),
                                contentAlignment = Alignment.BottomStart,
                            ) {
                                expandedOverlay(card.id, worldScale)
                            }
                        }

                        // 正在播放（wall.css `.is-current`）：2dp 强调色内描边 + 1px 阴影发丝线 + inset 主色柔光。
                        // 画在最上层，压过熄灯层：非当前卡被压暗，当前卡反而勾一圈亮边。
                        if (isCurrent) {
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .bravaisCurrentStroke(true, colors.accent),
                            )
                        }
                        // 列表悬停联动环（`.is-linked`：1px 深 + 4px 主色 + 1px 深，向外扩）。
                        if (isLinked) {
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .bravaisLinkedRing(true, isDaylight = !isDark, colors.primary),
                            )
                        }
                    }
                }
            }
        }
    }
}

/** 翻牌缓动：转出走 ease-in（越转越快），转回走 ease-out（落定变慢）。 */
private val FlipOutEase = CubicBezierEasing(0.4f, 0f, 1f, 1f)
private val FlipInEase = CubicBezierEasing(0f, 0f, 0.2f, 1f)

/** 翻牌触发键：换页签 / suite / 透光档 / 窗数（契约 18 号 §4.1 的触发时机）。 */
private data class FlipKey(
    val surface: BravaisSurface,
    val look: LibraryWallLook,
    val windows: Int,
)


