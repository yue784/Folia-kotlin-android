package dev.folia.domain.device

import kotlin.math.abs

/**
 * 设备画像与安卓适配的**纯规则层**（契约 22 号 §二／§三／§四）。
 *
 * 这是 sonnet `src/services/androidPhoneLayout.ts` 的 Kotlin 等价实现：
 * 全部是叶子纯函数，不依赖 Android / Compose，可被 JVM 单测 100% 覆盖。
 * UI 层只读这里的结果，禁止再写魔法数。
 *
 * 真源常量（`androidPhoneLayout.ts`）：
 *  - UI_SCALE_MIN=60 / MAX=110 / STEP=2 / DEFAULT_PHONE=86 / DEFAULT_TABLET=100
 *  - UI_SCALE_COMPACT_OFFSET=10 / COMPACT_MIN=55
 *  - inferDeviceType：短边 ≤ 520 → phone
 */
enum class DeviceType(val storageValue: String) {
    PHONE("phone"),
    TABLET("tablet"),
    ;

    companion object {
        /** 存储值解析；未知 / 空 → null（= auto 自动判定）。 */
        fun fromStorage(value: String?): DeviceType? = when (value) {
            PHONE.storageValue -> PHONE
            TABLET.storageValue -> TABLET
            else -> null
        }
    }
}

/**
 * 屏幕方向（持久化键 `folia_android_phone_fit_orientation`，**默认跟随系统**）。
 *
 * [AUTO] 才尊重系统的「自动旋转」开关：开了跟随传感器、关了保持当前。早期只有
 * 竖屏 / 横屏两档，等于强制锁定，系统自动旋转被应用压掉——这是必须修的行为缺陷，
 * 不是风格选择。老记录里存的是 `portrait`/`landscape`，语义不变；只有空值改判 AUTO。
 */
enum class Orientation(val storageValue: String) {
    AUTO("auto"),
    PORTRAIT("portrait"),
    LANDSCAPE("landscape"),
    ;

    companion object {
        fun fromStorage(value: String?): Orientation = when (value) {
            PORTRAIT.storageValue -> PORTRAIT
            LANDSCAPE.storageValue -> LANDSCAPE
            else -> AUTO
        }
    }
}

/**
 * 设备画像原始值（未解析）。
 *
 * `deviceType == null` / `uiScale == null` 表示「用户没选过」，此时按设备类型取默认；
 * 这与「用户明确选了 phone」是两种语义，不能混（契约 §2.1 / §2.2）。
 */
data class DeviceProfile(
    val deviceType: DeviceType? = null,
    val uiScale: Int? = null,
    val orientation: Orientation = Orientation.AUTO,
) {
    /** 实际生效设备类型（含自动判定）。 */
    fun resolvedType(shortSideDp: Float): DeviceType =
        deviceType ?: AndroidLayout.inferDeviceType(shortSideDp)

    /** 实际生效 UI 缩放档（未选则按设备类型取默认，选了则 clamp）。 */
    fun resolvedUiScale(type: DeviceType): Int = AndroidLayout.resolveUiScale(uiScale, type)
}

object AndroidLayout {
    /** 短边 ≤ 520dp 视为手机（`inferDeviceType`）。 */
    const val SHORT_SIDE_PHONE_MAX_DP = 520f

    const val UI_SCALE_MIN = 60
    const val UI_SCALE_MAX = 110
    const val UI_SCALE_STEP = 2
    const val UI_SCALE_DEFAULT_PHONE = 86
    const val UI_SCALE_DEFAULT_TABLET = 100
    const val UI_SCALE_COMPACT_OFFSET = 10
    const val UI_SCALE_COMPACT_MIN = 55

    /** 安全区上限：超过视为 ROM 报错值，按 0 处理（契约 §3.1）。 */
    const val INSET_CLAMP_PX = 200

    /** 自动判定设备类型：短边（dp）≤ 520 → phone，否则 tablet。 */
    fun inferDeviceType(shortSideDp: Float): DeviceType =
        if (shortSideDp <= SHORT_SIDE_PHONE_MAX_DP) DeviceType.PHONE else DeviceType.TABLET

    /** 把任意缩放值钳进 [60,110] 并对齐到 2 的步进（以 60 为基准）。 */
    fun clampUiScale(value: Int): Int {
        val clamped = value.coerceIn(UI_SCALE_MIN, UI_SCALE_MAX)
        val steps = ((clamped - UI_SCALE_MIN).toFloat() / UI_SCALE_STEP).toInt()
        val snapped = UI_SCALE_MIN + steps * UI_SCALE_STEP
        // 四舍五入到最近档
        return if (abs(clamped - snapped) * 2 >= UI_SCALE_STEP) {
            (snapped + UI_SCALE_STEP).coerceAtMost(UI_SCALE_MAX)
        } else {
            snapped
        }.coerceIn(UI_SCALE_MIN, UI_SCALE_MAX)
    }

    /** 调过 → clamp；没调过 → 按设备类型取默认（phone 86 / tablet 100）。 */
    fun resolveUiScale(persisted: Int?, type: DeviceType): Int =
        persisted?.let(::clampUiScale)
            ?: if (type == DeviceType.PHONE) UI_SCALE_DEFAULT_PHONE else UI_SCALE_DEFAULT_TABLET

    /** compact 档：仅「手机 + 横屏」。 */
    fun isCompact(type: DeviceType, landscape: Boolean): Boolean =
        type == DeviceType.PHONE && landscape

    /** compact 档缩放：max(55, normal − 10)。 */
    fun compactScale(normalScale: Int): Int =
        maxOf(UI_SCALE_COMPACT_MIN, normalScale - UI_SCALE_COMPACT_OFFSET)

    /** 最终生效缩放百分比：横屏手机走 compact 档，其余走 normal。 */
    fun effectiveUiScale(profile: DeviceProfile, shortSideDp: Float, landscape: Boolean): Int {
        val type = profile.resolvedType(shortSideDp)
        val normal = profile.resolvedUiScale(type)
        return if (isCompact(type, landscape)) compactScale(normal) else normal
    }

    /** roomy = 平板 或 手机横屏 → 安全区归零 + 系统栏常驻收起（契约 §2.5）。 */
    fun isRoomy(type: DeviceType, landscape: Boolean): Boolean =
        type == DeviceType.TABLET || (type == DeviceType.PHONE && landscape)

    /** 安全区单值钳制：负值或 > 200px 一律按 0（ROM 报错值）。 */
    fun clampInset(px: Int): Int = if (px in 0..INSET_CLAMP_PX) px else 0
}
