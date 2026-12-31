package dev.folia.player.ui.player.background

import android.annotation.SuppressLint
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.viewinterop.AndroidView
import dev.folia.domain.model.UrlBackground
import dev.folia.domain.model.UrlBackgroundItem

/**
 * 嵌入背景（上游 `backgrounds/url/UrlBackgroundLayer.tsx` 的 Android 对应物）：
 *
 * - 选中的条目若校验失败（url 非法）则不渲染任何东西；
 * - 容器尺寸 > 0 后才挂载页面（`ready` 随选中项变化重置，等价上游的 ResizeObserver 延迟挂载）；
 * - 页面无交互（`pointerEvents: none` → 吞掉触摸），叠一层 `rgba(0,0,0,0.15) → 0.35` 的纵向遮罩。
 *
 * 网页本身用 [WebView] 直接加载（对应 iframe 的 `sandbox="allow-scripts"`：启用 JS、不暴露文件访问）。
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun UrlBackgroundLayer(
    items: List<UrlBackgroundItem>,
    selectedId: String?,
    modifier: Modifier = Modifier,
) {
    val selected = UrlBackground.selectedItem(items, selectedId)
    val sanitized = selected?.let { UrlBackground.sanitizeItem(it.id, it.url, it.note) }
    if (sanitized == null) return

    var ready by remember(sanitized.url) { mutableStateOf(false) }
    BoxWithConstraints(modifier.onSizeChanged { size: IntSize ->
        if (size.width > 0 && size.height > 0) ready = true
    }) {
        if (ready) {
            key(sanitized.url) {
                AndroidView(
                    modifier = Modifier.fillMaxSize(),
                    factory = { context ->
                        WebView(context).apply {
                            setBackgroundColor(android.graphics.Color.TRANSPARENT)
                            settings.javaScriptEnabled = true
                            settings.domStorageEnabled = true
                            settings.allowFileAccess = false
                            settings.allowContentAccess = false
                            settings.mediaPlaybackRequiresUserGesture = false
                            webViewClient = WebViewClient()
                            isFocusable = false
                            isFocusableInTouchMode = false
                            setOnTouchListener { _, _ -> true }
                            loadUrl(sanitized.url)
                        }
                    },
                    onRelease = { view ->
                        view.stopLoading()
                        view.destroy()
                    },
                )
            }
        }
        // 上叠暗角遮罩（对应 linear-gradient(to bottom, rgba(0,0,0,0.15), rgba(0,0,0,0.35))）。
        Box(
            modifier = Modifier
                .fillMaxSize()
                .then(
                    Modifier.backgroundGradient(),
                ),
        )
    }
}

private fun Modifier.backgroundGradient(): Modifier = drawBehind {
    drawRect(
        brush = Brush.verticalGradient(
            0f to Color.Black.copy(alpha = 0.15f),
            1f to Color.Black.copy(alpha = 0.35f),
        ),
    )
}
