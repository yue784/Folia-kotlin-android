package dev.folia.domain.lyrics.hanabi

/**
 * 上游 `src/components/visualizer/hanabi/catalog.ts` 的 Kotlin 移植：
 * 花火的预设目录，10 族 × 5 = 50 个镜头风格，全是数据，由同一个场景解释。
 */
object HanabiCatalog {

    const val FALLBACK_KIND = "uchiage-kiku"

    // ─── 烟花基准参数 ───────────────────────────────────────────────────

    private data class BurstBase(
        val count: Int,
        val radius: Double,
        val duration: Double,
        val trail: Double,
        val twinkle: Double,
    )

    private val BURST_PRESETS: Map<BurstKind, BurstBase> = mapOf(
        BurstKind.KIKU to BurstBase(96, 0.3, 1.9, 0.65, 0.2),
        BurstKind.BOTAN to BurstBase(84, 0.26, 1.4, 0.1, 0.1),
        BurstKind.YANAGI to BurstBase(64, 0.3, 3.2, 0.9, 0.3),
        BurstKind.KAMURO to BurstBase(110, 0.36, 3.6, 0.95, 0.55),
        BurstKind.SENRIN to BurstBase(72, 0.22, 1.7, 0.3, 0.45),
        BurstKind.RING to BurstBase(60, 0.26, 1.4, 0.3, 0.1),
        BurstKind.HEART to BurstBase(60, 0.2, 1.6, 0.2, 0.2),
        BurstKind.STAR to BurstBase(55, 0.2, 1.6, 0.2, 0.3),
        BurstKind.PALM to BurstBase(36, 0.32, 2.3, 0.8, 0.1),
        BurstKind.CROSSETTE to BurstBase(40, 0.26, 1.9, 0.4, 0.2),
        BurstKind.STROBE to BurstBase(72, 0.28, 2.3, 0.15, 1.0),
        BurstKind.HACHI to BurstBase(50, 0.24, 1.6, 0.6, 0.5),
        BurstKind.WILLOW_RING to BurstBase(100, 0.34, 2.8, 0.7, 0.3),
        BurstKind.MINE to BurstBase(84, 0.5, 1.8, 0.7, 0.3),
    )

    /** 某种烟花的基准 spec。 */
    fun burstPreset(kind: BurstKind, colors: List<Int> = listOf(0, 1, 2)): BurstSpec {
        val base = BURST_PRESETS.getValue(kind)
        return BurstSpec(kind, base.count, base.radius, base.duration, colors, base.trail, base.twinkle)
    }

    private fun burst(
        kind: BurstKind,
        colors: List<Int>,
        count: Int? = null,
        radius: Double? = null,
        duration: Double? = null,
        trail: Double? = null,
        twinkle: Double? = null,
    ): BurstSpec {
        val base = burstPreset(kind, colors)
        return base.copy(
            count = count ?: base.count,
            radius = radius ?: base.radius,
            duration = duration ?: base.duration,
            trail = trail ?: base.trail,
            twinkle = twinkle ?: base.twinkle,
        )
    }

    /** 被唱到的字放的小烟花。 */
    private fun small(
        kind: BurstKind,
        colors: List<Int>,
        count: Int = 14,
        radius: Double = 0.05,
        duration: Double = 0.8,
        trail: Double? = null,
        twinkle: Double? = null,
    ): BurstSpec {
        val base = burstPreset(kind, colors)
        return base.copy(
            count = count,
            radius = radius,
            duration = duration,
            trail = trail ?: base.trail,
            twinkle = twinkle ?: base.twinkle,
        )
    }

    private fun orn(
        kind: OrnamentKind,
        placement: OrnamentPlacement,
        layer: OrnamentLayer,
        density: Double = 0.6,
        scale: Double = 1.0,
        color: ColorRole = ColorRole.ACCENT,
        delay: Double = 0.0,
    ): OrnamentSpec = OrnamentSpec(kind, placement, density, scale, color, delay, layer)

    // ─── 文字区 ─────────────────────────────────────────────────────────

    private val REGION_CENTER = HanabiRegion(0.5, 0.5, 0.74, 0.34)
    private val REGION_CENTER_HIGH = HanabiRegion(0.5, 0.45, 0.72, 0.32)
    private val REGION_LEFT = HanabiRegion(0.42, 0.56, 0.6, 0.34)
    private val REGION_RIGHT = HanabiRegion(0.58, 0.46, 0.6, 0.34)
    private val REGION_STAGGER = HanabiRegion(0.5, 0.5, 0.7, 0.46)
    private val REGION_DIAGONAL = HanabiRegion(0.5, 0.5, 0.74, 0.5)
    private val REGION_SCATTER = HanabiRegion(0.5, 0.5, 0.78, 0.56)
    private val REGION_VERTICAL = HanabiRegion(0.5, 0.5, 0.34, 0.72)
    private val REGION_VERTICAL_RIGHT = HanabiRegion(0.62, 0.5, 0.3, 0.72)
    private val REGION_VERTICAL_SPLIT = HanabiRegion(0.5, 0.5, 0.46, 0.72)
    private val REGION_ARC = HanabiRegion(0.5, 0.54, 0.74, 0.4)
    private val REGION_GIANT = HanabiRegion(0.5, 0.5, 0.8, 0.52)
    private val REGION_GIANT_LEFT = HanabiRegion(0.44, 0.52, 0.68, 0.5)

    private fun regionOf(layout: TextLayout): HanabiRegion = when (layout) {
        TextLayout.CENTER -> REGION_CENTER
        TextLayout.LEFT -> REGION_LEFT
        TextLayout.RIGHT -> REGION_RIGHT
        TextLayout.STAGGER -> REGION_STAGGER
        TextLayout.DIAGONAL -> REGION_DIAGONAL
        TextLayout.SCATTER -> REGION_SCATTER
        TextLayout.VERTICAL -> REGION_VERTICAL
        TextLayout.VERTICAL_SPLIT -> REGION_VERTICAL_SPLIT
        TextLayout.ARC -> REGION_ARC
    }

    // ─── 族基座与装配 ───────────────────────────────────────────────────

    private class FamilyBase(
        val heroSize: Double,
        val emphasis: Double,
        val tilt: Double,
        val stagger: Double,
        val outline: Boolean,
        val hardShadow: Boolean,
        val burstAt: BurstAt,
        val sungBurst: BurstSpec?,
        val launch: Boolean,
        val camera: HanabiCamera,
    )

    private class Recipe(
        val kind: String,
        val label: String,
        val mood: ParagraphMood,
        val layout: TextLayout,
        val block: BlockStyle,
        val enter: EnterFx,
        val sing: SingFx,
        val exit: ExitFx,
        val palette: PaletteRole,
        val burst: BurstSpec?,
        val ornaments: List<OrnamentSpec>,
        val region: HanabiRegion? = null,
        val text: TextPatch? = null,
        val burstAt: BurstAt? = null,
        val sungBurst: BurstSpec? = null,
        val launch: Boolean? = null,
        val camera: HanabiCameraPatch? = null,
    )

    private fun family(id: String, base: FamilyBase, recipes: List<Recipe>): List<HanabiProfile> =
        recipes.map { recipe ->
            val spec = TextSpec(
                layout = recipe.layout,
                heroSize = base.heroSize,
                emphasis = base.emphasis,
                tilt = base.tilt,
                block = recipe.block,
                enter = recipe.enter,
                sing = recipe.sing,
                exit = recipe.exit,
                stagger = base.stagger,
                outline = base.outline,
                hardShadow = base.hardShadow,
            )
            HanabiProfile(
                kind = recipe.kind,
                label = recipe.label,
                family = id,
                mood = recipe.mood,
                text = recipe.text?.applyTo(spec) ?: spec,
                region = recipe.region ?: regionOf(recipe.layout),
                burst = recipe.burst,
                burstAt = recipe.burstAt ?: base.burstAt,
                sungBurst = recipe.sungBurst ?: base.sungBurst,
                ornaments = recipe.ornaments,
                launch = recipe.launch ?: base.launch,
                palette = recipe.palette,
                camera = recipe.camera?.applyTo(base.camera) ?: base.camera,
            )
        }

