package dev.folia.player

import android.app.Application
import dagger.hilt.android.HiltAndroidApp
import dev.folia.data.FoliaPlaylistMigration
import dev.folia.domain.lyrics.LyricDiagnostics
import dev.folia.domain.tone.ToneController
import dev.folia.player.di.ApplicationScope
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import dev.folia.player.analysis.CacheAnalysisCoordinator
import dev.folia.player.analysis.ForegroundAnalysis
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

    /** 订阅「缓存完整落盘」，把该跑分析的歌投给 WorkManager。 */
    @Inject
    lateinit var cacheAnalysisCoordinator: CacheAnalysisCoordinator

    /** 旧歌单（只有 trackIds 的那一版）→ Folia 歌单的一次性迁移。 */
    @Inject
    lateinit var playlistMigration: FoliaPlaylistMigration

    @Inject
    @ApplicationScope
    lateinit var appScope: CoroutineScope

    /**
     * 进程内即时分析：WorkManager 在国产 ROM 上常被长期延后，缓存下完了分析却一动不动。
     * 这一层只要进程活着就直接分析（轻量 + 节拍），WorkManager 退居「跨进程兜底」。
     */
    @Inject
    lateinit var foregroundAnalysis: ForegroundAnalysis

    override fun onCreate() {
        super.onCreate()
        // 先装崩溃记录再碰引擎：调音页这类"一进就崩"的问题，靠这份文件定位。
        CrashLog.install(this)
        // 歌词链路的诊断接到运行日志：下次「播放页没歌词」能直接看到卡在哪一步。
        LyricDiagnostics.reporter = { RunLog.i("Lyric", it) }
        // 歌词基础分词（中文 jieba / 日文 BudouX）改为按需预热：只有当前样式按词排版
        // （usesWordSegmentation）且歌词含汉字/假名时，MonetLyricsViewModel 才加载词典与模型；
        // 就绪前各样式自动退回 ICU。
        toneController.warmUp()
        // 两条链路都只挂订阅，不做重活：
        //  - foreground：进程内直接跑（主路径，不受后台调度策略影响）；
        //  - coordinator：投 WorkManager（进程被杀/重启后的兜底）。
        foregroundAnalysis.start()
        cacheAnalysisCoordinator.start()
        // 歌单迁移放后台：它要读旧 DataStore + 写 Room，不该挡住第一帧。
        // 幂等（迁移标记写在设置表里），中途被杀下次启动会重跑。
        appScope.launch { runCatching { playlistMigration.run() } }
        RunLog.i("App", "进程启动")
    }
}
