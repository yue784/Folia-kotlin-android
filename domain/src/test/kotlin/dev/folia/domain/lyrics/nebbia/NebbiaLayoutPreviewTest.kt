package dev.folia.domain.lyrics.nebbia

import dev.folia.domain.lyrics.ParsedLyricLine
import dev.folia.domain.lyrics.ParsedLyricWord
import java.awt.BasicStroke
import java.awt.Color
import java.awt.Font
import java.awt.Graphics2D
import java.awt.RenderingHints
import java.awt.geom.AffineTransform
import java.awt.image.BufferedImage
import java.io.File
import javax.imageio.ImageIO
import org.junit.Test

/**
 * 排版预览工具（不是断言测试）：把 [NebbiaLayout] 的结果按实际位置和字号画成占位框，
 * 生成竖屏 / 横屏两张 PNG，用来肉眼核对横竖屏的差异。
 *
 * 只画框不画字形：环境里不一定有中日文字体，字形会变豆腐块，反而看不清排版；
 * 字的大小由框的边长表示，旋转由框的角度表示，这已经足够验证「字在哪、多大、是否竖排」。
 */
class NebbiaLayoutPreviewTest {

    @Test
    fun `生成排版预览图`() {
        val source = NebbiaChars.buildNebbiaLines(threeLines(), "preview")
        // 写到系统临时目录，避免硬编码绝对路径在 CI runner 上无写权限导致失败
        val outDir = File(System.getProperty("java.io.tmpdir"), "nebbia-layout-preview").apply { mkdirs() }
        render(source, 1080.0, 2400.0, File(outDir, "portrait-1080x2400.png"))
        render(source, 2400.0, 1080.0, File(outDir, "landscape-2400x1080.png"))
    }

    private fun render(source: List<NebbiaSourceLine>, w: Double, h: Double, out: File) {
        val positions = NebbiaLayout.layoutNebbiaSong(
            lines = source,
            width = w,
            height = h,
            params = NebbiaLayoutParams(),
            strokes = NebbiaStrokeCount.EMPTY,
            visibleUntil = { source[it].end + 0.05 },
            fogAt = { source[it].end },
        )
        val img = BufferedImage(w.toInt(), h.toInt(), BufferedImage.TYPE_INT_RGB)
        val g = img.createGraphics()
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
        g.color = Color(5, 7, 10)
        g.fillRect(0, 0, img.width, img.height)
        // 边距参考线（mx = W*0.05, my = H*0.07）
        g.color = Color(45, 55, 70)
        g.stroke = BasicStroke(1f)
        val mx = w * 0.05
        val my = h * 0.07
        g.drawLine(mx.toInt(), 0, mx.toInt(), img.height)
        g.drawLine((w - mx).toInt(), 0, (w - mx).toInt(), img.height)
        g.drawLine(0, my.toInt(), img.width, my.toInt())
        g.drawLine(0, (h - my).toInt(), img.width, (h - my).toInt())

        val palette = arrayOf(Color(255, 120, 90), Color(90, 200, 220), Color(140, 220, 130))
        positions.forEachIndexed { li, line ->
            val color = palette[li % palette.size]
            line.forEach { pos ->
                val save = g.transform
                val at = AffineTransform()
                at.translate(pos.x, pos.y)
                at.rotate(pos.rot)
                g.transform(at)
                g.color = Color(color.red, color.green, color.blue, 70)
                g.fillRect((-pos.s / 2).toInt(), (-pos.s / 2).toInt(), pos.s.toInt(), pos.s.toInt())
                g.color = color
                g.stroke = BasicStroke(1.5f)
                g.drawRect((-pos.s / 2).toInt(), (-pos.s / 2).toInt(), pos.s.toInt(), pos.s.toInt())
                g.transform = save
                g.color = Color.WHITE
                g.fillOval((pos.x - 2).toInt(), (pos.y - 2).toInt(), 4, 4)
            }
        }
        g.font = Font(Font.MONOSPACED, Font.BOLD, (h * 0.02).toInt().coerceAtLeast(14))
        g.color = Color(200, 210, 225)
        g.drawString("Nebbia layout  ${w.toInt()}x${h.toInt()}", 20, 30)
        g.dispose()
        // 这是预览工具而非断言测试：写入失败（如 CI 环境无图形/字体支持）不应让测试失败
        runCatching { ImageIO.write(img, "png", out) }
            .onFailure { println("跳过排版预览图写入 ${out.absolutePath}: ${it.message}") }
    }

    private fun threeLines(): List<ParsedLyricLine> = listOf(
        line(0, 3000, "我会在你身边", listOf(Triple("我", 0L, 500L), Triple("会", 500L, 1000L), Triple("在", 1000L, 1500L), Triple("你", 1500L, 2000L), Triple("身边", 2000L, 3000L))),
        line(3000, 7000, "看这城市的灯光", listOf(Triple("看", 3000L, 3500L), Triple("这", 3500L, 4000L), Triple("城市", 4000L, 5000L), Triple("的", 5000L, 5500L), Triple("灯光", 5500L, 7000L))),
        line(7000, 10000, "雨落在车窗上", listOf(Triple("雨", 7000L, 7600L), Triple("落", 7600L, 8200L), Triple("在", 8200L, 8800L), Triple("车窗", 8800L, 9500L), Triple("上", 9500L, 10000L))),
    )

    private fun line(start: Long, end: Long, text: String, words: List<Triple<String, Long, Long>>): ParsedLyricLine =
        ParsedLyricLine(
            startMs = start,
            endMs = end,
            text = text,
            words = words.map { ParsedLyricWord(it.first, it.second, it.third) },
        )
}
