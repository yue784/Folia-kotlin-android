package dev.folia.player.ui.player.lyric.tempera

/**
 * 凝彩的滤镜着色器集合（全部 GLSL ES 3.00）。
 *
 * 全部沿用 `TemperaFullscreenProgram` 的约定：`in vec2 vUv` 与离屏纹理同向（GL 底左原点）。
 * 需要 Pixi「左上原点 UV」语义的滤镜在片元里翻转：`uv = vec2(vUv.x, 1.0 - vUv.y)`，
 * 采样时再翻回 `tex(uv) = vec2(uv.x, 1.0 - uv.y)`；纯整帧拷贝/模糊/差色滤镜与原方向无关，
 * 直接采样 `vUv`。
 */
object TemperaShaders {

    const val BLIT = """#version 300 es
precision highp float;
in vec2 vUv;
uniform sampler2D uTexture;
uniform float uAlpha;
out vec4 outColor;
void main() {
    outColor = texture(uTexture, vUv) * uAlpha;
}
"""

    // 差色/染色滤镜（上游 `temperaDifferenceFilter.ts` 的 inversion / tintOnly 两种形态）。
    // uInversion = 1 时采样 uBackTexture 做反色；0 时只用色带着色。
    const val DIFFERENCE = """#version 300 es
precision highp float;
in vec2 vUv;
out vec4 outColor;

uniform sampler2D uTexture;
uniform sampler2D uBackTexture;
uniform int uInversion;
uniform vec2 uTexel;
uniform vec3 uInkColor;
uniform vec3 uPaperColor;
uniform float uInkLuminance;
uniform float uPaperLuminance;
uniform float uBias;
uniform vec3 uTintA;
uniform vec3 uTintB;
uniform vec3 uTintC;
uniform vec3 uTintD;
uniform float uTintAmount;
uniform float uTintLeft;
uniform float uTintWidth;
uniform float uAlpha;

vec3 sampleTint(float position) {
    float scaled = clamp(position, 0.0, 1.0) * 3.0;
    if (scaled < 1.0) return mix(uTintA, uTintB, scaled);
    if (scaled < 2.0) return mix(uTintB, uTintC, scaled - 1.0);
    return mix(uTintC, uTintD, scaled - 2.0);
}

float tintPosition() {
    return clamp((gl_FragCoord.x - uTintLeft) / max(uTintWidth, 1.0), 0.0, 1.0);
}

float directionLuminance(vec2 uv) {
    vec4 back = texture(uBackTexture, uv);
    vec3 straight = back.rgb / max(back.a, 1e-4);
    float lum = dot(straight, vec3(0.2126, 0.7152, 0.0722));
    return mix(uPaperLuminance, lum, clamp(back.a * 3.0, 0.0, 1.0));
}

void main() {
    vec4 front = texture(uTexture, vUv);
    vec3 tone;
    if (uInversion == 1) {
        float lum = directionLuminance(vUv) * 0.4
            + (directionLuminance(vUv + uTexel)
                + directionLuminance(vUv - uTexel)
                + directionLuminance(vUv + vec2(uTexel.x, -uTexel.y))
                + directionLuminance(vUv + vec2(-uTexel.x, uTexel.y))) * 0.15;
        float distanceToPaper = abs(lum - uPaperLuminance);
        float distanceToInk = abs(lum - uInkLuminance);
        tone = mix(uInkColor, uPaperColor, step(distanceToInk + uBias, distanceToPaper));
        if (uTintAmount > 0.0) {
            vec3 tint = sampleTint(tintPosition());
            float tintLuminance = max(dot(tint, vec3(0.2126, 0.7152, 0.0722)), 1e-3);
            float toneLuminance = dot(tone, vec3(0.2126, 0.7152, 0.0722));
            vec3 matched = clamp(tint * (toneLuminance / tintLuminance), 0.0, 1.0);
            tone = mix(tone, matched, uTintAmount);
        }
    } else {
        tone = uTintAmount > 0.0 ? sampleTint(tintPosition()) : uInkColor;
    }
    float alpha = front.a * uAlpha;
    outColor = vec4(tone * alpha, alpha);
}
"""

