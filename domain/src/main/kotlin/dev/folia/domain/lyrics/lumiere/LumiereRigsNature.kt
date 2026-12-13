package dev.folia.domain.lyrics.lumiere

import kotlin.math.PI
import kotlin.math.abs

/**
 * 上游 `rigs/wave.ts`、`rigs/botany.ts` 的 Kotlin 移植：衍射族与叶脉族，各 10 个光位。
 */

// ─── 衍射 ──────────────────────────────────────────────────────────────

private val wave = familyOf("wave", FamilyDefaults(starfall = LUMIERE_STARFALL.copy(rain = 40)))

private fun waveSparks(context: RigContext): LineArtSpec =
    scatteredSparks(context.aspect, 12, context.random, delay = 0.3)

private fun fringes(spec: WaveSpec): WaveSpec = spec

/** 双缝（n）：顶光穿过挡板上的两道缝，下方屏上是明暗相间的干涉条纹。 */
val waveSlits = wave(
    ProfileInput(
        kind = "wave-slits", label = "双缝", mood = LumiereMood.NEUTRAL,
        light = rig(
            listOf(shaft(spread = 0.05, width = 0.04, length = 0.6, intensity = 0.9)),
            fog = LUMIERE_FOG.copy(density = 0.9),
            glare = LUMIERE_GLARE,
            wave = fringes(WaveSpec(WaveMode.SLITS, cx = 0.5, cy = 0.72, radius = 0.3, frequency = 5.0, speed = 0.4, strength = 0.55)),
        ),
        lineArt = { context ->
            mergeSpecs(
                slitBarrier(context.aspect * 0.5, 0.3, context.aspect * 0.5, gap = 0.012, separation = 0.08),
                viewfinderFrame(aspect = context.aspect, left = 0.2, top = 0.52, right = 0.8, bottom = 0.92, delay = 0.2, alpha = 0.28),
                waveSparks(context),
            )
        },
        region = Region(cx = 0.5, cy = 0.5, w = 0.72, h = 0.5),
        typography = WindowTypography.CROSSED,
        decay = DecaySpec(strength = 1.0, delay = 1.0),
    ),
)

/** 牛顿环（q）：一圈圈明暗相间的同心环，字在环心。 */
val waveNewton = wave(
    ProfileInput(
        kind = "wave-newton", label = "牛顿环", mood = LumiereMood.QUIET,
        light = rig(
            listOf(shaft(spread = 0.06, width = 0.04, length = 0.6, intensity = 0.6)),
            fog = LUMIERE_FOG.copy(density = 0.7),
            glare = LUMIERE_GLARE.copy(intensity = 0.5),
            wave = fringes(WaveSpec(WaveMode.RINGS, cx = 0.5, cy = 0.5, radius = 0.4, frequency = 5.0, speed = 0.3, strength = 0.5, shield = 0.75)),
        ),
        lineArt = { context -> mergeDiagrams(rings(context.aspect * 0.5, 0.5, 0.4, 6), waveSparks(context)) },
        region = Region(cx = 0.5, cy = 0.5, w = 0.4, h = 0.62),
        typography = WindowTypography.VERTICAL,
        decay = DecaySpec(strength = 0.6, delay = 1.6),
    ),
)

/** 艾里斑（q）：一个点光源的衍射亮斑与一圈圈淡淡的外环。 */
val waveAiry = wave(
    ProfileInput(
        kind = "wave-airy", label = "艾里斑", mood = LumiereMood.QUIET,
        light = rig(
            listOf(shaft(x = 0.5, y = -0.05, spread = 0.02, width = 0.01, length = 0.6, intensity = 0.5, reach = 0.4)),
            fog = LUMIERE_FOG.copy(density = 0.6),
            glare = GlareSpec(0.5, 0.4, 0.04, 1.0, 0.4),
            wave = fringes(WaveSpec(WaveMode.AIRY, cx = 0.5, cy = 0.4, radius = 0.3, frequency = 3.0, speed = 0.0, strength = 0.7)),
        ),
        lineArt = { context ->
            mergeDiagrams(rings(context.aspect * 0.5, 0.4, 0.3, 4, LineStyle(alpha = 0.3)), waveSparks(context))
        },
        region = Region(cx = 0.5, cy = 0.72, w = 0.72, h = 0.36),
        typography = WindowTypography.HORIZONTAL,
        decay = DecaySpec(strength = 0.6, delay = 1.6),
    ),
)

