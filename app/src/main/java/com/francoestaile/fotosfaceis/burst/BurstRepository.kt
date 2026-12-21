package com.francoestaile.fotosfaceis.burst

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
private data class BurstFile(val schemaVersion: Int = 1, val sessions: List<BurstSession> = emptyList())

class BurstRepository(private val root: File) {
    private val mutex = Mutex()
    private val meta = File(root, "sessions.json")
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true; prettyPrint = true }
    private val _sessions = MutableStateFlow<List<BurstSession>>(emptyList())
    val sessions: StateFlow<List<BurstSession>> = _sessions.asStateFlow()

    suspend fun load(): List<BurstSession> = withContext(Dispatchers.IO) {
        mutex.withLock {
            val result = reconcileLocked()
            publish(result)
            result
        }
    }

    suspend fun add(session: BurstSession): Boolean = withContext(Dispatchers.IO) {
        mutex.withLock {
            val current = reconcileLocked().filterNot { it.id == session.id }
            writeLocked(current + session)
            publish(current + session)
            true
        }
    }

    suspend fun update(id: String, transform: (BurstSession) -> BurstSession): Boolean = withContext(Dispatchers.IO) {
        mutex.withLock {
            val current = reconcileLocked()
            val updated = current.map { if (it.id == id) transform(it) else it }
            writeLocked(updated)
            publish(updated)
            true
        }
    }

    suspend fun remove(id: String): Boolean = withContext(Dispatchers.IO) {
        mutex.withLock {
            val current = reconcileLocked()
            val next = current.filterNot { it.id == id }
            writeLocked(next)
            publish(next)
            true
        }
    }

    fun photosDir(sessionId: String): File = File(root, "$sessionId/photos")

    private fun reconcileLocked(): List<BurstSession> {
        val stored = readLocked()
        val existing = stored.map { session ->
            val dir = photosDir(session.id)
            val photos = session.photos.filter { File(dir, it.fileName).isFile }
            session.copy(photos = photos)
        }.filter { it.photos.isNotEmpty() }
        runCatching { writeLocked(existing) }
        return existing
    }

    private fun readLocked(): List<BurstSession> {
        if (!root.exists()) root.mkdirs()
        if (!meta.isFile) return emptyList()
        return try {
            json.decodeFromString(BurstFile.serializer(), meta.readText(Charsets.UTF_8)).sessions
        } catch (_: Throwable) { emptyList() }
    }

    private fun writeLocked(sessions: List<BurstSession>) {
        if (!root.exists()) root.mkdirs()
        val tmp = File(root, meta.name + ".tmp")
        FileOutputStream(tmp).use { out ->
            out.write(json.encodeToString(BurstFile.serializer(), BurstFile(1, sessions)).toByteArray(Charsets.UTF_8))
            out.flush(); out.fd.sync()
        }
        try { Files.move(tmp.toPath(), meta.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE) }
        catch (_: Throwable) { Files.move(tmp.toPath(), meta.toPath(), StandardCopyOption.REPLACE_EXISTING) }
    }

    private fun publish(sessions: List<BurstSession>) {
        _sessions.value = sessions.sortedByDescending { it.createdAtMs }
    }
}
