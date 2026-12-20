package dev.folia.player.ui.player.lyric.diorama

import android.opengl.GLES30
import dev.folia.domain.lyrics.diorama.DioramaConst
import dev.folia.domain.lyrics.diorama.DioramaGeometryMode
import dev.folia.domain.lyrics.diorama.DioramaParticleAudioResponse
import dev.folia.domain.lyrics.diorama.DioramaParticleColors
import dev.folia.domain.lyrics.diorama.DioramaParticleElasticState
import dev.folia.domain.lyrics.diorama.DioramaParticleGeometryData
import dev.folia.domain.lyrics.diorama.DioramaBandSignal
import dev.folia.domain.lyrics.diorama.DioramaBandTracker
import dev.folia.domain.lyrics.diorama.DioramaBeatTriggers
import dev.folia.domain.lyrics.diorama.RIPPLE_BANDS
import dev.folia.domain.lyrics.diorama.RIPPLE_SLOTS_PER_BAND
import dev.folia.domain.lyrics.diorama.Rgb
import dev.folia.domain.lyrics.diorama.resolveDioramaBeatClusterPulse
import dev.folia.domain.lyrics.diorama.resolveDioramaBeatRipple
import dev.folia.domain.lyrics.diorama.resolveDioramaParticleAudioResponse
import dev.folia.domain.lyrics.diorama.resolveDioramaParticleContrastColors
import dev.folia.domain.lyrics.diorama.stepDioramaParticleElasticResponse
import dev.folia.domain.lyrics.diorama.resolveDioramaPulseTarget
import dev.folia.domain.lyrics.diorama.resolveWaveNumberMax
import dev.folia.domain.lyrics.diorama.stepDioramaBandTracker
import dev.folia.domain.lyrics.diorama.stepDioramaEnvelope
import dev.folia.domain.lyrics.diorama.DIORAMA_RIPPLE_COUNT
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * 镜台粒子场（上游 `DioramaParticleField.tsx` + `dioramaParticleShaders.ts` + `dioramaParticleMaterials.ts`）。
 *
 * 一次确定性点云绘制 + 可选加色辉光 pass，共享一份几何。音频→几何的唯一边界是 [RipplePool]：
 * 频段 onset 或智能动感拍点各写入一个涟漪源，之后着色器按自己的时钟传播/衰减，所以表面不会逐帧抖动。
 *
 * 本端与 three 的差异（已按项目先例处理）：
 *  - GLSL ES 300：three 注入的 `position/projectionMatrix/viewMatrix/cameraPosition/modelMatrix` 在这里
 *    显式声明为 attribute/uniform；`varying/texture2D/gl_FragColor` 换成 `in/out/texture/outColor`。
 *  - 颜色：uniform 传线性工作空间 Rgb（与 three ColorManagement 一致），片元输出前自行 sRGB 编码；
 *    输出预乘 alpha，contrast pass 用 `ONE, ONE_MINUS_SRC_ALPHA`、glow pass 用 `ONE, ONE`（与项目既有
 *    花火/凝彩/绘光一致）。
 *  - 音频：上游频段是 0..255，本端 [RealtimeFrame] 是 0..1，映射在 [update] 的入口一次完成（去掉 /255）。
 */
internal class DioramaParticles {

    companion object {
        // 与上游 dioramaParticleField.tsx / dioramaParticleShaders.ts 的数值逐项一致。
        private const val FORMATION_SETTLE_SECONDS = 0.4
        private const val CLOUD_SWELL = 0.34
        private const val CORRIDOR_MAX_SWELL = 0.45
        private const val CORRIDOR_QUIET_SWELL = 0.1
        private const val MAX_WAVE = 0.85
        private const val CLOUD_MAX_SWELL_REACH = MAX_WAVE * CLOUD_SWELL // 0.289
        private const val CORRIDOR_MAX_SWELL_REACH = MAX_WAVE * CORRIDOR_MAX_SWELL // 0.3825
        private const val CORRIDOR_UNITS_PER_LINE = DioramaConst.STEP_DISTANCE / 7.4

        private const val SHAPE_FADE_IN_START = 20.0
        private const val SHAPE_FADE_IN_END = 27.0
        private const val SHAPE_DISSOLVE_START = 3.0
        private const val SHAPE_DISSOLVE_END = 1.2
    }