/** 光栅（n）：一束光打到光栅上，下面分出几级带彩边的衍射光。 */
val waveGrating = wave(
    ProfileInput(
        kind = "wave-grating", label = "光栅", mood = LumiereMood.NEUTRAL,
        light = rig(
            listOf(
                shaft(spread = 0.01, width = 0.03, length = 2.0, intensity = 0.9, reach = 0.32, sway = null),
            ) + (-2..2).map { k ->
                shaft(
                    y = 0.3, angle = PI / 2 + k * 0.32, spread = 0.02, width = 0.02, length = 1.2,
                    intensity = 0.8 - abs(k) * 0.15, streaks = 0.2, core = 0.6,
                    spectrum = if (k == 0) 0.0 else 0.8, sway = null,
                )
            },
            fog = LUMIERE_FOG.copy(density = 0.9),
            glare = LUMIERE_GLARE.copy(y = 0.3, radius = 0.05, intensity = 0.9, streak = 0.6),
        ),
        lineArt = { context ->
            mergeDiagrams(grating(context.aspect * 0.5, 0.3, context.aspect * 0.4, 16), waveSparks(context))
        },
        region = Region(cx = 0.5, cy = 0.7, w = 0.72, h = 0.38),
        typography = WindowTypography.HORIZONTAL,
        decay = DecaySpec(strength = 1.0, delay = 1.0),
    ),
)

/** 波叠（l）：两个点源的圆波相互干涉，明暗的双曲线条纹。 */
val waveSources = wave(
    ProfileInput(
        kind = "wave-sources", label = "波叠", mood = LumiereMood.LOUD,
        light = rig(
            listOf(shaft(spread = 0.15, intensity = 0.4)),
            fog = LUMIERE_FOG.copy(density = 0.8),
            glare = LUMIERE_GLARE.copy(intensity = 0.5),
            wave = fringes(
                WaveSpec(WaveMode.SOURCES, cx = 0.5, cy = 0.5, radius = 0.46, frequency = 4.0, speed = 1.2, strength = 0.6, separation = 0.14),
            ),
        ),
        lineArt = { context -> mergeDiagrams(twoSources(context.aspect * 0.5, 0.5, 0.14, 0.3), waveSparks(context)) },
        typography = WindowTypography.CROSSED,
        burst = BurstSpec(BurstMode.SUNG, density = 0.3, every = 2, offset = 0, size = 3.2, tint = Rgb(0.85, 0.9, 1.0)),
        decay = DecaySpec(strength = 1.3, delay = 0.7),
    ),
)

/** 莫尔（n）：两层细光栅错开一点角度，叠出缓慢流动的莫尔光纹。 */
val waveMoire = wave(
    ProfileInput(
        kind = "wave-moire", label = "莫尔", mood = LumiereMood.NEUTRAL,
        light = rig(
            listOf(
                shaft(
                    spread = 0.2, width = 0.3, length = 1.3, softness = 0.6, intensity = 0.6,
                    streaks = 0.0, core = 0.2,
                    gobo = GoboSpec(GoboPattern.BLINDS, 22.0, 0.5, 0.02), sway = null,
                ),
                shaft(
                    angle = PI / 2 + 0.06, spread = 0.2, width = 0.3, length = 1.3, softness = 0.6, intensity = 0.6,
                    streaks = 0.0, core = 0.2,
                    gobo = GoboSpec(GoboPattern.BLINDS, 23.0, 0.5, -0.02),
                    sway = Oscillation(0.03, 14.0, 0.0),
                ),
            ),
            fog = LUMIERE_FOG.copy(density = 0.8),
            glare = LUMIERE_GLARE.copy(intensity = 0.5),
        ),
        lineArt = { context -> mergeDiagrams(moire(context.aspect * 0.5, 0.32, 0.4, 24, 0.08), waveSparks(context)) },
        typography = WindowTypography.HORIZONTAL,
        decay = DecaySpec(strength = 1.0, delay = 1.0),
    ),
)

