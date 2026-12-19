package dev.folia.domain.lyrics.sonnet

import dev.folia.domain.lyrics.hanabi.HanabiRandom
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * 商籁的排版与镜头求值，逐条移植自上游 `sonnetTypographyLayout.ts` /
 * `sonnetShotFlowLayouts.ts` / `sonnetPosterBlocksLayout.ts`。
 *
 * 与上一版 M1 的区别：使用**真实文字宽度**跑上游的流式排版（editorial 五种、
 * type-impact/mask-reveal 的十字栈、fragment-collage 的极坐标环、tracking-ribbon、
 * quiet-tableau、poster-blocks），并带 [1, .92, .84, .76, .68, .6, .52] 的全局收放阶梯、
 * 0.48w / 0.46h 安全区、角色倍率、竖排、装饰字副本与入场方向。
 *
 * 坐标相对画面中心；渲染层再加 width/2、height/2。
 */
object SonnetLayout {

    private const val MIN_FONT_DP = 24.0
    private const val MAX_FONT_DP = 112.0

    /** 上游全局收放阶梯。 */
    // 末几档给多字词（jieba/ICU 词粒度）留出收放余量：逐字时长词只有 1 字，词粒度下
// hero 可能一次占 2~3 字宽，横屏或 TYPE_IMPACT（5.5 倍字号）需要更小的一档才能留在安全区内。
    private val FIT_LADDER = doubleArrayOf(
        1.0, 0.92, 0.84, 0.76, 0.68, 0.6, 0.52, 0.44, 0.36, 0.28, 0.24, 0.20, 0.16, 0.12, 0.08,
    )

    /** 当前全局收放系数；间距也要一起缩，否则横屏时「盒子小了、缝还在」仍会出界。 */
    private var fitScale = 1.0

    /** 内部排版盒（可变：全局收放会同时改 fontScale 与量好的宽高）。 */
    private class Box(
        val segment: SonnetSegment,
        var role: SonnetRole,
        var fontScale: Double,
        var width: Double = 0.0,
        var height: Double = 0.0,
        var vertical: Boolean = false,
        var rotation: Double = 0.0,
    ) {
        var x: Double = 0.0
        var y: Double = 0.0
        var enterX: Double = 0.0
        var enterY: Double = 0.0
        /** 海报竖排的尺寸与字号（上游 posterVertical* 字段）。 */
        var verticalWidth: Double = 0.0
        var verticalHeight: Double = 0.0
        var verticalFontScale: Double = 0.0
        /** 上游 placement 的布局相位（按 segment 中点归一化），引导线等用。 */
        var timingPhase: Double = 0.5
        /** 上游 layoutDirection：只有 poster-blocks 的竖排列是 "vertical"。 */
        var layoutDirection: String = "horizontal"
        /** 上游 segmentIndex：段在 shot 内的顺序（文字固定几何的 seed 用）。 */
        var segmentIndex: Int = 0
        val isHero: Boolean get() = role == SonnetRole.HERO
        val isSemiHero: Boolean get() = role == SonnetRole.SEMI_HERO
    }

