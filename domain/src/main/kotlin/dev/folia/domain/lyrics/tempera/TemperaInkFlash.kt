package dev.folia.domain.lyrics.tempera

import kotlin.math.ceil
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

/** 鼓点列表（秒/强度/种类），与上游 `DrumHits` 对齐；`DRUM_HAT` 不强闪。 */
data class TemperaDrumHits(
    val times: DoubleArray,
    val strengths: DoubleArray,
    val kinds: IntArray,
) {
    companion object {
        const val DRUM_HAT = 2
    }
}

/** 墨染奥行的可平铺噪声场（上游 `temperaInkFlash.ts` 的 canvas 生成部分）。 */
object TemperaInkNoise {

    const val TEX_W = 512
    const val TEX_H = 320
    const val CELLS_X = 8
    const val CELLS_Y = 5
    const val TEXTURE_COUNT = 4
    /** 每个空闲时段至少生成的行数。 */
    const val INK_ROWS_PER_SLOT = 6

    /** JS 风格的确定性 LCG（上游 `seededRandom`）。 */
    internal class SeededRandom(seed: Double) {
        private var state: Long = run {
            val initial = toUint32(seed * 2654435761.0 + 12345.0)
            if (initial == 0L) 1L else initial
        }

        fun next(): Double {
            state = (state * 1664525L + 1013904223L) and 0xFFFFFFFFL
            return state.toDouble() / 4294967296.0
        }

        private fun toUint32(value: Double): Long {
            val truncated = if (value < 0) ceil(value) else floor(value)
            val mod = truncated % 4294967296.0
            val positive = if (mod < 0) mod + 4294967296.0 else mod
            return positive.toLong() and 0xFFFFFFFFL
        }
    }

    /** 晶格在 (periodX, periodY) 处环绕的值噪声，fBm 因而可平铺。 */
    internal class TileableNoise(seed: Double) {
        private val table = FloatArray(256 * 256).also { table ->
            val random = SeededRandom(seed)
            for (i in table.indices) table[i] = random.next().toFloat()
        }

        private fun wrap(value: Int, period: Int): Int = ((value % period) + period) % period

        fun sample(x: Double, y: Double, periodX: Int, periodY: Int): Double {
            val xi = floor(x).toInt()
            val yi = floor(y).toInt()
            val xf = x - xi
            val yf = y - yi
            val u = xf * xf * (3 - 2 * xf)
            val v = yf * yf * (3 - 2 * yf)
            fun at(a: Int, b: Int): Double =
                table[(wrap(b, periodY) shl 8) or wrap(a, periodX)].toDouble()
            val top = at(xi, yi) + (at(xi + 1, yi) - at(xi, yi)) * u
            val bottom = at(xi, yi + 1) + (at(xi + 1, yi + 1) - at(xi, yi + 1)) * u
            return top + (bottom - top) * v
        }
    }

    private fun tileableFbm(
        noise: TileableNoise,
        u: Double,
        v: Double,
        cellsX: Int,
        cellsY: Int,
        octaves: Int,
    ): Double {
        var sum = 0.0
        var amplitude = 0.5
        var norm = 0.0
        var scale = 1
        for (octave in 0 until octaves) {
            sum += amplitude * noise.sample(
                u * cellsX * scale,
                v * cellsY * scale,
                cellsX * scale,
                cellsY * scale,
            )
            norm += amplitude
            amplitude *= 0.5
            scale *= 2
        }
        return sum / norm
    }

    class Job internal constructor(val index: Int) {
        internal val cloud = TileableNoise(101.0 + index * 17)
        internal val warp = TileableNoise(907.0 + index * 31)
        internal val shade = TileableNoise(4409.0 + index * 13)
        internal val field = FloatArray(TEX_W * TEX_H)
        internal val mottle = FloatArray(TEX_W * TEX_H)
        var row: Int = 0
            internal set
    }

    fun startJob(index: Int): Job = Job(index)

    private fun fillRow(job: Job, y: Int) {
        val base = y * TEX_W
        val v = y.toDouble() / TEX_H
        for (x in 0 until TEX_W) {
            val u = x.toDouble() / TEX_W
            val wx = tileableFbm(job.warp, u, v, CELLS_X, CELLS_Y, 2) - 0.5
            val wy = tileableFbm(job.warp, u + 0.37, v + 0.61, CELLS_X, CELLS_Y, 2) - 0.5
            job.field[base + x] = tileableFbm(job.cloud, u + wx * 0.04, v + wy * 0.06, CELLS_X, CELLS_Y, 5).toFloat()
            job.mottle[base + x] = tileableFbm(job.shade, u + 0.5, v + 0.5, CELLS_X * 3, CELLS_Y * 3, 3).toFloat()
        }
    }

