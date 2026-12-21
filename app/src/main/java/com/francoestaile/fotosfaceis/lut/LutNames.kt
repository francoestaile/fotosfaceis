package com.francoestaile.fotosfaceis.lut

import java.text.Normalizer
import java.util.Locale

/**
 * Utilitários puros de nomes de arquivos e nomes amigáveis de LUTs.
 */
object LutNames {

    private val COMBINING_MARKS = Regex("\\p{M}+")
    private val SPACE_OR_HYPHEN = Regex("[\\s-]+")
    private val INVALID_CHARS = Regex("[^a-z0-9_.]")
    private val MULTI_UNDERSCORE = Regex("_+")

    /**
     * Normaliza um nome de arquivo `.cube` conforme a seção 1.2 do spec:
     * minúsculo, sem acentos, espaços/caracteres inválidos → `_`, colapsa `_`,
     * remove `_`/`.` do início, apenas `[a-z0-9_.-]`, extensão `.cube`.
     */
    fun normalizeFileName(original: String): String {
        val leaf = original.substringAfterLast('/').substringAfterLast('\\')
        val withoutExt = if (leaf.endsWith(".cube", ignoreCase = true)) leaf.dropLast(5) else leaf
        val ascii = Normalizer.normalize(withoutExt, Normalizer.Form.NFD)
            .replace(COMBINING_MARKS, "")
        var name = ascii.lowercase(Locale.ROOT)
            .replace(SPACE_OR_HYPHEN, "_")
            .replace(INVALID_CHARS, "_")
            .replace(MULTI_UNDERSCORE, "_")
            .trim('_', '.')
        if (name.isEmpty()) name = "lut"
        return "$name.cube"
    }

    /** Se [baseName] já existir em [taken], acrescenta `_2`, `_3`, ... antes da extensão. */
    fun uniqueFileName(baseName: String, taken: Set<String>): String {
        if (baseName !in taken) return baseName
        val stem = if (baseName.endsWith(".cube")) baseName.dropLast(5) else baseName
        var i = 2
        while (true) {
            val candidate = "${stem}_$i.cube"
            if (candidate !in taken) return candidate
            i++
        }
    }

    /**
     * Deriva um nome amigável a partir do nome do arquivo:
     * remove extensão, troca `_` por espaço, remove prefixo "Presetpro",
     * colapsa espaços e capitaliza cada palavra. Ex.: `presetpro_gold_200.cube` → "Gold 200".
     */
    fun deriveDisplayName(fileName: String): String {
        val leaf = fileName.substringAfterLast('/').substringAfterLast('\\')
        val stem = if (leaf.endsWith(".cube", ignoreCase = true)) leaf.dropLast(5) else leaf
        var name = stem.replace('_', ' ').replace('-', ' ').trim()
        name = name.replace(Regex("(?i)^presetpro\\b\\s*"), "")
        name = name.replace(Regex("\\s+"), " ").trim()
        if (name.isEmpty()) return "LUT"
        return name.split(' ').joinToString(" ") { word ->
            if (word.isEmpty()) word
            else word.substring(0, 1).uppercase(Locale.ROOT) + word.substring(1).lowercase(Locale.ROOT)
        }
    }
}
