package com.francoestaile.fotosfaceis.lut

import java.io.BufferedReader
import java.io.File
import java.io.FileInputStream
import java.io.InputStream
import java.io.InputStreamReader

/**
 * Parser `.cube` 3D em Kotlin puro (sem dependências Android), em streaming.
 * Nunca lança exceção para fora: todo erro vira [CubeParseResult.Failure].
 */
object CubeParser {

    /** Limite de tamanho de arquivo (~40 MB). */
    const val MAX_FILE_BYTES: Long = 40L * 1024 * 1024

    private val COMMON_SIZES = setOf(16, 17, 25, 32, 33, 64, 65)
    private const val MIN_SIZE = 2
    private const val MAX_SIZE = 65

    fun parse(file: File): CubeParseResult {
        return try {
            if (!file.exists() || file.length() == 0L) {
                return CubeParseResult.Failure(CubeError.EMPTY_FILE, null)
            }
            if (file.length() > MAX_FILE_BYTES) {
                return CubeParseResult.Failure(CubeError.TOO_LARGE, "arquivo com ${file.length()} bytes")
            }
            FileInputStream(file).use { input ->
                parse(input)
            }
        } catch (_: Exception) {
            CubeParseResult.Failure(CubeError.EMPTY_FILE, null)
        }
    }

    fun parse(input: InputStream): CubeParseResult = parse(input, MAX_FILE_BYTES)

    /** Variante com limite configurável (usada em testes). */
    fun parse(input: InputStream, maxBytes: Long = MAX_FILE_BYTES): CubeParseResult {
        return try {
            parseInternal(LimitedInputStream(input, maxBytes))
        } catch (_: SizeLimitExceeded) {
            CubeParseResult.Failure(CubeError.TOO_LARGE, null)
        } catch (t: Throwable) {
            // Nunca propaga exceção: qualquer falha inesperada vira erro tratado.
            CubeParseResult.Failure(CubeError.BAD_DATA_LINE, t.message)
        }
    }

    fun parseText(text: String): CubeParseResult = parse(text.byteInputStream(Charsets.UTF_8))

