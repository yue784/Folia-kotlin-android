package dev.folia.domain.lyrics.lumiere

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * 上游 `rigs/prism.ts`、`rigs/caustic.ts`、`rigs/optics.ts` 的 Kotlin 移植：棱镜族、焦散族、光路族，各 10 个光位。
 */

// ─── 棱镜 ──────────────────────────────────────────────────────────────

private val prism = familyOf("prism", FamilyDefaults(starfall = LUMIERE_STARFALL.copy(rain = 50)))

private fun prismSparks(context: RigContext): LineArtSpec =
    scatteredSparks(aspect = context.aspect, count = 16, random = context.random, delay = 0.3)

/** 一道光谱色的细光束（谱线、合光用）。 */
private fun tinted(
    tint: Rgb,
    x: Double = 0.5, y: Double = -0.04, angle: Double = DOWN, reach: Double? = null, intensity: Double = 0.7,
): BeamSpec = shaft(
    x = x, y = y, angle = angle, spread = 0.012, width = 0.012, length = 1.4,
    intensity = intensity, streaks = 0.2, streakFreq = 3.0, core = 0.7, sway = null,
    tint = tint, reach = reach,
)

/** 分光（l）：一束白光从左边射进三棱镜，出射成一扇光谱，字落在光谱上。 */
val prismSplit = prism(
    ProfileInput(
        kind = "prism-split", label = "分光", mood = LumiereMood.LOUD,
        light = rig(
            listOf(
                shaft(
                    x = -0.02, y = 0.36, angle = 0.08, spread = 0.01, width = 0.02, length = 3.0,
                    intensity = 0.9, streaks = 0.2, sway = null, reach = 0.78,
                ),
                shaft(
                    x = 0.42, y = 0.4, angle = 0.3, spread = 0.2, width = 0.02, length = 1.1, softness = 0.4,
                    intensity = 1.1, streaks = 0.35, streakFreq = 9.0, core = 0.2, spectrum = 1.0,
                    sway = Oscillation(0.03, 11.0, 0.0),
                ),
            ),
            fog = LUMIERE_FOG.copy(density = 0.9),
            glare = LUMIERE_GLARE.copy(x = 0.42, y = 0.4, radius = 0.06, intensity = 1.0, streak = 0.3),
        ),
        lineArt = { context ->
            mergeSpecs(prismTriangle(context.aspect * 0.42, 0.42, 0.2, alpha = 0.8), prismSparks(context))
        },
        region = Region(cx = 0.62, cy = 0.66, w = 0.6, h = 0.44),
        typography = WindowTypography.HORIZONTAL,
        burst = BurstSpec(BurstMode.SUNG, density = 0.3, every = 2, offset = 1, size = 3.4, tint = Rgb(0.8, 0.9, 1.0)),
        decay = DecaySpec(strength = 1.2, delay = 0.8),
    ),
)

/** 光谱带（n）：一条横贯画面的连续光谱带，字在带上。 */
val prismBand = prism(
    ProfileInput(
        kind = "prism-band", label = "光谱带", mood = LumiereMood.NEUTRAL,
        light = rig(
            listOf(
                shaft(
                    x = -0.05, y = 0.4, angle = 0.12, spread = 0.05, width = 0.16, length = 2.5,
                    softness = 0.4, intensity = 0.9, streaks = 0.25, streakFreq = 6.0, core = 0.3,
                    spectrum = 1.0, sway = Oscillation(0.02, 14.0, 0.0),
                ),
            ),
            fog = LUMIERE_FOG.copy(density = 0.8),
            glare = null,
        ),
        region = Region(cx = 0.5, cy = 0.56, w = 0.72, h = 0.46),
        typography = WindowTypography.HORIZONTAL,
        decay = DecaySpec(strength = 1.0, delay = 1.0),
    ),
)

/** 虹边（q）：顶光的边缘带一点点色散彩边。 */
val prismFringe = prism(
    ProfileInput(
        kind = "prism-fringe", label = "虹边", mood = LumiereMood.QUIET,
        light = rig(
            listOf(
                shaft(spread = 0.1, softness = 0.3, spectrum = 0.35, intensity = 0.9),
                shaft(spread = 0.3, length = 0.6, softness = 0.9, intensity = 0.25, streaks = 0.8, streakFreq = 24.0, core = 0.4, spectrum = 0.5),
            ),
        ),
        lineArt = { standardArt(it) },
        region = Region(cx = 0.5, cy = 0.5, w = 0.72, h = 0.62),
        typography = WindowTypography.VERTICAL,
        decay = DecaySpec(strength = 0.7, delay = 1.4),
    ),
)

/** 碎晶（l）：散落的晶片各自折射出一小束光谱。 */
val prismShard = prism(
    ProfileInput(
        kind = "prism-shard", label = "碎晶", mood = LumiereMood.LOUD,
        light = { context ->
            val random = context.random
            val beams = (0 until 5).map { i ->
                shaft(
                    x = 0.15 + random() * 0.7, y = 0.15 + random() * 0.5, angle = random() * PI * 2,
                    spread = 0.12, width = 0.01, length = 0.5, softness = 0.5, intensity = 0.8,
                    streaks = 0.3, streakFreq = 6.0, core = 0.3, spectrum = 1.0,
                    reach = 0.5 + random() * 0.3,
                    sway = Oscillation(0.1, 9.0 + i, random()),
                )
            }
            LightRig(
                beams = beams,
                fog = FogSpec(0.9, 0.12, 2.4, 0.008, -0.03, 0.9, 0.03),
                glare = null,
            )
        },
        lineArt = { context ->
            mergeSpecs(
                shards(context.aspect, context.random, 8),
                scatteredSparks(aspect = context.aspect, count = 18, random = context.random, delay = 0.3),
            )
        },
        typography = WindowTypography.CROSSED,
        burst = BurstSpec(BurstMode.SWEEP, density = 0.4, every = 3, offset = 0, size = 3.0, tint = Rgb(0.85, 0.9, 1.0)),
        decay = DecaySpec(strength = 1.3, delay = 0.7),
    ),
)

