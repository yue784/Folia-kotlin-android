package dev.folia.player.ui.player.lyric.lumiere

import android.opengl.GLES20
import dev.folia.domain.lyrics.lumiere.LightRig
import dev.folia.domain.lyrics.lumiere.LumiereTransform
import dev.folia.domain.lyrics.lumiere.LUMIERE_MAX_BEAMS
import dev.folia.domain.lyrics.lumiere.ResolvedBeam
import dev.folia.gl.GlFullscreenPass

/**
 * 光场：多束体积光 × 烟雾密度（丁达尔）、烟雾底色、光源眩光、焦散、干涉条纹。
 *
 * 移植自上游 `light/lightFieldShader.ts`，片元着色器与 [dev.folia.domain.lyrics.lumiere.beamMask]
 * **一字不差**（改一边要改另一边）：字与浮尘的亮度按 CPU 那一份算，光场按 GLSL 这一份画，
 * 两边一致，光柱扫到哪里，哪里的字就亮。
 *
 * 输出是合法的预乘颜色、alpha = 三通道最大值：普通混合下 ≈ screen，不依赖加色混合，
 * 叠在透明底上、整体淡出时都一样。
 *
 * 必须在 GL 线程创建 / 使用。
 */
class LumiereLightField(private var widthPx: Int, private var heightPx: Int) {

    private val pass = GlFullscreenPass(FRAGMENT)

    private val beamALoc = pass.uniform("uBeamA[0]")
    private val beamBLoc = pass.uniform("uBeamB[0]")
    private val beamCLoc = pass.uniform("uBeamC[0]")
    private val beamDLoc = pass.uniform("uBeamD[0]")
    private val beamELoc = pass.uniform("uBeamE[0]")
    private val beamFLoc = pass.uniform("uBeamF[0]")
    private val frameLoc = pass.uniform("uFrame")
    private val fogALoc = pass.uniform("uFogA")
    private val fogBLoc = pass.uniform("uFogB")
    private val fogColorLoc = pass.uniform("uFogColor")
    private val glareLoc = pass.uniform("uGlare")
    private val glareBLoc = pass.uniform("uGlareB")
    private val glareColorLoc = pass.uniform("uGlareColor")
    private val darkLoc = pass.uniform("uDark")
    private val causticLoc = pass.uniform("uCaustic")
    private val causticFloorLoc = pass.uniform("uCausticFloor")
    private val causticBLoc = pass.uniform("uCausticB")
    private val waveLoc = pass.uniform("uWave")
    private val waveBLoc = pass.uniform("uWaveB")
    private val shieldLoc = pass.uniform("uShield")
    private val shieldBLoc = pass.uniform("uShieldB")
    private val camLoc = pass.uniform("uCam")
    private val camPivotLoc = pass.uniform("uCamPivot")

    private val beamA = FloatArray(LUMIERE_MAX_BEAMS * 4)
    private val beamB = FloatArray(LUMIERE_MAX_BEAMS * 4)
    private val beamC = FloatArray(LUMIERE_MAX_BEAMS * 4)
    private val beamD = FloatArray(LUMIERE_MAX_BEAMS * 4)
    private val beamE = FloatArray(LUMIERE_MAX_BEAMS * 4)
    private val beamF = FloatArray(LUMIERE_MAX_BEAMS * 4)

    /** 一帧的输入。坐标与上游一致：位置用高度单位，已是解析过的 [ResolvedBeam]。 */
    class Frame(
        val beams: List<ResolvedBeam>,
        val rig: LightRig,
        val time: Double,
        /** 烟雾的整体浓度倍率（tuning）。 */
        val fogScale: Double,
        /** 光色（0..1），给烟雾底色与眩光。 */
        val color: Triple<Double, Double, Double>,
        /** 眩光的整体倍率（进退场、tuning）。 */
        val glareScale: Double,
        /** 烟雾倍频数（画质）。 */
        val octaves: Double,
        /** 文字区（画面比例的中心与宽高），干涉条纹在这里压暗。 */
        val textRegion: TextRegion? = null,
        /** 运镜：把屏幕像素映回舞台坐标，光场才跟着一起推近 / 平移。 */
        val camera: LumiereTransform? = null,
    )

