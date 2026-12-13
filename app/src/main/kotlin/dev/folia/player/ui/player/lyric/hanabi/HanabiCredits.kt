package dev.folia.player.ui.player.lyric.hanabi

import dev.folia.domain.lyrics.hanabi.BurstEvent
import dev.folia.domain.lyrics.hanabi.BurstKind
import dev.folia.domain.lyrics.hanabi.HanabiCatalog
import dev.folia.domain.lyrics.hanabi.HanabiColor
import dev.folia.domain.lyrics.hanabi.HanabiEase
import dev.folia.domain.lyrics.hanabi.HanabiLine
import dev.folia.domain.lyrics.hanabi.HanabiPalette
import dev.folia.domain.lyrics.hanabi.HanabiTuning
import dev.folia.domain.lyrics.hanabi.HanabiWord
import dev.folia.domain.lyrics.hanabi.LaunchEvent
import dev.folia.domain.lyrics.hanabi.TextSpec
import dev.folia.domain.lyrics.hanabi.TextLayout
import dev.folia.domain.lyrics.hanabi.BlockStyle
import dev.folia.domain.lyrics.hanabi.EnterFx
import dev.folia.domain.lyrics.hanabi.SingFx
import dev.folia.domain.lyrics.hanabi.ExitFx
import kotlin.math.max
import kotlin.math.min

/**
 * 花火的片尾卡（上游 `credits.ts`）：最后一句唱完，一发升空尾迹从底边升起，
 * 在曲名上方开一朵大金冠，两侧跟着千輪；曲名作为一行「歌词」逐字弹出、带色带，
 * 艺人在下、专辑在上慢慢显出。
 *
 * PV 拼贴（胶带、贴纸、跑马灯）不在这一版内，其余与上游同一套时间与布局。
 */
