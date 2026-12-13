package dev.folia.domain.lyrics.lumiere

import kotlin.math.PI

/**
 * 上游 `rigs/zenith.ts`、`rigs/lattice.ts` 的 Kotlin 移植：天光族与窗隙族，各 10 个光位。
 *
 * 天光族（顶光，参考图的主调）：排版分配 4 横 / 3 竖 / 3 纵横。
 * 窗隙族（窗光与窗影）：光从窗、门缝、叶隙斜射进来，窗影把光束切成图样，排版同样 4/3/3。
 */

private val zenith = familyOf("zenith")

/** 天井（n）：顶部单柱光，光内烟雾上升，量角器光环与取景框。参考图。 */
val zenithShaft = zenith(
    ProfileInput(
        kind = "zenith-shaft", label = "天井", mood = LumiereMood.NEUTRAL,
        light = rig(
            listOf(
                shaft(),
                fan(),
                fan(
                    spread = 0.55, length = 0.42, softness = 1.0, intensity = 0.16,
                    streaks = 0.9, streakFreq = 40.0, streakSpeed = -0.03, core = 0.2, sway = null,
                ),
            ),
        ),
        typography = WindowTypography.CROSSED,
        decay = DecaySpec(strength = 1.0, delay = 1.0),
        starfall = LUMIERE_STARFALL,
    ),
)

/** 扇光（l）：顶部光源散出五道扇形放射细光束，缓慢张合。 */
val zenithFan = zenith(
    ProfileInput(
        kind = "zenith-fan", label = "扇光", mood = LumiereMood.LOUD,
        light = rig(
            listOf(-2, -1, 0, 1, 2).map { k ->
                shaft(
                    angle = DOWN + k * 0.24, spread = 0.035, width = 0.012, length = 0.9,
                    intensity = 0.7 - kotlin.math.abs(k) * 0.08,
                    streaks = 0.4, streakFreq = 5.0, sway = Oscillation(0.05, 11.0, k * 0.1),
                )
            },
        ),
        typography = WindowTypography.HORIZONTAL,
        decay = DecaySpec(strength = 1.2, delay = 0.8),
        starfall = LUMIERE_STARFALL.copy(rain = 110, rainSpread = 0.6),
    ),
)

/** 圣环（n）：光柱 + 大号量角器光环，光源眩光更大。 */
val zenithHalo = zenith(
    ProfileInput(
        kind = "zenith-halo", label = "圣环", mood = LumiereMood.NEUTRAL,
        light = rig(
            listOf(shaft(spread = 0.07), fan(spread = 0.42, intensity = 0.24)),
            glare = LUMIERE_GLARE.copy(radius = 0.2, intensity = 1.2, streak = 0.7),
        ),
        lineArt = { context ->
            mergeSpecs(
                protractorHalo(cx = context.aspect * 0.5, cy = 0.03, radius = 0.42, alpha = 0.7, spokeStep = PI / 18),
                protractorHalo(cx = context.aspect * 0.5, cy = 0.03, radius = 0.24, alpha = 0.4, delay = 0.2),
                scatteredSparks(aspect = context.aspect, count = 20, random = context.random, delay = 0.3),
            )
        },
        region = Region(cx = 0.5, cy = 0.5, w = 0.72, h = 0.62),
        typography = WindowTypography.VERTICAL,
        decay = DecaySpec(strength = 0.8, delay = 1.2),
        starfall = LUMIERE_STARFALL,
    ),
)

/** 游光（q）：一道光柱左右大幅摆动，扫过字行。 */
val zenithDrift = zenith(
    ProfileInput(
        kind = "zenith-drift", label = "游光", mood = LumiereMood.QUIET,
        light = rig(
            listOf(
                shaft(sway = Oscillation(0.2, 9.0, 0.0), intensity = 0.85),
                fan(intensity = 0.2, sway = Oscillation(0.2, 9.0, 0.0)),
            ),
            fog = LUMIERE_FOG.copy(density = 0.9),
        ),
        typography = WindowTypography.HORIZONTAL,
        decay = DecaySpec(strength = 0.7, delay = 1.4),
        camera = LumiereCameraSpec(push = 0.02, driftX = 0.01, driftY = 0.0),
    ),
)

