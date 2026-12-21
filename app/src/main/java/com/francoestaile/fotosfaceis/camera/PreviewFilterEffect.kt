package com.francoestaile.fotosfaceis.camera

import androidx.camera.core.CameraEffect
import androidx.camera.core.SurfaceProcessor
import androidx.core.util.Consumer
import java.util.concurrent.Executor

/**
 * Efeito CameraX de preview com filtro.
 *
 * Por construção os alvos são APENAS [CameraEffect.PREVIEW] (`TARGETS`), nunca
 * `VIDEO_CAPTURE`: o `VideoCapture` grava o stream original da câmera, sem filtro.
 */
class PreviewFilterEffect(
    surfaceProcessor: SurfaceProcessor,
    executor: Executor,
    errorListener: Consumer<Throwable>,
) : CameraEffect(TARGETS, executor, surfaceProcessor, errorListener) {

    companion object {
        /** Apenas o Preview recebe o efeito; VideoCapture fica de fora. */
        const val TARGETS: Int = CameraEffect.PREVIEW
    }
}
