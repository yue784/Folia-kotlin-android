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
import android.opengl.GLES20
import android.graphics.Typeface
import kotlin.math.hypot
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
    /** 拼贴纹理的字族回落（上游 `createCollageTextureCache(pixi, resolution, font)` 的 font）。 */
    collageTypeface: Typeface? = null,
    /** 拼贴纹理的像素密度（上游 resolution）。 */
    resolution: Double = 2.0,
    /** 详情文字的字重（上游 resolveThemeFontWeight(theme, 600)）。 */
    detailWeight: Int = 600,
    /** 主题图标名：金冠开花时蹦出第一个（上游 options.icons）。 */
    icons: List<String> = emptyList(),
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
            spec = TITLE_SPEC,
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
            glyphs.labelBlock(cleanArtist.uppercase(), detailSize, 0.3, weight = detailWeight, maxWidth = width * 0.7)?.let {
                add(Detail(it, 0.66 * height, if (cleanTitle.isNotEmpty()) titleDone else 1.2))
            }
        }
        if (cleanAlbum.isNotEmpty()) {
            glyphs.labelBlock(cleanAlbum, detailSize * 0.8, 0.16, weight = detailWeight, maxWidth = width * 0.7)?.let {
                add(Detail(it, 0.35 * height, (if (cleanTitle.isNotEmpty()) titleDone else 1.2) + 0.3))
            }
        }
    }

    /** 片尾卡自己的烟花辉光（上游 sky.filters = [glow]）。 */
    private var glow: HanabiBloom? = null

    /** 片尾卡的拼贴（上游 tuning.collage > 0 时：电影胶片、蕾丝花边、图标贴纸、贴纸、贴纸气球）。 */
    private val collageTextures: HanabiCollageTextures? =
        if (tuning.collage > 0 && !tuning.textOnly) HanabiCollageTextures(collageTypeface, resolution) else null

    private val collage: HanabiCollageView? = collageTextures?.let { tex ->
        val unit = min(width, height)
        val stayAt = 1e6
        val stayDur = 1.0
        fun band(style: HanabiStripStyle, y: Double, rotation: Double, color: Int, at: Double, from: Int): HanabiCollage.Strip {
            val film = style == HanabiStripStyle.FILM
            return HanabiCollage.Strip(
                style = style,
                x = width / 2,
                y = y,
                length = hypot(width, height) * 1.25,
                thickness = max(18.0, unit * (if (film) 0.075 else 0.06)),
                rotation = rotation,
                color = color,
                speed = from * unit * (if (film) 0.12 else 0.05),
                from = from,
                at = at,
                exitAt = stayAt,
                exitDuration = stayDur,
            )
        }
        val items = ArrayList<HanabiCollage.Item>()
        items += band(HanabiStripStyle.FILM, height * 0.85, 0.06, HanabiCollage.CANDY[0], TITLE_START + 0.4, -1)
        items += band(HanabiStripStyle.LACE, height * 0.13, -0.05, HanabiCollage.CANDY[3], TITLE_START + 0.7, 1)
        items += HanabiCollage.Pop(
            icon = icons.firstOrNull() ?: "Flower",
            x = width * 0.72,
            y = height * 0.22,
            color = HanabiCollage.ICON_INKS[0],
            size = unit * 0.12,
            rotation = 0.16,
            duration = 1.4,
            at = BLOOM_AT + 0.04,
        )
        val shapes = listOf(
            HanabiStickerShape.HEART, HanabiStickerShape.STAR,
            HanabiStickerShape.RIBBON, HanabiStickerShape.SPARKLE,
        )
        for (k in 0 until 4) {
            items += HanabiCollage.Sticker(
                shape = shapes[k],
                x = width / 2 + (if (k == 0 || k == 3) -1 else 1) * min(width * 0.38, unit * 0.62),
                y = height * 0.5 + (if (k < 2) -1 else 1) * unit * 0.1,
                size = unit * 0.08,
                rotation = (if (k % 2 == 0) -1 else 1) * 0.25,
                color = HanabiCollage.CANDY[(k + 3) % HanabiCollage.CANDY.size],
                label = null,
                front = true,
                at = TITLE_START + 0.5 + k * 0.12,
                exitAt = stayAt,
                exitDuration = stayDur,
            )
        }
        for (k in 0 until 6) {
            items += HanabiCollage.Floater(
                shape = shapes[k % shapes.size],
                x = width * (0.12 + ((k * 0.37) % 1.0) * 0.76),
                y = height * 1.08,
                rise = height * 1.3,
                size = unit * (0.05 + (k % 3) * 0.012),
                color = HanabiCollage.CANDY[k % HanabiCollage.CANDY.size],
                sway = unit * 0.03,
                duration = 4.2,
                at = 2.4 + k * 0.9,
            )
        }
        HanabiCollageView(HanabiCollage.Plan(null, items), tex)
    }

    /** 释放片尾卡的 GL 资源（行纹理、拼贴纹理、辉光离屏目标）。 */
    fun release() {
        text?.release()
        collageTextures?.release()
        glow?.release()
        glow = null
    }

    private fun glowOrCreate(): HanabiBloom {
        glow?.let { return it }
        return HanabiBloom().also { glow = it }
    }

    /** elapsed：片尾开始后的秒数。 */
    fun draw(elapsed: Double, batch: HanabiBatch, atlasTexture: Int) {
        val time = max(0.0, elapsed)
        batch.blend(false)
        // 烟花层带自己的辉光（上游 sky.filters = [glow]）：先画进离屏，合成后再画其余层。
        val glowAmount = min(2.0, tuning.glow)
        val glowLayer = if (tuning.glow > 0.0) glowOrCreate() else null
        if (glowLayer != null) {
            glowLayer.ensureSize(width.toInt(), height.toInt())
            val bound = IntArray(1)
            GLES20.glGetIntegerv(GLES20.GL_FRAMEBUFFER_BINDING, bound, 0)
            val targetFbo = bound[0]
            batch.flushNow()
            glowLayer.begin()
            fireworks.draw(time, bursts, launches, batch, HanabiMatrix())
            batch.flushNow()
            val glowTexture = glowLayer.end(0.2, 0.25)
            glowLayer.composite(
                glowTexture,
                strength = 1.1 * glowAmount,
                tint = floatArrayOf(1f, 0.96f, 0.9f),
                frameBuffer = targetFbo,
                opaqueSource = true,
            )
            batch.blend(false)
        } else {
            fireworks.draw(time, bursts, launches, batch, HanabiMatrix())
        }
        // 片尾拼贴：贴纸气球一轮飘完再从头来（上游 `time < 8 ? time : 2.4 + ((time - 2.4) % 5.6)`）。
        val collageTime = if (time < 8.0) time else 2.4 + ((time - 2.4) % 5.6)
        collage?.drawBack(collageTime, batch, HanabiMatrix())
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
        collage?.drawFront(collageTime, batch, HanabiMatrix())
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
