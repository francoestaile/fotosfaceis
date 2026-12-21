package com.francoestaile.fotosfaceis.lut

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.File
import java.util.Locale

class CubeParserTest {

    private fun cubeLine(r: Int, g: Int, b: Int, n: Int): String {
        val d = (n - 1).toFloat()
        return String.format(Locale.ROOT, "%.6f %.6f %.6f", r / d, g / d, b / d)
    }

    /** Gera um .cube válido no formato padrão (R varia mais rápido), com cabeçalho opcional. */
    private fun buildCube(
        n: Int,
        domainMin: String? = null,
        domainMax: String? = null,
        header: List<String> = listOf("# gerado em teste", "TITLE \"Teste $n\""),
        separator: String = "\n",
        bom: Boolean = false,
    ): String {
        val sb = StringBuilder()
        if (bom) sb.append('\uFEFF')
        for (h in header) sb.append(h).append(separator)
        domainMin?.let { sb.append("DOMAIN_MIN ").append(it).append(separator) }
        domainMax?.let { sb.append("DOMAIN_MAX ").append(it).append(separator) }
        sb.append("LUT_3D_SIZE ").append(n).append(separator)
        for (b in 0 until n) {
            for (g in 0 until n) {
                for (r in 0 until n) {
                    sb.append(cubeLine(r, g, b, n)).append(separator)
                }
            }
        }
        return sb.toString()
    }

    @Test
    fun `valid 17 cube parses with default domain and no warnings`() {
        val result = CubeParser.parseText(buildCube(17))
        assertTrue(result is CubeParseResult.Success)
        val success = result as CubeParseResult.Success
        val lut = success.lut
        assertEquals(17, lut.size)
        assertEquals(17 * 17 * 17 * 3, lut.data.size)
        assertEquals(0f, lut.domainMin[0], 0f)
        assertEquals(1f, lut.domainMax[2], 0f)
        assertTrue(success.warnings.isEmpty())
        assertTrue(lut.hasValidShape())
        // Ordem do .cube: R varia mais rápido.
        assertEquals(0f, lut.data[lut.offset(0, 0, 0)], 1e-4f)
        assertEquals(1f / 16f, lut.data[lut.offset(1, 0, 0)], 1e-4f)
        val idx = lut.offset(2, 3, 4)
        assertEquals(2f / 16f, lut.data[idx], 1e-4f)
        assertEquals(3f / 16f, lut.data[idx + 1], 1e-4f)
        assertEquals(4f / 16f, lut.data[idx + 2], 1e-4f)
        // Última entrada é (1,1,1).
        val last = lut.offset(16, 16, 16)
        assertEquals(1f, lut.data[last], 1e-4f)
        assertEquals(1f, lut.data[last + 1], 1e-4f)
        assertEquals(1f, lut.data[last + 2], 1e-4f)
    }

    @Test
    fun `valid 33 cube with domain comments crlf bom and case variations`() {
        val clean = buildCube(
            n = 33,
            domainMin = "-0.5 0.0 0.25",
            domainMax = "1.5 2.5 3.0",
            header = listOf(
                "# comentário",
                "",
                "  title \"ignorar isto\"",
                "# outro comentário",
                "   ",
            ),
            separator = "\r\n",
            bom = true,
        ).replace("DOMAIN_MIN", "domain_min").replace("DOMAIN_MAX", "Domain_Max")
            .replace("LUT_3D_SIZE", "lut_3d_size")
        val result = CubeParser.parseText(clean)
        assertTrue("falhou: $result", result is CubeParseResult.Success)
        val success = result as CubeParseResult.Success
        val lut = success.lut
        assertEquals(33, lut.size)
        assertEquals(-0.5f, lut.domainMin[0], 0f)
        assertEquals(0.25f, lut.domainMin[2], 0f)
        assertEquals(1.5f, lut.domainMax[0], 0f)
        assertEquals(3.0f, lut.domainMax[2], 0f)
        assertTrue(success.warnings.isEmpty())
    }

    @Test
    fun `scientific notation tabs and multiple spaces are tolerated`() {
        // LUT 2x2x2 com notação científica e tabs.
        val lines = StringBuilder("LUT_3D_SIZE 2\n")
        for (b in 0..1) for (g in 0..1) for (r in 0..1) {
            lines.append("${r}.0e0\t\t${g}.000E+00   ${b}.5e-1\n")
        }
        val result = CubeParser.parseText(lines.toString())
        assertTrue("resultado: $result", result is CubeParseResult.Success)
        val lut = (result as CubeParseResult.Success).lut
        assertEquals(2, lut.size)
        assertEquals(0.0f, lut.data[0], 0f)
        assertEquals(0.0f, lut.data[1], 0f)
        assertEquals(0.05f, lut.data[2], 1e-6f)
        assertEquals(1.0f, lut.data[3], 1e-6f)
    }

