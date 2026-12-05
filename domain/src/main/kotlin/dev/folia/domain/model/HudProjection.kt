package dev.folia.domain.model

/**
 * HUD 投影（对齐 sonnet `services/hdrProjection.ts`）。
 *
 * 三件事一起做：**锁横屏 + 屏幕亮度顶满 + 整屏左右镜像**。目的是把手机平放在仪表台上，
 * 画面经挡风玻璃反射回来正好是正的 —— 这是抬头显示（HUD）的用法，不是普通横屏播放。
 *
 * 打开不是立刻生效：先数 [COUNTDOWN_SECONDS] 秒。翻横屏那一刻手机通常还拿在手里，
 * 数完再翻，用户有时间把它放稳；倒计时里随时可以取消。**关掉是立刻的**：亮度顶在那儿
 * 刺眼、画面还是反的，等 5 秒毫无意义。
 *
 * 状态值与 sonnet 同键（`folia_hdr_projection`），换端不丢。
 */
object HudProjection {
    /** 持久化键（与 sonnet `HDR_PROJECTION_STORAGE_KEY` 同名）。 */
    const val STORAGE_KEY = "folia_hdr_projection"

    /** 开启前的倒计时秒数（sonnet `HDR_PROJECTION_COUNTDOWN_SECONDS`）。 */
    const val COUNTDOWN_SECONDS = 5

    /** 亮度顶满（安卓 `WindowManager.LayoutParams.screenBrightness` 的合法上界）。 */
    const val BRIGHTNESS_MAX = 1f
}
