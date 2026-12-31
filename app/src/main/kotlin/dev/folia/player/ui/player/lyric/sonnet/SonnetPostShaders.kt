package dev.folia.player.ui.player.lyric.sonnet

/**
 * 商籁后处理的 GLSL 300 es 着色器（1:1 移植上游）：
 * `sonnetLensFilter.ts`、`sonnetPrintFilters.ts`、`sonnetGlitchFilter.ts`、
 * Pixi 8.21 `noise.frag` / `colorMatrixFilter.frag`，以及转场模糊的两趟高斯。
 * 统一 `precision highp float;`（对齐上游 `loadPixi.ts` 的 highp 修正，避免 fp16 溢出黑三角）。
 */
object SonnetPostShaders {
    /** 与上游 `pixiFilterVertex.ts` 等价：aPosition 是 0..1 的方块，vTextureCoord 按输入/输出尺寸换算。 */
    const val VS = """#version 300 es
precision highp float;
in vec2 aPosition;
out vec2 vTextureCoord;
uniform vec4 uInputSize;
uniform vec4 uOutputFrame;
uniform vec4 uOutputTexture;
void main(void) {
    vec2 position = aPosition * uOutputFrame.zw + uOutputFrame.xy;
    position.x = position.x * (2.0 / uOutputTexture.x) - 1.0;
    position.y = position.y * (2.0 * uOutputTexture.z / uOutputTexture.y) - uOutputTexture.z;
    gl_Position = vec4(position, 0.0, 1.0);
    vTextureCoord = aPosition * (uOutputFrame.zw * uInputSize.zw);
}"""

    private const val HEADER = """#version 300 es
precision highp float;
in vec2 vTextureCoord;
out vec4 finalColor;
uniform sampler2D uTexture;
uniform highp vec4 uInputSize;
uniform vec4 uInputClamp;
uniform highp vec4 uOutputFrame;
"""

    /** `sonnetLensFilter.ts`：径向桶形畸变 + 屏幕空间色散。 */
    const val LENS_FS = HEADER + """
uniform float uDistortion;
uniform float uDispersion;
vec2 screenToTextureUv(vec2 screenUv) {
    return screenUv * uOutputFrame.zw * uInputSize.zw;
}
vec4 sampleInside(vec2 uv) {
    if (uv.x < uInputClamp.x || uv.y < uInputClamp.y
        || uv.x > uInputClamp.z || uv.y > uInputClamp.w) {
        return vec4(0.0);
    }
    return texture(uTexture, uv);
}
void main(void) {
    vec2 screenUv = vTextureCoord * uInputSize.xy / max(uOutputFrame.zw, vec2(1.0));
    vec2 centered = screenUv - 0.5;
    float aspect = uOutputFrame.z / max(uOutputFrame.w, 1.0);
    centered.x *= aspect;
    float radiusSquared = dot(centered, centered);
    float curvature = uDistortion * 0.32;
    float radialScale = 1.0 - curvature * radiusSquared
        + curvature * 0.16 * radiusSquared * radiusSquared;
    vec2 lensCentered = centered * radialScale;
    lensCentered.x /= aspect;
    vec2 lensUv = lensCentered + 0.5;
    float radius = sqrt(radiusSquared);
    vec2 radialDirection = radius > 0.0001 ? centered / radius : vec2(0.0);
    float edgeWeight = smoothstep(0.12, 0.9, radius);
    vec2 dispersion = radialDirection * uDispersion * 0.012 * edgeWeight;
    dispersion.x /= aspect;
    vec4 center = sampleInside(screenToTextureUv(lensUv));
    vec4 redSample = sampleInside(screenToTextureUv(lensUv + dispersion));
    vec4 blueSample = sampleInside(screenToTextureUv(lensUv - dispersion));
    float alpha = max(center.a, max(redSample.a, blueSample.a));
    float coreWeight = 0.84 - clamp(uDispersion, 0.0, 1.0) * 0.18;
    vec3 core = center.rgb * coreWeight;
    vec3 separated = vec3(redSample.r, center.g, blueSample.b);
    vec3 color = max(core, separated);
    finalColor = vec4(color, alpha);
}"""

