package dev.folia.domain.lyrics.lumiere

import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin

/**
 * 上游 `rigs/astral.ts`、`rigs/stage.ts`、`rigs/motes.ts` 的 Kotlin 移植：星象族、追光族、萤尘族，各 10 个光位。
 */

// ─── 星象 ──────────────────────────────────────────────────────────────

private val astral = familyOf(
    "astral",
    FamilyDefaults(
        starfall = LUMIERE_STARFALL.copy(stars = 620, rain = 20, brightness = 1.1),
        motes = LUMIERE_MOTES.copy(count = 160),
        // 轨道、星轨、星座、浑天仪的线稿是这一族的主角。
        artGain = 2.0,
    ),
)

private fun astralSparks(context: RigContext): LineArtSpec =
    scatteredSparks(context.aspect, 20, context.random, delay = 0.3)

/** 从圆盘 (cx, cy, r) 的边缘向外放射的一圈光束（日冕、日食）。 */
private fun radial(
    cx: Double, cy: Double, r: Double, aspect: Double, count: Int,
    length: Double = 0.35, intensity: Double = 0.7,
): List<BeamSpec> = (0 until count).map { k ->
    val angle = k.toDouble() / count * PI * 2 + 0.3
    shaft(
        x = cx + cos(angle) * r / aspect, y = cy + sin(angle) * r, angle = angle,
        spread = 0.14, width = 0.04, length = length, softness = 0.8,
        intensity = intensity, streaks = 0.7, streakFreq = 12.0, core = 0.3,
        sway = Oscillation(0.04, 9.0 + k, k.toDouble() / count),
    )
}

/** 日食（l）：黑盘周围一圈日冕光，边上一颗贝利珠闪光。 */
val astralEclipse = astral(
    ProfileInput(
        kind = "astral-eclipse", label = "日食", mood = LumiereMood.LOUD,
        light = { context ->
            val aspect = context.aspect
            LightRig(
                beams = radial(0.5, 0.34, 0.13, aspect, 6),
                fog = FogSpec(0.8, 0.2, 2.4, 0.004, -0.01, 0.9, 0.02),
                glare = GlareSpec(0.5 + 0.13 * cos(-0.8) / aspect, 0.34 + 0.13 * sin(-0.8), 0.05, 1.3, 0.9),
            )
        },
        lineArt = { context ->
            mergeDiagrams(corona(context.aspect * 0.5, 0.34, 0.13, context.random), astralSparks(context))
        },
        region = Region(cx = 0.5, cy = 0.7, w = 0.72, h = 0.4),
        typography = WindowTypography.CROSSED,
        burst = BurstSpec(BurstMode.SUNG, density = 0.35, every = 1, offset = 0, size = 3.6, tint = Rgb(1.0, 0.6, 0.45)),
        decay = DecaySpec(strength = 1.3, delay = 0.7),
    ),
)

/** 轨道（q）：同心的椭圆轨道，行星光点在上面。 */
val astralOrbit = astral(
    ProfileInput(
        kind = "astral-orbit", label = "轨道", mood = LumiereMood.QUIET,
        light = rig(
            listOf(shaft(spread = 0.05, intensity = 0.45, reach = 0.4)),
            fog = LUMIERE_FOG.copy(density = 0.6, ambient = 0.015),
            glare = GlareSpec(0.5, 0.42, 0.05, 1.0, 0.5),
        ),
        lineArt = { context ->
            mergeDiagrams(
                orbits(context.aspect * 0.5, 0.42, listOf(0.12, 0.2, 0.3, 0.42), -0.18, 0.34, context.random),
                astralSparks(context),
            )
        },
        region = Region(cx = 0.5, cy = 0.74, w = 0.72, h = 0.32),
        typography = WindowTypography.HORIZONTAL,
        decay = DecaySpec(strength = 0.6, delay = 1.6),
    ),
)

/** 星轨（q）：绕着天极缓慢旋转的一圈圈星轨。 */
val astralTrail = astral(
    ProfileInput(
        kind = "astral-trail", label = "星轨", mood = LumiereMood.QUIET,
        light = rig(
            listOf(shaft(x = 0.72, spread = 0.04, intensity = 0.35)),
            fog = LUMIERE_FOG.copy(density = 0.5, ambient = 0.01),
            glare = null,
        ),
        lineArt = { context ->
            mergeDiagrams(starTrails(context.aspect * 0.72, 0.12, context.random, 60, 0.9))
        },
        region = Region(cx = 0.36, cy = 0.54, w = 0.44, h = 0.6),
        typography = WindowTypography.VERTICAL,
        decay = DecaySpec(strength = 0.5, delay = 1.8),
    ),
)