/** 谱线（q）：暗场里一排竖直的发射谱线，字像是谱线的标注。 */
val prismLines = prism(
    ProfileInput(
        kind = "prism-lines", label = "谱线", mood = LumiereMood.QUIET,
        light = rig(
            listOf(
                tinted(Rgb(1.0, 0.35, 0.3), x = 0.22),
                tinted(Rgb(1.0, 0.8, 0.3), x = 0.36, intensity = 0.5),
                tinted(Rgb(0.5, 1.0, 0.5), x = 0.47, intensity = 0.8),
                tinted(Rgb(0.4, 0.8, 1.0), x = 0.61, intensity = 0.6),
                tinted(Rgb(0.6, 0.45, 1.0), x = 0.78, intensity = 0.45),
            ),
            fog = LUMIERE_FOG.copy(density = 0.7, ambient = 0.015),
            glare = null,
        ),
        lineArt = { context ->
            mergeSpecs(
                spectrumLines(context.aspect * 0.12, context.aspect * 0.88, 0.84, 0.16, context.random, 18),
                scatteredSparks(aspect = context.aspect, count = 10, random = context.random, delay = 0.3),
            )
        },
        region = Region(cx = 0.5, cy = 0.48, w = 0.72, h = 0.6),
        typography = WindowTypography.VERTICAL,
        decay = DecaySpec(strength = 0.6, delay = 1.6),
    ),
)

/** 合光（n）：红绿蓝三束光汇到一点，合成一束白光往前走。 */
val prismMerge = prism(
    ProfileInput(
        kind = "prism-merge", label = "合光", mood = LumiereMood.NEUTRAL,
        light = rig(
            listOf(
                tinted(Rgb(1.0, 0.35, 0.3), x = -0.02, y = 0.18, angle = 0.47, reach = 0.72, intensity = 0.8),
                tinted(Rgb(0.45, 1.0, 0.45), x = -0.02, y = 0.4, angle = 0.1, reach = 0.62, intensity = 0.8),
                tinted(Rgb(0.4, 0.6, 1.0), x = -0.02, y = 0.66, angle = -0.29, reach = 0.68, intensity = 0.8),
                shaft(
                    x = 0.36, y = 0.46, angle = 0.02, spread = 0.02, width = 0.02, length = 2.0,
                    intensity = 1.1, streaks = 0.2, streakFreq = 3.0, core = 0.7, sway = null,
                ),
            ),
            fog = LUMIERE_FOG.copy(density = 0.9),
            glare = LUMIERE_GLARE.copy(x = 0.36, y = 0.46, radius = 0.06, intensity = 1.1, streak = 0.5),
        ),
        lineArt = { context -> mergeSpecs(prismTriangle(context.aspect * 0.34, 0.46, 0.12, alpha = 0.6), prismSparks(context)) },
        typography = WindowTypography.CROSSED,
        decay = DecaySpec(strength = 1.0, delay = 1.0),
    ),
)

/** 分束（n）：一束光进入立方分光镜，一路直行、一路向下。 */
val prismCube = prism(
    ProfileInput(
        kind = "prism-cube", label = "分束", mood = LumiereMood.NEUTRAL,
        // 射程按高度单位算，光源 x 是画面宽度的比例：入射光要走到分光镜中心，得乘画幅比。
        light = { context ->
            val aspect = context.aspect
            LightRig(
                beams = listOf(
                    shaft(
                        x = -0.02, y = 0.34, angle = 0.0, spread = 0.01, width = 0.03, length = 3.0,
                        intensity = 0.9, streaks = 0.2, sway = null, reach = (0.42 + 0.02) * aspect,
                    ),
                    shaft(
                        x = 0.42, y = 0.34, angle = 0.0, spread = 0.01, width = 0.03, length = 3.0,
                        intensity = 0.7, streaks = 0.2, sway = null, spectrum = 0.3,
                    ),
                    shaft(
                        x = 0.42, y = 0.34, angle = PI / 2, spread = 0.01, width = 0.03, length = 3.0,
                        intensity = 0.6, streaks = 0.2, sway = null, spectrum = 0.3,
                    ),
                ),
                fog = LUMIERE_FOG.copy(density = 0.9),
                glare = GlareSpec(0.42, 0.34, 0.05, 0.9, 0.4),
            )
        },
        lineArt = { context ->
            mergeSpecs(
                cubeSplitter(context.aspect * 0.42, 0.34, 0.08),
                scatteredSparks(aspect = context.aspect, count = 12, random = context.random, delay = 0.3),
            )
        },
        region = Region(cx = 0.6, cy = 0.62, w = 0.6, h = 0.44),
        typography = WindowTypography.HORIZONTAL,
        decay = DecaySpec(strength = 1.0, delay = 1.0),
    ),
)

/** 虹扇（l）：色散光扇绕光源缓慢转动。 */
val prismWheel = prism(
    ProfileInput(
        kind = "prism-wheel", label = "虹扇", mood = LumiereMood.LOUD,
        light = rig(
            listOf(0, 1, 2).map { k ->
                shaft(
                    x = 0.5, y = 0.08, angle = PI / 2 + (k - 1) * 0.7, spread = 0.18, width = 0.01,
                    length = 1.1, softness = 0.4, intensity = 0.8, streaks = 0.3, streakFreq = 8.0,
                    core = 0.2, spectrum = 1.0, sway = Oscillation(0.5, 16.0, k / 3.0),
                )
            },
            fog = LUMIERE_FOG.copy(density = 0.9),
            glare = LUMIERE_GLARE.copy(y = 0.08, radius = 0.1, intensity = 1.1, streak = 0.4),
        ),
        lineArt = { context -> mergeSpecs(prismTriangle(context.aspect * 0.5, 0.1, 0.1, alpha = 0.6), prismSparks(context)) },
        typography = WindowTypography.CROSSED,
        decay = DecaySpec(strength = 1.2, delay = 0.8),
    ),
)

