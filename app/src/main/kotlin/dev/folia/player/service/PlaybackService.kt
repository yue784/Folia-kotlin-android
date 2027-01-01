package dev.folia.player.service

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import androidx.core.content.ContextCompat
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.DefaultMediaNotificationProvider
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import dagger.hilt.android.AndroidEntryPoint
import dev.folia.engine.Media3Player
import dev.folia.player.MainActivity
import dev.folia.player.R
import dev.folia.player.integration.RunLog
import dev.folia.player.platform.RomCompat
import javax.inject.Inject

/**
 * 前台媒体服务：媒体通知、锁屏/蓝牙/耳机按键、音频焦点、后台保活统一交给 Media3。
 *
 * 服务只做一件事：把 [Media3Player] 的稳定门面 `Player` 包成一个 [MediaSession]。
 * 通知内容、按钮与紧凑视图由 Media3 的 `DefaultMediaNotificationProvider` 生成——它按
 * availableCommands 自动放「上一首 / 播放暂停 / 下一首」，compact view 索引也自己算好，
 * 所以这里**不手写 PlaybackState、不手写通知、也不伪造占位通知**。
 *
 * 关于前台（这是「暂停几秒后卡片降级成单按钮」的关键）：
 * Media3 默认在暂停时把服务从前台 detach（`shouldRunInForeground(..., false)` 为假），
 * Android 13+ 随后会把媒体卡片降级。这里覆写 [onUpdateNotification]，只要会话里还有
 * 可播内容（暂停也算），就把 `startInForegroundRequired` 强制为真——用的是 Media3
 * 构建的**真实媒体通知**，前台、通知、PlaybackState 三者始终同源，不会互相打架。
 */
@UnstableApi
@AndroidEntryPoint
class PlaybackService : MediaSessionService() {

    @Inject
    lateinit var engine: Media3Player

    private var mediaSession: MediaSession? = null
    private val mainHandler = Handler(Looper.getMainLooper())
    private var destroyed = false

    override fun onCreate() {
        super.onCreate()
        RunLog.i("Service", "PlaybackService 创建")
        // 通知完全交给 Media3：只换一个中文渠道名，其余（样式、按钮、紧凑视图）用默认实现。
        setMediaNotificationProvider(
            DefaultMediaNotificationProvider.Builder(this)
                .setChannelId(DefaultMediaNotificationProvider.DEFAULT_CHANNEL_ID)
                .setChannelName(R.string.media_channel_name)
                .build(),
        )
        // 兜底：正常路径由 onStartCommand / 播放器状态变化触发前台；这里只在「仍然不在前台」
        // 时补一次（isPlaybackOngoing 反映 Media3 的 startedInForeground），且同样用真实通知，
        // 绝不伪造一个无按钮的占位通知去覆盖媒体卡片。
        mainHandler.postDelayed({ if (!isPlaybackOngoing()) ensureForeground() }, FOREGROUND_RETRY_MS)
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
     * 通知与前台状态的单一入口。
     *
     * Media3 默认在暂停时传 `startInForegroundRequired=false`（它据此把服务 detach 前台）。
     * 只要会话里还有可播内容（暂停也属于「还在听这首歌」），这里就强制前台，让内部的
     * `updateNotification` 走 startForeground 分支：通知、按钮、PlaybackState 都由
     * 同一份真实数据生成，系统不会把卡片降级。
     *
     * 队列清空 / IDLE 时 [hasPlayableContent] 为假，保持 Media3 默认行为（移除通知并退前台），
     * 不会出现「空转的前台服务」。
     */
    override fun onUpdateNotification(session: MediaSession, startInForegroundRequired: Boolean) {
        super.onUpdateNotification(session, startInForegroundRequired || hasPlayableContent(session))
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val player = mediaSession?.player
        if (player == null || player.mediaItemCount == 0) {
            // 没有任何内容：立即退出，避免 startForegroundService 的 5 秒窗口空转被判崩溃。
            RunLog.i("Service", "启动请求无内容可播，直接退出")
            stopSelfResult(startId)
            return START_NOT_STICKY
        }
        // Media3 的 startForeground() 在每次刷新通知时都会先 startForegroundService(self)，
        // 再在同一调用里写入 startedInForeground。因此它随后投递的这次 onStartCommand
        // 到达时，isPlaybackOngoing() 已经为真。这里只在「确实尚未在前台」（例如 Activity
        // 调 start() 拉起服务、或媒体键在暂停状态下唤起）时补一次前台；已在前台就直接跳过。
        //
        // 以前这里无条件 ensureForeground()：startForeground → 自启 onStartCommand →
        // ensureForeground → 刷新通知 → startForeground → 自启…… 在主线程上形成无限
        // 自激循环，通知/按键/进度全面延迟，音频线程被饿出欠载，播放位置消息也被挤到
        // 队列后面（表现为暂停恢复时进度/歌词回退）。门控后循环断在这里。
        if (!isPlaybackOngoing()) ensureForeground()
        return super.onStartCommand(intent, flags, startId)
    }

    /**
     * 用 Media3 构建的真实媒体通知进入前台；没有可播内容时什么都不做。
     *
     * 走 [onUpdateNotification] 而不是自己拼 Notification：前台、通知 id、按钮、时钟全部
     * 与系统看到的一致，不会出现「前台通知 ≠ 媒体卡片」的分裂。
     */
    private fun ensureForeground() {
        if (destroyed) return
        val session = mediaSession ?: return
        if (!hasPlayableContent(session)) return
        runCatching { onUpdateNotification(session, true) }
            .onFailure {
                // Android 12+ 从后台启动前台服务可能被拒。此情况下放弃前台即可：
                // 播放器本身是 Application 单例，界面回到前台后状态变化会再次触发刷新。
                RunLog.w("Service", "前台通知刷新失败：${it.javaClass.simpleName}: ${it.message}")
            }
    }

    /** 可播内容 = 队列非空且播放器不处于 IDLE。暂停仍然算，卡片要保持完整可操作。 */
    private fun hasPlayableContent(session: MediaSession): Boolean {
        val player = session.player
        return player.mediaItemCount > 0 && player.playbackState != Player.STATE_IDLE
    }

    /**
     * 用户从最近任务划掉 App。
     *
     * 只有真的没有可播内容时才停止服务；暂停（playWhenReady=false 但队列还在）必须保留
     * 前台会话——否则 MediaSession 被释放、通知被移除，系统再把卡片重建时就是残缺的。
     * 这与 Media3 的约束一致：暂停时我们已强制前台，`isPlaybackOngoing()` 为真，保留是合法的。
     */
    override fun onTaskRemoved(rootIntent: Intent?) {
        val player = mediaSession?.player
        RunLog.i(
            "Service",
            "任务从最近列表移除：playing=${player?.playWhenReady} items=${player?.mediaItemCount}",
        )
        if (player == null || player.mediaItemCount == 0) {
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
        /** 前台补发的延迟：给 Media3 内部 MediaController 连接与首帧通知留出时间。 */
        private const val FOREGROUND_RETRY_MS = 2_000L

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