    /**
     * @param measureText 给定「文本 + 字号(dp)」，返回文字宽度(dp)。
     *        纯 Kotlin 层给一个粗略估算；Compose 层传 Paint.measureText 的真实值。
     */
    fun placements(
        shot: SonnetShot,
        lines: List<SonnetLine>,
        widthDp: Double,
        heightDp: Double,
        tuning: SonnetTuning,
        measureText: (String, Double) -> Double = ::estimateTextWidth,
    ): List<SonnetPlacement> {
        val segments = shot.lineIndices
            .flatMap { lines.getOrNull(it)?.segments.orEmpty() }
            .filter { it.text.isNotBlank() }
        if (segments.isEmpty()) return emptyList()

        val wordLike = segments.mapIndexedNotNull { index, segment ->
            if (segment.wordLike) index else null
        }
        if (wordLike.isEmpty()) return emptyList()

        val heroScale = when (shot.kind) {
            SonnetShotKind.TYPE_IMPACT -> 1.55
            SonnetShotKind.QUIET_TABLEAU -> 0.82
            else -> 1.0
        }
        // 上游：width / max(7, wordCount * 2.15) * heroScale * fontScale，clamp 24..112。
        // wordCount 是「语义段（词）」数量，不是字数。
        var base = (widthDp / max(7.0, wordLike.size * 2.15) * heroScale * tuning.fontSizeScale)
            .coerceIn(MIN_FONT_DP, MAX_FONT_DP)
        // 手机横屏只有 ~393dp 高：纯按宽度算会把字放到 100dp 以上，挤爆竖向。
        // 这是本端为横屏补的高度上限；竖屏不触发（852*0.20 = 170 > 112）。
        base = min(base, max(MIN_FONT_DP, heightDp * 0.20))

        // 上游每**行**各选一个 hero（以及半英雄），主词因此会在同一镜头里出现多个
        // 巨大的词（原版视频里「有」「轻」同时巨大就是两条 line 各自的 hero）。
        val lineSegments = shot.lineIndices.mapNotNull { lines.getOrNull(it)?.segments }
            .map { lineSegs -> lineSegs.filter { it.text.isNotBlank() } }
        val heroIndices = HashSet<Int>()
        val semiIndices = HashSet<Int>()
        var lineOffset = 0
        lineSegments.forEach { lineSegs ->
            if (lineSegs.isNotEmpty()) {
                val localHero = findHeroIndex(lineSegs)
                heroIndices += lineOffset + localHero
                val localWordLike = lineSegs.mapIndexedNotNull { index, seg -> if (seg.wordLike) index else null }
                semiHeroIndices(lineSegs, localHero, localWordLike).forEach {
                    semiIndices += lineOffset + it
                }
            }
            lineOffset += lineSegs.size
        }
        val heroIndex = wordLike.maxByOrNull { score(segments[it]) } ?: wordLike.first()

        // 上游 `timingPhase`：按 segment 中点相对最早/最晚中点归一化。
        val midpoints = segments.map { (it.start + it.end) / 2 }
        val timelineStart = midpoints.minOrNull() ?: 0.0
        val timelineEnd = midpoints.maxOrNull() ?: 0.0
        val timelineDuration = timelineEnd - timelineStart
        val phases = midpoints.mapIndexed { index, midpoint ->
            if (timelineDuration > 0.001) {
                (midpoint - timelineStart) / timelineDuration
            } else {
                index / max(1, segments.size - 1).toDouble()
            }
        }
        val layoutVariantSeed = segments.sumOf { seg ->
            val trimmed = seg.text.trim().length
            (if (trimmed > 0) trimmed else 1).toDouble()
        }.toInt() + segments.size
        var editorialVariant = Math.floorMod(layoutVariantSeed, 5)
        val ribbonVariant = Math.floorMod(layoutVariantSeed, 3)
        val tableauVariant = Math.floorMod(layoutVariantSeed, 4)
        val collageVariant = Math.floorMod(layoutVariantSeed, 3)
        val posterLayoutSeed = SonnetRandom.hash(segments.joinToString("\u241F") { it.text })
        val posterDirection = (posterLayoutSeed % 2L).toInt()
        var secondaryHeroIndex = -1
        if (editorialVariant == 3 && segments.size > 2) {
            var bestScore = Double.NEGATIVE_INFINITY
            segments.forEachIndexed { index, segment ->
                if (index == heroIndex || !segment.wordLike || visibleLength(segment) == 0) return@forEachIndexed
                val distanceBonus = if (abs(index - heroIndex) > 1) 50.0 else 0.0
                val s = score(segment) + distanceBonus
                if (s > bestScore) {
                    bestScore = s
                    secondaryHeroIndex = index
                }
            }
            if (secondaryHeroIndex == -1) editorialVariant = 0
        } else if (editorialVariant == 3) {
            editorialVariant = 0
        } else if (editorialVariant == 4 && segments.size < 2) {
            editorialVariant = 2
        }

        val boxes = segments.mapIndexed { index, segment ->
            val isHero = index in heroIndices ||
                (index == secondaryHeroIndex && shot.kind == SonnetShotKind.EDITORIAL_COLUMN && editorialVariant == 3)
            val isSemi = index in semiIndices && !isHero
            var heroFontScale: Double
            var supportFontScale: Double
            var vertical = false
            var rotation = 0.0
            when (shot.kind) {
                SonnetShotKind.EDITORIAL_COLUMN -> when (editorialVariant) {
                    3 -> {
                        heroFontScale = 3.8
                        supportFontScale = 1.3
                    }
                    4 -> {
                        heroFontScale = 4.2
                        supportFontScale = 1.25
                        vertical = isHero || isSemi
                    }
                    else -> {
                        heroFontScale = if (editorialVariant == 2) 3.2 else 4.0
                        supportFontScale = 1.2
                        vertical = (isHero || isSemi) && editorialVariant != 2
                    }
                }
                SonnetShotKind.TYPE_IMPACT -> {
                    heroFontScale = 5.5
                    supportFontScale = 1.5
                }
                SonnetShotKind.FRAGMENT_COLLAGE -> {
                    heroFontScale = 3.2
                    supportFontScale = 1.35
                    vertical = isSemi || index % 4 == 0
                }
                SonnetShotKind.TRACKING_RIBBON -> {
                    heroFontScale = 3.5
                    supportFontScale = 1.5
                }
                SonnetShotKind.MASK_REVEAL -> {
                    heroFontScale = 4.5
                    supportFontScale = 1.6
                    vertical = isHero || isSemi
                }
                SonnetShotKind.POSTER_BLOCKS -> {
                    heroFontScale = 4.4
                    supportFontScale = 1.15
                }
                SonnetShotKind.QUIET_TABLEAU -> {
                    heroFontScale = 3.0
                    supportFontScale = 1.15
                    vertical = (isHero || isSemi) && (tableauVariant == 0 || tableauVariant == 1)
                }
            }
            val fontScale = when {
                isHero -> heroFontScale
                isSemi -> max(supportFontScale * 1.35, heroFontScale * 0.72)
                else -> supportFontScale
            }
            val role = when {
                isHero -> SonnetRole.HERO
                isSemi -> SonnetRole.SEMI_HERO
                else -> SonnetRole.SUPPORT
            }
            if (vertical && !containsCjk(segment.text)) {
                vertical = false
                rotation += PI / 2
            }
            Box(segment, role, fontScale, vertical = vertical, rotation = rotation).also { box ->
                measureBox(box, base, widthDp, heightDp, measureText)
            }
        }

        boxes.forEachIndexed { index, box ->
            box.timingPhase = phases.getOrElse(index) { 0.5 }
            box.segmentIndex = index
        }

        val flowGap = (base * 0.35).coerceIn(16.0, 40.0)
        val stackGap = max(24.0, flowGap * 1.35)
        val safeHalfW = widthDp * 0.48
        val safeHalfH = heightDp * 0.46

        when (shot.kind) {
            SonnetShotKind.QUIET_TABLEAU -> layoutQuietTableau(boxes, heroIndex, flowGap, stackGap, tableauVariant, heightDp, widthDp)
            SonnetShotKind.TRACKING_RIBBON -> layoutTrackingRibbon(boxes, heroIndex, flowGap, ribbonVariant, widthDp, heightDp)
            SonnetShotKind.EDITORIAL_COLUMN -> layoutEditorialColumn(
                boxes, heroIndex, secondaryHeroIndex, editorialVariant, widthDp, heightDp, flowGap, stackGap,
            )
            SonnetShotKind.FRAGMENT_COLLAGE -> layoutFragmentCollage(boxes, heroIndex, flowGap, stackGap, collageVariant, widthDp, heightDp)
            SonnetShotKind.POSTER_BLOCKS -> layoutPosterBlocks(boxes, widthDp, heightDp, base, flowGap, posterLayoutSeed, measureText)
            // type-impact / mask-reveal 共用十字栈。
            else -> layoutCrossStack(boxes, heroIndex, flowGap, stackGap, widthDp, heightDp)
        }

        // 上游在布局后把 hero 的入场位移改成「从下方 15% 高度升上来」。
        boxes.getOrNull(heroIndex)?.let { heroBox ->
            heroBox.enterX = 0.0
            heroBox.enterY = heightDp * 0.15
        }
        // 装饰字副本（上游在布局完成后追加）：巨大空心 hero、末段小副本。
        // quiet-tableau / poster-blocks 不生成巨大空心副本。
        val decorations = ArrayList<Box>(4)
        val allHeroes = if (shot.kind == SonnetShotKind.QUIET_TABLEAU || shot.kind == SonnetShotKind.POSTER_BLOCKS) {
            emptyList()
        } else {
            boxes.filter { it.isHero }
        }
        allHeroes.forEachIndexed { idx, heroBox ->
            val ghost = Box(
                segment = heroBox.segment,
                role = SonnetRole.DECORATION,
                fontScale = max(2.8, min(heroBox.fontScale * 3.5, 5.5)),
                vertical = false,
                rotation = -0.15 + if (idx % 2 == 0) 0.0 else 0.05,
            ).also { box ->
                box.timingPhase = heroBox.timingPhase
                box.layoutDirection = heroBox.layoutDirection
                box.segmentIndex = heroBox.segmentIndex
                measureBox(box, base, widthDp, heightDp, measureText)
                box.x = heroBox.x - widthDp * (0.10 - idx * 0.03)
                box.y = heroBox.y - heightDp * (0.05 - idx * 0.02)
                box.enterX = -widthDp * 0.05
                box.enterY = -heightDp * 0.05
            }
            decorations += ghost
        }
        val heroForGhost = allHeroes.firstOrNull()
        if (heroForGhost != null && boxes.size > 1) {
            val source = if (boxes.last().isHero) boxes.first() else boxes.last()
            val second = Box(
                segment = source.segment,
                role = SonnetRole.DECORATION,
                fontScale = max(1.8, min(heroForGhost.fontScale * 2.2, 3.5)),
                vertical = false,
                rotation = 0.08,
            ).also { box ->
                box.timingPhase = source.timingPhase
                box.layoutDirection = source.layoutDirection
                box.segmentIndex = source.segmentIndex
                measureBox(box, base, widthDp, heightDp, measureText)
                box.x = heroForGhost.x + widthDp * 0.25
                box.y = heroForGhost.y + heightDp * 0.15
                box.enterX = widthDp * 0.05
                box.enterY = heightDp * 0.05
            }
            decorations += second
        }

        // 逐字落点：上游 `buildSonnetGlyphLayout`（字素 advance、旋转后的局部坐标、
        // 奇偶入场偏移与入场旋转、settle 时间）。同时补上 support 的法线偏移与装饰字深度。
        val shotDuration = max(0.001, shot.end - shot.start)
        val motionDuration = min(
            min(1.8, max(0.65, shotDuration * 0.42)),
            shotDuration * 0.72,
        )
        // 上游把 decorations unshift 到最前：巨大空心字在实体字之后（先画）。
        return (boxes + decorations).mapIndexed { index, box ->
            val font = base * box.fontScale
            val emphasis = box.role == SonnetRole.HERO || box.role == SonnetRole.SEMI_HERO
            var zDepth = 0.0
            if (box.role == SonnetRole.DECORATION) {
                val hash = HanabiRandom.hashSeed("${box.segment.text}:${box.segment.start}:$index:depth")
                val rand = (hash.toLong() and 0xFFFFFFFFL) / 4294967296.0
                zDepth = if (rand > 0.5) 0.5 + rand * 0.8 else -0.5 - rand * 0.8
            }
            if (box.role == SonnetRole.SUPPORT) {
                // 上游 support 沿排版法线做最多 ±0.3em 的确定性偏移。
                val hash = HanabiRandom.hashSeed("${box.segment.text}:${box.segment.start}:$index:normal-offset")
                val rand = (hash.toLong() and 0xFFFFFFFFL) / 4294967296.0
                val distance = (rand * 2 - 1) * font * 0.3
                val normalAngle = box.rotation + if (box.vertical) 0.0 else PI / 2
                box.x += cos(normalAngle) * distance
                box.y += sin(normalAngle) * distance
            }
            val glyphs = buildGlyphs(
                box = box,
                font = font,
                measureText = measureText,
                motionDuration = motionDuration,
                zDepth = zDepth,
                emphasis = emphasis,
            )
            SonnetPlacement(
                segment = box.segment,
                role = box.role,
                centerX = box.x,
                centerY = box.y,
                fontDp = font,
                rotation = box.rotation,
                vertical = box.vertical,
                enterX = box.enterX,
                enterY = box.enterY,
                glyphs = glyphs,
                timingPhase = box.timingPhase,
                layoutDirection = box.layoutDirection,
                segmentIndex = box.segmentIndex,
            )
        }.sortedBy { placement ->
            if (placement.role == SonnetRole.DECORATION) 0 else 1
        }
    }

