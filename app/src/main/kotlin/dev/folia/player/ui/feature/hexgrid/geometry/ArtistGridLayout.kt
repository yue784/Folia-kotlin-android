package dev.folia.player.ui.feature.hexgrid.geometry

import kotlin.math.max

/**
 * 歌手页的空间布局（对应 sonnet `artist/artistGridLayout.ts`）——**纯 Kotlin**。
 *
 * 歌手页不是「一条螺旋拍平」的卡墙：头像与简介占住原点两侧，
 * 热门歌曲只往上半区（cube.z ≤ −1）铺，专辑只往下半区（cube.z ≥ 1）铺。
 * 因此这里自带坐标生成器与四档卡盒，不复用 `resolveHexGridCoords` 的单螺旋。
 */

/** 歌手页四档卡盒（`resolveArtistGridCardBox`，单位 dp）。 */
data class ArtistGridCardBox(
    val cardWidth: Float,
    val cardHeight: Float,
    val spacingX: Float,
    val spacingY: Float,
    val maxDistance: Float,
    val lodStart: Float,
    val lodEnd: Float,
    val avatarSize: Float,
    val bioWidth: Float,
    val bioHeight: Float,
) {
    /**
     * 布局包络盒：头像/简介比普通卡大，若按普通卡算裁剪半径与可见缓冲，
     * 大卡边缘会被提前裁掉。取三者的最大宽高，宁宽勿窄。
     */
    fun envelope(): GridCardBox = GridCardBox(
        cardWidth = max(cardWidth, max(bioWidth, avatarSize)),
        cardHeight = max(cardHeight, max(bioHeight, avatarSize)),
        spacingX = spacingX,
        spacingY = spacingY,
        maxDistance = maxDistance,
        lodStart = lodStart,
        lodEnd = lodEnd,
    )
}

/** 断点表（`artistGridLayout.ts:168-225`，四档数值逐项对齐）。 */
fun resolveArtistGridCardBox(viewportWidth: Float): ArtistGridCardBox = when {
    viewportWidth < 768f -> ArtistGridCardBox(
        cardWidth = 180f, cardHeight = 280f, spacingX = 205f, spacingY = 270f,
        maxDistance = 420f, lodStart = 280f, lodEnd = 320f,
        avatarSize = 200f, bioWidth = 360f, bioHeight = 200f,
    )
    viewportWidth < 1440f -> ArtistGridCardBox(
        cardWidth = 220f, cardHeight = 330f, spacingX = 250f, spacingY = 320f,
        maxDistance = 500f, lodStart = 340f, lodEnd = 385f,
        avatarSize = 280f, bioWidth = 480f, bioHeight = 260f,
    )
    viewportWidth < 2000f -> ArtistGridCardBox(
        cardWidth = 250f, cardHeight = 375f, spacingX = 285f, spacingY = 365f,
        maxDistance = 580f, lodStart = 400f, lodEnd = 450f,
        avatarSize = 320f, bioWidth = 540f, bioHeight = 280f,
    )
    else -> ArtistGridCardBox(
        cardWidth = 280f, cardHeight = 420f, spacingX = 320f, spacingY = 410f,
        maxDistance = 660f, lodStart = 450f, lodEnd = 510f,
        avatarSize = 360f, bioWidth = 600f, bioHeight = 300f,
    )
}

/**
 * 歌手页坐标（`buildArtistGridCoords`，`:74-161`）：
 *
 * - index 0 = 头像，固定在原点左侧 `-0.95·Sx`；
 * - index 1 = 简介，固定在原点右侧 `0.65·Sx`；
 * - index 2..2+歌曲数−1 = 热门歌曲，取上半区（z ≤ −1）里离原点最近的格；
 * - 之后 = 专辑，取下半区（z ≥ 1）里离原点最近的格。
 *
 * 候选按距原点距离排序，同距按生成顺序（z、x 升序）——与 JS 稳定排序一致。
 */
fun buildArtistGridCoords(
    songCount: Int,
    albumCount: Int,
    spacingX: Float,
    spacingY: Float,
): List<HexGridCoord> {
    val coords = ArrayList<HexGridCoord>(2 + songCount + albumCount)
    coords.add(HexGridCoord(0, CubeCoord(-1, 1, 0), -spacingX * 0.95f, 0f))
    coords.add(HexGridCoord(1, CubeCoord(0, 0, 0), spacingX * 0.65f, 0f))

    coords.addAll(
        halfCandidates(songCount, spacingX, spacingY, fromZ = -10, toZ = -1, startIndex = 2),
    )
    coords.addAll(
        halfCandidates(
            count = albumCount,
            spacingX = spacingX,
            spacingY = spacingY,
            fromZ = 1,
            toZ = max(10, albumCount / 2 + 5),
            startIndex = 2 + songCount,
        ),
    )
    return coords
}

private data class GridCandidate(
    val cube: CubeCoord,
    val baseX: Float,
    val baseY: Float,
    val distanceSq: Float,
    val order: Int,
)

/** 生成 z ∈ [fromZ, toZ]（含两端）的一整片候选，取距离最近的 [count] 个。 */
private fun halfCandidates(
    count: Int,
    spacingX: Float,
    spacingY: Float,
    fromZ: Int,
    toZ: Int,
    startIndex: Int,
): List<HexGridCoord> {
    if (count <= 0) return emptyList()
    val candidates = ArrayList<GridCandidate>((toZ - fromZ + 1) * 41)
    var order = 0
    for (z in fromZ..toZ) {
        for (x in -20..20) {
            val y = -x - z
            val baseX = x * spacingX + (z * spacingX) / 2f
            val baseY = z * spacingY
            candidates.add(
                GridCandidate(
                    cube = CubeCoord(x, y, z),
                    baseX = baseX,
                    baseY = baseY,
                    distanceSq = baseX * baseX + baseY * baseY,
                    order = order++,
                ),
            )
        }
    }
    candidates.sortWith(compareBy({ it.distanceSq }, { it.order }))
    val take = minOf(count, candidates.size)
    return (0 until take).map { i ->
        val c = candidates[i]
        HexGridCoord(startIndex + i, c.cube, c.baseX, c.baseY)
    }
}