/** 双柱（n）：两道平行顶光，字在两柱之间，光柱缓慢相向摆动。 */
val zenithTwin = zenith(
    ProfileInput(
        kind = "zenith-twin", label = "双柱", mood = LumiereMood.NEUTRAL,
        light = rig(
            listOf(
                shaft(x = 0.33, spread = 0.06, sway = Oscillation(0.06, 12.0, 0.0)),
                shaft(x = 0.67, spread = 0.06, sway = Oscillation(0.06, 12.0, 0.5)),
            ),
            glare = null,
        ),
        lineArt = { context ->
            mergeSpecs(
                viewfinderFrame(aspect = context.aspect, left = 0.07, top = 0.21, right = 0.93, bottom = 0.8, alpha = 0.32),
                scatteredSparks(aspect = context.aspect, count = 18, random = context.random, delay = 0.2),
            )
        },
        typography = WindowTypography.CROSSED,
        decay = DecaySpec(strength = 1.0, delay = 1.0),
    ),
)

/** 光雨（l）：细密的竖直光线如雨落下，光雨很密。 */
val zenithRain = zenith(
    ProfileInput(
        kind = "zenith-rain", label = "光雨", mood = LumiereMood.LOUD,
        light = rig(
            listOf(0.18, 0.34, 0.5, 0.66, 0.82, 0.42).mapIndexed { i, x ->
                shaft(
                    x = x, spread = 0.012, width = 0.01, length = 1.1, intensity = 0.45,
                    streaks = 0.7, streakFreq = 3.0,
                    pulse = Oscillation(0.35, 1.7 + i * 0.37, i * 0.21), sway = null,
                )
            },
            fog = LUMIERE_FOG.copy(driftY = 0.05),
            glare = LUMIERE_GLARE.copy(intensity = 0.5),
        ),
        typography = WindowTypography.VERTICAL,
        decay = DecaySpec(strength = 1.3, delay = 0.6),
        starfall = LUMIERE_STARFALL.copy(rain = 220, rainSpeed = 0.45, rainSpread = 1.4, brightness = 1.1),
    ),
)

/** 光井（q）：窄光柱落在字下的一个圆形光斑上，四周全暗。 */
val zenithWell = zenith(
    ProfileInput(
        kind = "zenith-well", label = "光井", mood = LumiereMood.QUIET,
        light = rig(
            listOf(shaft(spread = 0.05, width = 0.02, length = 1.4, intensity = 0.8, core = 0.9)),
            fog = LUMIERE_FOG.copy(density = 0.7, ambient = 0.015),
            glare = LUMIERE_GLARE.copy(intensity = 0.6),
        ),
        lineArt = { context ->
            LineArtSpec(
                paths = listOf(
                    LinePath(ellipse(context.aspect * 0.5, 0.8, 0.26, 0.05), 0.0018, 0.7, 0.1, 0.5),
                    LinePath(ellipse(context.aspect * 0.5, 0.8, 0.17, 0.032), 0.0012, 0.45, 0.2, 0.4, Pair(0.004, 0.008)),
                ),
                nodes = listOf(LineNode(Vec2(context.aspect * 0.5, 0.8), 0.03, 0.3, 0.0)),
            )
        },
        motes = LUMIERE_MOTES.copy(count = 160),
        typography = WindowTypography.HORIZONTAL,
        decay = DecaySpec(strength = 0.6, delay = 1.6),
    ),
)

/**
 * 冠冕（l）：天井的光位加上更大的光源眩光，唱到的字里约四成各冒出一个小十字（EVA 式），
 * 连成一串，光偏橙红。给副歌与高潮用。
 */
val zenithCrown = zenith(
    ProfileInput(
        kind = "zenith-crown", label = "冠冕", mood = LumiereMood.LOUD,
        light = { context ->
            val base = zenithShaft.light(context)
            base.copy(glare = GlareSpec(x = 0.5, y = 0.0, radius = 0.18, intensity = 1.3, streak = 0.8))
        },
        burst = BurstSpec(BurstMode.SUNG, density = 0.4, every = 1, offset = 0, size = 4.0, tint = Rgb(1.0, 0.6, 0.4)),
        typography = WindowTypography.HORIZONTAL,
        decay = DecaySpec(strength = 1.25, delay = 0.7),
        // 更密更快的光雨。
        starfall = StarfallSpec(stars = 520, opening = 2.6, rain = 120, rainSpeed = 0.32, rainSpread = 0.5, brightness = 1.1),
        camera = LumiereCameraSpec(push = 0.05, driftX = 0.0, driftY = -0.01),
    ),
)

