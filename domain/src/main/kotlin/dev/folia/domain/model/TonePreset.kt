package dev.folia.domain.model

import dev.folia.domain.tone.ToneLimits

/**
 * 出厂音效预设：曲线（十段增益）与效果链一起给出，数值与 Folium major 的
 * `AUDIO_SOUND_PRESETS` 完全一致，保证同一预设在桌面端和 Android 端听感一致。
 */
enum class TonePreset(
    val label: String,
    val summary: String,
    val prescription: Prescription,
) {
    FLAT(
        label = "原声",
        summary = "十段平直 · 效果链中性",
        prescription = Prescription(enabled = true),
    ),
    LOFI(
        label = "Lo-Fi",
        summary = "低通 6 kHz · 饱和 · 抖晃 · 黑胶底噪",
        prescription = Prescription(
            enabled = true,
            gains = gains(-4, -2, 0, 2, 3, 2, 0, -3, -7, -10),
            effects = Prescription.Effects(
                highpassHz = 90f,
                lowpassHz = 6000f,
                drive = 0.28f,
                crush = 0.45f,
                wow = 0.32f,
                noise = 0.22f,
                width = 0.7f,
                space = 0.16f,
                punch = 0.4f,
            ),
        ),
    ),
    RADIO(
        label = "收音机",
        summary = "420 Hz ~ 3.8 kHz 带通 · 饱和与动态",
        prescription = Prescription(
            enabled = true,
            gains = gains(-12, -8, -3, 2, 4, 4, 2, -3, -8, -12),
            effects = Prescription.Effects(
                highpassHz = 420f,
                lowpassHz = 3800f,
                drive = 0.42f,
                crush = 0.3f,
                wow = 0.1f,
                noise = 0.2f,
                width = 0.12f,
                punch = 0.6f,
            ),
        ),
    ),
    HALL(
        label = "大厅",
        summary = "空间混响 · 宽度 130%",
        prescription = Prescription(
            enabled = true,
            gains = gains(1, 1, 0, 0, 0, 0, 1, 1, 1, 0),
            effects = Prescription.Effects(
                lowpassHz = 16000f,
                width = 1.3f,
                space = 0.55f,
                punch = 0.15f,
            ),
        ),
    ),
    VOCAL(
        label = "人声",
        summary = "高通 110 Hz · 中频提亮",
        prescription = Prescription(
            enabled = true,
            gains = gains(-2, -1, 0, 2, 4, 4, 3, 1, 0, -1),
            effects = Prescription.Effects(
                highpassHz = 110f,
                width = 0.9f,
                space = 0.08f,
                punch = 0.35f,
            ),
        ),
    ),
    BASS(
        label = "低音增强",
        summary = "低频抬升 · 轻微饱和与动态",
        prescription = Prescription(
            enabled = true,
            gains = gains(6, 5, 3, 1, 0, -1, -1, 0, 1, 2),
            effects = Prescription.Effects(
                drive = 0.1f,
                width = 1.15f,
                punch = 0.45f,
            ),
        ),
    ),
    ;
}

private fun gains(vararg values: Int): List<Float> {
    require(values.size == ToneLimits.EQ_BANDS)
    return values.map { it.toFloat() }
}