/** 薄膜（q）：肥皂泡一样流动的虹彩。 */
val waveFilm = wave(
    ProfileInput(
        kind = "wave-film", label = "薄膜", mood = LumiereMood.QUIET,
        light = rig(
            listOf(
                shaft(
                    spread = 0.4, width = 0.3, length = 1.2, softness = 0.95, intensity = 0.45,
                    streaks = 0.6, streakFreq = 3.0, streakSpeed = 0.2, core = 0.2, spectrum = 1.0,
                    sway = Oscillation(0.15, 13.0, 0.0),
                ),
            ),
            fog = LUMIERE_FOG.copy(density = 0.7),
            glare = null,
            wave = fringes(WaveSpec(WaveMode.RINGS, cx = 0.5, cy = 0.4, radius = 0.3, frequency = 1.6, speed = 0.6, strength = 0.25)),
        ),
        lineArt = { context ->
            mergeDiagrams(
                LineArtSpec(
                    paths = listOf(
                        LinePath(ellipsePath(context.aspect * 0.5, 0.4, 0.3, 0.3), 0.0016, 0.45),
                        LinePath(ellipsePath(context.aspect * 0.5 - 0.08, 0.3, 0.06, 0.06), 0.001, 0.3, 0.2),
                    ),
                ),
                waveSparks(context),
            )
        },
        region = Region(cx = 0.5, cy = 0.5, w = 0.4, h = 0.62),
        typography = WindowTypography.VERTICAL,
        decay = DecaySpec(strength = 0.6, delay = 1.6),
    ),
)

/** 偏振（n）：两片偏振片一转，透过来的光一明一暗地呼吸。 */
val wavePolar = wave(
    ProfileInput(
        kind = "wave-polar", label = "偏振", mood = LumiereMood.NEUTRAL,
        // 第一束穿过第一片、走到第二片；第二束从第二片出发，随偏振片转动一明一暗（按画幅比例定位）。
        light = { context ->
            val aspect = context.aspect
            val second = aspect * 0.5 + 0.12
            rig(
                listOf(
                    shaft(
                        x = -0.02, y = 0.36, angle = 0.0, spread = 0.02, width = 0.14, length = 3.0,
                        intensity = 0.8, streaks = 0.2, core = 0.4, reach = second + 0.02 * aspect, sway = null,
                    ),
                    shaft(
                        x = second / aspect, y = 0.36, angle = 0.0, spread = 0.02, width = 0.14, length = 3.0,
                        intensity = 0.7, streaks = 0.2, core = 0.4, sway = null,
                        pulse = Oscillation(0.9, 6.0, 0.0),
                    ),
                ),
                fog = LUMIERE_FOG.copy(density = 0.8),
                glare = null,
            )(context)
        },
        lineArt = { context ->
            mergeDiagrams(polarizers(context.aspect * 0.5, 0.36, 0.1, 0.24, PI / 3), waveSparks(context))
        },
        region = Region(cx = 0.5, cy = 0.7, w = 0.72, h = 0.36),
        typography = WindowTypography.HORIZONTAL,
        decay = DecaySpec(strength = 1.0, delay = 1.0),
    ),
)

