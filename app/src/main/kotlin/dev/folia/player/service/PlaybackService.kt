package dev.folia.player.service

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.content.ContextCompat
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import dagger.hilt.android.AndroidEntryPoint
import dev.folia.engine.Media3Player
import dev.folia.player.MainActivity
import javax.inject.Inject

/**
 * 前台媒体服务：媒体通知、锁屏/蓝牙/耳机按键、音频焦点、后台保活统一交给 Media3。
 *
 * 迁移前这里手写 MediaSessionCompat + 通知 + 音频焦点 + MediaButtonReceiver；
 * 迁移后 [MediaSessionService] 把这几件事全包了，服务只负责「把同一个 ExoPlayer
 * 包成一个 MediaSession」：
 *  - 拔耳机暂停由 ExoPlayer 的 `handleAudioBecomingNoisy` 处理；音频焦点策略跟随设置
 *    「与其他音源同时播放」（默认开 = 不抢焦点，别的应用出声时不停），见
 *    `Media3Player.setMixWithOtherAudio`；
 *  - 通知栏的上一首/下一首/进度直接作用于 ExoPlayer 的播放列表，与我们 UI 看到的队列同源；
 *  - 媒体键由 MediaSession 统一分发，不再需要单独的 MediaButtonReceiver 广播接收器。
 *
 * 服务不持有播放逻辑：[Media3Player] 是 Application 级单例，服务销毁不代表播放器销毁。
 */
@UnstableApi
@AndroidEntryPoint
class PlaybackService : MediaSessionService() {

    @Inject
    lateinit var engine: Media3Player

    private var mediaSession: MediaSession? = null

    override fun onCreate() {
        super.onCreate()
        val sessionActivity = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        // MediaSession.Builder 构建的会话默认 active=true（media3 无 setActive 钩子），
        // addSession 后即可被系统发现。
        mediaSession = MediaSession.Builder(this, engine.player)
            .setSessionActivity(sessionActivity)
            .build()
        // 高频雷区：MediaSessionService 必须由服务显式 addSession，系统（通知栏/锁屏/
        // 蓝牙/线控）才能发现这个会话；只实现 onGetSession() 不够——那是给已连接
        // 的控制器用的回调，不会主动注册会话。MediaSession.Builder 默认 active=true。
        addSession(mediaSession!!)
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? = mediaSession

    /**
     * 用户从最近任务划掉 App：没在播就顺手收掉服务；还在播则保留，
     * 让通知栏继续可控（前台服务的正常行为）。
     */
    override fun onTaskRemoved(rootIntent: Intent?) {
        val player = mediaSession?.player
        if (player == null || !player.playWhenReady || player.mediaItemCount == 0) {
            stopSelf()
        }
    }

    override fun onDestroy() {
        // 只释放会话，不释放 ExoPlayer：播放器归 Media3Player（Application 单例）所有，
        // 服务重启后还能复用同一个实例。
        mediaSession?.release()
        mediaSession = null
        super.onDestroy()
    }

    companion object {
        /** 在开始出声时拉起前台服务；MediaSessionService 会据此挂上媒体通知。 */
        fun start(context: Context) {
            ContextCompat.startForegroundService(context, Intent(context, PlaybackService::class.java))
        }
    }
}
