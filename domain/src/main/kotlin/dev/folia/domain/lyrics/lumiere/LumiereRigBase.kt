package dev.folia.domain.lyrics.lumiere

import kotlin.math.PI

/**
 * 上游 `rigs/base.ts` 的 Kotlin 移植：各族光位共用的积木——光束预设、烟雾、浮尘、星空、线稿，
 * 以及按族填默认值的光位构造器。
 */

/** 画面顶部的中点（光源常在画外一点）。 */
const val TOP_X = 0.5
const val TOP_Y = -0.04

/** 竖直向下。 */
val DOWN: Double = PI / 2

private val SHAFT_SWAY = Oscillation(0.012, 13.0, 0.0)
private val FAN_SWAY = Oscillation(0.02, 17.0, 0.3)

/** 主光柱：窄、亮、束内有一丝丝的亮纹。 */
fun shaft(
    x: Double = TOP_X,
    y: Double = TOP_Y,
    angle: Double = DOWN,
    spread: Double = 0.09,
    width: Double = 0.05,
    length: Double = 0.8,
    softness: Double = 0.6,
    intensity: Double = 0.95,
    streaks: Double = 0.6,
    streakFreq: Double = 7.0,
    streakSpeed: Double = 0.08,
    core: Double = 0.75,
    sway: Oscillation? = SHAFT_SWAY,
    pulse: Oscillation? = null,
    tint: Rgb? = null,
    reveal: Double? = null,
    gobo: GoboSpec? = null,
    spectrum: Double? = null,
    reach: Double? = null,
): BeamSpec = BeamSpec(
    x = x, y = y, angle = angle, spread = spread, width = width, length = length,
    softness = softness, intensity = intensity, streaks = streaks, streakFreq = streakFreq,
    streakSpeed = streakSpeed, core = core, sway = sway, pulse = pulse, tint = tint,
    reveal = reveal, gobo = gobo, spectrum = spectrum, reach = reach,
)

/** 主光柱外的一圈放射光扇。 */
fun fan(
    x: Double = TOP_X,
    y: Double = TOP_Y,
    angle: Double = DOWN,
    spread: Double = 0.3,
    width: Double = 0.0,
    length: Double = 0.6,
    softness: Double = 0.9,
    intensity: Double = 0.32,
    streaks: Double = 0.85,
    streakFreq: Double = 26.0,
    streakSpeed: Double = 0.05,
    core: Double = 0.4,
    sway: Oscillation? = FAN_SWAY,
    pulse: Oscillation? = null,
    tint: Rgb? = null,
    reveal: Double? = null,
    gobo: GoboSpec? = null,
    spectrum: Double? = null,
    reach: Double? = null,
): BeamSpec = BeamSpec(
    x = x, y = y, angle = angle, spread = spread, width = width, length = length,
    softness = softness, intensity = intensity, streaks = streaks, streakFreq = streakFreq,
    streakSpeed = streakSpeed, core = core, sway = sway, pulse = pulse, tint = tint,
    reveal = reveal, gobo = gobo, spectrum = spectrum, reach = reach,
)

val LUMIERE_FOG = FogSpec(
    density = 1.0, tyndallBase = 0.12, scale = 2.4,
    driftX = 0.008, driftY = -0.04, warp = 0.9, ambient = 0.03,
)

val LUMIERE_GLARE = GlareSpec(x = 0.5, y = 0.0, radius = 0.12, intensity = 0.9, streak = 0.45)

val LUMIERE_MOTES = MotesSpec(
    count = 260, sizeMin = 0.004, sizeMax = 0.013, driftX = 0.004, driftY = -0.01,
    swirl = 0.02, swirlPeriod = 9.0, twinkle = 0.5, ambient = 0.015, gain = 1.3,
)

val LUMIERE_FRONT = MotesSpec(
    count = 9, sizeMin = 0.05, sizeMax = 0.15, driftX = 0.006, driftY = -0.002,
    swirl = 0.012, swirlPeriod = 14.0, twinkle = 0.2, ambient = 0.02, gain = 0.3,
)

val LUMIERE_STARFALL = StarfallSpec(
    stars = 420, opening = 3.2, rain = 70, rainSpeed = 0.22, rainSpread = 0.35, brightness = 1.0,
)

