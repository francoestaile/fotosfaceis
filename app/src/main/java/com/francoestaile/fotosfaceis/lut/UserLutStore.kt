package com.francoestaile.fotosfaceis.lut

import com.francoestaile.fotosfaceis.data.LutInfo
import com.francoestaile.fotosfaceis.data.LutOrigin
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
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.InputStream
import java.nio.file.Files
import java.security.MessageDigest
import java.nio.file.StandardCopyOption
import java.util.UUID

sealed interface LutImportResult {
    data class Success(val info: LutInfo) : LutImportResult
    data class Failure(val error: CubeError, val detail: String?) : LutImportResult
    data class IoFailure(val detail: String?) : LutImportResult
    data object Duplicate : LutImportResult
}

@Serializable
data class StoredLut(
    val id: String,
    val displayName: String,
    val fileName: String,
    val size: Int,
    val importedAtMs: Long,
    val sha256: String = "",
)

@Serializable
private data class UserLutFile(
    val schemaVersion: Int = 1,
    val luts: List<StoredLut> = emptyList(),
)

/**
 * Armazenamento puro (JVM) das LUTs importadas pelo usuário:
 * arquivos `<uuid>.cube` em [dir] e metadados em `imported.json` (escrita atômica + Mutex).
 */
class UserLutStore(
    private val dir: File,
    private val metaFile: File = File(dir, META_FILE_NAME),
) {
    private val mutex = Mutex()
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        prettyPrint = true
    }
    private val _luts = MutableStateFlow<List<LutInfo>>(emptyList())
    val luts: StateFlow<List<LutInfo>> = _luts.asStateFlow()

    suspend fun list(): List<LutInfo> = withContext(Dispatchers.IO) {
        mutex.withLock {
            refreshLocked()
            _luts.value
        }
    }

    /**
     * Valida e importa um `.cube`. Lê o stream para um arquivo temporário respeitando o
     * limite de 40 MB, valida com [CubeParser] e só então copia para `<uuid>.cube`.
     */
    suspend fun import(
        displayName: String,
        originalFileName: String?,
        input: InputStream,
    ): LutImportResult = withContext(Dispatchers.IO) {
        mutex.withLock {
            refreshLocked()
            if (!dir.exists() && !dir.mkdirs()) {
                return@withLock LutImportResult.IoFailure("não foi possível criar a pasta de LUTs")
            }
            val tmp = File.createTempFile("import_", ".tmp", dir)
            var copied = 0L
            try {
                FileOutputStream(tmp).use { out ->
                    val buf = ByteArray(64 * 1024)
                    var total = 0L
                    while (true) {
                        val n = input.read(buf)
                        if (n <= 0) break
                        total += n
                        if (total > CubeParser.MAX_FILE_BYTES) {
                            tmp.delete()
                            return@withLock LutImportResult.Failure(CubeError.TOO_LARGE, null)
                        }
                        out.write(buf, 0, n)
                    }
                    copied = total
                }
            } catch (t: Throwable) {
                tmp.delete()
                return@withLock LutImportResult.IoFailure(t.message)
            }

            if (copied == 0L) {
                tmp.delete()
                return@withLock LutImportResult.Failure(CubeError.EMPTY_FILE, null)
            }

            val parsed = CubeParser.parse(tmp)
            if (parsed is CubeParseResult.Failure) {
                tmp.delete()
                return@withLock LutImportResult.Failure(parsed.error, parsed.detail)
            }
            val lut = (parsed as CubeParseResult.Success).lut

            val sha256 = sha256(tmp)
            if (readLocked().any { it.sha256.isNotBlank() && it.sha256 == sha256 }) {
                tmp.delete()
                return@withLock LutImportResult.Duplicate
            }

            val uuid = UUID.randomUUID().toString()
            val id = "user:$uuid"
            val target = File(dir, "$uuid.cube")
            try {
                try {
                    Files.move(tmp.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
                } catch (_: Exception) {
                    Files.move(tmp.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING)
                }
            } catch (t: Throwable) {
                tmp.delete()
                target.delete()
                return@withLock LutImportResult.IoFailure(t.message)
            }

            val name = displayName.trim().ifEmpty {
                originalFileName?.let { LutNames.deriveDisplayName(it) } ?: "LUT"
            }
            val stored = StoredLut(
                id = id,
                displayName = name,
                fileName = target.name,
                size = lut.size,
                importedAtMs = System.currentTimeMillis(),
                sha256 = sha256,
            )
            val next = readLocked() + stored
            return@withLock try {
                writeLocked(next)
                publishLocked(next)
                LutImportResult.Success(stored.toInfo())
            } catch (t: Throwable) {
                target.delete()
                LutImportResult.IoFailure(t.message)
            }
        }
    }

    private fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        FileInputStream(file).use { input ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val read = input.read(buffer)
                if (read <= 0) break
                digest.update(buffer, 0, read)
            }
        }
        return digest.digest().joinToString("", transform = { byte -> "%02x".format(byte.toInt() and 0xff) })
    }

    suspend fun hasSha256(sha256: String): Boolean = withContext(Dispatchers.IO) {
        mutex.withLock {
            refreshLocked()
            readLocked().any { it.sha256.isNotBlank() && it.sha256 == sha256 }
        }
    }

    suspend fun rename(id: String, newName: String): Boolean = withContext(Dispatchers.IO) {
        mutex.withLock {
            refreshLocked()
            val name = newName.trim()
            if (name.isEmpty()) return@withLock false
            val stored = readLocked()
            if (stored.none { it.id == id }) return@withLock false
            val next = stored.map { if (it.id == id) it.copy(displayName = name) else it }
            try {
                writeLocked(next)
                publishLocked(next)
                true
            } catch (_: Throwable) {
                false
            }
        }
    }

    suspend fun delete(id: String): Boolean = withContext(Dispatchers.IO) {
        mutex.withLock {
            refreshLocked()
            val stored = readLocked()
            val targetEntry = stored.firstOrNull { it.id == id } ?: return@withLock false
            val next = stored.filterNot { it.id == id }
            try {
                writeLocked(next)
            } catch (_: Throwable) {
                return@withLock false
            }
            File(dir, targetEntry.fileName).delete()
            publishLocked(next)
            true
        }
    }

    /** Carrega e valida a LUT do usuário; null se o id não existir. */
    suspend fun loadLut(id: String): CubeParseResult? = withContext(Dispatchers.IO) {
        mutex.withLock {
            refreshLocked()
            val entry = readLocked().firstOrNull { it.id == id } ?: return@withLock null
            val file = File(dir, entry.fileName)
            if (!file.isFile) return@withLock null
            CubeParser.parse(file)
        }
    }

    private fun refreshLocked() {
        val stored = readLocked()
        // Remove entradas cujo arquivo sumiu do disco (reconciliação).
        val existing = stored.filter { File(dir, it.fileName).isFile }
        if (existing.size != stored.size) {
            try {
                writeLocked(existing)
            } catch (_: Throwable) {
                // Mantém a lista em memória mesmo se não der para regravar o metadado agora.
            }
        }
        publishLocked(existing)
    }

    private fun publishLocked(stored: List<StoredLut>) {
        _luts.value = stored.sortedByDescending { it.importedAtMs }.map { it.toInfo() }
    }

    private fun readLocked(): List<StoredLut> {
        if (!metaFile.isFile) return emptyList()
        return try {
            val text = metaFile.readText(Charsets.UTF_8)
            if (text.isBlank()) emptyList()
            else json.decodeFromString(UserLutFile.serializer(), text).luts
        } catch (_: Throwable) {
            emptyList()
        }
    }

    private fun writeLocked(luts: List<StoredLut>) {
        if (!dir.exists()) dir.mkdirs()
        val tmp = File(dir, metaFile.name + ".tmp")
        val bytes = json.encodeToString(UserLutFile.serializer(), UserLutFile(1, luts)).toByteArray(Charsets.UTF_8)
        FileOutputStream(tmp).use { out ->
            out.write(bytes)
            out.flush()
            out.fd.sync()
        }
        try {
            Files.move(tmp.toPath(), metaFile.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
        } catch (_: Exception) {
            Files.move(tmp.toPath(), metaFile.toPath(), StandardCopyOption.REPLACE_EXISTING)
        }
    }

    private fun StoredLut.toInfo() = LutInfo(
        id = id,
        displayName = displayName,
        size = size,
        origin = LutOrigin.USER,
        fileName = fileName,
    )

    companion object {
        const val META_FILE_NAME = "imported.json"
    }
}

internal fun File.openCubeInput(): InputStream = FileInputStream(this)
