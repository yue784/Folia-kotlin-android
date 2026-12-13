package dev.folia.player.ui.player.lyric.hanabi

import dev.folia.domain.lyrics.hanabi.HanabiPalette
import kotlin.math.max
import kotlin.math.min

/**
 * 画框装饰（上游 `overlay.ts`）：左上角一枚「花火」朱印，右缘竖排的小字 HANABI，
 * 左下三颗烟花色的圆点 + 细线，右下一个角标。
 *
 * 静态、小而淡，离画面边缘留足——镜头畸变会把边缘 5% 推出画面。
 * 用 'kawaii' 那一套配色（与片尾卡一致），与段落调色板无关。
 */
object HanabiOverlay {

    fun draw(
        batch: HanabiBatch,
        width: Double,
        height: Double,
        palette: HanabiPalette,
        painter: HanabiPainter,
    ) {
        val unit = min(width, height)
        val padX = max(width * 0.07, unit * 0.06)
        val padY = max(height * 0.08, unit * 0.06)
        val line = max(1.2, unit / 640)
        val matrix = HanabiMatrix()

        // 左上角的朱印：实心圆 + 一圈细描边 + 印面两个字。
        val seal = unit * 0.024
        val sealX = padX + seal
        val sealY = padY + seal
        val sealColor = palette.blocks[0]
        batch.circle(sealX, sealY, seal, HanabiDraw.r(sealColor), HanabiDraw.g(sealColor), HanabiDraw.b(sealColor), 0.85f, 40)
        HanabiDraw.strokeCircle(batch, matrix, sealX, sealY, seal * 1.28, line, sealColor, 0.5)
        val sealSize = seal * 0.66
        painter.glyph("花", sealSize, sealX - sealSize * 0.52, sealY, 0.0, palette.ink, 0.95)
        painter.glyph("火", sealSize, sealX + sealSize * 0.52, sealY, 0.0, palette.ink, 0.95)

        // 右缘竖排的 HANABI，下面接一根短竖线。
        val letter = unit * 0.017
        for ((i, ch) in "HANABI".withIndex()) {
            painter.glyph(ch.toString(), letter, width - padX, padY + letter * (0.6 + i * 1.5), 0.0, palette.paper, 0.55)
        }
        val stemTop = padY + letter * (0.6 + 6 * 1.5)
        batch.line(
            width - padX, stemTop, width - padX, stemTop + unit * 0.08, line,
            HanabiDraw.r(palette.paper), HanabiDraw.g(palette.paper), HanabiDraw.b(palette.paper), 0.35f,
        )

        // 左下三颗圆点 + 一条细线。
        val dotY = height - padY
        palette.sparks.take(3).forEachIndexed { i, color ->
            batch.circle(
                padX + i * unit * 0.018, dotY, unit * 0.0055,
                HanabiDraw.r(color), HanabiDraw.g(color), HanabiDraw.b(color), 0.85f, 16,
            )
        }
        batch.line(
            padX + unit * 0.05, dotY, padX + unit * 0.16, dotY, line,
            HanabiDraw.r(palette.paper), HanabiDraw.g(palette.paper), HanabiDraw.b(palette.paper), 0.35f,
        )

        // 右下角标：一个直角。
        val arm = unit * 0.035
        val accent = palette.accent
        batch.line(
            width - padX - arm, height - padY, width - padX, height - padY, line * 1.4,
            HanabiDraw.r(accent), HanabiDraw.g(accent), HanabiDraw.b(accent), 0.6f,
        )
        batch.line(
            width - padX, height - padY, width - padX, height - padY - arm, line * 1.4,
            HanabiDraw.r(accent), HanabiDraw.g(accent), HanabiDraw.b(accent), 0.6f,
        )
    }
}