    // ─── 10 族 ─────────────────────────────────────────────────────────

    /** 打上：升空尾迹 + 从下往上升入，镜头上升最多。 */
    private val UCHIAGE = family(
        "uchiage",
        FamilyBase(0.1, 0.45, 0.0, 0.045, false, true, BurstAt.ABOVE, null, true,
            HanabiCamera(0.72, 0.04, 0.01, 0.35)),
        listOf(
            Recipe(
                "uchiage-kiku", "打上·菊", ParagraphMood.NEUTRAL,
                TextLayout.CENTER, BlockStyle.BAND, EnterFx.RISE, SingFx.BOUNCE, ExitFx.ASCEND, PaletteRole.KAWAII,
                burst(BurstKind.KIKU, listOf(0, 1, 2)),
                listOf(
                    orn(OrnamentKind.STREAKS, OrnamentPlacement.SCREEN, OrnamentLayer.BACK, density = 0.5, color = ColorRole.SPARK, delay = -0.3),
                    orn(OrnamentKind.SPARKLE, OrnamentPlacement.GLYPHS, OrnamentLayer.FRONT, density = 0.5, color = ColorRole.GLOW),
                    orn(OrnamentKind.RING, OrnamentPlacement.BEHIND, OrnamentLayer.BACK, scale = 1.1, color = ColorRole.SPARK, delay = 0.05),
                ),
            ),
            Recipe(
                "uchiage-botan", "打上·牡丹", ParagraphMood.LOUD,
                TextLayout.STAGGER, BlockStyle.PILL, EnterFx.RISE, SingFx.JUMP, ExitFx.ASCEND, PaletteRole.FESTIVAL,
                burst(BurstKind.BOTAN, listOf(0, 1, 2, 3), count = 96),
                listOf(
                    orn(OrnamentKind.CHEVRONS, OrnamentPlacement.LINE_END, OrnamentLayer.BACK, density = 0.7, color = ColorRole.BLOCK),
                    orn(OrnamentKind.CONFETTI, OrnamentPlacement.SCREEN, OrnamentLayer.FRONT, density = 0.55, color = ColorRole.SPARK, delay = 0.1),
                    orn(OrnamentKind.DOTS_LINE, OrnamentPlacement.GLYPHS, OrnamentLayer.BACK, density = 0.6, color = ColorRole.PAPER),
                ),
                sungBurst = small(BurstKind.BOTAN, listOf(0, 1, 2)),
                camera = HanabiCameraPatch(rise = 0.8, punch = 0.5),
            ),
            Recipe(
                "uchiage-palm", "打上·椰", ParagraphMood.NEUTRAL,
                TextLayout.LEFT, BlockStyle.SLANT, EnterFx.ELASTIC, SingFx.SWELL, ExitFx.ASCEND, PaletteRole.OCEAN,
                burst(BurstKind.PALM, listOf(0, 1)),
                listOf(
                    orn(OrnamentKind.STREAKS, OrnamentPlacement.LINE_START, OrnamentLayer.BACK, density = 0.45, color = ColorRole.SPARK),
                    orn(OrnamentKind.UNDERLINE, OrnamentPlacement.GLYPHS, OrnamentLayer.BACK, color = ColorRole.BLOCK, scale = 1.1),
                    orn(OrnamentKind.CROSS, OrnamentPlacement.AROUND, OrnamentLayer.FRONT, density = 0.4, scale = 0.8, color = ColorRole.PAPER),
                ),
                burstAt = BurstAt.SIDES,
                text = TextPatch(tilt = -0.05),
            ),
            Recipe(
                "uchiage-crossette", "打上·分裂", ParagraphMood.NEUTRAL,
                TextLayout.ARC, BlockStyle.NONE, EnterFx.WAVE, SingFx.FLASH, ExitFx.ASCEND, PaletteRole.NIGHT,
                burst(BurstKind.CROSSETTE, listOf(0, 2, 3)),
                listOf(
                    orn(OrnamentKind.DASH_CIRCLE, OrnamentPlacement.BEHIND, OrnamentLayer.BACK, scale = 1.2, color = ColorRole.GLOW, delay = -0.1),
                    orn(OrnamentKind.SPARKLE, OrnamentPlacement.GLYPHS, OrnamentLayer.FRONT, density = 0.7, color = ColorRole.SPARK),
                    orn(OrnamentKind.STREAKS, OrnamentPlacement.SCREEN, OrnamentLayer.BACK, density = 0.35, color = ColorRole.PAPER, delay = -0.4),
                ),
                text = TextPatch(heroSize = 0.095, outline = true, hardShadow = false),
            ),
            Recipe(
                "uchiage-double", "打上·锦", ParagraphMood.NEUTRAL,
                TextLayout.CENTER, BlockStyle.DOUBLE, EnterFx.DROP, SingFx.BOUNCE, ExitFx.SCATTER, PaletteRole.GOLD,
                burst(BurstKind.WILLOW_RING, listOf(0, 1, 2)),
                listOf(
                    orn(OrnamentKind.RAYS, OrnamentPlacement.BEHIND, OrnamentLayer.BACK, density = 0.5, scale = 1.2, color = ColorRole.GLOW, delay = 0.05),
                    orn(OrnamentKind.GLINTS, OrnamentPlacement.GLYPHS, OrnamentLayer.FRONT, density = 0.6, color = ColorRole.PAPER),
                    orn(OrnamentKind.CHEVRONS, OrnamentPlacement.LINE_START, OrnamentLayer.BACK, density = 0.5, color = ColorRole.ACCENT),
                ),
                burstAt = BurstAt.BEHIND,
                camera = HanabiCameraPatch(rise = 0.65),
            ),
        ),
    )

