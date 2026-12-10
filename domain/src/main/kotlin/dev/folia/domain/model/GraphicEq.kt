package dev.folia.domain.model

import kotlin.math.abs
import kotlin.math.ln

/**
 * 十段图形均衡（sonnet `AUDIO_EQUALIZER_BANDS` 的同一组频点）。
 *
 * 本端引擎只有一种 EQ 模块：参数段（PEQ）。十段推子**不是第二套参数**，
 * 而是「按这 10 个固定频点摆放的 PEAK 段」——推子和高级层的逐段编辑读写的是
 * 同一个 `prescription.peq`，因此：
 *
 *  - 推子推上去，高级层立刻看到对应那一段的增益；
 *  - 高级层把某段挪走/删掉，推子回到 0（那一段不在固定频点上了）；
 *  - 落盘、下发、引擎侧都没有新增字段。
 *
 * 这也是为什么 `TONE_LIMITS.MAX_PEQ_BANDS` 正好是 10：十段 EQ 用满也不会挤掉
 * 修复页的截止段——真挤满时由 [ToneReducer] 决定把最近的一段挪过来，而不是静默丢弃。
 */
object GraphicEq {

    /** 频点（Hz），与 sonnet 一致：31 / 62 / 125 / 250 / 500 / 1k / 2k / 4k / 8k / 16k。 */
    val BANDS_HZ: List<Float> = listOf(31f, 62f, 125f, 250f, 500f, 1000f, 2000f, 4000f, 8000f, 16000f)

    /** 推子下方的刻度标签。 */
    val LABELS: List<String> = listOf("31", "62", "125", "250", "500", "1k", "2k", "4k", "8k", "16k")

    const val MIN_GAIN_DB = -12f
    const val MAX_GAIN_DB = 12f

    /**
     * 每段的 Q。
     *
     * 1.41 ≈ √2：十段按倍频程排布时，这个 Q 的相邻段在 -3dB 处大致相接，
     * 既不会在段与段之间留下明显的谷，也不会互相叠成一片糊。
     */
    const val Q = 1.41f

    /** 固定频点的容差：取 2%，比一个推子的刻度还窄，不会误认成隔壁段。 */
    private const val TOLERANCE = 0.02f

    fun matches(band: PeqBand, hz: Float): Boolean =
        band.type == FilterType.PEAK && abs(band.freqHz - hz) <= hz * TOLERANCE

    /** 10 个推子的当前值：没有对应段就是 0 dB（而不是「这一段不存在」——推子总要有个位置）。 */
    fun gains(prescription: Prescription): List<Float> = BANDS_HZ.map { hz ->
        prescription.peq.firstOrNull { matches(it, hz) }?.gainDb ?: 0f
    }

    /** 这条曲线是不是平的（全部 0 dB）：界面据此把「恢复平直」压暗。 */
    fun isFlat(prescription: Prescription): Boolean = gains(prescription).all { abs(it) < 0.05f }

    /**
     * 把第 [index] 个推子推到 [db] 之后的新配方。
     *
     * 三种情况，按优先级：
     *  1. 已有同频点的 PEAK 段 → 改它（顺手补上 `enabled`，被高级层关掉的段推一下就回来）；
     *  2. 段数没满 → 追加一段（固定频点、固定 Q）；
     *  3. 段数已满 → 把**对数频率上离目标最近**的一段挪过来。
     *     第 3 条是「不要静默丢弃用户操作」的兜底：推子动了就必须有声音变化，
     *     否则用户只会觉得这个推子是坏的。
     */
    fun withGain(prescription: Prescription, index: Int, db: Float, maxBands: Int): Prescription {
        val hz = BANDS_HZ.getOrNull(index) ?: return prescription
        val gain = if (db.isFinite()) db.coerceIn(MIN_GAIN_DB, MAX_GAIN_DB) else 0f
        val existing = prescription.peq.indexOfFirst { matches(it, hz) }
        if (existing >= 0) {
            return prescription.copy(
                peq = prescription.peq.toMutableList().also { list ->
                    list[existing] = list[existing].copy(enabled = true, freqHz = hz, gainDb = gain, q = Q)
                },
            )
        }
        val fresh = PeqBand(type = FilterType.PEAK, enabled = true, freqHz = hz, gainDb = gain, q = Q)
        if (prescription.peq.size < maxBands) {
            return prescription.copy(peq = prescription.peq + fresh)
        }
        val nearest = prescription.peq.indices.minByOrNull { abs(ln(prescription.peq[it].freqHz / hz)) }
            ?: return prescription
        return prescription.copy(
            peq = prescription.peq.toMutableList().also { it[nearest] = fresh },
        )
    }

    /** 恢复平直：只删这 10 个固定频点上的段，修复页的截止段与用户自建的其他段原样保留。 */
    fun flattened(prescription: Prescription): Prescription = prescription.copy(
        peq = prescription.peq.filterNot { band -> BANDS_HZ.any { matches(band, it) } },
    )
}