    // ─── GLSL ES 300 着色器（机械移植自 three 的 vertex/fragment）──────────────

    private val particleVs = """
#version 300 es
precision highp float;
#define RIPPLE_COUNT $DIORAMA_RIPPLE_COUNT
layout(location = 0) in vec3 position;
layout(location = 1) in vec3 aNormal;
layout(location = 2) in vec3 aAnchor;
layout(location = 3) in vec3 aScale;
layout(location = 4) in float aPhase;
layout(location = 5) in vec3 aStyle;
layout(location = 6) in vec2 aWave;
uniform mat4 projectionMatrix;
uniform mat4 viewMatrix;
uniform vec3 cameraPosition;
uniform float uTime;
uniform float uCorridor;
uniform float uAmplitude;
uniform float uMaxSwell;
uniform float uWaveNumberMax;
uniform float uDetail;
uniform vec4 uRippleSource[RIPPLE_COUNT];
uniform vec4 uRippleShape[RIPPLE_COUNT];
uniform float uOffsetGain;
uniform float uFlow;
uniform float uFormation;
uniform float uScatter;
uniform float uPulse;
uniform float uSpectralCentroid;
uniform float uViewportHeight;
uniform float uSizeBase;
uniform float uSizeGain;
uniform float uGlow;
uniform float uGlowPass;
uniform vec3 uPrimaryColor;
uniform vec3 uAccentColor;
uniform vec3 uSecondaryColor;
out vec3 vColor;
out float vAlpha;
out float vReaction;
float hermite(float v) { return v * v * (3.0 - 2.0 * v); }
float hash11(float n) { return fract(sin(n) * 43758.5453123); }
float resolveLife(float d) {
    float farT = clamp(($SHAPE_FADE_IN_END - d) / ($SHAPE_FADE_IN_END - $SHAPE_FADE_IN_START), 0.0, 1.0);
    float nearT = clamp((d - $SHAPE_DISSOLVE_END) / ($SHAPE_DISSOLVE_START - $SHAPE_DISSOLVE_END), 0.0, 1.0);
    return hermite(farT) * hermite(nearT);
}
float ripplePacket(float r, float age, vec4 shape) {
    float dr = r - age * shape.y;
    float k = min(shape.w, uWaveNumberMax);
    float packet = exp(-(dr * dr) / (shape.z * shape.z)) * sin(dr * k);
    return shape.x * packet * exp(-age * 1.15) * exp(-r * 0.35);
}
float cloudRipples(vec3 unitPos, float phase) {
    float spin = cos(phase);
    float spun = sin(phase);
    float total = 0.0;
    for (int i = 0; i < RIPPLE_COUNT; i += 1) {
        vec4 source = uRippleSource[i];
        vec4 shape = uRippleShape[i];
        float age = uTime - source.w;
        if (shape.x <= 0.0 || age < 0.0) continue;
        vec3 origin = vec3(source.x * spin - source.z * spun, source.y, source.x * spun + source.z * spin);
        total += ripplePacket(distance(unitPos, origin), age, shape);
    }
    return total;
}
vec2 corridorSurfaceDelta(vec2 w, vec2 origin) {
    float dAngle = w.y - origin.y;
    return vec2(w.x - origin.x, atan(sin(dAngle), cos(dAngle)));
}
float corridorRipples(vec2 w) {
    float total = 0.0;
    for (int i = 0; i < RIPPLE_COUNT; i += 1) {
        vec4 source = uRippleSource[i];
        vec4 shape = uRippleShape[i];
        float age = uTime - source.w;
        if (shape.x <= 0.0 || age < 0.0) continue;
        total += ripplePacket(length(corridorSurfaceDelta(w, source.xy)), age, shape);
    }
    return total;
}
float cloudIdle(vec3 p) {
    return 0.11 * sin(p.x * 1.7 + uTime * 0.5) * cos(p.z * 1.4 - uTime * 0.37)
         + 0.06 * sin(p.y * 2.1 - uTime * 0.66);
}
float corridorIdle(vec2 w) {
    float t = uTime * uFlow;
    float region = 0.6 + 0.4 * sin(w.x * 0.42 - t * 0.33);
    float ripple = 0.62 * sin(w.x * 1.25 - t * 1.15)
                 + 0.30 * sin(w.x * 0.8 + w.y * 2.0 - t * 0.8)
                 + 0.08 * sin(w.y * 3.0 + t * 0.5);
    return region * ripple;
}
float cloudDetail(vec3 p) {
    float k = uWaveNumberMax * 0.7;
    return sin(p.x * k + uTime * 3.1) * sin(p.y * k - uTime * 2.6) * sin(p.z * k + uTime * 2.2);
}
float corridorDetail(vec2 w) {
    float k = uWaveNumberMax * 0.7;
    float n = max(1.0, floor(k));
    return sin(w.x * k + uTime * 3.1) * sin(w.y * n - uTime * 2.4);
}
void main() {
    float colorSlot = aStyle.y;
    float isFar = aStyle.z;
    vec3 normalDir = normalize(aNormal);
    float localRadius = aScale.z;
    vec3 basePos = position;
    basePos.y *= aScale.y;
    vec3 unitPos = position / localRadius;
    bool corridor = uCorridor > 0.5;
    float audio = corridor ? corridorRipples(aWave) : cloudRipples(unitPos, aPhase);
    float idle = corridor ? corridorIdle(aWave) : cloudIdle(unitPos);
    float detail = uDetail * smoothstep(0.06, 0.45, abs(audio));
    audio += (corridor ? corridorDetail(aWave) : cloudDetail(unitPos)) * detail * 0.3;
    float swell = clamp(audio + idle, -1.6, 1.6) * uAmplitude;
    vec3 displaced = basePos + normalDir * (swell * localRadius);
    float d = clamp(abs(clamp(audio, -1.6, 1.6) * uAmplitude) / max(uMaxSwell, 0.0001), 0.0, 1.0);
    displaced.z += sin(uTime * 0.6 + aPhase) * 0.12 * uOffsetGain * localRadius;
    float scatter = 1.0 - uFormation;
    if (scatter > 0.001) {
        float r1 = hash11(aPhase * 12.9898 + aWave.x * 78.233);
        float r2 = hash11(aPhase * 39.346 + aWave.y * 11.135 + 3.7);
        float r3 = hash11(r1 * 91.7 + r2 * 47.3);
        vec3 spread = normalize(normalDir * 0.75 + vec3(r1 - 0.5, r2 - 0.5, r3 - 0.5) * 1.6);
        displaced += spread * (scatter * scatter * uScatter * (0.55 + r3 * 0.9));
    }
    displaced *= aScale.x * uPulse;
    vec3 worldPosition = aAnchor + displaced;
    float life = resolveLife(distance(worldPosition, cameraPosition));
    vec4 mvPosition = viewMatrix * vec4(worldPosition, 1.0);
    float glowScale = mix(1.0, 1.9 + uGlow * 1.3, uGlowPass);
    float sizeWorld = (uSizeBase + (pow(d, 3.0) + detail * 0.35) * uSizeGain) * glowScale;
    float projected = sizeWorld * uViewportHeight * projectionMatrix[1][1] * 0.5 / max(-mvPosition.z, 0.1);
    gl_PointSize = clamp(projected, mix(1.4, 2.0, uGlowPass), mix(26.0, 64.0, uGlowPass));
    gl_Position = projectionMatrix * mvPosition;
    float gradientPhase = (dot(basePos, vec3(0.2, 0.16, 0.13)) + aPhase * 0.05 + colorSlot * 0.5 + uTime * 0.02 + uSpectralCentroid * 0.3) * 6.283;
    vec3 wgt = max(vec3(0.0), 0.5 + 0.5 * cos(gradientPhase - vec3(0.0, 2.094, 4.188)));
    wgt *= wgt; wgt /= max(wgt.x + wgt.y + wgt.z, 0.001);
    vec3 baseColor = uPrimaryColor * wgt.x + uAccentColor * wgt.y + uSecondaryColor * wgt.z;
    vec3 hotColor = mix(uAccentColor, uSecondaryColor, smoothstep(0.2, 0.9, uSpectralCentroid));
    float hot = min(1.0, smoothstep(0.1, 0.75, d) * 0.75 + detail * 0.3);
    vColor = mix(baseColor, hotColor, hot) * (0.92 + d * 0.5);
    float layerBase = mix(0.72, 0.5, isFar);
    float formed = smoothstep(0.0, 0.45, uFormation);
    vAlpha = formed * (uGlowPass > 0.5
        ? life * smoothstep(0.1, 0.8, d) * 1.15
        : life * min(1.0, layerBase + d * 0.28));
    vReaction = d;
}
""".trimIndent()

