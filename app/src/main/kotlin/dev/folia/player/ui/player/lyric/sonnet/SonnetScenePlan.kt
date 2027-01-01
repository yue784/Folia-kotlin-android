package dev.folia.player.ui.player.lyric.sonnet

import androidx.compose.ui.graphics.Color
import dev.folia.domain.lyrics.sonnet.SonnetRandom
import dev.folia.domain.lyrics.sonnet.SonnetShotKind
import kotlin.math.PI
import kotlin.math.min

/** 一个 shot 的 MG 素材计划；对应上游 `buildSonnetShotMg` 的返回值。 */
internal data class SonnetMgPlan(
    val bg: SonnetGraphics,
    val geo: SonnetGraphics?,
    val geoRotation: Double,
    val fixedGeo: List<SonnetGraphics>,
    val decor: SonnetDecorPlan,
)

internal object SonnetMgPlanner {
    private val KEEPS_UPRIGHT = setOf(6, 8, 9, 14, 15, 16, 17, 20, 22, 23)

    /**
     * `sceneSeed = hashSonnetSeed("${programSeed}:sonnet-p${paragraphIndex}")`，
     * `shotSeed = sceneSeed + shotIndex * 97`；与原版逐位一致（无符号 32 位 + 97 步进）。
     */
    fun build(
        kind: SonnetShotKind,
        programSeed: String,
        paragraphIndex: Int,
        shotIndex: Int,
        widthDp: Double,
        heightDp: Double,
        primary: Color,
        secondary: Color,
        iconCount: Int,
    ): SonnetMgPlan {
        val sceneSeed = SonnetRandom.hash("$programSeed:sonnet-p$paragraphIndex")
        val shotSeed = sceneSeed + shotIndex * 97L
        val radius = min(widthDp, heightDp)

        val bg = SonnetBackgroundMg.build(
            variant = SonnetBackgroundMg.resolveVariant(shotSeed),
            width = widthDp,
            height = heightDp,
            seed = shotSeed,
            primary = primary,
            secondary = secondary,
        )

        val usesGeo = kind == SonnetShotKind.TYPE_IMPACT || kind == SonnetShotKind.FRAGMENT_COLLAGE
        var geo: SonnetGraphics? = null
        var geoRotation = 0.0
        var fixedGeo = emptyList<SonnetGraphics>()
        if (usesGeo) {
            val variant = SonnetMgSupport.geoVariant(shotSeed)
            geo = when (variant) {
                in 0..23 -> SonnetShotMgBasic.build(
                    variant, radius, widthDp, heightDp, shotSeed, primary, secondary,
                )
                in 24..47 -> SonnetShotMgThemed.build(
                    variant, radius, widthDp, heightDp, shotSeed, primary, secondary,
                )
                in 48..67 -> SonnetShotMgCelestialMarine.build(
                    variant, radius, widthDp, heightDp, shotSeed, primary, secondary,
                )
                in 68..99 -> SonnetShotMgMusicCraftKinetic.build(
                    variant, radius, widthDp, heightDp, shotSeed, primary, secondary,
                )
                else -> null
            }
            // 上游：保持直立的变体不随便旋转；variant 8 按 90° 的整数倍转。
            geoRotation = when {
                variant !in KEEPS_UPRIGHT && variant < 24 ->
                    ((shotSeed * 13L) % 360L).toDouble() * PI / 180.0
                variant == 8 ->
                    SonnetMgSupport.hudRotationQuarterTurns(shotSeed) * (PI / 2)
                else -> 0.0
            }
            fixedGeo = SonnetFixedGeo.build(
                variant = SonnetFixedGeo.resolveVariant(shotSeed),
                radius = radius,
                seed = shotSeed,
                primary = primary,
                secondary = secondary,
            )
        }

        val decor = SonnetBackgroundDecor.build(
            kind = kind,
            width = widthDp,
            height = heightDp,
            seed = shotSeed,
            primary = primary,
            secondary = secondary,
            iconCount = iconCount,
        )
        return SonnetMgPlan(bg, geo, geoRotation, fixedGeo, decor)
    }
}