    /** 一次推进最多 `maxRows` 行；返回是否已填满。 */
    fun fillRows(job: Job, maxRows: Int = Int.MAX_VALUE): Boolean {
        val target = min(TEX_H, job.row + maxRows)
        while (job.row < target) {
            fillRow(job, job.row)
            job.row += 1
        }
        return job.row >= TEX_H
    }

    /** 等价于上游空闲时段调度：至少推进 `minRows` 行，`hasTime` 允许时继续。 */
    fun fillRowsWhile(job: Job, hasTime: () -> Boolean, minRows: Int = INK_ROWS_PER_SLOT): Boolean {
        val minimum = min(TEX_H, job.row + minRows)
        while (job.row < TEX_H && (job.row < minimum || hasTime())) {
            fillRow(job, job.row)
            job.row += 1
        }
        return job.row >= TEX_H
    }

    /** 按分位数拉伸到 0..1 后写入 ARGB 像素：R 高字节、G 低字节（16 位场）、B 斑驳、A 不透明。 */
    fun finish(job: Job): IntArray {
        val field = job.field
        val mottle = job.mottle
        val sorted = field.copyOf()
        sorted.sort()
        val low = sorted[floor(sorted.size * 0.02).toInt()].toDouble()
        val high = sorted[floor(sorted.size * 0.98).toInt()].toDouble()
        val pixels = IntArray(field.size)
        for (i in field.indices) {
            val value = if (high - low == 0.0) 0.0 else (field[i].toDouble() - low) / (high - low)
            val n = (TemperaEasing.clamp01(value) * 65535.0).roundToInt()
            val r = (n shr 8) and 0xFF
            val g = n and 0xFF
            val b = (255.0 * TemperaEasing.clamp01(mottle[i].toDouble())).roundToInt() and 0xFF
            pixels[i] = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
        }
        return pixels
    }

    /** 同步构建一整张纹理（背景线程用；分帧构建请用 Job）。 */
    fun buildTexture(index: Int): IntArray {
        val job = startJob(index)
        fillRows(job)
        return finish(job)
    }
}

/** 墨染奥行的逐帧参数（上游 `temperaInkFlash.ts` 的 update 部分）。 */
object TemperaInkFlash {

    const val HIT_FLOOR = 0.4
    /** 两次闪烁至少相隔（秒）。 */
    const val HIT_GAP = 0.2
    const val FLASH_HOLD = 0.16
    const val FLASH_FALL = 0.09
    const val FLASH_ATTACK = 0.015
    const val FLASH_ALPHA = 0.28
    const val STAIN_ALPHA = 0.07
    const val INK_THRESHOLD = 0.68
    const val STAIN_LIFT = 0.9
    const val MIN_VISIBLE_ALPHA = 0.003

    /** 一层噪声贴图的映射：贴图索引 + uRows(4) + uOffsets(2)。 */
    data class Layer(val textureIndex: Int, val rows: FloatArray, val offsets: FloatArray)

    data class State(
        val layers: List<Layer>,
        val alphas: FloatArray,
        val ink: FloatArray,
        val threshold: Float,
    )

    /** 会闪烁的底鼓/军鼓命中在 `hits` 里的下标（缓存一次）。 */
    fun resolveFlashIndices(hits: TemperaDrumHits): IntArray {
        val picked = ArrayList<Int>()
        var last = Double.NEGATIVE_INFINITY
        for (i in hits.times.indices) {
            if (hits.kinds[i] == TemperaDrumHits.DRUM_HAT || hits.strengths[i] < HIT_FLOOR) continue
            if (hits.times[i] - last < HIT_GAP) continue
            picked += i
            last = hits.times[i]
        }
        return picked.toIntArray()
    }

    /** 一次编译好的闪烁时间线，供逐帧二分查找。 */
    class Timeline(val hits: TemperaDrumHits) {
        val indices: IntArray = resolveFlashIndices(hits)

        /** `time` 之前最近一次闪烁在 `indices` 中的位置；没有返回 -1。 */
        fun lastFlash(time: Double): Int = findLastFlash(hits, indices, time)
    }

    fun findLastFlash(hits: TemperaDrumHits, indices: IntArray, time: Double): Int {
        var low = 0
        var high = indices.size
        while (low < high) {
            val middle = (low + high) ushr 1
            if (hits.times[indices[middle]] <= time) low = middle + 1 else high = middle
        }
        return low - 1
    }

    /** 命中后 `age` 秒的闪烁强度：15ms 上升、保持、再指数回落。 */
    fun flashEnvelope(age: Double): Double {
        if (age < 0) return 0.0
        if (age < FLASH_ATTACK) return age / FLASH_ATTACK
        if (age < FLASH_ATTACK + FLASH_HOLD) return 1.0
        return exp(-(age - FLASH_ATTACK - FLASH_HOLD) / FLASH_FALL)
    }

