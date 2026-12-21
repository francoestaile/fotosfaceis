package com.francoestaile.fotosfaceis.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File
import java.io.FileOutputStream
import java.nio.file.Files
import java.nio.file.StandardCopyOption

@Serializable
data class LibraryFile(
    val schemaVersion: Int = 1,
    val videos: List<VideoEntry> = emptyList(),
)

/**
 * Biblioteca local de vídeos em JSON (filesDir/data/library.json).
 *
 * - Escrita atômica: grava em `.tmp`, sincroniza e renomeia por cima do destino.
 * - Protegida por [Mutex] para todas as operações.
 * - [load] reconcilia com os arquivos reais: remove entradas cujo arquivo sumiu;
 *   arquivos órfãos (sem entrada) são ignorados sem quebrar.
 */
class LibraryRepository(
    private val libraryFile: File,
    private val moviesDir: File,
) {
    private val mutex = Mutex()
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        prettyPrint = true
    }
    private var loaded = false
    private val _videos = MutableStateFlow<List<VideoEntry>>(emptyList())
    val videos: StateFlow<List<VideoEntry>> = _videos.asStateFlow()

    fun fileFor(entry: VideoEntry): File = File(moviesDir, entry.fileName)

    suspend fun load(): List<VideoEntry> = withContext(Dispatchers.IO) {
        mutex.withLock {
            ensureLoadedLocked()
            _videos.value
        }
    }

    /** Re-lê o disco e reconcilia com os arquivos reais (chamar ao abrir o app). */
    suspend fun reconcile(): List<VideoEntry> = withContext(Dispatchers.IO) {
        mutex.withLock {
            loaded = false
            ensureLoadedLocked()
            _videos.value
        }
    }

    suspend fun find(id: String): VideoEntry? = withContext(Dispatchers.IO) {
        mutex.withLock {
            ensureLoadedLocked()
            _videos.value.firstOrNull { it.id == id }
        }
    }

    suspend fun add(entry: VideoEntry): List<VideoEntry> = withContext(Dispatchers.IO) {
        mutex.withLock {
            ensureLoadedLocked()
            val next = (_videos.value.filterNot { it.id == entry.id } + entry)
                .sortedByDescending { it.createdAtMs }
            persistLocked(next)
            next
        }
    }

    suspend fun update(id: String, transform: (VideoEntry) -> VideoEntry): VideoEntry? =
        withContext(Dispatchers.IO) {
            mutex.withLock {
                ensureLoadedLocked()
                val current = _videos.value.firstOrNull { it.id == id } ?: return@withLock null
                val updated = transform(current)
                val next = _videos.value.map { if (it.id == id) updated else it }
                persistLocked(next)
                updated
            }
        }

    /** Remove apenas a entrada da biblioteca; o arquivo de vídeo é apagado por quem chama. */
    suspend fun remove(id: String): Boolean = withContext(Dispatchers.IO) {
        mutex.withLock {
            ensureLoadedLocked()
            val current = _videos.value
            if (current.none { it.id == id }) return@withLock false
            val next = current.filterNot { it.id == id }
            persistLocked(next)
            true
        }
    }

    private fun ensureLoadedLocked() {
        if (loaded) return
        val fromDisk = readLocked()
        val existing = fromDisk.filter { File(moviesDir, it.fileName).isFile }
        val sorted = existing.sortedByDescending { it.createdAtMs }
        // Grava de volta se a reconciliação removeu entradas órfãs ou reordenou.
        if (sorted != fromDisk || !libraryFile.exists()) {
            try {
                writeAtomicallyLocked(LibraryFile(schemaVersion = SCHEMA_VERSION, videos = sorted))
            } catch (_: Throwable) {
                // Sem espaço/permissão: segue com a lista em memória; próxima escrita tenta de novo.
            }
        }
        _videos.value = sorted
        loaded = true
    }

    private fun persistLocked(entries: List<VideoEntry>) {
        writeAtomicallyLocked(LibraryFile(schemaVersion = SCHEMA_VERSION, videos = entries))
        _videos.value = entries
    }

    private fun readLocked(): List<VideoEntry> {
        if (!libraryFile.isFile) return emptyList()
        return try {
            val text = libraryFile.readText(Charsets.UTF_8)
            if (text.isBlank()) return emptyList()
            val parsed = json.decodeFromString(LibraryFile.serializer(), text)
            if (parsed.schemaVersion > SCHEMA_VERSION) {
                // Versão futura: não quebra, tenta ler o que entende.
                parsed.videos
            } else {
                parsed.videos
            }
        } catch (t: Throwable) {
            // JSON corrompido: não crashar; começa vazio (o arquivo será regravado).
            emptyList()
        }
    }

    private fun writeAtomicallyLocked(file: LibraryFile) {
        val parent = libraryFile.parentFile
        if (parent != null && !parent.exists()) parent.mkdirs()
        val tmp = File(parent, libraryFile.name + ".tmp")
        val bytes = json.encodeToString(LibraryFile.serializer(), file).toByteArray(Charsets.UTF_8)
        FileOutputStream(tmp).use { out ->
            out.write(bytes)
            out.flush()
            out.fd.sync()
        }
        try {
            Files.move(
                tmp.toPath(),
                libraryFile.toPath(),
                StandardCopyOption.REPLACE_EXISTING,
                StandardCopyOption.ATOMIC_MOVE,
            )
        } catch (_: Exception) {
            Files.move(
                tmp.toPath(),
                libraryFile.toPath(),
                StandardCopyOption.REPLACE_EXISTING,
            )
        }
    }

    companion object {
        const val SCHEMA_VERSION = 1
        const val FILE_NAME = "library.json"

        fun default(dataDir: File, moviesDir: File): LibraryRepository {
            val dir = File(dataDir, "data")
            return LibraryRepository(File(dir, FILE_NAME), moviesDir)
        }
    }
}