    /** Pixi 8.21 `noise.frag`：胶片颗粒，按 pass 像素坐标定种子。 */
    const val NOISE_FS = """#version 300 es
precision highp float;
in vec2 vTextureCoord;
out vec4 finalColor;
uniform sampler2D uTexture;
uniform float uNoise;
uniform float uSeed;
float rand(vec2 co) { return fract(sin(dot(co.xy, vec2(12.9898, 78.233))) * 43758.5453); }
void main() {
    vec4 color = texture(uTexture, vTextureCoord);
    float randomValue = rand(gl_FragCoord.xy * uSeed);
    float diff = (randomValue - 0.5) * uNoise;
    if (color.a > 0.0) { color.rgb /= color.a; }
    color.r += diff; color.g += diff; color.b += diff;
    color.rgb *= color.a;
    finalColor = color;
}"""

    /** Pixi 8.21 `colorMatrixFilter.frag` 的 `contrast(amount, false)` 专用形式。 */
    const val CONTRAST_FS = """#version 300 es
precision highp float;
in vec2 vTextureCoord;
out vec4 finalColor;
uniform sampler2D uTexture;
uniform float uAmount;
uniform vec4 uInputSize;
uniform vec4 uOutputFrame;
void main() {
    vec4 color = texture(uTexture, vTextureCoord);
    if (color.a > 0.0) { color.rgb /= color.a; }
    float v = uAmount + 1.0;
    float o = -0.5 * (v - 1.0);
    vec3 result = color.rgb * v + o;
    vec3 rgb = mix(color.rgb, result, 1.0);
    rgb *= color.a;
    finalColor = vec4(rgb, color.a);
}"""

    /** `sonnetPrintFilters.ts` 的 RGB 色偏（固定 25° 轴、约 1.25px）。 */
    const val RGB_SHIFT_FS = HEADER + """
uniform float uAmount;
vec4 sampleInside(vec2 uv) {
    if (uv.x < uInputClamp.x || uv.y < uInputClamp.y
        || uv.x > uInputClamp.z || uv.y > uInputClamp.w) {
        return vec4(0.0);
    }
    return texture(uTexture, uv);
}
void main(void) {
    vec2 offset = vec2(0.9063, 0.4226) * uAmount * 3.0 * uInputSize.zw;
    vec4 redSample = sampleInside(vTextureCoord + offset);
    vec4 center = sampleInside(vTextureCoord);
    vec4 blueSample = sampleInside(vTextureCoord - offset);
    float alpha = max(center.a, max(redSample.a, blueSample.a));
    float coreWeight = 0.84 - clamp(uAmount, 0.0, 1.0) * 0.18;
    vec3 core = center.rgb * coreWeight;
    vec3 separated = vec3(redSample.r, center.g, blueSample.b);
    finalColor = vec4(max(core, separated), alpha);
}"""

    /** `sonnetPrintFilters.ts` 的 CMYK 角度半调网点（CSS 像素 5px 单元）。 */
    const val HALFTONE_FS = """#version 300 es
precision highp float;
in vec2 vTextureCoord;
out vec4 finalColor;
uniform sampler2D uTexture;
uniform highp vec4 uInputSize;
uniform highp vec4 uInputPixel;
uniform float uAmount;
float dotScreen(vec2 fragCoord, float angle, float value, float cellSize, float edge) {
    float c = cos(angle);
    float s = sin(angle);
    vec2 rotated = mat2(c, s, -s, c) * fragCoord;
    float dist = length(fract(rotated / cellSize) - 0.5) * cellSize;
    float radius = sqrt(clamp(value, 0.0, 1.0)) * cellSize * 0.62;
    return 1.0 - smoothstep(radius - edge, radius + edge, dist);
}
void main(void) {
    vec4 color = texture(uTexture, vTextureCoord);
    if (color.a > 0.0) { color.rgb /= color.a; }
    float density = max(uInputPixel.x / uInputSize.x, 0.0001);
    vec2 cssCoord = gl_FragCoord.xy / density;
    float edge = 1.2 / density;
    float cellSize = 5.0;
    vec3 screened = vec3(
        dotScreen(cssCoord, radians(15.0), color.r, cellSize, edge),
        dotScreen(cssCoord, radians(75.0), color.g, cellSize, edge),
        dotScreen(cssCoord, radians(0.0), color.b, cellSize, edge)
    );
    color.rgb = mix(color.rgb, screened, uAmount);
    color.rgb *= color.a;
    finalColor = color;
}"""