    @Test
    fun `parse is locale independent`() {
        val old = Locale.getDefault()
        try {
            Locale.setDefault(Locale("pt", "BR"))
            val result = CubeParser.parseText(buildCube(2))
            assertTrue("resultado: $result", result is CubeParseResult.Success)
            val lut = (result as CubeParseResult.Success).lut
            // Linhas: (0,0,0), (1,0,0), (0,1,0), (1,1,0), ...
            assertEquals(1.0f, lut.data[3], 1e-4f)  // segunda linha (r=1,g=0,b=0): R=1
            assertEquals(0.0f, lut.data[4], 1e-4f)  // G da segunda linha = 0
        } finally {
            Locale.setDefault(old)
        }
    }

    @Test
    fun `1d lut is rejected with specific error`() {
        val result = CubeParser.parseText("LUT_1D_SIZE 32\n0 0 0\n")
        assertEquals(CubeParseResult.Failure(CubeError.LUT_1D_NOT_SUPPORTED, "linha 1"), result)
    }

    @Test
    fun `missing LUT_3D_SIZE returns missing size`() {
        val result = CubeParser.parseText("# só comentário\nTITLE \"x\"\n0.0 0.0 0.0\n")
        assertTrue(result is CubeParseResult.Failure)
        assertEquals(CubeError.MISSING_SIZE, (result as CubeParseResult.Failure).error)
    }

    @Test
    fun `truncated file returns wrong entry count`() {
        val full = buildCube(4)
        val truncated = full.lines().dropLast(2).joinToString("\n")
        val result = CubeParser.parseText(truncated)
        assertTrue(result is CubeParseResult.Failure)
        val failure = result as CubeParseResult.Failure
        assertEquals(CubeError.WRONG_ENTRY_COUNT, failure.error)
        assertTrue(failure.detail.orEmpty().contains("64"))
    }

    @Test
    fun `extra data lines return wrong entry count`() {
        val text = buildCube(2) + "0.1 0.2 0.3\n"
        val result = CubeParser.parseText(text)
        assertTrue(result is CubeParseResult.Failure)
        assertEquals(CubeError.WRONG_ENTRY_COUNT, (result as CubeParseResult.Failure).error)
    }

    @Test
    fun `bad data line reports line number`() {
        val text = buildCube(2).replaceFirst("0.000000 0.000000 0.000000", "0.0 banana 0.0")
        val result = CubeParser.parseText(text)
        assertTrue(result is CubeParseResult.Failure)
        val failure = result as CubeParseResult.Failure
        assertEquals(CubeError.BAD_DATA_LINE, failure.error)
        assertTrue(failure.detail.orEmpty().contains("linha 4"))
    }

    @Test
    fun `line with two floats is a bad data line`() {
        val text = buildCube(2).replaceFirst("0.000000 0.000000 0.000000", "0.0 0.0")
        val result = CubeParser.parseText(text) as CubeParseResult.Failure
        assertEquals(CubeError.BAD_DATA_LINE, result.error)
    }

    @Test
    fun `unsupported sizes are rejected`() {
        for (n in listOf(0, 1, 66, 100)) {
            val text = if (n == 66 || n == 100) "LUT_3D_SIZE $n\n" else "LUT_3D_SIZE $n\n"
            val result = CubeParser.parseText(text)
            assertTrue("n=$n → $result", result is CubeParseResult.Failure)
            assertEquals("n=$n", CubeError.UNSUPPORTED_SIZE, (result as CubeParseResult.Failure).error)
        }
        val tooMany = CubeParser.parseText("LUT_3D_SIZE -3\n")
        assertEquals(CubeError.UNSUPPORTED_SIZE, (tooMany as CubeParseResult.Failure).error)
        val missingArg = CubeParser.parseText("LUT_3D_SIZE\n")
        assertEquals(CubeError.UNSUPPORTED_SIZE, (missingArg as CubeParseResult.Failure).error)
    }

    @Test
    fun `uncommon size between 2 and 65 is accepted with warning`() {
        val result = CubeParser.parseText(buildCube(5))
        assertTrue(result is CubeParseResult.Success)
        val success = result as CubeParseResult.Success
        assertEquals(5, success.lut.size)
        assertEquals(1, success.warnings.size)
        assertTrue(success.warnings[0].contains("5"))
    }

