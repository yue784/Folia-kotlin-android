package dev.folia.domain.model

/**
 * 出厂调音预设（阶段 3）。
 *
 * 每个预设就是一份 [Prescription] 模板——不是第二套参数结构。套用时由
 * `ToneReducer` 把模板转成配方，走与手动调音完全相同的下发/落盘路径，
 * 因此"预设"与"手动调出来的相同参数"在引擎看来毫无区别。
 *
 * 前六个与 sonnet `AUDIO_SOUND_PRESETS`（flat / lofi / radio / hall / vocal / bass）对齐；
 * 后三个是本端补充的听音场景。低频/高频截止用 PEQ 的 `LOW_PASS/HIGH_PASS` 段表达，
 * 与「修复」页写的是同一份数据。
 *
 * 新增预设 = 在 [entries] 里加一项，UI 列表直接从 entries 派生（单一真源）。
 */
enum class TonePreset(val label: String, val prescription: Prescription) {
    FLAT("原声", Prescription()),

    LOFI(
        "低保真",
        // sonnet lofi：低频抬、高频砍，带宽收窄 + 6000 Hz 低通 + 90 Hz 高通。
        Prescription(
            passthrough = false,
            bassDb = -4f,
            trebleDb = -6f,
            width = 0.7f,
            peq = listOf(
                PeqBand(type = FilterType.HIGH_PASS, enabled = true, freqHz = 90f, q = 0.707f),
                PeqBand(type = FilterType.LOW_PASS, enabled = true, freqHz = 6000f, q = 0.707f),
            ),
        ),
    ),

    RADIO(
        "收音机",
        // sonnet radio：420–3800 Hz 的窄带 + 几乎收成单声道 + 一点前级驱动。
        Prescription(
            passthrough = false,
            bassDb = -8f,
            trebleDb = -8f,
            width = 0.12f,
            preampDb = -2f,
            peq = listOf(
                PeqBand(type = FilterType.HIGH_PASS, enabled = true, freqHz = 420f, q = 0.707f),
                PeqBand(type = FilterType.LOW_PASS, enabled = true, freqHz = 3800f, q = 0.707f),
            ),
        ),
    ),

    HALL(
        "大厅",
        // sonnet hall 的空间感：宽度拉大 + 16 kHz 低通 + 少量响度补偿。
        Prescription(
            passthrough = false,
            bassDb = 1f,
            trebleDb = 1f,
            width = 1.3f,
            loudnessAmount = 0.2f,
            peq = listOf(
                PeqBand(type = FilterType.LOW_PASS, enabled = true, freqHz = 16000f, q = 0.707f),
            ),
        ),
    ),

    VOCAL(
        "人声",
        // 轻微抬中高频、压低频浑浊：用两段 PEQ + 音调近似
        Prescription(
            passthrough = false,
            bassDb = -2f,
            trebleDb = 2f,
            peq = listOf(PeqBand(type = FilterType.PEAK, enabled = true, freqHz = 3000f, gainDb = 2.5f, q = 1f)),
        ),
    ),

    BASS_BOOST(
        "低音",
        Prescription(passthrough = false, bassDb = 4f, trebleDb = 1f),
    ),

    HEADPHONE(
        "耳机",
        // 交叉馈送缓解头中效应
        Prescription(passthrough = false, crossfeed = 0.6f, width = 1.15f),
    ),

    ROCK(
        "摇滚",
        Prescription(
            passthrough = false,
            bassDb = 3f,
            trebleDb = 3f,
            peq = listOf(PeqBand(type = FilterType.PEAK, enabled = true, freqHz = 400f, gainDb = -2f, q = 0.9f)),
        ),
    ),

    NIGHT(
        "夜间轻听",
        // 小音量场景：响度补偿找回高低频，限幅防止前级抬升削波，抖动打散量化失真。
        Prescription(
            passthrough = false,
            loudnessAmount = 0.6f,
            limiterEnabled = true,
            limiterThresholdDb = -2f,
            ditherEnabled = true,
            preampDb = -3f,
        ),
    ),
    ;

    // UI 列表直接用 TonePreset.entries（Kotlin 枚举自带，声明顺序即展示顺序）。
}
