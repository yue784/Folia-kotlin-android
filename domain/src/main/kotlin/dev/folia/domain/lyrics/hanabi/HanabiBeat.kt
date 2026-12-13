package dev.folia.domain.lyrics.hanabi

/**
 * 花火在智能动感模式里的「随拍开花」（上游 `hanabiBeatFx.ts`）。
 *
 * 用的是整张节拍表而不是「刚触发的拍」：哪一拍在哪开、开多大只由拍的时刻与种子决定，
 * 画面仍然只由时间决定——拖进度、暂停补帧都对，升空尾迹也能提前起飞、正好在拍上开花。
 *
 * 小烟花散在夜空上半部与两侧，小节第一拍开在上方中间一带、从画面底边升空。
 * 都排在字的后面（调用方把事件并进镜头的主烟花列表即可）。
 */
object HanabiBeat {

    /** 一拍的烟花从开花到熄灭最多多久（秒）；场景按它取时间窗。 */
    const val SHELL_LIFE = 1.8

    private val BEAT_KINDS = listOf(
        BurstKind.BOTAN, BurstKind.SENRIN, BurstKind.STROBE,
        BurstKind.STAR, BurstKind.HEART, BurstKind.RING,
    )
    private val DOWNBEAT_KINDS = listOf(
        BurstKind.KIKU, BurstKind.RING, BurstKind.WILLOW_RING,
        BurstKind.CROSSETTE, BurstKind.PALM,
    )

    /** 一拍要开的花：位置是画面宽 / 高的比例。 */
    class Shell(
        val t: Double,
        val downbeat: Boolean,
        val sx: Double,
        val sy: Double,
        val spec: BurstSpec,
        /** 小节第一拍从画面底边升空，到达时刻 = t。 */
        val launch: Boolean,
        val seed: String,
    )

    /**
     * 整首曲子的拍 → 烟花。strength 是效果强度 0..2（1 是调好的样子）：
     * 粒子数与半径都跟着它。没有节拍表时返回空。
     */
    fun shells(beatsMs: List<Long>, downbeatsMs: List<Long>, seed: String, strength: Double): List<Shell> {
        if (strength <= 0 || beatsMs.isEmpty()) return emptyList()
        val downbeats = downbeatsMs.toHashSet()
        val result = ArrayList<Shell>(beatsMs.size)
        for (ms in beatsMs) {
            val t = ms / 1000.0
            val key = "$seed:beat:${Math.round(t * 1000)}"
            val random = HanabiRandom.rng(key)
            val downbeat = downbeats.contains(ms)
            val kinds = if (downbeat) DOWNBEAT_KINDS else BEAT_KINDS
            val kind = kinds[(random() * kinds.size).toInt().coerceIn(0, kinds.size - 1)]
            // 三色从调色板的 sparks 里循环取（0..4），偏移随机，整首不重复单调。
            val base = (random() * 5).toInt()
            val colors = listOf((base) % 5, (base + 1) % 5, (base + 3) % 5)
            val size = (0.55 + 0.45) * (0.7 + 0.3 * strength)
            val preset = HanabiCatalog.burstPreset(kind, colors)
            val spec = if (downbeat) {
                preset.copy(
                    count = Math.round(80 * (0.5 + 0.5 * strength)).toInt(),
                    radius = 0.2 * size,
                    duration = 1.7,
                )
            } else {
                preset.copy(
                    count = Math.round(28 * (0.5 + 0.5 * strength)).toInt(),
                    radius = 0.09 * size,
                    duration = 1.1,
                    trail = 0.25,
                )
            }
            result += Shell(
                t = t,
                downbeat = downbeat,
                sx = if (downbeat) 0.2 + random() * 0.6 else 0.06 + random() * 0.88,
                sy = if (downbeat) 0.12 + random() * 0.2 else 0.07 + random() * 0.36,
                spec = spec,
                launch = downbeat,
                seed = key,
            )
        }
        return result
    }

    // ─── 随拍推镜 ────────────────────────────────────────────────────────

    /** 每拍推近的比例与重拍额外推近的比例（强度 1 时）。 */
    const val PULSE_ZOOM = 0.035
    const val PULSE_DOWNBEAT_ZOOM = 0.045

    /** 每拍左右交替摆的角度（度）。 */
    const val PULSE_KICK_DEG = 1.6

    /**
     * 一帧的拍包络（0..2）：取最近一拍 / 重拍的冲击，指数衰减。
     *
     * 上游读的是实时分析给出的包络；这里从整张节拍表反推，所以拖进度、暂停补帧都一致。
     */
    fun pulse(beatsMs: List<Long>, downbeatsMs: List<Long>, time: Double): DoubleArray {
        if (beatsMs.isEmpty()) return doubleArrayOf(0.0, 0.0)
        val downbeats = downbeatsMs.toHashSet()
        val index = firstAtOrBefore(beatsMs, time)
        if (index < 0) return doubleArrayOf(0.0, 0.0)
        val last = beatsMs[index] / 1000.0
        val age = time - last
        if (age < 0 || age > 0.5) return doubleArrayOf(0.0, 0.0)
        val decay = Math.exp(-age / 0.16)
        val down = if (downbeats.contains(beatsMs[index])) decay else 0.0
        return doubleArrayOf(decay, down)
    }

    private fun firstAtOrBefore(beatsMs: List<Long>, time: Double): Int {
        val ms = (time * 1000).toLong()
        var low = 0
        var high = beatsMs.size - 1
        var found = -1
        while (low <= high) {
            val middle = (low + high) / 2
            if (beatsMs[middle] <= ms) {
                found = middle
                low = middle + 1
            } else {
                high = middle - 1
            }
        }
        return found
    }

    /** 拍推镜的缩放与旋转（弧度）。rotationSign 每拍交替。 */
    fun pulseTransform(beat: Double, downbeat: Double, sign: Double): DoubleArray =
        doubleArrayOf(
            1 + PULSE_ZOOM * beat.coerceAtLeast(0.0) + PULSE_DOWNBEAT_ZOOM * downbeat.coerceAtLeast(0.0),
            (PULSE_KICK_DEG * Math.PI / 180) * beat.coerceAtLeast(0.0) * sign,
        )
}