    /** 文字区（画面比例）。 */
    data class TextRegion(val cx: Double, val cy: Double, val w: Double, val h: Double)

    fun resize(width: Int, height: Int) {
        widthPx = width
        heightPx = height
    }

    /** 画到当前绑定的帧缓冲（覆盖整屏，预乘 alpha）。 */
    fun draw(frame: Frame) {
        val aspect = if (heightPx > 0) widthPx.toDouble() / heightPx else 1.0
        beamA.fill(0f)
        beamB.fill(0f)
        beamC.fill(0f)
        beamD.fill(0f)
        beamE.fill(0f)
        beamF.fill(0f)
        frame.beams.forEachIndexed { index, beam ->
            if (index >= LUMIERE_MAX_BEAMS) return@forEachIndexed
            val o = index * 4
            beamA[o] = beam.ox.toFloat()
            beamA[o + 1] = beam.oy.toFloat()
            beamA[o + 2] = beam.dx.toFloat()
            beamA[o + 3] = beam.dy.toFloat()
            beamB[o] = beam.halfWidth.toFloat()
            beamB[o + 1] = beam.tanSpread.toFloat()
            beamB[o + 2] = beam.softness.toFloat()
            beamB[o + 3] = beam.length.toFloat()
            beamC[o] = beam.intensity.toFloat()
            beamC[o + 1] = beam.streaks.toFloat()
            beamC[o + 2] = beam.streakFreq.toFloat()
            beamC[o + 3] = beam.streakPhase.toFloat()
            beamD[o] = beam.r.toFloat()
            beamD[o + 1] = beam.g.toFloat()
            beamD[o + 2] = beam.b.toFloat()
            beamD[o + 3] = beam.core.toFloat()
            beamE[o] = beam.goboPattern.toFloat()
            beamE[o + 1] = beam.goboFreq.toFloat()
            beamE[o + 2] = beam.goboDuty.toFloat()
            beamE[o + 3] = beam.goboPhase.toFloat()
            beamF[o] = beam.spectrum.toFloat()
            beamF[o + 1] = beam.reach.toFloat()
        }
        val count = minOf(frame.beams.size, LUMIERE_MAX_BEAMS)

        pass.drawAlpha(0) { p ->
            GLES20.glUniform4fv(beamALoc, count, beamA, 0)
            GLES20.glUniform4fv(beamBLoc, count, beamB, 0)
            GLES20.glUniform4fv(beamCLoc, count, beamC, 0)
            GLES20.glUniform4fv(beamDLoc, count, beamD, 0)
            GLES20.glUniform4fv(beamELoc, count, beamE, 0)
            GLES20.glUniform4fv(beamFLoc, count, beamF, 0)

            GLES20.glUniform4f(frameLoc, widthPx.toFloat(), heightPx.toFloat(), frame.time.toFloat(), count.toFloat())
            val fog = frame.rig.fog
            GLES20.glUniform4f(
                fogALoc,
                (fog.density * frame.fogScale).toFloat(),
                fog.tyndallBase.toFloat(),
                fog.scale.toFloat(),
                fog.warp.toFloat(),
            )
            GLES20.glUniform4f(
                fogBLoc,
                fog.driftX.toFloat(),
                fog.driftY.toFloat(),
                (fog.ambient * frame.fogScale).toFloat(),
                frame.octaves.toFloat(),
            )
            GLES20.glUniform3f(fogColorLoc, frame.color.first.toFloat(), frame.color.second.toFloat(), frame.color.third.toFloat())

            val glare = frame.rig.glare
            GLES20.glUniform4f(
                glareLoc,
                if (glare != null) (glare.x * aspect).toFloat() else 0f,
                if (glare != null) glare.y.toFloat() else 0f,
                if (glare != null) glare.radius.toFloat() else 0f,
                if (glare != null) (glare.intensity * frame.glareScale).toFloat() else 0f,
            )
            GLES20.glUniform4f(glareBLoc, if (glare != null) glare.streak.toFloat() else 0f, 0f, 0f, 0f)
            GLES20.glUniform3f(glareColorLoc, frame.color.first.toFloat(), frame.color.second.toFloat(), frame.color.third.toFloat())

            // 暗场底由运行时铺在所有场景之下（LumiereDarkField），着色器这一路恒为 0。
            GLES20.glUniform4f(darkLoc, 0f, 0f, 0f, 0f)

            val caustic = frame.rig.caustic
            GLES20.glUniform4f(
                causticLoc,
                if (caustic != null) caustic.scale.toFloat() else 0f,
                if (caustic != null) caustic.speed.toFloat() else 0f,
                if (caustic != null) caustic.inBeam.toFloat() else 0f,
                if (caustic != null) 1f else 0f,
            )
            val floor = caustic?.floor
            GLES20.glUniform4f(
                causticFloorLoc,
                if (floor != null) (floor.cx * aspect).toFloat() else 0f,
                if (floor != null) floor.cy.toFloat() else 0f,
                if (floor != null) (floor.rx * aspect).toFloat() else 0f,
                if (floor != null) floor.ry.toFloat() else 0f,
            )
            GLES20.glUniform4f(
                causticBLoc,
                if (floor != null) (floor.strength * frame.glareScale).toFloat() else 0f,
                0f, 0f, 0f,
            )

            val wave = frame.rig.wave
            GLES20.glUniform4f(
                waveLoc,
                if (wave != null) wave.mode.id.toFloat() else 0f,
                if (wave != null) wave.frequency.toFloat() else 0f,
                if (wave != null) wave.speed.toFloat() else 0f,
                if (wave != null) (wave.strength * frame.glareScale).toFloat() else 0f,
            )
            GLES20.glUniform4f(
                waveBLoc,
                if (wave != null) (wave.cx * aspect).toFloat() else 0f,
                if (wave != null) wave.cy.toFloat() else 0f,
                if (wave != null) wave.radius.toFloat() else 0f,
                if (wave != null) wave.separation.toFloat() else 0f,
            )

            val region = frame.textRegion
            GLES20.glUniform4f(
                shieldLoc,
                if (region != null) (region.cx * aspect).toFloat() else 0f,
                if (region != null) region.cy.toFloat() else 0f,
                if (region != null) (region.w * aspect / 2).toFloat() else 1f,
                if (region != null) (region.h / 2).toFloat() else 1f,
            )
            GLES20.glUniform4f(
                shieldBLoc,
                if (region != null && wave != null) wave.shield.toFloat() else 0f,
                0f, 0f, 0f,
            )

            val cam = frame.camera
            GLES20.glUniform4f(
                camLoc,
                if (cam != null) cam.x.toFloat() else 0f,
                if (cam != null) cam.y.toFloat() else 0f,
                if (cam != null) cam.scale.toFloat() else 1f,
                if (cam != null) cam.rotation.toFloat() else 0f,
            )
            GLES20.glUniform4f(
                camPivotLoc,
                if (cam != null) cam.pivotX.toFloat() else 0f,
                if (cam != null) cam.pivotY.toFloat() else 0f,
                0f, 0f,
            )
        }
    }