/** 垂降（n）：光柱自上而下伸长（每个镜头开头 3 秒），碰到字时点亮。 */
val zenithDescent = zenith(
    ProfileInput(
        kind = "zenith-descent", label = "垂降", mood = LumiereMood.NEUTRAL,
        light = rig(listOf(shaft(reveal = 3.0), fan(reveal = 3.5))),
        typography = WindowTypography.CROSSED,
        decay = DecaySpec(strength = 1.0, delay = 1.0),
        starfall = LUMIERE_STARFALL.copy(rain = 40),
    ),
)

/** 余烬（q）：光柱将熄，只剩烟里的暖色余光与上飘的火星。 */
val zenithEmber = zenith(
    ProfileInput(
        kind = "zenith-ember", label = "余烬", mood = LumiereMood.QUIET,
        light = rig(
            listOf(
                shaft(intensity = 0.45, tint = Rgb(1.0, 0.7, 0.5), pulse = Oscillation(0.2, 5.0, 0.0)),
                fan(intensity = 0.12, tint = Rgb(1.0, 0.6, 0.4)),
            ),
            fog = LUMIERE_FOG.copy(density = 1.2, ambient = 0.04, driftY = -0.05),
            glare = LUMIERE_GLARE.copy(intensity = 0.4),
        ),
        motes = LUMIERE_MOTES.copy(count = 320, driftY = -0.035, swirl = 0.03, gain = 1.6, ambient = 0.04),
        region = Region(cx = 0.5, cy = 0.5, w = 0.72, h = 0.62),
        typography = WindowTypography.VERTICAL,
        decay = DecaySpec(strength = 1.4, delay = 0.8),
        camera = LumiereCameraSpec(push = 0.02, driftX = 0.0, driftY = -0.012),
    ),
)

val ZENITH_PROFILES: List<LumiereProfile> = listOf(
    zenithShaft, zenithFan, zenithHalo, zenithDrift, zenithTwin,
    zenithRain, zenithWell, zenithCrown, zenithDescent, zenithEmber,
)

// ─── 窗隙 ──────────────────────────────────────────────────────────────

private val lattice = familyOf(
    "lattice",
    FamilyDefaults(
        region = Region(cx = 0.56, cy = 0.58, w = 0.66, h = 0.5),
        motes = LUMIERE_MOTES.copy(driftX = 0.008, driftY = -0.006),
    ),
)

/** 从左上的窗斜射进来的宽光（窗光的公共形状）。 */
private fun windowBeam(
    x: Double = 0.1, y: Double = 0.06, angle: Double = 0.62, spread: Double = 0.1,
    width: Double = 0.34, length: Double = 1.3, softness: Double = 0.35,
    intensity: Double = 1.0, streaks: Double = 0.25, streakFreq: Double = 4.0, core: Double = 0.3,
    sway: Oscillation? = Oscillation(0.01, 17.0, 0.0),
    gobo: GoboSpec? = null, spectrum: Double? = null, reach: Double? = null,
): BeamSpec = shaft(
    x = x, y = y, angle = angle, spread = spread, width = width, length = length, softness = softness,
    intensity = intensity, streaks = streaks, streakFreq = streakFreq, core = core, sway = sway,
    gobo = gobo, spectrum = spectrum, reach = reach,
)

private fun latticeSparks(region: List<Double> = listOf(0.3, 0.3, 0.95, 0.9)): (RigContext) -> LineArtSpec = { context ->
    scatteredSparks(aspect = context.aspect, count = 14, random = context.random, delay = 0.3, region = region)
}

/** 百叶（n）：左上的窗透进一道宽斜光，百叶把它切成一条条平行的光带。 */
val latticeBlinds = lattice(
    ProfileInput(
        kind = "lattice-blinds", label = "百叶", mood = LumiereMood.NEUTRAL,
        light = rig(
            listOf(windowBeam(gobo = GoboSpec(GoboPattern.BLINDS, frequency = 13.0, duty = 0.52, drift = 0.02))),
            fog = LUMIERE_FOG.copy(driftX = 0.012, driftY = -0.02),
            glare = LUMIERE_GLARE.copy(x = 0.1, y = 0.06, radius = 0.16, intensity = 0.8),
        ),
        lineArt = { context ->
            mergeSpecs(
                blindsWindow(x = context.aspect * 0.03, y = 0.02, w = context.aspect * 0.16, h = 0.26, slats = 9, alpha = 0.5),
                latticeSparks()(context),
            )
        },
        typography = WindowTypography.HORIZONTAL,
        decay = DecaySpec(strength = 1.0, delay = 1.0),
    ),
)

