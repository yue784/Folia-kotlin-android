package dev.folia.player.platform

import android.os.Build

/**
 * 国产 ROM 在「后台 / 媒体会话」上的行为差异，集中在这里，避免以后每换一个系统
 * 都要在 Activity / Service 里各打一遍补丁。
 *
 * 已知差异：
 *  - 小米系（MIUI / HyperOS，含 Redmi / POCO）会把活跃的媒体会话接到「超级岛 / 媒体卡片」。
 *    HyperOS 4 在切到后台时，可能直接通过 MediaSession 的 `sessionActivity` 把 MainActivity
 *    拉回前台（用户感知为「被抢前台」）。因此小米系不注册 sessionActivity：通知上的
 *    播放控制照旧，只是点通知主体不再自动打开应用（从桌面图标进入即可）。
 *  - 其余系统保持标准行为（sessionActivity 指向 MainActivity）。
 *
 * 窗口副作用（系统栏显隐 / 方向 / 亮度 / 底色）在所有系统上统一只在 RESUMED 时应用：
 * 部分 ROM 会把「后台应用修改窗口」当成显示请求，顺手把 Activity 提到前台。
 */
object RomCompat {

    private val manufacturer: String = Build.MANUFACTURER.orEmpty().lowercase()
    private val brand: String = Build.BRAND.orEmpty().lowercase()

    /** 小米系：Xiaomi / Redmi / POCO，系统为 MIUI 或 HyperOS。 */
    val isXiaomi: Boolean = listOf("xiaomi", "redmi", "poco").any {
        manufacturer.contains(it) || brand.contains(it)
    }

    /**
     * 是否抑制 MediaSession 的「打开应用」入口。
     *
     * 这是代码里唯一能让系统在后台主动把 MainActivity 带到前台的路径：`sessionActivity`
     * 会被 ROM 的媒体卡片 / 超级岛当成「可自动触发的跳转」。抑制后切后台只剩普通通知，
     * 播放 / 暂停 / 上一首 / 下一首仍由通知控制。
     *
     * 目前对所有 ROM 都关：小米系的触发最频繁，但标准 AOSP 的媒体卡片在某些定制
     * 桌面下也会主动触发。若要恢复「点通知打开应用」，把这里改成 false。
     */
    val suppressMediaSessionActivity: Boolean = true
}
