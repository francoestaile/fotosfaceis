package com.francoestaile.fotosfaceis.media

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import android.net.Uri
import android.os.Environment
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.ImageCapture.OutputFileOptions
import com.francoestaile.fotosfaceis.camera.PhotoCaptureLogic
import com.francoestaile.fotosfaceis.filter.FilterQuality
import com.francoestaile.fotosfaceis.filter.FilterRecipe
import com.francoestaile.fotosfaceis.filter.OffscreenFilter
import com.francoestaile.fotosfaceis.lut.LutAtlas
import com.francoestaile.fotosfaceis.lut.LutRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

sealed interface PhotoCaptureResult {
    data class Saved(val uri: Uri?, val name: String, val withoutFilter: Boolean) : PhotoCaptureResult
    data class Failed(val message: String) : PhotoCaptureResult
}

class PhotoCaptureProcessor(
    private val context: Context,
    private val lutRepository: LutRepository,
) {
    suspend fun process(
        source: File,
        recipe: FilterRecipe,
        frontCamera: Boolean,
        mirrorSelfie: Boolean,
        aspectWidth: Int,
        aspectHeight: Int,
        saveOriginal: Boolean,
        timestampMs: Long,
    ): PhotoCaptureResult = withContext(Dispatchers.Default) {
        var original: Bitmap? = null
        var filtered: Bitmap? = null
        var jpegFile: File? = null
        try {
            val exif = runCatching { ExifInterface(source.absolutePath) }.getOrNull()
            val rotation = exif?.getAttributeInt(
                ExifInterface.TAG_ORIENTATION,
                ExifInterface.ORIENTATION_NORMAL,
            )?.let { orientation ->
                when (orientation) {
                    ExifInterface.ORIENTATION_ROTATE_90 -> 90
                    ExifInterface.ORIENTATION_ROTATE_180 -> 180
                    ExifInterface.ORIENTATION_ROTATE_270 -> 270
                    else -> 0
                }
            } ?: 0
            val decoded = BitmapFactory.decodeFile(source.absolutePath)
                ?: return@withContext PhotoCaptureResult.Failed("Não foi possível decodificar a foto.")
            original = decoded

            val matrix = Matrix()
            matrix.postRotate(PhotoCaptureLogic.normalizedRotation(rotation).toFloat())
            if (frontCamera && mirrorSelfie) {
                matrix.postScale(-1f, 1f, decoded.width / 2f, decoded.height / 2f)
            }

            val oriented = if (!matrix.isIdentity) {
                Bitmap.createBitmap(decoded, 0, 0, decoded.width, decoded.height, matrix, true)
            } else decoded

            val crop = PhotoCaptureLogic.cropForAspect(oriented.width, oriented.height, aspectWidth, aspectHeight)
            val cropped = Bitmap.createBitmap(oriented, crop.left, crop.top, crop.width, crop.height)

            var atlas: LutAtlas? = null
            if (!recipe.lutId.isNullOrBlank()) {
                val parsed = runCatching { lutRepository.loadLut(recipe.lutId) }.getOrNull()
                if (parsed is com.francoestaile.fotosfaceis.lut.CubeParseResult.Success) {
                    atlas = runCatching { LutAtlas.build(parsed.lut) }.getOrNull()
                }
            }

            val offscreen = OffscreenFilter("PhotoCapture")
            filtered = offscreen.render(cropped, recipe, FilterQuality.PHOTO, recipe.lutId, atlas)
            offscreen.release()

            val finalBitmap = filtered ?: cropped
            val name = PhotoCaptureLogic.photoFileName(timestampMs)
            val result = MediaStoreSaver.saveImage(context, finalBitmap, name, 95)

            if (saveOriginal) {
                runCatching {
                    val originalName = name.removeSuffix(".jpg") + "_original.jpg"
                    MediaStoreSaver.saveImage(context, cropped, originalName, 95)
                }
            }

            when (result) {
                is MediaStoreSaver.SaveResult.Saved ->
                    PhotoCaptureResult.Saved(result.uri, name, filtered == null)
                is MediaStoreSaver.SaveResult.Failed ->
                    PhotoCaptureResult.Failed(result.message)
            }
        } catch (_: OutOfMemoryError) {
            PhotoCaptureResult.Failed("Memória insuficiente para aplicar o filtro.")
        } catch (t: Throwable) {
            PhotoCaptureResult.Failed(t.message ?: "Não foi possível processar a foto.")
        } finally {
            runCatching { filtered?.recycle() }
            runCatching { original?.recycle() }
            runCatching { jpegFile?.delete() }
            runCatching { source.delete() }
        }
    }
}