/** 虹霓（q）：雨后的光，一道淡淡的虹与霓。 */
val prismDroplet = prism(
    ProfileInput(
        kind = "prism-droplet", label = "虹霓", mood = LumiereMood.QUIET,
        light = rig(
            listOf(
                shaft(
                    x = 0.5, y = 1.2, angle = -PI / 2, spread = 0.55, width = 0.1, length = 1.1,
                    softness = 0.25, intensity = 0.55, streaks = 0.1, core = 0.0, spectrum = 1.0, sway = null,
                ),
            ),
            fog = LUMIERE_FOG.copy(density = 0.7, driftY = 0.02),
            glare = null,
        ),
        lineArt = { context ->
            mergeSpecs(
                rainbowArcs(context.aspect * 0.5, 1.02, 0.62),
                scatteredSparks(aspect = context.aspect, count = 12, random = context.random, delay = 0.3),
            )
        },
        starfall = LUMIERE_STARFALL.copy(rain = 160, rainSpeed = 0.5, rainSpread = 1.6, brightness = 0.8),
        region = Region(cx = 0.5, cy = 0.46, w = 0.72, h = 0.6),
        typography = WindowTypography.VERTICAL,
        decay = DecaySpec(strength = 0.6, delay = 1.6),
    ),
)

/** 扫谱（n）：光谱带像扫描一样沿字行扫过。 */
val prismSweep = prism(
    ProfileInput(
        kind = "prism-sweep", label = "扫谱", mood = LumiereMood.NEUTRAL,
        light = rig(
            listOf(
                shaft(
                    x = 0.5, y = -0.1, angle = PI / 2, spread = 0.08, width = 0.1, length = 1.4,
                    softness = 0.4, intensity = 0.95, streaks = 0.2, core = 0.3, spectrum = 1.0,
                    sway = Oscillation(0.35, 8.0, 0.0),
                ),
            ),
            fog = LUMIERE_FOG.copy(density = 0.9),
            glare = LUMIERE_GLARE.copy(y = -0.05, intensity = 0.6),
        ),
        typography = WindowTypography.HORIZONTAL,
        decay = DecaySpec(strength = 1.0, delay = 1.0),
    ),
)

val PRISM_PROFILES: List<LumiereProfile> = listOf(
    prismSplit, prismBand, prismFringe, prismShard, prismLines,
    prismMerge, prismCube, prismWheel, prismDroplet, prismSweep,
)

// ─── 焦散 ──────────────────────────────────────────────────────────────

private val caustic = familyOf(
    "caustic",
    FamilyDefaults(
        motes = LUMIERE_MOTES.copy(driftY = -0.004, swirl = 0.03, swirlPeriod = 12.0),
        region = Region(cx = 0.5, cy = 0.46, w = 0.72, h = 0.46),
    ),
)

private fun causticSparks(count: Int = 10): (RigContext) -> LineArtSpec = { context ->
    scatteredSparks(aspect = context.aspect, count = count, random = context.random, delay = 0.3)
}

private fun softTop(
    spread: Double = 0.22, width: Double = 0.2, length: Double = 1.4, softness: Double = 0.8,
    intensity: Double = 0.8, streaks: Double = 0.3, core: Double = 0.3,
    pulse: Oscillation? = null,
): BeamSpec = shaft(
    spread = spread, width = width, length = length, softness = softness,
    intensity = intensity, streaks = streaks, core = core, pulse = pulse,
)

private fun water(
    scale: Double = 2.2, speed: Double = 0.35, inBeam: Double = 0.8,
    floor: CausticFloor? = null,
): CausticSpec = CausticSpec(scale = scale, speed = speed, inBeam = inBeam, floor = floor)

/** 池底（q）：顶光落进水里，光柱里是流动的焦散网，池底有一片焦散光斑。 */
val causticPool = caustic(
    ProfileInput(
        kind = "caustic-pool", label = "池底", mood = LumiereMood.QUIET,
        light = rig(
            listOf(softTop()),
            fog = LUMIERE_FOG.copy(density = 0.8, driftY = -0.015, ambient = 0.02),
            glare = LUMIERE_GLARE.copy(intensity = 0.6),
            caustic = water(floor = CausticFloor(0.5, 0.82, 0.42, 0.14, 0.7)),
        ),
        lineArt = { context ->
            LineArtSpec(
                paths = listOf(
                    LinePath(ellipse(context.aspect * 0.5, 0.82, context.aspect * 0.42, 0.14), 0.0014, 0.4, 0.1, 0.6),
                ),
                nodes = causticSparks()(context).nodes,
            )
        },
        typography = WindowTypography.HORIZONTAL,
        decay = DecaySpec(strength = 0.7, delay = 1.4),
    ),
)

/** 杯影（n）：侧光穿过玻璃杯，桌面上投下一片焦散。 */
val causticCup = caustic(
    ProfileInput(
        kind = "caustic-cup", label = "杯影", mood = LumiereMood.NEUTRAL,
        light = rig(
            listOf(
                shaft(
                    x = -0.05, y = 0.3, angle = 0.35, spread = 0.08, width = 0.18, length = 1.6,
                    softness = 0.5, intensity = 0.9, streaks = 0.3, core = 0.4, sway = null,
                ),
            ),
            fog = LUMIERE_FOG.copy(density = 0.8),
            glare = null,
            caustic = water(scale = 3.2, speed = 0.25, inBeam = 0.3, floor = CausticFloor(0.36, 0.8, 0.14, 0.07, 1.1)),
        ),
        lineArt = { context -> mergeSpecs(glassCup(context.aspect * 0.24, 0.52, 0.1, 0.2), causticSparks()(context)) },
        region = Region(cx = 0.62, cy = 0.48, w = 0.56, h = 0.64),
        typography = WindowTypography.VERTICAL,
        decay = DecaySpec(strength = 1.0, delay = 1.0),
    ),
)

