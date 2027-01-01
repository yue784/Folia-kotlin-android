package dev.folia.player.ui.kit

import android.os.Build
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlurEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * 玻璃材质（对齐上游 `backdrop-filter` 的那一层）：把背景内容录进一个 GraphicsLayer，玻璃表面再把
 * 这块内容放大/错位、加模糊后裁进自己的圆角里，上面再叠上游的那一层底色（rgba(0,0,0,.4) 之类）。
 *
 * 上游材质全部是「底色 + backdrop-filter: blur(Npx) + 1px 边 + 投影」：
 * - 播放页面板：`bg-[var(--pn-glass)]`(80%) + `backdrop-blur-[40px]` + `rounded-[20px]`；
 * - 墙面工具面板 / 队列浮岛：`rgb(0 0 0 / 40%)` + `backdrop-filter: blur(24px)`；
 * - 底部胶囊：`bg-black/40` 或 `bg-black/20` + `backdrop-blur-xl`（24px）；
 * - 胶囊浮层（命令 / 槽位更换）：`bg-black/40` + `backdrop-blur-xl`。
 *
 * 使用方式：
 * 1. 背景内容（必须是玻璃的**前面已画完的同级节点**）加 [foliaBackdropSource]；
 * 2. 玻璃表面用 [FoliaGlassBox]，传入同一个 [FoliaBackdrop]。
 *
 * 低版本（API < 31 没有 RenderEffect，或独立窗口拿不到背景源）退回实色窗底 `--st-win`
 * （[dev.folia.player.ui.theme.FoliaPanelColors.solidDark] / [dev.folia.player.ui.theme.FoliaPanelColors.solidLight]），
 * 不自己调高半透明底的 alpha 去近似。
 */
@Stable
class FoliaBackdrop internal constructor(internal val layer: GraphicsLayer) {
    /** 背景录制节点在窗口根坐标里的原点。 */
    internal var origin: Offset = Offset.Zero
}

/** 创建一个背景录制句柄。 */
@Composable
fun rememberFoliaBackdrop(): FoliaBackdrop {
    val layer = rememberGraphicsLayer()
    return remember(layer) { FoliaBackdrop(layer) }
}

/** 标记背景内容并录制它；上层玻璃可据此画出真实的背景模糊（backdrop-filter）。 */
fun Modifier.foliaBackdropSource(backdrop: FoliaBackdrop): Modifier =
    this
        .onGloballyPositioned { backdrop.origin = it.positionInRoot() }
        .drawWithContent {
            backdrop.layer.record { this@drawWithContent.drawContent() }
            drawLayer(backdrop.layer)
        }

/** 当前设备能否画 RenderEffect 背景模糊（Android 12+ / API 31+）。 */
private fun supportsBackdropBlur(): Boolean = Build.VERSION.SDK_INT >= 31

/**
 * 玻璃表面容器：投影 → 圆角裁切 → 模糊背景（[backdrop] 可用时）→ 上游底色 [fill] → 1dp 描边 → 内容。
 *
 * @param backdrop 背景录制句柄；null（如 Popup 独立窗口、低版本）时退回纯底色。
 * @param blurRadius 上游的 backdrop blur 半径（24/40dp）。
 * @param fill 上游那层底色（已含 alpha）。叠在模糊背景之上。
 * @param fallbackFill 没有模糊时用的实色窗底（`--st-win`）。
 * @param shadowColor/​shadowElevation 上游投影（Compose shadow 的 elevation 近似 CSS 的 blur 半径）。
 */
@Composable
fun FoliaGlassBox(
    backdrop: FoliaBackdrop?,
    blurRadius: Dp,
    fill: Color,
    shape: Shape,
    modifier: Modifier = Modifier,
    fallbackFill: Color = fill,
    borderColor: Color? = null,
    borderWidth: Dp = 1.dp,
    shadowElevation: Dp = 0.dp,
    shadowColor: Color = Color.Black,
    /** 背景饱和度（对齐上游面板的 `backdrop-saturate-[1.3]`）；1f = 不调。 */
    saturation: Float = 1f,
    content: @Composable BoxScope.() -> Unit,
) {
    val blurred = backdrop != null && supportsBackdropBlur()
    Box(
        modifier = modifier
            .then(
                if (shadowElevation > 0.dp) {
                    Modifier.shadow(
                        elevation = shadowElevation,
                        shape = shape,
                        clip = false,
                        ambientColor = shadowColor,
                        spotColor = shadowColor,
                    )
                } else {
                    Modifier
                },
            )
            .clip(shape),
    ) {
        if (blurred) {
            BackdropBlurLayer(
                backdrop = backdrop!!,
                blurRadius = blurRadius,
                saturation = saturation,
                modifier = Modifier.matchParentSize(),
            )
        } else {
            // 拿不到背景模糊（API < 31 / 独立窗口）时退回实色窗底。
            Box(Modifier.matchParentSize().background(fallbackFill))
        }
        if (fill.alpha > 0f) {
            Box(Modifier.matchParentSize().background(fill))
        }
        if (borderColor != null) {
            Box(Modifier.matchParentSize().border(borderWidth, borderColor, shape))
        }
        content()
    }
}

