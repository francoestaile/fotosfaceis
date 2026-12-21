package com.francoestaile.fotosfaceis.filter

import android.graphics.Bitmap
import android.util.Log
import com.francoestaile.fotosfaceis.lut.LutAtlas

/**
 * Filtro offscreen de bitmaps em thread GL própria (reaproveitada entre chamadas):
 * usado nas miniaturas da triagem (`QUALITY_LIGHT`), na pré-visualização da exportação
 * de vídeo e na tela de exportação. [release] encerra a thread e libera o EGL.
 */
class OffscreenFilter(threadName: String) {

    private val ctx = GlOffscreenContext(threadName)
    private var pipeline: BitmapFilterPipeline? = null

    @Volatile
    var lastWarning: String? = null
        private set

    /**
     * Devolve um NOVO bitmap filtrado (dono é o chamador), ou null em falha/OOM/liberação.
     * Nunca lança.
     */
    fun render(
        source: Bitmap,
        recipe: FilterRecipe,
        quality: FilterQuality,
        lutId: String?,
        atlas: LutAtlas?,
    ): Bitmap? {
        if (source.isRecycled) return null
        return try {
            ctx.runOrNull {
                val p = pipeline ?: BitmapFilterPipeline().also { pipeline = it }
                val out = p.render(source, recipe, quality, lutId, atlas)
                lastWarning = p.lastWarning
                out
            }
        } catch (e: OutOfMemoryError) {
            null
        } catch (t: Throwable) {
            Log.w(TAG, "falha ao filtrar bitmap: ${t.message}")
            lastWarning = t.message
            null
        }
    }

    fun release() {
        runCatching { ctx.runOrNull { pipeline?.release() } }
        pipeline = null
        ctx.release()
    }

    private companion object {
        const val TAG = "OffscreenFilter"
    }
}
