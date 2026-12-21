package com.francoestaile.fotosfaceis.video

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class VideoPathsTest {

    @get:Rule
    val tmp = TemporaryFolder()

    @Test
    fun `new clip file follows CLIP_yyyyMMdd_HHmmss pattern`() {
        val dir = tmp.newFolder("movies")
        val now = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).parse("20261220_143005")!!.time
        val file = VideoPaths.newClipFile(dir, now)
        assertEquals("CLIP_20261220_143005.mp4", file.name)
        assertTrue(file.name.matches(Regex("^CLIP_\\d{8}_\\d{6}\\.mp4$")))
        assertEquals(dir, file.parentFile)
    }

    @Test
    fun `new clip file is unique within the same second`() {
        val dir = tmp.newFolder("movies")
        val now = 1_800_000_000_000L
        val a = VideoPaths.newClipFile(dir, now)
        assertTrue(a.createNewFile())
        val b = VideoPaths.newClipFile(dir, now)
        assertNotEquals(a.name, b.name)
        assertTrue(b.name.endsWith(".mp4"))
        assertTrue(b.name.startsWith(a.name.removeSuffix(".mp4")))
        assertTrue(b.createNewFile())
        val c = VideoPaths.newClipFile(dir, now)
        assertFalse(c.exists())
        assertTrue(c.name != a.name && c.name != b.name)
    }

    @Test
    fun `import extension keeps short alphanumeric original extension or falls back to mp4`() {
        assertEquals("mp4", VideoPaths.importExtension("video.mp4"))
        assertEquals("mov", VideoPaths.importExtension("IMG_0001.MOV"))
        assertEquals("mkv", VideoPaths.importExtension("whatsapp video.mkv"))
        assertEquals("webm", VideoPaths.importExtension("clip.webm"))
        assertEquals("3gp", VideoPaths.importExtension("antigo.3GP"))
        assertEquals("mp4", VideoPaths.importExtension("sem_extensao"))
        assertEquals("mp4", VideoPaths.importExtension(".mp4"))
        assertEquals("mp4", VideoPaths.importExtension("arquivo."))
        assertEquals("mpeg4", VideoPaths.importExtension("video.mpeg4")) // 5 chars alfanuméricos: mantém
        assertEquals("mp4", VideoPaths.importExtension("video.mpeg-4")) // caracteres inválidos
        assertEquals("mp4", VideoPaths.importExtension("video.123456")) // > 5 chars
        assertEquals("mp4", VideoPaths.importExtension("video.éé"))
        assertEquals("mp4", VideoPaths.importExtension(null))
        assertEquals("mp4", VideoPaths.importExtension(""))
        // caminhos/URIs com pastas: usa só o nome do arquivo
        assertEquals("mov", VideoPaths.importExtension("content://media/external/video/media/42/meu.clipe.MOV"))
        assertEquals("mp4", VideoPaths.importExtension("pasta.com/arquivo"))
    }

    @Test
    fun `new import file follows IMPORT pattern and is unique within the same second`() {
        val dir = tmp.newFolder("imports")
        val now = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).parse("20261220_143005")!!.time
        val a = VideoPaths.newImportFile(dir, "tiktok.mov", now)
        assertEquals("IMPORT_20261220_143005.mov", a.name)
        assertTrue(a.name.matches(Regex("^IMPORT_\\d{8}_\\d{6}\\.mov$")))
        assertEquals(dir, a.parentFile)
        assertTrue(a.createNewFile())
        val b = VideoPaths.newImportFile(dir, "tiktok.mov", now)
        assertEquals("IMPORT_20261220_143005_1.mov", b.name)
        assertFalse(b.exists())
        assertTrue(b.createNewFile())
        val c = VideoPaths.newImportFile(dir, "outro.mov", now)
        assertEquals("IMPORT_20261220_143005_2.mov", c.name)

        // Extensão desconhecida cai para mp4, e o contador é independente por extensão.
        val d = VideoPaths.newImportFile(dir, "estranho.xyzabc", now)
        assertEquals("IMPORT_20261220_143005.mp4", d.name)
    }

    @Test
    fun `format duration covers seconds minutes and hours`() {
        assertEquals("00:00", VideoPaths.formatDuration(0))
        assertEquals("00:00", VideoPaths.formatDuration(-500))
        assertEquals("00:09", VideoPaths.formatDuration(9_999))
        assertEquals("01:05", VideoPaths.formatDuration(65_000))
        assertEquals("59:59", VideoPaths.formatDuration(3_599_000))
        assertEquals("1:00:00", VideoPaths.formatDuration(3_600_000))
        assertEquals("1:02:03", VideoPaths.formatDuration(3_723_000))
    }

    @Test
    fun `format date is pt-BR dd MM yyyy HH mm`() {
        val ms = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).parse("2026-12-20 14:30")!!.time
        assertEquals("20/12/2026 14:30", VideoPaths.formatDate(ms))
    }
}
