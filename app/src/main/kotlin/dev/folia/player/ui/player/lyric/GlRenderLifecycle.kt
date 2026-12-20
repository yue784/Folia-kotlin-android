package dev.folia.player.ui.player.lyric

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import dev.folia.gl.GlTextureView

/**
 * 把宿主 Activity/Fragment 的 Lifecycle 接到 [GlTextureView]：
 * 离开 STARTED（切后台、锁屏、被其它页面完全覆盖）时停止 GL 帧循环，
 * 回到 STARTED 再恢复。窗口可见性回调（onWindowVisibilityChanged）仍是兜底；
 * 两条线任一认为不可见/非活跃，渲染线程都只阻塞等待唤醒，不再出帧。
 */
@Composable
internal fun GlRenderLifecycle(view: GlTextureView) {
    val owner = LocalLifecycleOwner.current
    DisposableEffect(view, owner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> view.setHostActive(true)
                Lifecycle.Event.ON_STOP -> view.setHostActive(false)
                Lifecycle.Event.ON_DESTROY -> view.release()
                else -> Unit
            }
        }
        owner.lifecycle.addObserver(observer)
        view.setHostActive(owner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED))
        onDispose {
            owner.lifecycle.removeObserver(observer)
            // 离开组合时先停帧，随后 AndroidView 的 onRelease / DisposableEffect 会调 release()。
            view.setHostActive(false)
        }
    }
}
