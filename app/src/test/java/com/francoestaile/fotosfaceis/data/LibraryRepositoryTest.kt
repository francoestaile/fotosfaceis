package com.francoestaile.fotosfaceis.data

import com.francoestaile.fotosfaceis.filter.Adjustments
import com.francoestaile.fotosfaceis.filter.FilterRecipe
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class LibraryRepositoryTest {

    @get:Rule
    val temp = TemporaryFolder()

    private fun entry(id: String, fileName: String, createdAt: Long, source: VideoSource = VideoSource.RECORDED) =
        VideoEntry(
            id = id,
            fileName = fileName,
            createdAtMs = createdAt,
            durationMs = 12345L,
            width = 1080,
            height = 1920,
            rotationDegrees = 90,
            fps = 30f,
            source = source,
            recipe = FilterRecipe(
                presetId = "filme",
                lutId = "builtin:ourolatino.cube",
                lutIntensity = 0.8f,
                adjustments = Presets_filme(),
            ),
            selectedFrames = listOf(SelectedFrame(1_000_000L)),
            exportedPhotos = 2,
            exportedVideoAtMs = null,
        )

    private fun Presets_filme() = Adjustments(0.15f, 0f, 0.15f, 0.15f, -0.10f, 0.25f, 0.35f, 0.25f)

    private fun newRepo(dataDir: File, moviesDir: File) =
        LibraryRepository.default(dataDir, moviesDir)

    private fun touchVideo(moviesDir: File, fileName: String) {
        moviesDir.mkdirs()
        File(moviesDir, fileName).writeBytes(byteArrayOf(1, 2, 3))
    }

    @Test
    fun `video entry serialization round trip`() {
        val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
        val original = entry("v1", "CLIP_1.mp4", 1000L, VideoSource.IMPORTED)
        val text = json.encodeToString(VideoEntry.serializer(), original)
        val back = json.decodeFromString(VideoEntry.serializer(), text)
        assertEquals(original, back)
        assertEquals(VideoSource.IMPORTED, back.source)
        assertEquals(listOf(SelectedFrame(1_000_000L)), back.selectedFrames)
    }

    @Test
    fun `add persists atomically and reloads sorted by date`() = runBlocking {
        val dataDir = temp.newFolder("data")
        val moviesDir = File(temp.root, "movies").apply { mkdirs() }
        touchVideo(moviesDir, "a.mp4")
        touchVideo(moviesDir, "b.mp4")
        val repo = newRepo(dataDir, moviesDir)

        assertTrue(repo.load().isEmpty())
        repo.add(entry("a", "a.mp4", 1000L))
        repo.add(entry("b", "b.mp4", 2000L))

        val libraryFile = File(File(dataDir, "data"), "library.json")
        assertTrue(libraryFile.isFile)
        // Nenhum .tmp sobrando após a escrita atômica.
        val leftovers = libraryFile.parentFile!!.listFiles()!!.filter { it.name.endsWith(".tmp") }
        assertTrue(leftovers.isEmpty())

        val reloaded = newRepo(dataDir, moviesDir).load()
        assertEquals(listOf("b", "a"), reloaded.map { it.id })

        val raw = libraryFile.readText()
        assertTrue(raw.contains("\"schemaVersion\": 1"))
        assertTrue(raw.contains("ourolatino.cube"))
    }

    @Test
    fun `update modifies existing entry and persists`() = runBlocking {
        val dataDir = temp.newFolder("data")
        val moviesDir = File(temp.root, "movies").apply { mkdirs() }
        touchVideo(moviesDir, "a.mp4")
        val repo = newRepo(dataDir, moviesDir)
        repo.add(entry("a", "a.mp4", 1000L))

        val updated = repo.update("a") { it.copy(exportedPhotos = 5, selectedFrames = listOf(SelectedFrame(42L))) }
        assertNotNull(updated)
        assertEquals(5, updated!!.exportedPhotos)
        assertNull(repo.update("missing") { it })

        val reloaded = newRepo(dataDir, moviesDir).load()
        assertEquals(5, reloaded.single().exportedPhotos)
        assertEquals(listOf(SelectedFrame(42L)), reloaded.single().selectedFrames)
    }

    @Test
    fun `remove deletes only entry not video file`() = runBlocking {
        val dataDir = temp.newFolder("data")
        val moviesDir = File(temp.root, "movies").apply { mkdirs() }
        touchVideo(moviesDir, "a.mp4")
        val repo = newRepo(dataDir, moviesDir)
        repo.add(entry("a", "a.mp4", 1000L))

        assertTrue(repo.remove("a"))
        assertFalse(repo.remove("a"))
        assertTrue(repo.videos.value.isEmpty())
        assertTrue(File(moviesDir, "a.mp4").isFile)
        assertTrue(newRepo(dataDir, moviesDir).load().isEmpty())
    }

    @Test
    fun `load reconciles entries whose file disappeared and ignores orphans`() = runBlocking {
        val dataDir = temp.newFolder("data")
        val moviesDir = File(temp.root, "movies").apply { mkdirs() }
        touchVideo(moviesDir, "a.mp4")
        touchVideo(moviesDir, "b.mp4")
        val repo = newRepo(dataDir, moviesDir)
        repo.add(entry("a", "a.mp4", 1000L))
        repo.add(entry("b", "b.mp4", 2000L))

        // Arquivo de "a" some; arquivo órfão "orfao.mp4" aparece sem entrada.
        File(moviesDir, "a.mp4").delete()
        touchVideo(moviesDir, "orfao.mp4")

        val reconciled = newRepo(dataDir, moviesDir).load()
        assertEquals(listOf("b"), reconciled.map { it.id })

        // A reconciliação foi persistida: a entrada órfã não volta.
        val raw = File(File(dataDir, "data"), "library.json").readText()
        assertFalse(raw.contains("\"a\""))
        assertFalse(raw.contains("orfao.mp4"))
    }

    @Test
    fun `corrupted json does not crash and starts empty`() = runBlocking {
        val dataDir = temp.newFolder("data")
        val moviesDir = File(temp.root, "movies").apply { mkdirs() }
        touchVideo(moviesDir, "a.mp4")
        val dir = File(dataDir, "data").apply { mkdirs() }
        File(dir, "library.json").writeText("{ isto não é json válido ]]]")

        val repo = newRepo(dataDir, moviesDir)
        assertTrue(repo.load().isEmpty())
        // Consegue continuar usando normalmente depois da corrupção.
        repo.add(entry("a", "a.mp4", 1000L))
        assertEquals(listOf("a"), newRepo(dataDir, moviesDir).load().map { it.id })
    }

    @Test
    fun `missing library file and missing temp leftovers are tolerated`() = runBlocking {
        val dataDir = temp.newFolder("data")
        val moviesDir = File(temp.root, "movies").apply { mkdirs() }
        val repo = newRepo(dataDir, moviesDir)
        assertTrue(repo.load().isEmpty())
        assertFalse(repo.remove("nope"))
        assertEquals(null, repo.find("nope"))
    }

    @Test
    fun `legacy library json without clarity sharpen hdr loads cleanly`() = runBlocking {
        val dataDir = temp.newFolder("data")
        val moviesDir = File(temp.root, "movies").apply { mkdirs() }
        touchVideo(moviesDir, "legacy.mp4")
        val dir = File(dataDir, "data").apply { mkdirs() }
        File(dir, "library.json").writeText(
            """
            {
              "schemaVersion": 1,
              "videos": [
                {
                  "id": "legacy-1",
                  "fileName": "legacy.mp4",
                  "createdAtMs": 123456,
                  "durationMs": 5000,
                  "width": 1080,
                  "height": 1920,
                  "rotationDegrees": 0,
                  "fps": 30.0,
                  "source": "RECORDED",
                  "recipe": {
                    "schemaVersion": 1,
                    "presetId": "natural",
                    "lutId": null,
                    "lutIntensity": 0.7,
                    "adjustments": {
                      "beauty": 0.2,
                      "exposure": 0.05,
                      "contrast": 0.05,
                      "warmth": 0.05,
                      "saturation": 0.05,
                      "fade": 0.0,
                      "grain": 0.0,
                      "vignette": 0.0
                    }
                  },
                  "selectedFrames": [],
                  "exportedPhotos": 0,
                  "exportedVideoAtMs": null
                }
              ]
            }
            """.trimIndent(),
        )
        val loaded = newRepo(dataDir, moviesDir).load()
        assertEquals(1, loaded.size)
        val adj = loaded.single().recipe.adjustments
        assertEquals(0f, adj.clarity, 0f)
        assertEquals(0f, adj.sharpen, 0f)
        assertEquals(0f, adj.hdrStrength, 0f)
    }
}