/** 驻波（l）：字行上方几条驻波一样的光线，随节拍一起振动。 */
val waveStanding = wave(
    ProfileInput(
        kind = "wave-standing", label = "驻波", mood = LumiereMood.LOUD,
        light = rig(
            listOf(0.26, 0.34, 0.42).mapIndexed { i, y ->
                shaft(
                    x = -0.02, y = y, angle = 0.0, spread = 0.004, width = 0.01, length = 3.0,
                    intensity = 0.7, streaks = 0.6, streakFreq = 4.0, core = 0.8, sway = null,
                    pulse = Oscillation(0.6, 1.2, i / 3.0),
                )
            },
            fog = LUMIERE_FOG.copy(density = 0.9),
            glare = null,
        ),
        lineArt = { context ->
            mergeDiagrams(standingWave(context.aspect * 0.08, context.aspect * 0.92, 0.34, 0.07, 6), waveSparks(context))
        },
        typography = WindowTypography.CROSSED,
        decay = DecaySpec(strength = 1.3, delay = 0.7),
    ),
)

/** 全息（l）：字像一张全息片，细密的斜纹与流动的虹彩。 */
val waveHolo = wave(
    ProfileInput(
        kind = "wave-holo", label = "全息", mood = LumiereMood.LOUD,
        light = rig(
            listOf(
                shaft(
                    spread = 0.3, width = 0.3, length = 1.3, softness = 0.8, intensity = 0.8,
                    streaks = 0.3, core = 0.3, spectrum = 0.8,
                    gobo = GoboSpec(GoboPattern.LATTICE, 24.0, 0.7, 0.15),
                    sway = Oscillation(0.1, 10.0, 0.0),
                ),
            ),
            fog = LUMIERE_FOG.copy(density = 0.8),
            glare = LUMIERE_GLARE.copy(intensity = 0.6),
            wave = fringes(WaveSpec(WaveMode.RINGS, cx = 0.5, cy = 0.5, radius = 0.5, frequency = 8.0, speed = 1.0, strength = 0.15)),
        ),
        lineArt = { context ->
            mergeDiagrams(
                gridPanel(context.aspect * 0.3, 0.15, context.aspect * 0.4, 0.7, 6, 8, diagonal = true, style = LineStyle(alpha = 0.3)),
                waveSparks(context),
            )
        },
        region = Region(cx = 0.5, cy = 0.5, w = 0.4, h = 0.62),
        typography = WindowTypography.VERTICAL,
        decay = DecaySpec(strength = 1.3, delay = 0.7),
    ),
)

val WAVE_PROFILES: List<LumiereProfile> = listOf(
    waveSlits, waveNewton, waveAiry, waveGrating, waveSources,
    waveMoire, waveFilm, wavePolar, waveStanding, waveHolo,
)

// ─── 叶脉 ──────────────────────────────────────────────────────────────