    /** 上游 `buildSonnetGlyphLayout` 的逐字部分。 */
    private fun buildGlyphs(
        box: Box,
        font: Double,
        measureText: (String, Double) -> Double,
        motionDuration: Double,
        zDepth: Double,
        emphasis: Boolean,
    ): List<SonnetGlyphPlacement> {
        val graphemes = box.segment.glyphs
        if (graphemes.isEmpty()) return emptyList()
        val advances = graphemes.map { glyph ->
            if (box.vertical) font * 0.9 else max(font * 0.2, measureText(glyph.char, font))
        }
        val totalAdvance = advances.sum()
        var cursor = -totalAdvance / 2
        val cosine = cos(box.rotation)
        val sine = sin(box.rotation)
        return graphemes.mapIndexed { index, glyph ->
            val advance = advances[index]
            val localX = if (box.vertical) 0.0 else cursor + advance / 2
            val localY = if (box.vertical) cursor + advance / 2 else 0.0
            cursor += advance
            val stagger = if (index % 2 == 0) -1.0 else 1.0
            val start = glyph.start
            SonnetGlyphPlacement(
                char = glyph.char,
                baseX = box.x + localX * cosine - localY * sine,
                baseY = box.y + localX * sine + localY * cosine,
                enterX = box.enterX + if (box.vertical) stagger * font * 0.28 else 0.0,
                enterY = box.enterY + if (box.vertical) 0.0 else stagger * font * 0.24,
                entryRotation = stagger * if (emphasis) 0.055 else 0.035,
                startTime = start,
                settleTime = max(start, start + motionDuration),
                zDepth = zDepth,
            )
        }
    }