    // 透镜畸变（上游 `sonnetLensFilter.ts` 逐字转写；dispersion 恒 0 但保留通道）。
    const val LENS = """#version 300 es
precision highp float;
in vec2 vUv;
out vec4 outColor;

uniform sampler2D uTexture;
uniform vec2 uSize;
uniform vec4 uClamp;
uniform float uAspect;
uniform float uDistortion;
uniform float uDispersion;

vec4 sampleScreen(vec2 screenUv) {
    if (screenUv.x < uClamp.x || screenUv.y < uClamp.y
        || screenUv.x > uClamp.z || screenUv.y > uClamp.w) {
        return vec4(0.0);
    }
    return texture(uTexture, vec2(screenUv.x, 1.0 - screenUv.y));
}

void main() {
    vec2 screenUv = vec2(vUv.x, 1.0 - vUv.y);
    vec2 centered = screenUv - 0.5;
    float aspect = uAspect;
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

    vec4 center = sampleScreen(lensUv);
    vec4 redSample = sampleScreen(lensUv + dispersion);
    vec4 blueSample = sampleScreen(lensUv - dispersion);
    float alpha = max(center.a, max(redSample.a, blueSample.a));
    float coreWeight = 0.84 - clamp(uDispersion, 0.0, 1.0) * 0.18;
    vec3 core = center.rgb * coreWeight;
    vec3 separated = vec3(redSample.r, center.g, blueSample.b);
    vec3 color = max(core, separated);
    outColor = vec4(color, alpha);
}
"""

    // Pixi NoiseFilter 的 GLSL（`uSeed` 已是 0..1 的种子）。
    const val NOISE = """#version 300 es
precision mediump float;
in vec2 vUv;
out vec4 outColor;

uniform sampler2D uTexture;
uniform float uNoise;
uniform float uSeed;

float rand(vec2 co) {
    return fract(sin(dot(co.xy, vec2(12.9898, 78.233))) * 43758.5453);
}

void main() {
    vec4 color = texture(uTexture, vUv);
    float randomValue = rand(gl_FragCoord.xy * uSeed);
    float diff = (randomValue - 0.5) * uNoise;
    if (color.a > 0.0) {
        color.rgb /= color.a;
    }
    color.r += diff;
    color.g += diff;
    color.b += diff;
    color.rgb *= color.a;
    outColor = color;
}
"""

    // Pixi ColorMatrixFilter.contrast(amount, false)：i=amount+1，n=-0.5*(i-1)。
    const val CONTRAST = """#version 300 es
precision mediump float;
in vec2 vUv;
out vec4 outColor;

uniform sampler2D uTexture;
uniform float uAmount;

void main() {
    vec4 color = texture(uTexture, vUv);
    if (color.a > 0.0) {
        color.rgb /= color.a;
    }
    float i = uAmount + 1.0;
    float n = -0.5 * (i - 1.0);
    vec3 result = color.rgb * i + vec3(n);
    result *= color.a;
    outColor = vec4(result, color.a);
}
"""

    // 印刷 RGB 分离（上游 `sonnetPrintFilters.ts` 逐字转写）。
    const val RGB_SHIFT = """#version 300 es
precision highp float;
in vec2 vUv;
out vec4 outColor;

uniform sampler2D uTexture;
uniform vec2 uSize;
uniform vec4 uClamp;
uniform float uAmount;

vec4 sampleScreen(vec2 screenUv) {
    if (screenUv.x < uClamp.x || screenUv.y < uClamp.y
        || screenUv.x > uClamp.z || screenUv.y > uClamp.w) {
        return vec4(0.0);
    }
    return texture(uTexture, vec2(screenUv.x, 1.0 - screenUv.y));
}

void main() {
    vec2 screenUv = vec2(vUv.x, 1.0 - vUv.y);
    vec2 offset = vec2(0.9063, 0.4226) * uAmount * 3.0 / uSize;
    vec4 redSample = sampleScreen(screenUv + offset);
    vec4 center = sampleScreen(screenUv);
    vec4 blueSample = sampleScreen(screenUv - offset);
    float alpha = max(center.a, max(redSample.a, blueSample.a));
    float coreWeight = 0.84 - clamp(uAmount, 0.0, 1.0) * 0.18;
    vec3 core = center.rgb * coreWeight;
    vec3 separated = vec3(redSample.r, center.g, blueSample.b);
    outColor = vec4(max(core, separated), alpha);
}
"""