/** 涟漪（n）：水面荡开一圈圈同心波纹，光里的焦散随之晃动。 */
val causticRipple = caustic(
    ProfileInput(
        kind = "caustic-ripple", label = "涟漪", mood = LumiereMood.NEUTRAL,
        light = rig(
            listOf(softTop(intensity = 0.75)),
            fog = LUMIERE_FOG.copy(density = 0.8),
            glare = LUMIERE_GLARE.copy(intensity = 0.5),
            caustic = water(scale = 3.0, speed = 0.5, inBeam = 0.6, floor = CausticFloor(0.5, 0.8, 0.34, 0.1, 0.5)),
        ),
        lineArt = { context -> mergeSpecs(ripples(context.aspect * 0.5, 0.8, 0.34, 5), causticSparks()(context)) },
        typography = WindowTypography.CROSSED,
        decay = DecaySpec(strength = 1.0, delay = 1.0),
    ),
)

/** 水面（l）：从水下仰望，水面的光斑与几道斜射下来的光束。 */
val causticSurface = caustic(
    ProfileInput(
        kind = "caustic-surface", label = "水面", mood = LumiereMood.LOUD,
        light = rig(
            listOf(0.2, 0.42, 0.6, 0.8).mapIndexed { i, x ->
                shaft(
                    x = x, y = 0.1, angle = 1.35 + i * 0.06, spread = 0.04, width = 0.05, length = 1.2,
                    softness = 0.6, intensity = 0.7, streaks = 0.5, streakFreq = 6.0, core = 0.5,
                    sway = Oscillation(0.05, 6.0 + i, i * 0.2),
                )
            },
            fog = LUMIERE_FOG.copy(density = 1.1, driftY = -0.02),
            glare = null,
            caustic = water(scale = 2.6, speed = 0.6, inBeam = 0.9, floor = CausticFloor(0.5, 0.06, 0.6, 0.07, 0.9)),
        ),
        lineArt = { context -> mergeSpecs(waterline(context.aspect, 0.1, 0.012, 7), causticSparks(14)(context)) },
        motes = LUMIERE_MOTES.copy(count = 300, driftY = -0.02, swirl = 0.03),
        region = Region(cx = 0.5, cy = 0.58, w = 0.72, h = 0.46),
        typography = WindowTypography.HORIZONTAL,
        decay = DecaySpec(strength = 1.2, delay = 0.8),
    ),
)

/** 戒光（q）：一个圆环的内壁，焦散曲线落在环里。 */
val causticRing = caustic(
    ProfileInput(
        kind = "caustic-ring", label = "戒光", mood = LumiereMood.QUIET,
        light = rig(
            listOf(softTop(spread = 0.14, width = 0.1, intensity = 0.7)),
            fog = LUMIERE_FOG.copy(density = 0.7),
            glare = LUMIERE_GLARE.copy(intensity = 0.5),
            caustic = water(scale = 4.0, speed = 0.2, inBeam = 0.2, floor = CausticFloor(0.5, 0.5, 0.2, 0.36, 0.6)),
        ),
        lineArt = { context ->
            mergeSpecs(
                LineArtSpec(
                    paths = listOf(
                        LinePath(ellipsePath(context.aspect * 0.5, 0.5, 0.36, 0.36), 0.0024, 0.6, 0.0, 0.4),
                        LinePath(ellipsePath(context.aspect * 0.5, 0.5, 0.32, 0.32), 0.0009, 0.3, 0.1, 0.4),
                    ),
                ),
                causticSparks()(context),
            )
        },
        region = Region(cx = 0.5, cy = 0.5, w = 0.4, h = 0.62),
        typography = WindowTypography.VERTICAL,
        decay = DecaySpec(strength = 0.6, delay = 1.6),
    ),
)

/** 聚点（l）：放大镜把光聚成一点，正好落在字上（会聚光束过焦点再散开）。 */
val causticBurn = caustic(
    ProfileInput(
        kind = "caustic-burn", label = "聚点", mood = LumiereMood.LOUD,
        light = rig(
            listOf(
                shaft(
                    x = 0.5, y = 0.2, angle = PI / 2, spread = -0.22, width = 0.2, length = 1.4, softness = 0.5,
                    intensity = 1.2, streaks = 0.3, streakFreq = 5.0, core = 0.6, sway = Oscillation(0.02, 9.0, 0.0),
                ),
                shaft(
                    x = 0.5, y = -0.1, angle = PI / 2, spread = 0.03, width = 0.22, length = 1.0,
                    intensity = 0.4, streaks = 0.4, reach = 0.3, sway = null,
                ),
            ),
            fog = LUMIERE_FOG.copy(density = 1.0),
            glare = GlareSpec(0.5, 0.65, 0.05, 1.1, 0.8),
        ),
        lineArt = { context -> mergeSpecs(magnifier(context.aspect * 0.5, 0.2, 0.1), causticSparks(12)(context)) },
        region = Region(cx = 0.5, cy = 0.66, w = 0.72, h = 0.4),
        typography = WindowTypography.CROSSED,
        burst = BurstSpec(BurstMode.SUNG, density = 0.35, every = 1, offset = 0, size = 3.6, tint = Rgb(1.0, 0.7, 0.45)),
        decay = DecaySpec(strength = 1.3, delay = 0.7),
    ),
)