    /** 时间所在镜头下标；段落内没有镜头时返回 0。 */
    fun shotIndexAt(shotList: List<SonnetShot>, time: Double): Int {
        if (shotList.isEmpty()) return 0
        var result = 0
        for (i in shotList.indices) {
            if (shotList[i].start <= time) result = i
        }
        return result
    }

    // ─── 流式布局 ────────────────────────────────────────────────

    private fun placeWithGlobalFit(
        boxes: List<Box>,
        width: Double,
        height: Double,
        place: () -> Unit,
    ) {
        val safeHalfW = width * 0.48
        val safeHalfH = height * 0.46
        val snapshot = boxes.map { Triple(it.fontScale, it.width, it.height) }
        for (scale in FIT_LADDER) {
            boxes.forEachIndexed { index, box ->
                box.fontScale = snapshot[index].first * scale
                box.width = snapshot[index].second * scale
                box.height = snapshot[index].third * scale
            }
            fitScale = scale
            place()
            val fits = boxes.all { box ->
                abs(box.x) + box.width / 2 <= safeHalfW + 0.5 &&
                    abs(box.y) + box.height / 2 <= safeHalfH + 0.5
            }
            if (fits) return
        }
    }

    private fun layoutQuietTableau(
        boxes: List<Box>,
        heroIndex: Int,
        flowGap: Double,
        stackGap: Double,
        variant: Int,
        height: Double,
        width: Double,
    ) {
        val hero = boxes[heroIndex]
        val horizontalCard = variant == 2 || variant == 3
        val safeHalfH = height * 0.46
        placeWithGlobalFit(boxes, width, height) {
            hero.x = 0.0
            hero.y = if (horizontalCard) 0.0 else -height * 0.10
            val stagger = if (variant == 3) 70.0 else 0.0
            val columnStep = boxes.maxOf { it.width } + (stackGap * fitScale) + stagger
            fun xFor(box: Box, index: Int): Double = when (variant) {
                1 -> hero.x - hero.width / 2 + box.width / 2
                3 -> hero.x + (if (index % 2 == 0) 1 else -1) * 35.0
                else -> hero.x
            }
            var column = 0
            var currentY = hero.y - hero.height / 2 - (stackGap * fitScale)
            for (i in heroIndex - 1 downTo 0) {
                val box = boxes[i]
                if (currentY - box.height < -safeHalfH) {
                    column += 1
                    currentY = safeHalfH
                }
                box.x = xFor(box, i) + column * columnStep
                box.y = currentY - box.height / 2
                currentY -= box.height + (stackGap * fitScale)
                when (variant) {
                    1 -> box.enterX = 20.0
                    3 -> box.enterX = if (box.x > hero.x) 30.0 else -30.0
                    else -> box.enterY = 20.0
                }
            }
            column = 0
            currentY = hero.y + hero.height / 2 + (stackGap * fitScale)
            for (i in heroIndex + 1 until boxes.size) {
                val box = boxes[i]
                if (currentY + box.height > safeHalfH) {
                    column += 1
                    currentY = -safeHalfH
                }
                box.x = xFor(box, i) - column * columnStep
                box.y = currentY + box.height / 2
                currentY += box.height + (stackGap * fitScale)
                when (variant) {
                    1 -> box.enterX = -20.0
                    3 -> box.enterX = if (box.x > hero.x) 30.0 else -30.0
                    else -> box.enterY = -20.0
                }
            }
        }
    }

    private fun layoutTrackingRibbon(
        boxes: List<Box>,
        heroIndex: Int,
        flowGap: Double,
        variant: Int,
        width: Double,
        height: Double,
    ) {
        val hero = boxes[heroIndex]
        placeWithGlobalFit(boxes, width, height) {
            hero.x = 0.0
            hero.y = 0.0
            fun alignY(box: Box, index: Int): Double = when (variant) {
                1 -> hero.y + hero.height / 2 - box.height / 2
                2 -> hero.y - hero.height / 2 + box.height / 2
                else -> hero.y + (if (index % 2 == 0) 10.0 else -10.0)
            }
            val enter = if (variant == 2) 20.0 else 30.0
            var currentX = hero.x - hero.width / 2 - (flowGap * fitScale)
            for (i in heroIndex - 1 downTo 0) {
                val box = boxes[i]
                box.x = currentX - box.width / 2
                box.y = alignY(box, i)
                currentX -= box.width + (flowGap * fitScale)
                box.enterX = enter
            }
            currentX = hero.x + hero.width / 2 + (flowGap * fitScale)
            for (i in heroIndex + 1 until boxes.size) {
                val box = boxes[i]
                box.x = currentX + box.width / 2
                box.y = alignY(box, i)
                currentX += box.width + (flowGap * fitScale)
                box.enterX = -enter
            }
        }
    }