    // 暗角（上游 `sonnetPrintFilters.ts` 逐字转写）。
    const val VIGNETTE = """#version 300 es
precision highp float;
in vec2 vUv;
out vec4 outColor;

uniform sampler2D uTexture;
uniform float uAspect;
uniform float uAmount;

void main() {
    vec4 color = texture(uTexture, vUv);
    vec2 screenUv = vec2(vUv.x, 1.0 - vUv.y);
    vec2 centered = screenUv - 0.5;
    centered.x *= uAspect;
    float vignette = clamp(smoothstep(0.52, 1.08, length(centered)) * uAmount * 0.6, 0.0, 1.0);
    outColor = mix(color, vec4(0.0, 0.0, 0.0, 1.0), vignette);
}
"""

    // 5-tap 高斯模糊（Pixi BlurFilter kernelSize=5，quality 通过多 pass 的强度折半实现）。
    const val BLUR = """#version 300 es
precision highp float;
in vec2 vUv;
out vec4 outColor;

uniform sampler2D uTexture;
uniform vec2 uStep;

void main() {
    vec4 sum = vec4(0.0);
    sum += texture(uTexture, vUv - uStep * 2.0) * 0.153388;
    sum += texture(uTexture, vUv - uStep) * 0.221461;
    sum += texture(uTexture, vUv) * 0.250301;
    sum += texture(uTexture, vUv + uStep) * 0.221461;
    sum += texture(uTexture, vUv + uStep * 2.0) * 0.153388;
    outColor = sum;
}
"""

    // 墨染奥行（上游 `temperaInkFlash.ts` 的 GLSL 逐字转写）。
    const val INK_FLASH = """#version 300 es
precision highp float;
in vec2 vUv;
out vec4 finalColor;

uniform vec2 uLogicalSize;
uniform sampler2D uStainTexture;
uniform sampler2D uFlashTextureA;
uniform sampler2D uFlashTextureB;
uniform vec4 uRows[3];
uniform vec2 uOffsets[3];
uniform vec3 uAlphas;
uniform vec3 uInk;
uniform float uThreshold;

float inkDensity(sampler2D field, int layer, vec2 position) {
    vec2 uv = vec2(dot(uRows[layer].xy, position), dot(uRows[layer].zw, position)) + uOffsets[layer];
    vec3 texel = texture(field, uv).rgb;
    float n = texel.r * (65280.0 / 65535.0) + texel.g * (255.0 / 65535.0);
    float edge = max(fwidth(n) * 0.75, 1e-5);
    float body = smoothstep(uThreshold - edge, uThreshold + edge, n);
    float rim = body * (1.0 - smoothstep(uThreshold + 0.01, uThreshold + 0.07, n));
    return clamp(body * (0.88 + 0.12 * texel.b) + rim * 0.3, 0.0, 1.0);
}

void main() {
    vec2 position = vec2(vUv.x * uLogicalSize.x, (1.0 - vUv.y) * uLogicalSize.y);
    float alpha = inkDensity(uStainTexture, 0, position) * uAlphas.x;
    vec3 color = vec3(0.0);
    float a = inkDensity(uFlashTextureA, 1, position) * uAlphas.y;
    color = uInk * a + color * (1.0 - a);
    alpha = a + alpha * (1.0 - a);
    a = inkDensity(uFlashTextureB, 2, position) * uAlphas.z;
    color = uInk * a + color * (1.0 - a);
    alpha = a + alpha * (1.0 - a);
    finalColor = vec4(color, alpha);
}
"""
}