/** 粼粼（n）：横向的水面反光条纹在字上闪烁。 */
val causticShimmer = caustic(
    ProfileInput(
        kind = "caustic-shimmer", label = "粼粼", mood = LumiereMood.NEUTRAL,
        light = rig(
            listOf(
                shaft(
                    x = -0.05, y = 0.5, angle = 0.02, spread = 0.06, width = 0.5, length = 2.4,
                    softness = 0.4, intensity = 0.8, streaks = 0.2, core = 0.2,
                    gobo = GoboSpec(GoboPattern.BLINDS, frequency = 18.0, duty = 0.35, drift = 0.3), sway = null,
                ),
            ),
            fog = LUMIERE_FOG.copy(density = 0.8),
            glare = null,
            caustic = water(scale = 1.4, speed = 0.8, inBeam = 0.6),
        ),
        lineArt = { context -> mergeSpecs(waterline(context.aspect, 0.86, 0.008, 9), causticSparks()(context)) },
        region = Region(cx = 0.5, cy = 0.5, w = 0.72, h = 0.5),
        typography = WindowTypography.HORIZONTAL,
        decay = DecaySpec(strength = 1.0, delay = 1.0),
    ),
)

/** 晶影（n）：光穿过水晶，投下放射的光斑与一点彩色。 */
val causticCrystal = caustic(
    ProfileInput(
        kind = "caustic-crystal", label = "晶影", mood = LumiereMood.NEUTRAL,
        light = rig(
            listOf(0, 1, 2, 3, 4).map { k ->
                shaft(
                    x = 0.5, y = 0.26, angle = PI / 2 + (k - 2) * 0.45, spread = 0.05, width = 0.01, length = 0.8,
                    softness = 0.5, intensity = 0.6, streaks = 0.3, core = 0.4, spectrum = 0.7,
                    sway = Oscillation(0.05, 12.0, k * 0.15),
                )
            },
            fog = LUMIERE_FOG.copy(density = 0.9),
            glare = LUMIERE_GLARE.copy(x = 0.5, y = 0.26, radius = 0.07, intensity = 1.0, streak = 0.5),
            caustic = water(scale = 3.4, speed = 0.2, inBeam = 0.4, floor = CausticFloor(0.5, 0.8, 0.3, 0.09, 0.5)),
        ),
        lineArt = { context -> mergeSpecs(crystal(context.aspect * 0.5, 0.26, 0.05), causticSparks(14)(context)) },
        region = Region(cx = 0.5, cy = 0.58, w = 0.72, h = 0.44),
        typography = WindowTypography.CROSSED,
        decay = DecaySpec(strength = 1.0, delay = 1.0),
    ),
)

/** 漂流（q）：大尺度的焦散缓慢漂移，几乎静止。 */
val causticDrift = caustic(
    ProfileInput(
        kind = "caustic-drift", label = "漂流", mood = LumiereMood.QUIET,
        light = rig(
            listOf(softTop(spread = 0.4, width = 0.4, intensity = 1.0, softness = 0.95)),
            fog = LUMIERE_FOG.copy(density = 0.8, driftX = 0.004, driftY = 0.0, ambient = 0.03),
            glare = LUMIERE_GLARE.copy(intensity = 0.5),
            caustic = water(scale = 1.0, speed = 0.08, inBeam = 0.8, floor = CausticFloor(0.5, 0.5, 0.5, 0.4, 0.4)),
        ),
        lineArt = causticSparks(8),
        region = Region(cx = 0.5, cy = 0.5, w = 0.72, h = 0.62),
        typography = WindowTypography.VERTICAL,
        decay = DecaySpec(strength = 0.5, delay = 1.8),
    ),
)

/** 骤光（l）：高频闪烁的焦散随鼓点跳动。 */
val causticStorm = caustic(
    ProfileInput(
        kind = "caustic-storm", label = "骤光", mood = LumiereMood.LOUD,
        light = rig(
            listOf(softTop(intensity = 1.0, pulse = Oscillation(0.35, 0.9, 0.0))),
            fog = LUMIERE_FOG.copy(density = 1.1),
            glare = LUMIERE_GLARE.copy(intensity = 0.8),
            caustic = water(scale = 3.0, speed = 1.3, inBeam = 1.0, floor = CausticFloor(0.5, 0.82, 0.5, 0.14, 0.8)),
        ),
        lineArt = { context -> mergeSpecs(ripples(context.aspect * 0.5, 0.82, 0.5, 4), causticSparks(14)(context)) },
        typography = WindowTypography.HORIZONTAL,
        decay = DecaySpec(strength = 1.3, delay = 0.7),
    ),
)

val CAUSTIC_PROFILES: List<LumiereProfile> = listOf(
    causticPool, causticCup, causticRipple, causticSurface, causticRing,
    causticBurn, causticShimmer, causticCrystal, causticDrift, causticStorm,
)

// ─── 光路 ──────────────────────────────────────────────────────────────

private val optics = familyOf(
    "optics",
    FamilyDefaults(
        region = Region(cx = 0.5, cy = 0.74, w = 0.72, h = 0.3),
        heroSize = 0.075,
        motes = LUMIERE_MOTES.copy(count = 180),
    ),
)

private const val AXIS = 0.4

private class Frac(val x: Double, val y: Double)

/** 从 a 到 b（画面比例）的一段光线：细光束，射程正好到 b（b 为 null 时一直延伸）。 */
private fun ray(
    aspect: Double, a: Frac, b: Frac, intensity: Double = 0.9, width: Double = 0.008,
    spread: Double = 0.004, open: Boolean = false,
): BeamSpec {
    val dx = (b.x - a.x) * aspect
    val dy = b.y - a.y
    return BeamSpec(
        x = a.x, y = a.y, angle = atan2(dy, dx), spread = spread, width = width, length = 3.0, softness = 0.6,
        intensity = intensity, streaks = 0.1, streakFreq = 3.0, streakSpeed = 0.05, core = 0.8,
        reach = if (open) null else hypot(dx, dy) + 0.02,
    )
}