/** 六分仪（n）：刻度弧、两条半径与一条对准太阳的视线。 */
val astralSextant = astral(
    ProfileInput(
        kind = "astral-sextant", label = "六分仪", mood = LumiereMood.NEUTRAL,
        light = rig(
            listOf(shaft(x = 0.85, y = -0.05, angle = 2.2, spread = 0.05, width = 0.03, length = 1.4, intensity = 0.9)),
            fog = LUMIERE_FOG.copy(density = 0.8),
            glare = LUMIERE_GLARE.copy(x = 0.85, y = -0.02),
        ),
        lineArt = { context -> mergeDiagrams(sextant(context.aspect * 0.4, 0.14, 0.32), astralSparks(context)) },
        region = Region(cx = 0.52, cy = 0.66, w = 0.72, h = 0.4),
        typography = WindowTypography.HORIZONTAL,
        decay = DecaySpec(strength = 1.0, delay = 1.0),
    ),
)

/** 星座（n）：星星连成一个星座，字像是星名。 */
val astralConstellation = astral(
    ProfileInput(
        kind = "astral-constellation", label = "星座", mood = LumiereMood.NEUTRAL,
        light = rig(
            listOf(shaft(spread = 0.06, intensity = 0.4)),
            fog = LUMIERE_FOG.copy(density = 0.6, ambient = 0.015),
            glare = LUMIERE_GLARE.copy(intensity = 0.4),
        ),
        lineArt = { context ->
            mergeDiagrams(
                constellation(context.aspect, context.random, 8, listOf(0.1, 0.1, 0.9, 0.42)),
                constellation(context.aspect, context.random, 5, listOf(0.6, 0.62, 0.95, 0.9), LineStyle(delay = 0.3)),
            )
        },
        region = Region(cx = 0.42, cy = 0.66, w = 0.6, h = 0.4),
        typography = WindowTypography.HORIZONTAL,
        decay = DecaySpec(strength = 1.0, delay = 1.0),
    ),
)

/** 日冕（l）：太阳在画面上方，边缘放射出丝丝的冕光。 */
val astralCorona = astral(
    ProfileInput(
        kind = "astral-corona", label = "日冕", mood = LumiereMood.LOUD,
        light = { context ->
            LightRig(
                beams = radial(0.5, 0.12, 0.1, context.aspect, 6, length = 0.6, intensity = 0.9),
                fog = FogSpec(1.0, 0.15, 2.4, 0.004, -0.02, 0.9, 0.03),
                glare = GlareSpec(0.5, 0.12, 0.16, 1.3, 0.7),
            )
        },
        lineArt = { context ->
            mergeDiagrams(corona(context.aspect * 0.5, 0.12, 0.1, context.random), astralSparks(context))
        },
        region = Region(cx = 0.5, cy = 0.62, w = 0.72, h = 0.46),
        typography = WindowTypography.CROSSED,
        burst = BurstSpec(BurstMode.SUNG, density = 0.3, every = 2, offset = 0, size = 3.4, tint = Rgb(1.0, 0.65, 0.4)),
        decay = DecaySpec(strength = 1.3, delay = 0.7),
    ),
)

/** 月光（q）：右上角一弯新月，冷色的光斜照下来，云雾流动。 */
val astralMoon = astral(
    ProfileInput(
        kind = "astral-moon", label = "月光", mood = LumiereMood.QUIET,
        light = rig(
            listOf(
                shaft(
                    x = 0.82, y = 0.12, angle = 2.1, spread = 0.12, width = 0.08, length = 1.4,
                    softness = 0.8, intensity = 0.75, tint = Rgb(0.72, 0.82, 1.0),
                ),
            ),
            fog = LUMIERE_FOG.copy(density = 1.2, driftX = -0.01, driftY = 0.0, ambient = 0.035, warp = 1.3),
            glare = GlareSpec(0.82, 0.12, 0.1, 0.8, 0.2),
        ),
        lineArt = { context -> mergeDiagrams(crescent(context.aspect * 0.82, 0.12, 0.07), astralSparks(context)) },
        region = Region(cx = 0.38, cy = 0.54, w = 0.5, h = 0.62),
        typography = WindowTypography.VERTICAL,
        decay = DecaySpec(strength = 0.6, delay = 1.6),
    ),
)

/** 星云（n）：大片带颜色的烟，光从里面透出来。 */
val astralNebula = astral(
    ProfileInput(
        kind = "astral-nebula", label = "星云", mood = LumiereMood.NEUTRAL,
        light = rig(
            listOf(
                shaft(
                    x = 0.4, y = 0.45, angle = -0.6, spread = 0.6, width = 0.1, length = 0.8, softness = 1.0,
                    intensity = 0.5, streaks = 0.6, streakFreq = 3.0, core = 0.2, spectrum = 0.7,
                    sway = Oscillation(0.2, 20.0, 0.0),
                ),
                shaft(
                    x = 0.6, y = 0.45, angle = 2.4, spread = 0.6, width = 0.1, length = 0.8, softness = 1.0,
                    intensity = 0.4, streaks = 0.6, streakFreq = 3.0, core = 0.2, spectrum = 0.7,
                    sway = Oscillation(0.2, 23.0, 0.5),
                ),
            ),
            fog = FogSpec(1.4, 0.12, 1.6, 0.006, 0.002, 1.6, 0.06),
            glare = GlareSpec(0.5, 0.45, 0.08, 0.7, 0.2),
        ),
        lineArt = { context -> astralSparks(context) },
        typography = WindowTypography.HORIZONTAL,
        decay = DecaySpec(strength = 1.0, delay = 1.0),
    ),
)

