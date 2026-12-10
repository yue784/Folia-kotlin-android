package dev.folia.player

import android.app.Application
import dagger.hilt.android.HiltAndroidApp
import dev.folia.domain.tone.ToneController
import dev.folia.player.integration.CrashLog
import dev.folia.player.integration.RunLog
import javax.inject.Inject

@HiltAndroidApp
class FoliaApplication : Application() {

    /**
     * 在进程启动时就把已保存的配方下发给引擎，而不是等用户第一次打开调音页。
     * 注入即构造，构造时 ToneSession 会读取存储并 apply；这里显式调用只表明意图。
     */
    @Inject
    lateinit var toneController: ToneController

    override fun onCreate() {
        super.onCreate()
        // 先装崩溃记录再碰引擎：调音页这类"一进就崩"的问题，靠这份文件定位。
        CrashLog.install(this)
        toneController.warmUp()
        RunLog.i("App", "进程启动")
    }
}