/** 同一条路径的线稿（画面比例 → 高度单位）。 */
private fun rayArt(aspect: Double, points: List<Frac>, delay: Double = 0.2): LineArtSpec =
    rayPath(points.map { Vec2(it.x * aspect, it.y) }, LineStyle(delay = delay))

private fun opticsRig(beams: List<BeamSpec>, glare: GlareSpec? = null): LightRig = LightRig(
    beams = beams,
    fog = FogSpec(0.9, 0.2, 2.4, 0.008, -0.04, 0.9, 0.02),
    glare = glare,
)

private fun opticsSparks(context: RigContext): LineArtSpec =
    scatteredSparks(context.aspect, 10, context.random, delay = 0.3, region = listOf(0.05, 0.05, 0.95, 0.6))

/** 会聚（n）：平行光经凸透镜会聚到焦点。 */
val opticsConvex = optics(
    ProfileInput(
        kind = "optics-convex", label = "会聚", mood = LumiereMood.NEUTRAL,
        light = { context ->
            val aspect = context.aspect
            val beams = listOf(0.3, 0.4, 0.5).flatMap { y ->
                listOf(
                    ray(aspect, Frac(-0.02, y), Frac(0.42, y)),
                    ray(aspect, Frac(0.42, y), Frac(0.7, AXIS), open = true),
                )
            }
            opticsRig(beams, GlareSpec(0.7, AXIS, 0.05, 0.9, 0.6))
        },
        lineArt = { context ->
            val aspect = context.aspect
            mergeSpecs(
                lens(aspect * 0.42, AXIS, 0.3, convex = true, aspect = aspect),
                *listOf(0.3, 0.4, 0.5).mapIndexed { i, y ->
                    rayArt(aspect, listOf(Frac(0.02, y), Frac(0.42, y), Frac(0.7, AXIS), Frac(0.92, AXIS + (AXIS - y) * 0.8)), 0.2 + i * 0.08)
                }.toTypedArray(),
                focusMark(aspect * 0.7, AXIS, LineStyle(delay = 0.5)),
                opticsSparks(context),
            )
        },
        typography = WindowTypography.HORIZONTAL,
        decay = DecaySpec(strength = 1.0, delay = 1.0),
    ),
)

/** 发散（q）：凹透镜把平行光打散，虚焦点在透镜前面（虚线）。 */
val opticsConcave = optics(
    ProfileInput(
        kind = "optics-concave", label = "发散", mood = LumiereMood.QUIET,
        light = { context ->
            val aspect = context.aspect
            val beams = listOf(0.32, 0.4, 0.48).flatMap { y ->
                listOf(
                    ray(aspect, Frac(-0.02, y), Frac(0.42, y), intensity = 0.7),
                    ray(aspect, Frac(0.42, y), Frac(0.42 + (0.42 - 0.26), y + (y - AXIS) * 1.6), intensity = 0.7, spread = 0.01, open = true),
                )
            }
            opticsRig(beams)
        },
        lineArt = { context ->
            val aspect = context.aspect
            mergeSpecs(
                lens(aspect * 0.42, AXIS, 0.28, convex = false, aspect = aspect),
                *listOf(0.32, 0.48).mapIndexed { i, y ->
                    mergeSpecs(
                        rayArt(aspect, listOf(Frac(0.02, y), Frac(0.42, y), Frac(0.62, y + (y - AXIS) * 2.2)), 0.2 + i * 0.1),
                        LineArtSpec(
                            paths = listOf(
                                LinePath(
                                    listOf(Vec2(aspect * 0.42, y), Vec2(aspect * 0.26, AXIS)),
                                    0.0009, 0.35, 0.5, 1.0, Pair(0.005, 0.006),
                                ),
                            ),
                        ),
                    )
                }.toTypedArray(),
                focusMark(aspect * 0.26, AXIS, LineStyle(delay = 0.6)),
                opticsSparks(context),
            )
        },
        region = Region(cx = 0.72, cy = 0.56, w = 0.4, h = 0.72),
        typography = WindowTypography.VERTICAL,
        decay = DecaySpec(strength = 0.7, delay = 1.4),
    ),
)

/** 反射（q）：光线打在平面镜上，入射角等于反射角，法线与角标。 */
val opticsMirror = optics(
    ProfileInput(
        kind = "optics-mirror", label = "反射", mood = LumiereMood.QUIET,
        light = { context ->
            val aspect = context.aspect
            opticsRig(
                listOf(
                    ray(aspect, Frac(0.12, 0.08), Frac(0.5, 0.6), intensity = 1.0, width = 0.02),
                    ray(aspect, Frac(0.5, 0.6), Frac(0.88, 0.08), intensity = 0.8, width = 0.02, open = true),
                ),
                GlareSpec(0.5, 0.6, 0.05, 0.8, 0.7),
            )
        },
        lineArt = { context ->
            val aspect = context.aspect
            mergeSpecs(
                mirror(aspect * 0.5, 0.6, 0.6, 0.0),
                rayArt(aspect, listOf(Frac(0.12, 0.08), Frac(0.5, 0.6), Frac(0.88, 0.08))),
                opticsSparks(context),
            )
        },
        region = Region(cx = 0.5, cy = 0.34, w = 0.5, h = 0.36),
        heroSize = 0.07,
        typography = WindowTypography.CROSSED,
        decay = DecaySpec(strength = 0.7, delay = 1.4),
    ),
)