/** 浑天（n）：浑天仪的几个环缓慢转动。 */
val astralArmillary = astral(
    ProfileInput(
        kind = "astral-armillary", label = "浑天", mood = LumiereMood.NEUTRAL,
        light = rig(listOf(shaft(), fan(intensity = 0.2))),
        lineArt = { context -> mergeDiagrams(armillary(context.aspect * 0.5, 0.42, 0.26), astralSparks(context)) },
        region = Region(cx = 0.5, cy = 0.5, w = 0.5, h = 0.62),
        typography = WindowTypography.VERTICAL,
        decay = DecaySpec(strength = 1.0, delay = 1.0),
    ),
)

/** 流星（l）：几道斜着划过的光迹与拖尾。 */
val astralMeteor = astral(
    ProfileInput(
        kind = "astral-meteor", label = "流星", mood = LumiereMood.LOUD,
        light = rig(
            (0..2).map { i ->
                shaft(
                    x = 0.95 - i * 0.2, y = -0.02 + i * 0.05, angle = 2.5, spread = 0.01, width = 0.006,
                    length = 0.6, intensity = 0.9, streaks = 0.2, core = 0.8, reach = 0.5 + i * 0.1,
                    pulse = Oscillation(0.7, 2.2 + i * 0.7, i * 0.3), sway = null,
                )
            },
            fog = LUMIERE_FOG.copy(density = 0.7, ambient = 0.015),
            glare = null,
        ),
        lineArt = { context -> mergeDiagrams(meteors(context.aspect, context.random, 6), astralSparks(context)) },
        typography = WindowTypography.CROSSED,
        decay = DecaySpec(strength = 1.3, delay = 0.7),
        starfall = LUMIERE_STARFALL.copy(stars = 620, rain = 60, rainSpeed = 0.6, rainSpread = 1.8, brightness = 1.2),
    ),
)

val ASTRAL_PROFILES: List<LumiereProfile> = listOf(
    astralEclipse, astralOrbit, astralTrail, astralSextant, astralConstellation,
    astralCorona, astralMoon, astralNebula, astralArmillary, astralMeteor,
)

// ─── 追光 ──────────────────────────────────────────────────────────────

private val stage = familyOf("stage", FamilyDefaults(motes = LUMIERE_MOTES.copy(count = 200)))

private val HAZE = FogSpec(density = 1.25, tyndallBase = 0.08, scale = 2.0, driftX = 0.01, driftY = -0.015, warp = 1.1, ambient = 0.035)

private class Frac2(val x: Double, val y: Double)

/** 从 a 指向 b（画面比例）的一盏灯。 */
private fun lamp(
    aspect: Double, a: Frac2, b: Frac2,
    spread: Double = 0.08, width: Double = 0.03, length: Double = 1.3, softness: Double = 0.55,
    intensity: Double = 1.0, core: Double = 0.6, sway: Oscillation? = null,
    pulse: Oscillation? = null,
): BeamSpec = BeamSpec(
    x = a.x, y = a.y, angle = atan2(b.y - a.y, (b.x - a.x) * aspect), spread = spread, width = width,
    length = length, softness = softness, intensity = intensity, streaks = 0.4, streakFreq = 6.0,
    core = core, sway = sway, pulse = pulse,
)

private fun stageRig(
    beams: List<BeamSpec>, glare: GlareSpec? = null, fog: FogSpec = HAZE,
): LightRig = LightRig(beams = beams, fog = fog, glare = glare)

/** 每盏灯的灯头线稿 + 闪点。 */
private fun lampsArt(context: RigContext, beams: List<BeamSpec>): LineArtSpec = mergeDiagrams(
    *beams.mapIndexed { i, beam -> lampHead(beam.x * context.aspect, beam.y, beam.angle, 0.035, LineStyle(delay = i * 0.05)) }
        .toTypedArray(),
    scatteredSparks(context.aspect, 10, context.random, delay = 0.3),
)

/** 一盏灯 + 它的灯头线稿（上游 `withLamps`）。 */
private class StageLight(val build: (RigContext) -> LightRig) {
    val light: (RigContext) -> LightRig get() = build
    val art: (RigContext) -> LineArtSpec = { context -> lampsArt(context, build(context).beams) }
}

private val CENTER = Frac2(0.5, 0.56)