    private fun layoutEditorialColumn(
        boxes: List<Box>,
        heroIndex: Int,
        secondaryHeroIndex: Int,
        variant: Int,
        width: Double,
        height: Double,
        flowGap: Double,
        stackGap: Double,
    ) {
        val hero = boxes[heroIndex]
        when (variant) {
            0 -> placeWithGlobalFit(boxes, width, height) {
                hero.x = -width * 0.15
                hero.y = 0.0
                var currentY = hero.y - hero.height / 2 + (stackGap * fitScale) * 0.5
                for (i in 0 until heroIndex) {
                    val box = boxes[i]
                    box.x = hero.x + hero.width / 2 + (flowGap * fitScale) + box.width / 2
                    box.y = currentY + box.height / 2
                    currentY += box.height + (stackGap * fitScale)
                    box.enterX = -20.0
                }
                currentY = hero.y - hero.height / 2 + (stackGap * fitScale) * 0.5
                for (i in heroIndex + 1 until boxes.size) {
                    val box = boxes[i]
                    box.x = hero.x - hero.width / 2 - (flowGap * fitScale) - box.width / 2
                    box.y = currentY + box.height / 2
                    currentY += box.height + (stackGap * fitScale)
                    box.enterX = 20.0
                }
            }
            1 -> placeWithGlobalFit(boxes, width, height) {
                val rightEdge = width * 0.28
                val safeHalfH = height * 0.46
                val railStep = boxes.maxOf { it.width } + (stackGap * fitScale)
                val totalHeight = boxes.sumOf { it.height } + (stackGap * fitScale) * (boxes.size - 1)
                val fitsSingleRail = boxes.sumOf { it.height } * 0.52 + (stackGap * fitScale) * (boxes.size - 1) <= safeHalfH * 2
                if (fitsSingleRail) {
                    var currentY = -totalHeight / 2
                    boxes.forEach { box ->
                        box.x = rightEdge - box.width / 2
                        box.y = currentY + box.height / 2
                        currentY += box.height + (stackGap * fitScale)
                        box.enterX = 20.0
                    }
                    return@placeWithGlobalFit
                }
                var rail = 0
                var currentY = -safeHalfH
                boxes.forEach { box ->
                    if (currentY + box.height > safeHalfH) {
                        rail += 1
                        currentY = -safeHalfH
                    }
                    box.x = (rightEdge - rail * railStep) - box.width / 2
                    box.y = currentY + box.height / 2
                    currentY += box.height + (stackGap * fitScale)
                    box.enterX = 20.0
                }
            }
            2 -> placeWithGlobalFit(boxes, width, height) {
                hero.x = 0.0
                hero.y = -height * 0.25
                val before = boxes.subList(0, heroIndex)
                val after = boxes.subList(heroIndex + 1, boxes.size)
                if (before.isNotEmpty()) {
                    val kickerHeight = before.maxOf { it.height }
                    val kickerWidth = before.sumOf { it.width } + (flowGap * fitScale) * (before.size - 1)
                    val kickerY = hero.y - hero.height / 2 - (stackGap * fitScale) - kickerHeight / 2
                    var currentX = hero.x - kickerWidth / 2
                    before.forEach { box ->
                        box.x = currentX + box.width / 2
                        box.y = kickerY
                        currentX += box.width + (flowGap * fitScale)
                        box.enterY = -20.0
                    }
                }
                val leftAnchor = hero.x - hero.width * 0.25 - (flowGap * fitScale)
                val rightAnchor = hero.x + hero.width * 0.25 + (flowGap * fitScale)
                var currentY = hero.y + hero.height / 2 + (stackGap * fitScale)
                var pair = 0
                while (pair < after.size) {
                    val left = after[pair]
                    val right = after.getOrNull(pair + 1)
                    val rowHeight = max(left.height, right?.height ?: 0.0)
                    left.x = leftAnchor - left.width / 2
                    left.y = currentY + left.height / 2
                    left.enterX = -20.0
                    if (right != null) {
                        right.x = rightAnchor + right.width / 2
                        right.y = currentY + right.height / 2
                        right.enterX = 20.0
                    }
                    currentY += rowHeight + (stackGap * fitScale)
                    pair += 2
                }
            }
            3 -> placeWithGlobalFit(boxes, width, height) {
                hero.x = 0.0
                hero.y = 0.0
                val firstHero = min(heroIndex, secondaryHeroIndex)
                val line1 = boxes.subList(0, firstHero + 1)
                val line2 = boxes.subList(firstHero + 1, boxes.size)
                val line1Height = line1.maxOfOrNull { it.height } ?: 0.0
                val line2Height = line2.maxOfOrNull { it.height } ?: 0.0
                val totalHeight = line1Height + (stackGap * fitScale) + line2Height
                val line1Y = hero.y - totalHeight / 2 + line1Height / 2
                val line2Y = line1Y + line1Height / 2 + (stackGap * fitScale) + line2Height / 2
                fun layLine(line: List<Box>, lineY: Double, enterX: Double): Double {
                    val lineWidth = line.sumOf { it.width } + (flowGap * fitScale) * (line.size - 1)
                    var currentX = -lineWidth / 2
                    line.forEach { box ->
                        box.x = currentX + box.width / 2
                        box.y = lineY
                        currentX += box.width + (flowGap * fitScale)
                        box.enterX = enterX
                    }
                    return lineWidth
                }
                val line1Width = layLine(line1, line1Y, 30.0)
                val line2Width = layLine(line2, line2Y, -30.0)
                val offsetAmount = max(line1Width, line2Width) * 0.12
                line1.forEach { it.x -= offsetAmount }
                line2.forEach { it.x += offsetAmount }
            }
            4 -> placeWithGlobalFit(boxes, width, height) {
                val heroOnRight = heroIndex == boxes.size - 1
                val blockLeft = -width * 0.40
                val blockRight = width * 0.40
                var currentY = -height * 0.34
                fun flowWords(indices: List<Int>, regionFor: (Double) -> Pair<Double, Double>) {
                    var (left, right) = regionFor(currentY)
                    var currentX = left
                    var rowHeight = 0.0
                    indices.forEach { index ->
                        val box = boxes[index]
                        if (currentX > left && currentX + box.width > right) {
                            currentY += rowHeight + (stackGap * fitScale)
                            val next = regionFor(currentY)
                            left = next.first
                            right = next.second
                            currentX = left
                            rowHeight = 0.0
                        }
                        box.x = currentX + box.width / 2
                        box.y = currentY + box.height / 2
                        box.enterX = if (heroOnRight) -25.0 else 25.0
                        currentX += box.width + (flowGap * fitScale)
                        rowHeight = max(rowHeight, box.height)
                    }
                    if (indices.isNotEmpty()) currentY += rowHeight
                }
                flowWords((0 until heroIndex).toList()) { blockLeft to blockRight }
                currentY += (stackGap * fitScale)
                val pillarLeft = if (heroOnRight) blockRight - hero.width else blockLeft
                hero.x = pillarLeft + hero.width / 2
                hero.y = currentY + hero.height / 2
                val pillarBottom = currentY + hero.height + (stackGap * fitScale)
                val besideLeft = if (heroOnRight) blockLeft else pillarLeft + hero.width + (flowGap * fitScale)
                val besideRight = if (heroOnRight) pillarLeft - (flowGap * fitScale) else blockRight
                val afterIndices = (heroIndex + 1 until boxes.size).toList()
                flowWords(afterIndices) { rowTop ->
                    if (rowTop < pillarBottom - 0.5) besideLeft to besideRight else blockLeft to blockRight
                }
            }
        }
    }