    fun release() {
        pass.release()
    }

    private companion object {
        const val MAX_BEAMS = LUMIERE_MAX_BEAMS

        val FRAGMENT = """#version 300 es
precision highp float;
in vec2 vUv;
out vec4 outColor;

#define MAX_BEAMS $MAX_BEAMS

uniform vec4 uBeamA[MAX_BEAMS]; // ox, oy, dx, dy
uniform vec4 uBeamB[MAX_BEAMS]; // halfWidth, tanSpread, softness, length
uniform vec4 uBeamC[MAX_BEAMS]; // intensity, streaks, streakFreq, streakPhase
uniform vec4 uBeamD[MAX_BEAMS]; // r, g, b, core
uniform vec4 uBeamE[MAX_BEAMS]; // 窗影：pattern, frequency, duty, phase
uniform vec4 uBeamF[MAX_BEAMS]; // 色散, 射程, 0, 0
uniform vec4 uFrame;            // width, height, time, beamCount
uniform vec4 uFogA;             // density, tyndallBase, scale, warp
uniform vec4 uFogB;             // driftX, driftY, ambient, octaves
uniform vec3 uFogColor;
uniform vec4 uGlare;            // x, y, radius, intensity
uniform vec4 uGlareB;           // streak, 0, 0, 0
uniform vec3 uGlareColor;
uniform vec4 uDark;             // 暗场底：预乘颜色 rgb、alpha
uniform vec4 uCaustic;          // 焦散：scale, speed, inBeam, enabled
uniform vec4 uCausticFloor;     // 池底：cx, cy, rx, ry（高度单位）
uniform vec4 uCausticB;         // 池底亮度, 0, 0, 0
uniform vec4 uWave;             // 干涉：mode, frequency, speed, strength
uniform vec4 uWaveB;            // cx, cy, radius, separation（高度单位）
uniform vec4 uShield;           // 文字区：cx, cy, rx, ry（高度单位）
uniform vec4 uShieldB;          // x：文字区里条纹压暗多少
uniform vec4 uCam;              // 运镜：posX, posY, scale, rotation
uniform vec4 uCamPivot;         // 运镜：pivotX, pivotY, 0, 0

float hash11(float x) {
    float p = fract(x * 0.1031);
    p *= p + 33.33;
    p *= p + p;
    return fract(p);
}

float hash12(vec2 p) {
    vec3 p3 = fract(vec3(p.xyx) * 0.1031);
    p3 += dot(p3, p3.yzx + 33.33);
    return fract((p3.x + p3.y) * p3.z);
}

float valueNoise1(float x) {
    float i = floor(x);
    float f = x - i;
    float u = f * f * (3.0 - 2.0 * f);
    return mix(hash11(i), hash11(i + 1.0), u);
}

float valueNoise2(vec2 p) {
    vec2 i = floor(p);
    vec2 f = p - i;
    vec2 u = f * f * (3.0 - 2.0 * f);
    float a = hash12(i);
    float b = hash12(i + vec2(1.0, 0.0));
    float c = hash12(i + vec2(0.0, 1.0));
    float d = hash12(i + vec2(1.0, 1.0));
    return mix(mix(a, b, u.x), mix(c, d, u.x), u.y);
}

float fbm(vec2 p, float octaves) {
    float sum = 0.0;
    float amp = 0.5;
    float norm = 0.0;
    mat2 rot = mat2(0.8, -0.6, 0.6, 0.8);
    for (int i = 0; i < 6; i++) {
        if (float(i) >= octaves) break;
        sum += amp * valueNoise2(p);
        norm += amp;
        p = rot * p * 2.03 + vec2(17.1, 9.2);
        amp *= 0.5;
    }
    return sum / max(norm, 1e-4);
}

float fogField(vec2 p, float t) {
    vec2 drift = uFogB.xy * t;
    vec2 q = (p - drift) * uFogA.z;
    float octaves = uFogB.w;
    vec2 w = vec2(
        fbm(q + vec2(0.0, t * 0.07), 3.0),
        fbm(q + vec2(5.2, 1.3) - vec2(t * 0.05, 0.0), 3.0)
    );
    float n = fbm(q + uFogA.w * (w - 0.5) * 2.0, octaves);
    // 拉开对比：烟是一缕一缕的，不是均匀的灰。
    return smoothstep(0.28, 0.82, n);
}

// 透光条：fract(x) 落在 [0, duty) 里为 1，边缘柔化（与 CPU 的 band 相同）。
float band(float x, float duty) {
    float f = fract(x);
    return min(1.0, 1.0 - smoothstep(duty - 0.06, duty + 0.06, f) + smoothstep(0.94, 1.0, f));
}

// 窗影图样：u 为截面横向位置 -1..1，v 为沿光束的距离。
float goboPattern(vec4 E, float u, float v) {
    float pattern = E.x;
    if (pattern < 1.5) return band(u * E.y * 0.5 + E.w, E.z);
    if (pattern < 2.5) return smoothstep(E.z * 0.5, E.z * 0.5 + 0.08, abs(u));
    if (pattern < 3.5) return band(u * E.y * 0.5 + v * E.y * 0.8 + E.w, E.z) * band(u * E.y * 0.5 - v * E.y * 0.8 - E.w, E.z);
    return smoothstep(E.z - 0.12, E.z + 0.12, valueNoise2(vec2(u * E.y, v * E.y * 0.6 + E.w)));
}

// 窗影（与 CPU 的 goboMask 相同）：影子里仍透过 12% 的散射光。
float goboMask(vec4 E, float u, float v) {
    if (E.x < 0.5) return 1.0;
    return 0.12 + 0.88 * goboPattern(E, u, v);
}

// 返回 (强度, 截面横向位置 -1..1)。
vec2 beamMask(vec4 A, vec4 B, vec4 C, float coreAmount, vec4 E, float reach, vec2 p) {
    vec2 d = p - A.xy;
    float along = dot(d, A.zw);
    if (along <= 0.0) return vec2(0.0);
    float signedPerp = d.x * -A.w + d.y * A.z;
    // 取绝对值：会聚的光束过了焦点再散开。
    float half_ = abs(B.x + along * B.y) + 1e-4;
    float s = abs(signedPerp) / half_;
    float edge = smoothstep(1.0, 1.0 - max(B.z, 0.02), s);
    if (edge <= 0.0) return vec2(0.0);
    float signedS = s * sign(signedPerp);
    float streak = 1.0 - C.y + C.y * valueNoise1(signedS * C.z + C.w);
    float core = 1.0 - coreAmount + coreAmount * (1.0 - s * s);
    float falloff = exp(-along / max(B.w, 0.001));
    float reachMask = reach > 0.0 ? 1.0 - smoothstep(reach - max(0.04, half_ * 2.5), reach, along) : 1.0;
    float start = smoothstep(0.0, abs(B.x) * 2.0 + 0.01, along);
    return vec2(edge * streak * core * falloff * goboMask(E, signedS, along) * reachMask * start * C.x, signedS);
}

// 色散：截面横向位置 -> 光谱色（红在一侧、紫在另一侧）。
vec3 spectrumColor(float u) {
    float h = clamp(0.5 + 0.5 * u, 0.0, 1.0) * 0.8;
    vec3 k = clamp(abs(fract(vec3(h) + vec3(0.0, 2.0 / 3.0, 1.0 / 3.0)) * 6.0 - 3.0) - 1.0, 0.0, 1.0);
    return mix(vec3(1.0), k, 0.85);
}

// 焦散（水面焦散的经典迭代，去掉取模，连续不接缝）。
float causticField(vec2 p, float t) {
    vec2 q = p * uCaustic.x * 6.2831853 - 250.0;
    vec2 i = q;
    float c = 1.0;
    float inten = 0.005;
    for (int n = 0; n < 4; n++) {
        float tt = t * (1.0 - (3.5 / float(n + 1)));
        i = q + vec2(cos(tt - i.x) + sin(tt + i.y), sin(tt - i.y) + cos(tt + i.x));
        c += 1.0 / length(vec2(q.x / (sin(i.x + tt) / inten), q.y / (cos(i.y + tt) / inten)));
    }
    c /= 4.0;
    c = 1.17 - pow(c, 1.4);
    return clamp(pow(abs(c), 8.0), 0.0, 3.0);
}

// 干涉与衍射：在一块圆形区域里发光的条纹。
float wavePattern(vec2 p, float t) {
    vec2 d = p - uWaveB.xy;
    float radius = max(uWaveB.z, 1e-3);
    float r = length(d) / radius;
    float mask = smoothstep(1.0, 0.55, r);
    float mode = uWave.x;
    float f = uWave.y;
    float phase = t * uWave.z;
    float v;
    if (mode < 1.5) {
        v = 0.5 + 0.5 * cos(r * r * f * 6.0 - phase);
    } else if (mode < 2.5) {
        // 双缝：条纹离中心越远越弯（双曲线），包络是椭圆，不是矩形。
        float x = d.x / radius;
        float y = d.y / radius;
        float xc = x * (1.0 + 0.35 * y * y);
        v = pow(cos(xc * f * 3.0 - phase * 0.3), 2.0) * exp(-xc * xc * 2.5);
        mask = smoothstep(1.0, 0.25, length(vec2(x * 0.85, y * 1.5)));
    } else if (mode < 3.5) {
        vec2 s1 = vec2(-uWaveB.w * 0.5, 0.0);
        float d1 = length(d - s1);
        float d2 = length(d + s1);
        v = (0.5 + 0.5 * cos((d1 - d2) * f * 20.0)) * (0.5 + 0.5 * cos((d1 + d2) * f * 6.0 - phase));
    } else {
        float x = r * f * 4.0 + 1e-3;
        float sc = sin(x) / x;
        v = min(sc * sc * 4.0, 1.5);
    }
    // 文字区里压暗，字压在条纹上还读得清。
    vec2 q = (p - uShield.xy) / max(uShield.zw, vec2(1e-3));
    float shield = 1.0 - uShieldB.x * smoothstep(1.0, 0.35, length(q));
    return v * mask * shield * uWave.w;
}

void main(void) {
    // 屏幕像素经运镜的逆变换回到舞台坐标：光场与其它层一起推近、平移。
    vec2 q = vUv * uFrame.xy;
    vec2 d = q - uCam.xy;
    float cr = cos(-uCam.w);
    float sr = sin(-uCam.w);
    vec2 r = vec2(d.x * cr - d.y * sr, d.x * sr + d.y * cr) / max(uCam.z, 1e-4);
    vec2 scene = uCamPivot.xy + r;
    vec2 p = scene / uFrame.y;
    float t = uFrame.z;

    float density = fogField(p, t);
    float tyndall = uFogA.y + (1.0 - uFogA.y) * density * uFogA.x;

    float caustic = uCaustic.w > 0.5 ? causticField(p, t * uCaustic.y + 23.0) : 0.0;
    float causticLift = mix(1.0, 0.25 + 1.5 * caustic, uCaustic.w > 0.5 ? uCaustic.z : 0.0);

    vec3 light = vec3(0.0);
    int count = int(uFrame.w + 0.5);
    for (int i = 0; i < MAX_BEAMS; i++) {
        if (i >= count) break;
        vec4 D = uBeamD[i];
        vec2 m = beamMask(uBeamA[i], uBeamB[i], uBeamC[i], D.w, uBeamE[i], uBeamF[i].y, p);
        vec3 color = D.rgb;
        float spectrum = uBeamF[i].x;
        if (spectrum > 0.0) color = mix(color, spectrumColor(m.y) * max(max(color.r, color.g), color.b), spectrum);
        light += color * m.x;
    }
    light *= tyndall * causticLift;

    // 池底的焦散光斑（不靠烟，直接亮）。
    if (uCaustic.w > 0.5 && uCausticB.x > 0.0) {
        vec2 e = (p - uCausticFloor.xy) / max(uCausticFloor.zw, vec2(1e-3));
        light += uFogColor * caustic * uCausticB.x * smoothstep(1.0, 0.6, length(e));
    }
    // 干涉条纹。
    if (uWave.x > 0.5) light += uFogColor * wavePattern(p, t);

    // 光束之外的烟：很淡，只给暗场一点空间感。
    light += uFogColor * density * uFogB.z;

    // 光源眩光：亮核 + 大半径柔光 + 横向拉丝。
    if (uGlare.w > 0.0) {
        vec2 g = p - uGlare.xy;
        float r = max(uGlare.z, 1e-3);
        float dist = length(g);
        float glare = exp(-dist / r) * 0.55 + exp(-(dist * dist) / (r * r * 0.03));
        float streak = exp(-abs(g.y) / (r * 0.035)) * exp(-abs(g.x) / (r * 7.0)) * uGlareB.x;
        light += uGlareColor * (glare + streak) * uGlare.w;
    }

    // 保持色相的压缩：按最大通道压到 0..1，只在极亮处微微发白（逐通道压缩会把金色压成白色）。
    float peak = max(max(light.r, light.g), light.b);
    float mapped = 1.0 - exp(-peak);
    vec3 c = peak > 1e-5 ? light / peak * mapped : vec3(0.0);
    c = mix(c, vec3(mapped), 0.3 * mapped * mapped * mapped);
    // 抖动，免得暗部渐变在 8 位视频里出色带（按像素坐标，确定性）。
    c += (hash12(gl_FragCoord.xy) - 0.5) / 255.0;
    c = clamp(c, 0.0, 1.0);
    float a = max(max(c.r, c.g), c.b);

    // 叠在暗场底上（预乘的 over）。
    vec3 rgb = c + uDark.rgb * (1.0 - a);
    float alpha = a + uDark.a * (1.0 - a);
    outColor = vec4(rgb, alpha);
}
"""
    }
}