/** 独光（n）：一束追光从左上斜打在字上。 */
val stageSpot = stage(
    ProfileInput(
        kind = "stage-spot", label = "独光", mood = LumiereMood.NEUTRAL,
        light = StageLight { context ->
            stageRig(
                listOf(lamp(context.aspect, Frac2(0.14, 0.02), CENTER, sway = Oscillation(0.02, 12.0, 0.0))),
                GlareSpec(0.14, 0.02, 0.08, 0.9, 0.5),
            )
        }.light,
        lineArt = StageLight { context ->
            stageRig(
                listOf(lamp(context.aspect, Frac2(0.14, 0.02), CENTER, sway = Oscillation(0.02, 12.0, 0.0))),
                GlareSpec(0.14, 0.02, 0.08, 0.9, 0.5),
            )
        }.art,
        typography = WindowTypography.HORIZONTAL,
        decay = DecaySpec(strength = 1.0, delay = 1.0),
    ),
)

/** 交叉（l）：两束光从上方两角打下，交点正是字。 */
val stageCross = stage(
    ProfileInput(
        kind = "stage-cross", label = "交叉", mood = LumiereMood.LOUD,
        light = StageLight { context ->
            stageRig(
                listOf(
                    lamp(context.aspect, Frac2(0.06, 0.02), CENTER, sway = Oscillation(0.03, 9.0, 0.0)),
                    lamp(context.aspect, Frac2(0.94, 0.02), CENTER, sway = Oscillation(0.03, 9.0, 0.5)),
                ),
                GlareSpec(0.5, 0.56, 0.06, 0.6, 0.6),
            )
        }.light,
        lineArt = StageLight { context ->
            stageRig(
                listOf(
                    lamp(context.aspect, Frac2(0.06, 0.02), CENTER, sway = Oscillation(0.03, 9.0, 0.0)),
                    lamp(context.aspect, Frac2(0.94, 0.02), CENTER, sway = Oscillation(0.03, 9.0, 0.5)),
                ),
                GlareSpec(0.5, 0.56, 0.06, 0.6, 0.6),
            )
        }.art,
        typography = WindowTypography.CROSSED,
        burst = BurstSpec(BurstMode.SUNG, density = 0.3, every = 2, offset = 1, size = 3.4, tint = Rgb(1.0, 0.75, 0.5)),
        decay = DecaySpec(strength = 1.3, delay = 0.7),
    ),
)

/** 探照（l）：底下几盏探照灯在烟里来回扫。 */
val stageSearch = stage(
    ProfileInput(
        kind = "stage-search", label = "探照", mood = LumiereMood.LOUD,
        light = StageLight {
            stageRig(
                listOf(0.15, 0.38, 0.62, 0.85).mapIndexed { i, x ->
                    shaft(
                        x = x, y = 1.02, angle = -PI / 2, spread = 0.035, width = 0.03, length = 1.4,
                        softness = 0.5, intensity = 0.8, streaks = 0.3, streakFreq = 5.0, core = 0.6,
                        sway = Oscillation(0.45, 7.0 + i * 1.3, i * 0.27),
                    )
                },
            )
        }.light,
        lineArt = StageLight {
            stageRig(
                listOf(0.15, 0.38, 0.62, 0.85).mapIndexed { i, x ->
                    shaft(
                        x = x, y = 1.02, angle = -PI / 2, spread = 0.035, width = 0.03, length = 1.4,
                        softness = 0.5, intensity = 0.8, streaks = 0.3, streakFreq = 5.0, core = 0.6,
                        sway = Oscillation(0.45, 7.0 + i * 1.3, i * 0.27),
                    )
                },
            )
        }.art,
        region = Region(cx = 0.5, cy = 0.44, w = 0.72, h = 0.46),
        typography = WindowTypography.HORIZONTAL,
        decay = DecaySpec(strength = 1.3, delay = 0.7),
    ),
)

/** 脚光（q）：台口的一排暖光自下而上。 */
val stageFootlight = stage(
    ProfileInput(
        kind = "stage-footlight", label = "脚光", mood = LumiereMood.QUIET,
        light = StageLight {
            stageRig(
                listOf(0.25, 0.5, 0.75).map { x ->
                    shaft(
                        x = x, y = 1.03, angle = -PI / 2, spread = 0.22, width = 0.08, length = 0.7,
                        softness = 0.9, intensity = 0.6, streaks = 0.4, streakFreq = 10.0, core = 0.3,
                        tint = Rgb(1.0, 0.8, 0.6), sway = null,
                    )
                },
                fog = HAZE.copy(driftY = -0.03),
            )
        }.light,
        lineArt = StageLight {
            stageRig(
                listOf(0.25, 0.5, 0.75).map { x ->
                    shaft(
                        x = x, y = 1.03, angle = -PI / 2, spread = 0.22, width = 0.08, length = 0.7,
                        softness = 0.9, intensity = 0.6, streaks = 0.4, streakFreq = 10.0, core = 0.3,
                        tint = Rgb(1.0, 0.8, 0.6), sway = null,
                    )
                },
                fog = HAZE.copy(driftY = -0.03),
            )
        }.art,
        region = Region(cx = 0.5, cy = 0.46, w = 0.5, h = 0.62),
        typography = WindowTypography.VERTICAL,
        decay = DecaySpec(strength = 0.6, delay = 1.6),
    ),
)