    /** 菊：居中大字、背后开菊，集中线与圆环。 */
    private val KIKU = family(
        "kiku",
        FamilyBase(0.13, 0.35, 0.0, 0.035, true, false, BurstAt.BEHIND, null, true,
            HanabiCamera(0.55, 0.07, 0.0, 0.5)),
        listOf(
            Recipe(
                "kiku-center", "菊·正面", ParagraphMood.LOUD,
                TextLayout.CENTER, BlockStyle.NONE, EnterFx.ZOOM, SingFx.GLOW, ExitFx.SHRINK, PaletteRole.NIGHT,
                burst(BurstKind.KIKU, listOf(0, 1, 2, 3), count = 120, radius = 0.36),
                listOf(
                    orn(OrnamentKind.SPOKES, OrnamentPlacement.BEHIND, OrnamentLayer.BACK, density = 0.8, scale = 1.3, color = ColorRole.PAPER, delay = 0.05),
                    orn(OrnamentKind.RING, OrnamentPlacement.BEHIND, OrnamentLayer.BACK, density = 0.7, scale = 1.4, color = ColorRole.SPARK, delay = 0.1),
                    orn(OrnamentKind.GLINTS, OrnamentPlacement.GLYPHS, OrnamentLayer.FRONT, density = 0.5, color = ColorRole.GLOW),
                ),
            ),
            Recipe(
                "kiku-ring", "菊·輪", ParagraphMood.LOUD,
                TextLayout.CENTER, BlockStyle.OUTLINE, EnterFx.BURST, SingFx.FLASH, ExitFx.DISSOLVE, PaletteRole.NEON,
                burst(BurstKind.RING, listOf(0, 1, 2), count = 72),
                listOf(
                    orn(OrnamentKind.RING, OrnamentPlacement.AROUND, OrnamentLayer.BACK, density = 0.9, scale = 1.2, color = ColorRole.ACCENT),
                    orn(OrnamentKind.DASH_CIRCLE, OrnamentPlacement.BEHIND, OrnamentLayer.BACK, scale = 1.5, color = ColorRole.GLOW, delay = -0.15),
                    orn(OrnamentKind.SPARKLE, OrnamentPlacement.GLYPHS, OrnamentLayer.FRONT, density = 0.6, color = ColorRole.SPARK),
                ),
                camera = HanabiCameraPatch(punch = 0.65),
            ),
            Recipe(
                "kiku-spokes", "菊·集中线", ParagraphMood.NEUTRAL,
                TextLayout.CENTER, BlockStyle.CIRCLE, EnterFx.POP, SingFx.BOUNCE, ExitFx.SCATTER, PaletteRole.FESTIVAL,
                burst(BurstKind.KIKU, listOf(1, 2, 0)),
                listOf(
                    orn(OrnamentKind.SPOKES, OrnamentPlacement.AROUND, OrnamentLayer.BACK, density = 0.9, scale = 1.1, color = ColorRole.BLOCK),
                    orn(OrnamentKind.SHARDS, OrnamentPlacement.AROUND, OrnamentLayer.FRONT, density = 0.45, color = ColorRole.SPARK, delay = 0.1),
                    orn(OrnamentKind.RING, OrnamentPlacement.BEHIND, OrnamentLayer.BACK, density = 0.5, color = ColorRole.PAPER, delay = 0.15),
                ),
                text = TextPatch(heroSize = 0.11, outline = false, hardShadow = true),
            ),
            Recipe(
                "kiku-halo", "菊·光冠", ParagraphMood.NEUTRAL,
                TextLayout.ARC, BlockStyle.TILE, EnterFx.SPIRAL, SingFx.SWELL, ExitFx.ASCEND, PaletteRole.GOLD,
                burst(BurstKind.KAMURO, listOf(0, 1), radius = 0.32),
                listOf(
                    orn(OrnamentKind.DASH_CIRCLE, OrnamentPlacement.BEHIND, OrnamentLayer.BACK, scale = 1.3, color = ColorRole.ACCENT),
                    orn(OrnamentKind.ORBIT, OrnamentPlacement.AROUND, OrnamentLayer.FRONT, density = 0.6, color = ColorRole.GLOW),
                    orn(OrnamentKind.GLINTS, OrnamentPlacement.GLYPHS, OrnamentLayer.FRONT, density = 0.4, color = ColorRole.PAPER),
                ),
                burstAt = BurstAt.ABOVE,
                text = TextPatch(heroSize = 0.1, outline = false),
                camera = HanabiCameraPatch(push = 0.05, roll = 0.012),
            ),
            Recipe(
                "kiku-marker", "菊·荧光", ParagraphMood.NEUTRAL,
                TextLayout.RIGHT, BlockStyle.MARKER, EnterFx.WIPE, SingFx.UNDERLINE, ExitFx.SLIDE, PaletteRole.OCEAN,
                burst(BurstKind.KIKU, listOf(0, 2)),
                listOf(
                    orn(OrnamentKind.RING, OrnamentPlacement.LINE_START, OrnamentLayer.BACK, density = 0.5, color = ColorRole.SPARK),
                    orn(OrnamentKind.SPOKES, OrnamentPlacement.CORNERS, OrnamentLayer.BACK, density = 0.5, scale = 0.8, color = ColorRole.PAPER),
                    orn(OrnamentKind.DOTS_LINE, OrnamentPlacement.GLYPHS, OrnamentLayer.FRONT, density = 0.6, color = ColorRole.ACCENT),
                ),
                burstAt = BurstAt.SKY,
                text = TextPatch(heroSize = 0.1, outline = false, stagger = 0.05),
                camera = HanabiCameraPatch(push = 0.03, punch = 0.25),
            ),
        ),
    )

    /** 牡丹：饱满的大色块、弹出与砸下、圆润的色点。 */
    private val BOTAN = family(
        "botan",
        FamilyBase(0.11, 0.6, 0.0, 0.05, false, true, BurstAt.BEHIND, null, false,
            HanabiCamera(0.5, 0.05, 0.0, 0.6)),
        listOf(
            Recipe(
                "botan-band", "牡丹·色带", ParagraphMood.LOUD,
                TextLayout.CENTER, BlockStyle.BAND, EnterFx.STAMP, SingFx.JUMP, ExitFx.SHRINK, PaletteRole.FESTIVAL,
                burst(BurstKind.BOTAN, listOf(0, 1, 2, 3), count = 110),
                listOf(
                    orn(OrnamentKind.HALFTONE, OrnamentPlacement.BEHIND, OrnamentLayer.BACK, density = 0.7, scale = 1.3, color = ColorRole.BLOCK),
                    orn(OrnamentKind.CONFETTI, OrnamentPlacement.SCREEN, OrnamentLayer.FRONT, density = 0.6, color = ColorRole.SPARK, delay = 0.05),
                    orn(OrnamentKind.SQUARES, OrnamentPlacement.AROUND, OrnamentLayer.BACK, density = 0.5, color = ColorRole.ACCENT),
                ),
                text = TextPatch(heroSize = 0.12),
                camera = HanabiCameraPatch(punch = 0.8),
            ),
            Recipe(
                "botan-tile", "牡丹·方块", ParagraphMood.NEUTRAL,
                TextLayout.STAGGER, BlockStyle.TILE, EnterFx.POP, SingFx.COLOR, ExitFx.SCATTER, PaletteRole.PASTEL,
                burst(BurstKind.BOTAN, listOf(1, 2, 3)),
                listOf(
                    orn(OrnamentKind.SQUARES, OrnamentPlacement.CORNERS, OrnamentLayer.BACK, density = 0.6, color = ColorRole.BLOCK),
                    orn(OrnamentKind.CONFETTI, OrnamentPlacement.SCREEN, OrnamentLayer.FRONT, density = 0.4, color = ColorRole.SPARK),
                    orn(OrnamentKind.CROSS, OrnamentPlacement.AROUND, OrnamentLayer.FRONT, density = 0.5, scale = 0.8, color = ColorRole.ACCENT),
                ),
                sungBurst = small(BurstKind.BOTAN, listOf(0, 1, 2, 3), count = 10),
                camera = HanabiCameraPatch(punch = 0.4),
            ),
            Recipe(
                "botan-double", "牡丹·心", ParagraphMood.LOUD,
                TextLayout.LEFT, BlockStyle.DOUBLE, EnterFx.STAMP, SingFx.BOUNCE, ExitFx.BLINK, PaletteRole.SAKURA,
                burst(BurstKind.HEART, listOf(0, 2)),
                listOf(
                    orn(OrnamentKind.HALFTONE, OrnamentPlacement.BEHIND, OrnamentLayer.BACK, density = 0.6, color = ColorRole.ACCENT),
                    orn(OrnamentKind.STAMP, OrnamentPlacement.LINE_END, OrnamentLayer.FRONT, scale = 1.1, color = ColorRole.ACCENT, delay = 0.3),
                    orn(OrnamentKind.SPARKLE, OrnamentPlacement.GLYPHS, OrnamentLayer.FRONT, density = 0.5, color = ColorRole.PAPER),
                ),
                burstAt = BurstAt.SIDES,
                text = TextPatch(tilt = -0.04),
            ),
            Recipe(
                "botan-split", "牡丹·双色", ParagraphMood.LOUD,
                TextLayout.DIAGONAL, BlockStyle.SPLIT, EnterFx.FLIP, SingFx.JUMP, ExitFx.SLIDE, PaletteRole.NEON,
                burst(BurstKind.BOTAN, listOf(0, 1)),
                listOf(
                    orn(OrnamentKind.SHARDS, OrnamentPlacement.AROUND, OrnamentLayer.FRONT, density = 0.55, color = ColorRole.SPARK),
                    orn(OrnamentKind.CHEVRONS, OrnamentPlacement.LINE_END, OrnamentLayer.BACK, density = 0.7, color = ColorRole.BLOCK),
                    orn(OrnamentKind.ZIGZAG, OrnamentPlacement.AROUND, OrnamentLayer.BACK, density = 0.6, color = ColorRole.ACCENT),
                ),
                burstAt = BurstAt.ABOVE,
                text = TextPatch(tilt = -0.12),
                camera = HanabiCameraPatch(roll = 0.02),
            ),
            Recipe(
                "botan-circle", "牡丹·丸", ParagraphMood.NEUTRAL,
                TextLayout.SCATTER, BlockStyle.CIRCLE, EnterFx.POP, SingFx.BOUNCE, ExitFx.SHRINK, PaletteRole.PASTEL,
                burst(BurstKind.STAR, listOf(0, 1, 3)),
                listOf(
                    orn(OrnamentKind.CROSS, OrnamentPlacement.SCREEN, OrnamentLayer.BACK, density = 0.5, color = ColorRole.PAPER),
                    orn(OrnamentKind.CONFETTI, OrnamentPlacement.AROUND, OrnamentLayer.FRONT, density = 0.5, color = ColorRole.BLOCK),
                    orn(OrnamentKind.ORBIT, OrnamentPlacement.AROUND, OrnamentLayer.BACK, density = 0.5, color = ColorRole.ACCENT),
                ),
                burstAt = BurstAt.SKY,
                text = TextPatch(heroSize = 0.09, emphasis = 0.8),
                camera = HanabiCameraPatch(punch = 0.35),
            ),
        ),
    )

