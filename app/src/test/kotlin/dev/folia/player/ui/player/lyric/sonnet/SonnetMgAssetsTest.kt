package dev.folia.player.ui.player.lyric.sonnet

import androidx.compose.ui.graphics.Color
import dev.folia.domain.lyrics.sonnet.SonnetShotKind
import org.junit.Assert.assertNotNull
import org.junit.Test

/** 素材几何构建的冒烟测试：100 个 geo 变体 + HUD/固定几何/粒子/文字固定几何都能建出命令。 */
class SonnetMgAssetsTest {
    private val primary = Color.White
    private val secondary = Color(0xFF7FE7FF)
    private val accent = Color(0xFFFF8FD8)

    @Test
    fun allGeometriesBuild() {
        val seed = 0x9E3779B9L
        for (variant in 0..99) {
            val graphics = when (variant) {
                in 0..23 -> SonnetShotMgBasic.build(variant, 300.0, 540.0, 960.0, seed, primary, secondary)
                in 24..47 -> SonnetShotMgThemed.build(variant, 300.0, 540.0, 960.0, seed, primary, secondary)
                in 48..67 -> SonnetShotMgCelestialMarine.build(variant, 300.0, 540.0, 960.0, seed, primary, secondary)
                else -> SonnetShotMgMusicCraftKinetic.build(variant, 300.0, 540.0, 960.0, seed, primary, secondary)
            }
            assertNotNull("geo variant $variant should build", graphics)
        }
    }

    @Test
    fun backdropsAndDecorBuild() {
        for (seed in listOf(0L, 0x9E3779B9L, 0xFFFFFFFFL, 123456789L)) {
            for (variant in 0..7) {
                SonnetBackgroundMg.build(variant, 540.0, 960.0, seed, primary, secondary)
                SonnetFixedGeo.build(variant, 540.0, seed, primary, secondary)
            }
            for (kind in SonnetShotKind.entries) {
                SonnetBackgroundDecor.build(kind, 540.0, 960.0, seed, primary, secondary, iconCount = 2)
            }
        }
    }

    @Test
    fun textFixedGeoBuildsAllVariants() {
        for (seed in 0..40) {
            for (chorus in listOf(false, true)) {
                SonnetTextFixedGeo.build(seed, chorus, 48.0, 540.0, primary, secondary, accent)
            }
        }
    }

    @Test
    fun plannerBuildsEveryShotKind() {
        for (kind in SonnetShotKind.entries) {
            val plan = SonnetMgPlanner.build(kind, "smoke-song", 0, 0, 540.0, 960.0, primary, secondary, iconCount = 2)
            assertNotNull(plan.bg)
            assertNotNull(plan.decor)
        }
    }
}