/** 萌芽（q）：参考图底部的那株嫩叶，光柱正落在茎上。 */
val botanySprout = LumiereProfile(
    kind = "botany-sprout",
    label = "萌芽",
    family = "botany",
    mood = LumiereMood.QUIET,
    light = {
        LightRig(
            beams = listOf(
                BeamSpec(
                    x = 0.5, y = -0.05, angle = PI / 2, spread = 0.075, width = 0.07, length = 1.2,
                    softness = 0.7, intensity = 0.95, streaks = 0.5, streakFreq = 6.0, streakSpeed = 0.06, core = 0.7,
                    sway = Oscillation(0.008, 15.0, 0.2),
                ),
                BeamSpec(
                    x = 0.5, y = -0.05, angle = PI / 2, spread = 0.26, length = 0.75,
                    softness = 0.95, intensity = 0.42, streaks = 0.85, streakFreq = 30.0, streakSpeed = 0.04, core = 0.3,
                ),
            ),
            fog = FogSpec(density = 0.9, tyndallBase = 0.14, scale = 2.0, driftX = -0.006, driftY = -0.03, warp = 1.1, ambient = 0.025),
            glare = GlareSpec(0.5, -0.01, 0.1, 0.9, 0.35),
        )
    },
    motes = MotesSpec(
        count = 200, sizeMin = 0.004, sizeMax = 0.011, driftX = -0.003, driftY = -0.012,
        swirl = 0.018, swirlPeriod = 11.0, twinkle = 0.55, ambient = 0.012, gain = 1.2,
    ),
    front = MotesSpec(
        count = 6, sizeMin = 0.05, sizeMax = 0.12, driftX = -0.004, driftY = -0.002,
        swirl = 0.01, swirlPeriod = 16.0, twinkle = 0.2, ambient = 0.015, gain = 0.25,
    ),
    lineArt = { context ->
        mergeSpecs(
            sprout(cx = context.aspect * 0.5, baseY = 0.78, size = 0.22, alpha = 1.0),
            protractorHalo(cx = context.aspect * 0.5, cy = 0.02, radius = 0.22, alpha = 0.35, delay = 0.2),
            viewfinderFrame(aspect = context.aspect, left = 0.07, top = 0.22, right = 0.93, bottom = 0.8, delay = 0.25, alpha = 0.22),
            scatteredSparks(aspect = context.aspect, count = 12, random = context.random, delay = 0.35, region = listOf(0.2, 0.3, 0.8, 0.9)),
        )
    },
    // 竖排为主：当前行竖在光柱里，像茎一样从叶上长出来。
    region = Region(cx = 0.5, cy = 0.44, w = 0.72, h = 0.6),
    heroSize = 0.08,
    // 光柱窄，背景碎片小一点。
    echo = EchoSpec(size = 0.28),
    typography = WindowTypography.VERTICAL,
    decay = DecaySpec(strength = 0.75, delay = 1.2),
    starfall = StarfallSpec(stars = 300, opening = 3.6, rain = 50, rainSpeed = 0.16, rainSpread = 0.25, brightness = 0.85),
    camera = LumiereCameraSpec(push = 0.03, driftX = 0.0, driftY = 0.004),
)

private val botany = familyOf(
    "botany",
    FamilyDefaults(
        motes = LUMIERE_MOTES.copy(count = 220, driftY = -0.012),
        // 叶、蕨、花、藤的线稿是这一族的主角。
        artGain = 1.7,
        starfall = LUMIERE_STARFALL.copy(rain = 40),
    ),
)

private fun botanySparks(context: RigContext): LineArtSpec =
    scatteredSparks(context.aspect, 12, context.random, delay = 0.3)

/** 叶脉（n）：一片大叶斜在画面上，脉络被斜光一段段点亮。 */
val botanyVeins = botany(
    ProfileInput(
        kind = "botany-veins", label = "叶脉", mood = LumiereMood.NEUTRAL,
        light = rig(
            listOf(shaft(x = 0.15, y = -0.05, angle = 1.1, spread = 0.12, width = 0.12, length = 1.4, intensity = 0.9, streaks = 0.5, streakFreq = 6.0)),
            fog = LUMIERE_FOG.copy(density = 0.9),
            glare = LUMIERE_GLARE.copy(x = 0.15, y = -0.02, radius = 0.14, intensity = 0.8),
        ),
        lineArt = { context -> mergeDiagrams(bigLeaf(context.aspect * 0.52, 0.42, 0.62, -0.45), botanySparks(context)) },
        region = Region(cx = 0.5, cy = 0.72, w = 0.72, h = 0.36),
        typography = WindowTypography.HORIZONTAL,
        decay = DecaySpec(strength = 1.0, delay = 1.0),
    ),
)

/** 林冠（l）：仰视树冠，几道光从叶间射下。 */
val botanyCanopy = botany(
    ProfileInput(
        kind = "botany-canopy", label = "林冠", mood = LumiereMood.LOUD,
        light = rig(
            listOf(0.25, 0.48, 0.7).mapIndexed { i, x ->
                shaft(
                    x = x, y = -0.05, angle = 1.45 + i * 0.1, spread = 0.08, width = 0.08, length = 1.3,
                    softness = 0.6, intensity = 0.85, streaks = 0.5, streakFreq = 6.0,
                    gobo = GoboSpec(GoboPattern.LEAVES, 9.0, 0.5, 0.14),
                    sway = Oscillation(0.03, 6.0 + i, i * 0.3),
                )
            },
            fog = LUMIERE_FOG.copy(density = 1.1, driftX = 0.008),
            glare = null,
        ),
        lineArt = { context ->
            mergeDiagrams(
                canopy(context.aspect, context.random),
                scatteredSparks(context.aspect, 16, context.random, delay = 0.3),
            )
        },
        motes = LUMIERE_MOTES.copy(count = 300, driftX = 0.008, driftY = 0.006, swirl = 0.03),
        typography = WindowTypography.CROSSED,
        decay = DecaySpec(strength = 1.2, delay = 0.8),
        starfall = LUMIERE_STARFALL.copy(rain = 90, rainSpread = 1.2),
    ),
)