    private val particleFs = """
#version 300 es
precision highp float;
uniform float uGlow;
uniform float uGlowPass;
in vec3 vColor;
in float vAlpha;
in float vReaction;
out vec4 outColor;
${DioramaGl.LINEAR_TO_SRGB_GLSL}
void main() {
    vec2 point = gl_PointCoord - vec2(0.5);
    float radius = length(point);
    if (uGlowPass > 0.5) {
        float halo = pow(clamp(1.0 - radius * 2.0, 0.0, 1.0), 1.7);
        float alpha = min(0.5, halo * vAlpha * uGlow * 0.4);
        if (alpha < 0.003) discard;
        vec3 srgb = dioramaLinearToSrgb(vColor * (1.0 + uGlow * 0.25));
        outColor = vec4(srgb * alpha, alpha);
        return;
    }
    float core = 1.0 - smoothstep(0.14, 0.48, radius);
    float alpha = core * vAlpha;
    if (alpha < 0.01) discard;
    float emission = 0.95 + vReaction * 0.22;
    vec3 srgb = dioramaLinearToSrgb(vColor * emission);
    outColor = vec4(srgb * alpha, alpha);
}
""".trimIndent()

    // ─── GPU 资源 ────────────────────────────────────────────────────────────
    private var program = 0
    private var vao = 0
    private var vbo = 0
    private var pointCount = 0
    private var waveNumberMax = 8.0

