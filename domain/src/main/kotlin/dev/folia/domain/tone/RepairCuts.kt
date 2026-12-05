package dev.folia.domain.tone

import dev.folia.domain.model.CutFilter
import dev.folia.domain.model.PeqBand
import dev.folia.domain.model.Prescription

/**
 * 「修复」页 → PEQ 段 的映射规则（纯函数，可单测）。
 *
 * 为什么不是新增 `Prescription.highpassHz` 字段：引擎的 proto / C++ 结构里没有这个字段，
 * 加一个没人消费的字段等于给 UI 一个假滑杆。PEQ 段本来就能表达低通/高通且真的被执行，
 * 所以这里把「修复页的两只滤波器」定义为**列表中第一只对应类型的段**：
 *
 *  - 用户拖动/开关修复页时，若段不存在就追加一段（在 10 段上限内）；
 *  - 已存在则原位更新，不会因为来回切页而重复长段；
 *  - 关闭只把 `enabled` 置 false，保留频率与 Q，下次打开回到原值；
 *  - 用户也可以在均衡器「高级」里看到并继续调整这两段——同一份数据，没有第二套。
 */
object RepairCuts {

    fun find(prescription: Prescription, cut: CutFilter): PeqBand? =
        prescription.peq.firstOrNull { it.type == cut.type }

    fun indexOf(prescription: Prescription, cut: CutFilter): Int =
        prescription.peq.indexOfFirst { it.type == cut.type }

    /** 这一只滤波器此刻是否真的在改变频响：段启用 **且** 不在中性频率。 */
    fun isActive(prescription: Prescription, cut: CutFilter): Boolean {
        val band = find(prescription, cut) ?: return false
        return band.enabled && !cut.isNeutralHz(band.freqHz)
    }

    /** 当前显示的频率：没有段时给默认值，不假装用户已经调过。 */
    fun frequencyOf(prescription: Prescription, cut: CutFilter): Float =
        find(prescription, cut)?.freqHz ?: cut.defaultHz

    fun qOf(prescription: Prescription, cut: CutFilter): Float =
        find(prescription, cut)?.q ?: 0.707f

    /**
     * 写入一次配置。
     *
     * 返回原对象表示「什么都没变」——`ToneReducer` 据此不解直通。
     * 段数已满且目标段不存在时同样原样返回（不删用户已有的段来腾位置）。
     */
    fun configure(
        prescription: Prescription,
        cut: CutFilter,
        enabled: Boolean,
        hz: Float,
        q: Float = 0.707f,
    ): Prescription {
        val frequency = if (hz.isFinite()) hz.coerceIn(cut.hz.start, cut.hz.endInclusive) else cut.defaultHz
        val quality = if (q.isFinite()) q.coerceIn(ToneLimits.CUT_Q.start, ToneLimits.CUT_Q.endInclusive) else 0.707f
        val existing = indexOf(prescription, cut)

        if (existing >= 0) {
            val updated = prescription.peq.toMutableList()
            updated[existing] = updated[existing].copy(
                type = cut.type,
                enabled = enabled,
                freqHz = frequency,
                q = quality,
                // 低通/高通不使用 gain；保留原值无意义，清 0 让高级层读数不误导。
                gainDb = 0f,
            )
            return prescription.copy(peq = updated)
        }

        if (!enabled) return prescription
        if (prescription.peq.size >= ToneLimits.MAX_PEQ_BANDS) return prescription

        return prescription.copy(
            peq = prescription.peq + PeqBand(
                type = cut.type,
                enabled = true,
                freqHz = frequency,
                gainDb = 0f,
                q = quality,
            ),
        )
    }
}