/** 十字窗（q）：右上的十字窗投下四块光斑，中间一道窗棂的影子。 */
val latticeCross = lattice(
    ProfileInput(
        kind = "lattice-cross", label = "十字窗", mood = LumiereMood.QUIET,
        light = rig(
            listOf(
                windowBeam(
                    x = 0.9, angle = PI - 0.7, width = 0.3, intensity = 0.9,
                    gobo = GoboSpec(GoboPattern.CROSS, frequency = 0.0, duty = 0.16, drift = 0.0),
                ),
            ),
            fog = LUMIERE_FOG.copy(driftX = -0.008),
            glare = LUMIERE_GLARE.copy(x = 0.9, y = 0.06, radius = 0.14, intensity = 0.7),
        ),
        lineArt = { context ->
            mergeSpecs(
                crossWindow(context.aspect * 0.8, 0.01, context.aspect * 0.16, 0.26),
                latticeSparks(listOf(0.05, 0.3, 0.7, 0.9))(context),
            )
        },
        region = Region(cx = 0.4, cy = 0.52, w = 0.6, h = 0.62),
        typography = WindowTypography.VERTICAL,
        decay = DecaySpec(strength = 0.7, delay = 1.4),
    ),
)

/** 拱窗（l）：高高的拱窗斜照下一道长长的丁达尔光束。 */
val latticeArch = lattice(
    ProfileInput(
        kind = "lattice-arch", label = "拱窗", mood = LumiereMood.LOUD,
        light = rig(
            listOf(
                windowBeam(
                    x = 0.14, y = -0.02, angle = 0.95, width = 0.14, spread = 0.06, length = 1.6,
                    intensity = 1.3, streaks = 0.55, streakFreq = 8.0, core = 0.6,
                ),
                windowBeam(
                    x = 0.14, y = -0.02, angle = 0.95, width = 0.3, spread = 0.2, length = 0.9,
                    softness = 0.9, intensity = 0.3, streaks = 0.8, streakFreq = 22.0,
                ),
            ),
            fog = LUMIERE_FOG.copy(density = 1.1),
            glare = LUMIERE_GLARE.copy(x = 0.14, y = 0.0, radius = 0.18, intensity = 1.1, streak = 0.6),
        ),
        lineArt = { context ->
            mergeSpecs(
                archWindow(context.aspect * 0.08, -0.06, context.aspect * 0.12, 0.32),
                latticeSparks()(context),
            )
        },
        typography = WindowTypography.CROSSED,
        decay = DecaySpec(strength = 1.2, delay = 0.8),
        starfall = LUMIERE_STARFALL.copy(rain = 90, rainSpread = 0.8),
    ),
)

/** 玫瑰窗（l）：顶上一扇圆花窗，放射出一扇细光束。 */
val latticeRose = lattice(
    ProfileInput(
        kind = "lattice-rose", label = "玫瑰窗", mood = LumiereMood.LOUD,
        light = rig(
            listOf(-2, -1, 0, 1, 2, 3).map { k ->
                shaft(
                    y = 0.08, angle = PI / 2 + (k - 0.5) * 0.2, spread = 0.035, width = 0.03, length = 1.0,
                    intensity = 0.65 - kotlin.math.abs(k - 0.5) * 0.06,
                    streaks = 0.4, streakFreq = 5.0, sway = Oscillation(0.015, 13.0, k * 0.1),
                )
            },
            glare = LUMIERE_GLARE.copy(y = 0.08, radius = 0.16, intensity = 1.1, streak = 0.5),
        ),
        lineArt = { context ->
            mergeSpecs(
                roseWindow(context.aspect * 0.5, 0.08, 0.12),
                scatteredSparks(aspect = context.aspect, count = 16, random = context.random, delay = 0.3),
            )
        },
        region = Region(cx = 0.5, cy = 0.6, w = 0.72, h = 0.46),
        typography = WindowTypography.HORIZONTAL,
        decay = DecaySpec(strength = 1.2, delay = 0.8),
        starfall = LUMIERE_STARFALL,
    ),
)