/** 逆光（n）：字后面一团强光，光束从背后往外放射，字像剪影。 */
val stageBacklight = stage(
    ProfileInput(
        kind = "stage-backlight", label = "逆光", mood = LumiereMood.NEUTRAL,
        light = {
            stageRig(
                (0 until 6).map { k ->
                    shaft(
                        x = 0.5, y = 0.5, angle = k.toDouble() / 6 * PI * 2 + 0.5, spread = 0.12, width = 0.02,
                        length = 0.8, softness = 0.7, intensity = 0.6, streaks = 0.6, streakFreq = 10.0, core = 0.4,
                        sway = Oscillation(0.05, 11.0, k / 6.0),
                    )
                },
                GlareSpec(0.5, 0.5, 0.22, 1.2, 0.8),
            )
        },
        lineArt = { context -> scatteredSparks(context.aspect, 18, context.random, delay = 0.3) },
        region = Region(cx = 0.5, cy = 0.5, w = 0.72, h = 0.5),
        typography = WindowTypography.CROSSED,
        decay = DecaySpec(strength = 1.0, delay = 1.0),
    ),
)

/** 针光（q）：一道极窄的光锥，只照亮字那一小块。 */
val stagePinspot = stage(
    ProfileInput(
        kind = "stage-pinspot", label = "针光", mood = LumiereMood.QUIET,
        light = StageLight { context ->
            stageRig(
                listOf(lamp(context.aspect, Frac2(0.5, 0.02), CENTER, spread = 0.03, width = 0.01, intensity = 0.9, core = 0.9)),
                fog = HAZE.copy(ambient = 0.015),
            )
        }.light,
        lineArt = StageLight { context ->
            stageRig(
                listOf(lamp(context.aspect, Frac2(0.5, 0.02), CENTER, spread = 0.03, width = 0.01, intensity = 0.9, core = 0.9)),
                fog = HAZE.copy(ambient = 0.015),
            )
        }.art,
        typography = WindowTypography.HORIZONTAL,
        decay = DecaySpec(strength = 0.6, delay = 1.6),
    ),
)

/** 频闪（l）：几盏灯随节拍一明一灭地频闪。 */
val stageStrobe = stage(
    ProfileInput(
        kind = "stage-strobe", label = "频闪", mood = LumiereMood.LOUD,
        light = StageLight { context ->
            stageRig(
                listOf(0.1, 0.36, 0.64, 0.9).mapIndexed { i, x ->
                    lamp(
                        context.aspect, Frac2(x, 0.02), Frac2(0.5, 0.6),
                        intensity = 0.55, pulse = Oscillation(0.95, 0.5, i * 0.25),
                    )
                },
                GlareSpec(0.5, 0.02, 0.2, 0.6, 0.4),
            )
        }.light,
        lineArt = StageLight { context ->
            stageRig(
                listOf(0.1, 0.36, 0.64, 0.9).mapIndexed { i, x ->
                    lamp(
                        context.aspect, Frac2(x, 0.02), Frac2(0.5, 0.6),
                        intensity = 0.55, pulse = Oscillation(0.95, 0.5, i * 0.25),
                    )
                },
                GlareSpec(0.5, 0.02, 0.2, 0.6, 0.4),
            )
        }.art,
        typography = WindowTypography.CROSSED,
        burst = BurstSpec(BurstMode.SWEEP, density = 0.5, every = 2, offset = 0, size = 3.0, tint = Rgb(1.0, 0.9, 0.8)),
        decay = DecaySpec(strength = 1.4, delay = 0.6),
    ),
)

/** 幕缝（q）：帷幕的缝隙里透出一道竖直的光。 */
val stageCurtain = stage(
    ProfileInput(
        kind = "stage-curtain", label = "幕缝", mood = LumiereMood.QUIET,
        light = {
            stageRig(
                listOf(
                    shaft(
                        spread = 0.01, width = 0.04, length = 1.6, softness = 0.5, intensity = 0.9,
                        streaks = 0.3, core = 0.7, sway = null,
                    ),
                ),
                GlareSpec(0.5, -0.02, 0.08, 0.8, 0.5),
                HAZE.copy(ambient = 0.02),
            )
        },
        lineArt = { context ->
            mergeDiagrams(
                curtains(context.aspect, 0.06),
                scatteredSparks(context.aspect, 8, context.random, delay = 0.3, region = listOf(0.3, 0.2, 0.7, 0.9)),
            )
        },
        region = Region(cx = 0.5, cy = 0.5, w = 0.3, h = 0.66),
        typography = WindowTypography.VERTICAL,
        decay = DecaySpec(strength = 0.6, delay = 1.6),
    ),
)

