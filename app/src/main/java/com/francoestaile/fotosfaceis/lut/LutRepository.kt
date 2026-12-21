package com.francoestaile.fotosfaceis.lut

import android.content.Context
import com.francoestaile.fotosfaceis.data.LutInfo
import com.francoestaile.fotosfaceis.data.LutOrigin
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File
import java.io.InputStream

@Serializable
private data class BuiltinLutManifest(
    val schemaVersion: Int = 1,
    val luts: Map<String, String> = emptyMap(),
)

/**
 * Repositório de LUTs:
 * - Embutidas: todo `.cube` em `assets/luts/`, com nomes amigáveis de `luts.json`.
 *   Pasta ausente/vazia → lista vazia (o app funciona só com os 7 presets).
 * - Importadas: [UserLutStore] em `filesDir/luts/`.
 */
class LutRepository(context: Context) {

    private val appContext = context.applicationContext
    private val userStore = UserLutStore(File(appContext.filesDir, "luts"))
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    val userLutsState: StateFlow<List<LutInfo>> = userStore.luts

    suspend fun userLuts(): List<LutInfo> = userStore.list()

    suspend fun allLuts(): List<LutInfo> = builtinLuts() + userLuts()

    suspend fun hasSha256(sha256: String): Boolean = userStore.hasSha256(sha256)

    /** Lista as LUTs embutidas presentes em `assets/luts/` (nunca lança). */
    suspend fun builtinLuts(): List<LutInfo> = withContext(Dispatchers.IO) {
        try {
            val assets = appContext.assets
            val manifest = readManifest()
            val files = assets.list(ASSET_DIR)?.filter {
                it.endsWith(".cube", ignoreCase = true)
            } ?: emptyList()
            files.map { fileName ->
                val displayName = manifest[fileName]?.takeIf { it.isNotBlank() }
                    ?: LutNames.deriveDisplayName(fileName)
                LutInfo(
                    id = "builtin:$fileName",
                    displayName = displayName,
                    size = 0,
                    origin = LutOrigin.BUILTIN,
                    fileName = fileName,
                )
            }.sortedBy { it.displayName.lowercase() }
        } catch (_: Throwable) {
            emptyList()
        }
    }

    /**
     * Carrega e valida a LUT indicada ("builtin:<arquivo>" ou "user:<uuid>").
     * Retorna null se não encontrada / id inválido.
     */
    suspend fun loadLut(lutId: String?): CubeParseResult? = withContext(Dispatchers.IO) {
        if (lutId.isNullOrBlank()) return@withContext null
        try {
            when {
                lutId.startsWith("builtin:") -> {
                    val fileName = lutId.removePrefix("builtin:")
                    if (fileName.isEmpty() || fileName.contains("..") || fileName.contains('/') || fileName.contains('\\')) {
                        return@withContext null
                    }
                    appContext.assets.open("$ASSET_DIR/$fileName").use { input ->
                        CubeParser.parse(input)
                    }
                }
                lutId.startsWith("user:") -> userStore.loadLut(lutId)
                else -> null
            }
        } catch (_: Throwable) {
            null
        }
    }

    suspend fun importLut(
        displayName: String,
        originalFileName: String?,
        input: InputStream,
    ): LutImportResult = userStore.import(displayName, originalFileName, input)

    suspend fun renameUserLut(id: String, newName: String): Boolean = userStore.rename(id, newName)

    suspend fun deleteUserLut(id: String): Boolean = userStore.delete(id)

    private fun readManifest(): Map<String, String> {
        return try {
            appContext.assets.open("$ASSET_DIR/luts.json").use { input ->
                val text = input.readBytes().toString(Charsets.UTF_8)
                json.decodeFromString(BuiltinLutManifest.serializer(), text).luts
            }
        } catch (_: Throwable) {
            emptyMap()
        }
    }

    companion object {
        const val ASSET_DIR = "luts"
    }
}