    /** `sonnetPrintFilters.ts` 的固定暗角。 */
    const val VIGNETTE_FS = """#version 300 es
precision highp float;
in vec2 vTextureCoord;
out vec4 finalColor;
uniform sampler2D uTexture;
uniform highp vec4 uInputSize;
uniform highp vec4 uOutputFrame;
uniform float uAmount;
void main(void) {
    vec4 color = texture(uTexture, vTextureCoord);
    vec2 screenUv = vTextureCoord * uInputSize.xy / uOutputFrame.zw;
    vec2 centered = screenUv - 0.5;
    centered.x *= uOutputFrame.z / uOutputFrame.w;
    float vignette = clamp(smoothstep(0.52, 1.08, length(centered)) * uAmount * 0.6, 0.0, 1.0);
    finalColor = mix(color, vec4(0.0, 0.0, 0.0, 1.0), vignette);
}"""

    /** `sonnetGlitchFilter.ts`：黑白安全的水平切片撕裂（转场/智能动感）。 */
    const val GLITCH_FS = HEADER + """
uniform float uAmount;
uniform float uSeed;
float hash(vec2 value) {
    return fract(sin(dot(value, vec2(12.9898, 78.233))) * 43758.5453);
}
void main(void) {
    vec2 frameSize = max(uOutputFrame.zw, vec2(1.0));
    float screenY = vTextureCoord.y * uInputSize.y / frameSize.y;
    float shiftToUv = frameSize.x * uInputSize.z;
    float coarseBand = floor(screenY * 14.0);
    float fineBand = floor(screenY * 58.0);
    float coarseNoise = hash(vec2(coarseBand, uSeed));
    float fineNoise = hash(vec2(fineBand + 41.0, uSeed * 1.37));
    float coarseGate = step(0.58, coarseNoise);
    float fineGate = step(0.88, fineNoise);
    float coarseShift = (hash(vec2(coarseBand + 17.0, uSeed)) * 2.0 - 1.0)
        * coarseGate * uAmount * 0.1 * shiftToUv;
    float fineShift = (hash(vec2(fineBand + 73.0, uSeed)) * 2.0 - 1.0)
        * fineGate * uAmount * 0.037 * shiftToUv;
    vec2 sampleUv = vec2(vTextureCoord.x + coarseShift + fineShift, vTextureCoord.y);
    vec4 color = texture(uTexture, clamp(sampleUv, uInputClamp.xy, uInputClamp.zw));
    float tear = (coarseGate * (coarseNoise - 0.58) + fineGate * 0.12) * uAmount;
    color.rgb *= 1.0 + tear * 0.42;
    finalColor = color;
}"""

    /** Pixi BlurFilter 的两趟可分离高斯（kernelSize 5 → 9 抽头，quality 2）。 */
    const val BLUR_FS = """#version 300 es
precision highp float;
in vec2 vTextureCoord;
out vec4 finalColor;
uniform sampler2D uTexture;
uniform vec2 uStep;
uniform float uSigma;
void main(void) {
    float s = max(0.35, uSigma);
    float inv = 1.0 / (2.0 * s * s);
    vec4 acc = vec4(0.0);
    float sum = 0.0;
    for (int i = -4; i <= 4; i += 1) {
        float w = exp(-float(i * i) * inv);
        acc += texture(uTexture, vTextureCoord + uStep * float(i)) * w;
        sum += w;
    }
    finalColor = acc / sum;
}"""

    /** 把最后一张 pass 纹理抄到默认帧缓冲。 */
    const val BLIT_FS = """#version 300 es
precision highp float;
in vec2 vTextureCoord;
out vec4 finalColor;
uniform sampler2D uTexture;
void main(void) { finalColor = texture(uTexture, vTextureCoord); }"""
}