    private data class Uniforms(
        val projection: Int, val view: Int, val cameraPos: Int,
        val time: Int, val corridor: Int, val amplitude: Int, val maxSwell: Int,
        val waveNumberMax: Int, val detail: Int,
        val rippleSource: Int, val rippleShape: Int, val offsetGain: Int,
        val flow: Int, val formation: Int, val scatter: Int, val pulse: Int,
        val spectralCentroid: Int, val viewportHeight: Int,
        val sizeBase: Int, val sizeGain: Int, val glow: Int, val glowPass: Int,
        val primary: Int, val accent: Int, val secondary: Int,
    )
    private lateinit var u: Uniforms

    // ─── Field 状态机（ref）────────────────────────────────────────────────────
    private class RipplePool {
        val sources = FloatArray(DIORAMA_RIPPLE_COUNT * 4)
        val shapes = FloatArray(DIORAMA_RIPPLE_COUNT * 4)
        val cursor = IntArray(RIPPLE_BANDS.size)
        var spawned = 0
        fun clear() {
            sources.fill(0f); shapes.fill(0f); cursor.fill(0); spawned = 0
        }
    }

    private var trackers = List(RIPPLE_BANDS.size) { DioramaBandTracker() }
    private var pool = RipplePool()
    private var elastic = DioramaParticleElasticState()
    private var flowTime = 0.0
    private var previousPlaybackTime: Double? = null
    private var formation = 1.0
    private var lockedSeconds = FORMATION_SETTLE_SECONDS
    private var lastResetKey: String? = null

    // 颜色平滑（两个 pass 共享的目标色与当前色）
    private var targetColors = DioramaParticleColors(Rgb(1.0, 1.0, 1.0), Rgb(1.0, 1.0, 1.0), Rgb(1.0, 1.0, 1.0))
    private var curPrimary = Rgb(1.0, 1.0, 1.0)
    private var curAccent = Rgb(1.0, 1.0, 1.0)
    private var curSecondary = Rgb(1.0, 1.0, 1.0)
    private var contrastValid = false
    private var contrastPrimary = Rgb(0.0, 0.0, 0.0)
    private var contrastAccent = Rgb(0.0, 0.0, 0.0)
    private var contrastSecondary = Rgb(0.0, 0.0, 0.0)
    private var contrastBackground = Rgb(0.0, 0.0, 0.0)

    fun isReady(): Boolean = program != 0 && pointCount > 0