    private fun layoutFragmentCollage(
        boxes: List<Box>,
        heroIndex: Int,
        flowGap: Double,
        stackGap: Double,
        variant: Int,
        width: Double,
        height: Double,
    ) {
        val hero = boxes[heroIndex]
        // 先把旋转过的非 CJK 块压回横向，再量包围盒（上游注释）。
        boxes.forEachIndexed { index, box ->
            if (index != heroIndex && (abs(Math.round(box.rotation / (PI / 2))) % 2L) == 1L) {
                val oldW = box.width
                box.width = box.height
                box.height = oldW
            }
            if (index != heroIndex) box.rotation = 0.0
        }
        placeWithGlobalFit(boxes, width, height) {
            hero.x = 0.0
            hero.y = 0.0
            val baseRadius = hypot(hero.width, hero.height) / 2 + (stackGap * fitScale)
            val count = max(1, boxes.size - 1)
            val squash = 0.65
            data class Rect(val left: Double, val right: Double, val top: Double, val bottom: Double)
            fun separation(a: Rect, b: Rect): Double = max(
                max(a.left - b.right, b.left - a.right),
                max(a.top - b.bottom, b.top - a.bottom),
            )
            val placed = ArrayList<Rect>(boxes.size)
            placed += Rect(
                hero.x - hero.width / 2, hero.x + hero.width / 2,
                hero.y - hero.height / 2, hero.y + hero.height / 2,
            )
            var angle = PI / 4
            var supportIndex = 0
            for (i in boxes.indices) {
                if (i == heroIndex) continue
                val box = boxes[i]
                var radius = baseRadius
                radius += when (variant) {
                    1 -> (35 + (supportIndex.toDouble() / count) * 150)
                    2 -> if (supportIndex % 2 == 1) 140.0 else 50.0
                    else -> (45 + ((supportIndex * 23) % 90)).toDouble()
                }
                supportIndex += 1
                var candidate = angle
                var resolvedRadius = radius
                var placedClear = false
                var rect = Rect(0.0, 0.0, 0.0, 0.0)
                for (ring in 0 until 14) {
                    if (placedClear) break
                    for (attempt in 0 until 400) {
                        rect = Rect(
                            cos(candidate) * resolvedRadius - box.width / 2,
                            cos(candidate) * resolvedRadius + box.width / 2,
                            sin(candidate) * resolvedRadius * squash - box.height / 2,
                            sin(candidate) * resolvedRadius * squash + box.height / 2,
                        )
                        if (placed.all { separation(it, rect) >= (flowGap * fitScale) }) {
                            placedClear = true
                            break
                        }
                        candidate += 0.07
                    }
                    if (!placedClear) resolvedRadius += 36 + ring * 12
                }
                angle = candidate + 0.02
                placed += rect
                box.x = hero.x + cos(candidate) * resolvedRadius
                box.y = hero.y + sin(candidate) * resolvedRadius * squash
                box.enterX = cos(candidate) * -60
                box.enterY = sin(candidate) * -60
            }
        }
    }

    private fun layoutCrossStack(
        boxes: List<Box>,
        heroIndex: Int,
        flowGap: Double,
        stackGap: Double,
        width: Double,
        height: Double,
    ) {
        val hero = boxes[heroIndex]
        val beforeCount = heroIndex
        val topCount = beforeCount / 2
        val afterCount = boxes.size - 1 - heroIndex
        val rightCount = (afterCount + 1) / 2
        placeWithGlobalFit(boxes, width, height) {
            hero.x = 0.0
            hero.y = 0.0
            var currentX = hero.x - hero.width / 2 - (stackGap * fitScale)
            for (i in heroIndex - 1 downTo topCount) {
                val box = boxes[i]
                box.x = currentX - box.width / 2
                box.y = hero.y + if (i % 2 == 0) 10.0 else -10.0
                currentX -= box.width + (flowGap * fitScale)
                box.enterX = -30.0
            }
            var currentY = hero.y - hero.height / 2 - (stackGap * fitScale)
            for (i in topCount - 1 downTo 0) {
                val box = boxes[i]
                box.x = hero.x + if (i % 2 == 0) 15.0 else -15.0
                box.y = currentY - box.height / 2
                currentY -= box.height + (stackGap * fitScale)
                box.enterY = -30.0
            }
            currentX = hero.x + hero.width / 2 + (stackGap * fitScale)
            for (i in heroIndex + 1..heroIndex + rightCount) {
                val box = boxes.getOrNull(i) ?: continue
                box.x = currentX + box.width / 2
                box.y = hero.y + if (i % 2 == 0) 10.0 else -10.0
                currentX += box.width + (flowGap * fitScale)
                box.enterX = 30.0
            }
            currentY = hero.y + hero.height / 2 + (stackGap * fitScale)
            for (i in heroIndex + rightCount + 1 until boxes.size) {
                val box = boxes[i]
                box.x = hero.x + if (i % 2 == 0) 15.0 else -15.0
                box.y = currentY + box.height / 2
                currentY += box.height + (stackGap * fitScale)
                box.enterY = 30.0
            }
        }
    }

    private data class PosterDim(
        val useVertical: Boolean,
        val baseScale: Double,
        val width: Double,
        val height: Double,
    )

    private data class PosterRect(
        var u: Double,
        var v: Double,
        var uSize: Double,
        var vSize: Double,
    )

    private data class PosterPlacement(
        val box: Box,
        val rect: PosterRect,
        var scale: Double,
        val vertical: Boolean,
    )

    private data class PosterChip(
        val box: Box,
        val dims: PosterDim,
        val uSize: Double,
        val vSize: Double,
        var shrink: Double = 1.0,
    )

    private data class PosterItem(val zone: Box?, val group: List<Box>?)

    private data class PosterFloat(val extent: Double, val vBottom: Double)

