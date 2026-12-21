package com.francoestaile.fotosfaceis.lut

import com.francoestaile.fotosfaceis.data.LutOrigin
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayInputStream
import java.io.File
import java.util.Locale

class UserLutStoreTest {

    @get:Rule
    val temp = TemporaryFolder()

    private fun cube(n: Int): String {
        val sb = StringBuilder("LUT_3D_SIZE $n\n")
        for (b in 0 until n) for (g in 0 until n) for (r in 0 until n) {
            val d = (n - 1).toFloat()
            sb.append(String.format(Locale.ROOT, "%.5f %.5f %.5f\n", r / d, g / d, b / d))
        }
        return sb.toString()
    }

    @Test
    fun `import valid cube stores file and metadata and can be loaded`() = runBlocking {
        val dir = File(temp.root, "luts")
        val store = UserLutStore(dir)
        val result = store.import("Meu Filtro", "original.cube", ByteArrayInputStream(cube(4).toByteArray()))
        assertTrue("resultado: $result", result is LutImportResult.Success)
        val info = (result as LutImportResult.Success).info
        assertEquals("Meu Filtro", info.displayName)
        assertEquals(4, info.size)
        assertEquals(LutOrigin.USER, info.origin)
        assertTrue(info.id.startsWith("user:"))
        val storedFile = File(dir, info.fileName)
        assertTrue(storedFile.isFile)
        assertTrue(storedFile.name.endsWith(".cube"))
        assertTrue(File(dir, UserLutStore.META_FILE_NAME).isFile)

        assertEquals(listOf(info), store.list())

        val loaded = store.loadLut(info.id)
        assertTrue(loaded is CubeParseResult.Success)
        assertEquals(4, (loaded as CubeParseResult.Success).lut.size)

        // Sem .tmp sobrando.
        val leftovers = dir.listFiles()!!.filter { it.name.endsWith(".tmp") }
        assertTrue(leftovers.isEmpty())
    }

    @Test
    fun `blank display name derives from original file name`() = runBlocking {
        val store = UserLutStore(File(temp.root, "luts"))
        val result = store.import("   ", "Presetpro - Golden Hour.cube", ByteArrayInputStream(cube(2).toByteArray()))
        assertTrue(result is LutImportResult.Success)
        assertEquals("Golden Hour", (result as LutImportResult.Success).info.displayName)
    }

    @Test
    fun `invalid cubes are rejected and leave no files behind`() = runBlocking {
        val dir = File(temp.root, "luts")
        val store = UserLutStore(dir)
        val cases = listOf(
            "LUT_1D_SIZE 32\n0 0 0\n" to CubeError.LUT_1D_NOT_SUPPORTED,
            "# nada\n" to CubeError.EMPTY_FILE,
            "LUT_3D_SIZE 2\n0 0 0\n" to CubeError.WRONG_ENTRY_COUNT,
            "LUT_3D_SIZE 66\n" to CubeError.UNSUPPORTED_SIZE,
            "LUT_3D_SIZE 2\n0 0 0\n0 0 0\n0 0 0\n0 0 0\n0 0 0\n0 0 0\n0 0 0\n0 0 banana\n" to CubeError.BAD_DATA_LINE,
            "LUT_3D_SIZE 2\nDOMAIN_MIN 0 0 0\nDOMAIN_MAX 0 0 0\n" to CubeError.BAD_DOMAIN,
        )
        for ((text, expected) in cases) {
            val result = store.import("X", "x.cube", ByteArrayInputStream(text.toByteArray()))
            assertTrue("esperado falha para $text → $result", result is LutImportResult.Failure)
            assertEquals(expected, (result as LutImportResult.Failure).error)
        }
        val empty = store.import("X", "x.cube", ByteArrayInputStream(ByteArray(0)))
        assertEquals(CubeError.EMPTY_FILE, (empty as LutImportResult.Failure).error)

        assertTrue(store.list().isEmpty())
        // Nenhum .cube ou .tmp ficou para trás.
        val files = dir.listFiles()?.filter { it.name.endsWith(".cube") || it.name.endsWith(".tmp") } ?: emptyList()
        assertTrue("sobraram arquivos: $files", files.isEmpty())
    }

    @Test
    fun `rename and delete update metadata and disk`() = runBlocking {
        val dir = File(temp.root, "luts")
        val store = UserLutStore(dir)
        val a = (store.import("Primeira", null, ByteArrayInputStream(cube(4).toByteArray())) as LutImportResult.Success).info
        val b = (store.import("Segunda", null, ByteArrayInputStream(cube(5).toByteArray())) as LutImportResult.Success).info
        assertFalse(a.id == b.id)

        assertTrue(store.rename(a.id, "Renomeada"))
        assertFalse(store.rename(a.id, "   "))
        assertFalse(store.rename("user:nao-existe", "x"))
        assertEquals("Renomeada", store.list().first { it.id == a.id }.displayName)

        // Persistiu em disco: nova instância enxerga o novo nome.
        val fresh = UserLutStore(dir)
        assertEquals("Renomeada", fresh.list().first { it.id == a.id }.displayName)

        assertTrue(fresh.delete(a.id))
        assertFalse(File(dir, a.fileName).exists())
        assertFalse(fresh.delete(a.id))
        assertEquals(listOf(b.id), fresh.list().map { it.id })
        assertNull(fresh.loadLut(a.id))
    }

    @Test
    fun `duplicate sha is rejected`() = runBlocking {
        val dir = File(temp.root, "luts")
        val store = UserLutStore(dir)
        val bytes = cube(3).toByteArray()
        val first = store.import("Mesmo", null, ByteArrayInputStream(bytes))
        assertTrue(first is LutImportResult.Success)
        val duplicate = store.import("Mesmo copia", null, ByteArrayInputStream(bytes))
        assertTrue(duplicate is LutImportResult.Duplicate)
        assertEquals(1, store.list().size)
    }

    @Test
    fun `reconciles entries whose file disappeared`() = runBlocking {
        val dir = File(temp.root, "luts")
        val store = UserLutStore(dir)
        val a = (store.import("A", null, ByteArrayInputStream(cube(2).toByteArray())) as LutImportResult.Success).info
        File(dir, a.fileName).delete()
        val fresh = UserLutStore(dir)
        assertTrue(fresh.list().isEmpty())
        assertNull(fresh.loadLut(a.id))
    }

    @Test
    fun `corrupted metadata file does not crash`() = runBlocking {
        val dir = File(temp.root, "luts").apply { mkdirs() }
        File(dir, UserLutStore.META_FILE_NAME).writeText("{ corrompido ]]")
        val store = UserLutStore(dir)
        assertTrue(store.list().isEmpty())
        val imported = store.import("Novo", null, ByteArrayInputStream(cube(2).toByteArray()))
        assertTrue(imported is LutImportResult.Success)
    }
}