/** 蕨卷（n）：一枝蕨叶卷曲着，随唱缓缓展开。 */
val botanyFern = botany(
    ProfileInput(
        kind = "botany-fern", label = "蕨卷", mood = LumiereMood.NEUTRAL,
        light = rig(listOf(shaft(x = 0.3, spread = 0.08, intensity = 0.85), fan(x = 0.3, intensity = 0.2))),
        lineArt = { context -> mergeDiagrams(fernCurl(context.aspect * 0.28, 0.42, 0.16), botanySparks(context)) },
        region = Region(cx = 0.62, cy = 0.5, w = 0.5, h = 0.62),
        typography = WindowTypography.VERTICAL,
        decay = DecaySpec(strength = 0.8, delay = 1.2),
    ),
)

/** 种子（q）：一道光落在一粒种子上，根须往下长。 */
val botanySeed = botany(
    ProfileInput(
        kind = "botany-seed", label = "种子", mood = LumiereMood.QUIET,
        light = rig(
            listOf(shaft(spread = 0.04, width = 0.02, length = 1.2, intensity = 0.8, core = 0.9)),
            fog = LUMIERE_FOG.copy(density = 0.7, ambient = 0.02),
            glare = LUMIERE_GLARE.copy(intensity = 0.6),
        ),
        lineArt = { context ->
            mergeDiagrams(
                seedRoots(context.aspect * 0.5, 0.7, context.random),
                scatteredSparks(context.aspect, 10, context.random, delay = 0.3),
            )
        },
        region = Region(cx = 0.5, cy = 0.38, w = 0.72, h = 0.4),
        typography = WindowTypography.HORIZONTAL,
        decay = DecaySpec(strength = 0.6, delay = 1.6),
    ),
)

/** 绽放（l）：以光点为中心，花瓣线稿一片片打开。 */
val botanyBloom = botany(
    ProfileInput(
        kind = "botany-bloom", label = "绽放", mood = LumiereMood.LOUD,
        light = rig(
            (0 until 6).map { k ->
                shaft(
                    x = 0.5, y = 0.42, angle = (k / 6.0) * PI * 2 + 0.26, spread = 0.12, width = 0.01,
                    length = 0.6, softness = 0.7, intensity = 0.55, streaks = 0.5, streakFreq = 7.0, core = 0.4,
                    reach = 0.45, sway = Oscillation(0.05, 10.0, k / 6.0),
                )
            },
            fog = LUMIERE_FOG.copy(density = 0.9),
            glare = GlareSpec(0.5, 0.42, 0.1, 1.2, 0.4),
        ),
        lineArt = { context -> mergeDiagrams(bloom(context.aspect * 0.5, 0.42, 0.2, 8), botanySparks(context)) },
        typography = WindowTypography.CROSSED,
        burst = BurstSpec(BurstMode.SWEEP, density = 0.5, every = 3, offset = 1, size = 3.0, tint = Rgb(1.0, 0.8, 0.7)),
        decay = DecaySpec(strength = 1.2, delay = 0.8),
    ),
)

