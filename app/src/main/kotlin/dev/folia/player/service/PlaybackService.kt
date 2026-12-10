package dev.folia.player.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.DefaultMediaNotificationProvider
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import dagger.hilt.android.AndroidEntryPoint
import dev.folia.engine.Media3Player
import dev.folia.player.MainActivity
import dev.folia.player.integration.RunLog
import dev.folia.player.platform.RomCompat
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
    private var notificationManager: NotificationManager? = null
    private val mainHandler = Handler(Looper.getMainLooper())
    private var destroyed = false

    override fun onCreate() {
        super.onCreate()
        RunLog.i("Service", "PlaybackService 创建")
        notificationManager = getSystemService(NotificationManager::class.java)
        ensureChannel()
        // 二次保险：万一某些机型 onStartCommand 的投递时序和别人不一样（或者它压根没被调），
        // 3 秒后自查一次——此时离系统超时还有余量，补上就不崩。
        mainHandler.postDelayed({ ensureForeground() }, 3_000)
        try {
            val builder = MediaSession.Builder(this, engine.player)
            // sessionActivity 是「系统可以在后台把 MainActivity 拉起来」的唯一代码入口：
            // HyperOS / MIUI 的超级岛、媒体卡片都会主动触发它，用户感知就是「切不走、
            // 自己又弹回来」。这里一律不注册，通知上的播放控制不受影响，代价是点通知
            // 主体不再打开应用（从桌面图标进）。要恢复，把这段 if 去掉即可。
            if (!RomCompat.suppressMediaSessionActivity) {
                val launchIntent = Intent(this, MainActivity::class.java).apply {
                    // 从 Service 用的 PendingIntent 必须带 NEW_TASK；SINGLE_TOP + CLEAR_TOP
                    // 保证复用已有任务，不会每点一次就叠一个新 Activity。
                    addFlags(
                        Intent.FLAG_ACTIVITY_NEW_TASK or
                            Intent.FLAG_ACTIVITY_SINGLE_TOP or
                            Intent.FLAG_ACTIVITY_CLEAR_TOP,
                    )
                }
                builder.setSessionActivity(
                    PendingIntent.getActivity(
                        this,
                        0,
                        launchIntent,
                        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
                    ),
                )
            }
            // MediaSession.Builder 构建的会话默认 active=true（media3 无 setActive 钩子），
            // addSession 后即可被系统发现。
            val session = builder.build()
            mediaSession = session
            // 高频雷区：MediaSessionService 必须由服务显式 addSession，系统（通知栏/锁屏/
            // 蓝牙/线控）才能发现这个会话；只实现 onGetSession() 不够——那是给已连接
            // 的控制器用的回调，不会主动注册会话。
            addSession(session)
        } catch (error: Throwable) {
            // 会话建不起来（player 被释放、注入失败等）就别留个半死的服务：
            // 它会一直不调 startForeground，系统 10 秒后直接判我们崩溃，
            // 报 ForegroundServiceDidNotStartInTimeException。
            RunLog.w("Service", "媒体会话创建失败：${error.javaClass.simpleName}: ${error.message}")
            stopSelf()
        }
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? = mediaSession

    /**
     * 前台服务启动的兜底。
     *
     * 系统给 `startForegroundService()` 一个硬窗口：期间必须要么 `startForeground()`、
     * 要么 `stopSelf()`，否则抛 `ForegroundServiceDidNotStartInTimeException`。
     *
     * media3 1.5.1 的 `MediaSessionService.onStartCommand` **完全不管前台**（反编译确认：
     * 整个方法里没有一次 `startForeground` 调用，只处理媒体动作后 `return START_STICKY`）。
     * 它只会在播放器状态变化触发 `onUpdateNotification` 时顺带进前台——状态不变，
     * 这十秒就空转，到点必崩。
     *
     * 所以这里必须自己接管，且**不能按「有没有内容」来决定**：崩溃日志里那次就是
     * 「PREPARING 两秒后暂停」，播放器始终没到能让 media3 进前台的状态。
     */
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val foreground = ensureForeground()
        val player = mediaSession?.player
        if (player == null || player.mediaItemCount == 0) {
            RunLog.i("Service", "启动请求无内容可播，进前台后立即退出")
            if (foreground) {
                stopForeground(STOP_FOREGROUND_REMOVE)
            }
            stopSelfResult(startId)
            return START_NOT_STICKY
        }
        return try {
            super.onStartCommand(intent, flags, startId)
        } catch (error: Throwable) {
            RunLog.w("Service", "onStartCommand 失败：${error.javaClass.simpleName}: ${error.message}")
            START_NOT_STICKY
        }
    }

    /**
     * 没在前台就补一次。
     *
     * 判断「已经在媒体通知上」时必须看 `FLAG_FOREGROUND_SERVICE`：只看 id 的话，
     * 上一次播放暂停后残留的普通通知（同一个 id）会被误判成「已进前台」，于是这里
     * 跳过 `startForeground`——这正是上一版仍然崩掉的原因。
     */
    private fun ensureForeground(): Boolean {
        if (destroyed) return false
        val manager = notificationManager ?: return false
        val alreadyForeground = try {
            manager.activeNotifications.any { status ->
                status.id == MEDIA_NOTIFICATION_ID &&
                    (status.notification.flags and Notification.FLAG_FOREGROUND_SERVICE) != 0
            }
        } catch (error: Throwable) {
            false
        }
        if (alreadyForeground) return true
        return try {
            ServiceCompat.startForeground(
                this,
                MEDIA_NOTIFICATION_ID,
                NotificationCompat.Builder(this, CHANNEL_ID)
                    .setSmallIcon(android.R.drawable.ic_media_play)
                    .setContentTitle("Folia")
                    .setContentText("正在准备播放")
                    .setOngoing(true)
                    .setSilent(true)
                    .setShowWhen(false)
                    .setPriority(NotificationCompat.PRIORITY_LOW)
                    .build(),
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK,
            )
            RunLog.i("Service", "已进前台（占位通知，随后由媒体通知替换）")
            true
        } catch (error: Throwable) {
            // 补失败也不能让它变成崩溃：日志里说清楚原因，系统会按超时处理。
            RunLog.w("Service", "进前台失败：${error.javaClass.simpleName}: ${error.message}")
            false
        }
    }

    /**
     * 渠道用 media3 的默认 id：占位通知与媒体通知同渠道，替换时不会出现「两个通知」。
     * 已存在就不动，避免把用户调过的通知设置重置。
     */
    private fun ensureChannel() {
        val manager = notificationManager ?: return
        if (manager.getNotificationChannel(CHANNEL_ID) != null) return
        val channel = NotificationChannel(
            CHANNEL_ID,
            "播放控制",
            NotificationManager.IMPORTANCE_LOW,
        ).apply {
            description = "媒体播放与后台继续播放"
            setShowBadge(false)
            lockscreenVisibility = Notification.VISIBILITY_PUBLIC
        }
        manager.createNotificationChannel(channel)
    }

    /**
     * 用户从最近任务划掉 App：没在播就顺手收掉服务；还在播则保留，
     * 让通知栏继续可控（前台服务的正常行为）。
     */
    override fun onTaskRemoved(rootIntent: Intent?) {
        val player = mediaSession?.player
        RunLog.i(
            "Service",
            "任务从最近列表移除：playing=${player?.playWhenReady} items=${player?.mediaItemCount}",
        )
        if (player == null || !player.playWhenReady || player.mediaItemCount == 0) {
            stopSelf()
        }
    }

    override fun onDestroy() {
        RunLog.i("Service", "PlaybackService 销毁")
        destroyed = true
        mainHandler.removeCallbacksAndMessages(null)
        // 只释放会话，不释放 ExoPlayer：播放器归 Media3Player（Application 单例）所有，
        // 服务重启后还能复用同一个实例。
        mediaSession?.release()
        mediaSession = null
        super.onDestroy()
    }

    companion object {
        /** 与 [DefaultMediaNotificationProvider] 的默认值保持一致，替换时才不会叠成两条。 */
        private const val MEDIA_NOTIFICATION_ID = DefaultMediaNotificationProvider.DEFAULT_NOTIFICATION_ID
        private const val CHANNEL_ID = DefaultMediaNotificationProvider.DEFAULT_CHANNEL_ID

        /** 同一瞬间可能被 Activity 的多次重组连着叫，1.5 秒内合并成一次。 */
        @Volatile
        private var lastStartAt = 0L

        /** 在开始出声时拉起前台服务；MediaSessionService 会据此挂上媒体通知。 */
        fun start(context: Context) {
            val now = SystemClock.elapsedRealtime()
            if (now - lastStartAt < 1_500) return
            lastStartAt = now
            RunLog.i("Service", "startForegroundService")
            // 用 applicationContext：Activity 上下文在后台可能已被回收，也避免系统把
            // 「从某个 Activity 启动前台服务」和「把该 Activity 带到前台」关联起来。
            try {
                ContextCompat.startForegroundService(
                    context.applicationContext,
                    Intent(context.applicationContext, PlaybackService::class.java),
                )
            } catch (error: Throwable) {
                // Android 12+ 从后台启动前台服务会被拒（ForegroundServiceStartNotAllowed）。
                // 这种情况说明用户已经把界面切走了，播放该停就停，绝不能因此崩溃。
                RunLog.w("Service", "前台服务启动被拒：${error.javaClass.simpleName}: ${error.message}")
            }
        }
    }
}
