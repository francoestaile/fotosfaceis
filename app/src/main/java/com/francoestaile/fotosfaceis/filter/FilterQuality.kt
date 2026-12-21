package com.francoestaile.fotosfaceis.filter

/** Qualidade do filtro (controla o nº de amostras da suavização de pele). */
enum class FilterQuality(val define: String, val beautySamples: Int) {
    LIGHT("QUALITY_LIGHT", 8),
    VIDEO("QUALITY_VIDEO", 12),
    PHOTO("QUALITY_PHOTO", 24),
}

/** Tipo da textura de entrada do [FilterRenderer]. */
enum class InputKind(val define: String) {
    /** Preview da câmera: samplerExternalOES (GL_TEXTURE_EXTERNAL_OES). */
    OES("INPUT_OES"),

    /** Bitmap/Media3/decodificação: sampler2D (GL_TEXTURE_2D). */
    TWO_D("INPUT_2D"),
}