/** 藤旋（n）：藤蔓螺旋着向光攀升。 */
val botanyVine = botany(
    ProfileInput(
        kind = "botany-vine", label = "藤旋", mood = LumiereMood.NEUTRAL,
        light = rig(
            listOf(shaft(x = 0.72, spread = 0.07, intensity = 0.9), fan(x = 0.72, intensity = 0.2)),
            glare = LUMIERE_GLARE.copy(x = 0.72),
        ),
        lineArt = { context -> mergeDiagrams(vine(context.aspect * 0.72, 1.02, 0.08, 0.05, 4), botanySparks(context)) },
        region = Region(cx = 0.36, cy = 0.5, w = 0.5, h = 0.62),
        typography = WindowTypography.VERTICAL,
        decay = DecaySpec(strength = 1.0, delay = 1.0),
    ),
)

/** 叶绿（q）：显微镜视野里，叶绿体的小圆点在光里发亮。 */
val botanyChloro = botany(
    ProfileInput(
        kind = "botany-chloro", label = "叶绿", mood = LumiereMood.QUIET,
        light = rig(
            listOf(shaft(spread = 0.2, width = 0.3, softness = 0.9, intensity = 0.6, core = 0.3)),
            fog = LUMIERE_FOG.copy(density = 0.7),
            glare = null,
            caustic = CausticSpec(
                scale = 6.0, speed = 0.12, inBeam = 0.3,
                floor = CausticFloor(0.5, 0.45, 0.2, 0.36, 0.35),
            ),
        ),
        lineArt = { context ->
            mergeDiagrams(
                cells(context.aspect * 0.5, 0.45, 0.36, context.random, 22),
                scatteredSparks(context.aspect, 8, context.random, delay = 0.3),
            )
        },
        region = Region(cx = 0.5, cy = 0.5, w = 0.5, h = 0.5),
        typography = WindowTypography.CROSSED,
        decay = DecaySpec(strength = 0.6, delay = 1.6),
    ),
)

/** 光合式（n）：分子结构的线稿与量角器光环，致敬参考图里的化学式。 */
val botanyFormula = botany(
    ProfileInput(
        kind = "botany-formula", label = "光合式", mood = LumiereMood.NEUTRAL,
        light = rig(listOf(shaft(), fan())),
        lineArt = { context ->
            mergeDiagrams(
                molecule(context.aspect * 0.24, 0.3, 0.06),
                molecule(context.aspect * 0.78, 0.74, 0.05, LineStyle(delay = 0.2)),
                protractorHalo(cx = context.aspect * 0.5, cy = 0.03, radius = 0.28, alpha = 0.5),
                botanySparks(context),
            )
        },
        typography = WindowTypography.HORIZONTAL,
        decay = DecaySpec(strength = 1.0, delay = 1.0),
    ),
)

/** 花粉（l）：斜光里漂着大颗的花粉粒子。 */
val botanyPollen = botany(
    ProfileInput(
        kind = "botany-pollen", label = "花粉", mood = LumiereMood.LOUD,
        light = rig(
            listOf(
                shaft(x = 0.2, y = -0.05, angle = 1.15, spread = 0.14, width = 0.16, length = 1.5, intensity = 1.0, streaks = 0.5),
                fan(x = 0.2, angle = 1.15, intensity = 0.3),
            ),
            fog = LUMIERE_FOG.copy(density = 1.0, driftX = 0.012, driftY = -0.01),
            glare = LUMIERE_GLARE.copy(x = 0.2, y = 0.0),
        ),
        lineArt = { context -> botanySparks(context) },
        motes = MotesSpec(
            count = 360, sizeMin = 0.006, sizeMax = 0.022, driftX = 0.012, driftY = -0.006,
            swirl = 0.04, swirlPeriod = 10.0, twinkle = 0.4, ambient = 0.02, gain = 1.6,
        ),
        typography = WindowTypography.HORIZONTAL,
        decay = DecaySpec(strength = 1.2, delay = 0.8),
    ),
)

val BOTANY_PROFILES: List<LumiereProfile> = listOf(
    botanySprout, botanyVeins, botanyCanopy, botanyFern, botanySeed,
    botanyBloom, botanyVine, botanyChloro, botanyFormula, botanyPollen,
)