    private fun placeLayer(
        textureIndex: Int,
        rotation: Double,
        scaleX: Double,
        scaleY: Double,
        offsetX: Double,
        offsetY: Double,
    ): Layer {
        val cos = kotlin.math.cos(rotation)
        val sin = kotlin.math.sin(rotation)
        val spanX = TemperaInkNoise.TEX_W * scaleX
        val spanY = TemperaInkNoise.TEX_H * scaleY
        return Layer(
            textureIndex = textureIndex,
            rows = floatArrayOf(
                (cos / spanX).toFloat(),
                (sin / spanX).toFloat(),
                (-sin / spanY).toFloat(),
                (cos / spanY).toFloat(),
            ),
            offsets = floatArrayOf(
                (offsetX / spanX).toFloat(),
                (offsetY / spanY).toFloat(),
            ),
        )
    }

    /**
     * 计算一帧墨染参数。返回 null 表示整层隐藏
     * （效果关闭、噪声未就绪、无鼓点，或综合透明度低于可见阈值）。
     */
    fun resolveFrame(
        time: Double,
        width: Double,
        height: Double,
        strength: Double,
        hits: TemperaDrumHits?,
        timeline: Timeline?,
        paragraphIndex: Int,
        inkColor: String,
        texturesReady: Boolean,
    ): State? {
        if (strength <= 0.0 || !texturesReady || hits == null) return null
        val indices = timeline?.indices ?: resolveFlashIndices(hits)
        val last = findLastFlash(hits, indices, time)
        val unit = min(width, height)
        // 贴图短边至少覆盖屏幕对角线：任意旋转下都铺满，且一格纹样不会重复出现。
        val cover = hypot(width, height) / TemperaInkNoise.TEX_H

        val channels = TemperaColorUtil.parseColorChannels(inkColor.ifEmpty { "#ffffff" })
        val ink = if (channels != null) {
            floatArrayOf((channels.r / 255.0).toFloat(), (channels.g / 255.0).toFloat(), (channels.b / 255.0).toFloat())
        } else {
            floatArrayOf(1f, 1f, 1f)
        }

        val slots = arrayOfNulls<Layer>(3)
        val alphas = FloatArray(3)
        var lift = 0.0
        // 槽 0 是最新一次命中（最上层），槽 1 是上一次、仍在淡出。
        for (slot in 0 until 2) {
            val layer = 2 - slot
            val position = last - slot
            val hitTime = if (position >= 0) hits.times[indices[position]] else Double.NEGATIVE_INFINITY
            val envelope = flashEnvelope(time - hitTime)
            if (envelope < 0.01) {
                alphas[layer] = 0f
                continue
            }
            lift = max(lift, envelope)
            // 形状只由这次命中自己的时间决定：同一批命中重挑时形状保持一致。
            val random = TemperaInkNoise.SeededRandom(kotlin.math.round(hitTime * 100).toDouble())
            val textureIndex = floor(random.next() * TemperaInkNoise.TEXTURE_COUNT).toInt()
            val rotation = (random.next() - 0.5) * 0.7
            val scale = cover * (1 + random.next() * 0.15)
            val mirror = if (random.next() < 0.5) -1.0 else 1.0
            slots[layer] = placeLayer(
                textureIndex = textureIndex,
                rotation = rotation,
                scaleX = scale * mirror,
                scaleY = scale,
                offsetX = random.next() * TemperaInkNoise.TEX_W * scale,
                offsetY = random.next() * TemperaInkNoise.TEX_H * scale,
            )
            alphas[layer] = TemperaEasing.clamp01(envelope * FLASH_ALPHA * strength).toFloat()
        }

        val stainRandom = TemperaInkNoise.SeededRandom((max(0, paragraphIndex) * 7 + 3).toDouble())
        val stainTexture = floor(stainRandom.next() * TemperaInkNoise.TEXTURE_COUNT).toInt()
        val stainOffsetX = stainRandom.next() * width
        val stainOffsetY = stainRandom.next() * height - time * unit * 0.006
        slots[0] = placeLayer(
            textureIndex = stainTexture,
            rotation = 0.0,
            scaleX = cover,
            scaleY = cover,
            offsetX = stainOffsetX,
            offsetY = stainOffsetY,
        )
        alphas[0] = (STAIN_ALPHA * min(1.0, strength) * (1 - STAIN_LIFT * lift)).toFloat()

        val visible = max(alphas[0].toDouble(), max(alphas[1].toDouble(), alphas[2].toDouble())) >= MIN_VISIBLE_ALPHA
        if (!visible) return null
        return State(
            layers = listOf(
                slots[0]!!,
                slots[1] ?: placeLayer(0, 0.0, 1.0, 1.0, 0.0, 0.0),
                slots[2] ?: placeLayer(0, 0.0, 1.0, 1.0, 0.0, 0.0),
            ),
            alphas = alphas,
            ink = ink,
            threshold = INK_THRESHOLD.toFloat(),
        )
    }
}