/** 折射（n）：光线穿过介质界面向法线偏折。 */
val opticsRefract = optics(
    ProfileInput(
        kind = "optics-refract", label = "折射", mood = LumiereMood.NEUTRAL,
        light = { context ->
            val aspect = context.aspect
            opticsRig(
                listOf(
                    ray(aspect, Frac(0.18, 0.05), Frac(0.46, 0.5), intensity = 1.0, width = 0.02),
                    ray(aspect, Frac(0.46, 0.5), Frac(0.58, 1.05), intensity = 0.8, width = 0.02, open = true),
                    ray(aspect, Frac(0.46, 0.5), Frac(0.74, 0.05), intensity = 0.3, width = 0.01, open = true),
                ),
                GlareSpec(0.46, 0.5, 0.05, 0.8, 0.8),
            )
        },
        lineArt = { context ->
            val aspect = context.aspect
            mergeSpecs(
                interfaceLine(aspect, 0.5),
                rayArt(aspect, listOf(Frac(0.18, 0.05), Frac(0.46, 0.5), Frac(0.58, 0.98))),
                LineArtSpec(
                    paths = listOf(
                        LinePath(
                            listOf(Vec2(aspect * 0.46, 0.18), Vec2(aspect * 0.46, 0.82)),
                            0.0009, 0.35, 0.4, 1.0, Pair(0.006, 0.006),
                        ),
                    ),
                ),
                opticsSparks(context),
            )
        },
        region = Region(cx = 0.72, cy = 0.3, w = 0.44, h = 0.3),
        heroSize = 0.07,
        typography = WindowTypography.HORIZONTAL,
        decay = DecaySpec(strength = 1.0, delay = 1.0),
    ),
)

/** 光具座（n）：横向光学台上一串透镜与刻度尺，一束光依次穿过。 */
val opticsBench = optics(
    ProfileInput(
        kind = "optics-bench", label = "光具座", mood = LumiereMood.NEUTRAL,
        light = { context ->
            val aspect = context.aspect
            opticsRig(
                listOf(
                    ray(aspect, Frac(-0.02, AXIS), Frac(0.3, AXIS), intensity = 0.8, width = 0.05, spread = 0.01),
                    ray(aspect, Frac(0.3, AXIS), Frac(0.5, AXIS), intensity = 0.9, width = 0.05).copy(spread = -0.06),
                    ray(aspect, Frac(0.5, AXIS), Frac(0.7, AXIS), intensity = 0.9, width = 0.02).copy(spread = 0.06),
                    ray(aspect, Frac(0.7, AXIS), Frac(1.02, AXIS), intensity = 0.7, width = 0.05, open = true),
                ),
                GlareSpec(0.5, AXIS, 0.04, 0.7, 0.6),
            )
        },
        lineArt = { context ->
            val aspect = context.aspect
            mergeSpecs(
                *listOf(0.3, 0.5, 0.7).mapIndexed { i, x ->
                    lens(aspect * x, AXIS, 0.16 + (i % 2) * 0.04, convex = i != 1, aspect = aspect, style = LineStyle(delay = i * 0.1))
                }.toTypedArray(),
                ruler(aspect * 0.06, aspect * 0.94, 0.58, 40, LineStyle(delay = 0.3)),
                opticsSparks(context),
            )
        },
        typography = WindowTypography.HORIZONTAL,
        decay = DecaySpec(strength = 1.0, delay = 1.0),
    ),
)

/** 潜望（n）：光线在两面镜之间折返，从上面拐到下面。 */
val opticsPeriscope = optics(
    ProfileInput(
        kind = "optics-periscope", label = "潜望", mood = LumiereMood.NEUTRAL,
        light = { context ->
            val aspect = context.aspect
            opticsRig(
                listOf(
                    ray(aspect, Frac(1.02, 0.14), Frac(0.3, 0.14), width = 0.02),
                    ray(aspect, Frac(0.3, 0.14), Frac(0.3, 0.84), width = 0.02),
                    ray(aspect, Frac(0.3, 0.84), Frac(1.02, 0.84), intensity = 0.8, width = 0.02, open = true),
                ),
                GlareSpec(0.3, 0.14, 0.04, 0.7, 0.4),
            )
        },
        lineArt = { context ->
            val aspect = context.aspect
            mergeSpecs(
                mirror(aspect * 0.3, 0.14, 0.14, PI / 4),
                mirror(aspect * 0.3, 0.84, 0.14, PI / 4, LineStyle(delay = 0.1)),
                rayArt(aspect, listOf(Frac(0.98, 0.14), Frac(0.3, 0.14), Frac(0.3, 0.84), Frac(0.98, 0.84))),
                opticsSparks(context),
            )
        },
        region = Region(cx = 0.62, cy = 0.49, w = 0.4, h = 0.5),
        typography = WindowTypography.VERTICAL,
        decay = DecaySpec(strength = 0.8, delay = 1.2),
    ),
)

/** 光纤（l）：光在一条弯曲的光纤里全反射前进，从另一头喷出一锥光。 */
val opticsFiber = optics(
    ProfileInput(
        kind = "optics-fiber", label = "光纤", mood = LumiereMood.LOUD,
        light = {
            opticsRig(
                listOf(
                    BeamSpec(
                        x = 0.84, y = 0.2, angle = -0.5, spread = 0.3, width = 0.02, length = 0.9, softness = 0.6,
                        intensity = 1.2, streaks = 0.5, streakFreq = 9.0, streakSpeed = 0.1, core = 0.6,
                        pulse = Oscillation(0.2, 2.3, 0.0),
                    ),
                    BeamSpec(
                        x = 0.84, y = 0.2, angle = -0.5, spread = 0.08, width = 0.02, length = 1.2, softness = 0.5,
                        intensity = 0.9, streaks = 0.2, streakFreq = 3.0, streakSpeed = 0.0, core = 0.8,
                    ),
                ),
                GlareSpec(0.84, 0.2, 0.07, 1.2, 0.8),
            )
        },
        lineArt = { context ->
            val aspect = context.aspect
            mergeSpecs(
                fiber(listOf(Vec2(aspect * 0.04, 0.86), Vec2(aspect * 0.4, 0.95), Vec2(aspect * 0.5, 0.1), Vec2(aspect * 0.84, 0.2)), 0.012),
                opticsSparks(context),
            )
        },
        region = Region(cx = 0.46, cy = 0.52, w = 0.6, h = 0.5),
        typography = WindowTypography.CROSSED,
        burst = BurstSpec(BurstMode.SUNG, density = 0.3, every = 2, offset = 0, size = 3.2, tint = Rgb(0.8, 0.9, 1.0)),
        decay = DecaySpec(strength = 1.3, delay = 0.7),
        starfall = StarfallSpec(stars = 380, opening = 3.0, rain = 60, rainSpeed = 0.3, rainSpread = 0.8, brightness = 1.0),
    ),
)