    /** 柳：竖排、慢，柳火与冠下垂，字落下退场。 */
    private val YANAGI = family(
        "yanagi",
        FamilyBase(0.085, 0.2, 0.0, 0.09, false, false, BurstAt.ABOVE, null, true,
            HanabiCamera(0.35, 0.025, 0.006, 0.0)),
        listOf(
            Recipe(
                "yanagi-shidare", "柳·枝垂", ParagraphMood.QUIET,
                TextLayout.VERTICAL, BlockStyle.NONE, EnterFx.DROP, SingFx.GLOW, ExitFx.FALL, PaletteRole.NIGHT,
                burst(BurstKind.YANAGI, listOf(0, 1)),
                listOf(
                    orn(OrnamentKind.PETALS, OrnamentPlacement.SCREEN, OrnamentLayer.FRONT, density = 0.3, color = ColorRole.GLOW, delay = 0.4),
                    orn(OrnamentKind.DOTS_LINE, OrnamentPlacement.GLYPHS, OrnamentLayer.BACK, density = 0.5, scale = 0.8, color = ColorRole.SPARK),
                    orn(OrnamentKind.GLINTS, OrnamentPlacement.GLYPHS, OrnamentLayer.FRONT, density = 0.35, color = ColorRole.PAPER),
                ),
            ),
            Recipe(
                "yanagi-kamuro", "柳·金冠", ParagraphMood.QUIET,
                TextLayout.VERTICAL_SPLIT, BlockStyle.OUTLINE, EnterFx.WIPE, SingFx.GLOW, ExitFx.FALL, PaletteRole.GOLD,
                burst(BurstKind.KAMURO, listOf(0, 1, 2), duration = 4.0),
                listOf(
                    orn(OrnamentKind.BRACKETS, OrnamentPlacement.AROUND, OrnamentLayer.BACK, scale = 1.05, color = ColorRole.ACCENT, delay = 0.1),
                    orn(OrnamentKind.GLINTS, OrnamentPlacement.GLYPHS, OrnamentLayer.FRONT, density = 0.4, color = ColorRole.GLOW),
                    orn(OrnamentKind.WAVE, OrnamentPlacement.BEHIND, OrnamentLayer.BACK, density = 0.35, color = ColorRole.SPARK),
                ),
            ),
            Recipe(
                "yanagi-ame", "柳·雨", ParagraphMood.QUIET,
                TextLayout.VERTICAL, BlockStyle.MARKER, EnterFx.WAVE, SingFx.UNDERLINE, ExitFx.FALL, PaletteRole.OCEAN,
                burst(BurstKind.WILLOW_RING, listOf(0, 2), count = 80),
                listOf(
                    orn(OrnamentKind.WAVE, OrnamentPlacement.SCREEN, OrnamentLayer.BACK, density = 0.4, color = ColorRole.ACCENT),
                    orn(OrnamentKind.STREAKS, OrnamentPlacement.SCREEN, OrnamentLayer.BACK, density = 0.3, scale = 0.8, color = ColorRole.PAPER),
                    orn(OrnamentKind.DOTS_LINE, OrnamentPlacement.LINE_END, OrnamentLayer.FRONT, density = 0.5, color = ColorRole.SPARK),
                ),
                region = REGION_VERTICAL_RIGHT,
            ),
            Recipe(
                "yanagi-kaze", "柳·风", ParagraphMood.QUIET,
                TextLayout.RIGHT, BlockStyle.NONE, EnterFx.DROP, SingFx.SWELL, ExitFx.FALL, PaletteRole.SAKURA,
                burst(BurstKind.YANAGI, listOf(0, 1, 3)),
                listOf(
                    orn(OrnamentKind.PETALS, OrnamentPlacement.SCREEN, OrnamentLayer.FRONT, density = 0.5, color = ColorRole.BLOCK),
                    orn(OrnamentKind.SPARKLE, OrnamentPlacement.GLYPHS, OrnamentLayer.FRONT, density = 0.35, color = ColorRole.GLOW),
                    orn(OrnamentKind.WAVE, OrnamentPlacement.LINE_START, OrnamentLayer.BACK, density = 0.4, color = ColorRole.ACCENT),
                ),
                burstAt = BurstAt.SKY,
                text = TextPatch(heroSize = 0.08, stagger = 0.07),
            ),
            Recipe(
                "yanagi-palm", "柳·椰影", ParagraphMood.QUIET,
                TextLayout.VERTICAL_SPLIT, BlockStyle.PILL, EnterFx.RISE, SingFx.COLOR, ExitFx.DISSOLVE, PaletteRole.KAWAII,
                burst(BurstKind.PALM, listOf(0, 2), duration = 2.8),
                listOf(
                    orn(OrnamentKind.BRACKETS, OrnamentPlacement.AROUND, OrnamentLayer.BACK, color = ColorRole.PAPER, delay = 0.1),
                    orn(OrnamentKind.PETALS, OrnamentPlacement.SCREEN, OrnamentLayer.FRONT, density = 0.25, color = ColorRole.SPARK),
                    orn(OrnamentKind.DASH_CIRCLE, OrnamentPlacement.BEHIND, OrnamentLayer.BACK, scale = 1.3, color = ColorRole.GLOW),
                ),
                burstAt = BurstAt.SIDES,
            ),
        ),
    )

