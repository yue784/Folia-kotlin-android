package dev.folia.player.ui.theme

import android.content.ContentResolver
import android.database.ContentObserver
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext

/**
 * 系统级「降低动态效果」偏好，对齐 `chthollyphile/folia-major` 的
 * `useMotionSettingsStore.ts` 中 `prefers-reduced-motion: reduce` 的角色。
 *
 * Android 没有 Web 的 media query，等价信号是开发者选项 / 无障碍里的「动画缩放」：
 * `ANIMATOR_DURATION_SCALE` 或 `TRANSITION_ANIMATION_SCALE` 为 0 表示系统要求关闭动画。
 * 这一项**只在用户主动打开「跟随系统降低动态」后才参与判定**（默认全开，issue #370），
 * 与上游 `resolveReducedMotion` 的语义一致：
 * `surfaceReduced || (followSystem && systemPrefersReducedMotion)`。
 */
@Composable
fun rememberSystemPrefersReducedMotion(): Boolean {
    val resolver = LocalContext.current.contentResolver
    var reduced by remember(resolver) { mutableStateOf(readSystemReducedMotion(resolver)) }
    DisposableEffect(resolver) {
        val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
            override fun onChange(selfChange: Boolean) {
                reduced = readSystemReducedMotion(resolver)
            }
        }
        val uris = listOf(
            Settings.Global.getUriFor(Settings.Global.ANIMATOR_DURATION_SCALE),
            Settings.Global.getUriFor(Settings.Global.TRANSITION_ANIMATION_SCALE),
        )
        uris.forEach { resolver.registerContentObserver(it, false, observer) }
        onDispose { resolver.unregisterContentObserver(observer) }
    }
    return reduced
}

private fun readSystemReducedMotion(resolver: ContentResolver): Boolean {
    fun scale(name: String): Float = runCatching {
        Settings.Global.getFloat(resolver, name, 1f)
    }.getOrDefault(1f)
    return scale(Settings.Global.ANIMATOR_DURATION_SCALE) <= 0f ||
        scale(Settings.Global.TRANSITION_ANIMATION_SCALE) <= 0f
}

/** 与上游 `resolveReducedMotion` 同构的纯判定：系统偏好只在用户选择跟随时生效。 */
fun resolveReducedMotionSurface(
    surfaceReduced: Boolean,
    followSystem: Boolean,
    systemPrefersReducedMotion: Boolean,
): Boolean = surfaceReduced || (followSystem && systemPrefersReducedMotion)
