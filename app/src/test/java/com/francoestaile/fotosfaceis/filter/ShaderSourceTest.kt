package com.francoestaile.fotosfaceis.filter

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ShaderSourceTest {

    @Test
    fun `vertex shader declares attributes and transform uniforms`() {
        val v = ShaderSource.vertex()
        assertTrue(v.contains("attribute vec4 aPosition"))
        assertTrue(v.contains("attribute vec2 aTexCoord"))
        assertTrue(v.contains("uniform mat4 uTexMatrix"))
        assertTrue(v.contains("uniform float uFlip"))
        assertTrue(v.contains("varying vec2 vTexCoord"))
        assertTrue(v.contains("gl_Position = aPosition"))
    }

    @Test
    fun `oes variant uses external extension and samplerExternalOES`() {
        val f = ShaderSource.fragment(InputKind.OES, FilterQuality.LIGHT, hasLut = false)
        assertTrue(f.startsWith("#define INPUT_OES\n"))
        assertTrue(f.contains("#extension GL_OES_EGL_image_external : require"))
        assertTrue(f.contains("#ifdef INPUT_OES\nuniform samplerExternalOES uTexture;"))
        assertFalse(f.contains("uniform sampler3D"))
        // #extension deve vir antes de qualquer token não-preprocessador.
        val extIndex = f.indexOf("#extension")
        val precisionIndex = f.indexOf("precision highp float")
        assertTrue(extIndex in 0 until precisionIndex)
    }

    @Test
    fun `2d variant compiles without external extension`() {
        val f = ShaderSource.fragment(InputKind.TWO_D, FilterQuality.VIDEO, hasLut = true)
        assertTrue(f.startsWith("#define INPUT_2D\n"))
        assertTrue(f.contains("#ifdef INPUT_OES\nuniform samplerExternalOES uTexture;"))
        assertFalse(f.contains("#extension"))
    }

    @Test
    fun `quality defines sample counts for light video and photo`() {
        val light = ShaderSource.fragment(InputKind.TWO_D, FilterQuality.LIGHT, false)
        val video = ShaderSource.fragment(InputKind.TWO_D, FilterQuality.VIDEO, false)
        val photo = ShaderSource.fragment(InputKind.TWO_D, FilterQuality.PHOTO, false)
        assertTrue(light.contains("#define QUALITY_LIGHT"))
        assertTrue(light.contains("#define BEAUTY_SAMPLES 8"))
        assertTrue(video.contains("#define QUALITY_VIDEO"))
        assertTrue(video.contains("#define BEAUTY_SAMPLES 12"))
        assertTrue(photo.contains("#define QUALITY_PHOTO"))
        assertTrue(photo.contains("#define BEAUTY_SAMPLES 24"))
        assertTrue(photo.contains("for (int i = 0; i < BEAUTY_SAMPLES; i++)"))
    }

    @Test
    fun `has lut toggles the lut define`() {
        val without = ShaderSource.fragment(InputKind.TWO_D, FilterQuality.LIGHT, hasLut = false)
        val with = ShaderSource.fragment(InputKind.TWO_D, FilterQuality.LIGHT, hasLut = true)
        assertFalse(without.contains("#define HAS_LUT"))
        assertTrue(with.contains("#define HAS_LUT"))
        // O bloco #ifdef HAS_LUT termina com #endif antes da máscara de pele.
        assertTrue(with.contains("#ifdef HAS_LUT"))
        assertTrue(with.indexOf("#ifdef HAS_LUT") < with.indexOf("vec3 rgbToYcbcr"))
    }

    @Test
    fun `pipeline order is beauty lut adjustments grain vignette`() {
        val f = ShaderSource.fragment(InputKind.TWO_D, FilterQuality.PHOTO, hasLut = true)
        val skinUse = f.indexOf("skinMask(c) * uBeauty")
        val lutApply = f.indexOf("applyLut(c)")
        val exposure = f.indexOf("c *= exp2(uExposure)")
        val contrast = f.indexOf("1.0 + uContrast")
        val warmth = f.indexOf("1.0 + 0.15 * uWarmth")
        val saturation = f.indexOf("1.0 + uSaturation")
        val fade = f.indexOf("0.06 * uFade")
        val grain = f.indexOf("hash12(pixel")
        val vignette = f.indexOf("smoothstep(0.35, 1.05, d)")
        assertTrue(skinUse > 0)
        assertTrue(lutApply > skinUse)
        assertTrue(exposure > lutApply)
        assertTrue(contrast > exposure)
        assertTrue(warmth > contrast)
        assertTrue(saturation > warmth)
        assertTrue(fade > saturation)
        assertTrue(grain > fade)
        assertTrue(vignette > grain)
    }

    @Test
    fun `skin mask thresholds and formulas follow spec ranges`() {
        val f = ShaderSource.fragment(InputKind.TWO_D, FilterQuality.LIGHT, false)
        // Cr 0.52–0.68, Cb 0.30–0.50 (bordas suaves via smoothstep).
        assertTrue(f.contains("smoothstep(0.30, 0.34, ycc.y)"))
        assertTrue(f.contains("smoothstep(0.47, 0.52, ycc.y)"))
        assertTrue(f.contains("smoothstep(0.52, 0.56, ycc.z)"))
        assertTrue(f.contains("smoothstep(0.64, 0.69, ycc.z)"))
        // Ajustes: exp2, contraste, calor ±0.15, saturação via luma, fade 0.12/0.06.
        assertTrue(f.contains("c *= exp2(uExposure)"))
        assertTrue(f.contains("c.r *= 1.0 + 0.15 * uWarmth"))
        assertTrue(f.contains("c.b *= 1.0 - 0.15 * uWarmth"))
        assertTrue(f.contains("c = c * (1.0 - 0.12 * uFade) + 0.06 * uFade"))
        // Grão por hash com 43758.5453.
        assertTrue(f.contains("43758.5453"))
    }

    @Test
    fun `lut sampling uses 2d atlas with half texel inset and manual blue mix`() {
        val f = ShaderSource.fragment(InputKind.TWO_D, FilterQuality.PHOTO, hasLut = true)
        assertTrue(f.contains("uniform sampler2D uLut"))
        assertTrue(f.contains("(pixel + 0.5) / (uLutGrid * uLutSize)"))
        assertTrue(f.contains("float b0 = floor(f.b)"))
        assertTrue(f.contains("float b1 = min(b0 + 1.0, uLutSize - 1.0)"))
        assertTrue(f.contains("mix(c0, c1, bf)"))
        assertTrue(f.contains("uLutDomainMin"))
        assertTrue(f.contains("uLutDomainMax"))
        // Não depende de sampler3D.
        assertFalse(f.contains("sampler3D"))
    }

    @Test
    fun `passthrough shader has extension only for oes and no filter code`() {
        val oes = ShaderSource.passthroughFragment(InputKind.OES)
        assertTrue(oes.contains("#extension GL_OES_EGL_image_external : require"))
        assertTrue(oes.contains("#ifdef INPUT_OES"))
        assertFalse(oes.contains("smoothSkin"))
        assertFalse(oes.contains("uBeauty"))

        val twoD = ShaderSource.passthroughFragment(InputKind.TWO_D)
        assertFalse(twoD.contains("GL_OES_EGL_image_external"))
        assertTrue(twoD.contains("#define INPUT_2D"))
        assertTrue(twoD.contains("uniform sampler2D uTexture"))
    }

    @Test
    fun `super hd uniforms exist and run before lut with quality branching`() {
        val light = ShaderSource.fragment(InputKind.OES, FilterQuality.LIGHT, hasLut = true)
        val video = ShaderSource.fragment(InputKind.TWO_D, FilterQuality.VIDEO, hasLut = true)
        val photo = ShaderSource.fragment(InputKind.TWO_D, FilterQuality.PHOTO, hasLut = true)

        for (f in listOf(light, video, photo)) {
            assertTrue(f.contains("uniform float uClarity;"))
            assertTrue(f.contains("uniform float uSharpen;"))
            assertTrue(f.contains("uniform float uHdrStrength;"))
            assertTrue(f.contains("#ifdef QUALITY_LIGHT"))
            assertFalse(f.contains("pow("))
            assertFalse(f.contains("sampler3D"))
            assertFalse(f.contains("texture("))

            val skinUse = f.indexOf("skinMask(c) * uBeauty")
            val hdr = f.indexOf("if (uHdrStrength > 0.0001)")
            val clarity = f.indexOf("if (uClarity > 0.0001)")
            val sharpen = f.indexOf("if (uSharpen > 0.0001)")
            val lutApply = f.indexOf("applyLut(c)")
            assertTrue(hdr > skinUse)
            assertTrue(clarity > hdr)
            assertTrue(sharpen > clarity)
            assertTrue(lutApply > sharpen)
        }
    }
}