@Composable
private fun BackdropBlurLayer(
    backdrop: FoliaBackdrop,
    blurRadius: Dp,
    saturation: Float,
    modifier: Modifier = Modifier,
) {
    val density = LocalDensity.current
    val radiusPx = with(density) { blurRadius.toPx() }
    var origin by remember { mutableStateOf(Offset.Zero) }
    Box(
        modifier = modifier
            .onGloballyPositioned { origin = it.positionInRoot() }
            .graphicsLayer {
                // 录制层只在自己的边界内被模糊/采样，避免整屏重绘与边缘溢出。
                clip = true
                renderEffect = if (radiusPx > 0f) {
                    BlurEffect(radiusPx, radiusPx, TileMode.Clamp)
                } else {
                    null
                }
                colorFilter = if (saturation != 1f) {
                    ColorFilter.colorMatrix(ColorMatrix().apply { setToSaturation(saturation) })
                } else {
                    null
                }
            }
            .drawWithContent {
                // 背景层是按根坐标录的；挪到当前玻璃节点的本地坐标里。
                val dx = backdrop.origin.x - origin.x
                val dy = backdrop.origin.y - origin.y
                translate(left = dx, top = dy) {
                    drawLayer(backdrop.layer)
                }
            },
    )
}

/**
 * 独立窗口（Compose Popup / Dialog）的「背景模糊」：Android 12+ 的 `FLAG_BLUR_BEHIND` +
 * `setBlurBehindRadius` 由系统把该窗口后方的界面（也就是宿主窗口）模糊掉，等同于 CSS backdrop-filter，
 * 用来给墙面工具浮层（目前是 Popup 窗口）还原上游的 24px 玻璃模糊。
 *
 * 窗口必须刚好包住玻璃面板，否则会把整屏都糊掉——所以新的 `WallToolsDock` 用紧贴内容的 Popup 尺寸。
 *
 * @return 系统是否接受并启用了模糊（false 时调用方应改用更高的 fallback 底色）。
 */
@Composable
fun rememberWindowBlurBehind(radius: Dp): Boolean {
    val view = androidx.compose.ui.platform.LocalView.current
    val density = LocalDensity.current
    val radiusPx = with(density) { radius.toPx().toInt() }
    var enabled by remember { mutableStateOf(false) }
    androidx.compose.runtime.DisposableEffect(view, radiusPx) {
        enabled = applyWindowBlurBehind(view, radiusPx)
        onDispose { clearWindowBlurBehind(view) }
    }
    return enabled
}

private fun applyWindowBlurBehind(view: android.view.View, radiusPx: Int): Boolean {
    if (Build.VERSION.SDK_INT < 31) return false
    return runCatching {
        val root = view.rootView
        val params = root.layoutParams as? android.view.WindowManager.LayoutParams ?: return false
        val wm = root.context.getSystemService(android.view.WindowManager::class.java) ?: return false
        if (!wm.isCrossWindowBlurEnabled) return false
        params.flags = params.flags or android.view.WindowManager.LayoutParams.FLAG_BLUR_BEHIND
        params.setBlurBehindRadius(radiusPx.coerceAtLeast(1))
        wm.updateViewLayout(root, params)
        true
    }.getOrDefault(false)
}

private fun clearWindowBlurBehind(view: android.view.View) {
    if (Build.VERSION.SDK_INT < 31) return
    runCatching {
        val root = view.rootView
        val params = root.layoutParams as? android.view.WindowManager.LayoutParams ?: return
        params.flags = params.flags and android.view.WindowManager.LayoutParams.FLAG_BLUR_BEHIND.inv()
        params.setBlurBehindRadius(0)
        root.context.getSystemService(android.view.WindowManager::class.java)?.updateViewLayout(root, params)
    }
}