    private fun parseInternal(input: InputStream): CubeParseResult {
        val reader = BufferedReader(InputStreamReader(input, Charsets.UTF_8), 64 * 1024)
        var size: Int? = null
        var expected = 0
        var data: FloatArray? = null
        var count = 0
        var lineNo = 0
        var sawContent = false
        val domainMin = floatArrayOf(0f, 0f, 0f)
        val domainMax = floatArrayOf(1f, 1f, 1f)
        val warnings = mutableListOf<String>()
        val tokens = ArrayList<String>(4)

        reader.use { br ->
            while (true) {
                val raw = br.readLine() ?: break
                lineNo++
                var line = raw
                if (lineNo == 1) line = line.removePrefix("\uFEFF")
                line = line.trim()
                if (line.isEmpty() || line.startsWith("#")) continue
                sawContent = true

                // TITLE pode conter qualquer texto (inclusive espaços e aspas): ignorar.
                if (line.startsWith("TITLE", ignoreCase = true) &&
                    (line.length == 5 || line[5].isWhitespace())
                ) {
                    continue
                }

                splitTokens(line, tokens)
                if (tokens.isEmpty()) continue
                val first = tokens[0]
                val keyword = first.uppercase()

                if (keyword == "LUT_1D_SIZE") {
                    return CubeParseResult.Failure(
                        CubeError.LUT_1D_NOT_SUPPORTED,
                        "linha $lineNo",
                    )
                }

                if (keyword == "LUT_3D_SIZE") {
                    if (tokens.size < 2) {
                        return CubeParseResult.Failure(CubeError.UNSUPPORTED_SIZE, "linha $lineNo")
                    }
                    val n = tokens[1].toIntOrNull()
                        ?: return CubeParseResult.Failure(CubeError.UNSUPPORTED_SIZE, "linha $lineNo")
                    if (n < MIN_SIZE || n > MAX_SIZE) {
                        return CubeParseResult.Failure(CubeError.UNSUPPORTED_SIZE, "LUT_3D_SIZE $n")
                    }
                    if (size != null) {
                        return CubeParseResult.Failure(CubeError.BAD_DATA_LINE, "LUT_3D_SIZE duplicado na linha $lineNo")
                    }
                    size = n
                    expected = n * n * n
                    data = FloatArray(expected * 3)
                    continue
                }

                if (keyword == "DOMAIN_MIN" || keyword == "DOMAIN_MAX") {
                    if (tokens.size != 4) {
                        return CubeParseResult.Failure(CubeError.BAD_DOMAIN, "linha $lineNo")
                    }
                    val target = if (keyword == "DOMAIN_MIN") domainMin else domainMax
                    for (i in 0 until 3) {
                        val v = tokens[i + 1].toFloatOrNull()
                        if (v == null || !v.isFinite()) {
                            return CubeParseResult.Failure(CubeError.BAD_DOMAIN, "linha $lineNo")
                        }
                        target[i] = v
                    }
                    continue
                }

                if (isNumericStart(first)) {
                    val n = size
                    val arr = data
                    if (n == null || arr == null) {
                        return CubeParseResult.Failure(CubeError.MISSING_SIZE, "dados antes de LUT_3D_SIZE (linha $lineNo)")
                    }
                    if (tokens.size != 3) {
                        return CubeParseResult.Failure(CubeError.BAD_DATA_LINE, "linha $lineNo")
                    }
                    if (count >= expected) {
                        return CubeParseResult.Failure(
                            CubeError.WRONG_ENTRY_COUNT,
                            "mais linhas de dados do que ${expected} (linha $lineNo)",
                        )
                    }
                    for (i in 0 until 3) {
                        val v = tokens[i].toFloatOrNull()
                        if (v == null || !v.isFinite()) {
                            return CubeParseResult.Failure(CubeError.BAD_DATA_LINE, "linha $lineNo")
                        }
                        arr[count * 3 + i] = v
                    }
                    count++
                    continue
                }

                // Palavra-chave desconhecida ou lixo: erro de linha de dados.
                return CubeParseResult.Failure(CubeError.BAD_DATA_LINE, "linha $lineNo")
            }
        }

        if (!sawContent) {
            return CubeParseResult.Failure(CubeError.EMPTY_FILE, null)
        }
        val n = size ?: return CubeParseResult.Failure(CubeError.MISSING_SIZE, null)
        val arr = data ?: return CubeParseResult.Failure(CubeError.MISSING_SIZE, null)

        for (i in 0 until 3) {
            if (!domainMin[i].isFinite() || !domainMax[i].isFinite() || domainMax[i] <= domainMin[i]) {
                return CubeParseResult.Failure(CubeError.BAD_DOMAIN, "canal ${'R' + i}")
            }
        }
        if (count != expected) {
            return CubeParseResult.Failure(
                CubeError.WRONG_ENTRY_COUNT,
                "esperadas $expected linhas de dados, encontradas $count",
            )
        }
        if (n !in COMMON_SIZES) {
            warnings.add("Tamanho incomum de LUT: $n (as comuns são 16, 17, 25, 32, 33, 64 e 65)")
        }
        val lut = CubeLut(n, domainMin.copyOf(), domainMax.copyOf(), arr)
        return CubeParseResult.Success(lut, warnings)
    }

    private fun isNumericStart(token: String): Boolean {
        if (token.isEmpty()) return false
        val c = token[0]
        return c.isDigit() || c == '-' || c == '+' || c == '.'
    }

    private fun splitTokens(line: String, out: MutableList<String>) {
        out.clear()
        var i = 0
        val len = line.length
        while (i < len) {
            while (i < len && line[i].isWhitespace()) i++
            if (i >= len) break
            val start = i
            while (i < len && !line[i].isWhitespace()) i++
            out.add(line.substring(start, i))
        }
    }

    private class SizeLimitExceeded : RuntimeException()

    private class LimitedInputStream(
        private val delegate: InputStream,
        private val limit: Long,
    ) : InputStream() {
        private var count = 0L

        override fun read(): Int {
            val b = delegate.read()
            if (b >= 0) {
                count++
                if (count > limit) throw SizeLimitExceeded()
            }
            return b
        }

        override fun read(b: ByteArray, off: Int, len: Int): Int {
            val n = delegate.read(b, off, len)
            if (n > 0) {
                count += n
                if (count > limit) throw SizeLimitExceeded()
            }
            return n
        }

        override fun close() = delegate.close()
    }
}