    /** 千輪：每个被唱到的字各开一朵小花，散落与错落，快节奏。 */
    private val SENRIN = family(
        "senrin",
        FamilyBase(0.09, 0.7, 0.0, 0.03, false, true, BurstAt.BEHIND,
            small(BurstKind.SENRIN, listOf(0, 1, 2, 3), count = 16, radius = 0.06), false,
            HanabiCamera(0.45, 0.04, 0.012, 0.4)),
        listOf(
            Recipe(
                "senrin-scatter", "千輪·散", ParagraphMood.LOUD,
                TextLayout.SCATTER, BlockStyle.PILL, EnterFx.POP, SingFx.JUMP, ExitFx.SCATTER, PaletteRole.FESTIVAL,
                burst(BurstKind.SENRIN, listOf(0, 1, 2, 3)),
                listOf(
                    orn(OrnamentKind.CONFETTI, OrnamentPlacement.SCREEN, OrnamentLayer.FRONT, density = 0.6, color = ColorRole.SPARK),
                    orn(OrnamentKind.CROSS, OrnamentPlacement.AROUND, OrnamentLayer.BACK, density = 0.6, color = ColorRole.ACCENT),
                    orn(OrnamentKind.SPARKLE, OrnamentPlacement.GLYPHS, OrnamentLayer.FRONT, density = 0.5, color = ColorRole.PAPER),
                ),
            ),
            Recipe(
                "senrin-stagger", "千輪·阶", ParagraphMood.NEUTRAL,
                TextLayout.STAGGER, BlockStyle.TILE, EnterFx.BURST, SingFx.BOUNCE, ExitFx.SHRINK, PaletteRole.NEON,
                burst(BurstKind.SENRIN, listOf(1, 2, 3)),
                listOf(
                    orn(OrnamentKind.SQUARES, OrnamentPlacement.AROUND, OrnamentLayer.BACK, density = 0.5, color = ColorRole.BLOCK),
                    orn(OrnamentKind.SHARDS, OrnamentPlacement.AROUND, OrnamentLayer.FRONT, density = 0.45, color = ColorRole.SPARK),
                    orn(OrnamentKind.SPARKLE, OrnamentPlacement.GLYPHS, OrnamentLayer.FRONT, density = 0.4, color = ColorRole.GLOW),
                ),
            ),
            Recipe(
                "senrin-strobe", "千輪·点滅", ParagraphMood.NEUTRAL,
                TextLayout.SCATTER, BlockStyle.CIRCLE, EnterFx.SPIN, SingFx.FLASH, ExitFx.BLINK, PaletteRole.PASTEL,
                burst(BurstKind.STROBE, listOf(0, 1, 2, 3)),
                listOf(
                    orn(OrnamentKind.CROSS, OrnamentPlacement.SCREEN, OrnamentLayer.BACK, density = 0.5, color = ColorRole.PAPER),
                    orn(OrnamentKind.ORBIT, OrnamentPlacement.AROUND, OrnamentLayer.FRONT, density = 0.5, color = ColorRole.SPARK),
                    orn(OrnamentKind.DOTS_LINE, OrnamentPlacement.GLYPHS, OrnamentLayer.BACK, density = 0.5, color = ColorRole.ACCENT),
                ),
                burstAt = BurstAt.SKY,
                sungBurst = small(BurstKind.STROBE, listOf(0, 1, 2, 3), twinkle = 1.0),
            ),
            Recipe(
                "senrin-hachi", "千輪·蜂", ParagraphMood.LOUD,
                TextLayout.DIAGONAL, BlockStyle.STAIR, EnterFx.SPIN, SingFx.SHAKE, ExitFx.SCATTER, PaletteRole.FESTIVAL,
                burst(BurstKind.HACHI, listOf(0, 1, 2)),
                listOf(
                    orn(OrnamentKind.ZIGZAG, OrnamentPlacement.AROUND, OrnamentLayer.BACK, density = 0.7, color = ColorRole.BLOCK),
                    orn(OrnamentKind.CONFETTI, OrnamentPlacement.SCREEN, OrnamentLayer.FRONT, density = 0.5, color = ColorRole.SPARK),
                    orn(OrnamentKind.CHEVRONS, OrnamentPlacement.LINE_END, OrnamentLayer.FRONT, density = 0.5, color = ColorRole.PAPER),
                ),
                sungBurst = small(BurstKind.HACHI, listOf(0, 1, 2), count = 12),
                text = TextPatch(tilt = -0.1),
                camera = HanabiCameraPatch(roll = 0.02, punch = 0.55),
            ),
            Recipe(
                "senrin-heart", "千輪·心", ParagraphMood.NEUTRAL,
                TextLayout.ARC, BlockStyle.PILL, EnterFx.POP, SingFx.BOUNCE, ExitFx.SHRINK, PaletteRole.SAKURA,
                burst(BurstKind.HEART, listOf(0, 1)),
                listOf(
                    orn(OrnamentKind.PETALS, OrnamentPlacement.SCREEN, OrnamentLayer.FRONT, density = 0.45, color = ColorRole.BLOCK),
                    orn(OrnamentKind.CONFETTI, OrnamentPlacement.AROUND, OrnamentLayer.FRONT, density = 0.35, color = ColorRole.SPARK),
                    orn(OrnamentKind.SPARKLE, OrnamentPlacement.GLYPHS, OrnamentLayer.FRONT, density = 0.4, color = ColorRole.PAPER),
                ),
                burstAt = BurstAt.ABOVE,
                sungBurst = small(BurstKind.HEART, listOf(0, 2), count = 12),
            ),
        ),
    )

    /** 星屑：四角星、光点、点线，发光强调、碎成星屑退场。 */
    private val HOSHIKUZU = family(
        "hoshikuzu",
        FamilyBase(0.085, 0.3, 0.0, 0.07, false, false, BurstAt.SKY,
            small(BurstKind.STAR, listOf(0, 1, 2), count = 10, radius = 0.04, duration = 1.0), false,
            HanabiCamera(0.4, 0.03, 0.008, 0.0)),
        listOf(
            Recipe(
                "hoshikuzu-star", "星屑·星", ParagraphMood.QUIET,
                TextLayout.CENTER, BlockStyle.NONE, EnterFx.SPIRAL, SingFx.GLOW, ExitFx.DISSOLVE, PaletteRole.NIGHT,
                burst(BurstKind.STAR, listOf(0, 2)),
                listOf(
                    orn(OrnamentKind.SPARKLE, OrnamentPlacement.GLYPHS, OrnamentLayer.FRONT, density = 0.7, color = ColorRole.GLOW),
                    orn(OrnamentKind.GLINTS, OrnamentPlacement.GLYPHS, OrnamentLayer.FRONT, density = 0.5, color = ColorRole.PAPER),
                    orn(OrnamentKind.ORBIT, OrnamentPlacement.AROUND, OrnamentLayer.BACK, density = 0.4, scale = 1.2, color = ColorRole.SPARK),
                ),
                burstAt = BurstAt.ABOVE,
            ),
            Recipe(
                "hoshikuzu-orbit", "星屑·轨道", ParagraphMood.QUIET,
                TextLayout.ARC, BlockStyle.OUTLINE, EnterFx.ZOOM, SingFx.GLOW, ExitFx.DISSOLVE, PaletteRole.OCEAN,
                burst(BurstKind.STROBE, listOf(0, 1, 2), count = 56),
                listOf(
                    orn(OrnamentKind.ORBIT, OrnamentPlacement.AROUND, OrnamentLayer.FRONT, density = 0.7, color = ColorRole.GLOW),
                    orn(OrnamentKind.DASH_CIRCLE, OrnamentPlacement.BEHIND, OrnamentLayer.BACK, scale = 1.4, color = ColorRole.ACCENT),
                    orn(OrnamentKind.SPARKLE, OrnamentPlacement.AROUND, OrnamentLayer.FRONT, density = 0.4, color = ColorRole.PAPER),
                ),
            ),
            Recipe(
                "hoshikuzu-dust", "星屑·尘", ParagraphMood.QUIET,
                TextLayout.VERTICAL, BlockStyle.CIRCLE, EnterFx.WAVE, SingFx.GLOW, ExitFx.DISSOLVE, PaletteRole.PASTEL,
                burst(BurstKind.RING, listOf(0, 1), count = 48, radius = 0.2),
                listOf(
                    orn(OrnamentKind.DOTS_LINE, OrnamentPlacement.GLYPHS, OrnamentLayer.BACK, density = 0.6, color = ColorRole.SPARK),
                    orn(OrnamentKind.SPARKLE, OrnamentPlacement.SCREEN, OrnamentLayer.FRONT, density = 0.45, color = ColorRole.GLOW),
                    orn(OrnamentKind.PETALS, OrnamentPlacement.SCREEN, OrnamentLayer.FRONT, density = 0.2, scale = 0.7, color = ColorRole.PAPER),
                ),
                burstAt = BurstAt.BEHIND,
            ),
            Recipe(
                "hoshikuzu-line", "星屑·点线", ParagraphMood.QUIET,
                TextLayout.LEFT, BlockStyle.PILL, EnterFx.ZOOM, SingFx.NONE, ExitFx.DISSOLVE, PaletteRole.NEON,
                burst(BurstKind.CROSSETTE, listOf(0, 1)),
                listOf(
                    orn(OrnamentKind.DOTS_LINE, OrnamentPlacement.LINE_END, OrnamentLayer.BACK, density = 0.7, color = ColorRole.ACCENT),
                    orn(OrnamentKind.GLINTS, OrnamentPlacement.GLYPHS, OrnamentLayer.FRONT, density = 0.5, color = ColorRole.GLOW),
                    orn(OrnamentKind.CROSS, OrnamentPlacement.CORNERS, OrnamentLayer.BACK, density = 0.4, color = ColorRole.PAPER),
                ),
            ),
            Recipe(
                "hoshikuzu-veil", "星屑·纱", ParagraphMood.QUIET,
                TextLayout.STAGGER, BlockStyle.NONE, EnterFx.SPIRAL, SingFx.COLOR, ExitFx.ASCEND, PaletteRole.SAKURA,
                burst(BurstKind.KAMURO, listOf(0, 1, 3), count = 90),
                listOf(
                    orn(OrnamentKind.SPARKLE, OrnamentPlacement.GLYPHS, OrnamentLayer.FRONT, density = 0.6, color = ColorRole.GLOW),
                    orn(OrnamentKind.WAVE, OrnamentPlacement.BEHIND, OrnamentLayer.BACK, density = 0.4, color = ColorRole.ACCENT),
                    orn(OrnamentKind.ORBIT, OrnamentPlacement.AROUND, OrnamentLayer.BACK, density = 0.35, color = ColorRole.SPARK),
                ),
            ),
        ),
    )