/** 激光（l）：台底一扇细锐的激光线，在烟里扫动。 */
val stageLaser = stage(
    ProfileInput(
        kind = "stage-laser", label = "激光", mood = LumiereMood.LOUD,
        light = StageLight {
            stageRig(
                (0 until 6).map { k ->
                    shaft(
                        x = 0.5, y = 1.02, angle = -PI / 2 + (k - 2.5) * 0.22, spread = 0.002, width = 0.004,
                        length = 2.0, softness = 0.3, intensity = 1.2, streaks = 0.0, core = 0.9,
                        sway = Oscillation(0.25, 4.5, k * 0.08),
                    )
                },
                GlareSpec(0.5, 1.0, 0.06, 1.0, 0.6),
                HAZE.copy(density = 1.4),
            )
        }.light,
        lineArt = StageLight {
            stageRig(
                (0 until 6).map { k ->
                    shaft(
                        x = 0.5, y = 1.02, angle = -PI / 2 + (k - 2.5) * 0.22, spread = 0.002, width = 0.004,
                        length = 2.0, softness = 0.3, intensity = 1.2, streaks = 0.0, core = 0.9,
                        sway = Oscillation(0.25, 4.5, k * 0.08),
                    )
                },
                GlareSpec(0.5, 1.0, 0.06, 1.0, 0.6),
                HAZE.copy(density = 1.4),
            )
        }.art,
        region = Region(cx = 0.5, cy = 0.4, w = 0.72, h = 0.46),
        typography = WindowTypography.HORIZONTAL,
        decay = DecaySpec(strength = 1.3, delay = 0.7),
    ),
)

/** 放映（n）：左边一台放映机，光锥里满是浮尘，字像投在光里。 */
val stageProjector = stage(
    ProfileInput(
        kind = "stage-projector", label = "放映", mood = LumiereMood.NEUTRAL,
        light = {
            stageRig(
                listOf(
                    shaft(
                        x = 0.12, y = 0.4, angle = 0.05, spread = 0.2, width = 0.02, length = 1.8,
                        softness = 0.4, intensity = 1.0, streaks = 0.5, streakFreq = 9.0, core = 0.4, sway = null,
                        pulse = Oscillation(0.05, 0.12, 0.0),
                    ),
                ),
                GlareSpec(0.12, 0.4, 0.05, 1.0, 0.4),
            )
        },
        lineArt = { context ->
            mergeDiagrams(
                projector(context.aspect * 0.12, 0.4, 0.1),
                scatteredSparks(context.aspect, 10, context.random, delay = 0.3),
            )
        },
        motes = LUMIERE_MOTES.copy(count = 380, driftX = 0.004, swirl = 0.03, gain = 1.8),
        region = Region(cx = 0.62, cy = 0.5, w = 0.44, h = 0.58),
        typography = WindowTypography.VERTICAL,
        decay = DecaySpec(strength = 1.0, delay = 1.0),
    ),
)

val STAGE_PROFILES: List<LumiereProfile> = listOf(
    stageSpot, stageCross, stageSearch, stageFootlight, stageBacklight,
    stagePinspot, stageStrobe, stageCurtain, stageLaser, stageProjector,
)

// ─── 萤尘 ──────────────────────────────────────────────────────────────

private val motesFamily = familyOf(
    "motes",
    FamilyDefaults(
        starfall = LUMIERE_STARFALL.copy(rain = 30),
        lineArt = { context -> scatteredSparks(context.aspect, 10, context.random, delay = 0.3) },
    ),
)

private fun particles(
    count: Int = LUMIERE_MOTES.count,
    sizeMin: Double = LUMIERE_MOTES.sizeMin,
    sizeMax: Double = LUMIERE_MOTES.sizeMax,
    driftX: Double = LUMIERE_MOTES.driftX,
    driftY: Double = LUMIERE_MOTES.driftY,
    swirl: Double = LUMIERE_MOTES.swirl,
    swirlPeriod: Double = LUMIERE_MOTES.swirlPeriod,
    twinkle: Double = LUMIERE_MOTES.twinkle,
    ambient: Double = LUMIERE_MOTES.ambient,
    gain: Double = LUMIERE_MOTES.gain,
): MotesSpec = MotesSpec(count, sizeMin, sizeMax, driftX, driftY, swirl, swirlPeriod, twinkle, ambient, gain)