/** 暗箱（q）：一道光经小孔穿进暗箱（过孔会聚再散开），背面是倒立的像。 */
val opticsPinhole = optics(
    ProfileInput(
        kind = "optics-pinhole", label = "暗箱", mood = LumiereMood.QUIET,
        light = { context ->
            val distance = (0.45 + 0.02) * context.aspect
            opticsRig(
                listOf(
                    BeamSpec(
                        x = -0.02, y = AXIS, angle = 0.0, spread = -kotlin.math.atan(0.15 / distance), width = 0.3,
                        length = 3.0, softness = 0.4, intensity = 0.8, streaks = 0.3, streakFreq = 6.0,
                        streakSpeed = 0.05, core = 0.3, reach = distance + 0.3,
                    ),
                ),
                GlareSpec(0.45, AXIS, 0.03, 1.0, 0.3),
            )
        },
        lineArt = { context ->
            mergeSpecs(pinholeBox(context.aspect * 0.45 + 0.15, AXIS, 0.3, 0.3), opticsSparks(context))
        },
        region = Region(cx = 0.2, cy = 0.52, w = 0.3, h = 0.7),
        heroSize = 0.07,
        typography = WindowTypography.VERTICAL,
        decay = DecaySpec(strength = 0.6, delay = 1.6),
    ),
)

/** 望远（l）：物镜把平行光聚到焦点，目镜再把它变成更细的平行光。 */
val opticsTelescope = optics(
    ProfileInput(
        kind = "optics-telescope", label = "望远", mood = LumiereMood.LOUD,
        light = { context ->
            val aspect = context.aspect
            opticsRig(
                listOf(0.3, 0.5).flatMap { y ->
                    listOf(
                        ray(aspect, Frac(-0.02, y), Frac(0.28, y), width = 0.02),
                        ray(aspect, Frac(0.28, y), Frac(0.62, AXIS)),
                        ray(aspect, Frac(0.72, AXIS + (y - AXIS) * 0.3), Frac(1.02, AXIS + (y - AXIS) * 0.3), intensity = 1.1, width = 0.02, open = true),
                    )
                },
                GlareSpec(0.62, AXIS, 0.05, 1.0, 0.8),
            )
        },
        lineArt = { context ->
            val aspect = context.aspect
            mergeSpecs(
                lens(aspect * 0.28, AXIS, 0.36, convex = true, aspect = aspect),
                lens(aspect * 0.72, AXIS, 0.12, convex = true, aspect = aspect, style = LineStyle(delay = 0.1)),
                *listOf(0.3, 0.5).mapIndexed { i, y ->
                    rayArt(
                        aspect,
                        listOf(
                            Frac(0.02, y), Frac(0.28, y), Frac(0.62, AXIS),
                            Frac(0.72, AXIS - (y - AXIS) * 0.3), Frac(0.98, AXIS - (y - AXIS) * 0.3),
                        ),
                        0.2 + i * 0.1,
                    )
                }.toTypedArray(),
                focusMark(aspect * 0.62, AXIS, LineStyle(delay = 0.5)),
                opticsSparks(context),
            )
        },
        typography = WindowTypography.HORIZONTAL,
        burst = BurstSpec(BurstMode.SUNG, density = 0.25, every = 2, offset = 1, size = 3.2, tint = Rgb(1.0, 0.8, 0.55)),
        decay = DecaySpec(strength = 1.2, delay = 0.8),
    ),
)

/** 追迹（l）：几条光线在画面里反复折射，织成一张网。 */
val opticsRaytrace = optics(
    ProfileInput(
        kind = "optics-raytrace", label = "追迹", mood = LumiereMood.LOUD,
        light = { context ->
            val aspect = context.aspect
            val points = (0 until 7).map { i -> Frac(0.05 + (i / 6.0) * 0.9, 0.1 + context.random() * 0.55) }
            val beams = (0 until 6).map { i ->
                ray(aspect, points[i], points[i + 1], intensity = 0.8, width = 0.012)
            }
            opticsRig(beams, GlareSpec(points[0].x, points[0].y, 0.05, 0.9, 0.6))
        },
        lineArt = { context ->
            val aspect = context.aspect
            val specs = (0 until 4).map { k ->
                val points = (0 until 6).map { i -> Frac(0.05 + (i / 5.0) * 0.9, 0.08 + context.random() * 0.6) }
                rayArt(aspect, points, 0.1 + k * 0.1)
            }
            mergeSpecs(
                *specs.toTypedArray(),
                scatteredSparks(aspect = aspect, count = 16, random = context.random, delay = 0.3),
            )
        },
        typography = WindowTypography.CROSSED,
        decay = DecaySpec(strength = 1.3, delay = 0.7),
    ),
)

val OPTICS_PROFILES: List<LumiereProfile> = listOf(
    opticsConvex, opticsConcave, opticsMirror, opticsRefract, opticsBench,
    opticsPeriscope, opticsFiber, opticsPinhole, opticsTelescope, opticsRaytrace,
)
