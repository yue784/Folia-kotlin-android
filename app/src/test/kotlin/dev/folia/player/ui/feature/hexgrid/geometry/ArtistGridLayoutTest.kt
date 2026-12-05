package dev.folia.player.ui.feature.hexgrid.geometry

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 歌手页空间布局（`artistGridLayout.ts:74-161` 的移植）单测。 */
class ArtistGridLayoutTest {

    private val spacingX = 205f
    private val spacingY = 270f

    @Test
    fun `节点数 = 头像 + 简介 + 歌曲 + 专辑`() {
        val coords = buildArtistGridCoords(songCount = 10, albumCount = 6, spacingX = spacingX, spacingY = spacingY)
        assertEquals(2 + 10 + 6, coords.size)
        assertEquals(coords.indices.toList(), coords.map { it.index })
    }

    @Test
    fun `头像在原点左侧 简介在右侧`() {
        val coords = buildArtistGridCoords(songCount = 3, albumCount = 2, spacingX = spacingX, spacingY = spacingY)
        assertEquals(-spacingX * 0.95f, coords[0].baseX, 0.01f)
        assertEquals(0f, coords[0].baseY, 0.01f)
        assertEquals(spacingX * 0.65f, coords[1].baseX, 0.01f)
        assertEquals(0f, coords[1].baseY, 0.01f)
        assertEquals(CubeCoord(-1, 1, 0), coords[0].cube)
        assertEquals(CubeCoord(0, 0, 0), coords[1].cube)
    }

    @Test
    fun `热门歌曲只在上半区 专辑只在下半区`() {
        val songs = 10
        val albums = 8
        val coords = buildArtistGridCoords(songs, albums, spacingX, spacingY)
        val songCoords = coords.subList(2, 2 + songs)
        val albumCoords = coords.subList(2 + songs, coords.size)

        assertTrue("歌曲的 cube.z 必须 ≤ -1", songCoords.all { it.cube.z <= -1 })
        assertTrue("歌曲的 baseY 必须 < 0", songCoords.all { it.baseY < 0f })
        assertTrue("专辑的 cube.z 必须 ≥ 1", albumCoords.all { it.cube.z >= 1 })
        assertTrue("专辑的 baseY 必须 > 0", albumCoords.all { it.baseY > 0f })
    }

    @Test
    fun `坐标不重复`() {
        val coords = buildArtistGridCoords(songCount = 20, albumCount = 20, spacingX = spacingX, spacingY = spacingY)
        assertEquals(coords.size, coords.map { it.cube.toKey() }.distinct().size)
    }

    @Test
    fun `歌曲按离原点由近到远排列`() {
        val coords = buildArtistGridCoords(songCount = 12, albumCount = 0, spacingX = spacingX, spacingY = spacingY)
        val distances = coords.drop(2).map { it.baseX * it.baseX + it.baseY * it.baseY }
        assertEquals(distances.sorted(), distances)
    }

    @Test
    fun `零首歌时专辑从 index 2 开始`() {
        val coords = buildArtistGridCoords(songCount = 0, albumCount = 4, spacingX = spacingX, spacingY = spacingY)
        assertEquals(6, coords.size)
        assertEquals(2, coords[2].index)
        assertTrue(coords.drop(2).all { it.cube.z >= 1 })
    }

    @Test
    fun `卡盒按宽度选档 包络盒取最大卡`() {
        val mobile = resolveArtistGridCardBox(390f)
        assertEquals(180f, mobile.cardWidth, 0.01f)
        assertEquals(200f, mobile.avatarSize, 0.01f)

        val desktop = resolveArtistGridCardBox(1100f)
        assertEquals(220f, desktop.cardWidth, 0.01f)

        val envelope = desktop.envelope()
        assertEquals(480f, envelope.cardWidth, 0.01f) // bioWidth 最大
        assertEquals(330f, envelope.cardHeight, 0.01f) // cardHeight 最大
        assertEquals(desktop.spacingX, envelope.spacingX, 0.01f)
    }
}
