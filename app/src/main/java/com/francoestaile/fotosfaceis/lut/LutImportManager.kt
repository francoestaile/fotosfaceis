package com.francoestaile.fotosfaceis.lut

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import com.francoestaile.fotosfaceis.FotosFaceisApp
import com.francoestaile.fotosfaceis.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

/** Resultado agregado da importação SAF de LUTs .cube. */
data class LutImportSummary(
    val imported: List<String> = emptyList(),
    val skipped: List<String> = emptyList(),
    val cancelled: Boolean = false,
)

object LutImportManager {

    suspend fun importUris(context: Context, uris: List<Uri>, displayNames: Map<Uri, String>? = null): LutImportSummary =
        withContext(Dispatchers.IO) {
            val app = context.applicationContext as FotosFaceisApp
            val repo = app.container.lutRepository
            val imported = mutableListOf<String>()
            val skipped = mutableListOf<String>()
            for (uri in uris) {
                ensureActive()
                val sourceName = queryName(context, uri)
                    ?: displayNames?.get(uri)
                    ?: uri.lastPathSegment
                    ?: "filtro.cube"

                val result = runCatching {
                    context.contentResolver.openInputStream(uri)?.use { input ->
                        val requestedName = LutNames.deriveDisplayName(sourceName)
                        val candidateName = displayNames?.get(uri)?.takeIf { it.isNotBlank() } ?: requestedName
                        repo.importLut(candidateName, sourceName, input)
                    } ?: LutImportResult.IoFailure("não foi possível abrir o arquivo")
                }.getOrElse { LutImportResult.IoFailure(it.message) }

                when (result) {
                    is LutImportResult.Success -> imported += result.info.displayName
                    is LutImportResult.Failure -> {
                        val text = cubeErrorText(context, result.error, result.detail)
                        skipped += "$sourceName: $text"
                    }
                    is LutImportResult.IoFailure -> skipped += "$sourceName: ${context.getString(R.string.lut_import_io_error)}"
                    LutImportResult.Duplicate -> skipped += "$sourceName: ${context.getString(R.string.lut_duplicate)}"
                }
            }
            LutImportSummary(imported = imported, skipped = skipped)
        }

    private fun queryName(context: Context, uri: Uri): String? = runCatching {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
            val index = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
            if (index >= 0 && cursor.moveToFirst()) cursor.getString(index) else null
        }
    }.getOrNull()

    fun cubeErrorText(context: Context, error: CubeError, detail: String?): String {
        val base = when (error) {
            CubeError.LUT_1D_NOT_SUPPORTED -> context.getString(R.string.cube_error_lut_1d)
            CubeError.MISSING_SIZE -> context.getString(R.string.cube_error_missing_size)
            CubeError.UNSUPPORTED_SIZE -> context.getString(R.string.cube_error_unsupported_size)
            CubeError.BAD_DATA_LINE -> context.getString(R.string.cube_error_bad_data_line)
            CubeError.WRONG_ENTRY_COUNT -> context.getString(R.string.cube_error_wrong_entry_count)
            CubeError.TOO_LARGE -> context.getString(R.string.cube_error_too_large)
            CubeError.EMPTY_FILE -> context.getString(R.string.cube_error_empty_file)
            CubeError.BAD_DOMAIN -> context.getString(R.string.cube_error_bad_domain)
            CubeError.UNKNOWN -> context.getString(R.string.cube_error_unknown)
        }
        return if (detail.isNullOrBlank()) base else "$base ${detail.trim()}"
    }
}