/** 浮尘（q）：暗室里一束斜光，光里的尘埃缓缓旋转。 */
val motesDust = motesFamily(
    ProfileInput(
        kind = "motes-dust", label = "浮尘", mood = LumiereMood.QUIET,
        light = rig(
            listOf(shaft(x = 0.15, y = -0.05, angle = 1.05, spread = 0.1, width = 0.1, length = 1.5, intensity = 0.8, streaks = 0.4)),
            fog = LUMIERE_FOG.copy(density = 0.8, ambient = 0.015),
            glare = null,
        ),
        motes = particles(count = 420, sizeMin = 0.003, sizeMax = 0.012, driftX = 0.002, driftY = -0.004, swirl = 0.035, swirlPeriod = 14.0, gain = 1.6),
        typography = WindowTypography.HORIZONTAL,
        decay = DecaySpec(strength = 0.7, delay = 1.4),
    ),
)

/** 萤火（q）：没有光束，只有散落的萤光点，自己亮着、忽明忽暗。 */
val motesFirefly = motesFamily(
    ProfileInput(
        kind = "motes-firefly", label = "萤火", mood = LumiereMood.QUIET,
        light = rig(
            listOf(shaft(spread = 0.05, intensity = 0.15)),
            fog = LUMIERE_FOG.copy(density = 0.6, ambient = 0.02),
            glare = null,
        ),
        motes = particles(count = 90, sizeMin = 0.008, sizeMax = 0.022, driftX = 0.003, driftY = -0.003, swirl = 0.06, swirlPeriod = 11.0, twinkle = 0.9, ambient = 0.55, gain = 0.8),
        front = LUMIERE_FRONT.copy(count = 14, ambient = 0.12, twinkle = 0.7),
        region = Region(cx = 0.5, cy = 0.5, w = 0.5, h = 0.62),
        typography = WindowTypography.VERTICAL,
        decay = DecaySpec(strength = 0.6, delay = 1.6),
    ),
)

/** 烟缕（n）：一缕缕上升的烟，被侧光勾出轮廓。 */
val motesSmoke = motesFamily(
    ProfileInput(
        kind = "motes-smoke", label = "烟缕", mood = LumiereMood.NEUTRAL,
        light = rig(
            listOf(
                shaft(
                    x = -0.05, y = 0.55, angle = -0.08, spread = 0.18, width = 0.3, length = 1.6,
                    softness = 0.7, intensity = 0.42, streaks = 0.2, core = 0.3, sway = null,
                ),
            ),
            fog = FogSpec(1.5, 0.05, 1.8, 0.004, -0.06, 1.8, 0.05),
            glare = null,
        ),
        motes = particles(count = 140),
        typography = WindowTypography.CROSSED,
        decay = DecaySpec(strength = 1.0, delay = 1.0),
    ),
)

/** 飞烬（l）：暖红的光从下面烧上来，火星往上飘。 */
val motesEmbers = motesFamily(
    ProfileInput(
        kind = "motes-embers", label = "飞烬", mood = LumiereMood.LOUD,
        light = rig(
            listOf(
                shaft(
                    x = 0.5, y = 1.05, angle = -PI / 2, spread = 0.35, width = 0.3, length = 0.6,
                    softness = 0.9, intensity = 0.8, streaks = 0.6, streakFreq = 8.0, core = 0.3,
                    tint = Rgb(1.0, 0.55, 0.3), pulse = Oscillation(0.2, 1.3, 0.0), sway = null,
                ),
            ),
            fog = LUMIERE_FOG.copy(density = 1.1, driftY = -0.05),
            glare = null,
        ),
        motes = particles(count = 380, sizeMin = 0.003, sizeMax = 0.01, driftX = 0.004, driftY = -0.07, swirl = 0.03, swirlPeriod = 5.0, twinkle = 0.8, ambient = 0.1, gain = 1.8),
        region = Region(cx = 0.5, cy = 0.44, w = 0.72, h = 0.46),
        typography = WindowTypography.HORIZONTAL,
        decay = DecaySpec(strength = 1.4, delay = 0.6),
    ),
)

/** 光雪（q）：光点像雪一样缓缓落下。 */
val motesSnow = motesFamily(
    ProfileInput(
        kind = "motes-snow", label = "光雪", mood = LumiereMood.QUIET,
        light = rig(
            listOf(shaft(spread = 0.2, width = 0.2, softness = 0.9, intensity = 0.5, core = 0.3)),
            fog = LUMIERE_FOG.copy(density = 0.8, driftY = 0.01),
            glare = null,
        ),
        motes = particles(count = 460, sizeMin = 0.003, sizeMax = 0.012, driftX = 0.003, driftY = 0.035, swirl = 0.02, swirlPeriod = 8.0, twinkle = 0.3, ambient = 0.15, gain = 1.0),
        region = Region(cx = 0.5, cy = 0.5, w = 0.5, h = 0.62),
        typography = WindowTypography.VERTICAL,
        decay = DecaySpec(strength = 0.6, delay = 1.6),
        starfall = LUMIERE_STARFALL.copy(rain = 60, rainSpeed = 0.12, rainSpread = 1.8, brightness = 0.7),
    ),
)

