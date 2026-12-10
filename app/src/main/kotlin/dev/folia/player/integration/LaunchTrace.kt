package dev.folia.player.integration

/**
 * 最近一次「回到前台」的来路。
 *
 * 只留一条、几十字节常驻：用户报「切到后台又自己弹回来」时不用开运行日志、不用导出文件，
 * 进「设置 › 高级 › 开发者」就能看到那次是谁把界面递进来的（referrer / flags / 间隔）。
 */
object LaunchTrace {

    /** 形如 `action=android.intent.action.MAIN flags=0x10200000 referrer=android-app://...`。 */
    @Volatile
    var last: String = "还没有记录"
        private set

    /** 距上次退到后台过了多久；-1 表示这是进程首次启动。 */
    @Volatile
    var lastGapMs: Long = -1
        private set

    fun record(source: String, gapMs: Long) {
        last = source
        lastGapMs = gapMs
    }
}
