package com.francoestaile.fotosfaceis.filter

/**
 * Gera as fontes GLSL ES 1.00 do motor de filtro.
 *
 * Um único fragment shader parametrizado por prefixos `#define`:
 * - [InputKind] (`INPUT_OES` / `INPUT_2D`)
 * - [FilterQuality] (`QUALITY_LIGHT` / `QUALITY_VIDEO` / `QUALITY_PHOTO`, define `BEAUTY_SAMPLES`)
 * - `HAS_LUT` liga/desliga o bloco da LUT 3D empacotada em atlas 2D.
 *
 * Ordem fixa do pipeline: beleza (pele) → Super HD (HDR estilizado, clarity, nitidez fina) →
 * LUT 3D → exposição → contraste → calor → saturação → fade → denoise/nitidez leve →
 * granulação → vinheta.
 */
object ShaderSource {

    const val VERTEX: String = """
attribute vec4 aPosition;
attribute vec2 aTexCoord;
uniform mat4 uTexMatrix;
uniform float uFlip;
varying vec2 vTexCoord;

void main() {
    vec4 tc = uTexMatrix * vec4(aTexCoord, 0.0, 1.0);
    vec2 uv = tc.xy;
    if (uFlip > 0.5) {
        uv.x = 1.0 - uv.x;
    }
    vTexCoord = uv;
    gl_Position = aPosition;
}
"""

    fun vertex(): String = VERTEX.trimIndent() + "\n"

    fun fragment(input: InputKind, quality: FilterQuality, hasLut: Boolean): String {
        val sb = StringBuilder()
        sb.append("#define ").append(input.define).append('\n')
        sb.append("#define ").append(quality.define).append('\n')
        sb.append("#define BEAUTY_SAMPLES ").append(quality.beautySamples).append('\n')
        if (hasLut) sb.append("#define HAS_LUT\n")
        if (input == InputKind.OES) {
            sb.append("#extension GL_OES_EGL_image_external : require\n")
        }
        sb.append(FRAGMENT_BODY)
        return sb.toString()
    }

    fun passthroughFragment(input: InputKind): String {
        val sb = StringBuilder()
        sb.append("#define ").append(input.define).append('\n')
        if (input == InputKind.OES) {
            sb.append("#extension GL_OES_EGL_image_external : require\n")
        }
        sb.append(FRAGMENT_PASSTHROUGH)
        return sb.toString()
    }

    /** Funciona para qualquer tipo de entrada (usado só para corpo compartilhado nos testes). */
    fun fragmentBody(): String = FRAGMENT_BODY

