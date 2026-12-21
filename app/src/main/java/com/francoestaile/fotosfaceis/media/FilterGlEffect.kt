package com.francoestaile.fotosfaceis.media

import android.content.Context
import androidx.media3.common.VideoFrameProcessingException
import androidx.media3.common.util.Size
import androidx.media3.effect.BaseGlShaderProgram
import androidx.media3.effect.GlEffect
import androidx.media3.effect.GlShaderProgram
import com.francoestaile.fotosfaceis.filter.FilterQuality
import com.francoestaile.fotosfaceis.filter.FilterRecipe
import com.francoestaile.fotosfaceis.filter.FilterRenderer
import com.francoestaile.fotosfaceis.filter.InputKind
import com.francoestaile.fotosfaceis.filter.RenderResult
import com.francoestaile.fotosfaceis.lut.LutAtlas

/**
 * Efeito de vídeo do Media3 (Transformer) que reutiliza o MESMO motor de filtro do preview
 * e das fotos ([FilterRenderer]):
 * - entrada `INPUT_2D` (o pipeline de efeitos do Transformer entrega textura 2D, já com
 *   rotação/corte do decodificador resolvidos);
 * - `QUALITY_VIDEO` (12 amostras de beleza), LUT no segundo sampler (atlas 2D);
 * - grão animado por quadro (semente derivada do `presentationTimeUs`);
 * - saída no mesmo tamanho da entrada (preserva orientação e taxa de quadros);
 * - falha de shader → shader de passagem + aviso ([onWarning]); nunca derruba o processo.
 */
@androidx.annotation.OptIn(markerClass = [androidx.media3.common.util.UnstableApi::class])
class FilterGlEffect(
    private val recipe: FilterRecipe,
    private val lutId: String?,
    private val atlas: LutAtlas?,
    private val onWarning: ((String) -> Unit)? = null,
) : GlEffect {

    override fun toGlShaderProgram(context: Context, useHdr: Boolean): GlShaderProgram =
        FilterGlShaderProgram(recipe, lutId, atlas, onWarning)
}

/** Programa GL do efeito: o base do Media3 já foca o FBO de saída e libera o de entrada. */
@androidx.annotation.OptIn(markerClass = [androidx.media3.common.util.UnstableApi::class])
private class FilterGlShaderProgram(
    private val recipe: FilterRecipe,
    private val lutId: String?,
    private val atlas: LutAtlas?,
    private val onWarning: ((String) -> Unit)?,
) : BaseGlShaderProgram(/* useHdr= */ false, /* texturePoolCapacity= */ 1) {

    private var renderer: FilterRenderer? = null
    private var width = 0
    private var height = 0

    override fun configure(inputWidth: Int, inputHeight: Int): Size {
        runCatching { renderer?.release() }
        val r = FilterRenderer()
        if (lutId != null && atlas != null) {
            if (!r.bindLut(lutId, atlas)) {
                r.lastWarning?.let { warn(it) }
            }
        }
        renderer = r
        width = inputWidth
        height = inputHeight
        return Size(inputWidth, inputHeight)
    }

    override fun drawFrame(inputTexId: Int, presentationTimeUs: Long) {
        val r = renderer ?: throw VideoFrameProcessingException("Renderizador do filtro não configurado.")
        if (width <= 0 || height <= 0) return
        val frameIndex = Math.floorDiv(presentationTimeUs, 33_333L) and 0xFFF
        val result = r.render(
            inputTexture = inputTexId,
            inputKind = InputKind.TWO_D,
            recipe = recipe,
            quality = FilterQuality.VIDEO,
            viewportWidth = width,
            viewportHeight = height,
            inputWidth = width,
            inputHeight = height,
            texMatrix = null,
            flipHorizontal = false,
            seed = frameIndex.toFloat(),
        )
        when (result) {
            is RenderResult.Rendered -> result.warning?.let { warn(it) }
            is RenderResult.Failed -> {
                warn(result.message)
                throw VideoFrameProcessingException(result.message)
            }
        }
    }

    override fun release() {
        runCatching { renderer?.release() }
        renderer = null
        super.release()
    }

    private fun warn(message: String) {
        runCatching { onWarning?.invoke(message) }
    }
}