    /** 帯：色带排字，斜块、票据、荧光笔、阶梯，擦出、打字、滑动。 */
    private val OBI = family(
        "obi",
        FamilyBase(0.09, 0.4, 0.0, 0.04, false, false, BurstAt.SIDES, null, false,
            HanabiCamera(0.5, 0.02, 0.0, 0.2)),
        listOf(
            Recipe(
                "obi-band", "帯·横带", ParagraphMood.NEUTRAL,
                TextLayout.LEFT, BlockStyle.BAND, EnterFx.WIPE, SingFx.UNDERLINE, ExitFx.SLIDE, PaletteRole.FESTIVAL,
                burst(BurstKind.RING, listOf(0, 1)),
                listOf(
                    orn(OrnamentKind.ZIGZAG, OrnamentPlacement.LINE_END, OrnamentLayer.BACK, density = 0.6, color = ColorRole.BLOCK),
                    orn(OrnamentKind.CHEVRONS, OrnamentPlacement.LINE_START, OrnamentLayer.BACK, density = 0.5, color = ColorRole.ACCENT),
                    orn(OrnamentKind.UNDERLINE, OrnamentPlacement.GLYPHS, OrnamentLayer.FRONT, color = ColorRole.PAPER),
                ),
            ),
            Recipe(
                "obi-ticket", "帯·票据", ParagraphMood.NEUTRAL,
                TextLayout.CENTER, BlockStyle.TICKET, EnterFx.FLIP, SingFx.COLOR, ExitFx.SLIDE, PaletteRole.PASTEL,
                burst(BurstKind.BOTAN, listOf(0, 2), count = 64),
                listOf(
                    orn(OrnamentKind.BRACKETS, OrnamentPlacement.AROUND, OrnamentLayer.BACK, color = ColorRole.ACCENT),
                    orn(OrnamentKind.DOTS_LINE, OrnamentPlacement.LINE_END, OrnamentLayer.BACK, density = 0.5, color = ColorRole.PAPER),
                    orn(OrnamentKind.STAMP, OrnamentPlacement.LINE_START, OrnamentLayer.FRONT, scale = 0.9, color = ColorRole.ACCENT, delay = 0.35),
                ),
                burstAt = BurstAt.ABOVE,
            ),
            Recipe(
                "obi-slant", "帯·斜块", ParagraphMood.LOUD,
                TextLayout.DIAGONAL, BlockStyle.SLANT, EnterFx.WIPE, SingFx.UNDERLINE, ExitFx.SLIDE, PaletteRole.NEON,
                burst(BurstKind.PALM, listOf(0, 1, 2)),
                listOf(
                    orn(OrnamentKind.CHEVRONS, OrnamentPlacement.LINE_END, OrnamentLayer.FRONT, density = 0.7, color = ColorRole.SPARK),
                    orn(OrnamentKind.STREAKS, OrnamentPlacement.SCREEN, OrnamentLayer.BACK, density = 0.5, color = ColorRole.PAPER),
                    orn(OrnamentKind.ZIGZAG, OrnamentPlacement.AROUND, OrnamentLayer.BACK, density = 0.5, color = ColorRole.BLOCK),
                ),
                text = TextPatch(tilt = -0.14, hardShadow = true),
                camera = HanabiCameraPatch(punch = 0.45),
            ),
            Recipe(
                "obi-marker", "帯·荧光笔", ParagraphMood.NEUTRAL,
                TextLayout.STAGGER, BlockStyle.MARKER, EnterFx.TYPE, SingFx.UNDERLINE, ExitFx.BLINK, PaletteRole.OCEAN,
                burst(BurstKind.STAR, listOf(0, 1)),
                listOf(
                    orn(OrnamentKind.UNDERLINE, OrnamentPlacement.GLYPHS, OrnamentLayer.BACK, scale = 1.2, color = ColorRole.ACCENT),
                    orn(OrnamentKind.SQUARES, OrnamentPlacement.CORNERS, OrnamentLayer.BACK, density = 0.5, color = ColorRole.BLOCK),
                    orn(OrnamentKind.BRACKETS, OrnamentPlacement.AROUND, OrnamentLayer.FRONT, scale = 1.1, color = ColorRole.PAPER),
                ),
                burstAt = BurstAt.SKY,
            ),
            Recipe(
                "obi-stair", "帯·阶梯", ParagraphMood.NEUTRAL,
                TextLayout.RIGHT, BlockStyle.STAIR, EnterFx.STRETCH, SingFx.JUMP, ExitFx.SLIDE, PaletteRole.GOLD,
                burst(BurstKind.CROSSETTE, listOf(0, 1, 3)),
                listOf(
                    orn(OrnamentKind.SQUARES, OrnamentPlacement.AROUND, OrnamentLayer.BACK, density = 0.55, color = ColorRole.ACCENT),
                    orn(OrnamentKind.HALFTONE, OrnamentPlacement.BEHIND, OrnamentLayer.BACK, density = 0.5, color = ColorRole.BLOCK),
                    orn(OrnamentKind.CHEVRONS, OrnamentPlacement.LINE_START, OrnamentLayer.FRONT, density = 0.5, color = ColorRole.PAPER),
                ),
                text = TextPatch(hardShadow = true),
            ),
        ),
    )