/** 门缝（q）：左边一道门缝，极窄的光横着划过画面。 */
val latticeSlit = lattice(
    ProfileInput(
        kind = "lattice-slit", label = "门缝", mood = LumiereMood.QUIET,
        light = rig(
            listOf(
                shaft(
                    x = 0.1, y = 0.42, angle = 0.06, spread = 0.02, width = 0.012, length = 2.4,
                    intensity = 1.0, streaks = 0.3, streakFreq = 3.0, core = 0.8,
                    sway = Oscillation(0.01, 15.0, 0.0),
                ),
            ),
            fog = LUMIERE_FOG.copy(density = 0.8, ambient = 0.015),
            glare = LUMIERE_GLARE.copy(x = 0.1, y = 0.42, radius = 0.08, intensity = 0.8, streak = 0.9),
        ),
        lineArt = { context ->
            mergeSpecs(
                doorSlit(context.aspect * 0.1, 0.08, 0.86, 0.012),
                scatteredSparks(aspect = context.aspect, count = 10, random = context.random, delay = 0.3, region = listOf(0.2, 0.2, 0.95, 0.9)),
            )
        },
        region = Region(cx = 0.55, cy = 0.5, w = 0.6, h = 0.64),
        typography = WindowTypography.VERTICAL,
        decay = DecaySpec(strength = 0.6, delay = 1.6),
    ),
)

/** 障子（q）：方格纸窗透进柔和的漫射光，窗格的细影子落在光里。 */
val latticeShoji = lattice(
    ProfileInput(
        kind = "lattice-shoji", label = "障子", mood = LumiereMood.QUIET,
        light = rig(
            listOf(
                windowBeam(
                    x = 0.12, y = 0.1, angle = 0.4, width = 0.5, spread = 0.18, softness = 0.95,
                    intensity = 0.7, streaks = 0.1, core = 0.2,
                    gobo = GoboSpec(GoboPattern.BLINDS, frequency = 10.0, duty = 0.86, drift = 0.0),
                ),
            ),
            fog = LUMIERE_FOG.copy(density = 0.7, tyndallBase = 0.25),
            glare = null,
        ),
        lineArt = { context ->
            mergeSpecs(
                gridPanel(context.aspect * 0.02, 0.06, context.aspect * 0.18, 0.4, 3, 5),
                scatteredSparks(aspect = context.aspect, count = 10, random = context.random, delay = 0.3),
            )
        },
        typography = WindowTypography.HORIZONTAL,
        decay = DecaySpec(strength = 0.6, delay = 1.6),
    ),
)

/** 格栅（n）：菱形格栅的光影在字上流动。 */
val latticeGrille = lattice(
    ProfileInput(
        kind = "lattice-grille", label = "格栅", mood = LumiereMood.NEUTRAL,
        light = rig(
            listOf(
                windowBeam(
                    width = 0.4, spread = 0.12, intensity = 1.0,
                    gobo = GoboSpec(GoboPattern.LATTICE, frequency = 9.0, duty = 0.62, drift = 0.04),
                ),
            ),
            fog = LUMIERE_FOG.copy(driftX = 0.01),
            glare = LUMIERE_GLARE.copy(x = 0.1, y = 0.06, radius = 0.14, intensity = 0.7),
        ),
        lineArt = { context ->
            mergeSpecs(
                gridPanel(context.aspect * 0.02, 0.02, context.aspect * 0.16, 0.26, 4, 4, diagonal = true),
                latticeSparks()(context),
            )
        },
        typography = WindowTypography.CROSSED,
        decay = DecaySpec(strength = 1.0, delay = 1.0),
    ),
)

