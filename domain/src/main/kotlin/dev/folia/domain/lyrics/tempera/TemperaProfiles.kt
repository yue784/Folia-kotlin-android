package dev.folia.domain.lyrics.tempera

/**
 * 121 种镜头构图的版面档案（上游 `temperaShotProfiles.ts` 逐项转写，数值不变）。
 *
 * region 是歌词排版区（视口分数），enter 是逐字入场向量（字号倍数），
 * camera 是沿 flowAngle 的推拉（travel / zoomStart / zoomEnd），mood 过滤可选构图，
 * sharedDecor=false 的 5 个 monogatari 构图不叠共享装饰。
 */
object TemperaProfiles {

    private fun region(
        cx: Double,
        cy: Double,
        w: Double,
        h: Double,
        align: TemperaRegionAlign = TemperaRegionAlign.CENTER,
        rotation: Double = 0.0,
        fontScale: Double = 1.0,
    ) = TemperaShotRegion(cx, cy, w, h, align, rotation, fontScale)

    private val PROFILES: Map<TemperaShotKind, TemperaShotProfile> = buildMap {
        fun put(
            kind: TemperaShotKind,
            region: TemperaShotRegion,
            enterX: Double,
            enterY: Double,
            travel: Double,
            zoomStart: Double,
            zoomEnd: Double,
            mood: TemperaMood,
            sharedDecor: Boolean = true,
        ) {
            this[kind] = TemperaShotProfile(
                region = region,
                enter = TemperaEnter2D(enterX, enterY),
                camera = TemperaCameraProfile(travel, zoomStart, zoomEnd),
                mood = mood,
                sharedDecor = sharedDecor,
            )
        }

        // ── Splits and grids ──
        put(TemperaShotKind.DUO_SPLIT, region(0.5, 0.52, 0.86, 0.46), 0.0, 1.3, 0.11, 1.06, 1.13, TemperaMood.NEUTRAL)
        put(TemperaShotKind.QUAD_SPLIT, region(0.5, 0.5, 0.82, 0.4), 0.9, 0.9, 0.09, 1.08, 1.16, TemperaMood.LOUD)
        put(TemperaShotKind.TRI_COLUMN, region(0.5, 0.5, 0.7, 0.5, fontScale = 0.95), -1.2, 0.0, 0.12, 1.04, 1.12, TemperaMood.NEUTRAL)
        put(TemperaShotKind.THIRDS_STACK, region(0.5, 0.5, 0.8, 0.28), 0.0, 1.1, 0.13, 1.03, 1.11, TemperaMood.NEUTRAL)
        put(TemperaShotKind.CHECKER_QUAD, region(0.5, 0.5, 0.76, 0.36), 0.8, -0.8, 0.10, 1.1, 1.02, TemperaMood.LOUD)
        put(TemperaShotKind.CORNER_WEDGE, region(0.44, 0.56, 0.68, 0.4, align = TemperaRegionAlign.LEFT, rotation = -0.03), -1.4, 0.5, 0.10, 1.05, 1.14, TemperaMood.LOUD)
        put(TemperaShotKind.DIAGONAL_HALVES, region(0.5, 0.5, 0.78, 0.4, rotation = -0.075), 1.1, 1.1, 0.12, 1.06, 1.14, TemperaMood.NEUTRAL)
        put(TemperaShotKind.CROSS_AXIS, region(0.5, 0.5, 0.66, 0.3), 0.0, 1.2, 0.08, 1.12, 1.03, TemperaMood.LOUD)
        put(TemperaShotKind.OFFSET_HALVES, region(0.5, 0.5, 0.8, 0.4), 0.9, 0.6, 0.11, 1.05, 1.13, TemperaMood.NEUTRAL)
        put(TemperaShotKind.STAIR_BLOCKS, region(0.5, 0.5, 0.72, 0.38, rotation = -0.03), -1.0, 0.8, 0.12, 1.06, 1.14, TemperaMood.LOUD)
        put(TemperaShotKind.PILLAR_GAP, region(0.5, 0.5, 0.34, 0.62, fontScale = 0.8), 0.0, 1.2, 0.07, 1.1, 1.02, TemperaMood.LOUD)
        put(TemperaShotKind.CORNER_QUAD, region(0.46, 0.46, 0.68, 0.36), -0.9, -0.9, 0.10, 1.07, 1.15, TemperaMood.NEUTRAL)
        put(TemperaShotKind.SLIVER_STACK, region(0.5, 0.5, 0.76, 0.3), 1.2, 0.0, 0.13, 1.04, 1.12, TemperaMood.NEUTRAL)

        // ── Bands ──
        put(TemperaShotKind.BAND_STRIP, region(0.5, 0.52, 0.78, 0.26, fontScale = 0.92), 0.5, 1.05, 0.12, 1.03, 1.1, TemperaMood.NEUTRAL)
        put(TemperaShotKind.HORIZON_BAND, region(0.5, 0.36, 0.8, 0.3), 0.0, -1.1, 0.14, 1.02, 1.1, TemperaMood.NEUTRAL)
        put(TemperaShotKind.DEEP_DIVE, region(0.5, 0.58, 0.76, 0.34), 0.0, 1.6, 0.16, 1.04, 1.14, TemperaMood.NEUTRAL)
        put(TemperaShotKind.TONE_RAMP, region(0.5, 0.5, 0.82, 0.38), 1.2, 0.4, 0.11, 1.05, 1.12, TemperaMood.NEUTRAL)
        put(TemperaShotKind.DOUBLE_BAND, region(0.5, 0.5, 0.78, 0.22, fontScale = 0.88), 0.8, 0.0, 0.12, 1.03, 1.11, TemperaMood.NEUTRAL)
        put(TemperaShotKind.TILT_BAND, region(0.5, 0.5, 0.8, 0.26, rotation = -0.1), -1.1, 0.5, 0.13, 1.05, 1.13, TemperaMood.NEUTRAL)
        put(TemperaShotKind.EDGE_RAILS, region(0.5, 0.5, 0.74, 0.4), 0.0, 1.0, 0.09, 1.02, 1.09, TemperaMood.QUIET)
        put(TemperaShotKind.GRADIENT_WALL, region(0.5, 0.44, 0.82, 0.36), 0.5, -0.9, 0.15, 1.04, 1.13, TemperaMood.NEUTRAL)
        put(TemperaShotKind.TERRACE, region(0.46, 0.52, 0.72, 0.34, align = TemperaRegionAlign.LEFT), -1.2, 0.4, 0.14, 1.05, 1.12, TemperaMood.NEUTRAL)

        // ── Frames and windows ──
        put(TemperaShotKind.FRAME_WINDOW, region(0.5, 0.5, 0.64, 0.5, fontScale = 0.95), 0.0, 0.95, 0.05, 1.14, 1.03, TemperaMood.NEUTRAL)
        put(TemperaShotKind.DOUBLE_FRAME, region(0.5, 0.5, 0.58, 0.4, fontScale = 0.9), 0.6, 0.6, 0.06, 1.12, 1.02, TemperaMood.NEUTRAL)
        put(TemperaShotKind.CIRCLE_WINDOW, region(0.5, 0.5, 0.5, 0.34, fontScale = 0.88), 0.0, 0.8, 0.05, 1.16, 1.04, TemperaMood.QUIET)
        put(TemperaShotKind.LADDER_FRAME, region(0.52, 0.5, 0.6, 0.4, align = TemperaRegionAlign.LEFT, fontScale = 0.9), -0.9, 0.6, 0.07, 1.1, 1.02, TemperaMood.QUIET)
        put(TemperaShotKind.CORNER_BRACKETS, region(0.5, 0.5, 0.56, 0.3, fontScale = 0.85), 0.0, 0.6, 0.04, 1.06, 1.01, TemperaMood.QUIET)
        put(TemperaShotKind.INSET_BOX, region(0.5, 0.5, 0.6, 0.42, fontScale = 0.92), 0.0, 0.8, 0.06, 1.1, 1.02, TemperaMood.QUIET)
        put(TemperaShotKind.BRACKET_PAIR, region(0.5, 0.5, 0.54, 0.34, fontScale = 0.88), 1.0, 0.0, 0.05, 1.08, 1.01, TemperaMood.QUIET)
        put(TemperaShotKind.ARCH_WINDOW, region(0.5, 0.54, 0.5, 0.34, fontScale = 0.86), 0.0, 0.9, 0.06, 1.14, 1.03, TemperaMood.QUIET)
        put(TemperaShotKind.GRID_CELLS, region(0.5, 0.5, 0.72, 0.22, fontScale = 0.8), 0.7, 0.7, 0.07, 1.06, 1.13, TemperaMood.NEUTRAL)
        put(TemperaShotKind.KEYHOLE, region(0.5, 0.6, 0.42, 0.3, fontScale = 0.78), 0.0, 1.0, 0.05, 1.12, 1.02, TemperaMood.QUIET)

        // ── Posters and shapes ──
        put(TemperaShotKind.POSTER_PANEL, region(0.4, 0.5, 0.58, 0.62, align = TemperaRegionAlign.LEFT, rotation = -0.045), -1.5, 0.35, 0.08, 1.05, 1.12, TemperaMood.LOUD)
        put(TemperaShotKind.DIAMOND_STACK, region(0.54, 0.5, 0.6, 0.42, align = TemperaRegionAlign.RIGHT, rotation = 0.035), 1.3, -0.5, 0.09, 1.07, 1.15, TemperaMood.LOUD)
        put(TemperaShotKind.SLASH_POSTER, region(0.46, 0.5, 0.66, 0.44, align = TemperaRegionAlign.LEFT, rotation = -0.09), -1.2, 1.0, 0.11, 1.06, 1.14, TemperaMood.LOUD)
        put(TemperaShotKind.ARROW_WEDGE, region(0.5, 0.34, 0.72, 0.26), 0.0, -1.2, 0.13, 1.04, 1.13, TemperaMood.LOUD)
        put(TemperaShotKind.EDGE_BLEED, region(0.56, 0.5, 0.6, 0.44, align = TemperaRegionAlign.LEFT), 1.4, 0.3, 0.10, 1.05, 1.13, TemperaMood.NEUTRAL)
        put(TemperaShotKind.TRIANGLE_MASS, region(0.5, 0.42, 0.68, 0.3), 0.8, -1.0, 0.12, 1.05, 1.14, TemperaMood.LOUD)
        put(TemperaShotKind.RIBBON_CROSS, region(0.5, 0.5, 0.62, 0.3, rotation = 0.05), -1.0, -0.8, 0.11, 1.08, 1.16, TemperaMood.LOUD)
        put(TemperaShotKind.HALF_DISC, region(0.44, 0.44, 0.6, 0.34, align = TemperaRegionAlign.LEFT), -1.3, 0.4, 0.10, 1.06, 1.14, TemperaMood.LOUD)
        put(TemperaShotKind.STACKED_SLABS, region(0.52, 0.5, 0.62, 0.4, rotation = -0.05), 1.1, 0.6, 0.10, 1.07, 1.15, TemperaMood.LOUD)
        put(TemperaShotKind.WEDGE_PAIR, region(0.5, 0.5, 0.44, 0.44, fontScale = 0.82), 0.0, 1.1, 0.09, 1.1, 1.02, TemperaMood.LOUD)

        // ── Sparse fields ──
        put(TemperaShotKind.QUIET_LINE, region(0.5, 0.5, 0.6, 0.28, fontScale = 0.58), 0.0, 0.7, 0.03, 1.0, 1.04, TemperaMood.QUIET)
        put(TemperaShotKind.STARFIELD_DOTS, region(0.5, 0.5, 0.62, 0.26, fontScale = 0.66), 0.4, 0.5, 0.04, 1.02, 1.08, TemperaMood.QUIET)
        put(TemperaShotKind.RIPPLE_LINES, region(0.5, 0.46, 0.66, 0.28, fontScale = 0.72), 0.0, 0.9, 0.06, 1.03, 1.1, TemperaMood.QUIET)
        put(TemperaShotKind.HAIR_GRID, region(0.5, 0.5, 0.64, 0.26, fontScale = 0.62), 0.4, 0.6, 0.04, 1.01, 1.06, TemperaMood.QUIET)
        put(TemperaShotKind.MARGIN_RULE, region(0.54, 0.5, 0.62, 0.26, align = TemperaRegionAlign.LEFT, fontScale = 0.66), -0.8, 0.3, 0.05, 1.02, 1.07, TemperaMood.QUIET)
        put(TemperaShotKind.DOT_DRIFT, region(0.5, 0.48, 0.6, 0.26, fontScale = 0.68), 0.6, 0.6, 0.05, 1.03, 1.09, TemperaMood.QUIET)
        put(TemperaShotKind.ARC_SWEEP, region(0.5, 0.5, 0.6, 0.26, fontScale = 0.7), 0.0, 0.8, 0.06, 1.04, 1.1, TemperaMood.QUIET)
        put(TemperaShotKind.BLANK_PAGE, region(0.5, 0.5, 0.56, 0.24, fontScale = 0.6), 0.0, 0.5, 0.03, 1.0, 1.03, TemperaMood.QUIET)

        // ── Cinema mattes ──
        put(TemperaShotKind.CINEMA_SCOPE, region(0.5, 0.5, 0.74, 0.22, fontScale = 0.86), 0.9, 0.0, 0.09, 1.04, 1.11, TemperaMood.NEUTRAL)
        put(TemperaShotKind.CINEMA_WIDE, region(0.5, 0.5, 0.7, 0.3, fontScale = 0.9), 0.0, 0.9, 0.08, 1.06, 1.13, TemperaMood.NEUTRAL)
        put(TemperaShotKind.CINEMA_ACADEMY, region(0.5, 0.5, 0.5, 0.4, fontScale = 0.88), 0.0, 0.8, 0.06, 1.1, 1.02, TemperaMood.QUIET)
        put(TemperaShotKind.CINEMA_SQUARE, region(0.5, 0.5, 0.42, 0.4, fontScale = 0.84), 0.7, 0.7, 0.05, 1.12, 1.03, TemperaMood.QUIET)
        put(TemperaShotKind.CINEMA_PORTRAIT, region(0.5, 0.5, 0.32, 0.46, fontScale = 0.8), 0.0, 1.0, 0.06, 1.08, 1.16, TemperaMood.NEUTRAL)
        put(TemperaShotKind.CINEMA_TALL, region(0.5, 0.5, 0.24, 0.5, fontScale = 0.72), 0.8, 0.4, 0.07, 1.05, 1.14, TemperaMood.NEUTRAL)
        put(TemperaShotKind.CINEMA_TWIN, region(0.33, 0.5, 0.3, 0.32, fontScale = 0.76), -0.9, 0.3, 0.08, 1.06, 1.13, TemperaMood.NEUTRAL)

        // ── Rounded shapes ──
        put(TemperaShotKind.BUBBLE_DRIFT, region(0.5, 0.5, 0.72, 0.36, fontScale = 0.92), 0.5, 1.0, 0.09, 1.05, 1.12, TemperaMood.NEUTRAL)
        put(TemperaShotKind.CLOUD_WINDOW, region(0.5, 0.52, 0.46, 0.3, fontScale = 0.84), 0.0, 0.8, 0.05, 1.14, 1.03, TemperaMood.QUIET)
        put(TemperaShotKind.HEART_BURST, region(0.5, 0.52, 0.5, 0.3, fontScale = 0.95), 0.8, 0.8, 0.10, 1.08, 1.16, TemperaMood.LOUD)
        put(TemperaShotKind.SPARKLE_FIELD, region(0.5, 0.48, 0.64, 0.26, fontScale = 0.7), 0.4, 0.6, 0.04, 1.02, 1.08, TemperaMood.QUIET)
        put(TemperaShotKind.PETAL_ARC, region(0.5, 0.6, 0.7, 0.3, fontScale = 0.9), 0.0, 1.1, 0.10, 1.04, 1.12, TemperaMood.NEUTRAL)
        put(TemperaShotKind.SCALLOP_BAND, region(0.5, 0.5, 0.76, 0.24, fontScale = 0.88), 0.7, 0.0, 0.12, 1.03, 1.1, TemperaMood.NEUTRAL)
        put(TemperaShotKind.RIBBON_LOOP, region(0.5, 0.5, 0.68, 0.22, rotation = 0.04, fontScale = 0.86), -1.1, 0.6, 0.11, 1.07, 1.15, TemperaMood.LOUD)
        put(TemperaShotKind.ROUND_PLATE, region(0.5, 0.5, 0.56, 0.36, fontScale = 0.86), 0.0, 0.7, 0.05, 1.1, 1.02, TemperaMood.QUIET)
        put(TemperaShotKind.HALO_BURST, region(0.5, 0.5, 0.46, 0.3, fontScale = 0.95), 0.0, 0.9, 0.08, 1.12, 1.02, TemperaMood.LOUD)

        // ── Punched plates ──
        put(TemperaShotKind.IRIS_HOLE, region(0.28, 0.68, 0.44, 0.28, fontScale = 0.78), -1.0, 0.6, 0.09, 1.06, 1.14, TemperaMood.LOUD)
        put(TemperaShotKind.SLOT_RAIL, region(0.5, 0.66, 0.72, 0.3, fontScale = 0.9), 0.6, 0.9, 0.12, 1.04, 1.11, TemperaMood.NEUTRAL)
        put(TemperaShotKind.PUNCH_ROW, region(0.5, 0.5, 0.76, 0.34, fontScale = 0.92), 1.1, 0.0, 0.13, 1.03, 1.1, TemperaMood.NEUTRAL)
        put(TemperaShotKind.FILM_GATE, region(0.5, 0.82, 0.66, 0.2, fontScale = 0.8), 0.0, 1.1, 0.08, 1.08, 1.02, TemperaMood.LOUD)
        put(TemperaShotKind.CROSS_VENT, region(0.5, 0.82, 0.66, 0.2, fontScale = 0.8), 0.0, 1.0, 0.07, 1.1, 1.02, TemperaMood.LOUD)
        put(TemperaShotKind.LOUVRE_SLATS, region(0.5, 0.8, 0.7, 0.22, fontScale = 0.82), 0.8, 0.7, 0.11, 1.05, 1.13, TemperaMood.NEUTRAL)
        put(TemperaShotKind.RING_EYE, region(0.5, 0.5, 0.26, 0.18, fontScale = 0.62), 0.0, 0.7, 0.05, 1.14, 1.03, TemperaMood.QUIET)
        put(TemperaShotKind.NOTCH_STACK, region(0.32, 0.5, 0.5, 0.34, fontScale = 0.84), -1.1, 0.5, 0.10, 1.05, 1.13, TemperaMood.NEUTRAL)
        put(TemperaShotKind.WEDGE_GAP, region(0.5, 0.78, 0.7, 0.24, fontScale = 0.82), 0.0, 1.2, 0.12, 1.06, 1.14, TemperaMood.LOUD)
        put(TemperaShotKind.DOT_SIEVE, region(0.75, 0.5, 0.38, 0.3, fontScale = 0.78), 0.9, 0.4, 0.06, 1.03, 1.09, TemperaMood.QUIET)

        // ── Instrument panels ──
        put(TemperaShotKind.SIGHT_MARK, region(0.5, 0.5, 0.46, 0.2, fontScale = 0.85), 0.0, 0.8, 0.06, 1.12, 1.02, TemperaMood.LOUD)
        put(TemperaShotKind.DIAL_SCALE, region(0.5, 0.5, 0.36, 0.2, fontScale = 0.8), 0.7, 0.5, 0.05, 1.1, 1.02, TemperaMood.NEUTRAL)
        put(TemperaShotKind.CHEVRON_RUN, region(0.5, 0.52, 0.72, 0.3, fontScale = 0.9), 0.0, -1.1, 0.14, 1.04, 1.12, TemperaMood.NEUTRAL)
        put(TemperaShotKind.TALLY_COLUMN, region(0.38, 0.5, 0.6, 0.32, align = TemperaRegionAlign.LEFT, fontScale = 0.76), -0.9, 0.3, 0.05, 1.02, 1.08, TemperaMood.QUIET)
        put(TemperaShotKind.GRID_FOCUS, region(0.5, 0.5, 0.62, 0.22, fontScale = 0.85), 0.8, 0.6, 0.09, 1.05, 1.13, TemperaMood.NEUTRAL)
        put(TemperaShotKind.AXIS_CAPS, region(0.5, 0.72, 0.66, 0.24, fontScale = 0.82), 0.0, 1.2, 0.13, 1.06, 1.15, TemperaMood.LOUD)
        put(TemperaShotKind.STROBE_SLATS, region(0.5, 0.5, 0.3, 0.36, fontScale = 0.8), 1.0, 0.0, 0.10, 1.08, 1.16, TemperaMood.LOUD)
        put(TemperaShotKind.OFFSET_PLATE, region(0.48, 0.62, 0.4, 0.2, fontScale = 0.85), -0.9, -0.6, 0.09, 1.07, 1.15, TemperaMood.LOUD)
        put(TemperaShotKind.RADIAL_COMB, region(0.42, 0.4, 0.62, 0.3, fontScale = 0.88), -1.2, -0.4, 0.11, 1.05, 1.13, TemperaMood.NEUTRAL)
        put(TemperaShotKind.BRACKET_TARGET, region(0.5, 0.28, 0.66, 0.24, fontScale = 0.85), 0.0, -0.9, 0.06, 1.04, 1.1, TemperaMood.QUIET)

        // ── Corridors ──
        put(TemperaShotKind.FLOW_CHANNEL, region(0.32, 0.5, 0.5, 0.3, fontScale = 0.85), -1.0, 0.5, 0.13, 1.04, 1.12, TemperaMood.NEUTRAL)
        put(TemperaShotKind.TWIN_CHANNEL, region(0.5, 0.5, 0.4, 0.3, fontScale = 0.85), 0.0, 1.2, 0.14, 1.03, 1.11, TemperaMood.NEUTRAL)
        put(TemperaShotKind.REED_RUN, region(0.5, 0.5, 0.3, 0.3, fontScale = 0.72), 0.0, 0.9, 0.10, 1.02, 1.09, TemperaMood.QUIET)
        put(TemperaShotKind.TAPER_CHANNEL, region(0.28, 0.5, 0.42, 0.3, fontScale = 0.82), -1.1, 0.6, 0.12, 1.05, 1.14, TemperaMood.NEUTRAL)
        put(TemperaShotKind.CHAIN_PORTS, region(0.32, 0.5, 0.5, 0.32, fontScale = 0.8), -0.8, 0.7, 0.11, 1.03, 1.1, TemperaMood.QUIET)
        put(TemperaShotKind.DASH_CHANNEL, region(0.3, 0.5, 0.46, 0.3, fontScale = 0.84), 0.0, 1.3, 0.15, 1.04, 1.13, TemperaMood.NEUTRAL)
        put(TemperaShotKind.WINDOW_RUN, region(0.28, 0.5, 0.42, 0.3, fontScale = 0.82), 0.0, 1.2, 0.14, 1.04, 1.12, TemperaMood.NEUTRAL)
        put(TemperaShotKind.BRIDGE_SPAN, region(0.5, 0.5, 0.72, 0.16, fontScale = 0.85), 1.2, 0.0, 0.12, 1.08, 1.16, TemperaMood.LOUD)
        put(TemperaShotKind.BRAID_CHANNEL, region(0.5, 0.5, 0.34, 0.3, fontScale = 0.8), 0.0, 1.1, 0.13, 1.06, 1.15, TemperaMood.LOUD)
        put(TemperaShotKind.PORT_LADDER, region(0.3, 0.5, 0.46, 0.3, fontScale = 0.78), -0.9, 0.4, 0.09, 1.02, 1.09, TemperaMood.QUIET)

        // ── Brutalist monoliths ──
        put(TemperaShotKind.APEX_MASS, region(0.5, 0.3, 0.62, 0.2, fontScale = 0.9), 0.0, -1.0, 0.12, 1.04, 1.13, TemperaMood.LOUD)
        put(TemperaShotKind.ZIGGURAT, region(0.5, 0.32, 0.5, 0.18, fontScale = 0.85), 0.0, -0.9, 0.10, 1.06, 1.15, TemperaMood.LOUD)
        put(TemperaShotKind.SLAB_WALL, region(0.36, 0.5, 0.5, 0.24, fontScale = 0.88), 1.2, 0.0, 0.11, 1.05, 1.12, TemperaMood.NEUTRAL)
        put(TemperaShotKind.CANTILEVER, region(0.42, 0.42, 0.6, 0.14, fontScale = 0.8), -1.3, 0.0, 0.13, 1.04, 1.12, TemperaMood.LOUD)
        put(TemperaShotKind.PYLON_PAIR, region(0.5, 0.22, 0.7, 0.12, fontScale = 0.75), 0.0, -0.8, 0.09, 1.08, 1.02, TemperaMood.LOUD)
        put(TemperaShotKind.BUNKER_SLIT, region(0.5, 0.48, 0.72, 0.2, fontScale = 0.86), 0.9, 0.4, 0.08, 1.06, 1.13, TemperaMood.NEUTRAL)
        put(TemperaShotKind.PLINTH_STACK, region(0.5, 0.32, 0.44, 0.16, fontScale = 0.82), 0.0, -0.8, 0.10, 1.05, 1.13, TemperaMood.NEUTRAL)
        put(TemperaShotKind.BUTTRESS_RUN, region(0.5, 0.26, 0.7, 0.2, fontScale = 0.86), 0.8, -0.8, 0.12, 1.03, 1.11, TemperaMood.LOUD)
        put(TemperaShotKind.VOID_CORE, region(0.5, 0.2, 0.66, 0.18, fontScale = 0.84), 0.0, -1.1, 0.11, 1.07, 1.15, TemperaMood.LOUD)
        put(TemperaShotKind.SHEAR_BLOCK, region(0.5, 0.5, 0.56, 0.2, fontScale = 0.88), 1.0, 0.5, 0.12, 1.06, 1.14, TemperaMood.NEUTRAL)

        // ── Terrain ──
        put(TemperaShotKind.RIDGE_LINE, region(0.5, 0.42, 0.72, 0.2, fontScale = 0.9), 0.0, -1.0, 0.14, 1.03, 1.12, TemperaMood.NEUTRAL)
        put(TemperaShotKind.CHASM, region(0.25, 0.5, 0.38, 0.24, fontScale = 0.82), -1.2, 0.4, 0.10, 1.06, 1.14, TemperaMood.LOUD)
        put(TemperaShotKind.OVERHANG, region(0.44, 0.58, 0.6, 0.22, fontScale = 0.88), 0.0, 1.1, 0.11, 1.08, 1.02, TemperaMood.LOUD)
        put(TemperaShotKind.STEP_WELL, region(0.5, 0.26, 0.66, 0.2, fontScale = 0.85), 0.0, -0.9, 0.09, 1.04, 1.12, TemperaMood.NEUTRAL)
        put(TemperaShotKind.PIER_ROW, region(0.5, 0.4, 0.76, 0.14, fontScale = 0.82), 1.1, 0.0, 0.13, 1.03, 1.1, TemperaMood.NEUTRAL)
        put(TemperaShotKind.REVETMENT, region(0.46, 0.3, 0.6, 0.2, fontScale = 0.86), -1.0, -0.6, 0.12, 1.05, 1.13, TemperaMood.NEUTRAL)
        put(TemperaShotKind.TOWER_CROP, region(0.28, 0.5, 0.44, 0.24, align = TemperaRegionAlign.LEFT, fontScale = 0.74), -0.8, 0.3, 0.06, 1.02, 1.09, TemperaMood.QUIET)
        put(TemperaShotKind.LINTEL, region(0.5, 0.5, 0.76, 0.16, fontScale = 0.9), -1.1, 0.0, 0.10, 1.02, 1.08, TemperaMood.QUIET)
        put(TemperaShotKind.RUBBLE_FAN, region(0.56, 0.4, 0.5, 0.22, fontScale = 0.84), 1.2, -0.5, 0.13, 1.07, 1.16, TemperaMood.LOUD)
        put(TemperaShotKind.GNOMON, region(0.66, 0.34, 0.46, 0.2, fontScale = 0.78), 0.9, -0.4, 0.07, 1.03, 1.1, TemperaMood.QUIET)

        // ── Monogatari interstitials ──
        put(TemperaShotKind.MONOGATARI_CARD, region(0.5, 0.5, 0.78, 0.5, fontScale = 1.15), 0.0, 0.7, 0.03, 1.02, 1.07, TemperaMood.QUIET, sharedDecor = false)
        put(TemperaShotKind.MONOGATARI_RULE, region(0.5, 0.46, 0.76, 0.4, fontScale = 1.05), 0.6, 0.0, 0.04, 1.03, 1.09, TemperaMood.QUIET, sharedDecor = false)
        put(TemperaShotKind.MONOGATARI_EDGE, region(0.52, 0.5, 0.72, 0.46, align = TemperaRegionAlign.LEFT, fontScale = 1.05), -0.8, 0.0, 0.05, 1.02, 1.08, TemperaMood.NEUTRAL, sharedDecor = false)
        put(TemperaShotKind.MONOGATARI_STACK, region(0.5, 0.5, 0.44, 0.62, fontScale = 1.0), 0.0, 0.9, 0.04, 1.05, 1.12, TemperaMood.QUIET, sharedDecor = false)
        put(TemperaShotKind.MONOGATARI_FLASH, region(0.5, 0.5, 0.82, 0.44, fontScale = 1.3), 0.0, 0.5, 0.02, 1.08, 1.01, TemperaMood.LOUD, sharedDecor = false)
    }

    fun profile(kind: TemperaShotKind): TemperaShotProfile =
        PROFILES[kind] ?: PROFILES.getValue(TemperaShotKind.DUO_SPLIT)

    /** 某一组情绪档位允许的构图（上游 `resolveTemperaShotCandidates`）。 */
    fun candidates(moods: Collection<TemperaMood>): List<TemperaShotKind> {
        val filtered = TemperaShotKind.ALL.filter { profile(it).mood in moods }
        return if (filtered.isNotEmpty()) filtered else TemperaShotKind.ALL
    }

    val size: Int get() = PROFILES.size
}
