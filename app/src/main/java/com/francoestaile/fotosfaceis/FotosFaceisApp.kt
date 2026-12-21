package com.francoestaile.fotosfaceis

import android.app.Application
import android.content.Context
import android.os.Environment
import com.francoestaile.fotosfaceis.camera.CameraBindController
import com.francoestaile.fotosfaceis.camera.CameraUiState
import com.francoestaile.fotosfaceis.burst.BurstRepository
import com.francoestaile.fotosfaceis.data.LibraryRepository
import com.francoestaile.fotosfaceis.data.SettingsRepository
import com.francoestaile.fotosfaceis.data.VideoEntry
import com.francoestaile.fotosfaceis.frames.FrameCache
import com.francoestaile.fotosfaceis.frames.FrameExtractor
import com.francoestaile.fotosfaceis.lut.LutRepository
import com.francoestaile.fotosfaceis.video.VideoLibrary
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.io.File

/**
 * Dependências de longa duração do app, criadas uma vez em [FotosFaceisApp].
 * - [moviesDir]: `getExternalFilesDir(Environment.DIRECTORY_MOVIES)` (pasta privada, fora da galeria).
 * - [thumbsDir]: `filesDir/thumbs` (miniaturas de capa).
 * - Repositórios: biblioteca (JSON atômico), ajustes (DataStore) e LUTs (assets + importadas).
 */
class AppContainer(context: Context) {

    private val app: Context = context.applicationContext

    val moviesDir: File = (
        app.getExternalFilesDir(Environment.DIRECTORY_MOVIES)
            ?: File(app.filesDir, "movies")
        ).also { runCatching { it.mkdirs() } }

    val thumbsDir: File = File(app.filesDir, VideoLibrary.THUMBS_DIR).also { runCatching { it.mkdirs() } }

    val libraryRepository: LibraryRepository = LibraryRepository.default(app.filesDir, moviesDir)
    val settingsRepository: SettingsRepository = SettingsRepository(app)
    val lutRepository: LutRepository = LutRepository(app)
    val burstRepository: BurstRepository = BurstRepository(File(app.filesDir, "bursts"))
    val cameraUiState: CameraUiState = CameraUiState()
    val cameraBindController: CameraBindController = CameraBindController()

    /** Cache de miniaturas da triagem (disco em `cacheDir/frames` + LRU em memória). */
    val frameCache: FrameCache by lazy { FrameCache(app.cacheDir) }

    /** Extração/nitidez de quadros para a triagem (MediaExtractor + MediaCodec). */
    val frameExtractor: FrameExtractor by lazy { FrameExtractor(frameCache) }

    /** Escopo de trabalho em background que vive enquanto o processo vive. */
    val appScope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    init {
        // Reconciliação e catálogo de LUTs ao abrir o app (fora da main thread).
        appScope.launch { runCatching { libraryRepository.reconcile() } }
        appScope.launch { runCatching { lutRepository.builtinLuts() } }
    }

    fun thumbFor(entry: VideoEntry): File = VideoLibrary.thumbFile(thumbsDir, entry.id)

    fun videoFileFor(entry: VideoEntry): File = libraryRepository.fileFor(entry)

    /**
     * Apaga o vídeo bruto: remove a entrada da biblioteca, o arquivo de vídeo e a miniatura.
     * Nunca lança; devolve true se a entrada existia.
     */
    suspend fun deleteVideoAndFiles(entry: VideoEntry): Boolean {
        val removed = runCatching { libraryRepository.remove(entry.id) }.getOrDefault(false)
        runCatching { videoFileFor(entry).delete() }
        runCatching { thumbFor(entry).delete() }
        return removed
    }
}

class FotosFaceisApp : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
    }
}