    /** GL 线程：编译程序、建 VAO/VBO（只调一次；上下文重建后需重新调用）。 */
    fun setup() {
        program = DioramaGl.link(particleVs, particleFs)
        fun loc(name: String) = GLES30.glGetUniformLocation(program, name)
        u = Uniforms(
            projection = loc("projectionMatrix"), view = loc("viewMatrix"), cameraPos = loc("cameraPosition"),
            time = loc("uTime"), corridor = loc("uCorridor"), amplitude = loc("uAmplitude"),
            maxSwell = loc("uMaxSwell"), waveNumberMax = loc("uWaveNumberMax"), detail = loc("uDetail"),
            rippleSource = loc("uRippleSource[0]"), rippleShape = loc("uRippleShape[0]"),
            offsetGain = loc("uOffsetGain"), flow = loc("uFlow"), formation = loc("uFormation"),
            scatter = loc("uScatter"), pulse = loc("uPulse"), spectralCentroid = loc("uSpectralCentroid"),
            viewportHeight = loc("uViewportHeight"), sizeBase = loc("uSizeBase"), sizeGain = loc("uSizeGain"),
            glow = loc("uGlow"), glowPass = loc("uGlowPass"),
            primary = loc("uPrimaryColor"), accent = loc("uAccentColor"), secondary = loc("uSecondaryColor"),
        )
        val vaos = IntArray(1); GLES30.glGenVertexArrays(1, vaos, 0); vao = vaos[0]
        val vbos = IntArray(1); GLES30.glGenBuffers(1, vbos, 0); vbo = vbos[0]
    }

