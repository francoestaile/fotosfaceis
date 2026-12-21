package com.francoestaile.fotosfaceis.lut

/**
 * LUT 3D já validada.
 *
 * @property data size³ × 3 floats, ordem do `.cube`: R varia mais rápido, depois G, depois B.
 */
class CubeLut(
    val size: Int,
    val domainMin: FloatArray,
    val domainMax: FloatArray,
    val data: FloatArray,
) {
    val entryCount: Int get() = size * size * size

    /** Índice da primeira coordenada de (r, g, b) em [data]. */
    fun offset(r: Int, g: Int, b: Int): Int = ((b * size + g) * size + r) * 3

    fun hasValidShape(): Boolean =
        size >= 2 && domainMin.size == 3 && domainMax.size == 3 && data.size == size * size * size * 3
}

sealed interface CubeParseResult {
    data class Success(val lut: CubeLut, val warnings: List<String>) : CubeParseResult
    data class Failure(val error: CubeError, val detail: String?) : CubeParseResult
}

enum class CubeError {
    LUT_1D_NOT_SUPPORTED,
    MISSING_SIZE,
    UNSUPPORTED_SIZE,
    BAD_DATA_LINE,
    WRONG_ENTRY_COUNT,
    TOO_LARGE,
    EMPTY_FILE,
    BAD_DOMAIN,
    UNKNOWN,
}