    @Test
    fun `common sizes have no warnings`() {
        for (n in listOf(2, 16, 17, 25, 32, 33, 64, 65)) {
            val result = CubeParser.parseText(buildCube(n))
            assertTrue("n=$n", result is CubeParseResult.Success)
            val warnings = (result as CubeParseResult.Success).warnings
            if (n == 2) {
                assertEquals("2 é tamanho incomum (fora da lista comum)", 1, warnings.size)
            } else {
                assertTrue("n=$n não deveria ter aviso: $warnings", warnings.isEmpty())
            }
        }
    }

    @Test
    fun `empty inputs return empty file`() {
        assertEquals(
            CubeError.EMPTY_FILE,
            (CubeParser.parseText("") as CubeParseResult.Failure).error,
        )
        assertEquals(
            CubeError.EMPTY_FILE,
            (CubeParser.parseText("\n\n# comentário\n   \n") as CubeParseResult.Failure).error,
        )
        assertEquals(
            CubeError.EMPTY_FILE,
            (CubeParser.parse(ByteArrayInputStream(ByteArray(0))) as CubeParseResult.Failure).error,
        )
    }

    @Test
    fun `bad domain values return bad domain`() {
        val equal = buildCube(2, domainMin = "0 0 0", domainMax = "1 0 1")
        assertEquals(CubeError.BAD_DOMAIN, (CubeParser.parseText(equal) as CubeParseResult.Failure).error)

        val inverted = buildCube(2, domainMin = "0 0 0", domainMax = "1 1 -1")
        assertEquals(CubeError.BAD_DOMAIN, (CubeParser.parseText(inverted) as CubeParseResult.Failure).error)

        val nonNumeric = buildCube(2, domainMin = "0 zero 0", domainMax = "1 1 1")
        assertEquals(CubeError.BAD_DOMAIN, (CubeParser.parseText(nonNumeric) as CubeParseResult.Failure).error)

        val shortLine = "LUT_3D_SIZE 2\nDOMAIN_MIN 0 0\n" + buildCube(2).lines().drop(3).joinToString("\n")
        assertEquals(CubeError.BAD_DOMAIN, (CubeParser.parseText(shortLine) as CubeParseResult.Failure).error)
    }

    @Test
    fun `too large stream returns too large`() {
        val text = buildCube(17)
        val result = CubeParser.parse(ByteArrayInputStream(text.toByteArray()), 1000L)
        assertTrue(result is CubeParseResult.Failure)
        assertEquals(CubeError.TOO_LARGE, (result as CubeParseResult.Failure).error)
    }

    @Test
    fun `parse file handles empty missing and valid files`() {
        val dir = kotlin.io.path.createTempDirectory("cubeparser").toFile()
        try {
            val missing = File(dir, "nao_existe.cube")
            assertEquals(CubeError.EMPTY_FILE, (CubeParser.parse(missing) as CubeParseResult.Failure).error)

            val empty = File(dir, "vazio.cube").apply { writeText("") }
            assertEquals(CubeError.EMPTY_FILE, (CubeParser.parse(empty) as CubeParseResult.Failure).error)

            val valid = File(dir, "valido.cube").apply { writeText(buildCube(16)) }
            val result = CubeParser.parse(valid)
            assertTrue(result is CubeParseResult.Success)
            assertEquals(16, (result as CubeParseResult.Success).lut.size)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun `garbage binary never throws`() {
        val bytes = ByteArray(2048) { (it * 31 + 7).toByte() }
        val result = CubeParser.parse(ByteArrayInputStream(bytes))
        assertTrue(result is CubeParseResult.Failure)
    }

    @Test
    fun `duplicate size and unknown keyword are rejected without crashing`() {
        val dup = "LUT_3D_SIZE 2\nLUT_3D_SIZE 2\n" + buildCube(2).lines().drop(3).joinToString("\n")
        assertEquals(CubeError.BAD_DATA_LINE, (CubeParser.parseText(dup) as CubeParseResult.Failure).error)

        val unknown = buildCube(2).replaceFirst("LUT_3D_SIZE 2", "LUT_3D_SIZE 2\nFOO_BAR 1 2 3")
        val result = CubeParser.parseText(unknown)
        assertTrue(result is CubeParseResult.Failure)
        assertEquals(CubeError.BAD_DATA_LINE, (result as CubeParseResult.Failure).error)
    }
}