/** 量角器光环 + 取景框 + 散落闪点（参考图的线稿）。 */
fun standardArt(context: RigContext, haloRadius: Double = 0.3): LineArtSpec = mergeSpecs(
    protractorHalo(cx = context.aspect * 0.5, cy = 0.03, radius = haloRadius, alpha = 0.55),
    viewfinderFrame(aspect = context.aspect, left = 0.07, top = 0.21, right = 0.93, bottom = 0.8, delay = 0.1, alpha = 0.32),
    scatteredSparks(aspect = context.aspect, count = 16, random = context.random, delay = 0.3),
)

/** 只有取景框与闪点（光路、干涉这类自己画图解的族用）。 */
fun frameArt(context: RigContext): LineArtSpec = mergeSpecs(
    viewfinderFrame(aspect = context.aspect, left = 0.07, top = 0.21, right = 0.93, bottom = 0.8, delay = 0.1, alpha = 0.28),
    scatteredSparks(aspect = context.aspect, count = 14, random = context.random, delay = 0.3),
)

/** 椭圆采样（供 zenith-well 之类直接当 path 的点表用）。 */
fun ellipse(cx: Double, cy: Double, rx: Double, ry: Double, steps: Int = 96): List<Vec2> =
    arcPoints(0.0, 0.0, 1.0, 0.0, PI * 2, steps).map { Vec2(cx + it.x * rx, cy + it.y * ry) }

/** 组一个光位的光照（雾、眩光、焦散 / 干涉模块）。 */
fun rig(
    beams: List<BeamSpec>,
    fog: FogSpec = LUMIERE_FOG,
    glare: GlareSpec? = LUMIERE_GLARE,
    caustic: CausticSpec? = null,
    wave: WaveSpec? = null,
): (RigContext) -> LightRig = { LightRig(beams = beams, fog = fog, glare = glare, caustic = caustic, wave = wave) }

/** 光位构造时的输入（族默认值之外的差异项）。 */
class ProfileInput(
    val kind: String,
    val label: String,
    val mood: LumiereMood,
    val light: (RigContext) -> LightRig,
    val typography: WindowTypography,
    val decay: DecaySpec,
    val motes: MotesSpec? = null,
    val front: MotesSpec? = null,
    val lineArt: ((RigContext) -> LineArtSpec)? = null,
    val region: Region? = null,
    val heroSize: Double? = null,
    val burst: BurstSpec? = null,
    val starfall: StarfallSpec? = null,
    val echo: EchoSpec? = null,
    val artGain: Double? = null,
    val camera: LumiereCameraSpec? = null,
)

/** 一族的默认值。 */
class FamilyDefaults(
    val motes: MotesSpec = LUMIERE_MOTES,
    val front: MotesSpec? = LUMIERE_FRONT,
    val lineArt: (RigContext) -> LineArtSpec = { standardArt(it) },
    val region: Region = Region(cx = 0.5, cy = 0.54, w = 0.72, h = 0.5),
    val heroSize: Double = 0.085,
    val camera: LumiereCameraSpec = LumiereCameraSpec(push = 0.035, driftX = 0.0, driftY = -0.006),
    /** 线稿亮度倍率（以线稿为主角的族调高）。 */
    val artGain: Double = 1.0,
    /** 星空点亮的默认值（各族按需复制微调）。 */
    val starfall: StarfallSpec? = null,
)

/** 按族填默认值的光位构造器：各光位只写不同的地方。 */
fun familyOf(family: String, defaults: FamilyDefaults = FamilyDefaults()): (ProfileInput) -> LumiereProfile = { p ->
    LumiereProfile(
        kind = p.kind,
        label = p.label,
        family = family,
        mood = p.mood,
        light = p.light,
        motes = p.motes ?: defaults.motes,
        front = p.front ?: defaults.front,
        lineArt = p.lineArt ?: defaults.lineArt,
        region = p.region ?: defaults.region,
        heroSize = p.heroSize ?: defaults.heroSize,
        typography = p.typography,
        decay = p.decay,
        burst = p.burst,
        starfall = p.starfall ?: defaults.starfall,
        echo = p.echo,
        artGain = p.artGain ?: defaults.artGain,
        camera = p.camera ?: defaults.camera,
    )
}
