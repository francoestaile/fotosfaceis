package com.francoestaile.fotosfaceis.media

import android.Manifest
import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.util.Log
import androidx.core.content.ContextCompat
import java.io.File
import java.io.FileOutputStream

/**
 * Gravação na galeria pública do aparelho:
 * - fotos → `Pictures/Fotos Fáceis`
 * - vídeos → `Movies/Fotos Fáceis`
 *
 * API 29+: MediaStore com `IS_PENDING` (revertido — item apagado — em caso de falha).
 * API 26–28: arquivo direto na pasta pública + `MediaScannerConnection.scanFile`
 * (exige a permissão legada WRITE_EXTERNAL_STORAGE, verificada em [hasWritePermission]).
 */
object MediaStoreSaver {

    const val ALBUM_NAME = "Fotos Fáceis"
    private const val TAG = "MediaStoreSaver"

    sealed interface SaveResult {
        data class Saved(val displayName: String, val location: String, val uri: Uri? = null) : SaveResult
        data class Failed(val message: String) : SaveResult
    }

    /** True se o app pode escrever na galeria pública nesta versão do Android. */
    fun hasWritePermission(context: Context): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) return true
        return ContextCompat.checkSelfPermission(context, Manifest.permission.WRITE_EXTERNAL_STORAGE) ==
            PackageManager.PERMISSION_GRANTED
    }

    /** Salva um bitmap como JPEG na pasta `Pictures/Fotos Fáceis`. Nunca lança. */
    fun saveImage(
        context: Context,
        bitmap: Bitmap,
        displayName: String,
        quality: Int = 95,
    ): SaveResult {
        val app = context.applicationContext
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            return saveImageScoped(app, bitmap, displayName, quality)
        }
        return saveImageLegacy(app, bitmap, displayName, quality)
    }

    private fun saveImageScoped(app: Context, bitmap: Bitmap, displayName: String, quality: Int): SaveResult {
        val resolver = app.contentResolver
        val collection = MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, displayName)
            put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
            put(MediaStore.Images.Media.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/$ALBUM_NAME")
            put(MediaStore.Images.Media.IS_PENDING, 1)
        }
        var uri: Uri? = null
        return try {
            uri = resolver.insert(collection, values) ?: return SaveResult.Failed(MSG_SAVE_FAILED)
            val ok = resolver.openOutputStream(uri)?.use { out ->
                bitmap.compress(Bitmap.CompressFormat.JPEG, quality, out)
            } ?: false
            if (!ok) {
                runCatching { resolver.delete(uri, null, null) }
                return SaveResult.Failed(MSG_SAVE_FAILED)
            }
            val done = ContentValues().apply { put(MediaStore.Images.Media.IS_PENDING, 0) }
            resolver.update(uri, done, null, null)
            SaveResult.Saved(displayName, "${Environment.DIRECTORY_PICTURES}/$ALBUM_NAME", uri)
        } catch (t: Throwable) {
            Log.w(TAG, "falha ao salvar foto: ${t.message}")
            runCatching { uri?.let { resolver.delete(it, null, null) } }
            SaveResult.Failed(if (t is SecurityException) MSG_NO_PERMISSION else MSG_SAVE_FAILED)
        }
    }

    @Suppress("DEPRECATION")
    private fun saveImageLegacy(app: Context, bitmap: Bitmap, displayName: String, quality: Int): SaveResult {
        if (!hasWritePermission(app)) return SaveResult.Failed(MSG_NO_PERMISSION)
        var file: File? = null
        return try {
            val dir = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES), ALBUM_NAME)
            if (!dir.exists() && !dir.mkdirs()) return SaveResult.Failed(MSG_SAVE_FAILED)
            file = File(dir, displayName)
            val ok = FileOutputStream(file).use { out -> bitmap.compress(Bitmap.CompressFormat.JPEG, quality, out) }
            if (!ok) {
                runCatching { file.delete() }
                return SaveResult.Failed(MSG_SAVE_FAILED)
            }
            runCatching {
                MediaScannerConnection.scanFile(app, arrayOf(file.absolutePath), arrayOf("image/jpeg"), null)
            }
            SaveResult.Saved(displayName, "${Environment.DIRECTORY_PICTURES}/$ALBUM_NAME", Uri.fromFile(file))
        } catch (t: Throwable) {
            Log.w(TAG, "falha ao salvar foto (legado): ${t.message}")
            runCatching { file?.delete() }
            SaveResult.Failed(if (t is SecurityException) MSG_NO_PERMISSION else MSG_SAVE_FAILED)
        }
    }

    /** Copia [source] (MP4) para `Movies/Fotos Fáceis`. Nunca lança. */
    fun saveVideo(context: Context, source: File, displayName: String): SaveResult {
        val app = context.applicationContext
        if (!source.isFile) return SaveResult.Failed(MSG_SAVE_FAILED)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            return saveVideoScoped(app, source, displayName)
        }
        return saveVideoLegacy(app, source, displayName)
    }

    private fun saveVideoScoped(app: Context, source: File, displayName: String): SaveResult {
        val resolver = app.contentResolver
        val collection = MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        val values = ContentValues().apply {
            put(MediaStore.Video.Media.DISPLAY_NAME, displayName)
            put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
            put(MediaStore.Video.Media.RELATIVE_PATH, "${Environment.DIRECTORY_MOVIES}/$ALBUM_NAME")
            put(MediaStore.Video.Media.IS_PENDING, 1)
        }
        var uri: Uri? = null
        return try {
            uri = resolver.insert(collection, values) ?: return SaveResult.Failed(MSG_SAVE_VIDEO_FAILED)
            val copied = resolver.openOutputStream(uri)?.use { out ->
                source.inputStream().use { input -> input.copyTo(out, COPY_BUFFER) }
                out.flush()
                true
            } ?: false
            if (!copied) {
                runCatching { resolver.delete(uri, null, null) }
                return SaveResult.Failed(MSG_SAVE_VIDEO_FAILED)
            }
            val done = ContentValues().apply { put(MediaStore.Video.Media.IS_PENDING, 0) }
            resolver.update(uri, done, null, null)
            SaveResult.Saved(displayName, "${Environment.DIRECTORY_MOVIES}/$ALBUM_NAME")
        } catch (t: Throwable) {
            Log.w(TAG, "falha ao salvar vídeo: ${t.message}")
            runCatching { uri?.let { resolver.delete(it, null, null) } }
            SaveResult.Failed(if (t is SecurityException) MSG_NO_PERMISSION else MSG_SAVE_VIDEO_FAILED)
        }
    }

    @Suppress("DEPRECATION")
    private fun saveVideoLegacy(app: Context, source: File, displayName: String): SaveResult {
        if (!hasWritePermission(app)) return SaveResult.Failed(MSG_NO_PERMISSION)
        var file: File? = null
        return try {
            val dir = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MOVIES), ALBUM_NAME)
            if (!dir.exists() && !dir.mkdirs()) return SaveResult.Failed(MSG_SAVE_VIDEO_FAILED)
            file = File(dir, displayName)
            source.inputStream().use { input -> FileOutputStream(file).use { out -> input.copyTo(out, COPY_BUFFER) } }
            runCatching {
                MediaScannerConnection.scanFile(app, arrayOf(file.absolutePath), arrayOf("video/mp4"), null)
            }
            SaveResult.Saved(displayName, "${Environment.DIRECTORY_MOVIES}/$ALBUM_NAME")
        } catch (t: Throwable) {
            Log.w(TAG, "falha ao salvar vídeo (legado): ${t.message}")
            runCatching { file?.delete() }
            SaveResult.Failed(if (t is SecurityException) MSG_NO_PERMISSION else MSG_SAVE_VIDEO_FAILED)
        }
    }

    /** Consulta a foto mais recente salva no álbum `Pictures/Fotos Fáceis` via MediaStore. */
    fun queryLatestAppImage(context: Context): Uri? {
        return try {
            val resolver = context.applicationContext.contentResolver
            val collection = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL)
            } else {
                MediaStore.Images.Media.EXTERNAL_CONTENT_URI
            }
            val projection = arrayOf(MediaStore.Images.Media._ID)
            val selection: String
            val selectionArgs: Array<String>
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                selection = "${MediaStore.Images.Media.RELATIVE_PATH} LIKE ?"
                selectionArgs = arrayOf("${Environment.DIRECTORY_PICTURES}/$ALBUM_NAME%")
            } else {
                selection = "${MediaStore.Images.Media.DATA} LIKE ?"
                selectionArgs = arrayOf("%/$ALBUM_NAME/%")
            }
            val sortOrder = "${MediaStore.Images.Media.DATE_ADDED} DESC"
            resolver.query(collection, projection, selection, selectionArgs, sortOrder)?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val idIdx = cursor.getColumnIndex(MediaStore.Images.Media._ID)
                    if (idIdx >= 0) {
                        return ContentUris.withAppendedId(collection, cursor.getLong(idIdx))
                    }
                }
            }
            null
        } catch (_: Throwable) {
            null
        }
    }

    /** Verifica se uma URI de imagem ainda pode ser aberta pelo ContentResolver. */
    fun isImageReadable(context: Context, uri: Uri): Boolean {
        return try {
            context.applicationContext.contentResolver.openInputStream(uri)?.use { true } ?: false
        } catch (_: Throwable) {
            false
        }
    }

    /**
     * Decodifica uma miniatura (ou imagem limitada a [maxSizePx]) respeitando orientação EXIF
     * e usando `inSampleSize` para evitar OOM no Moto G35.
     */
    fun decodeSampledBitmap(context: Context, uri: Uri, maxSizePx: Int = 256): Bitmap? {
        val resolver = context.applicationContext.contentResolver
        return try {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null

            var sampleSize = 1
            while (bounds.outWidth / sampleSize > maxSizePx * 2 || bounds.outHeight / sampleSize > maxSizePx * 2) {
                sampleSize *= 2
            }
            val opts = BitmapFactory.Options().apply { inSampleSize = sampleSize }
            val decoded = resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, opts) }
                ?: return null

            val rotation = resolver.openInputStream(uri)?.use { stream ->
                runCatching {
                    when (ExifInterface(stream).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)) {
                        ExifInterface.ORIENTATION_ROTATE_90 -> 90f
                        ExifInterface.ORIENTATION_ROTATE_180 -> 180f
                        ExifInterface.ORIENTATION_ROTATE_270 -> 270f
                        else -> 0f
                    }
                }.getOrDefault(0f)
            } ?: 0f

            val longest = maxOf(decoded.width, decoded.height)
            val scale = if (longest > maxSizePx && maxSizePx > 0) maxSizePx.toFloat() / longest.toFloat() else 1f
            if (rotation == 0f && scale >= 0.999f) return decoded

            val matrix = Matrix()
            if (scale < 0.999f) matrix.postScale(scale, scale)
            if (rotation != 0f) matrix.postRotate(rotation)
            val transformed = Bitmap.createBitmap(decoded, 0, 0, decoded.width, decoded.height, matrix, true)
            if (transformed !== decoded) runCatching { decoded.recycle() }
            transformed
        } catch (_: OutOfMemoryError) {
            null
        } catch (_: Throwable) {
            null
        }
    }

    private const val COPY_BUFFER = 64 * 1024
    const val MSG_SAVE_FAILED = "Não foi possível salvar a foto na galeria."
    const val MSG_SAVE_VIDEO_FAILED = "Não foi possível salvar o vídeo na galeria."
    const val MSG_NO_PERMISSION = "Permita o acesso ao armazenamento para salvar na galeria."
}