/** 散景（n）：前景一片片大光斑虚化，焦点在字上。 */
val motesBokeh = motesFamily(
    ProfileInput(
        kind = "motes-bokeh", label = "散景", mood = LumiereMood.NEUTRAL,
        light = rig(listOf(shaft(intensity = 0.6)), fog = LUMIERE_FOG.copy(density = 0.8), glare = null),
        motes = particles(count = 120),
        front = LUMIERE_FRONT.copy(count = 34, sizeMin = 0.06, sizeMax = 0.2, ambient = 0.1, gain = 0.5, twinkle = 0.3, driftX = 0.008),
        typography = WindowTypography.HORIZONTAL,
        decay = DecaySpec(strength = 1.0, delay = 1.0),
    ),
)

/** 晨雾（q）：低伏的雾层，光从雾后面透出来。 */
val motesMist = motesFamily(
    ProfileInput(
        kind = "motes-mist", label = "晨雾", mood = LumiereMood.QUIET,
        // 雾后的光：光束与眩光都压低，眩光不拉横丝（原来亮得发白，一条横线贯穿画面）。
        light = rig(
            listOf(
                shaft(
                    x = 0.7, y = 0.62, angle = -2.8, spread = 0.5, width = 0.3, length = 1.2,
                    softness = 1.0, intensity = 0.55, streaks = 0.3, core = 0.2, sway = null,
                ),
            ),
            fog = FogSpec(1.5, 0.1, 1.2, 0.02, 0.0, 0.6, 0.05),
            glare = GlareSpec(0.7, 0.62, 0.16, 0.5, 0.08),
        ),
        lineArt = { context ->
            mergeDiagrams(
                horizon(context.aspect, 0.64),
                scatteredSparks(context.aspect, 8, context.random, delay = 0.3, region = listOf(0.05, 0.05, 0.95, 0.55)),
            )
        },
        motes = particles(count = 120, driftX = 0.01),
        region = Region(cx = 0.36, cy = 0.42, w = 0.44, h = 0.5),
        typography = WindowTypography.VERTICAL,
        decay = DecaySpec(strength = 0.6, delay = 1.6),
    ),
)

/** 光群（l）：粒子成群地绕着字流动，又散开。 */
val motesSwarm = motesFamily(
    ProfileInput(
        kind = "motes-swarm", label = "光群", mood = LumiereMood.LOUD,
        light = rig(
            listOf(
                shaft(intensity = 0.8),
                shaft(spread = 0.3, length = 0.6, softness = 0.9, intensity = 0.25, streaks = 0.8, streakFreq = 24.0),
            ),
        ),
        motes = particles(count = 460, sizeMin = 0.003, sizeMax = 0.012, driftX = 0.0, driftY = 0.0, swirl = 0.14, swirlPeriod = 6.0, twinkle = 0.6, ambient = 0.08, gain = 1.6),
        typography = WindowTypography.CROSSED,
        decay = DecaySpec(strength = 1.3, delay = 0.7),
    ),
)

/** 化尘（n）：字一唱完就碎成光尘飘散（衔接用）。 */
val motesDissolve = motesFamily(
    ProfileInput(
        kind = "motes-dissolve", label = "化尘", mood = LumiereMood.NEUTRAL,
        light = rig(listOf(shaft(intensity = 0.7))),
        motes = particles(count = 380, driftY = -0.02, swirl = 0.04, gain = 1.5),
        typography = WindowTypography.CROSSED,
        decay = DecaySpec(strength = 2.2, delay = 0.3),
    ),
)

/** 极光（l）：画面上方帘子一样流动的光幕。 */
val motesAurora = motesFamily(
    ProfileInput(
        kind = "motes-aurora", label = "极光", mood = LumiereMood.LOUD,
        light = rig(
            listOf(0.2, 0.4, 0.6, 0.8).mapIndexed { i, x ->
                shaft(
                    x = x, y = -0.1, angle = PI / 2 + 0.1, spread = 0.06, width = 0.16, length = 0.7,
                    softness = 0.8, intensity = 0.7, streaks = 0.9, streakFreq = 30.0, streakSpeed = 0.3,
                    core = 0.2, spectrum = 0.5, tint = Rgb(0.6, 1.0, 0.8),
                    sway = Oscillation(0.12, 8.0 + i * 1.7, i * 0.2),
                )
            },
            fog = LUMIERE_FOG.copy(density = 0.9, ambient = 0.03),
            glare = null,
        ),
        region = Region(cx = 0.5, cy = 0.62, w = 0.72, h = 0.4),
        typography = WindowTypography.HORIZONTAL,
        decay = DecaySpec(strength = 1.2, delay = 0.8),
        starfall = LUMIERE_STARFALL.copy(stars = 560, rain = 20),
    ),
)

val MOTES_PROFILES: List<LumiereProfile> = listOf(
    motesDust, motesFirefly, motesSmoke, motesEmbers, motesSnow,
    motesBokeh, motesMist, motesSwarm, motesDissolve, motesAurora,
)
