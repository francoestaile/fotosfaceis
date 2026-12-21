package com.francoestaile.fotosfaceis.camera

import com.francoestaile.fotosfaceis.data.QualityOption
import kotlin.math.roundToInt

/** Faixa de qualidade de vídeo resolvida para a câmera atual. */
enum class QualityTier { UHD, FHD, LOWER }

data class QualityResolution(
    val tier: QualityTier,
    val warn4kUnsupported: Boolean,
    val warnQualityFallback: Boolean,
)

data class FpsResolution(val fps: Int, val warn60Unsupported: Boolean)

/**
 * Regras puras (testáveis em JVM) de escolha de qualidade, FPS e bitrate,
 * seguindo a seção 7 do spec (consultar suporte antes de oferecer 4K/60 e cair
 * para 1080p/30 com aviso quando indisponível).
 */
object CameraSpec {

    /** Bitrate base (bits/s) em 30 fps e qualidade "Normal". */
    private const val BASE_FHD = 20_000_000.0
    private const val BASE_UHD = 60_000_000.0
    private const val BASE_LOWER = 10_000_000.0
    private const val FPS_60_FACTOR = 1.5

    private const val MIN_BITRATE = 2_000_000
    private const val MAX_BITRATE = 150_000_000

    /**
     * Decide a qualidade efetiva da gravação.
     * - 4K pedido e suportado → UHD.
     * - 4K pedido e não suportado → FHD (ou LOWER) com aviso.
     * - 1080p pedido e suportado → FHD; senão LOWER com aviso.
     * - Nenhuma qualidade de vídeo suportada → null.
     */
    fun resolveQuality(
        want4k: Boolean,
        supportsUhd: Boolean,
        supportsFhd: Boolean,
        supportsLower: Boolean,
    ): QualityResolution? {
        if (want4k) {
            if (supportsUhd) return QualityResolution(QualityTier.UHD, warn4kUnsupported = false, warnQualityFallback = false)
            return when {
                supportsFhd -> QualityResolution(QualityTier.FHD, warn4kUnsupported = true, warnQualityFallback = false)
                supportsLower -> QualityResolution(QualityTier.LOWER, warn4kUnsupported = true, warnQualityFallback = false)
                else -> null
            }
        }
        return when {
            supportsFhd -> QualityResolution(QualityTier.FHD, warn4kUnsupported = false, warnQualityFallback = false)
            supportsLower -> QualityResolution(QualityTier.LOWER, warn4kUnsupported = false, warnQualityFallback = true)
            supportsUhd -> QualityResolution(QualityTier.UHD, warn4kUnsupported = false, warnQualityFallback = true)
            else -> null
        }
    }

    /** Decide o FPS efetivo: 60 só se pedido e suportado; senão 30 (com aviso se pedia 60). */
    fun resolveFps(want60: Boolean, supports60: Boolean): FpsResolution {
        return if (want60 && supports60) {
            FpsResolution(60, warn60Unsupported = false)
        } else {
            FpsResolution(30, warn60Unsupported = want60)
        }
    }

    /** Bitrate alvo (bits/s) proporcional à qualidade, FPS e preset de qualidade. */
    fun bitrateFor(tier: QualityTier, fps: Int, quality: QualityOption): Int {
        val base = when (tier) {
            QualityTier.UHD -> BASE_UHD
            QualityTier.FHD -> BASE_FHD
            QualityTier.LOWER -> BASE_LOWER
        }
        val fpsFactor = if (fps >= 60) FPS_60_FACTOR else 1.0
        val multiplier = when (quality) {
            QualityOption.NORMAL -> 1.0
            QualityOption.HIGH -> 1.25
            QualityOption.MAX -> 1.55
        }
        return (base * fpsFactor * multiplier).roundToInt().coerceIn(MIN_BITRATE, MAX_BITRATE)
    }
}
