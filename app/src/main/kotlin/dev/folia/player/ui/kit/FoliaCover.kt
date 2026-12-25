package dev.folia.player.ui.kit

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale

/** 原版 kitTheme.ts 的无封面占位色（8 色）。 */
val SAMPLE_COVERS = listOf(
    Color(0xFF6D5A8C),
    Color(0xFF3F6F7A),
    Color(0xFFA8664B),
    Color(0xFF56745A),
    Color(0xFF8A4F5D),
    Color(0xFF4D5F8F),
    Color(0xFF8C7A45),
    Color(0xFF5D5D66),
)

/**
 * 通用封面（无业务语义）：异步加载 [load]，成功显示位图，未就绪时显示占位色。
 * [key] 变化时重新加载。组件不知道 albumId / Track 是什么，只认「一个可加载的位图」。
 *
 * 组件自身不持有缓存：D4 之后所有调用方的 [load] 都走共享 [dev.folia.player.integration.CoverRepository]
 * （本地经 `loadCover` → AppCoverLoader，远端直接经 CoverRepository），同一张图 +
 * 同一尺寸只加载/缓存一份。这里只负责「把异步结果变成 Compose 状态」。
 *
 * [placeholderContent] 给需要自定义占位内容（例如网格首页卡片中央的唱片图标）的调用方用；
 * 默认 null = 旧行为（只铺 [placeholder] 底色），视觉不变。
 */
@Composable
fun FoliaCover(
    key: Any?,
    load: suspend () -> Bitmap?,
    modifier: Modifier = Modifier,
    contentDescription: String? = null,
    placeholder: Color = sampleCoverFor(key),
    placeholderContent: (@Composable BoxScope.() -> Unit)? = null,
) {
    val bitmap by produceState<Bitmap?>(initialValue = null, key1 = key) {
        value = load()
    }
    val customPlaceholder = placeholderContent
    Box(modifier = modifier) {
        val bmp = bitmap
        if (bmp != null) {
            Image(
                bitmap = bmp.asImageBitmap(),
                contentDescription = contentDescription,
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop,
            )
        } else if (customPlaceholder != null) {
            Box(
                modifier = Modifier.fillMaxSize().background(placeholder),
                contentAlignment = Alignment.Center,
            ) {
                customPlaceholder.invoke(this)
            }
        } else {
            Box(Modifier.fillMaxSize().background(placeholder))
        }
    }
}

/** 按 key 稳定取一枚占位色。 */
fun sampleCoverFor(key: Any?): Color =
    SAMPLE_COVERS[((key?.hashCode() ?: 0) and Int.MAX_VALUE) % SAMPLE_COVERS.size]