    /** 上传几何数据；attribute 交错 18 floats/点。与上游 createDioramaBufferGeometry 的 7 属性一致。 */
    fun uploadGeometry(data: DioramaParticleGeometryData) {
        pointCount = data.pointCount
        waveNumberMax = resolveWaveNumberMax(data.spacing)
        val stride = 18
        val interleaved = FloatArray(data.pointCount * stride)
        for (i in 0 until data.pointCount) {
            val o = i * stride
            interleaved[o] = data.positions[i * 3]
            interleaved[o + 1] = data.positions[i * 3 + 1]
            interleaved[o + 2] = data.positions[i * 3 + 2]
            interleaved[o + 3] = data.normals[i * 3]
            interleaved[o + 4] = data.normals[i * 3 + 1]
            interleaved[o + 5] = data.normals[i * 3 + 2]
            interleaved[o + 6] = data.anchors[i * 3]
            interleaved[o + 7] = data.anchors[i * 3 + 1]
            interleaved[o + 8] = data.anchors[i * 3 + 2]
            interleaved[o + 9] = data.scales[i * 3]
            interleaved[o + 10] = data.scales[i * 3 + 1]
            interleaved[o + 11] = data.scales[i * 3 + 2]
            interleaved[o + 12] = data.phases[i]
            interleaved[o + 13] = data.styles[i * 3]
            interleaved[o + 14] = data.styles[i * 3 + 1]
            interleaved[o + 15] = data.styles[i * 3 + 2]
            interleaved[o + 16] = data.waves[i * 2]
            interleaved[o + 17] = data.waves[i * 2 + 1]
        }
        GLES30.glBindVertexArray(vao)
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, vbo)
        GLES30.glBufferData(GLES30.GL_ARRAY_BUFFER, interleaved.size * 4, DioramaGl.makeFloatBuffer(interleaved), GLES30.GL_STATIC_DRAW)
        val bytes = stride * 4
        fun attrib(index: Int, size: Int, offsetFloats: Int) {
            GLES30.glEnableVertexAttribArray(index)
            GLES30.glVertexAttribPointer(index, size, GLES30.GL_FLOAT, false, bytes, offsetFloats * 4)
        }
        attrib(0, 3, 0); attrib(1, 3, 3); attrib(2, 3, 6); attrib(3, 3, 9)
        attrib(4, 1, 12); attrib(5, 3, 13); attrib(6, 2, 16)
        GLES30.glBindVertexArray(0)
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, 0)
    }

    /** 换歌/重排时重置平滑状态（上游 resetKey effect）。 */
    private fun checkReset(resetKey: String) {
        if (lastResetKey == resetKey) return
        lastResetKey = resetKey
        previousPlaybackTime = null
        elastic = DioramaParticleElasticState()
        pool.clear()
        trackers = List(RIPPLE_BANDS.size) { DioramaBandTracker() }
    }

    private fun spawnRipple(bandIndex: Int, strength: Double, now: Double, corridor: Boolean, readHeadAlong: Double) {
        val seed = DioramaConst.hashSeed("diorama-ripple:${pool.spawned}").toDouble()
        val preset = RIPPLE_BANDS[bandIndex]
        val height = DioramaConst.seededUnit(seed + 1)
        val spread = DioramaConst.seededUnit(seed + 2)
        val pace = DioramaConst.seededUnit(seed + 3)
        val cursor = pool.cursor[bandIndex]
        val offset = (bandIndex * RIPPLE_SLOTS_PER_BAND + cursor) * 4
        if (corridor) {
            pool.sources[offset] = (readHeadAlong + 0.4 + DioramaConst.seededUnit(seed + 4) * 2.2).toFloat()
            pool.sources[offset + 1] = (DioramaConst.seededUnit(seed + 5) * Math.PI * 2).toFloat()
            pool.sources[offset + 2] = 0f
        } else {
            val up = DioramaConst.seededUnit(seed + 4) * 2 - 1
            val around = DioramaConst.seededUnit(seed + 5) * Math.PI * 2
            val ring = sqrt(max(0.0, 1 - up * up))
            pool.sources[offset] = (ring * cos(around)).toFloat()
            pool.sources[offset + 1] = up.toFloat()
            pool.sources[offset + 2] = (ring * sin(around)).toFloat()
        }
        pool.sources[offset + 3] = now.toFloat()
        pool.shapes[offset] = (preset.strength * strength * (0.7 + height * 0.6)).toFloat()
        pool.shapes[offset + 1] = (preset.speed * (0.8 + pace * 0.45)).toFloat()
        pool.shapes[offset + 2] = (preset.width * (0.78 + spread * 0.5)).toFloat()
        pool.shapes[offset + 3] = preset.wavenumber.toFloat()
        pool.cursor[bandIndex] = (cursor + 1) % RIPPLE_SLOTS_PER_BAND
        pool.spawned += 1
    }

    /**
     * 每帧推进 + 绘制。
     *
     * @param mode 几何模式；@param bass/mid/treble 0..1 频段（来自 RealtimeFrame）；
     * @param audioLevel 响应滑杆 gain（motion.audioLevel）；@param now 播放秒；
     * @param delta 帧间隔秒；@param transitionActive 转场飞行中；
     * @param readHeadLine 读头行号；@param resetKey 换歌重置键；
     * @param beatClock 全局节拍时钟（智能动感）；@param view/proj/cameraPos/cameraQuat 相机；
     * @param viewportHeight 绘制缓冲像素高；@param glowEnabled/glowIntensity 辉光；
     * @param primary/accent/secondary/background 主题色（线性 Rgb）。
     */
    fun updateAndDraw(
        mode: DioramaGeometryMode,
        bass: Double, mid: Double, treble: Double,
        audioLevel: Double,
        now: Double, delta: Double,
        transitionActive: Boolean,
        readHeadLine: Int,
        resetKey: String,
        beatClock: DioramaBeatClock,
        view: FloatArray, proj: FloatArray, cameraPos: dev.folia.domain.lyrics.diorama.Vec3,
        viewportHeight: Int,
        glowEnabled: Boolean, glowIntensity: Double,
        primary: Rgb, accent: Rgb, secondary: Rgb, background: Rgb,
    ) {
        if (!isReady()) return
        val dt = min(delta, 0.5)
        checkReset(resetKey)

        // 上游频段是 0..255，这里已经是 0..1（去掉 /255）。
        val bassTarget = min(1.0, bass)
        val midTarget = min(1.0, mid)
        val trebleTarget = min(1.0, treble)
        val bassSig = stepDioramaBandTracker(trackers[0], bassTarget, dt)
        val midSig = stepDioramaBandTracker(trackers[1], midTarget, dt)
        val trebleSig = stepDioramaBandTracker(trackers[2], trebleTarget, dt)
        val response = resolveDioramaParticleAudioResponse(bassSig, midSig)

        // 拍计数由时钟自己步进（本端在 BeatClock.step 里维护单调 fired counts）；这里只差分。
        val beatTriggers = beatClock.consumeTriggers()
        val beatFxActive = beatClock.isReadyNow()
        val gain = max(0.0, audioLevel)

        // flowTime 跟播放走；不连续时重置时钟与涟漪池。
        val playbackTime = max(0.0, now)
        val prev = previousPlaybackTime
        val playbackDelta = if (prev == null) 0.0 else playbackTime - prev
        val discontinuity = prev == null || playbackDelta < -0.05 || playbackDelta > 0.5
        if (discontinuity) {
            flowTime = playbackTime * 0.28
            pool.clear()
        } else if (playbackDelta > 0) {
            flowTime += playbackDelta * response.flowSpeed
        }
        previousPlaybackTime = playbackTime

        // 音频/节拍 → 涟漪源（唯一边界）。
        val isCorridor = mode == DioramaGeometryMode.CORRIDOR
        val readHeadAlong = readHeadLine * CORRIDOR_UNITS_PER_LINE
        if (gain > 0.001) {
            for (index in 0 until 3) {
                val sig = when (index) {
                    0 -> bassSig
                    1 -> midSig
                    else -> trebleSig
                }
                if (!sig.onset) continue
                if (beatFxActive && index < 2) continue
                spawnRipple(index, sig.transient, flowTime, isCorridor, readHeadAlong)
            }
            if (beatFxActive) {
                if (beatTriggers.downbeat && beatClock.intensityOf("downbeat") > 0) {
                    val ripple = resolveDioramaBeatRipple(
                        "downbeat", false, beatClock.intensityOf("downbeat"), beatClock.getTrackScale(),
                    )
                    if (ripple.strength > 0) spawnRipple(ripple.index, ripple.strength, flowTime, isCorridor, readHeadAlong)
                }
                if (beatTriggers.beat && beatClock.intensityOf("beat") > 0) {
                    val ripple = resolveDioramaBeatRipple(
                        "beat", false, beatClock.intensityOf("beat"), beatClock.getTrackScale(),
                    )
                    if (ripple.strength > 0) spawnRipple(ripple.index, ripple.strength, flowTime, isCorridor, readHeadAlong)
                }
            }
        }

        // 弹性脉冲：智能动感时用已乘强度的两条包络，否则用音频响应。
        val pulseTarget = if (beatFxActive) {
            resolveDioramaBeatClusterPulse(beatClock.scaledBeatImpact, beatClock.scaledDownbeatImpact)
        } else {
            response.clusterPulse
        }
        val elasticPulse = stepDioramaParticleElasticResponse(
            elastic, resolveDioramaPulseTarget(pulseTarget, gain, isCorridor), dt,
        )

        // 颜色：目标对比适配只在输入色变化时重算（内含多次 WCAG/幂运算），否则沿用缓存目标色。
        if (!contrastValid || contrastPrimary != primary || contrastAccent != accent ||
            contrastSecondary != secondary || contrastBackground != background) {
            targetColors = resolveDioramaParticleContrastColors(
                DioramaParticleColors(primary, accent, secondary), background,
            )
            contrastPrimary = primary; contrastAccent = accent
            contrastSecondary = secondary; contrastBackground = background
            contrastValid = true
        }
        val colorAmount = 1 - exp(-1.2 * dt)
        curPrimary = curPrimary.lerp(targetColors.primary, colorAmount)
        curAccent = curAccent.lerp(targetColors.accent, colorAmount)
        curSecondary = curSecondary.lerp(targetColors.secondary, colorAmount)

        // 凝聚度：飞行中散开，锁定歌词并保持后才重新聚拢。
        lockedSeconds = if (transitionActive) 0.0 else min(FORMATION_SETTLE_SECONDS, lockedSeconds + dt)
        val formationTarget = if (!transitionActive && lockedSeconds >= FORMATION_SETTLE_SECONDS) 1.0 else 0.0
        formation = stepDioramaEnvelope(formation, formationTarget, 1.5, 3.2, dt)

        val amplitude = gain * (if (isCorridor) {
            min(CORRIDOR_MAX_SWELL, CORRIDOR_QUIET_SWELL + bassSig.sustained * 0.18 + midSig.sustained * 0.08)
        } else CLOUD_SWELL)
        val flow = if (isCorridor) 1.0 else 0.0
        val scatter = if (isCorridor) 6.0 else 1.4
        val sizeBase = if (isCorridor) 0.072 else 0.05
        val sizeGain = if (isCorridor) 0.34 else 0.3
        val centroid = min(1.0, 0.2 + trebleSig.sustained * 0.8)
        val maxSwell = if (isCorridor) CORRIDOR_MAX_SWELL_REACH else CLOUD_MAX_SWELL_REACH

        GLES30.glUseProgram(program)
        GLES30.glUniformMatrix4fv(u.projection, 1, false, proj, 0)
        GLES30.glUniformMatrix4fv(u.view, 1, false, view, 0)
        GLES30.glUniform3f(u.cameraPos, cameraPos.x.toFloat(), cameraPos.y.toFloat(), cameraPos.z.toFloat())
        GLES30.glUniform1f(u.time, flowTime.toFloat())
        GLES30.glUniform1f(u.corridor, if (isCorridor) 1f else 0f)
        GLES30.glUniform1f(u.amplitude, amplitude.toFloat())
        GLES30.glUniform1f(u.maxSwell, maxSwell.toFloat())
        GLES30.glUniform1f(u.waveNumberMax, waveNumberMax.toFloat())
        GLES30.glUniform1f(u.detail, min(1.0, trebleSig.sustained * gain).toFloat())
        GLES30.glUniform4fv(u.rippleSource, 1, pool.sources, 0)
        GLES30.glUniform4fv(u.rippleShape, 1, pool.shapes, 0)
        GLES30.glUniform1f(u.offsetGain, (midSig.sustained * gain).toFloat())
        GLES30.glUniform1f(u.flow, flow.toFloat())
        GLES30.glUniform1f(u.formation, formation.toFloat())
        GLES30.glUniform1f(u.scatter, scatter.toFloat())
        GLES30.glUniform1f(u.pulse, elasticPulse.toFloat())
        GLES30.glUniform1f(u.spectralCentroid, centroid.toFloat())
        GLES30.glUniform1f(u.viewportHeight, viewportHeight.toFloat())
        GLES30.glUniform1f(u.sizeBase, sizeBase.toFloat())
        GLES30.glUniform1f(u.sizeGain, sizeGain.toFloat())
        GLES30.glUniform3f(u.primary, curPrimary.r.toFloat(), curPrimary.g.toFloat(), curPrimary.b.toFloat())
        GLES30.glUniform3f(u.accent, curAccent.r.toFloat(), curAccent.g.toFloat(), curAccent.b.toFloat())
        GLES30.glUniform3f(u.secondary, curSecondary.r.toFloat(), curSecondary.g.toFloat(), curSecondary.b.toFloat())

        GLES30.glEnable(GLES30.GL_BLEND)
        GLES30.glDisable(GLES30.GL_DEPTH_TEST)
        GLES30.glDisable(GLES30.GL_CULL_FACE)
        GLES30.glBindVertexArray(vao)

        // 先画辉光（renderOrder 3, additive），再画对比层（renderOrder 4, normal）。
        if (glowEnabled) {
            GLES30.glUniform1f(u.glowPass, 1f)
            GLES30.glUniform1f(u.glow, glowIntensity.toFloat())
            GLES30.glBlendFunc(GLES30.GL_ONE, GLES30.GL_ONE)
            GLES30.glDrawArrays(GLES30.GL_POINTS, 0, pointCount)
        }
        GLES30.glUniform1f(u.glowPass, 0f)
        GLES30.glUniform1f(u.glow, 0f)
        GLES30.glBlendFunc(GLES30.GL_ONE, GLES30.GL_ONE_MINUS_SRC_ALPHA)
        GLES30.glDrawArrays(GLES30.GL_POINTS, 0, pointCount)
        GLES30.glBindVertexArray(0)
    }

    fun release() {
        if (vbo != 0) GLES30.glDeleteBuffers(1, intArrayOf(vbo), 0)
        if (vao != 0) GLES30.glDeleteVertexArrays(1, intArrayOf(vao), 0)
        if (program != 0) GLES30.glDeleteProgram(program)
        program = 0; vao = 0; vbo = 0; pointCount = 0
    }
}