/** 扫窗（n）：光源在动，百叶的影子扫过整句。 */
val latticeSweep = lattice(
    ProfileInput(
        kind = "lattice-sweep", label = "扫窗", mood = LumiereMood.NEUTRAL,
        light = rig(
            listOf(
                windowBeam(
                    angle = 0.75, width = 0.3, intensity = 1.0,
                    sway = Oscillation(0.32, 10.0, 0.0),
                    gobo = GoboSpec(GoboPattern.BLINDS, frequency = 11.0, duty = 0.55, drift = 0.05),
                ),
            ),
            fog = LUMIERE_FOG.copy(driftX = 0.01),
            glare = LUMIERE_GLARE.copy(x = 0.1, y = 0.06, radius = 0.14, intensity = 0.7),
        ),
        lineArt = { context ->
            mergeSpecs(
                blindsWindow(x = context.aspect * 0.03, y = 0.02, w = context.aspect * 0.16, h = 0.26, slats = 8, alpha = 0.45),
                latticeSparks()(context),
            )
        },
        typography = WindowTypography.HORIZONTAL,
        decay = DecaySpec(strength = 1.0, delay = 1.0),
        camera = LumiereCameraSpec(push = 0.02, driftX = 0.012, driftY = 0.0),
    ),
)

/** 叶隙（q）：树叶缝隙里漏下来的斑驳光，随风摇曳。 */
val latticeKomorebi = lattice(
    ProfileInput(
        kind = "lattice-komorebi", label = "叶隙", mood = LumiereMood.QUIET,
        light = rig(
            listOf(
                shaft(
                    x = 0.35, y = -0.05, angle = 1.35, spread = 0.2, width = 0.2, length = 1.3,
                    softness = 0.7, intensity = 1.0, streaks = 0.2, core = 0.3,
                    gobo = GoboSpec(GoboPattern.LEAVES, frequency = 7.0, duty = 0.52, drift = 0.12),
                    sway = Oscillation(0.03, 7.0, 0.0),
                ),
                shaft(
                    x = 0.72, y = -0.05, angle = 1.8, spread = 0.14, width = 0.12, length = 1.1,
                    softness = 0.7, intensity = 0.7, streaks = 0.2, core = 0.3,
                    gobo = GoboSpec(GoboPattern.LEAVES, frequency = 8.0, duty = 0.55, drift = 0.1),
                    sway = Oscillation(0.03, 8.0, 0.4),
                ),
            ),
            fog = LUMIERE_FOG.copy(density = 0.9, driftX = 0.01),
            glare = null,
        ),
        lineArt = { context ->
            mergeSpecs(
                canopy(context.aspect, context.random),
                scatteredSparks(aspect = context.aspect, count = 12, random = context.random, delay = 0.3),
            )
        },
        motes = LUMIERE_MOTES.copy(count = 220, driftX = 0.01, driftY = 0.004, swirl = 0.03),
        region = Region(cx = 0.5, cy = 0.54, w = 0.72, h = 0.6),
        typography = WindowTypography.VERTICAL,
        decay = DecaySpec(strength = 0.8, delay = 1.2),
    ),
)

/** 殿堂（l）：一排高窗照下平行的斜光，层层烟雾。 */
val latticeNave = lattice(
    ProfileInput(
        kind = "lattice-nave", label = "殿堂", mood = LumiereMood.LOUD,
        light = rig(
            listOf(0.12, 0.34, 0.56, 0.78).mapIndexed { i, x ->
                windowBeam(
                    x = x, y = -0.02, angle = 1.1, width = 0.06, spread = 0.05, length = 1.5,
                    softness = 0.5, intensity = 0.75, streaks = 0.5, streakFreq = 6.0, core = 0.5,
                    sway = Oscillation(0.008, 19.0, i * 0.2),
                )
            },
            fog = LUMIERE_FOG.copy(density = 1.2, driftX = 0.006, driftY = -0.03),
            glare = LUMIERE_GLARE.copy(x = 0.45, y = 0.0, radius = 0.25, intensity = 0.6, streak = 0.3),
        ),
        lineArt = { context ->
            mergeSpecs(
                tallWindows(context.aspect * 0.05, context.aspect * 0.95, -0.08, 0.26, 4),
                scatteredSparks(aspect = context.aspect, count = 18, random = context.random, delay = 0.3),
            )
        },
        typography = WindowTypography.CROSSED,
        decay = DecaySpec(strength = 1.2, delay = 0.8),
        starfall = LUMIERE_STARFALL.copy(rain = 80, rainSpread = 1.2),
    ),
)

val LATTICE_PROFILES: List<LumiereProfile> = listOf(
    latticeBlinds, latticeCross, latticeArch, latticeRose, latticeSlit,
    latticeShoji, latticeGrille, latticeSweep, latticeKomorebi, latticeNave,
)