    /** 上游 `layoutSonnetPosterBlocks`：zone 流式排版，竖排时列从右到左。 */
    private fun layoutPosterBlocks(
        boxes: List<Box>,
        width: Double,
        height: Double,
        baseFontSize: Double,
        flowGap: Double,
        seed: Long,
        measureText: (String, Double) -> Double,
    ) {
        if (boxes.isEmpty()) return
        val canvasX = -width * 0.42
        val canvasY = -height * 0.40
        val canvasW = width * 0.84
        val canvasH = height * 0.80
        val horizontal = seed % 2L == 0L
        val spaceU = if (horizontal) canvasW else canvasH
        val spaceV = if (horizontal) canvasH else canvasW
        val chipGap = flowGap
        val lineGap = flowGap * 1.15

        // 海报竖排测量：CJK 的每段都可能变成竖列。
        boxes.forEach { box ->
            if (!containsCjk(box.segment.text)) return@forEach
            val font = baseFontSize * box.fontScale
            val chars = box.segment.glyphs
            val columnWidth = chars.maxOfOrNull { measureText(it.char, font) } ?: font
            val columnHeight = max(1, chars.size) * font * 0.9
            val verticalFit = min(
                1.0,
                min(width * 0.82 / columnWidth, height * 0.82 / columnHeight),
            )
            box.verticalWidth = columnWidth * verticalFit
            box.verticalHeight = columnHeight * verticalFit
            box.verticalFontScale = box.fontScale * verticalFit
        }

        fun measure(box: Box, globalScale: Double): PosterDim {
            val useVertical = !horizontal && box.verticalFontScale > 0
            val baseScale = if (useVertical) box.verticalFontScale else box.fontScale
            val w = (if (useVertical) box.verticalWidth else box.width) * globalScale
            val h = (if (useVertical) box.verticalHeight else box.height) * globalScale
            return PosterDim(useVertical, baseScale, w, h)
        }

        fun toFlow(dim: PosterDim): Pair<Double, Double> =
            if (horizontal) dim.width to dim.height else dim.height to dim.width

        fun partition(): List<PosterItem> {
            val items = ArrayList<PosterItem>()
            var group = ArrayList<Box>()
            boxes.forEach { box ->
                if (box.isHero || box.isSemiHero) {
                    if (group.isNotEmpty()) {
                        items += PosterItem(null, group)
                        group = ArrayList()
                    }
                    items += PosterItem(box, null)
                } else {
                    group += box
                }
            }
            if (group.isNotEmpty()) items += PosterItem(null, group)
            return items
        }

        fun attempt(globalScale: Double): Pair<List<PosterPlacement>, Double> {
            val placements = ArrayList<PosterPlacement>()
            val floats = ArrayList<PosterFloat>()
            var vCursor = 0.0
            var ownBandOnEndSide = ((seed shr 1) and 1L) == 1L
            val items = partition()

            fun pruneFloats() {
                for (index in floats.indices.reversed()) {
                    if (floats[index].vBottom <= vCursor) floats.removeAt(index)
                }
            }

            items.forEachIndexed { itemIndex, item ->
                pruneFloats()
                if (item.zone == null) {
                    val group = item.group.orEmpty()
                    val reservedU = floats.sumOf { it.extent }
                    val capacity = max(chipGap * 2, spaceU - reservedU)
                    val uStart = reservedU
                    val chips = group.map { box ->
                        val dims = measure(box, globalScale)
                        val (uSize, vSize) = toFlow(dims)
                        PosterChip(box, dims, uSize, vSize)
                    }.toMutableList()
                    val line = ArrayList<PosterChip>()
                    var lineUsedU = 0.0
                    fun flushLine() {
                        if (line.isEmpty()) return
                        val lineV = line.maxOf { it.vSize * it.shrink }
                        val leftover = capacity - lineUsedU
                        val spread = if (line.size > 1 && leftover > 0) {
                            min(leftover / (line.size - 1), chipGap * 2.5)
                        } else {
                            0.0
                        }
                        var uCursor = uStart
                        line.forEach { chip ->
                            val finalScale = chip.dims.baseScale * globalScale * chip.shrink
                            placements += PosterPlacement(
                                chip.box,
                                PosterRect(
                                    uCursor,
                                    vCursor,
                                    chip.uSize * chip.shrink,
                                    chip.vSize * chip.shrink,
                                ),
                                finalScale,
                                chip.dims.useVertical,
                            )
                            uCursor += chip.uSize * chip.shrink + chipGap + spread
                        }
                        vCursor += lineV + lineGap
                        pruneFloats()
                        line.clear()
                        lineUsedU = 0.0
                    }
                    chips.forEach { chip ->
                        val needed = lineUsedU + (if (line.isNotEmpty()) chipGap else 0.0) + chip.uSize
                        if (needed > capacity && line.isNotEmpty()) flushLine()
                        if (chip.uSize > capacity) {
                            chip.shrink = max(0.5, capacity / chip.uSize)
                            lineUsedU = 0.0
                            line += chip
                            flushLine()
                            return@forEach
                        }
                        lineUsedU += (if (line.isNotEmpty()) chipGap else 0.0) + chip.uSize
                        line += chip
                    }
                    flushLine()
                    return@forEachIndexed
                }

                val zone = item.zone ?: return@forEachIndexed
                vCursor = maxOf(vCursor, floats.maxOfOrNull { it.vBottom } ?: 0.0, 0.0)
                floats.clear()
                val dims = measure(zone, globalScale)
                val (flowU, flowV) = toFlow(dims)
                val followedByGroup = items.getOrNull(itemIndex + 1)?.group != null
                val zoneShrink = min(
                    1.0,
                    min(
                        (spaceU * if (followedByGroup) 0.62 else 0.9) / flowU,
                        (spaceV * 0.66) / flowV,
                    ),
                )
                val uSize = flowU * zoneShrink
                val vSize = flowV * zoneShrink
                val onlyZone = items.size == 1
                val u = when {
                    onlyZone -> (spaceU - uSize) / 2
                    followedByGroup -> 0.0
                    ownBandOnEndSide -> spaceU - uSize
                    else -> 0.0
                }
                placements += PosterPlacement(
                    zone,
                    PosterRect(u, vCursor, uSize, vSize),
                    dims.baseScale * globalScale * zoneShrink,
                    dims.useVertical,
                )
                if (followedByGroup) {
                    floats += PosterFloat(uSize + chipGap, vCursor + vSize + lineGap)
                } else {
                    vCursor += vSize + lineGap
                    ownBandOnEndSide = !ownBandOnEndSide
                }
            }
            val vTotal = placements.maxOfOrNull { it.rect.v + it.rect.vSize } ?: 0.0
            return placements to vTotal
        }

        var attemptResult = attempt(1.0)
        for (globalScale in doubleArrayOf(0.92, 0.84, 0.76, 0.68, 0.6, 0.52)) {
            if (attemptResult.second <= spaceV + 0.5) break
            attemptResult = attempt(globalScale)
        }
        if (attemptResult.second > spaceV) {
            val fitScale = spaceV / attemptResult.second
            attemptResult.first.forEach { placement ->
                placement.rect.u *= fitScale
                placement.rect.v *= fitScale
                placement.rect.uSize *= fitScale
                placement.rect.vSize *= fitScale
                placement.scale *= fitScale
            }
            attemptResult = attemptResult.first to spaceV
        }
        val vShift = max(0.0, (spaceV - attemptResult.second) / 2)
        attemptResult.first.forEach { placement ->
            val box = placement.box
            val rect = PosterRect(
                placement.rect.u,
                placement.rect.v + vShift,
                placement.rect.uSize,
                placement.rect.vSize,
            )
            val screenX: Double
            val screenY: Double
            val screenW: Double
            val screenH: Double
            if (horizontal) {
                screenX = canvasX + rect.u
                screenY = canvasY + rect.v
                screenW = rect.uSize
                screenH = rect.vSize
            } else {
                screenX = canvasX + canvasW - rect.v - rect.vSize
                screenY = canvasY + rect.u
                screenW = rect.vSize
                screenH = rect.uSize
            }
            box.fontScale = placement.scale
            box.width = screenW
            box.height = screenH
            box.x = screenX + screenW / 2
            box.y = screenY + screenH / 2
            box.rotation = 0.0
            box.vertical = placement.vertical
            box.layoutDirection = if (horizontal) "horizontal" else "vertical"
            val centerX = box.x
            val centerY = box.y
            if (horizontal) {
                box.enterX = (if (centerX < 0) -1 else 1) * min(28.0, baseFontSize * 0.45)
                box.enterY = min(18.0, baseFontSize * 0.25)
            } else {
                box.enterX = min(18.0, baseFontSize * 0.25)
                box.enterY = (if (centerY < 0) -1 else 1) * min(28.0, baseFontSize * 0.45)
            }
        }
    }