    /** 閃光：点滅、故障、乱码、频闪、速度线，硬切。 */
    private val SENKO = family(
        "senko",
        FamilyBase(0.1, 0.5, 0.0, 0.025, false, true, BurstAt.BEHIND, null, false,
            HanabiCamera(0.6, 0.06, 0.015, 0.7)),
        listOf(
            Recipe(
                "senko-glitch", "閃光·故障", ParagraphMood.LOUD,
                TextLayout.CENTER, BlockStyle.SPLIT, EnterFx.GLITCH, SingFx.SHAKE, ExitFx.BLINK, PaletteRole.NEON,
                burst(BurstKind.STROBE, listOf(0, 1, 2, 3)),
                listOf(
                    orn(OrnamentKind.STREAKS, OrnamentPlacement.SCREEN, OrnamentLayer.BACK, density = 0.7, color = ColorRole.SPARK),
                    orn(OrnamentKind.SHARDS, OrnamentPlacement.AROUND, OrnamentLayer.FRONT, density = 0.5, color = ColorRole.BLOCK),
                    orn(OrnamentKind.SQUARES, OrnamentPlacement.AROUND, OrnamentLayer.BACK, density = 0.5, color = ColorRole.PAPER),
                ),
            ),
            Recipe(
                "senko-scramble", "閃光·乱码", ParagraphMood.NEUTRAL,
                TextLayout.LEFT, BlockStyle.OUTLINE, EnterFx.SCRAMBLE, SingFx.FLASH, ExitFx.BLINK, PaletteRole.MONO,
                burst(BurstKind.HACHI, listOf(0, 1)),
                listOf(
                    orn(OrnamentKind.BRACKETS, OrnamentPlacement.AROUND, OrnamentLayer.BACK, color = ColorRole.PAPER),
                    orn(OrnamentKind.CROSS, OrnamentPlacement.CORNERS, OrnamentLayer.FRONT, density = 0.5, color = ColorRole.ACCENT),
                    orn(OrnamentKind.STREAKS, OrnamentPlacement.LINE_END, OrnamentLayer.BACK, density = 0.5, color = ColorRole.GLOW),
                ),
                burstAt = BurstAt.SIDES,
                text = TextPatch(outline = true, hardShadow = false),
                camera = HanabiCameraPatch(punch = 0.4),
            ),
            Recipe(
                "senko-strobe", "閃光·频闪", ParagraphMood.LOUD,
                TextLayout.SCATTER, BlockStyle.TILE, EnterFx.GLITCH, SingFx.FLASH, ExitFx.SCATTER, PaletteRole.KAWAII,
                burst(BurstKind.MINE, listOf(0, 1, 2)),
                listOf(
                    orn(OrnamentKind.STREAKS, OrnamentPlacement.SCREEN, OrnamentLayer.BACK, density = 0.8, color = ColorRole.PAPER),
                    orn(OrnamentKind.ZIGZAG, OrnamentPlacement.AROUND, OrnamentLayer.FRONT, density = 0.5, color = ColorRole.ACCENT),
                    orn(OrnamentKind.GLINTS, OrnamentPlacement.GLYPHS, OrnamentLayer.FRONT, density = 0.5, color = ColorRole.GLOW),
                ),
                burstAt = BurstAt.SKY,
                sungBurst = small(BurstKind.STROBE, listOf(0, 1), count = 10, twinkle = 1.0),
            ),
            Recipe(
                "senko-stretch", "閃光·拉伸", ParagraphMood.LOUD,
                TextLayout.CENTER, BlockStyle.SLANT, EnterFx.STRETCH, SingFx.SHAKE, ExitFx.SHRINK, PaletteRole.NEON,
                burst(BurstKind.CROSSETTE, listOf(0, 2, 3)),
                listOf(
                    orn(OrnamentKind.SPOKES, OrnamentPlacement.AROUND, OrnamentLayer.BACK, density = 0.8, color = ColorRole.PAPER),
                    orn(OrnamentKind.STREAKS, OrnamentPlacement.SCREEN, OrnamentLayer.FRONT, density = 0.5, color = ColorRole.SPARK),
                    orn(OrnamentKind.SHARDS, OrnamentPlacement.AROUND, OrnamentLayer.BACK, density = 0.4, color = ColorRole.BLOCK),
                ),
                text = TextPatch(tilt = -0.06),
            ),
            Recipe(
                "senko-type", "閃光·打字", ParagraphMood.NEUTRAL,
                TextLayout.RIGHT, BlockStyle.TICKET, EnterFx.SCRAMBLE, SingFx.NONE, ExitFx.BLINK, PaletteRole.MONO,
                burst(BurstKind.RING, listOf(0, 1), count = 48),
                listOf(
                    orn(OrnamentKind.DOTS_LINE, OrnamentPlacement.LINE_START, OrnamentLayer.BACK, density = 0.6, color = ColorRole.PAPER),
                    orn(OrnamentKind.BRACKETS, OrnamentPlacement.AROUND, OrnamentLayer.FRONT, scale = 1.08, color = ColorRole.ACCENT),
                    orn(OrnamentKind.CROSS, OrnamentPlacement.SCREEN, OrnamentLayer.BACK, density = 0.35, color = ColorRole.GLOW),
                ),
                burstAt = BurstAt.ABOVE,
                camera = HanabiCameraPatch(punch = 0.3, roll = 0.0),
            ),
        ),
    )

    /** 線香：小而密的火花贴着字噼啪，温柔，暗色调。 */
    private val SENKOHANABI = family(
        "senkohanabi",
        FamilyBase(0.08, 0.2, 0.0, 0.08, false, false, BurstAt.BEHIND,
            small(BurstKind.HACHI, listOf(0, 1), count = 12, radius = 0.035, duration = 0.6, trail = 0.4, twinkle = 0.8), false,
            HanabiCamera(0.3, 0.02, 0.004, 0.0)),
        listOf(
            Recipe(
                "senkohanabi-hachi", "線香·火花", ParagraphMood.QUIET,
                TextLayout.VERTICAL, BlockStyle.NONE, EnterFx.TYPE, SingFx.GLOW, ExitFx.FALL, PaletteRole.GOLD,
                burst(BurstKind.HACHI, listOf(0, 1), count = 36, radius = 0.14),
                listOf(
                    orn(OrnamentKind.GLINTS, OrnamentPlacement.GLYPHS, OrnamentLayer.FRONT, density = 0.6, color = ColorRole.SPARK),
                    orn(OrnamentKind.SPARKLE, OrnamentPlacement.GLYPHS, OrnamentLayer.FRONT, density = 0.35, scale = 0.7, color = ColorRole.GLOW),
                    orn(OrnamentKind.DOTS_LINE, OrnamentPlacement.GLYPHS, OrnamentLayer.BACK, density = 0.4, scale = 0.7, color = ColorRole.ACCENT),
                ),
                region = REGION_VERTICAL_RIGHT,
            ),
            Recipe(
                "senkohanabi-tama", "線香·火玉", ParagraphMood.QUIET,
                TextLayout.CENTER, BlockStyle.NONE, EnterFx.SPLIT, SingFx.GLOW, ExitFx.DISSOLVE, PaletteRole.NIGHT,
                burst(BurstKind.BOTAN, listOf(0, 1), count = 40, radius = 0.12, duration = 1.2),
                listOf(
                    orn(OrnamentKind.GLINTS, OrnamentPlacement.GLYPHS, OrnamentLayer.FRONT, density = 0.5, color = ColorRole.SPARK),
                    orn(OrnamentKind.SPARKLE, OrnamentPlacement.AROUND, OrnamentLayer.FRONT, density = 0.3, scale = 0.7, color = ColorRole.GLOW),
                ),
                burstAt = BurstAt.ABOVE,
                text = TextPatch(heroSize = 0.085),
            ),
            Recipe(
                "senkohanabi-matsuba", "線香·松葉", ParagraphMood.QUIET,
                TextLayout.LEFT, BlockStyle.CIRCLE, EnterFx.ELASTIC, SingFx.SWELL, ExitFx.DISSOLVE, PaletteRole.GOLD,
                burst(BurstKind.CROSSETTE, listOf(0, 1), count = 28, radius = 0.15),
                listOf(
                    orn(OrnamentKind.SPARKLE, OrnamentPlacement.GLYPHS, OrnamentLayer.FRONT, density = 0.45, color = ColorRole.SPARK),
                    orn(OrnamentKind.CROSS, OrnamentPlacement.AROUND, OrnamentLayer.BACK, density = 0.35, scale = 0.7, color = ColorRole.GLOW),
                ),
                burstAt = BurstAt.SIDES,
            ),
            Recipe(
                "senkohanabi-chiri", "線香·散菊", ParagraphMood.QUIET,
                TextLayout.ARC, BlockStyle.MARKER, EnterFx.FLIP, SingFx.UNDERLINE, ExitFx.FALL, PaletteRole.SAKURA,
                burst(BurstKind.YANAGI, listOf(0, 1), count = 40, radius = 0.18),
                listOf(
                    orn(OrnamentKind.PETALS, OrnamentPlacement.SCREEN, OrnamentLayer.FRONT, density = 0.35, color = ColorRole.BLOCK),
                    orn(OrnamentKind.GLINTS, OrnamentPlacement.GLYPHS, OrnamentLayer.FRONT, density = 0.4, color = ColorRole.PAPER),
                ),
                burstAt = BurstAt.ABOVE,
            ),
            Recipe(
                "senkohanabi-tsubomi", "線香·蕾", ParagraphMood.QUIET,
                TextLayout.VERTICAL_SPLIT, BlockStyle.NONE, EnterFx.SPLIT, SingFx.GLOW, ExitFx.FALL, PaletteRole.KAWAII,
                burst(BurstKind.STROBE, listOf(0, 1), count = 30, radius = 0.14),
                listOf(
                    orn(OrnamentKind.DOTS_LINE, OrnamentPlacement.GLYPHS, OrnamentLayer.BACK, density = 0.5, color = ColorRole.SPARK),
                    orn(OrnamentKind.GLINTS, OrnamentPlacement.GLYPHS, OrnamentLayer.FRONT, density = 0.5, color = ColorRole.GLOW),
                    orn(OrnamentKind.DASH_CIRCLE, OrnamentPlacement.BEHIND, OrnamentLayer.BACK, scale = 0.9, density = 0.4, color = ColorRole.PAPER),
                ),
            ),
        ),
    )