class HanabiCredits(
    private val width: Double,
    private val height: Double,
    private val palette: HanabiPalette,
    private val tuning: HanabiTuning,
    private val textures: IntArray,
    private val glyphs: HanabiGlyphs,
    private val atlas: Int,
    fontScale: Double,
    title: String,
    artist: String,
    album: String,
) {

    private val cleanTitle = title.trim()
    private val cleanArtist = artist.trim()
    private val cleanAlbum = album.trim()

    val hasContent: Boolean get() = cleanTitle.isNotEmpty() || cleanArtist.isNotEmpty() || cleanAlbum.isNotEmpty()

    private val bursts: List<BurstEvent> = listOf(
        BurstEvent(
            x = width * 0.5, y = height * 0.34, at = BLOOM_AT,
            spec = HanabiCatalog.burstPreset(BurstKind.KAMURO, listOf(0, 1, 3))
                .copy(count = 150, radius = 0.46, duration = 4.2),
            seed = "hanabi:credits:crown", scale = 1.0,
        ),
        BurstEvent(
            x = width * 0.2, y = height * 0.3, at = BLOOM_AT + 0.55,
            spec = HanabiCatalog.burstPreset(BurstKind.SENRIN, listOf(1, 2, 3)),
            seed = "hanabi:credits:left", scale = 0.8,
        ),
        BurstEvent(
            x = width * 0.8, y = height * 0.27, at = BLOOM_AT + 0.8,
            spec = HanabiCatalog.burstPreset(BurstKind.SENRIN, listOf(2, 3, 0)),
            seed = "hanabi:credits:right", scale = 0.8,
        ),
        BurstEvent(
            x = width * 0.5, y = height * 0.22, at = BLOOM_AT + 2.2,
            spec = HanabiCatalog.burstPreset(BurstKind.WILLOW_RING, listOf(3, 0, 1)),
            seed = "hanabi:credits:finale", scale = 0.9,
        ),
    )

    private val launches: List<LaunchEvent> = bursts.mapIndexed { k, burst ->
        LaunchEvent(
            fromX = burst.x + (if (k % 2 == 0) -1 else 1) * width * 0.02,
            fromY = height * 1.03,
            toX = burst.x,
            toY = burst.y,
            at = burst.at - 0.45,
            duration = 0.45,
            color = palette.glow,
            seed = "hanabi:credits:launch$k",
        )
    }

    private val fireworks = HanabiFireworks(
        textures, min(width, height), palette,
        amount = max(0.0, tuning.sparkAmount), maxParticles = 1400,
    )

    private val text: HanabiText? = if (cleanTitle.isEmpty()) {
        null
    } else {
        HanabiText(
            width = width,
            height = height,
            regionWidth = width * 0.72,
            regionHeight = height * 0.26,
            spec = TITLE_SPEC.copy(heroSize = TITLE_SPEC.heroSize * fontScale),
            palette = palette,
            line = titleLine(cleanTitle),
            seed = "hanabi:credits:title",
            enterAt = BLOOM_AT - 0.1,
            // 片尾卡一直停在最后一帧，字不退场。
            exitAt = 1e6,
            exitDuration = 1.0,
            motion = max(0.0, tuning.textMotion),
            blockOpacity = min(1.0, max(0.0, tuning.blockOpacity)),
            keyword = null,
            fontScale = fontScale,
        ).also { it.bindTypeface(glyphs.typeface) }
    }

    private val detailSize = max(13.0, height * 0.03)
    private val titleDone = TITLE_START + min(TITLE_SPAN, TITLE_STEP * cleanTitle.length)

    private class Detail(
        val raster: HanabiGlyphs.Raster,
        val y: Double,
        val delay: Double,
    )

    private val details: List<Detail> = buildList {
        if (cleanArtist.isNotEmpty()) {
            glyphs.label(cleanArtist.uppercase(), detailSize, 0.3, bold = true)?.let {
                add(Detail(it, 0.66 * height, if (cleanTitle.isNotEmpty()) titleDone else 1.2))
            }
        }
        if (cleanAlbum.isNotEmpty()) {
            glyphs.label(cleanAlbum, detailSize * 0.8, 0.16, bold = false)?.let {
                add(Detail(it, 0.35 * height, (if (cleanTitle.isNotEmpty()) titleDone else 1.2) + 0.3))
            }
        }
    }

    /** elapsed：片尾开始后的秒数。 */
    fun draw(elapsed: Double, batch: HanabiBatch, atlasTexture: Int) {
        val time = max(0.0, elapsed)
        batch.blend(false)
        fireworks.draw(time, bursts, launches, batch, HanabiMatrix())
        text?.draw(time, batch, HanabiMatrix.translate(width / 2, height * 0.5))
        for (detail in details) {
            val k = HanabiEase.smooth((time - detail.delay) / 0.9)
            val alpha = k * 0.92
            if (alpha <= 0.004) continue
            val centerY = detail.y + (1 - k) * height * 0.02
            val w = detail.raster.width
            val h = detail.raster.height
            val xs = doubleArrayOf(width / 2 - w / 2, width / 2 + w / 2, width / 2 + w / 2, width / 2 - w / 2)
            val ys = doubleArrayOf(centerY - h / 2, centerY - h / 2, centerY + h / 2, centerY + h / 2)
            val color = palette.paper
            batch.quadPoints(
                atlasTexture, xs, ys,
                detail.raster.u0, detail.raster.v0, detail.raster.u1, detail.raster.v1,
                HanabiDraw.r(color), HanabiDraw.g(color), HanabiDraw.b(color),
                alpha.toFloat(),
            )
        }
        batch.blend(false)
    }

    companion object {
        /** 大烟花开花 / 曲名第一个字被唱到的时刻（片尾卡内的时间）。 */
        const val BLOOM_AT = 1.1
        const val TITLE_START = 1.45
        const val TITLE_STEP = 0.12
        const val TITLE_SPAN = 2.0

        val TITLE_SPEC = TextSpec(
            layout = TextLayout.CENTER,
            heroSize = 0.11,
            emphasis = 0.2,
            tilt = 0.0,
            block = BlockStyle.BAND,
            enter = EnterFx.POP,
            sing = SingFx.COLOR,
            exit = ExitFx.ASCEND,
            stagger = 0.05,
            outline = false,
            hardShadow = true,
        )

        /** 曲名做成一行「歌词」：每个字依次被唱到。 */
        private fun titleLine(title: String): HanabiLine {
            val chars = title.toList()
            val step = min(TITLE_STEP, TITLE_SPAN / max(chars.size, 1))
            val words = chars.mapIndexed { i, ch ->
                HanabiWord(ch.toString(), TITLE_START + i * step, TITLE_START + (i + 1) * step)
            }
            return HanabiLine(
                start = TITLE_START,
                end = TITLE_START + step * chars.size + 0.4,
                text = title,
                words = words,
            )
        }

        /** 歌词 1.2 秒内淡出；片尾卡 0.3 秒起 0.8 秒淡入。 */
        fun frame(time: Double, finalEndTime: Double): Boolean = time > finalEndTime

        fun lyricAlpha(time: Double, finalEndTime: Double): Double {
            val elapsed = time - finalEndTime
            if (elapsed <= 0) return 1.0
            return 1 - HanabiEase.smooth(elapsed / 1.2)
        }

        fun posterAlpha(time: Double, finalEndTime: Double): Double {
            val elapsed = time - finalEndTime
            if (elapsed <= 0) return 0.0
            return HanabiEase.smooth((elapsed - 0.3) / 0.8)
        }
    }
}
