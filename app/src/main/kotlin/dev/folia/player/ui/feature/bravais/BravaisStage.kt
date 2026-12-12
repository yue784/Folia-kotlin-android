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
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import androidx.compose.ui.unit.sp
import dev.folia.domain.model.BravaisFrame
import dev.folia.domain.model.BravaisLayoutStyle
import dev.folia.domain.model.BravaisFrameGeometry
import dev.folia.domain.model.BravaisMetrics
import dev.folia.domain.model.BravaisReflow
import dev.folia.domain.model.BravaisMotion
import dev.folia.domain.model.BravaisScalePolicy
import dev.folia.domain.model.BravaisSeamLevel
import dev.folia.domain.model.BravaisSeamSpec
import dev.folia.domain.model.BravaisSlot
import dev.folia.domain.model.BravaisSurface
import dev.folia.domain.model.BravaisTexture
import dev.folia.domain.model.BravaisTileKind
import dev.folia.domain.model.BravaisWall
import dev.folia.domain.model.BravaisWorldPoint
import dev.folia.domain.model.LibraryWallLook
import dev.folia.domain.model.LibraryWallLookState
import dev.folia.domain.model.LibraryWallLookRules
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
     * 基准缩放档的取数来源：首页 / 集合页用 [BravaisScalePolicy.BRAVAIS]（0.44 / 0.54 / 0.65），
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
        // 缝宽与倾斜都来自契约的纯规则：缝留出多少、整层转多少度，只在这一处决定。
        val targetOpenWidth = BravaisSeamSpec.openWidth(surface, seamLevel, widthDp)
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
        // 降级动效 / 有限拼贴时不倾斜（resolveTiltDeg 返回 0，自然回正）。
        val tiltTarget = if (!dynamicBackground) {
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
        var anchorX by rememberSaveable(surface) { mutableStateOf<Float?>(null) }

        // 首次展开：锚点取离视图中心最近的块边界，相机让位把缝带到正中（blockSeamPlan 的居中结果）。
        if (targetOpenWidth > 0f && anchorX == null) {
            val boundary = BravaisFrameGeometry.nearestSeamBoundaryX(centerX)
            anchorX = boundary
            centerX = boundary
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
        val frame = BravaisFrameGeometry.compute(
            center = center,
            anchorX = if (targetOpenWidth > 0f) anchorX else null,
            viewWidth = widthDp,
            viewHeight = heightDp,
            scale = scale,
            // 缝用 0.36s 时钟、相机让位用 0.42s 时钟；扫码窗口与竖轨都以视觉帧为准。
            openWidth = seamOpen,
            contentWidth = targetOpenWidth,
            cameraOpenWidth = cameraOpen,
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
            items, look.look, reserved, center.x, center.y, anchorX, frame, widthDp, heightDp,
            reflowSlotKey, expandedSlotKey, reflowProgress.value,
        ) {
            buildPlan(
                items = items,
                look = look.look,
                reservedPerBlock = reserved,
                center = center,
                anchorX = anchorX,
                frame = frame,
                widthDp = widthDp,
                heightDp = heightDp,
                reflowSlotKey = reflowSlotKey,
                expandedSlotKey = expandedSlotKey,
                reflowProgress = reflowProgress.value,
                layoutStyle = layoutStyle,
            )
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
                val targetX = if (anchorX != null) {
                    // 开着缝的墙（集合页）相机由缝锚点决定，锚点也要跟着挪。
                    BravaisFrameGeometry.nearestSeamBoundaryX(focusX).also { anchorX = it }
                } else {
                    focusX
                }
                // 进墙那次直接摆过去（sonnet `instant`），之后的切歌沿 0.42s 补间滑过去。
                // 这里不再等一帧：`buildPlan` 会把 `expandedSlotKey` 所在的块钉进遍历范围并跳过
                // 屏幕裁剪，所以相机与展开同帧生效也有让位表可插值。
                if (isEntry) {
                    centerX = targetX
                    centerY = focusY
                } else {
                    // 从「此刻画面上的位置」起步，不从 centerX 起步：上一次补间还没走完时
                    // centerX 仍是旧起点，直接从它开始会让画面往回跳。
                    panFrom = center
                    panTarget = BravaisWorldPoint(targetX, focusY)
                }
            }
            expandedSlotKey = target.key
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
                            val inSeam = f.seamVisible && x >= f.seamLeft && x <= f.seamLeft + f.seamWidth
                            if (!inSeam) {
                                val tiles = pressedPlan.left + pressedPlan.right
                                val hit = tiles.lastOrNull { it.card != null && it.rect.contains(Offset(x, y)) }
                                val card = hit?.card
                                // 展开卡右下角的「播放」按钮（手势层盖在墙之上，命中在这里判）。
                                // 按钮按屏幕尺寸排版（见 TileFace 的 1/s 还原），命中区同样是屏幕 dp。
                                val pillW = EXPANDED_PILL_WIDTH
                                val pillH = EXPANDED_PILL_HEIGHT
                                val pillRight = EXPANDED_PILL_RIGHT
                                val pillBottom = EXPANDED_PILL_BOTTOM
                                // 有外部 chrome 时那颗 pill 不画（TileFace 走 expandedChrome 分支），
                                // 它的命中区也就不能再生效，否则会命中一块空白。
                                val onPlayPill = expandedChrome == null && hit != null && hit.isExpanded && card != null &&
                                    x >= hit.rect.right - pillRight - pillW &&
                                    x <= hit.rect.right - pillRight &&
                                    y >= hit.rect.bottom - pillBottom - pillH &&
                                    y <= hit.rect.bottom - pillBottom
                                when {
                                    onPlayPill -> {
                                        expandedSlotKey = null
                                        currentOnSelect.value(card)
                                    }
                                    // 曲目卡：第一下就地展开（块内让位），再点一次播放（契约 18 号 §4.7）。
                                    card != null && card.isTrack -> {
                                        if (expandedSlotKey == hit.slot.key) {
                                            expandedSlotKey = null
                                            currentOnSelect.value(card)
                                        } else {
                                            expandedSlotKey = hit.slot.key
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
                transformX = frame.leftX,
                transformY = frame.layerY,
                scale = scale,
                coverBackground = posterTint,
                loadCover = loadCover,
                flipEpoch = flipEpoch,
                reducedMotion = reducedMotion,
                currentCardId = currentCardId,
                performanceMode = performanceMode,
                isDark = isDark,
                expandedOverlay = expandedOverlay,
                expandedChrome = expandedChrome,
            )
            WallLayer(
                tiles = plan.right,
                plates = plan.rightPlates,
                transformX = frame.rightX,
                transformY = frame.layerY,
                scale = scale,
                coverBackground = posterTint,
                loadCover = loadCover,
                flipEpoch = flipEpoch,
                reducedMotion = reducedMotion,
                currentCardId = currentCardId,
                performanceMode = performanceMode,
                isDark = isDark,
                staggerBase = plan.left.size,
                expandedOverlay = expandedOverlay,
                expandedChrome = expandedChrome,
            )
        }

        // 缝层：与墙同一个倾斜（绕缝右缘 + 半高），但**画在手势层之上**，缝里的页签 / 按钮才点得到。
        // 容器只占缝的矩形：缝外的区域照常命中下面的手势层。
        if (frame.seamVisible) {
            // 缝内容按「未挤窄的开口宽」排版（翻转不重排），多出来的两侧被容器裁掉，随宽度淡出。
            val layoutWidth = targetOpenWidth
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
                        .offset(x = ((frame.seamWidth - layoutWidth) / 2f).dp)
                        .width(layoutWidth.dp)
                        .fillMaxHeight()
                        .alpha(frame.contentOpacity),
                ) {
                    seam()
                }
            }
        }

        // 收起（被拖出屏）：屏幕侧边一枚竖排标签，点它在当前视口重新裂开（seamPlan 的 collapsed）。
        if (frame.collapsed && seamLabel.isNotBlank()) {
            val onLeft = frame.collapsedSideLeft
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
                        // 在当前视口重新裂开（reopenHere）：取最近的块边界，相机让位把它带到正中。
                        val boundary = BravaisFrameGeometry.nearestSeamBoundaryX(centerX)
                        anchorX = boundary
                        centerX = boundary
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

/** 展开卡播放按钮的屏幕尺寸（与 TileFace 里的 44dp 高 / 18dp 内边距一致）。 */
private const val EXPANDED_PILL_HEIGHT = 44f
private const val EXPANDED_PILL_WIDTH = 92f
private const val EXPANDED_PILL_RIGHT = 24f
private const val EXPANDED_PILL_BOTTOM = 24f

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

    // getViewWorldBounds + seam 放宽（竖缝只放宽左右）+ overscan。
    val seamSlack = frame.seamWidth
    val worldLeft = center.x - (widthDp / 2f + seamSlack) / scale - OVERSCAN_WORLD
    val worldRight = center.x + (widthDp / 2f + seamSlack) / scale + OVERSCAN_WORLD
    val worldTop = center.y - (heightDp / 2f) / scale - OVERSCAN_WORLD
    val worldBottom = center.y + (heightDp / 2f) / scale + OVERSCAN_WORLD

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
        val blockIsLeft = BravaisFrameGeometry.isLeftHalf(column * blockWidth, anchorX)
        val layerX = if (blockIsLeft) frame.leftX else frame.rightX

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
                top = placed.y * scale + frame.layerY,
                right = (placed.x + placed.width) * scale + layerX,
                bottom = (placed.y + placed.height) * scale + frame.layerY,
            )
            if (!isPinned && (rect.right < 0f || rect.left > widthDp || rect.bottom < 0f || rect.top > heightDp)) return@forEachIndexed

            val index = BravaisWall.itemIndex(slot, items.size, reservedPerBlock, wrapOffset = 0, style = layoutStyle)
            val card = index?.let(items::getOrNull)
            val reserved = mask?.getOrNull(slot.slotIndex) == true
            val kind = BravaisWall.tileKind(hasItem = card != null, reserved = reserved)
            val seeThrough = BravaisWall.isSeeThrough(look, kind)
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
    expandedOverlay: (@Composable (cardId: String, worldScale: Float) -> Unit)? = null,
    expandedChrome: (@Composable (cardId: String, worldScale: Float) -> Unit)? = null,
) {
    val colors = FoliaTheme.colors
    val density = LocalDensity.current.density
    // 墙面灯光（面板里的「开灯 / 关灯」）：关灯才盖熄灯层，正在播放的那张豁免。
    val lightsOn = LocalWallLights.current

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

    Box(
        modifier = Modifier
            .fillMaxSize()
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
                    Box(modifier = Modifier.fillMaxSize().background(coverBackground)) {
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

                        // 熄灯（`.is-lights-out`）：**关灯时**非当前卡压到 opacity .82，当前卡豁免
                        // （`wall.css` 的 `.lattice-poster:not(.is-current)`）。
                        if (!lightsOn && currentCardId != null && card.id != currentCardId) {
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .background(
                                        (if (isDark) Color.Black else Color.White)
                                            .copy(alpha = 1f - BravaisTexture.LIGHTS_OUT_OPACITY),
                                    ),
                            )
                        }

                        // 左上角序号（`.lattice-poster-badge`：top/left 14、padding 5×8、11px/800、0.12em、底 62%）；
                        // 正在播放的那张把字借给强调色、底压到 78%（`.is-current`）。
                        val badgeCurrent = card.id == currentCardId
                        Box(
                            modifier = Modifier
                                .align(Alignment.TopStart)
                                .padding(start = 14.dp, top = 14.dp)
                                .background(Color.Black.copy(alpha = if (badgeCurrent) 0.78f else 0.62f))
                                .padding(horizontal = 8.dp, vertical = 5.dp),
                        ) {
                            Text(
                                text = card.tag,
                                color = if (badgeCurrent) colors.accent else Color.White,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.ExtraBold,
                                letterSpacing = 1.32.sp,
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
                            else -> typeTitle
                        }
                        Column(
                            modifier = copyModifier,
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
                                lineHeight = (titleSize * when {
                                    lyricsInsteadOfCopy -> 1.2f
                                    expanded -> 0.95f
                                    else -> 0.96f
                                }).sp,
                                letterSpacing = (-0.045f * titleSize).sp,
                                fontWeight = FontWeight.Bold,
                                maxLines = when {
                                    lyricsInsteadOfCopy -> 1
                                    expanded -> 2
                                    else -> 3
                                },
                                overflow = TextOverflow.Ellipsis,
                            )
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

                        // 展开卡底部控件（`.lattice-poster-controls`：left 32 / right 24 / bottom 28）。
                        // 队列拼贴从这里接上真正的 transport + 进度条；首页 / 集合页没有这个 lambda，
                        // 仍用原来那颗「播放」按钮。
                        if (expanded && expandedChrome != null) {
                            Box(
                                modifier = Modifier
                                    .align(Alignment.BottomStart)
                                    .fillMaxWidth()
                                    .padding(start = 32.dp, end = 24.dp, bottom = 28.dp),
                            ) {
                                expandedChrome(card.id, worldScale)
                            }
                        } else if (expanded) {
                            // 集合卡上唯一的那颗动作（`LatticeChrome.css .lattice-open-collection`）：
                            // 手机档 86 高、内边距 0 28 0 22、图标 30、字 22/650、圆角 20。
                            Box(
                                modifier = Modifier
                                    .align(Alignment.BottomStart)
                                    .padding(start = 32.dp, bottom = 28.dp)
                                    .height(86.dp)
                                    .clip(RoundedCornerShape(20.dp))
                                    .background(Color.White.copy(alpha = 0.16f))
                                    .border(
                                        width = 1.dp,
                                        color = Color.White.copy(alpha = 0.22f),
                                        shape = RoundedCornerShape(20.dp),
                                    )
                                    .padding(start = 22.dp, end = 28.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Icon(
                                        imageVector = FoliaIcons.PlayArrow,
                                        contentDescription = null,
                                        tint = Color.White,
                                        modifier = Modifier.size(30.dp),
                                    )
                                    Spacer(Modifier.width(8.dp))
                                    Text(
                                        text = "播放",
                                        color = Color.White,
                                        fontSize = 22.sp,
                                        fontWeight = FontWeight.SemiBold,
                                    )
                                }
                            }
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

                        // 正在播放（wall.css `.is-current`）：2dp 强调色描边 + 内发光（inset 15px -7px 46%）。
                        // 画在最上层，压过熄灯层：非当前卡被压暗，当前卡反而勾一圈亮边。
                        if (card.id == currentCardId) {
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .border(2.dp, colors.accent)
                                    .background(
                                        Brush.horizontalGradient(
                                            0f to colors.accent.copy(alpha = 0.46f),
                                            0.14f to Color.Transparent,
                                            0.86f to Color.Transparent,
                                            1f to colors.accent.copy(alpha = 0.28f),
                                        ),
                                    ),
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


