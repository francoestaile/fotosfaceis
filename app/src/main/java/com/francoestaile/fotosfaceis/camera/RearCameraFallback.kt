package com.francoestaile.fotosfaceis.camera

/** Políticas reais de degraus da câmera traseira. */
enum class RearCameraStage(val letter: String) {
    FILTER_1080("a"),
    FILTER_720("b"),
    NO_EFFECT("c"),
    PREVIOUS_CAMERA("d");

    companion object {
        fun next(current: RearCameraStage): RearCameraStage = when (current) {
            FILTER_1080 -> FILTER_720
            FILTER_720 -> NO_EFFECT
            NO_EFFECT -> PREVIOUS_CAMERA
            PREVIOUS_CAMERA -> PREVIOUS_CAMERA
        }
    }
}

object RearCameraFallbackPolicy {
    fun stageFor(failureCount: Int): RearCameraStage = when {
        failureCount <= 0 -> RearCameraStage.FILTER_1080
        failureCount == 1 -> RearCameraStage.FILTER_720
        failureCount == 2 -> RearCameraStage.NO_EFFECT
        else -> RearCameraStage.PREVIOUS_CAMERA
    }
}