    /** 尺玉：一两个字的超大显示，巨大的冠与双层烟花、旭日放射。 */
    private val SHAKUDAMA = family(
        "shakudama",
        FamilyBase(0.19, 0.25, 0.0, 0.06, true, true, BurstAt.BEHIND, null, true,
            HanabiCamera(0.85, 0.09, 0.0, 0.9)),
        listOf(
            Recipe(
                "shakudama-kamuro", "尺玉·金冠", ParagraphMood.LOUD,
                TextLayout.CENTER, BlockStyle.NONE, EnterFx.STAMP, SingFx.NONE, ExitFx.SHRINK, PaletteRole.GOLD,
                burst(BurstKind.KAMURO, listOf(0, 1, 2), count = 160, radius = 0.48, duration = 4.2),
                listOf(
                    orn(OrnamentKind.RAYS, OrnamentPlacement.BEHIND, OrnamentLayer.BACK, density = 0.8, scale = 1.5, color = ColorRole.GLOW),
                    orn(OrnamentKind.RING, OrnamentPlacement.BEHIND, OrnamentLayer.BACK, density = 0.6, scale = 1.6, color = ColorRole.ACCENT, delay = 0.1),
                    orn(OrnamentKind.SPOKES, OrnamentPlacement.AROUND, OrnamentLayer.FRONT, density = 0.5, scale = 1.3, color = ColorRole.PAPER),
                ),
                region = REGION_GIANT,
            ),
            Recipe(
                "shakudama-nishiki", "尺玉·锦", ParagraphMood.LOUD,
                TextLayout.CENTER, BlockStyle.DOUBLE, EnterFx.ZOOM, SingFx.SWELL, ExitFx.SCATTER, PaletteRole.FESTIVAL,
                burst(BurstKind.WILLOW_RING, listOf(0, 1, 2, 3), count = 150, radius = 0.46),
                listOf(
                    orn(OrnamentKind.RAYS, OrnamentPlacement.BEHIND, OrnamentLayer.BACK, density = 0.6, scale = 1.4, color = ColorRole.BLOCK),
                    orn(OrnamentKind.STAMP, OrnamentPlacement.LINE_END, OrnamentLayer.FRONT, scale = 1.2, color = ColorRole.ACCENT, delay = 0.4),
                    orn(OrnamentKind.RING, OrnamentPlacement.AROUND, OrnamentLayer.BACK, density = 0.7, scale = 1.3, color = ColorRole.SPARK),
                ),
                region = REGION_GIANT,
                text = TextPatch(heroSize = 0.17),
            ),
            Recipe(
                "shakudama-asahi", "尺玉·旭日", ParagraphMood.LOUD,
                TextLayout.CENTER, BlockStyle.CIRCLE, EnterFx.BURST, SingFx.FLASH, ExitFx.SHRINK, PaletteRole.FESTIVAL,
                burst(BurstKind.KAMURO, listOf(1, 0), count = 140, radius = 0.44),
                listOf(
                    orn(OrnamentKind.RAYS, OrnamentPlacement.BEHIND, OrnamentLayer.BACK, density = 0.9, scale = 1.6, color = ColorRole.BLOCK),
                    orn(OrnamentKind.SPOKES, OrnamentPlacement.BEHIND, OrnamentLayer.BACK, density = 0.6, scale = 1.4, color = ColorRole.PAPER),
                    orn(OrnamentKind.CONFETTI, OrnamentPlacement.SCREEN, OrnamentLayer.FRONT, density = 0.5, color = ColorRole.SPARK, delay = 0.2),
                ),
                region = REGION_GIANT,
            ),
            Recipe(
                "shakudama-heart", "尺玉·心", ParagraphMood.LOUD,
                TextLayout.CENTER, BlockStyle.TILE, EnterFx.STRETCH, SingFx.JUMP, ExitFx.SCATTER, PaletteRole.SAKURA,
                burst(BurstKind.HEART, listOf(0, 1, 3), count = 110, radius = 0.36),
                listOf(
                    orn(OrnamentKind.STAMP, OrnamentPlacement.LINE_START, OrnamentLayer.FRONT, scale = 1.3, color = ColorRole.ACCENT, delay = 0.3),
                    orn(OrnamentKind.RAYS, OrnamentPlacement.BEHIND, OrnamentLayer.BACK, density = 0.5, scale = 1.3, color = ColorRole.GLOW),
                    orn(OrnamentKind.CONFETTI, OrnamentPlacement.SCREEN, OrnamentLayer.FRONT, density = 0.55, color = ColorRole.BLOCK),
                ),
                region = REGION_GIANT,
                text = TextPatch(heroSize = 0.17),
            ),
            Recipe(
                "shakudama-mine", "尺玉·速射", ParagraphMood.LOUD,
                TextLayout.LEFT, BlockStyle.SPLIT, EnterFx.STAMP, SingFx.SHAKE, ExitFx.SCATTER, PaletteRole.NEON,
                burst(BurstKind.MINE, listOf(0, 1, 2, 3), count = 120),
                listOf(
                    orn(OrnamentKind.STREAKS, OrnamentPlacement.SCREEN, OrnamentLayer.BACK, density = 0.8, color = ColorRole.SPARK),
                    orn(OrnamentKind.SHARDS, OrnamentPlacement.AROUND, OrnamentLayer.FRONT, density = 0.6, color = ColorRole.BLOCK),
                    orn(OrnamentKind.RAYS, OrnamentPlacement.BEHIND, OrnamentLayer.BACK, density = 0.5, scale = 1.3, color = ColorRole.ACCENT),
                ),
                region = REGION_GIANT_LEFT,
                text = TextPatch(heroSize = 0.16, tilt = -0.05),
                burstAt = BurstAt.SKY,
            ),
        ),
    )

    // ─── 汇总 ───────────────────────────────────────────────────────────

    val profiles: List<HanabiProfile> = buildList {
        addAll(UCHIAGE); addAll(KIKU); addAll(BOTAN); addAll(YANAGI); addAll(SENRIN)
        addAll(HOSHIKUZU); addAll(OBI); addAll(SENKO); addAll(SENKOHANABI); addAll(SHAKUDAMA)
    }

    val kinds: List<String> = profiles.map { it.kind }

    private val byKind: Map<String, HanabiProfile> = profiles.associateBy { it.kind }

    /** 未知的 kind 退回「打上·菊」。 */
    fun profileOf(kind: String): HanabiProfile = byKind[kind] ?: profiles.first { it.kind == FALLBACK_KIND }

    fun hasProfile(kind: String): Boolean = byKind.containsKey(kind)

    /** 间奏（スターマイン / 千輪）偏向的族。 */
    internal val BRIDGE_FAMILIES = setOf("senrin", "uchiage", "kiku", "shakudama")
}
