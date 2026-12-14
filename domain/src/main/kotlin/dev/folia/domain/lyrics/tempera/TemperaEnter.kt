package dev.folia.domain.lyrics.tempera

import kotlin.math.hypot

/** 逐字入场方式（上游 `TEMPERA_ENTER_STYLES`，顺序一致）。 */
enum class TemperaEnterStyle(val key: String) {
    SLIDE("slide"),
    FROM_LEFT("from-left"),
    FROM_RIGHT("from-right"),
    FROM_ABOVE("from-above"),
    FROM_BELOW("from-below"),
    SWING("swing"),
    STAMP("stamp"),
    ;

    companion object {
        /** 上游 `TEMPERA_ENTER_STYLES[floor(hash01 * 7) % 7]`。 */
        fun pick(index: Int): TemperaEnterStyle = entries[Math.floorMod(index, entries.size)]
    }
}

/** 上游 `TemperaEnterInput`。 */
data class TemperaEnterInput(
    val enterX: Double,
    val enterY: Double,
    val enterRotation: Double,
    val enterScale: Double,
)

/** 上游 `TemperaEnterFrame`。 */
data class TemperaEnterFrame(
    val x: Double,
    val y: Double,
    val rotation: Double,
    val scaleX: Double,
    val scaleY: Double,
    /** 0 表示该样式没有值得拖影的位移（stamp 无从拖尾）。 */
    val echo: Double,
)

/** 入场样式求解（上游 `temperaEnterStyles.ts`）。 */
object TemperaEnter {

    private fun directional(
        input: TemperaEnterInput,
        travel: Double,
        uniform: Double,
        dirX: Double,
        dirY: Double,
        rotationScale: Double,
    ): TemperaEnterFrame {
        val magnitude = hypot(input.enterX, input.enterY)
        val length = hypot(dirX, dirY).let { if (it == 0.0) 1.0 else it }
        return TemperaEnterFrame(
            x = (dirX / length) * magnitude * travel,
            y = (dirY / length) * magnitude * travel,
            rotation = input.enterRotation * rotationScale * travel,
            scaleX = uniform,
            scaleY = uniform,
            echo = travel,
        )
    }

    /**
     * 解析某个样式在入场某刻的偏移/旋转/缩放。
     * [travel] 在窗口内从 1 走到 0；[linear] 是原始 0→1 进度。
     */
    fun resolve(style: TemperaEnterStyle, input: TemperaEnterInput, travel: Double, linear: Double): TemperaEnterFrame {
        val settle = TemperaEasing.easeSoftBack(linear)
        val uniform = input.enterScale + (1 - input.enterScale) * settle

        return when (style) {
            TemperaEnterStyle.FROM_LEFT -> directional(input, travel, uniform, -1.0, 0.12, 0.4)
            TemperaEnterStyle.FROM_RIGHT -> directional(input, travel, uniform, 1.0, -0.12, 0.4)
            TemperaEnterStyle.FROM_ABOVE -> directional(input, travel, uniform, 0.12, -1.0, 0.4)
            TemperaEnterStyle.FROM_BELOW -> directional(input, travel, uniform, -0.12, 1.0, 0.4)
            TemperaEnterStyle.SWING -> TemperaEnterFrame(
                x = input.enterX * 0.6 * travel,
                y = input.enterY * 0.6 * travel,
                rotation = (input.enterRotation + TemperaEasing.signOrOne(input.enterRotation) * 0.95) * travel,
                scaleX = uniform,
                scaleY = uniform,
                echo = travel * 0.8,
            )

            TemperaEnterStyle.STAMP -> TemperaEnterFrame(
                x = 0.0,
                y = 0.0,
                rotation = input.enterRotation * 0.6 * travel,
                scaleX = 1 + travel * 0.7,
                scaleY = 1 + travel * 0.7,
                echo = 0.0,
            )

            TemperaEnterStyle.SLIDE -> TemperaEnterFrame(
                x = input.enterX * travel,
                y = input.enterY * travel,
                rotation = input.enterRotation * travel,
                scaleX = uniform,
                scaleY = uniform,
                echo = travel,
            )
        }
    }
}
