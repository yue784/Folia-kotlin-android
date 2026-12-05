package dev.folia.player.ui.auth

import android.graphics.BitmapFactory
import android.util.Base64
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.sp
import dev.folia.domain.model.OnlineAuthUser
import dev.folia.player.ui.theme.FoliaAuth
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URL

/**
 * 平台记号（`PlatformMark.tsx:36-78`）：一个圆底色 + 一个字。
 *
 * 只有接入的平台自己声明了「字 + 色」时才画它，没声明的平台不该在这里猜一个颜色。
 * 酷狗是 `K` / `#2563eb`（`kugouProvider.ts:1237`）。
 */
@Composable
fun PlatformMark(
    size: Dp,
    modifier: Modifier = Modifier,
    letter: String = "K",
    color: androidx.compose.ui.graphics.Color = FoliaAuth.kugouMark,
) {
    Box(
        modifier = modifier
            .size(size)
            .clip(CircleShape)
            .background(color),
        contentAlignment = Alignment.Center,
    ) {
        // 字号取边长的 42%（PlatformMark.tsx:61 `Math.round(size * 0.42)`）。
        // 必须走 toPx 再 toSp：size 是 dp（不随字体缩放），直接乘会在大字号下溢出圆。
        val density = LocalDensity.current
        val letterSize = with(density) { (size.toPx() * 0.42f).toSp() }
        Text(
            text = letter,
            color = androidx.compose.ui.graphics.Color.White,
            fontSize = letterSize,
            fontWeight = FontWeight.Bold,
            lineHeight = letterSize,
        )
    }
}

/**
 * 账号头像（`PlatformMark.tsx:101-128`）：有图用图，没图用昵称首字。
 *
 * 头像地址是平台给的网络图，不在本地曲库里 —— 所以这里自己拉一次，
 * 不接 `CoverLoader`（那个只认 MediaStore 的 albumId）。
 */
@Composable
fun AccountPicture(
    user: OnlineAuthUser,
    size: Dp,
    modifier: Modifier = Modifier,
) {
    val avatar by produceState<ImageBitmap?>(initialValue = null, key1 = user.avatarUrl) {
        value = user.avatarUrl?.let { url -> withContext(Dispatchers.IO) { loadBitmap(url) } }
    }
    val picture = avatar
    Box(
        modifier = modifier
            .size(size)
            .clip(CircleShape)
            .background(dev.folia.player.ui.theme.FoliaTheme.colors.fill2),
        contentAlignment = Alignment.Center,
    ) {
        if (picture != null) {
            Image(
                bitmap = picture,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.size(size).clip(CircleShape),
            )
        } else {
            val density = LocalDensity.current
            val letterSize = with(density) { (size.toPx() * 0.42f).toSp() }
            Text(
                text = user.nickname.trim().take(1).ifEmpty { "?" },
                color = dev.folia.player.ui.theme.FoliaTheme.colors.primary,
                fontSize = letterSize,
                fontWeight = FontWeight.SemiBold,
                lineHeight = letterSize,
            )
        }
    }
}

/** 头像下载。[size] 之外的缩放交给显示侧，这里只要原图。 */
private fun loadBitmap(url: String): ImageBitmap? = runCatching {
    val connection = URL(url).openConnection() as HttpURLConnection
    try {
        connection.connectTimeout = 6_000
        connection.readTimeout = 8_000
        connection.instanceFollowRedirects = true
        connection.setRequestProperty(
            "User-Agent",
            "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) " +
                "Chrome/124.0.0.0 Mobile Safari/537.36",
        )
        if (connection.responseCode !in 200..299) return@runCatching null
        connection.inputStream.use { stream ->
            BitmapFactory.decodeStream(stream)?.asImageBitmap()
        }
    } finally {
        connection.disconnect()
    }
}.getOrNull()

/**
 * 把平台直接给的 `data:image/png;base64,…` 解成位图。
 *
 * 酷狗 `/v2/qrcode` 的 `qrcode_img` 就是这种形式（见 `KugouAuth`），
 * 因此不需要二维码编码库：平台已经把码画好了。
 */
fun decodeImageDataUrl(dataUrl: String?): ImageBitmap? {
    if (dataUrl == null) return null
    val comma = dataUrl.indexOf(',')
    if (comma < 0) return null
    return runCatching {
        val bytes = Base64.decode(dataUrl.substring(comma + 1), Base64.DEFAULT)
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap()
    }.getOrNull()
}