    private const val FRAGMENT_BODY = """
#ifdef GL_FRAGMENT_PRECISION_HIGH
precision highp float;
#else
precision mediump float;
#endif

varying vec2 vTexCoord;

#ifdef INPUT_OES
uniform samplerExternalOES uTexture;
#else
uniform sampler2D uTexture;
#endif

uniform vec2 uTexelSize;
uniform vec2 uBeautyRadius;
uniform vec2 uViewport;
uniform float uAspect;
uniform float uBeauty;
uniform float uExposure;
uniform float uContrast;
uniform float uWarmth;
uniform float uSaturation;
uniform float uFade;
uniform float uGrain;
uniform float uVignette;
uniform float uSharpness;
uniform float uDenoise;
uniform float uClarity;
uniform float uSharpen;
uniform float uHdrStrength;
uniform float uSeed;

#ifdef HAS_LUT
uniform sampler2D uLut;
uniform float uLutIntensity;
uniform float uLutSize;
uniform vec2 uLutGrid;
uniform vec3 uLutDomainMin;
uniform vec3 uLutDomainMax;

vec3 sampleLutSlice(float sliceIndex, vec2 rg) {
    float slice = clamp(sliceIndex, 0.0, uLutSize - 1.0);
    float col = mod(slice, uLutGrid.x);
    float row = floor(slice / uLutGrid.x);
    vec2 pixel = vec2(col * uLutSize + clamp(rg.x, 0.0, uLutSize - 1.0),
                      row * uLutSize + clamp(rg.y, 0.0, uLutSize - 1.0));
    // +0.5 = centro do texel (inset de meio texel em relação à borda da fatia)
    vec2 uv = (pixel + 0.5) / (uLutGrid * uLutSize);
    return texture2D(uLut, uv).rgb;
}

vec3 applyLut(vec3 color) {
    vec3 c = clamp(color, 0.0, 1.0);
    vec3 range = max(uLutDomainMax - uLutDomainMin, vec3(1e-5));
    vec3 d = clamp((c - uLutDomainMin) / range, 0.0, 1.0);
    vec3 f = d * (uLutSize - 1.0);
    float b0 = floor(f.b);
    float b1 = min(b0 + 1.0, uLutSize - 1.0);
    float bf = f.b - b0;
    vec3 c0 = sampleLutSlice(b0, f.rg);
    vec3 c1 = sampleLutSlice(b1, f.rg);
    return mix(c0, c1, bf);
}
#endif

vec3 rgbToYcbcr(vec3 c) {
    float y  = dot(c, vec3(0.299, 0.587, 0.114));
    float cb = dot(c, vec3(-0.168736, -0.331264, 0.5)) + 0.5;
    float cr = dot(c, vec3(0.5, -0.418688, -0.081312)) + 0.5;
    return vec3(y, cb, cr);
}

// Máscara de pele em YCrCb (BT.601 full-range): Cr 0.52–0.68, Cb 0.30–0.50,
// bordas suaves via smoothstep e redução em áreas muito escuras/estouradas.
float skinMask(vec3 c) {
    vec3 ycc = rgbToYcbcr(clamp(c, 0.0, 1.0));
    float cb = smoothstep(0.30, 0.34, ycc.y) * (1.0 - smoothstep(0.47, 0.52, ycc.y));
    float cr = smoothstep(0.52, 0.56, ycc.z) * (1.0 - smoothstep(0.64, 0.69, ycc.z));
    float luma = smoothstep(0.06, 0.16, ycc.x) * (1.0 - smoothstep(0.90, 0.98, ycc.x));
    float lowSat = 1.0 - smoothstep(0.12, 0.28, length(c - vec3(dot(c, vec3(0.333)))));
    return cb * cr * luma * (1.0 - lowSat * 0.65);
}

// Suavização bilateral: espiral de ângulo áureo, peso = gaussiana espacial (exp(-r²)) x
// gaussiana de diferença de cor. BEAUTY_SAMPLES = 8 (LEVE), 12 (VÍDEO), 24 (FOTO).
vec3 smoothSkin(vec3 original) {
    vec3 sum = original;
    float wSum = 1.0;
    float sigmaR = 0.11;
    for (int i = 0; i < BEAUTY_SAMPLES; i++) {
        float fi = float(i) + 0.5;
        float t = fi / float(BEAUTY_SAMPLES);
        float r = sqrt(t);
        float angle = fi * 2.39996323;
        vec2 dir = vec2(cos(angle), sin(angle));
        vec2 offset = dir * r * uBeautyRadius;
        vec3 s = texture2D(uTexture, vTexCoord + offset).rgb;
        vec3 diff = s - original;
        float w = exp(-dot(diff, diff) / (2.0 * sigmaR * sigmaR)) * exp(-r * r * 1.5);
        sum += s * w;
        wSum += w;
    }
    return sum / wSum;
}

float hash12(vec2 p) {
    return fract(sin(dot(p, vec2(127.1, 311.7))) * 43758.5453);
}

void main() {
    vec3 texCenter = texture2D(uTexture, vTexCoord).rgb;
    vec3 c = texCenter;

    // 1. Pele/beleza
    if (uBeauty > 0.0001) {
        float m = skinMask(c) * uBeauty;
        if (m > 0.0005) {
            vec3 smoothed = smoothSkin(c);
            vec3 highFrequency = c - smoothSkin(c);
            vec3 naturalDetail = highFrequency * 0.40;
            c = mix(c, smoothed + naturalDetail, clamp(m, 0.0, 1.0));
        }
    }

    // 1.5. Tratamento Super HD (HDR estilizado, clarity e nitidez fina) ANTES da LUT,
    // para que a LUT .cube possa somar por cima desse tratamento.
    if (uHdrStrength > 0.0001) {
        float hdrLum = clamp(dot(c, vec3(0.2126, 0.7152, 0.0722)), 0.0, 1.0);
        // Levanta suavemente sombras (preservando preto firme) e segura altas-luzes
        float shadowMask = smoothstep(0.0, 0.12, hdrLum) * (1.0 - smoothstep(0.18, 0.65, hdrLum));
        float highlightMask = smoothstep(0.45, 0.98, hdrLum);
        float shadowLift = shadowMask * 0.22 * uHdrStrength;
        float highlightPull = highlightMask * 0.18 * uHdrStrength;
        float targetLum = clamp(hdrLum + shadowLift - highlightPull, 0.0, 1.0);
        float ratio = targetLum / max(hdrLum, 0.001);
        c = mix(c, clamp(c * ratio, 0.0, 1.0), 0.85);
        c = clamp(c, 0.0, 1.0);
    }

    if (uClarity > 0.0001) {
        vec2 cStep = uTexelSize * 2.5;
        vec3 c1 = texture2D(uTexture, vTexCoord + vec2(cStep.x, 0.0)).rgb;
        vec3 c2 = texture2D(uTexture, vTexCoord - vec2(cStep.x, 0.0)).rgb;
        vec3 c3 = texture2D(uTexture, vTexCoord + vec2(0.0, cStep.y)).rgb;
        vec3 c4 = texture2D(uTexture, vTexCoord - vec2(0.0, cStep.y)).rgb;
#ifdef QUALITY_LIGHT
        vec3 cBlur = (c1 + c2 + c3 + c4) * 0.25;
#else
        vec2 cDiag = cStep * 0.7071;
        vec3 c5 = texture2D(uTexture, vTexCoord + vec2(cDiag.x, cDiag.y)).rgb;
        vec3 c6 = texture2D(uTexture, vTexCoord + vec2(-cDiag.x, cDiag.y)).rgb;
        vec3 c7 = texture2D(uTexture, vTexCoord + vec2(cDiag.x, -cDiag.y)).rgb;
        vec3 c8 = texture2D(uTexture, vTexCoord + vec2(-cDiag.x, -cDiag.y)).rgb;
        vec3 cBlur = (c1 + c2 + c3 + c4 + c5 + c6 + c7 + c8) * 0.125;
#endif
        float centerLum = dot(texCenter, vec3(0.2126, 0.7152, 0.0722));
        float hp = dot(texCenter - cBlur, vec3(0.2126, 0.7152, 0.0722));
        float midWeight = 1.0 - abs(centerLum * 2.0 - 1.0);
        float clarityDelta = clamp(hp * uClarity * 0.90 * (0.35 + 0.65 * midWeight), -0.22, 0.22);
        c = clamp(c + vec3(clarityDelta), 0.0, 1.0);
    }

    if (uSharpen > 0.0001) {
        vec3 p1 = texture2D(uTexture, vTexCoord + vec2(uTexelSize.x, 0.0)).rgb;
        vec3 p2 = texture2D(uTexture, vTexCoord - vec2(uTexelSize.x, 0.0)).rgb;
        vec3 p3 = texture2D(uTexture, vTexCoord + vec2(0.0, uTexelSize.y)).rgb;
        vec3 p4 = texture2D(uTexture, vTexCoord - vec2(0.0, uTexelSize.y)).rgb;
#ifdef QUALITY_LIGHT
        vec3 sBlur = (p1 + p2 + p3 + p4) * 0.25;
#else
        vec3 p5 = texture2D(uTexture, vTexCoord + vec2(uTexelSize.x, uTexelSize.y)).rgb;
        vec3 p6 = texture2D(uTexture, vTexCoord + vec2(-uTexelSize.x, uTexelSize.y)).rgb;
        vec3 p7 = texture2D(uTexture, vTexCoord + vec2(uTexelSize.x, -uTexelSize.y)).rgb;
        vec3 p8 = texture2D(uTexture, vTexCoord + vec2(-uTexelSize.x, -uTexelSize.y)).rgb;
        vec3 sBlur = (p1 + p2 + p3 + p4) * 0.15 + (p5 + p6 + p7 + p8) * 0.10;
#endif
        float detail = dot(texCenter - sBlur, vec3(0.2126, 0.7152, 0.0722));
        float sharpDelta = clamp(detail * uSharpen * 1.10, -0.18, 0.18);
        c = clamp(c + vec3(sharpDelta), 0.0, 1.0);
    }

    // 2. LUT 3D (atlas 2D, interpolação manual no azul)
#ifdef HAS_LUT
    if (uLutIntensity > 0.0001) {
        c = mix(c, applyLut(c), clamp(uLutIntensity, 0.0, 1.0));
    }
#endif

    // 3. Ajustes finos por cima da LUT
    c *= exp2(uExposure);
    c = (c - 0.5) * (1.0 + uContrast) + 0.5;
    c.r *= 1.0 + 0.15 * uWarmth;
    c.b *= 1.0 - 0.15 * uWarmth;
    float luma = dot(c, vec3(0.2126, 0.7152, 0.0722));
    c = mix(vec3(luma), c, clamp(1.0 + uSaturation, 0.0, 2.0));
    c = c * (1.0 - 0.12 * uFade) + 0.06 * uFade;
    c = clamp(c, 0.0, 1.0);

    // 3.5. Nitidez leve e redução opcional de ruído, antes da granulação
    if (uDenoise > 0.0001) {
        vec3 n1 = texture2D(uTexture, vTexCoord + vec2(uTexelSize.x, 0.0)).rgb;
        vec3 n2 = texture2D(uTexture, vTexCoord - vec2(uTexelSize.x, 0.0)).rgb;
        vec3 n3 = texture2D(uTexture, vTexCoord + vec2(0.0, uTexelSize.y)).rgb;
        vec3 n4 = texture2D(uTexture, vTexCoord - vec2(0.0, uTexelSize.y)).rgb;
        vec3 blur = (n1 + n2 + n3 + n4) * 0.25;
        c = mix(c, blur, uDenoise * 0.18);
    }
    if (uSharpness > 0.0001) {
        vec3 center = c;
        vec3 s1 = texture2D(uTexture, vTexCoord + vec2(uTexelSize.x, 0.0)).rgb;
        vec3 s2 = texture2D(uTexture, vTexCoord - vec2(uTexelSize.x, 0.0)).rgb;
        vec3 s3 = texture2D(uTexture, vTexCoord + vec2(0.0, uTexelSize.y)).rgb;
        vec3 s4 = texture2D(uTexture, vTexCoord - vec2(0.0, uTexelSize.y)).rgb;
        vec3 lap = (s1 + s2 + s3 + s4) * 0.25 - center;
        c = clamp(center - lap * uSharpness * 0.42, 0.0, 1.0);
    }

    // 4. Granulação (grão por pixel da saída; uSeed anima no vídeo e é fixo na foto)
    if (uGrain > 0.0001) {
        vec2 pixel = floor(gl_FragCoord.xy);
        float n = hash12(pixel + vec2(uSeed * 13.37, uSeed * 7.13));
        float centered = (n - 0.5) * 2.0;
        float lum = dot(c, vec3(0.299, 0.587, 0.114));
        float midWeight = 1.0 - abs(lum * 2.0 - 1.0);
        c += centered * uGrain * 0.12 * (0.4 + 0.6 * midWeight);
    }

    // 5. Vinheta radial corrigida pela razão de aspecto da saída
    if (uVignette > 0.0001) {
        vec2 screenUv = gl_FragCoord.xy / max(uViewport, vec2(1.0));
        vec2 p = (screenUv - 0.5) * vec2(uAspect, 1.0);
        float maxD = 0.5 * length(vec2(uAspect, 1.0));
        float d = length(p) / max(maxD, 1e-4);
        float dark = smoothstep(0.35, 1.05, d) * uVignette * 0.85;
        c *= 1.0 - dark;
    }

    gl_FragColor = vec4(clamp(c, 0.0, 1.0), 1.0);
}
"""

    private const val FRAGMENT_PASSTHROUGH = """
#ifdef GL_FRAGMENT_PRECISION_HIGH
precision highp float;
#else
precision mediump float;
#endif

varying vec2 vTexCoord;

#ifdef INPUT_OES
uniform samplerExternalOES uTexture;
#else
uniform sampler2D uTexture;
#endif

void main() {
    vec3 c = texture2D(uTexture, vTexCoord).rgb;
    gl_FragColor = vec4(c, 1.0);
}
"""
}
