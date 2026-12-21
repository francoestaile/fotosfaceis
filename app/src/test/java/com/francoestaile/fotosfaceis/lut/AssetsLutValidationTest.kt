package com.francoestaile.fotosfaceis.lut

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Varre os arquivos `.cube` de `src/main/assets/luts/` e valida TODOS com o parser.
 * Pasta vazia ou ausente → teste passa (o app funciona com 0 a 6 LUTs).
 */
class AssetsLutValidationTest {

    private val lutsDir = File("src/main/assets/luts")

    @Test
    fun `every bundled cube file is a valid 3d lut`() {
        if (!lutsDir.isDirectory) return
        val files = lutsDir.listFiles { f -> f.isFile && f.name.endsWith(".cube", ignoreCase = true) }
            ?.sortedBy { it.name }
            ?: emptyList()
        for (file in files) {
            val result = CubeParser.parse(file)
            assertTrue(
                "LUT embutida inválida: ${file.name} → $result",
                result is CubeParseResult.Success,
            )
            val success = result as CubeParseResult.Success
            val lut = success.lut
            assertTrue("${file.name}: forma inválida", lut.hasValidShape())
            assertTrue("${file.name}: tamanho ${lut.size}", lut.size in 2..65)
            assertTrue(
                "${file.name}: avisos inesperados ${success.warnings}",
                success.warnings.isEmpty(),
            )
            // Todas as entradas devem estar em faixa numérica sã.
            assertTrue("${file.name}: valores não finitos", lut.data.all { it.isFinite() })
            // Nome permitido (letras, dígitos, `_`, `.`, `-`, extensão `.cube`).
            assertTrue("${file.name}: nome fora do padrão", Regex("[A-Za-z0-9_.-]+\\.cube").matches(file.name))
        }
    }

    @Test
    fun `manifest maps every bundled cube to a non blank friendly name`() {
        if (!lutsDir.isDirectory) return
        val files = lutsDir.listFiles { f -> f.isFile && f.name.endsWith(".cube", ignoreCase = true) }
            ?.map { it.name }?.toSet() ?: emptySet()
        if (files.isEmpty()) return
        val manifestFile = File(lutsDir, "luts.json")
        if (!manifestFile.isFile) return
        val root = Json.parseToJsonElement(manifestFile.readText(Charsets.UTF_8)).jsonObject
        val luts = root["luts"]!!.jsonObject
        for (file in files) {
            val name = luts[file]?.jsonPrimitive?.content
            assertTrue("manifesto sem nome para $file", !name.isNullOrBlank())
        }
        for (key in luts.keys) {
            assertTrue("manifesto cita arquivo ausente: $key", key in files)
        }
    }

    @Test
    fun `every bundled cube builds a 2d atlas within common gpu limits`() {
        if (!lutsDir.isDirectory) return
        val files = lutsDir.listFiles { f -> f.isFile && f.name.endsWith(".cube", ignoreCase = true) }
            ?.sortedBy { it.name } ?: emptyList()
        for (file in files) {
            val result = CubeParser.parse(file) as? CubeParseResult.Success ?: continue
            val lut = result.lut
            val atlas = LutAtlas.build(lut)
            val grid = LutAtlas.gridSize(lut.size)
            assertEquals("${file.name}: grade", grid, atlas.cols)
            assertEquals("${file.name}: grade linhas", grid, atlas.rows)
            assertEquals("${file.name}: largura", lut.size * grid, atlas.width)
            assertEquals("${file.name}: altura", lut.size * grid, atlas.height)
            assertTrue("${file.name}: atlas muito largo", atlas.width <= 2048)
            assertTrue("${file.name}: atlas muito alto", atlas.height <= 2048)
            assertEquals("${file.name}: bytes RGBA", atlas.width * atlas.height * 4, atlas.rgbaBytes().size)
        }
    }

    @Test
    fun `expected bundled filenames are valid when present`() {
        if (!lutsDir.isDirectory) return
        val expected = listOf(
            "GrafiteRose.cube" to 3,
            "NoirDourado.cube" to 3,
            "ourolatino.cube" to 3,
            "canelaveludo.cube" to 3,
            "gasparnoe.cube" to 3,
        )
        for ((name, size) in expected) {
            val file = File(lutsDir, name)
            if (!file.isFile) continue
            val result = CubeParser.parse(file)
            assertTrue("$name inválida: $result", result is CubeParseResult.Success)
            assertEquals(name, size, (result as CubeParseResult.Success).lut.size)
        }
    }
}