    // ─── 角色与测量 ─────────────────────────────────────────────

    private fun measureBox(
        box: Box,
        base: Double,
        width: Double,
        height: Double,
        measureText: (String, Double) -> Double,
    ) {
        val font = base * box.fontScale
        if (box.vertical) {
            val chars = box.segment.glyphs.map { it.char }.filter { it.isNotBlank() }
            box.width = chars.maxOfOrNull { measureText(it, font) } ?: font
            box.height = max(1, box.segment.glyphs.size) * font * 0.9
        } else {
            box.width = measureText(box.segment.text, font)
            box.height = font * 1.2
        }
        val maxW = width * 0.82
        val maxH = height * 0.82
        var fit = 1.0
        if (box.width > maxW) fit = min(fit, maxW / box.width)
        if (box.height > maxH) fit = min(fit, maxH / box.height)
        if (fit < 1.0) {
            box.fontScale *= fit
            box.width *= fit
            box.height *= fit
        }
    }

    private fun visibleLength(segment: SonnetSegment): Int =
        segment.glyphs.count { it.char.isNotBlank() }

    private fun score(segment: SonnetSegment): Double =
        min(8, visibleLength(segment)) * 14.0 + min(2.5, max(0.0, segment.end - segment.start)) * 18.0

    /** 上游 `findSonnetHeroSegmentIndex`：每行内的主词。 */
    private fun findHeroIndex(segments: List<SonnetSegment>): Int {
        var bestIndex = segments.indexOfFirst { it.wordLike }
        var bestScore = Double.NEGATIVE_INFINITY
        segments.forEachIndexed { index, segment ->
            if (!segment.wordLike || visibleLength(segment) == 0) return@forEachIndexed
            val s = score(segment)
            if (s > bestScore) {
                bestScore = s
                bestIndex = index
            }
        }
        return max(0, bestIndex)
    }

    private fun semiHeroIndices(
        segments: List<SonnetSegment>,
        heroIndex: Int,
        wordLike: List<Int>,
    ): List<Int> {
        if (wordLike.size < 4) return emptyList()
        val hero = segments.getOrNull(heroIndex) ?: return emptyList()
        val threshold = score(hero) * 0.35
        val candidates = wordLike.filter { index ->
            index != heroIndex &&
                visibleLength(segments[index]) >= 2 &&
                abs(index - heroIndex) >= 2 &&
                score(segments[index]) >= threshold
        }
        if (candidates.isEmpty()) return emptyList()
        val heroLeansEarly = heroIndex <= (segments.size - 1) / 2.0
        fun bestOf(list: List<Int>): Int? = list.maxByOrNull { score(segments[it]) }
        val primarySide = candidates.filter { if (heroLeansEarly) it > heroIndex else it < heroIndex }
        val secondarySide = candidates.filter { if (heroLeansEarly) it < heroIndex else it > heroIndex }
        val picks = ArrayList<Int>(2)
        val primary = bestOf(primarySide) ?: bestOf(secondarySide)
        if (primary != null) picks += primary
        if (wordLike.size >= 9 && primary != null) {
            val secondary = bestOf(secondarySide.filter { abs(it - primary) >= 2 })
            if (secondary != null) picks += secondary
        }
        return picks.sorted()
    }

    private fun estimateTextWidth(text: String, font: Double): Double =
        text.codePoints().toArray().sumOf { cp ->
            if (cp > 0x2E80) font else font * 0.55
        }

    private fun containsCjk(text: String): Boolean =
        text.codePoints().anyMatch { cp -> cp in 0x4E00..0x9FFF || cp in 0x3040..0x30FF || cp in 0xAC00..0xD7AF }

    @JvmStatic
    fun defaultMeasure(text: String, font: Double): Double = estimateTextWidth(text, font)
}
