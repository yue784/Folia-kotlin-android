package dev.folia.player.ui.feature.bravais

import android.graphics.Bitmap
import android.os.SystemClock
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.animate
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
import androidx.compose.foundation.layout.requiredHeight
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.withFrameNanos
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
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
import androidx.compose.ui.input.pointer.isCtrlPressed
import androidx.compose.ui.input.pointer.isMetaPressed
import androidx.compose.ui.input.pointer.isShiftPressed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import dev.folia.domain.model.BravaisDisplayRules
import dev.folia.domain.model.BravaisFiniteWall
import dev.folia.domain.model.BravaisFrame
import dev.folia.domain.model.BravaisLayoutStyle
import dev.folia.domain.model.BravaisLook
import dev.folia.domain.model.BravaisFrameGeometry
import dev.folia.domain.model.BravaisMetrics
import dev.folia.domain.model.BravaisReflow
import dev.folia.domain.model.BravaisMotion
import dev.folia.domain.model.BravaisReflowMotion
import dev.folia.domain.model.BravaisScalePolicy
import dev.folia.domain.model.BravaisSeamAxis
import dev.folia.domain.model.BravaisSeamLevel
import dev.folia.domain.model.BravaisSeamTarget
import dev.folia.domain.model.BravaisSeamSpec
import dev.folia.domain.model.BravaisSeamVariant
import dev.folia.domain.model.BravaisSlot
import dev.folia.domain.model.BravaisSlotRect
import dev.folia.domain.model.BravaisSurface
import dev.folia.domain.model.BravaisTexture
import dev.folia.domain.model.BravaisTileKind
import dev.folia.domain.model.BravaisTiltGeometry
import dev.folia.domain.model.BravaisWall
import dev.folia.domain.model.BravaisWallHandoff
import dev.folia.domain.model.BravaisWallMode
import dev.folia.domain.model.BravaisWorldPoint
import dev.folia.domain.model.LibraryWallLook
import dev.folia.domain.model.LibraryWallLookState
import dev.folia.domain.model.LibraryWallLookRules
import dev.folia.domain.model.WallPanMotion
import dev.folia.domain.model.WallTransition
import dev.folia.player.integration.CoverRepository
import dev.folia.player.ui.kit.FoliaCover
import dev.folia.player.ui.kit.foliaClickable
import dev.folia.player.ui.kit.foliaTap
import dev.folia.player.ui.kit.sampleCoverFor
import dev.folia.player.ui.theme.FoliaRadius
import dev.folia.player.ui.theme.FoliaTheme
import dev.folia.player.ui.theme.LocalReducedMorph
import dev.folia.player.ui.theme.LocalReducedTransitionOverlay
import dev.folia.player.ui.theme.LocalWallLights
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.round
import kotlin.math.roundToInt
import kotlin.math.roundToLong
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
    /**
     * 「定位正在播放」的共享状态（major `GridLocateButton` + `useBravaisLocate`）：
     * Stage 写「当前曲在不在墙上」并执行展开 + 镜头居中，HomePlayerBar 画工具按钮上方的 40dp 定位按钮。
     * null = 这一层不提供定位（Lattice 等不需要的调用方保持原样）。
     */
    wallLocate: BravaisWallLocateState? = null,
    /** 墙的双模式：默认无限拼贴；过滤 / 批量 / 只看隐藏等有限态传 [BravaisWallMode.FINITE]。 */
    mode: BravaisWallMode = BravaisWallMode.INFINITE,
    /** 有限态规划用的全量条目数（major `wall.planCount`）：过滤只改有内容的 rank 数，不重排世界。 */
    planCount: Int? = null,
    /** 有限态的过滤标识（major `wall.filterKey`）：变了从缝的两侧边缘翻牌。 */
    filterKey: String = "",
    /** 层身份（同一 Stage 内换层用，如首页组 / 页签、集合 id）：变了算换层，首页层之间走整墙波次。 */
    layerKey: String? = null,
    /** 宿主显式信号：这次挂载是否是整墙入场（major `enter`：从搜索页 / 播放页打开集合）；只在首次挂载生效一次。 */
    entranceOnMount: Boolean = false,
    /** 在墙 ↔ Lattice 交接里这一面墙的真实身份；Lattice 内的拼贴墙传 [BravaisWallHandoff.Side.LATTICE]。 */
    handoffSide: BravaisWallHandoff.Side = BravaisWallHandoff.Side.HOME,
) {
    val colors = FoliaTheme.colors
    val isDark = colors.isDark
    val density = LocalDensity.current.density
    val coverFlight = LocalBravaisCoverFlight.current
    val handoff = LocalBravaisHandoff.current
    val handoffState = handoff.wallState(handoffSide)
    // 交接中正在翻进的这一侧先不画实色底 / 光晕 / 暗角，免得盖住离开侧逐格翻出的卡面。
    val handoffIncoming = LocalBravaisHandoffIncoming.current

    BoxWithConstraints(modifier = modifier.fillMaxSize().clipToBounds()) {
        val widthDp = constraints.maxWidth / density
        val heightDp = constraints.maxHeight / density
        // 基准档；用户捏合产生的是「相对基准档的倍率」，夹在 0.45~2.6（契约 22 号 §4.2）。
        val baseScale = remember(widthDp, heightDp, scalePolicy) {
            BravaisMetrics.scaleFor(widthDp, heightDp, scalePolicy)
        }
        var zoom by rememberSaveable(surface) { mutableStateOf(1f) }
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
        val posterSeam = resolvedTarget.variant == BravaisSeamVariant.POSTER
        // 降级口径（bravaisMotion）：相机 / 缝开口 / 倾斜 / 让位看 lattice（reducedMotion）；
        // 翻牌、波次与缝内翻牌看 lattice || collectionMorph（本端的 reduce_motion_transition_overlay 也归到这里）。
        val reducedTransitions = BravaisMotion.resolveReducedTransitions(
            reducedMotion,
            LocalReducedMorph.current || LocalReducedTransitionOverlay.current,
        )
        // 缝开口 0.36s `[.65,0,.35,1]`；相机让位 0.42s `[.22,1,.36,1]`；倾斜 `[.45,0,.2,1]`。
        val seamEase = remember { CubicBezierEasing(0.65f, 0f, 0.35f, 1f) }
        val cameraEase = remember { CubicBezierEasing(0.22f, 1f, 0.36f, 1f) }
        val tiltEase = remember { CubicBezierEasing(0.45f, 0f, 0.2f, 1f) }

        // 缝开口（major `useBravaisSeam.animateWidth`）：屏幕 dp；与几何用的方向分开记。
        val openWidth = remember(surface) { Animatable(0f) }
        var renderedAxis by remember(surface) { mutableStateOf(seamAxis) }

        // 视图中心（世界 dp）：拖动改它，相机 = lineX − center.x × scale。
        // 换 surface（首页 ↔ 歌单）重新裂开在中间，不带着上一层拖出去的锚点。
        var centerX by rememberSaveable(surface) { mutableStateOf(0f) }
        var centerY by rememberSaveable(surface) { mutableStateOf(0f) }
        // 缝锚点（世界 dp 的块边界）：骑在世界坐标上，拖动时不变，缝跟着世界走。
        // 竖缝用 anchorX（块列边界），横缝用 anchorY（块行边界）。
        var anchorX by rememberSaveable(surface) { mutableStateOf<Float?>(null) }
        var anchorY by rememberSaveable(surface) { mutableStateOf<Float?>(null) }

        // 相机补间（major `useBravaisCamera.tweenTo`）：0.36? 不，0.42s、缓动 `[.22,1,.36,1]`；
        // 与目标两轴差都 < 0.5 不启动；降级直接落到目的地。`centerX/centerY` 是相机此刻的中心。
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
        val liveCenter by rememberUpdatedState(center)
        val takeOverPan by rememberUpdatedState {
            if (panFrom != null || panTarget != null) {
                centerX = liveCenter.x
                centerY = liveCenter.y
                panFrom = null
                panTarget = null
            }
        }
        val moveCameraTo: (BravaisWorldPoint) -> Unit = { target ->
            panFrom = null
            panTarget = null
            centerX = target.x
            centerY = target.y
        }
        val tweenCameraTo: (BravaisWorldPoint) -> Unit = { target ->
            val from = liveCenter
            if (abs(target.x - from.x) < 0.5f && abs(target.y - from.y) < 0.5f) {
                // 已在目的地（major：两轴 < 0.5 直接返回，不启动补间）。
            } else if (reducedMotion) {
                moveCameraTo(target)
            } else {
                panFrom = from
                panTarget = target
            }
        }
        LaunchedEffect(panTarget) {
            val target = panTarget ?: return@LaunchedEffect
            panProgress.snapTo(0f)
            panProgress.animateTo(
                targetValue = 1f,
                animationSpec = tween(BravaisMotion.CAMERA_TWEEN_MS, easing = cameraEase),
            )
            // 只在自己仍是当前目标时收尾：连续定位时新目标已经把旧的取消了。
            if (panTarget == target) {
                centerX = target.x
                centerY = target.y
                panFrom = null
                panTarget = null
            }
        }

        // 整层倾斜（major `useBravaisTilt`）：角度按缝里要画的内容定（`resolveBravaisTiltDeg`），
        // 转入等 0.12s、转 0.95s；回正 0.5s；降级 / 有限拼贴 / 横缝 / 面板表单搜索 / 关掉倾斜 → 0。
        var tiltDeg by remember(surface) { mutableFloatStateOf(0f) }
        var tiltSettled by remember(surface) { mutableStateOf(true) }
        // 倾斜着换锚点时两半墙沿屏幕竖向内多挪的一段（屏幕 dp），补间回 0（`reanchorLift` / `settleLift`）。
        var tiltLiftY by remember(surface) { mutableFloatStateOf(0f) }
        var liftEpoch by remember(surface) { mutableIntStateOf(0) }
        val tiltTargetDeg = if (!dynamicBackground) {
            0f
        } else {
            BravaisMotion.resolveTiltDeg(
                variant = resolvedTarget.variant,
                openWidth = targetOpenWidth,
                targetAxis = seamAxis,
                renderedAxis = renderedAxis,
                finite = mode == BravaisWallMode.FINITE,
                reducedMotion = reducedMotion,
                collectionTilt = look.collectionTilt,
            )
        }
        // 缝里画着信息条 / 书脊 / 首页窄缝时内容随角度缩进；面板、表单、搜索框与海报不缩进。
        val seamFollowsTilt = BravaisMotion.resolveTiltPage(resolvedTarget.variant)?.let { it != BravaisMotion.TiltPage.POSTER } ?: false
        LaunchedEffect(liftEpoch, reducedMotion) {
            if (liftEpoch == 0) return@LaunchedEffect
            val from = tiltLiftY
            if (abs(from) < 0.5f || reducedMotion) {
                tiltLiftY = 0f
                return@LaunchedEffect
            }
            animate(from, 0f, 0f, tween(BravaisMotion.TILT_OUT_MS, easing = tiltEase)) { value, _ -> tiltLiftY = value }
            tiltLiftY = 0f
        }
        LaunchedEffect(tiltTargetDeg, reducedMotion) {
            val from = tiltDeg
            val to = tiltTargetDeg
            if (abs(to - from) < 0.01f) {
                if (!tiltSettled) tiltSettled = true
                return@LaunchedEffect
            }
            if (reducedMotion) {
                tiltDeg = to
                tiltSettled = true
                return@LaunchedEffect
            }
            val turningIn = BravaisMotion.isTurningIn(from, to)
            tiltSettled = false
            animate(
                initialValue = from,
                targetValue = to,
                initialVelocity = 0f,
                animationSpec = tween(
                    durationMillis = BravaisMotion.tiltDurationMs(turningIn, handoffState.quickOut),
                    delayMillis = BravaisMotion.tiltDelayMs(turningIn),
                    easing = tiltEase,
                ),
            ) { value, _ -> tiltDeg = value }
            tiltSettled = true
        }

        // 换锚点（major `useBravaisSeam.applyAnchor`）：倾斜中 pivot 挪了 Δ，先给两半墙垫上 Δ·sin，
        // 再补间回 0，墙顺纸滑过去而不是跳过去。
        val applyAnchor: (Float?, Float?) -> Unit = { nextX, nextY ->
            val cur = liveCenter
            val curOpen = openWidth.value
            val liveScale = baseScale * zoom
            val pivotBefore = BravaisTiltGeometry.tiltPivotX(
                center = cur, anchorX = anchorX, anchorY = anchorY,
                viewWidth = widthDp, viewHeight = heightDp, scale = liveScale,
                openWidth = curOpen, contentWidth = targetOpenWidth, tiltDeg = tiltDeg,
                poster = posterSeam,
            )
            val pivotAfter = BravaisTiltGeometry.tiltPivotX(
                center = cur, anchorX = nextX, anchorY = nextY,
                viewWidth = widthDp, viewHeight = heightDp, scale = liveScale,
                openWidth = curOpen, contentWidth = targetOpenWidth, tiltDeg = tiltDeg,
                poster = posterSeam,
            )
            if (pivotBefore != null && pivotAfter != null && abs(tiltDeg) >= 0.001f) {
                tiltLiftY += BravaisTiltGeometry.liftForPivotShift(pivotAfter - pivotBefore, tiltDeg)
                if (reducedMotion || abs(tiltLiftY) < 0.5f) tiltLiftY = 0f else liftEpoch++
            }
            anchorX = nextX
            anchorY = nextY
        }

        // 首次展开：按 `planOpening`（blockSeamPlan / blockSeamPlanY / planPosterOpening）选最近的块边界并给相机最小让位。
        if (targetOpenWidth > 0f && ((renderedAxis == BravaisSeamAxis.X && anchorX == null) || (renderedAxis == BravaisSeamAxis.Y && anchorY == null))) {
            val plan = BravaisTiltGeometry.planOpening(
                center = BravaisWorldPoint(centerX, centerY),
                viewWidth = widthDp,
                viewHeight = heightDp,
                scale = baseScale * zoom,
                width = targetOpenWidth,
                poster = posterSeam,
                axis = renderedAxis,
                tiltDeg = tiltTargetDeg,
            )
            anchorX = if (renderedAxis == BravaisSeamAxis.X) plan.anchorX else null
            anchorY = if (renderedAxis == BravaisSeamAxis.Y) plan.anchorY else null
            centerX = plan.center.x
            centerY = plan.center.y
        }

        // 缝开口与换方向（major `useBravaisSeam`）：
        // - 换方向时先在原方向合上（0.36s），换锚点（`planOpening`）、再按新方向张开；
        // - 目标开口变了就补间过去；`< 0.5` 或降级直接落定。
        LaunchedEffect(targetOpenWidth, seamAxis, reducedMotion, handoffState.seamClosed) {
            // 翻牌交接 closing / flipping：缝先合上（上游 `seamClosed`），换屏后再张开。
            val target = if (handoffState.seamClosed) 0f else targetOpenWidth
            if (renderedAxis != seamAxis) {
                if (openWidth.value >= 0.5f && !reducedMotion) {
                    openWidth.animateTo(0f, tween(BravaisMotion.SEAM_TWEEN_MS, easing = seamEase))
                } else {
                    openWidth.snapTo(0f)
                }
                if (targetOpenWidth > 0f) {
                    val plan = BravaisTiltGeometry.planOpening(
                        center = liveCenter,
                        viewWidth = widthDp,
                        viewHeight = heightDp,
                        scale = baseScale * zoom,
                        width = targetOpenWidth,
                        poster = posterSeam,
                        axis = seamAxis,
                        tiltDeg = tiltTargetDeg,
                    )
                    applyAnchor(
                        if (seamAxis == BravaisSeamAxis.X) plan.anchorX else null,
                        if (seamAxis == BravaisSeamAxis.Y) plan.anchorY else null,
                    )
                    tweenCameraTo(plan.center)
                } else {
                    applyAnchor(null, null)
                }
                renderedAxis = seamAxis
            }
            if (renderedAxis == seamAxis) {
                val current = openWidth.value
                if (reducedMotion || abs(target - current) < 0.5f) {
                    if (current != target) openWidth.snapTo(target)
                } else {
                    openWidth.animateTo(target, tween(BravaisMotion.SEAM_TWEEN_MS, easing = seamEase))
                }
            }
        }

        // 同一层换开口（换等级 / 面板 / 过滤框临时展开）、锚点在屏内就沿用并最小让位，否则另取块边界（`useBravaisSeam` 的 opening effect）。
        var lastOpeningTarget by remember(surface) { mutableStateOf(targetOpenWidth to seamAxis) }
        LaunchedEffect(targetOpenWidth, seamAxis) {
            val key = targetOpenWidth to seamAxis
            if (lastOpeningTarget == key) return@LaunchedEffect
            lastOpeningTarget = key
            if (targetOpenWidth <= 0f || seamAxis != renderedAxis) return@LaunchedEffect
            val liveScale = baseScale * zoom
            val anchorOnScreen = when (seamAxis) {
                BravaisSeamAxis.X -> {
                    val ax = anchorX ?: return@LaunchedEffect
                    val screenX = widthDp / 2f + (ax - liveCenter.x) * liveScale
                    screenX > 0f && screenX < widthDp
                }
                BravaisSeamAxis.Y -> {
                    val ay = anchorY ?: return@LaunchedEffect
                    val screenY = heightDp / 2f + (ay - liveCenter.y) * liveScale
                    screenY > 0f && screenY < heightDp
                }
            }
            val plan = BravaisTiltGeometry.planOpening(
                center = liveCenter,
                viewWidth = widthDp,
                viewHeight = heightDp,
                scale = liveScale,
                width = targetOpenWidth,
                preferAnchorX = if (anchorOnScreen && seamAxis == BravaisSeamAxis.X) anchorX else null,
                preferAnchorY = if (anchorOnScreen && seamAxis == BravaisSeamAxis.Y) anchorY else null,
                poster = posterSeam,
                axis = seamAxis,
                tiltDeg = tiltTargetDeg,
            )
            if ((seamAxis == BravaisSeamAxis.X && plan.anchorX != anchorX) ||
                (seamAxis == BravaisSeamAxis.Y && plan.anchorY != anchorY)
            ) {
                applyAnchor(plan.anchorX, plan.anchorY)
            }
            tweenCameraTo(plan.center)
        }

        // 缝贴边时的安全边距：横缝不能开到状态栏 / 手势区里（竖缝不能贴到刘海），否则内容点不到。
        val safeInsets = LocalPhoneInsets.current
        val seamEdge = with(LocalDensity.current) {
            val safePx = if (seamAxis == BravaisSeamAxis.Y) {
                maxOf(safeInsets.top, safeInsets.bottom)
            } else {
                maxOf(safeInsets.left, safeInsets.right)
            }
            maxOf(BravaisFrameGeometry.SEAM_EDGE_MARGIN, safePx.toDp().value + 8f)
        }
        val scale = baseScale * zoom
        val frame = BravaisFrameGeometry.compute(
            center = center,
            anchorX = anchorX,
            anchorY = anchorY,
            axis = renderedAxis,
            viewWidth = widthDp,
            viewHeight = heightDp,
            scale = scale,
            openWidth = openWidth.value,
            contentWidth = targetOpenWidth,
            edge = seamEdge,
            poster = posterSeam,
            liftY = tiltLiftY,
        )

        // —— 有限拼贴（major `useBravaisDisplay.resolveFinite` + `bravaisFiniteWall`）——
        // 规划：层 / 视口或缩放 / 锚点或方向 / 保留位 / 条目数变了就重算；同层同锚点且不超过容量沿用旧规划，
        // 同层换轴（竖缝 ↔ 横缝）沿用旧规划（keepAcrossAxis）。
        val wallView = remember(widthDp, heightDp, scale) { BravaisFiniteWall.View(widthDp, heightDp, scale) }
        val stageLayerKey = layerKey ?: "${surface}|$seamLabel"
        val inputItemKeys = remember(items) { items.map { it.id } }
        val inputLayer = BravaisStageLayer(
            layerKey = stageLayerKey,
            surface = surface,
            mode = mode,
            planCount = planCount,
            filterKey = filterKey,
            items = items,
            itemKeys = inputItemKeys,
            look = look.look,
            reservedPerBlock = reserved,
            finite = null,
        )
        val finitePlanner = remember { BravaisFinitePlanner() }
        val finiteState = finitePlanner.resolve(
            layerId = stageLayerKey,
            active = mode == BravaisWallMode.FINITE,
            count = max(items.size, planCount ?: 0),
            reservedPerBlock = reserved,
            anchorX = if (renderedAxis == BravaisSeamAxis.X) anchorX else null,
            anchorY = if (renderedAxis == BravaisSeamAxis.Y) anchorY else null,
            center = center,
            view = wallView,
        )
        // 有限规划属于这一层的渲染规则（major `useBravaisDisplay` 的 resolveFinite 写进层里）：
        // 必须跟着 inputLayer 一起进转场提交，否则转场一跑就把显示层的 finite 抹成 null，墙全空。
        val inputLayerWithFinite = inputLayer.copy(finite = finiteState)
        val transitionEnv = TransitionEnv(
            center = center,
            frame = frame,
            widthDp = widthDp,
            heightDp = heightDp,
            scale = scale,
            tiltDeg = tiltDeg,
            tiltLiftY = tiltLiftY,
            anchorX = anchorX,
            anchorY = anchorY,
            renderedAxis = renderedAxis,
            openWidth = targetOpenWidth,
            seamEdge = seamEdge,
            layoutStyle = layoutStyle,
            reduced = reducedTransitions,
        )
        val latestTransitionEnv = rememberUpdatedState(transitionEnv)
        // 显示层（major `useBravaisDisplay`）：宿主显式要求整墙入场（从搜索页 / 播放页打开集合）时，
        // 初始显示就带上入场（按此刻视口的左上角错开落回）；之后换层 / 数据更新由下面的转场 effect 提交。
        val displayHost = remember {
            val host = BravaisDisplayHost(BravaisStageDisplay(layer = inputLayerWithFinite))
            if (entranceOnMount) {
                val entrance = planEntranceFor(host, transitionEnv)
                if (entrance != null) {
                    host.commit(inputLayerWithFinite, emptyMap(), host.currentToken, entrance = entrance, explicitEntrance = true)
                }
            }
            host
        }
        val displayed = displayHost.display
        val displayedLayer = displayed.layer

        // 聚焦卡展开（major `useBravaisReflowDriver`）：块内 12 张卡按让位表重排，逐轨按让位弹簧曲线推进；
        // 轨迹从此刻画着的矩形起步（被打断时从当时的位置接上），落定矩形是本次展开 / 收起的让位结果。
        var expandedSlotKey by remember(surface) { mutableStateOf<String?>(null) }
        val nextReflowTargets = remember(expandedSlotKey, layoutStyle) { buildReflowTargets(expandedSlotKey, layoutStyle) }
        var reflowTargets by remember(surface) { mutableStateOf<Map<String, WorldRect>>(emptyMap()) }
        var reflowTracks by remember(surface) { mutableStateOf<Map<String, ReflowTrack>>(emptyMap()) }
        var reflowNowNs by remember(surface) { mutableLongStateOf(0L) }
        LaunchedEffect(nextReflowTargets, reducedMotion) {
            val previousTargets = reflowTargets
            val now = System.nanoTime()
            if (reducedMotion) {
                // 降低动态效果：不动，直接落定。
                reflowTracks = emptyMap()
                reflowTargets = nextReflowTargets
                return@LaunchedEffect
            }
            val reflowMsNs = BravaisReflowMotion.REFLOW_MS * 1_000_000L
            val live = LinkedHashMap<String, ReflowTrack>()
            reflowTracks.forEach { (key, track) ->
                if (now - track.startNs < reflowMsNs) live[key] = track
            }
            val keys = LinkedHashSet<String>()
            keys.addAll(previousTargets.keys)
            keys.addAll(nextReflowTargets.keys)
            for (key in keys) {
                val resting = restingWorldRect(key, layoutStyle)
                val running = live[key]
                val from = if (running != null) sampleReflowTrack(running, now) else previousTargets[key] ?: resting
                val to = nextReflowTargets[key] ?: resting
                if (from == null || to == null || from == to) {
                    live.remove(key)
                    continue
                }
                live[key] = ReflowTrack(from = from, to = to, startNs = now)
            }
            reflowTracks = live
            reflowTargets = nextReflowTargets
            reflowNowNs = now
            if (live.isNotEmpty()) {
                while (isActive) {
                    val frameNs = withFrameNanos { it }
                    reflowNowNs = frameNs
                    if (live.values.all { frameNs - it.startNs >= reflowMsNs }) {
                        reflowTracks = emptyMap()
                        break
                    }
                }
            }
        }

        val plan = remember(
            displayedLayer, center.x, center.y, anchorX, anchorY, frame, widthDp, heightDp,
            reflowTracks, reflowTargets, expandedSlotKey, reflowNowNs, layoutStyle, scale, renderedAxis, tiltDeg, tiltLiftY,
            openWidth.value, posterSeam,
        ) {
            buildPlan(
                layer = displayedLayer,
                center = center,
                anchorX = anchorX,
                anchorY = anchorY,
                frame = frame,
                widthDp = widthDp,
                heightDp = heightDp,
                expandedSlotKey = expandedSlotKey,
                reflowTracks = reflowTracks,
                reflowTargets = reflowTargets,
                reflowNowNs = reflowNowNs,
                layoutStyle = layoutStyle,
            )
        }

        // 显影让位（major `useBravaisFocus.reveal`）：把矩形完整移进屏幕并尽量让缝留在屏内；
        // 竖缝倾斜着（或海报）按倾斜后的样子算（`resolveTiltedRevealCenter`）。定位（居中）时按屏幕中央放。
        val revealTarget: (BravaisSlot, BravaisSlotRect?, Boolean) -> BravaisWorldPoint = { target, grown, centered ->
            val rect = if (grown != null) {
                BravaisTiltGeometry.Rect(
                    x = target.column * BravaisMetrics.blockWidth + grown.x * BravaisMetrics.PITCH,
                    y = target.row * BravaisMetrics.blockHeight + grown.y * BravaisMetrics.PITCH,
                    width = grown.cols * BravaisMetrics.PITCH - BravaisMetrics.GAP,
                    height = grown.rows * BravaisMetrics.PITCH - BravaisMetrics.GAP,
                )
            } else {
                BravaisTiltGeometry.Rect(target.x, target.y, target.width, target.height)
            }
            val liveScale = baseScale * zoom
            val seamWidthNow = max(openWidth.value, targetOpenWidth)
            val plain = BravaisTiltGeometry.resolveRevealCenter(
                rect = rect,
                center = liveCenter,
                viewWidth = widthDp,
                viewHeight = heightDp,
                scale = liveScale,
                anchorX = anchorX,
                anchorY = anchorY,
                seamWidth = seamWidthNow,
                pad = BravaisMotion.REVEAL_PAD,
                bottomInset = BravaisMotion.SEAM_BASE_BOTTOM,
                centered = centered,
            )
            val tilted = anchorX != null && abs(tiltTargetDeg) >= 0.001f
            if (posterSeam || tilted) {
                BravaisTiltGeometry.resolveTiltedRevealCenter(
                    BravaisTiltGeometry.RevealInput(
                        rect = rect,
                        center = if (posterSeam || !centered) liveCenter else plain,
                        anchorX = anchorX,
                        anchorY = anchorY,
                        viewWidth = widthDp,
                        viewHeight = heightDp,
                        scale = liveScale,
                        openWidth = seamWidthNow,
                        contentWidth = targetOpenWidth,
                        edge = seamEdge,
                        poster = posterSeam,
                        tiltDeg = tiltTargetDeg,
                        liftY = tiltLiftY,
                        seamWidth = seamWidthNow,
                        pad = BravaisMotion.REVEAL_PAD,
                        bottomInset = BravaisMotion.SEAM_BASE_BOTTOM,
                    ),
                )
            } else {
                plain
            }
        }

        // 队列拼贴（autoExpandCardId）：当前曲目变化时把显示它的槽位就地展开成播放卡，
        // 于展开卡上叠出歌词。只在 id 真正变化时触发一次；用户仍可自由点卡展开 / 收起。
        //
        // 相机也得跟过去（sonnet `useLatticePlaybackFocus`：进墙时 `panTo(展开矩形)`）。
        // 旧实现只在「屏幕上现有的磁贴」里找这一项，当前曲在视口外就找不到 slot 然后静默放弃，
        // 表现出来正是「镜头停在打开时的位置、卡也没展开」。
        var lastAutoExpand by remember(surface) { mutableStateOf<String?>(null) }
        // 不把 followPlayingSong 放进 key：sonnet 的语义是「关掉时也记下这首已经处理过」，
        // 重新打开开关不会立刻把镜头抢回来，下一次切歌才是下一次跟随的机会。
        LaunchedEffect(autoExpandCardId, items.size) {
            val id = autoExpandCardId
            if (id == null || id == lastAutoExpand) return@LaunchedEffect
            // 进墙第一次 = 之前一首都没处理过；要在更新 lastAutoExpand **之前**算。
            val isEntry = lastAutoExpand == null
            lastAutoExpand = id
            if (!followPlayingSong) return@LaunchedEffect
            val itemIndex = items.indexOfFirst { it.id == id }
            if (itemIndex < 0) return@LaunchedEffect
            val onScreen = (plan.left + plan.right).firstOrNull { it.card?.id == id }?.slot
            val target = onScreen ?: BravaisWall.nearestSlotFor(
                itemIndex = itemIndex,
                itemCount = items.size,
                reservedPerBlock = reserved,
                nearX = centerX,
                nearY = centerY,
                style = layoutStyle,
            ) ?: return@LaunchedEffect
            // 首次进墙一定居中（sonnet 进 Lattice 就是 instant 摆到正在播那首）；
            // 之后只有当前曲不在视口里才挪镜头，避免用户拖看别处时被一次次拽回来。
            if (isEntry || onScreen == null) {
                // 展开卡在块里是 6×6，比它原来的槽位大——相机要对准「展开后」的中心
                // （sonnet `panTo(layout.grown(instance))` 做的同一件事），
                // 照原槽位居中的话展开完会明显偏出画面中心。
                val slotIndex = BravaisWall.blockSlots(target.column, target.row, layoutStyle)
                    .indexOfFirst { it.key == target.key }
                val grown = BravaisReflow.expandedRect(target.column, target.row, slotIndex, layoutStyle)
                // 进墙那次直接摆过去并居中（上游定位的 centered），之后切歌只做最小显影并沿 0.42s 补间滑过去。
                // 这里不再等一帧：`buildPlan` 会把 `expandedSlotKey` 所在的块钉进遍历范围并跳过
                // 屏幕裁剪，所以相机与展开同帧生效也有让位表可插值。
                val revealed = revealTarget(target, grown, isEntry)
                if (isEntry) {
                    moveCameraTo(revealed)
                } else {
                    tweenCameraTo(revealed)
                }
            }
            expandedSlotKey = target.key
        }

        // 定位正在播放（major `useBravaisLocate` + 工具按钮上方的 `GridLocateButton`）：
        // 「当前曲在不在这一面墙上」由 Stage 按 items × currentCardId 算，写回共享状态供 HomePlayerBar 画按钮
        // （首页 currentCardId 为空 = 当前页没有这首 → 不画；集合 / 歌单 / 探索 currentTrackId 非空 → 画，但在墙上
        // 找不到时是禁用态）。按下时把那张卡展开成聚焦卡，并把镜头居中到展开后的 6×6 矩形——复用自动展开与
        // 相机补间（从「此刻画面上的位置」起步，不往回跳）；当前墙没有这首时什么也不动。
        val locateState = wallLocate
        val locateHere = currentCardId != null && items.any { it.id == currentCardId }
        SideEffect {
            if (locateState != null) {
                locateState.isHere = locateHere
                locateState.visible = currentCardId != null
            }
        }
        val locateRequest = locateState?.attempt ?: 0
        var handledLocateAttempt by remember { mutableStateOf(0) }
        // 换歌时清掉上一首的「这里没有 / 尚未读完」提示；同一首再按定位会重新走一次 attempt。
        LaunchedEffect(currentCardId) {
            locateState?.reportStatus(null)
        }
        LaunchedEffect(locateState, locateRequest, displayedLayer, currentCardId) {
            if (locateState == null || locateRequest == 0 || locateRequest <= handledLocateAttempt) {
                return@LaunchedEffect
            }
            val id = currentCardId
            if (id == null) {
                locateState.reportStatus(null)
                return@LaunchedEffect
            }
            val itemIndex = displayedLayer.itemKeys.indexOf(id)
            if (itemIndex < 0) {
                // 页面可能正在清过滤 / 列表还没到齐：先如实说「这里没有」，items 变了会再试一次。
                locateState.reportStatus(BRAVAIS_LOCATE_NOT_HERE)
                return@LaunchedEffect
            }
            val onScreen = (plan.left + plan.right).firstOrNull { it.card?.id == id }?.slot
            // 有限态按 rank 直接取（不循环）；无限态取离相机最近的副本。
            val target = onScreen ?: findDisplayItemSlotKey(
                layer = displayedLayer,
                itemKey = id,
                near = BravaisWorldPoint(centerX, centerY),
                style = layoutStyle,
            )?.let { slotFromKey(it, layoutStyle) } ?: BravaisWall.nearestSlotFor(
                itemIndex = itemIndex,
                itemCount = displayedLayer.itemKeys.size,
                reservedPerBlock = displayedLayer.reservedPerBlock,
                nearX = centerX,
                nearY = centerY,
                style = layoutStyle,
            ) ?: return@LaunchedEffect
            val slotIndex = BravaisWall.blockSlots(target.column, target.row, layoutStyle)
                .indexOfFirst { it.key == target.key }
            val grown = BravaisReflow.expandedRect(target.column, target.row, slotIndex, layoutStyle)
            handledLocateAttempt = locateRequest
            locateState.reportStatus(null)
            expandedSlotKey = target.key
            tweenCameraTo(revealTarget(target, grown, true))
        }

        // —— 有限拼贴的相机范围（major `resolveFinite` 的 setCameraRange(range, true) + `refreshFiniteRange`）——
        // 规划 / 条目数 / 视口或缩放 / 锚点或方向 / 安全边距变了就按当前规划重算；进入有限态或范围变了立即 settle
        // （超出范围用 0.42s 补间落回，已在范围内不动）；离开有限态清空范围（停在原地）。
        val cameraRange = remember { mutableStateOf<BravaisFiniteWall.CameraRange?>(null) }
        val draggingCamera = remember { mutableStateOf(false) }
        LaunchedEffect(
            finiteState,
            items.size,
            wallView,
            renderedAxis,
            anchorX,
            anchorY,
            seamEdge,
        ) {
            val finite = finiteState
            if (finite == null || wallView.scale <= 0f) {
                cameraRange.value = null
                return@LaunchedEffect
            }
            val seam = if (finite.axis != renderedAxis) {
                BravaisFiniteWall.Seam(
                    axis = renderedAxis,
                    anchor = BravaisFiniteWall.seamPointOf(anchorX, anchorY, BravaisWorldPoint(centerX, centerY)),
                )
            } else {
                null
            }
            val range = BravaisFiniteWall.resolveFiniteCameraRange(
                finite = finite,
                itemCount = items.size,
                view = wallView,
                seamWidth = targetOpenWidth,
                seam = seam,
                edge = seamEdge,
            )
            cameraRange.value = range
            val current = liveCenter
            val target = BravaisFiniteWall.clampToCameraRange(current, range)
            if (abs(target.x - current.x) > 0.5f || abs(target.y - current.y) > 0.5f) {
                tweenCameraTo(target)
            }
        }

        // —— 转场（major `useBravaisDisplay`）——
        // 换层（同一 Stage 内 layerKey 变了）：首页层之间走整墙出场 → 入场波次，其余翻牌；
        // 同层数据更新按 `decideDataUpdate` 分 refresh（只刷新，不比较不翻牌）/ filter（从缝的两侧边缘翻）/
        // removal（两段：旧帧按住先把消失的条目翻成墙面，放完再换上新数据）/ update（翻变了的面）；
        // 整墙入场只由首次挂载的 `entranceOnMount` 排（从搜索 / 播放页打开集合），入场途中数据到达不另排翻牌，
        // 磁贴在抬起 / 落回途中直接换新内容。
        var holdEpoch by remember { mutableIntStateOf(0) }
        val transitionScope = rememberCoroutineScope()
        val transitionStarted = remember { mutableStateOf(false) }
        LaunchedEffect(inputLayerWithFinite, holdEpoch) {
            val host = displayHost
            val env = latestTransitionEnv.value
            val layer = inputLayerWithFinite
            val now = SystemClock.uptimeMillis()
            val previous = host.display
            if (!transitionStarted.value) {
                transitionStarted.value = true
                if (previous.layer == layer) return@LaunchedEffect
            }
            val sameLayer = previous.layer.layerKey == layer.layerKey && previous.layer.surface == layer.surface
            if (host.holdUntilMs > 0L) {
                if (sameLayer && host.holdUntilMs > now) return@LaunchedEffect
                if (sameLayer) host.releasedOrigin = host.holdOrigin
                host.holdUntilMs = 0L
                host.holdOrigin = null
            }
            val ranges = flipRangesFor(env)
            val slots = if (ranges != null) {
                collectTransitionSlots(
                    visible = ranges.visible,
                    style = env.layoutStyle,
                    layers = listOf(previous.layer, layer),
                    extraSlots = (plan.left + plan.right).map { it.slot },
                )
            } else {
                emptyList()
            }
            val seamPoint = BravaisFiniteWall.seamPointOf(env.anchorX, env.anchorY, env.center)

            if (!sameLayer) {
                // 换层：上一层若还在按住移除的第一段，直接放弃。
                host.releasedOrigin = null
                host.removalOriginKey = null
                val isHomeTabSwitch = previous.layer.surface == BravaisSurface.HOME && layer.surface == BravaisSurface.HOME
                val waves = isHomeTabSwitch && !env.reduced
                // 起点只给 push / replace：点开的那一格（major `takeBravaisPendingOrigin`）；没有就用缝中心。
                val originKey = host.pendingPushOrigin?.also { host.pendingPushOrigin = null }
                val originSlot = originKey?.let { slotFromKey(it, env.layoutStyle) }
                val origin = if (originSlot != null) {
                    WallTransition.FlipOrigin.Point(originSlot.centerX, originSlot.centerY)
                } else {
                    WallTransition.FlipOrigin.Point(seamPoint.x, seamPoint.y)
                }
                val planned = if (waves) {
                    planWaveFor(host, previous.layer, layer, env, slots)
                } else {
                    planFlipFor(
                        host = host,
                        before = previous.layer,
                        after = layer,
                        origin = origin,
                        env = env,
                        slots = slots,
                    )
                }
                host.waveUntilMs = if (waves && planned != null) now + planned.durationMs.toLong() else 0L
                expandedSlotKey = null
                host.commit(
                    layer = layer,
                    flips = planned?.steps ?: emptyMap(),
                    flipToken = host.currentToken,
                    entrance = null,
                    explicitEntrance = true,
                )
                return@LaunchedEffect
            }

            // 同一层的数据更新（含透光换档 / 换窗数：内容规则没变但显示的透光偏好变了，按 update 翻）。
            val released = host.releasedOrigin
            host.releasedOrigin = null
            val dataDecision = if (released != null) {
                BravaisDisplayRules.DataUpdate.Update
            } else {
                BravaisDisplayRules.decideDataUpdate(
                    beforeItemKeys = previous.layer.itemKeys,
                    beforeMode = previous.layer.mode,
                    beforeWall = BravaisDisplayRules.WallSpec(previous.layer.planCount, previous.layer.filterKey),
                    afterItemKeys = layer.itemKeys,
                    afterMode = layer.mode,
                    afterWall = BravaisDisplayRules.WallSpec(layer.planCount, layer.filterKey),
                )
            }
            val decision = if (dataDecision is BravaisDisplayRules.DataUpdate.Refresh &&
                (previous.layer.look != layer.look || previous.layer.reservedPerBlock != layer.reservedPerBlock)
            ) {
                BravaisDisplayRules.DataUpdate.Update
            } else {
                dataDecision
            }
            if (decision is BravaisDisplayRules.DataUpdate.Refresh) {
                host.commit(
                    layer = layer,
                    flips = previous.flips,
                    flipToken = previous.flipToken,
                    entrance = null,
                    explicitEntrance = false,
                )
                return@LaunchedEffect
            }

            if (decision is BravaisDisplayRules.DataUpdate.Removal) {
                // 第一段：旧帧按住，只把消失的条目翻成墙面，从被删的那张（或离缝最近的一份）开始。
                val originKey = host.removalOriginKey?.also { host.removalOriginKey = null }
                    ?: findDisplayItemSlotKey(previous.layer, decision.removed.first(), seamPoint, env.layoutStyle)
                host.removalOriginKey = null
                val originSlot = originKey?.let { slotFromKey(it, env.layoutStyle) }
                val origin = WallTransition.FlipOrigin.Point(
                    originSlot?.centerX ?: seamPoint.x,
                    originSlot?.centerY ?: seamPoint.y,
                )
                val masked = previous.layer.copy(hiddenKeys = decision.removed)
                val planned = planFlipFor(host, previous.layer, masked, origin, env, slots)
                expandedSlotKey = null
                host.commit(
                    layer = masked,
                    flips = planned?.steps ?: previous.flips,
                    flipToken = host.currentToken,
                    entrance = null,
                    explicitEntrance = false,
                )
                if (planned != null && planned.durationMs > 0f) {
                    val holdMs = planned.durationMs.toLong() + REMOVAL_SETTLE_MS
                    host.holdUntilMs = now + holdMs
                    host.holdOrigin = origin
                    transitionScope.launch {
                        delay(holdMs)
                        holdEpoch += 1
                    }
                    return@LaunchedEffect
                }
                host.releasedOrigin = null
            }

            // 第二段 / filter / update：排新一帧的翻牌。
            // 整墙入场还在放（入场途中数据到达）：不另排，磁贴在抬起 / 落回途中直接换成新内容。
            val origin: WallTransition.FlipOrigin = released ?: when (decision) {
                BravaisDisplayRules.DataUpdate.Filter -> if (env.anchorY != null) {
                    WallTransition.FlipOrigin.SeamEdgesY(env.anchorY)
                } else {
                    WallTransition.FlipOrigin.SeamEdgesX(env.anchorX ?: env.center.x)
                }
                else -> WallTransition.FlipOrigin.Point(seamPoint.x, seamPoint.y)
            }
            val entering = previous.entrance?.let { now < it.untilMs } == true
            val fresh = if (entering) null else planFlipFor(host, previous.layer, layer, origin, env, slots)
            if (fresh != null && fresh.steps.isNotEmpty()) expandedSlotKey = null
            val flips = WallTransition.mergeFlipSteps(
                previous = previous.flips,
                fresh = fresh?.steps ?: emptyMap(),
                slots = slots,
                nextFaceKeyOf = { slot -> layer.resolveFaceKey(slot, env.layoutStyle) },
                waveRunning = now < host.waveUntilMs,
            )
            host.commit(
                layer = layer,
                flips = flips,
                flipToken = host.currentToken,
                entrance = null,
                explicitEntrance = false,
            )
        }

        // 根节点底：实色档画墙面 + 光晕（屏幕固定，不随墙/倾斜走）。
        Canvas(modifier = Modifier.fillMaxSize()) {
            if (handoffIncoming) return@Canvas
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
        val currentTilt = rememberUpdatedState(tiltDeg)
        val currentOnSelect = rememberUpdatedState(onSelectItem)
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
            onOpenArtist = { card, index ->
                expandedSlotKey?.let { displayHost.pendingPushOrigin = it }
                onOpenArtistItem(card, index)
            },
            onOpenAlbum = { card ->
                expandedSlotKey?.let { displayHost.pendingPushOrigin = it }
                onOpenAlbumItem(card)
            },
            onCollect = onCollectItem,
            onSaveToPlaylist = onSaveToPlaylistItem,
            menu = focusMenu,
            onToggleHidden = onToggleHiddenItem,
            onRemove = { card ->
                // 移除第一段从被删的这张（展开着的聚焦卡所在 slot）开始翻成墙面。
                displayHost.removalOriginKey = expandedSlotKey
                onRemoveItem(card)
            },
            likedCardIds = likedCardIds,
            canLike = canLikeItem,
            onLike = onLikeItem,
        )
        val currentFocusHost = rememberUpdatedState(focusHost)
        val currentCard = rememberUpdatedState(currentCardId)
        // 拖动 / 松手惯性 / 滚轮（major `useWallPointerPan` + `useBravaisCamera`）：
        // - 拖动阈值 7px，超过才算拖动；双指仍是安卓特有的捏合缩放（`BravaisPinchMotion`）；
        // - 松手惯性用 framer `inertia` 的精确模型（`WallPanMotion.createInertia`）：
        //   `target = origin + power * velocity`、`delta = -amplitude * e^(-t/τ)`、`|delta| <= 0.5` 落定；
        // - 滚轮按 `createWallWheelClassifier` 区分鼠标滚轮与触控板：触控板直接跟手、鼠标滚轮按
        //   `stepWallWheel` 每帧指数趋近（时间常数 80ms，剩余 < 0.5 一次走完），降低动态效果时一帧到位。
        val inertiaScope = rememberCoroutineScope()
        var inertiaJob by remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }
        var wheelJob by remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }
        val wheelPendingX = remember { mutableFloatStateOf(0f) }
        val wheelPendingY = remember { mutableFloatStateOf(0f) }
        val wheelClassifier = remember { WallPanMotion.createWallWheelClassifier() }
        val onWheelDelta: (dxRaw: Double, dyRaw: Double, shiftKey: Boolean, timeMs: Double, heightPx: Float) -> Unit = { dxRaw, dyRaw, shiftKey, timeMs, heightPx ->
            val source = wheelClassifier.classify(0, dxRaw, dyRaw, timeMs)
            val (dx, dy) = WallPanMotion.wallWheelDelta(0, dxRaw, dyRaw, shiftKey, heightPx.toDouble())
            val liveScale = baseScale * zoom
            if (source == WallPanMotion.WallWheelSource.TRACKPAD || reducedMotion) {
                // 直接跟手：把还没走完的平滑位移一并补上，当帧到位（滚动总量与输入一致）。
                val carryX = wheelPendingX.floatValue
                val carryY = wheelPendingY.floatValue
                wheelJob?.cancel()
                wheelJob = null
                wheelPendingX.floatValue = 0f
                wheelPendingY.floatValue = 0f
                takeOverPan()
                val requested = BravaisWorldPoint(
                    centerX - ((carryX - dx) / (liveScale * density)).toFloat(),
                    centerY - ((carryY - dy) / (liveScale * density)).toFloat(),
                )
                // 有限拼贴：滚轮是硬钳制（不弹性）。
                val range = cameraRange.value
                val next = if (range != null) BravaisFiniteWall.clampToCameraRange(requested, range) else requested
                centerX = next.x
                centerY = next.y
            } else {
                // 鼠标滚轮：位移叠加到剩余里，正在平滑就接着追；否则先停掉别的相机动画（补间、惯性）再起一段。
                takeOverPan()
                inertiaJob?.cancel()
                inertiaJob = null
                wheelPendingX.floatValue -= dx.toFloat()
                wheelPendingY.floatValue -= dy.toFloat()
                if (wheelJob == null) {
                    wheelJob = inertiaScope.launch {
                        var last = withFrameNanos { it }
                        while (isActive) {
                            val now = withFrameNanos { it }
                            val dtMs = (now - last) / 1_000_000.0
                            last = now
                            val step = WallPanMotion.stepWallWheel(
                                wheelPendingX.floatValue.toDouble(),
                                wheelPendingY.floatValue.toDouble(),
                                dtMs,
                            )
                            val s = baseScale * zoom * density
                            val requestedX = centerX - (step.stepX / s).toFloat()
                            val requestedY = centerY - (step.stepY / s).toFloat()
                            // 有限拼贴硬钳制；被范围顶住的那个轴把剩余位移作废（免得反向滚动要先抵掉顶边那段）。
                            val range = cameraRange.value
                            val actual = if (range != null) {
                                BravaisFiniteWall.clampToCameraRange(BravaisWorldPoint(requestedX, requestedY), range)
                            } else {
                                BravaisWorldPoint(requestedX, requestedY)
                            }
                            centerX = actual.x
                            centerY = actual.y
                            val clampedX = abs(actual.x - requestedX) * s > 0.5f
                            val clampedY = abs(actual.y - requestedY) * s > 0.5f
                            val pendingX = if (clampedX) 0f else step.pendingX.toFloat()
                            val pendingY = if (clampedY) 0f else step.pendingY.toFloat()
                            wheelPendingX.floatValue = pendingX
                            wheelPendingY.floatValue = pendingY
                            if (pendingX == 0f && pendingY == 0f) break
                        }
                        wheelJob = null
                    }
                }
            }
        }
        Box(
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(surface, reducedMotion, baseScale, density, heightDp) {
                    awaitPointerEventScope {
                        while (true) {
                            val event = awaitPointerEvent(PointerEventPass.Main)
                            if (event.type != PointerEventType.Scroll) continue
                            val mods = event.keyboardModifiers
                            if (mods.isCtrlPressed || mods.isMetaPressed) continue
                            val change = event.changes.firstOrNull() ?: continue
                            val delta = change.scrollDelta
                            if (delta.x == 0f && delta.y == 0f) continue
                            onWheelDelta(
                                delta.x.toDouble(),
                                delta.y.toDouble(),
                                mods.isShiftPressed,
                                change.uptimeMillis.toDouble(),
                                heightDp * density,
                            )
                            change.consume()
                        }
                    }
                }
                .pointerInput(baseScale, surface, reducedMotion) {
                    try {
                    awaitEachGesture {
                        // 等真正按下再打断滑行：awaitEachGesture 每轮结束会立刻重进本块，
                        // 取消写在这里会把上一轮松手刚起的惯性当场掐掉（表现为松手即停）。
                        val down = awaitFirstDown(requireUnconsumed = false)
                        // 手指按着（含捏合）：有限拼贴的相机约束走弹性（major `useBravaisCamera` 的 draggingRef）。
                        draggingCamera.value = true
                        // 新手势开始：正在滑行的墙立刻停住，不跟手指抢。
                        inertiaJob?.cancel()
                        inertiaJob = null
                        wheelJob?.cancel()
                        wheelJob = null
                        wheelPendingX.floatValue = 0f
                        wheelPendingY.floatValue = 0f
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
                                    if (dist >= BravaisPinchMotion.MIN_PINCH_DISTANCE_PX) {
                                        if (!pinchActive) {
                                            pinchActive = true
                                            prevPinchDist = dist
                                        } else if (prevPinchDist > 0f) {
                                            val factor = dist / prevPinchDist
                                            val newZoom = (zoom * factor).coerceIn(
                                                BravaisPinchMotion.MIN_ZOOM_FACTOR,
                                                BravaisPinchMotion.MAX_ZOOM_FACTOR,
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
                                                val requested = BravaisWorldPoint(
                                                    worldX - (anchor.x - size.width / 2f) / (newScale * density),
                                                    worldY - (anchor.y - size.height / 2f) / (newScale * density),
                                                )
                                                // 捏合不是拖动：按硬钳制走（缩放后相机范围也会随 scale 变化重算）。
                                                val range = cameraRange.value
                                                val next = if (range != null) {
                                                    BravaisFiniteWall.clampToCameraRange(requested, range)
                                                } else {
                                                    requested
                                                }
                                                centerX = next.x
                                                centerY = next.y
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
                                        val requested = BravaisWorldPoint(
                                            centerX - delta.x / (liveScale * density),
                                            centerY - delta.y / (liveScale * density),
                                        )
                                        // 有限拼贴：拖出范围时按阻尼弹性（松手再补间落回）。
                                        val range = cameraRange.value
                                        val next = if (range != null) {
                                            BravaisFiniteWall.rubberBandToRange(requested, range)
                                        } else {
                                            requested
                                        }
                                        centerX = next.x
                                        centerY = next.y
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
                                releaseTimeMs - lastSampleTime <= WallPanMotion.STALE_RELEASE_MS.toLong()
                            val speed = hypot(vx.toDouble(), vy.toDouble())
                            if (fresh && WallPanMotion.canCoast(speed)) {
                                val dirX = vx / speed.toFloat()
                                val dirY = vy / speed.toFloat()
                                takeOverPan()
                                val startX = centerX
                                val startY = centerY
                                val liveScale = baseScale * zoom
                                val inertia = WallPanMotion.createInertia(speed)
                                inertiaJob = inertiaScope.launch {
                                    val begin = withFrameNanos { it }
                                    while (isActive) {
                                        val now = withFrameNanos { it }
                                        val elapsedMs = (now - begin) / 1_000_000.0
                                        val state = inertia.next(elapsedMs)
                                        val requested = BravaisWorldPoint(
                                            startX - (state.value * dirX / (liveScale * density)).toFloat(),
                                            startY - (state.value * dirY / (liveScale * density)).toFloat(),
                                        )
                                        // 惯性不再弹性：每帧硬钳制（拖出范围的先贴回边界再滑）。
                                        val range = cameraRange.value
                                        val next = if (range != null) {
                                            BravaisFiniteWall.clampToCameraRange(requested, range)
                                        } else {
                                            requested
                                        }
                                        centerX = next.x
                                        centerY = next.y
                                        if (state.done) break
                                    }
                                    inertiaJob = null
                                }
                            }
                        }

                        // 松手（major `onPointerUp`）：dragging 结束；没起惯性就立即落回有限范围（超出时 0.42s 补间）。
                        draggingCamera.value = false
                        if (inertiaJob == null) {
                            val range = cameraRange.value
                            if (range != null) {
                                val current = BravaisWorldPoint(centerX, centerY)
                                val target = BravaisFiniteWall.clampToCameraRange(current, range)
                                if (abs(target.x - current.x) > 0.5f || abs(target.y - current.y) > 0.5f) {
                                    tweenCameraTo(target)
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
                                        // 起点磁贴：同一 Stage 换层时从这一格翻出 / 翻进（major `pendingOrigin`）。
                                        displayHost.pendingPushOrigin = hit.slot.key
                                        // 点带封面的集合卡：记下这张封面此刻的样子，
                                        // 真打开海报时从这里飞过去（major `noteCoverFlightSource`）。
                                        if (!card.isTrack && (card.coverAlbumId >= 0L || !card.coverUrl.isNullOrBlank())) {
                                            coverFlight.tileQuads[card.id]?.let { quad ->
                                                coverFlight.noteSource(
                                                    cardKey = card.id,
                                                    coverUrl = card.coverUrl,
                                                    coverAlbumId = card.coverAlbumId,
                                                    quad = quad,
                                                )
                                            }
                                        }
                                        currentOnSelect.value(card)
                                    }
                                    // 点空白处：收起聚焦卡。
                                    else -> expandedSlotKey = null
                                }
                            }
                        }
                    }
                    } finally {
                        // 手势被取消（major `onPointerCancel`）：dragging 结束并落回范围。
                        if (draggingCamera.value) {
                            draggingCamera.value = false
                            val range = cameraRange.value
                            if (range != null) {
                                val current = BravaisWorldPoint(centerX, centerY)
                                val target = BravaisFiniteWall.clampToCameraRange(current, range)
                                if (abs(target.x - current.x) > 0.5f || abs(target.y - current.y) > 0.5f) {
                                    tweenCameraTo(target)
                                }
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
                    rotationZ = tiltDeg
                    // 倾斜落定后转轴按设备像素取整（major `seamTransforms` 的 settled 写法），倾斜途中用原始 pivot。
                    val pivotX = if (tiltSettled) round(frame.tiltPivotX * density) / density else frame.tiltPivotX
                    val pivotY = if (tiltSettled) round(frame.tiltPivotY * density) / density else frame.tiltPivotY
                    transformOrigin = TransformOrigin(
                        if (size.width > 0f) pivotX * density / size.width else 0.5f,
                        if (size.height > 0f) pivotY * density / size.height else 0.5f,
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
                flips = displayed.flips,
                entrance = displayed.entrance,
                reducedMotion = reducedTransitions,
                currentCardId = currentCardId,
                performanceMode = performanceMode,
                isDark = isDark,
                wallLook = displayedLayer.look,
                stackEdges = look.collectionStackEdges,
                managingHidden = managingHidden,
                focusHost = focusHost,
                expandedOverlay = expandedOverlay,
                expandedChrome = expandedChrome,
                tiltDeg = tiltDeg,
                handoffSide = handoffSide,
            )
            WallLayer(
                tiles = plan.right,
                plates = plan.rightPlates,
                transformX = frame.second.x,
                transformY = frame.second.y,
                scale = scale,
                coverBackground = posterTint,
                loadCover = loadCover,
                flips = displayed.flips,
                entrance = displayed.entrance,
                reducedMotion = reducedTransitions,
                currentCardId = currentCardId,
                performanceMode = performanceMode,
                isDark = isDark,
                wallLook = displayedLayer.look,
                stackEdges = look.collectionStackEdges,
                managingHidden = managingHidden,
                focusHost = focusHost,
                expandedOverlay = expandedOverlay,
                expandedChrome = expandedChrome,
                tiltDeg = tiltDeg,
                handoffSide = handoffSide,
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
            val topPad = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
            Box(
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(start = 16.dp, top = topPad + 14.dp)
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
        // 倾斜的竖缝上下各多出一截出血（40vh），内容按 `seamTiltInsets` 缩进到转过去仍在视口内；
        // 海报不缩进、改用 `posterSafeArea` 把 UI 收进安全区（major `bravais.css` / `useBravaisFrame`）。
        val seamTilted = frame.axis == BravaisSeamAxis.X && !posterSeam && abs(tiltDeg) >= 0.001f
        // 倾斜的竖缝与海报都上下出血 40vh（major `bravais.css` / `bravaisPoster.css` 的 --bravais-*-bleed）。
        val seamBleed = if (frame.axis == BravaisSeamAxis.X && (seamTilted || posterSeam)) heightDp * 0.4f else 0f
        val seamBg = if (posterSeam) PosterBlock else bravaisSeamPaper(look)
        val seamInsets = if (seamTilted && seamFollowsTilt) {
            BravaisTiltGeometry.seamTiltInsets(targetOpenWidth, heightDp, tiltDeg)
        } else {
            BravaisTiltGeometry.TiltInsets(0f, 0f)
        }
        val posterSafe = if (posterSeam) {
            BravaisTiltGeometry.posterSafeArea(targetOpenWidth, heightDp, tiltDeg)
        } else {
            BravaisTiltGeometry.PosterSafeArea(1f, 0f)
        }
        // 缝里的菜单往哪边弹（major `seamPopAnchorFor`）：横缝在视口上半时往下，其余往上。
        val seamPopAnchor = BravaisMotion.seamPopAnchorFor(frame.axis, frame.seamScreenY, heightDp)
        // 交接翻进期间连缝一起藏掉，免得中央那块不透明缝面板盖住离开侧正在翻出的卡面。
        if (frame.seamVisible && !handoffIncoming) {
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
                        .background(seamBg)
                        .clipToBounds(),
                ) {
                    Box(
                        modifier = Modifier
                            .offset(y = ((frame.seamHeight - layoutSize) / 2f).dp)
                            .height(layoutSize.dp)
                            .fillMaxWidth()
                            .alpha(frame.contentOpacity),
                    ) {
                        CompositionLocalProvider(
                            LocalBravaisPosterSafeArea provides posterSafe,
                            LocalBravaisSeamPopAnchor provides seamPopAnchor,
                        ) { seam() }
                    }
                }
            } else {
                val bleed = seamBleed
                val boxHeight = heightDp + bleed * 2f
                Box(
                    modifier = Modifier
                        // 注意：这里**不写** y 偏移。Compose 的 Box 对高于父约束的子节点会垂直居中放置
                        // （实测 1.8 倍视口高的子盒在视口里天然落在 -0.4 视口高处，等价于上游
                        // `top: -40vh; height: 180vh`）。此前再叠一个 offset(y = -bleed) 会把整个出血盒
                        // 推到 -0.8 视口高：缝内容整体上漂 0.4 屏（标题出屏、底部动作跑到中段），转轴
                        // 也从视口半高落到 0.1 屏高处，缝纸和缝内信息就错位了。
                        .offset(x = frame.seamLeft.dp)
                        .width(frame.seamWidth.dp)
                        .requiredHeight(boxHeight.dp)
                        .graphicsLayer {
                            rotationZ = tiltDeg
                            // 转轴在缝自己的坐标里就是右缘、视口半高（倾斜出血时相对加高后的盒子；落定时按设备像素取整）。
                            val originY = if (bleed > 0f) {
                                val raw = (bleed + heightDp / 2f) / boxHeight
                                if (tiltSettled) round((bleed + heightDp / 2f) * density) / density / boxHeight else raw
                            } else {
                                0.5f
                            }
                            transformOrigin = TransformOrigin(1f, originY)
                        }
                        .shadow(
                            if (performanceMode) 8.dp else BravaisTexture.SEAM_SHADOW_RADIUS_DP.dp,
                            RectangleShape,
                        )
                        .background(seamBg)
                        .clipToBounds(),
                ) {
                    Box(
                        modifier = Modifier
                            .offset(
                                x = ((frame.seamWidth - layoutSize) / 2f).dp,
                                y = (bleed + seamInsets.top).dp,
                            )
                            .width(layoutSize.dp)
                            .height((heightDp - seamInsets.top - seamInsets.bottom).dp)
                            .alpha(frame.contentOpacity),
                    ) {
                        CompositionLocalProvider(
                            LocalBravaisPosterSafeArea provides posterSafe,
                            LocalBravaisSeamPopAnchor provides seamPopAnchor,
                        ) { seam() }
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
            val restoreEnter = rememberSeamEntrance(
                durationMs = BravaisMotion.SEAM_RESTORE_TAB_MS,
                reduced = reducedTransitions,
            )
            Box(
                modifier = Modifier
                    .align(if (onLeft) Alignment.CenterStart else Alignment.CenterEnd)
                    .heightIn(max = maxHeight * 0.6f)
                    .widthIn(min = 30.dp)
                    .seamEdgeTabIn(restoreEnter, onLeft = onLeft, reduced = reducedTransitions)
                    .shadow(12.dp, tabShape)
                    .clip(tabShape)
                    .background(paper)
                    .foliaTap {
                        if (onRestoreSeam != null) {
                            onRestoreSeam.invoke()
                        } else {
                            // 在当前视口重新裂开（reopenHere）：按 `planOpening` 取最近的块边界，相机让位把它带到正中。
                            val plan = BravaisTiltGeometry.planOpening(
                                center = liveCenter,
                                viewWidth = widthDp,
                                viewHeight = heightDp,
                                scale = baseScale * zoom,
                                width = targetOpenWidth,
                                poster = posterSeam,
                                axis = renderedAxis,
                                tiltDeg = tiltTargetDeg,
                            )
                            applyAnchor(plan.anchorX, plan.anchorY)
                            tweenCameraTo(plan.center)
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
    /** 这张磁贴此刻「面」的身份（major `bravaisFaceKey`）：翻牌按它比较前后（窗 / 透着的条目也要翻）。 */
    val faceKey: String? = null,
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

/** 世界坐标里的一个矩形（世界 dp）；让位轨迹的起止与落点都用它。 */
private data class WorldRect(val left: Float, val top: Float, val width: Float, val height: Float)

/** 一张卡从 from 滑到 to 的让位轨迹（major `useBravaisReflowDriver.ReflowTrack`），startNs 是开始时刻。 */
private data class ReflowTrack(val from: WorldRect, val to: WorldRect, val startNs: Long)

/** 让位轨迹在 nowNs 时刻的矩形：按 `BravaisReflowMotion.ease`（让位弹簧曲线）线性插值四个量。 */
private fun sampleReflowTrack(track: ReflowTrack, nowNs: Long): WorldRect {
    val total = BravaisReflowMotion.REFLOW_MS * 1_000_000L
    val progress = ((nowNs - track.startNs).toFloat() / total.toFloat()).coerceIn(0f, 1f)
    if (progress >= 1f) return track.to
    val eased = BravaisReflowMotion.ease(progress)
    return WorldRect(
        left = track.from.left + (track.to.left - track.from.left) * eased,
        top = track.from.top + (track.to.top - track.from.top) * eased,
        width = track.from.width + (track.to.width - track.from.width) * eased,
        height = track.from.height + (track.to.height - track.from.height) * eased,
    )
}

/** 某个 slot 未展开时的世界矩形（`shapeSlotFromKey`）。 */
private fun restingWorldRect(key: String, style: BravaisLayoutStyle): WorldRect? {
    val parts = key.split(',')
    val column = parts.getOrNull(0)?.toIntOrNull() ?: return null
    val row = parts.getOrNull(1)?.toIntOrNull() ?: return null
    val index = parts.getOrNull(2)?.toIntOrNull() ?: return null
    val slot = BravaisWall.blockSlots(column, row, style).getOrNull(index) ?: return null
    return WorldRect(slot.x, slot.y, slot.width, slot.height)
}

/** 展开某个 slot 后，该块 12 个 slot 的让位落点（世界矩形）；未展开时为空表。 */
private fun buildReflowTargets(expandedSlotKey: String?, style: BravaisLayoutStyle): Map<String, WorldRect> {
    if (expandedSlotKey == null) return emptyMap()
    val parts = expandedSlotKey.split(',')
    val column = parts.getOrNull(0)?.toIntOrNull() ?: return emptyMap()
    val row = parts.getOrNull(1)?.toIntOrNull() ?: return emptyMap()
    val index = parts.getOrNull(2)?.toIntOrNull() ?: return emptyMap()
    val slots = BravaisWall.blockSlots(column, row, style)
    val reflow = BravaisReflow.reflow(column, row, index, style) ?: return emptyMap()
    val out = LinkedHashMap<String, WorldRect>(slots.size)
    for (i in slots.indices) {
        val rect = reflow.getOrNull(i) ?: continue
        out[slots[i].key] = WorldRect(
            left = column * BravaisMetrics.blockWidth + rect.x * BravaisMetrics.PITCH,
            top = row * BravaisMetrics.blockHeight + rect.y * BravaisMetrics.PITCH,
            width = rect.cols * BravaisMetrics.PITCH - BravaisMetrics.GAP,
            height = rect.rows * BravaisMetrics.PITCH - BravaisMetrics.GAP,
        )
    }
    return out
}

/**
 * 世界场的裁剪：只排视口里的块（外加 overscan 与钉住的块），块内 12 个 slot 按模板落位、按锚点分左右。
 * 有限拼贴（[BravaisStageLayer.finite] 非空）只排世界内的块、按 rank 取条目（rank ≥ 条目数是空槽），
 * 隐藏的条目（移除第一段）也当作空槽；无限拼贴按循环取。
 * 屏幕矩形 = 世界 × scale + 各自半墙的 transform（左 / 右）。
 */
private fun buildPlan(
    layer: BravaisStageLayer,
    center: BravaisWorldPoint,
    anchorX: Float?,
    anchorY: Float?,
    frame: BravaisFrame,
    widthDp: Float,
    heightDp: Float,
    expandedSlotKey: String? = null,
    reflowTracks: Map<String, ReflowTrack> = emptyMap(),
    reflowTargets: Map<String, WorldRect> = emptyMap(),
    reflowNowNs: Long = 0L,
    layoutStyle: BravaisLayoutStyle = BravaisLayoutStyle.GRID,
): BravaisPlan {
    val scale = frame.scale
    if (scale <= 0f || widthDp <= 0f || heightDp <= 0f) return BravaisPlan(emptyList(), emptyList(), emptyList(), emptyList())
    val look = layer.look
    val reservedPerBlock = layer.reservedPerBlock
    val finite = layer.finite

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
    val cardsByKey = layer.items.associateBy { it.id }

    // 必须画出来、哪怕相机还没挪过去的块：展开卡与正在让位的轨迹所在的块。
    val pinnedBlockKeys = ArrayList<String>()
    if (expandedSlotKey != null) pinnedBlockKeys += expandedSlotKey
    reflowTracks.keys.forEach { pinnedBlockKeys += it }
    reflowTargets.keys.forEach { pinnedBlockKeys += it }
    val pinnedBlocks = pinnedBlockKeys.mapNotNullTo(HashSet()) { key ->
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
        // 有限拼贴的世界只有规划到的块：世界外的块不画底板、也没有磁贴。
        if (finite != null && slots.none { finite.rankOfSlot.containsKey(it.key) }) continue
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

        slots.forEachIndexed { _, slot ->
            // 让位（major `useBravaisReflowDriver`）：正在走轨迹就按让位弹簧曲线取此刻矩形，
            // 落定了就停在本次目标「让位表」上，否则就是原始 slot。
            val track = reflowTracks[slot.key]
            val target = reflowTargets[slot.key]
            val world = when {
                track != null -> sampleReflowTrack(track, reflowNowNs)
                target != null -> target
                else -> WorldRect(slot.x, slot.y, slot.width, slot.height)
            }
            val placed = slot.copy(x = world.left, y = world.top, width = world.width, height = world.height)
            val rect = Rect(
                left = placed.x * scale + layerX,
                top = placed.y * scale + layerY,
                right = (placed.x + placed.width) * scale + layerX,
                bottom = (placed.y + placed.height) * scale + layerY,
            )
            if (!isPinned && (rect.right < 0f || rect.left > widthDp || rect.bottom < 0f || rect.top > heightDp)) return@forEachIndexed

            val itemKey = layer.resolveItemKey(slot, layoutStyle)
            val card = itemKey?.let(cardsByKey::get)
            val reserved = layer.isReservedSlot(slot)
            val kind = if (card != null) {
                BravaisTileKind.CONTENT
            } else {
                BravaisLook.resolveEmptySlotKind(look, reserved, layer.mode)
            }
            val expanded = slot.key == expandedSlotKey
            val seeThrough = BravaisLook.isSeeThroughFace(look, kind, expanded)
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
                isExpanded = expanded,
                faceKey = BravaisLook.faceKey(card?.id, kind, seeThrough),
            )
            if (blockIsLeft) leftTiles += tile else rightTiles += tile
        }

        // 展开卡画在本半墙最上层（`.is-expanded` 的 z-index 20）。
        val targetList = if (blockIsLeft) leftTiles else rightTiles
        val at = targetList.indexOfLast { it.isExpanded }
        if (at >= 0 && at != targetList.lastIndex) targetList.add(targetList.removeAt(at))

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
    flips: Map<String, WallTransition.DisplayFlipStep>,
    entrance: WallTransition.Entrance?,
    reducedMotion: Boolean,
    currentCardId: String?,
    performanceMode: Boolean,
    isDark: Boolean,
    wallLook: LibraryWallLook,
    stackEdges: Boolean,
    managingHidden: Boolean,
    focusHost: BravaisFocusHost,
    expandedOverlay: (@Composable (cardId: String, worldScale: Float) -> Unit)? = null,
    expandedChrome: (@Composable (cardId: String, worldScale: Float) -> Unit)? = null,
    tiltDeg: Float = 0f,
    handoffSide: BravaisWallHandoff.Side = BravaisWallHandoff.Side.HOME,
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
                            flipStep = flips[tile.slot.key],
                            entrance = entrance,
                            reducedMotion = reducedMotion,
                            currentCardId = currentCardId,
                            isDark = isDark,
                            expanded = tile.isExpanded,
                            worldScale = scale,
                            wallLook = wallLook,
                            stackEdges = stackEdges,
                            managingHidden = managingHidden,
                            focusHost = focusHost,
                            expandedOverlay = expandedOverlay,
                            expandedChrome = expandedChrome,
                            tiltDeg = tiltDeg,
                            handoffSide = handoffSide,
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
    flipStep: WallTransition.DisplayFlipStep?,
    entrance: WallTransition.Entrance?,
    reducedMotion: Boolean,
    currentCardId: String?,
    isDark: Boolean,
    expanded: Boolean,
    worldScale: Float,
    wallLook: LibraryWallLook,
    stackEdges: Boolean,
    managingHidden: Boolean,
    focusHost: BravaisFocusHost,
    expandedOverlay: (@Composable (cardId: String, worldScale: Float) -> Unit)? = null,
    expandedChrome: (@Composable (cardId: String, worldScale: Float) -> Unit)? = null,
    /** 整层倾斜角（封面飞行回程量这一格时用）。 */
    tiltDeg: Float = 0f,
    /** 这一面墙在交接里的真实身份（资料库墙 HOME / Lattice 拼贴墙 LATTICE）。 */
    handoffSide: BravaisWallHandoff.Side = BravaisWallHandoff.Side.HOME,
) {
    val colors = FoliaTheme.colors
    val density = LocalDensity.current.density
    val coverFlight = LocalBravaisCoverFlight.current
    val handoff = LocalBravaisHandoff.current
    val handoffWall = handoff.wallState(handoffSide)
    var tileCenter by remember { mutableStateOf<BravaisWallHandoff.Point?>(null) }
    // 墙面灯光（面板里的「开灯 / 关灯」）：关灯才盖熄灯层，正在播放的那张豁免。
    val lightsOn = LocalWallLights.current
    // 状态栏高度（dp）：聚焦卡贴近屏幕顶部时，右上角那排快捷按钮额外下移，避免压在状态栏下面。
    val statusBarTopDp = WindowInsets.statusBars.asPaddingValues().calculateTopPadding().value

    // 面（内容 + 种类 + 透不透）与转场（major `BravaisTile` + `bravaisDisplay.resolveTileTransition`）：
    // - 翻牌：绕 Y 轴转到 90°·direction（150ms，`[.55,0,.9,.45]`）→ 换面 → 从 -90°·direction 转回（210ms，`[.2,.7,.25,1]`），
    //   按计划延迟 `step.delay`；
    // - 波次：内容层抬起 90（世界 dp）、缩到 0.88、淡出（280ms，`[.4,0,1,1]`），到入场时刻 gap 后落回（420ms，`[.2,.9,.3,1.04]`）；
    // - 降低动态效果：不翻转不抬起，90ms 淡出（ease-in）→ 换 → 90ms 淡入（ease-out），合计 180ms，不错开；
    // - 其余（没被安排 / 屏外 / 超额）：直接换；
    // - 整墙入场（entrance，只按 token 认）：没有出场段，磁贴保持抬起、按离视口左上角的错开落回（等待期间停在抬起，
    //   等价于 fill backwards）；降低动态效果换成 0.18s 淡入。入场途中数据更新只换内容，不重启落回。
    // 交接翻进侧的新屏首帧就侧立（±90° 都是零宽），避免 LaunchedEffect 生效前先闪出整面卡。
    val spin = remember {
        val s = handoff.session
        val incoming = s != null &&
            s.mode == BravaisWallHandoff.Mode.FLIP &&
            s.phase == BravaisWallHandoff.Phase.FLIPPING &&
            BravaisWallHandoff.resolveRole(s, handoffSide) == BravaisWallHandoff.Role.IN
        Animatable(if (incoming) -90f else 0f)
    }
    val wavePhase = remember { Animatable(0f) }
    val fadeAlpha = remember { Animatable(1f) }
    val targetFace = TileFace(card = tile.card, kind = tile.kind, seeThrough = tile.seeThrough)
    var shownFace by remember { mutableStateOf(targetFace) }
    val shownFaceKey = BravaisLook.faceKey(shownFace.card?.id, shownFace.kind, shownFace.seeThrough)
    val transition = WallTransition.resolveDisplayTileTransition(shownFaceKey, tile.faceKey, flipStep, reducedMotion)
    // 同一项的数据更新就地刷新；翻牌途中（转到 90° 之前）仍画旧面；降低动态效果的淡出直接画新面。
    val face = if (transition == WallTransition.TileTransition.FLIP) shownFace else targetFace
    val latestTargetFace by rememberUpdatedState(targetFace)
    // 整墙出场放完的那一次（token）：同一次里目标又变只换内容，不打断等着落回的入场。
    val waveOutDoneToken = remember { mutableStateOf<Int?>(null) }
    val mountEntranceToken = remember { entrance?.token }
    val mainJob = remember { mutableStateOf<Job?>(null) }
    val entranceJob = remember { mutableStateOf<Job?>(null) }
    // 进 / 出 Lattice 的翻牌交接：每张磁贴按到起点的屏幕距离错开翻半圈（major `useBravaisWallHandoff`）。
    val handoffSession = handoff.session
    // 交接结束或被新切换打断时强制归位：磁贴停在 ±90° 侧视为零宽，整面墙会变成空背景。
    LaunchedEffect(handoffSession?.id) {
        if (handoffSession == null) {
            mainJob.value?.cancel()
            mainJob.value = null
            spin.snapTo(0f)
            wavePhase.snapTo(0f)
            fadeAlpha.snapTo(1f)
        }
    }
    LaunchedEffect(handoffSession?.id, handoffSession?.phase, handoffSide, tileCenter != null) {
        val s = handoffSession ?: return@LaunchedEffect
        val center = tileCenter ?: return@LaunchedEffect
        if (s.mode != BravaisWallHandoff.Mode.FLIP) return@LaunchedEffect
        val role = BravaisWallHandoff.resolveRole(s, handoffSide) ?: return@LaunchedEffect
        // 两面墙在 FLIPPING 期间同时挂载，共用 startedAt / origin：
        // 离开侧每格 0→90°（spot.outAt 起），进来侧同位置从 −90°→0°（spot.inAt = outAt + 翻出 起），
        // 于是在 90° 处严丝合缝接上，翻满 180° 才换面，不会「翻到 90° 就跳页」。
        val leaving = s.phase == BravaisWallHandoff.Phase.FLIPPING && role == BravaisWallHandoff.Role.OUT
        val entering = s.phase == BravaisWallHandoff.Phase.FLIPPING && role == BravaisWallHandoff.Role.IN
        if (!leaving && !entering) return@LaunchedEffect
        val origin = s.origin ?: return@LaunchedEffect
        val pitchPx = BravaisMetrics.PITCH * worldScale * density
        val spot = BravaisWallHandoff.spot(
            rect = BravaisWallHandoff.Rect(center.x - 1f, center.y - 1f, 2f, 2f),
            origin = origin,
            pitchPx = pitchPx,
        )
        mainJob.value?.cancel()
        val job = launch {
            if (entering) {
                // 等待期间侧立零宽，绝不盖住离开侧正在翻出的卡面。
                spin.snapTo(-90f * spot.direction)
            }
            val at = (s.startedAt ?: SystemClock.uptimeMillis()) +
                (if (leaving) spot.outAt else spot.inAt).toLong()
            val wait = (at - SystemClock.uptimeMillis()).coerceAtLeast(0L)
            if (wait > 0L) delay(wait)
            if (leaving) {
                // 翻出用起步即转的缓动（而非先顿一下再甩到 90°），让逐格翻牌一点击就看得见。
                spin.animateTo(90f * spot.direction, tween(BravaisMotion.HANDOFF_FLIP_OUT_MS, easing = TileFlipInEase))
            } else {
                spin.animateTo(0f, tween(BravaisMotion.HANDOFF_FLIP_IN_MS, easing = TileFlipInEase))
            }
        }
        mainJob.value = job
        try {
            job.join()
        } finally {
            if (mainJob.value === job) mainJob.value = null
        }
    }
    // 整墙波次的动画只按 token 认（入场途中数据到达不重启）；普通翻牌按「这一步 + 目标」认。
    val animationKey = if (flipStep?.wave != null) {
        "wave:${flipStep.token}"
    } else {
        "${flipStep?.token ?: 0}|${flipStep?.delay ?: 0f}|${tile.faceKey}"
    }
    // 不把 `transition` 放进 key：换面后它自然变成 none，但转进动画还要接着放完（与上游把转进放在另一个 effect 等价）。
    LaunchedEffect(animationKey, reducedMotion) {
        val job = launch {
            val step = flipStep
            if (transition == WallTransition.TileTransition.NONE) return@launch
            if (transition == WallTransition.TileTransition.SWAP || step == null) {
                shownFace = latestTargetFace
                if (entranceJob.value?.isActive != true) {
                    spin.snapTo(0f)
                    wavePhase.snapTo(0f)
                    fadeAlpha.snapTo(1f)
                }
                return@launch
            }
            // 这一次整墙出场已经放完、正等着落回：只换内容（入场动画照常进行）。
            if (step.wave != null && waveOutDoneToken.value == step.token) {
                shownFace = latestTargetFace
                return@launch
            }
            entranceJob.value?.cancel()
            entranceJob.value = null
            spin.snapTo(0f)
            wavePhase.snapTo(0f)
            fadeAlpha.snapTo(1f)
            val fade = transition == WallTransition.TileTransition.FADE
            val wave = if (fade) null else step.wave
            if (fade) {
                fadeAlpha.animateTo(0f, tween(BravaisMotion.REDUCED_FADE_HALF_MS, easing = SeamFadeOutEase))
                shownFace = latestTargetFace
                fadeAlpha.animateTo(1f, tween(BravaisMotion.REDUCED_FADE_HALF_MS, easing = SeamFadeInEase))
            } else if (wave != null) {
                val outDelay = step.delay.roundToLong()
                if (outDelay > 0) delay(outDelay)
                wavePhase.animateTo(1f, tween(BravaisMotion.WAVE_OUT_MS, easing = TileWaveOutEase))
                waveOutDoneToken.value = step.token
                shownFace = latestTargetFace
                val gap = (wave.inDelay.toLong() - outDelay - BravaisMotion.WAVE_OUT_MS).coerceAtLeast(0L)
                if (gap > 0) delay(gap)
                wavePhase.animateTo(0f, tween(BravaisMotion.WAVE_IN_MS, easing = TileWaveInEase))
            } else {
                if (step.delay > 0f) delay(step.delay.roundToLong())
                val direction = step.direction
                spin.animateTo(90f * direction, tween(BravaisMotion.FLIP_OUT_MS, easing = TileFlipOutEase))
                shownFace = latestTargetFace
                spin.snapTo(-90f * direction)
                spin.animateTo(0f, tween(BravaisMotion.FLIP_IN_MS, easing = TileFlipInEase))
            }
        }
        mainJob.value = job
        job.join()
    }
    LaunchedEffect(entrance?.token) {
        val current = entrance ?: return@LaunchedEffect
        // 只给这一刻挂载的磁贴（原地重排时留在原地的不动）；入场窗口过了才挂载的不动。
        if (current.mountsOnly && current.token != mountEntranceToken) return@LaunchedEffect
        val now = SystemClock.uptimeMillis()
        val delayMs = WallTransition.entranceDelayMs(current, tile.slot, now) ?: return@LaunchedEffect
        mainJob.value?.cancel()
        mainJob.value = null
        val job = launch {
            waveOutDoneToken.value = null
            spin.snapTo(0f)
            if (current.reduced) {
                wavePhase.snapTo(0f)
                fadeAlpha.snapTo(0f)
                fadeAlpha.animateTo(
                    1f,
                    tween(BravaisMotion.REDUCED_FADE_MS, delayMillis = delayMs.toInt(), easing = SeamFadeInEase),
                )
            } else {
                fadeAlpha.snapTo(1f)
                wavePhase.snapTo(1f)
                wavePhase.animateTo(
                    0f,
                    tween(BravaisMotion.WAVE_IN_MS, delayMillis = delayMs.toInt(), easing = TileWaveInEase),
                )
            }
        }
        entranceJob.value = job
        job.join()
    }
    // 管理隐藏 / 批量未选中（major `.is-hidden`）：整张磁贴去色 + 半透明；熄灯 / 当前描边等其它层照旧。
    val dimmed = face.card?.dimmed == true

    Box(
        modifier = Modifier
            .fillMaxSize()
            // 封面飞行的回程终点（major `tileCoverQuad`）：每帧读这一格此刻在窗口里的矩形。
            .onGloballyPositioned { coords ->
                val card = tile.card
                if (card != null) {
                    val r = coords.boundsInWindow()
                    if (r.width > 0f && r.height > 0f) {
                        coverFlight.tileQuads[card.id] = r.toFlightQuad(tiltDeg)
                        val p = BravaisWallHandoff.Point((r.left + r.right) / 2f, (r.top + r.bottom) / 2f)
                        val prev = tileCenter
                        if (prev == null || kotlin.math.abs(prev.x - p.x) > 1f || kotlin.math.abs(prev.y - p.y) > 1f) {
                            tileCenter = p
                        }
                    }
                }
            }
            .then(if (dimmed) Modifier.bravaisDimmed() else Modifier)
            .graphicsLayer {
                if (reducedMotion) {
                    alpha = fadeAlpha.value
                } else {
                    val phase = wavePhase.value
                    alpha = (1f - phase) * fadeAlpha.value * if (handoffWall.hold) 0f else 1f
                    rotationY = spin.value
                    translationY = -BravaisMotion.WAVE_LIFT * phase * density
                    val liftScale = 1f + (BravaisMotion.WAVE_LIFT_SCALE - 1f) * phase
                    scaleX = liftScale
                    scaleY = liftScale
                    // 透视别太狠：距离越大越接近正交投影（默认 8×density 会明显梯形）。
                    cameraDistance = BravaisMotion.TILE_PERSPECTIVE_PX * density
                    transformOrigin = TransformOrigin.Center
                }
            },
    ) {
        when (face.kind) {
            // 空画框：只有一道主色 7% 的发丝线，内部透明（bravais.css .is-wall 的 inset 1px）。
            BravaisTileKind.WALL -> Box(
                modifier = Modifier
                    .fillMaxSize()
                    .border(0.5.dp, colors.primary.copy(alpha = 0.07f)),
            )

            BravaisTileKind.WINDOW -> Box(
                modifier = Modifier
                    .fillMaxSize()
                    // 交接 veil：透光档在墙面之下垫一层实色，窗合上，翻牌时不会露出 Lattice。
                    .then(
                        if (handoffWall.veilOn) {
                            Modifier.background(colors.background)
                        } else {
                            Modifier.background(
                                Brush.radialGradient(
                                    colors = listOf(colors.accent.copy(alpha = 0.10f), Color.Transparent),
                                ),
                            )
                        },
                    ),
            )

            else -> {
                val card = face.card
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
                    val lightsOut = !lightsOn && !isCurrent && !expanded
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
                                    enabled = isPortrait && !isCurrent && !expanded && !face.seeThrough,
                                    light = duoLight,
                                    dark = duoDark,
                                ),
                        ) {
                            if (!face.seeThrough) {
                                FoliaCover(
                                    key = if (!card.coverUrl.isNullOrBlank()) card.coverUrl else card.coverAlbumId,
                                    // URL/本地分支收进共享入口（D4）：CoverRepository 内部按来源分流
                                    // 并命中同一份缓存（在线歌单只有远端地址、本地卡才有专辑 id）。
                                    load = {
                                        if (card.coverAlbumId < 0 && card.coverUrl.isNullOrBlank()) {
                                            null
                                        } else {
                                            CoverRepository.load(card.coverAlbumId, card.coverUrl, 512)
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
                    }
                }
            }
        }
    }
}

/** 磁贴此刻画的「面」：内容、种类、透不透（major `BravaisTileFace`）。翻牌转到 90° 时整个换掉。 */
private data class TileFace(
    val card: BravaisCardUi?,
    val kind: BravaisTileKind,
    val seeThrough: Boolean,
)

/** 磁贴翻牌缓动（major `bravaisMotion.ts`）：转出 `[.55,0,.9,.45]`，转进 `[.2,.7,.25,1]`。 */
private val TileFlipOutEase = CubicBezierEasing(0.55f, 0f, 0.9f, 0.45f)
private val TileFlipInEase = CubicBezierEasing(0.2f, 0.7f, 0.25f, 1f)

/** 整墙波次缓动：出场 `[.4,0,1,1]`，入场 `[.2,.9,.3,1.04]`。 */
private val TileWaveOutEase = CubicBezierEasing(0.4f, 0f, 1f, 1f)
private val TileWaveInEase = CubicBezierEasing(0.2f, 0.9f, 0.3f, 1.04f)

/** 降低动态效果的淡入淡出（CSS ease-in / ease-out）。 */
private val SeamFadeOutEase = CubicBezierEasing(0.42f, 0f, 1f, 1f)
private val SeamFadeInEase = CubicBezierEasing(0f, 0f, 0.58f, 1f)

/** 翻牌 / 整墙波次 / 入场判断「在不在屏上」的外扩（major `useBravaisDisplay.FLIP_OVERSCAN`）。 */
private const val FLIP_OVERSCAN = 160f

/** 移除第一段放完到第二段之间的缓冲（major `useBravaisDisplay.REMOVAL_SETTLE_MS`）。 */
private const val REMOVAL_SETTLE_MS = 40L

/** 转场 effect 用的此刻视角快照（对应 major `frameRef.current` 的读写时刻语义）。 */
private data class TransitionEnv(
    val center: BravaisWorldPoint,
    val frame: BravaisFrame,
    val widthDp: Float,
    val heightDp: Float,
    val scale: Float,
    val tiltDeg: Float,
    val tiltLiftY: Float,
    val anchorX: Float?,
    val anchorY: Float?,
    val renderedAxis: BravaisSeamAxis,
    val openWidth: Float,
    val seamEdge: Float,
    val layoutStyle: BravaisLayoutStyle,
    val reduced: Boolean,
)

private data class TransitionRanges(
    val viewport: WallTransition.Bounds,
    val visible: WallTransition.Bounds,
)

private data class PlannedTransition(
    val steps: Map<String, WallTransition.DisplayFlipStep>,
    val durationMs: Float,
)

/**
 * 翻牌 / 整墙波次与入场的两个范围（major `getFlipRanges` + `getVisibleWorldBounds`）：
 * 视口本身（不按缝放宽；波次与入场从它左上角量）和「会动的那一片」（按缝放宽、外扩 [FLIP_OVERSCAN]）；
 * 两者都按倾斜放宽（含换锚点时垫起的一段）。
 */
private fun flipRangesFor(env: TransitionEnv): TransitionRanges? {
    val scale = env.scale
    if (scale <= 0f || env.widthDp <= 0f || env.heightDp <= 0f) return null
    val lift = if (env.anchorX == null) 0f else env.tiltLiftY / scale
    val reach = if (abs(env.tiltDeg) >= 0.001f && env.anchorX != null) {
        BravaisTiltGeometry.getTiltReach(env.widthDp, env.heightDp, env.frame.tiltPivotX, env.frame.tiltPivotY, env.tiltDeg)
    } else {
        null
    }
    fun bounds(seamWidth: Float, seamHeight: Float, overscan: Float): WallTransition.Bounds {
        var left = env.center.x - (env.widthDp / 2f + seamWidth) / scale - overscan
        var right = env.center.x + (env.widthDp / 2f + seamWidth) / scale + overscan
        var top = env.center.y - (env.heightDp / 2f + seamHeight) / scale - overscan - lift
        var bottom = env.center.y + (env.heightDp / 2f + seamHeight) / scale + overscan - lift
        if (reach != null) {
            left -= reach.left / scale
            right += reach.right / scale
            top -= reach.top / scale
            bottom += reach.bottom / scale
        }
        return WallTransition.Bounds(left, right, top, bottom)
    }
    val seamWidth = if (env.renderedAxis == BravaisSeamAxis.X) env.frame.seamWidth else 0f
    val seamHeight = if (env.renderedAxis == BravaisSeamAxis.Y) env.frame.seamHeight else 0f
    return TransitionRanges(
        viewport = bounds(0f, 0f, 0f),
        visible = bounds(seamWidth, seamHeight, FLIP_OVERSCAN),
    )
}

/**
 * 转场要比较的 slot（major `slotsRef.current`）：屏内已渲染的 slot（[extraSlots]）、
 * 前后两层有限世界里的全部 slot、以及可见范围覆到的块（按 [style]）。
 */
private fun collectTransitionSlots(
    visible: WallTransition.Bounds,
    style: BravaisLayoutStyle,
    layers: List<BravaisStageLayer>,
    extraSlots: List<BravaisSlot>,
): List<BravaisSlot> {
    val out = LinkedHashMap<String, BravaisSlot>()
    extraSlots.forEach { out.putIfAbsent(it.key, it) }
    layers.forEach { layer ->
        layer.finite?.order?.forEach { out.putIfAbsent(it.key, it) }
    }
    val blockWidth = BravaisMetrics.blockWidth
    val blockHeight = BravaisMetrics.blockHeight
    val columnFrom = floor(visible.left / blockWidth).toInt()
    val columnTo = floor(visible.right / blockWidth).toInt()
    val rowFrom = floor(visible.top / blockHeight).toInt()
    val rowTo = floor(visible.bottom / blockHeight).toInt()
    for (row in rowFrom..rowTo) {
        for (column in columnFrom..columnTo) {
            for (slot in BravaisWall.blockSlots(column, row, style)) out.putIfAbsent(slot.key, slot)
        }
    }
    return out.values.toList()
}

private fun diffTransitionChanges(
    before: BravaisStageLayer?,
    after: BravaisStageLayer,
    slots: List<BravaisSlot>,
    style: BravaisLayoutStyle,
): List<WallTransition.FlipSlotChange> = slots.map { slot ->
    WallTransition.FlipSlotChange(
        slot = slot,
        from = before?.resolveFaceKey(slot, style),
        to = after.resolveFaceKey(slot, style),
    )
}

/** 排一次翻牌（major `planFlipFor`）：视口范围未知时返回 null（不排、不消耗帧）。 */
private fun planFlipFor(
    host: BravaisDisplayHost,
    before: BravaisStageLayer?,
    after: BravaisStageLayer,
    origin: WallTransition.FlipOrigin,
    env: TransitionEnv,
    slots: List<BravaisSlot>,
): PlannedTransition? {
    val ranges = flipRangesFor(env) ?: return null
    val token = host.nextToken()
    val plan = WallTransition.planFlip(
        changes = diffTransitionChanges(before, after, slots, env.layoutStyle),
        origin = origin,
        visible = ranges.visible,
    )
    return PlannedTransition(WallTransition.toFlipSteps(token, plan), plan.durationMs)
}

/** 排一次整墙出场 → 入场（major `planWaveFor`）。 */
private fun planWaveFor(
    host: BravaisDisplayHost,
    before: BravaisStageLayer?,
    after: BravaisStageLayer,
    env: TransitionEnv,
    slots: List<BravaisSlot>,
): PlannedTransition? {
    val ranges = flipRangesFor(env) ?: return null
    val token = host.nextToken()
    val plan = WallTransition.planWallWave(
        changes = diffTransitionChanges(before, after, slots, env.layoutStyle),
        viewport = ranges.viewport,
        visible = ranges.visible,
    )
    return PlannedTransition(WallTransition.toWaveSteps(token, plan), plan.durationMs.toFloat())
}

/** 排一次整墙入场（major `planEntrance`）：视口范围未知时返回 null（不排、不消耗帧）。 */
private fun planEntranceFor(host: BravaisDisplayHost, env: TransitionEnv): WallTransition.Entrance? {
    val ranges = flipRangesFor(env) ?: return null
    val token = host.nextToken()
    return WallTransition.planEntrance(
        token = token,
        viewport = ranges.viewport,
        startedAtMs = SystemClock.uptimeMillis(),
        reduced = env.reduced,
    )
}


