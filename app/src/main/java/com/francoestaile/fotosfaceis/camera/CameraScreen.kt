package com.francoestaile.fotosfaceis.camera

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioManager
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.provider.Settings
import android.util.Range
import android.util.Size
import android.view.Surface
import android.view.ViewGroup
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.DynamicRange
import androidx.camera.core.MirrorMode
import androidx.camera.core.Preview
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import android.util.Rational
import androidx.camera.core.UseCaseGroup
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.video.FileOutputOptions
import androidx.camera.video.Quality
import androidx.camera.video.QualitySelector
import androidx.camera.video.Recorder
import androidx.camera.video.Recording
import androidx.camera.video.VideoCapture
import androidx.camera.video.VideoRecordEvent
import androidx.camera.view.PreviewView
import androidx.compose.foundation.background
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.francoestaile.fotosfaceis.FotosFaceisApp
import com.francoestaile.fotosfaceis.R
import com.francoestaile.fotosfaceis.data.AppSettings
import com.francoestaile.fotosfaceis.data.FpsOption
import com.francoestaile.fotosfaceis.data.LutInfo
import com.francoestaile.fotosfaceis.data.MaxDurationOption
import com.francoestaile.fotosfaceis.data.ResolutionOption
import com.francoestaile.fotosfaceis.data.TimerOption
import com.francoestaile.fotosfaceis.data.VideoSource
import com.francoestaile.fotosfaceis.filter.FilterRecipe
import com.francoestaile.fotosfaceis.lut.CubeParseResult
import com.francoestaile.fotosfaceis.lut.LutAtlas
import com.francoestaile.fotosfaceis.ui.settings.durationLabel
import com.francoestaile.fotosfaceis.ui.settings.timerLabel
import com.francoestaile.fotosfaceis.video.VideoLibrary
import com.francoestaile.fotosfaceis.video.VideoPaths
import com.francoestaile.fotosfaceis.media.MediaStoreSaver
import com.francoestaile.fotosfaceis.media.PhotoCaptureProcessor
import com.francoestaile.fotosfaceis.media.PhotoCaptureResult
import android.provider.MediaStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import java.io.File
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

private sealed interface RecState {
    data object Idle : RecState
    data class Countdown(val remaining: Int) : RecState
    data class Recording(val elapsedMs: Long) : RecState
    data object Processing : RecState
}

private data class BindAttempt(
    val useEffect: Boolean,
    val tier: QualityTier,
    val fps: Int,
    val quality: Quality,
    val bitrate: Int,
    val warn4k: Boolean,
    val warn60: Boolean,
    val warnQualityFallback: Boolean,
    val bindFallback: Boolean,
)

/** Feedback opcional do timer: vibração curta + bipe a cada segundo. Nunca lança. */
private class TimerFeedback(private val context: Context) {
    private var vibrator: Vibrator? = null
    private var tone: android.media.ToneGenerator? = null
    private var toneFailed = false

    fun tick(enabled: Boolean) {
        if (!enabled) return
        runCatching {
            val v = vibrator ?: obtainVibrator(context)?.also { vibrator = it }
            if (v != null && v.hasVibrator()) {
                // minSdk 26: VibrationEffect sempre disponível.
                v.vibrate(VibrationEffect.createOneShot(18L, VibrationEffect.DEFAULT_AMPLITUDE))
            }
        }
        runCatching {
            if (tone == null && !toneFailed) {
                tone = runCatching { android.media.ToneGenerator(AudioManager.STREAM_MUSIC, 35) }.getOrNull()
                if (tone == null) toneFailed = true
            }
            tone?.startTone(android.media.ToneGenerator.TONE_PROP_BEEP, 45)
        }
    }

    fun release() {
        runCatching { tone?.release() }
        tone = null
    }

    private fun obtainVibrator(ctx: Context): Vibrator? = runCatching {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val manager = ctx.getSystemService(VibratorManager::class.java)
            manager?.defaultVibrator
        } else {
            @Suppress("DEPRECATION")
            ctx.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
        }
    }.getOrNull()
}

private suspend fun awaitCameraProvider(context: Context): ProcessCameraProvider =
    suspendCancellableCoroutine { cont ->
        val future = ProcessCameraProvider.getInstance(context)
        future.addListener({
            try {
                val provider = future.get()
                if (cont.isActive) cont.resume(provider)
            } catch (t: Throwable) {
                if (cont.isActive) cont.resumeWithException(t)
            }
        }, ContextCompat.getMainExecutor(context))
    }

/** Ordem das qualidades de vídeo do CameraX (menor → maior), sem usar a API restrita getSortedQualities(). */
private fun qualityRank(q: Quality): Int = when (q) {
    Quality.SD -> 0
    Quality.HD -> 1
    Quality.FHD -> 2
    Quality.QHD -> 3
    Quality.UHD -> 4
    else -> -1
}

private fun chooseQuality(tier: QualityTier, supported: List<Quality>): Quality? {
    if (supported.isEmpty()) return null
    val fhdRank = qualityRank(Quality.FHD)
    return when (tier) {
        QualityTier.UHD -> supported.firstOrNull { it == Quality.UHD }
        QualityTier.FHD -> supported.firstOrNull { it == Quality.FHD }
        QualityTier.LOWER -> supported
            .filter { qualityRank(it) < fhdRank }
            .maxByOrNull { qualityRank(it) }
            ?: supported.filter { it != Quality.UHD && it != Quality.FHD }.maxByOrNull { qualityRank(it) }
            ?: supported.minByOrNull { qualityRank(it) }
    }
}

@SuppressLint("LocalContextGetResourceValueCall")
@Composable
fun CameraScreen(
    onFocusedModeChanged: (Boolean) -> Unit = {},
    onPickPhotoToEdit: (() -> Unit)? = null,
) {
    val context = LocalContext.current
    val app = context.applicationContext as FotosFaceisApp
    val container = app.container
    val lifecycleOwner = LocalLifecycleOwner.current
    val mainHandler = remember { Handler(Looper.getMainLooper()) }
    val scope = rememberCoroutineScope()

    val settings by container.settingsRepository.settings.collectAsStateWithLifecycle(initialValue = AppSettings())
    val recipe by container.cameraUiState.recipe.collectAsStateWithLifecycle()
    val luts by produceState<List<LutInfo>>(initialValue = emptyList()) {
        value = runCatching { container.lutRepository.allLuts() }.getOrDefault(emptyList())
    }

    // ---------- Permissões ----------
    var hasCameraPermission by remember {
        mutableStateOf(ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED)
    }
    var hasAudioPermission by remember {
        mutableStateOf(ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED)
    }
    var permissionRequested by remember { mutableStateOf(false) }
    var permanentlyDenied by remember { mutableStateOf(false) }
    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions(),
    ) { result ->
        val wasRequested = permissionRequested
        permissionRequested = true
        hasCameraPermission = ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
        hasAudioPermission = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        if (!hasCameraPermission) {
            val activity = context as? Activity
            val canAskAgain = activity != null &&
                ActivityCompat.shouldShowRequestPermissionRationale(activity, Manifest.permission.CAMERA)
            permanentlyDenied = !canAskAgain && wasRequested
        } else {
            permanentlyDenied = false
        }
    }
    val requestPermissions = {
        runCatching {
            if ((settings.cameraMode == com.francoestaile.fotosfaceis.data.CameraModeOption.PHOTO || settings.cameraMode == com.francoestaile.fotosfaceis.data.CameraModeOption.BURST)) {
                permissionLauncher.launch(arrayOf(Manifest.permission.CAMERA))
            } else {
                permissionLauncher.launch(arrayOf(Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO))
            }
        }
        Unit
    }
    val openAppSettings = {
        runCatching {
            val intent = Intent(
                Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                Uri.fromParts("package", context.packageName, null),
            )
            context.startActivity(intent)
        }
        Unit
    }

    // ---------- Motor de preview com filtro ----------
    val processor = remember { PreviewFilterProcessor() }
    val previewView = remember { mutableStateOf<PreviewView?>(null) }
    var previewReady by remember { mutableStateOf(false) }

    // ---------- Câmera / gravação ----------
    val cameraProviderRef = remember { mutableStateOf<ProcessCameraProvider?>(null) }
    val cameraRef = remember { mutableStateOf<Camera?>(null) }
    val recorderRef = remember { mutableStateOf<Recorder?>(null) }
    val videoCaptureRef = remember { mutableStateOf<VideoCapture<Recorder>?>(null) }
    val imageCaptureRef = remember { mutableStateOf<ImageCapture?>(null) }
    val recordingHolder = remember { mutableStateOf<Recording?>(null) }
    val countdownJob = remember { mutableStateOf<Job?>(null) }
    val timerFeedback = remember { TimerFeedback(context) }

    var requestedFacing by remember { mutableIntStateOf(CameraSelector.LENS_FACING_FRONT) }
    var recipeRestored by remember { mutableStateOf(false) }
    LaunchedEffect(settings.activeLens) {
        requestedFacing = if (settings.activeLens == "back") CameraSelector.LENS_FACING_BACK else CameraSelector.LENS_FACING_FRONT
    }
    LaunchedEffect(settings.recipeJson) {
        if (!recipeRestored) {
            val json = settings.recipeJson
            if (json != null) {
                runCatching {
                    val restored = Json.decodeFromString(com.francoestaile.fotosfaceis.filter.FilterRecipe.serializer(), json)
                    container.cameraUiState.set(restored)
                }
                recipeRestored = true
            }
        }
    }
    var boundFacing by remember { mutableStateOf<Int?>(null) }
    var bindNonce by remember { mutableIntStateOf(0) }
    var effectBroken by remember { mutableStateOf(false) }
    var cameraReady by remember { mutableStateOf(false) }
    var binding by remember { mutableStateOf(false) }
    var cameraError by remember { mutableStateOf<String?>(null) }
    var statusMessage by remember { mutableStateOf<String?>(null) }
    var statusIsError by remember { mutableStateOf(true) }
    var previewSimplified by remember { mutableStateOf(false) }
    var recState by remember { mutableStateOf<RecState>(RecState.Idle) }
    var stopRequested by remember { mutableStateOf(false) }
    var showSheet by remember { mutableStateOf(false) }
    var photoPending by remember { mutableIntStateOf(0) }
    var sequenceRunning by remember { mutableStateOf(false) }
    var sequenceTaken by remember { mutableIntStateOf(0) }
    val sequenceJob = remember { mutableStateOf<Job?>(null) }
    var lastPhotoUri by remember { mutableStateOf<Uri?>(null) }
    var hasFlashUnit by remember { mutableStateOf(false) }
    var showMenuBar by remember { mutableStateOf(false) }
    var photoFlashVisual by remember { mutableStateOf(false) }
    var backSupportsUhd by remember { mutableStateOf<Boolean?>(null) }
    val exposureByFacing = remember { mutableMapOf<Int, Int>() }

    // Exposição
    var exposureSupported by remember { mutableStateOf(false) }
    var exposureMin by remember { mutableIntStateOf(0) }
    var exposureMax by remember { mutableIntStateOf(0) }
    var exposureValue by remember { mutableIntStateOf(0) }
    var exposureStepNumerator by remember { mutableIntStateOf(1) }
    var exposureStepDenominator by remember { mutableIntStateOf(3) }

    val showError: (String) -> Unit = { msg ->
        statusMessage = msg
        statusIsError = true
    }
    val showInfo: (String) -> Unit = { msg ->
        statusMessage = msg
        statusIsError = false
    }

    val cameraBusy = recState !is RecState.Idle
    val isPhotoMode = settings.cameraMode == com.francoestaile.fotosfaceis.data.CameraModeOption.PHOTO ||
        settings.cameraMode == com.francoestaile.fotosfaceis.data.CameraModeOption.BURST
    val shouldHideBottomBar = cameraBusy || sequenceRunning || settings.cameraLocked || (isPhotoMode && !showMenuBar)

    LaunchedEffect(shouldHideBottomBar) {
        onFocusedModeChanged(shouldHideBottomBar)
    }
    LaunchedEffect(cameraBusy, sequenceRunning, settings.cameraLocked) {
        if (cameraBusy || sequenceRunning || settings.cameraLocked) {
            showMenuBar = false
        }
    }
    DisposableEffect(Unit) {
        onDispose { onFocusedModeChanged(false) }
    }

    // Restaura a última foto salva (ou busca a mais recente no álbum do app via MediaStore).
    LaunchedEffect(settings.lastPhotoUri) {
        val resolved = withContext(Dispatchers.IO) {
            val savedUri = settings.lastPhotoUri?.let { runCatching { Uri.parse(it) }.getOrNull() }
            if (savedUri != null && MediaStoreSaver.isImageReadable(context, savedUri)) {
                savedUri
            } else {
                MediaStoreSaver.queryLatestAppImage(context)
            }
        }
        if (resolved != null) {
            lastPhotoUri = resolved
            if (resolved.toString() != settings.lastPhotoUri) {
                scope.launch(Dispatchers.IO) {
                    container.settingsRepository.setLastPhotoUri(resolved.toString())
                }
            }
        } else if (settings.lastPhotoUri != null) {
            lastPhotoUri = null
        }
    }

    // Atualiza o modo de flash imediatamente sem refazer o bind da câmera.
    LaunchedEffect(settings.photoFlash, boundFacing, hasFlashUnit, imageCaptureRef.value) {
        val ic = imageCaptureRef.value ?: return@LaunchedEffect
        ic.flashMode = if (!hasFlashUnit || boundFacing != CameraSelector.LENS_FACING_BACK) {
            ImageCapture.FLASH_MODE_OFF
        } else {
            when (settings.photoFlash) {
                com.francoestaile.fotosfaceis.data.PhotoFlashOption.ON -> ImageCapture.FLASH_MODE_ON
                com.francoestaile.fotosfaceis.data.PhotoFlashOption.AUTO -> ImageCapture.FLASH_MODE_AUTO
                com.francoestaile.fotosfaceis.data.PhotoFlashOption.OFF -> ImageCapture.FLASH_MODE_OFF
            }
        }
    }

    // Receita → processador ao vivo imediatamente; persistência no DataStore com debounce
    // para evitar feedback loop e tremor enquanto o usuário arrasta sliders.
    SideEffect {
        processor.setRecipe(recipe)
        processor.onWarning = { msg -> mainHandler.post { if (msg != null) showError(msg) } }
        processor.onSimplifiedChanged = { value -> mainHandler.post { previewSimplified = value } }
    }
    LaunchedEffect(recipe) {
        recipeRestored = true
        delay(150)
        withContext(Dispatchers.IO) {
            container.settingsRepository.setRecipe(recipe)
        }
    }

    LaunchedEffect(recipe.lutId) {
        val lutId = recipe.lutId
        val atlas = withContext(Dispatchers.Default) {
            if (lutId == null) {
                null
            } else {
                val parsed = runCatching { container.lutRepository.loadLut(lutId) }.getOrNull() as? CubeParseResult.Success
                parsed?.let { runCatching { LutAtlas.build(it.lut) }.getOrNull() }
            }
        }
        if (lutId != null && atlas == null) {
            showError(context.getString(R.string.camera_warn_lut_load_failed))
        }
        processor.setLut(lutId, atlas)
    }

    LaunchedEffect(hasCameraPermission, previewReady, requestedFacing, bindNonce, settings.resolution, settings.fps, settings.quality, settings.mirrorSelfie, settings.cameraMode, settings.photoAspect, effectBroken, cameraProviderRef.value) {
        val pv = previewView.value
        if (!hasCameraPermission || !previewReady || pv == null) return@LaunchedEffect
        binding = true
        container.cameraBindController.add("BIND", "solicitação câmera=${if (requestedFacing == CameraSelector.LENS_FACING_BACK) "traseira" else "frontal"}, nonce=$bindNonce")
        cameraError = null
        cameraReady = false
        if (requestedFacing == CameraSelector.LENS_FACING_BACK) {
            container.cameraBindController.setStage(RearCameraStage.FILTER_1080)
        } else {
            container.cameraBindController.setStage(null)
        }
        try {
            val provider = cameraProviderRef.value ?: runCatching { awaitCameraProvider(context) }.getOrElse { t ->
                cameraError = context.getString(R.string.camera_bind_failed, t.message ?: "erro desconhecido")
                return@LaunchedEffect
            }.also { cameraProviderRef.value = it }

            runCatching { provider.unbindAll() }
            container.cameraBindController.add("UNBIND", "todas as use cases liberadas")
            cameraRef.value = null

            val wantFront = requestedFacing == CameraSelector.LENS_FACING_FRONT
            var facing = requestedFacing
            var selector = CameraSelector.Builder().requireLensFacing(facing).build()
            if (!runCatching { provider.hasCamera(selector) }.getOrDefault(false)) {
                val other = if (wantFront) CameraSelector.LENS_FACING_BACK else CameraSelector.LENS_FACING_FRONT
                val otherSelector = CameraSelector.Builder().requireLensFacing(other).build()
                if (!runCatching { provider.hasCamera(otherSelector) }.getOrDefault(false)) {
                    cameraError = context.getString(R.string.camera_bind_failed, context.getString(R.string.camera_unavailable, "nenhuma câmera"))
                    return@LaunchedEffect
                }
                facing = other
                selector = otherSelector
            }
            val info = runCatching { provider.getCameraInfo(selector) }.getOrNull()
                ?: throw IllegalStateException("informações da câmera indisponíveis")

            val supported = runCatching { QualitySelector.getSupportedQualities(info) }.getOrDefault(emptyList())
            if (facing == CameraSelector.LENS_FACING_FRONT) {
                val backSelector = CameraSelector.Builder().requireLensFacing(CameraSelector.LENS_FACING_BACK).build()
                backSupportsUhd = runCatching {
                    provider.hasCamera(backSelector) && runCatching {
                        QualitySelector.getSupportedQualities(provider.getCameraInfo(backSelector)).contains(Quality.UHD)
                    }.getOrDefault(false)
                }.getOrDefault(false)
            } else {
                backSupportsUhd = supported.contains(Quality.UHD)
            }
            val supportsUhd = supported.contains(Quality.UHD)
            val supportsFhd = supported.contains(Quality.FHD)
            val supportsLower = supported.any { it != Quality.UHD && it != Quality.FHD }
            val resolution = CameraSpec.resolveQuality(
                want4k = settings.resolution == ResolutionOption.UHD_4K,
                supportsUhd = supportsUhd,
                supportsFhd = supportsFhd,
                supportsLower = supportsLower,
            ) ?: run {
                cameraError = context.getString(R.string.camera_bind_failed, context.getString(R.string.camera_unavailable, "qualidade de vídeo não suportada"))
                return@LaunchedEffect
            }
            val supports60 = runCatching { info.supportedFrameRateRanges.any { it.contains(60) } }.getOrDefault(false)
            val fpsRes = CameraSpec.resolveFps(want60 = settings.fps == FpsOption.FPS_60, supports60 = supports60)
            val requestedQuality = chooseQuality(resolution.tier, supported)
                ?: run {
                    cameraError = context.getString(R.string.camera_bind_failed, context.getString(R.string.camera_unavailable, "qualidade de vídeo não suportada"))
                    return@LaunchedEffect
                }

            val attempts = mutableListOf<BindAttempt>()
            val base = BindAttempt(
                useEffect = !effectBroken,
                tier = resolution.tier,
                fps = fpsRes.fps,
                quality = requestedQuality,
                bitrate = CameraSpec.bitrateFor(resolution.tier, fpsRes.fps, settings.quality),
                warn4k = resolution.warn4kUnsupported,
                warn60 = fpsRes.warn60Unsupported,
                warnQualityFallback = resolution.warnQualityFallback,
                bindFallback = false,
            )
            attempts += base
            if (base.tier != QualityTier.FHD || base.fps != 30) {
                val lowerQuality = chooseQuality(QualityTier.FHD, supported) ?: chooseQuality(QualityTier.LOWER, supported)
                if (lowerQuality != null) {
                    val lowerTier = when (lowerQuality) {
                        Quality.UHD -> QualityTier.UHD
                        Quality.FHD -> QualityTier.FHD
                        else -> QualityTier.LOWER
                    }
                    attempts += base.copy(
                        tier = lowerTier,
                        fps = 30,
                        quality = lowerQuality,
                        bitrate = CameraSpec.bitrateFor(lowerTier, 30, settings.quality),
                        warn4k = false,
                        warn60 = false,
                        warnQualityFallback = false,
                        bindFallback = true,
                    )
                }
            }
            if (base.useEffect) {
                val last = attempts.last()
                attempts += last.copy(useEffect = false, bindFallback = true)
            }

            var lastError: Throwable? = null
            var bound = false
            for (attempt in attempts) {
                try {
                    val recorder = Recorder.Builder()
                        .setQualitySelector(buildQualitySelector(attempt.quality, supported))
                        .setTargetVideoEncodingBitRate(attempt.bitrate)
                        .build()
                    val rotation = pv.display?.rotation ?: Surface.ROTATION_0
                    val vcBuilder = VideoCapture.Builder(recorder)
                        .setTargetRotation(rotation)
                        .setDynamicRange(DynamicRange.SDR)
                        .setMirrorMode(
                            if (settings.mirrorSelfie) MirrorMode.MIRROR_MODE_ON_FRONT_ONLY else MirrorMode.MIRROR_MODE_OFF,
                        )
                    if (attempt.fps >= 60) {
                        vcBuilder.setTargetFrameRate(Range(60, 60))
                    }
                    val videoCapture = vcBuilder.build()

                    val imageCapture = ImageCapture.Builder()
                        .setCaptureMode(ImageCapture.CAPTURE_MODE_MAXIMIZE_QUALITY)
                        .setJpegQuality(95)
                        .setTargetRotation(rotation)
                        .build()
                    val aspect = settings.photoAspect
                    imageCapture.setCropAspectRatio(Rational(aspect.width, aspect.height))
                    val supportsFlash = runCatching { provider.getCameraInfo(selector).hasFlashUnit() }.getOrDefault(false)
                    imageCapture.flashMode = if (!supportsFlash || facing != CameraSelector.LENS_FACING_BACK) {
                        ImageCapture.FLASH_MODE_OFF
                    } else {
                        when (settings.photoFlash) {
                            com.francoestaile.fotosfaceis.data.PhotoFlashOption.ON -> ImageCapture.FLASH_MODE_ON
                            com.francoestaile.fotosfaceis.data.PhotoFlashOption.AUTO -> ImageCapture.FLASH_MODE_AUTO
                            com.francoestaile.fotosfaceis.data.PhotoFlashOption.OFF -> ImageCapture.FLASH_MODE_OFF
                        }
                    }

                    val previewBuilder = Preview.Builder()
                        .setTargetRotation(rotation)
                        .setDynamicRange(DynamicRange.SDR)
                        .setMirrorMode(MirrorMode.MIRROR_MODE_ON_FRONT_ONLY)
                    if (facing == CameraSelector.LENS_FACING_BACK && attempt.bindFallback) {
                        previewBuilder.setTargetResolution(Size(1280, 720))
                    }
                    val preview = previewBuilder.build()
                    preview.setSurfaceProvider(pv.surfaceProvider)

                    val camera: Camera = if (attempt.useEffect) {
                        val effect = PreviewFilterEffect(
                            surfaceProcessor = processor,
                            executor = processor.callbackExecutor,
                            errorListener = processor.errorConsumer { t ->
                                mainHandler.post {
                                    if (cameraReady) {
                                        showError(context.getString(R.string.camera_warn_effect_failed))
                                    }
                                    if (t != null) effectBroken = true
                                }
                            },
                        )
                        val groupBuilder = UseCaseGroup.Builder()
                            .addUseCase(preview)
                        if ((settings.cameraMode == com.francoestaile.fotosfaceis.data.CameraModeOption.PHOTO || settings.cameraMode == com.francoestaile.fotosfaceis.data.CameraModeOption.BURST)) {
                            groupBuilder.addUseCase(imageCapture)
                        } else {
                            groupBuilder.addUseCase(videoCapture)
                        }
                        groupBuilder.addEffect(effect)
                        runCatching { pv.viewPort }.getOrNull()?.let { groupBuilder.setViewPort(it) }
                        provider.bindToLifecycle(lifecycleOwner, selector, groupBuilder.build())
                    } else {
                        if ((settings.cameraMode == com.francoestaile.fotosfaceis.data.CameraModeOption.PHOTO || settings.cameraMode == com.francoestaile.fotosfaceis.data.CameraModeOption.BURST)) {
                            provider.bindToLifecycle(lifecycleOwner, selector, preview, imageCapture)
                        } else {
                            provider.bindToLifecycle(lifecycleOwner, selector, preview, videoCapture)
                        }
                    }

                    // Sucesso
                    recorderRef.value = recorder
                    if ((settings.cameraMode == com.francoestaile.fotosfaceis.data.CameraModeOption.PHOTO || settings.cameraMode == com.francoestaile.fotosfaceis.data.CameraModeOption.BURST)) {
                        videoCaptureRef.value = null
                        imageCaptureRef.value = imageCapture
                    } else {
                        videoCaptureRef.value = videoCapture
                        imageCaptureRef.value = null
                    }
                    cameraRef.value = camera
                    boundFacing = facing
                    hasFlashUnit = runCatching { camera.cameraInfo.hasFlashUnit() }.getOrDefault(false)
                    cameraReady = true
                    bound = true
                    processor.resetWatchdog()
                    if (attempt.useEffect) {
                        scope.launch(Dispatchers.Main) {
                            delay(3000)
                            if (cameraReady && !processor.hasFirstFrame) {
                                container.cameraBindController.add("WATCHDOG", "primeiro frame não chegou em 3 s; degrau=NO_EFFECT")
                                container.cameraBindController.setStage(RearCameraStage.NO_EFFECT)
                                effectBroken = true
                                bindNonce++
                            }
                        }
                    }
                    if (facing == CameraSelector.LENS_FACING_BACK) {
                        container.cameraBindController.setStage(if (!attempt.useEffect) RearCameraStage.NO_EFFECT else if (attempt.quality == Quality.HD) RearCameraStage.FILTER_720 else RearCameraStage.FILTER_1080)
                    }
                    container.cameraBindController.add("OK", "bind câmera=${if (facing == CameraSelector.LENS_FACING_BACK) "traseira" else "frontal"}, efeito=${attempt.useEffect}, quality=${attempt.quality}, fps=${attempt.fps}")

                    val exposureState = runCatching { camera.cameraInfo.exposureState }.getOrNull()
                    val range = exposureState?.exposureCompensationRange
                    val expOk = exposureState != null && exposureState.isExposureCompensationSupported &&
                        range != null && range.lower != range.upper
                    exposureSupported = expOk
                    if (expOk && range != null) {
                        exposureMin = range.lower
                        exposureMax = range.upper
                        val step = exposureState.exposureCompensationStep
                        exposureStepNumerator = step.numerator.coerceAtLeast(1)
                        exposureStepDenominator = step.denominator.coerceAtLeast(1)
                        val stored = exposureByFacing[facing]
                            ?: if (facing == CameraSelector.LENS_FACING_BACK) settings.exposureBack else settings.exposureFront
                        exposureValue = ExposureLogic.reappliedIndex(stored, range.lower, range.upper)
                        runCatching { camera.cameraControl.setExposureCompensationIndex(exposureValue) }
                    } else {
                        exposureMin = 0
                        exposureMax = 0
                        exposureValue = 0
                    }

                    val messages = mutableListOf<String>()
                    if (wantFront && facing != CameraSelector.LENS_FACING_FRONT) messages += context.getString(R.string.camera_warn_front_unavailable)
                    if (facing == CameraSelector.LENS_FACING_FRONT && !supported.contains(Quality.UHD) && backSupportsUhd == true) {
                        messages += context.getString(R.string.camera_front_no_4k_back_supports)
                    }
                    if (attempt.warn4k) messages += context.getString(R.string.camera_warn_4k_unsupported)
                    if (attempt.warn60) messages += context.getString(R.string.camera_warn_60fps_unsupported)
                    if (attempt.warnQualityFallback) messages += context.getString(R.string.camera_warn_quality_fallback)
                    if (attempt.bindFallback) messages += context.getString(R.string.camera_warn_bind_fallback)
                    if (!attempt.useEffect && effectBroken) messages += context.getString(R.string.camera_warn_effect_disabled)
                    messages.firstOrNull()?.let { showError(it) }
                    if (messages.size > 1) showError(messages.joinToString(" "))
                    break
                } catch (t: Throwable) {
                    lastError = t
                    container.cameraBindController.addException("bind tentativa traseira=${facing == CameraSelector.LENS_FACING_BACK}", System.currentTimeMillis(), t)
                    if (facing == CameraSelector.LENS_FACING_BACK) {
                        container.cameraBindController.setStage(RearCameraStage.PREVIOUS_CAMERA)
                        container.cameraBindController.add("RETROCEDER", "falha da traseira; retorno à câmera anterior")
                    }
                    runCatching { provider.unbindAll() }
                    cameraRef.value = null
                    recorderRef.value = null
                    videoCaptureRef.value = null
                }
            }
            if (!bound) {
                cameraReady = false
                cameraError = context.getString(R.string.camera_bind_failed, lastError?.message ?: "erro desconhecido")
                if (!wantFront) {
                    requestedFacing = CameraSelector.LENS_FACING_FRONT
                    container.cameraBindController.setStage(RearCameraStage.PREVIOUS_CAMERA)
                    showError(context.getString(R.string.camera_rear_failed_previous))
                    bindNonce++
                }
            } else if (!attempts.last().useEffect && effectBroken) {
                // Mantém o efeito desligado nos próximos binds.
            }
        } catch (t: Throwable) {
            cameraReady = false
            cameraError = context.getString(R.string.camera_bind_failed, t.message ?: "erro desconhecido")
        } finally {
            binding = false
        }
    }

    // ---------- Ciclo de vida: cancela countdown e encerra gravação ao sair/segundo plano ----------
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_STOP -> {
                    countdownJob.value?.cancel()
                    countdownJob.value = null
                    sequenceJob.value?.cancel()
                    sequenceJob.value = null
                    sequenceRunning = false
                    if (recState is RecState.Countdown) recState = RecState.Idle
                    if (recState is RecState.Recording) {
                        stopRequested = true
                        runCatching { recordingHolder.value?.stop() }
                    }
                }
                Lifecycle.Event.ON_RESUME -> {
                    hasCameraPermission = ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
                    hasAudioPermission = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
                }
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            countdownJob.value?.cancel()
            runCatching { recordingHolder.value?.stop() }
            runCatching { cameraProviderRef.value?.unbindAll() }
            timerFeedback.release()
            processor.release()
        }
    }

    // Limpa a mensagem de status depois de alguns segundos.
    LaunchedEffect(statusMessage) {
        if (statusMessage != null) {
            delay(6000)
            statusMessage = null
        }
    }

    // ---------- Ações de gravação ----------
    val handleFinalize: (VideoRecordEvent.Finalize, java.io.File, FilterRecipe, Long?) -> Unit = { event, file, snapshot, _ ->
        recordingHolder.value = null
        stopRequested = false
        val code = event.error
        val ok = code == VideoRecordEvent.Finalize.ERROR_NONE ||
            code == VideoRecordEvent.Finalize.ERROR_DURATION_LIMIT_REACHED
        if (!ok) {
            runCatching { file.delete() }
            recState = RecState.Idle
            showError(
                context.getString(
                    when (code) {
                        VideoRecordEvent.Finalize.ERROR_INSUFFICIENT_STORAGE -> R.string.camera_record_failed_storage
                        VideoRecordEvent.Finalize.ERROR_SOURCE_INACTIVE -> R.string.camera_record_failed_inactive
                        VideoRecordEvent.Finalize.ERROR_NO_VALID_DATA -> R.string.camera_record_failed_empty
                        VideoRecordEvent.Finalize.ERROR_ENCODING_FAILED -> R.string.camera_record_failed_encoding
                        else -> R.string.camera_record_failed_generic
                    },
                ),
            )
        } else if (!file.isFile || file.length() < 512L) {
            runCatching { file.delete() }
            recState = RecState.Idle
            showError(context.getString(R.string.camera_record_invalid_file))
        } else {
            recState = RecState.Processing
            val durationFallback = event.recordingStats.recordedDurationNanos / 1_000_000L
            container.appScope.launch {
                val entry = runCatching {
                    VideoLibrary.createEntry(
                        thumbsDir = container.thumbsDir,
                        videoFile = file,
                        recipe = snapshot,
                        source = VideoSource.RECORDED,
                        durationFallbackMs = durationFallback,
                    )
                }.getOrNull()
                var saved = false
                if (entry != null) {
                    val added = runCatching { container.libraryRepository.add(entry) }
                    saved = added.isSuccess
                    if (!saved) runCatching { container.thumbFor(entry).delete() }
                }
                if (!saved) runCatching { file.delete() }
                withContext(Dispatchers.Main) {
                    recState = RecState.Idle
                    if (saved) showInfo(context.getString(R.string.camera_saved)) else showError(context.getString(R.string.camera_save_failed))
                }
            }
        }
    }

    val startRecording: () -> Unit = startRecording@{
        if (recState !is RecState.Idle) return@startRecording
        val videoCapture = videoCaptureRef.value ?: return@startRecording
        val recorder = recorderRef.value ?: return@startRecording
        if (recordingHolder.value != null) return@startRecording
        runCatching { container.moviesDir.mkdirs() }
        val file = runCatching { VideoPaths.newClipFile(container.moviesDir) }.getOrElse {
            showError(context.getString(R.string.camera_record_start_failed))
            return@startRecording
        }
        val limitMs = settings.maxDuration.seconds?.let { it * 1000L }
        val snapshot = recipe
        try {
            val optionsBuilder = FileOutputOptions.Builder(file)
            if (limitMs != null) optionsBuilder.setDurationLimitMillis(limitMs)
            val pending0 = recorder.prepareRecording(context, optionsBuilder.build())
            val pending = if (hasAudioPermission) {
                runCatching { pending0.withAudioEnabled() }.getOrDefault(pending0)
            } else {
                pending0
            }
            stopRequested = false
            recState = RecState.Recording(0L)
            val recording = pending.start(ContextCompat.getMainExecutor(context)) { event ->
                when (event) {
                    is VideoRecordEvent.Start -> {
                        if (recState is RecState.Recording) recState = RecState.Recording(0L)
                    }
                    is VideoRecordEvent.Status -> {
                        val elapsed = event.recordingStats.recordedDurationNanos / 1_000_000L
                        val current = recState
                        if (current is RecState.Recording && elapsed != current.elapsedMs) {
                            recState = RecState.Recording(elapsed)
                        }
                    }
                    is VideoRecordEvent.Finalize -> handleFinalize(event, file, snapshot, limitMs)
                }
            }
            recordingHolder.value = recording
        } catch (t: Throwable) {
            runCatching { file.delete() }
            recordingHolder.value = null
            recState = RecState.Idle
            showError(context.getString(R.string.camera_record_start_failed))
        }
    }

    val cancelCountdown: () -> Unit = {
        countdownJob.value?.cancel()
        countdownJob.value = null
        if (recState is RecState.Countdown) recState = RecState.Idle
    }

    val takePhoto: () -> Unit = takePhoto@{
        val imageCapture = imageCaptureRef.value ?: return@takePhoto
        if (photoPending >= 3) return@takePhoto
        val cacheDir = File(context.cacheDir, "capture").apply { runCatching { mkdirs() } }
        val timestamp = System.currentTimeMillis()
        val tempFile = File(cacheDir, "capture_${timestamp}_${photoPending}.jpg")
        val snapshot = recipe
        photoPending++
        photoFlashVisual = true
        mainHandler.postDelayed({ photoFlashVisual = false }, 120)
        val options = ImageCapture.OutputFileOptions.Builder(tempFile).build()
        imageCapture.takePicture(options, ContextCompat.getMainExecutor(context), object : ImageCapture.OnImageSavedCallback {
            override fun onImageSaved(outputFileResults: ImageCapture.OutputFileResults) {
                val processor = PhotoCaptureProcessor(context, container.lutRepository)
                container.appScope.launch {
                    val result = processor.process(
                        source = tempFile,
                        recipe = snapshot,
                        frontCamera = requestedFacing == CameraSelector.LENS_FACING_FRONT,
                        mirrorSelfie = settings.mirrorSelfie,
                        aspectWidth = settings.photoAspect.width,
                        aspectHeight = settings.photoAspect.height,
                        saveOriginal = settings.saveOriginalPhoto,
                        timestampMs = timestamp,
                    )
                    withContext(Dispatchers.Main) {
                        photoPending = (photoPending - 1).coerceAtLeast(0)
                        when (result) {
                            is PhotoCaptureResult.Saved -> {
                                lastPhotoUri = result.uri
                                result.uri?.let { uri ->
                                    scope.launch(Dispatchers.IO) {
                                        container.settingsRepository.setLastPhotoUri(uri.toString())
                                    }
                                }
                                showInfo(context.getString(if (result.withoutFilter) R.string.camera_photo_saved_without_filter else R.string.camera_photo_saved))
                            }
                            is PhotoCaptureResult.Failed -> showError(result.message)
                        }
                    }
                }
            }

            override fun onError(exception: ImageCaptureException) {
                photoPending = (photoPending - 1).coerceAtLeast(0)
                runCatching { tempFile.delete() }
                showError(context.getString(R.string.camera_photo_saved_without_filter))
            }
        })
    }

    val stopSequence: () -> Unit = {
        sequenceJob.value?.cancel()
        sequenceJob.value = null
        sequenceRunning = false
    }

    val startSequence: () -> Unit = startSequence@{
        if (sequenceRunning) {
            stopSequence()
            return@startSequence
        }
        val count = settings.sequenceCount
        val intervalMs = settings.burstInterval.ms
        sequenceTaken = 0
        sequenceRunning = true
        sequenceJob.value = scope.launch {
            repeat(count) { index ->
                if (!sequenceRunning) return@repeat
                takePhoto()
                sequenceTaken = index + 1
                if (index + 1 < count) delay(intervalMs)
            }
            sequenceRunning = false
            sequenceJob.value = null
        }
    }

    val startCountdown: () -> Unit = startCountdown@{
        val seconds = settings.timer.seconds
        if (seconds <= 0) {
            when (settings.cameraMode) {
                com.francoestaile.fotosfaceis.data.CameraModeOption.PHOTO -> takePhoto()
                com.francoestaile.fotosfaceis.data.CameraModeOption.BURST -> startSequence()
                else -> startRecording()
            }
            return@startCountdown
        }
        countdownJob.value?.cancel()
        recState = RecState.Countdown(seconds)
        val feedbackEnabled = settings.timerFeedback
        countdownJob.value = scope.launch {
            var remaining = seconds
            while (remaining > 0) {
                timerFeedback.tick(feedbackEnabled)
                delay(1000)
                remaining -= 1
                if (remaining > 0) recState = RecState.Countdown(remaining)
            }
            countdownJob.value = null
            recState = RecState.Idle
            when (settings.cameraMode) {
                com.francoestaile.fotosfaceis.data.CameraModeOption.PHOTO -> takePhoto()
                com.francoestaile.fotosfaceis.data.CameraModeOption.BURST -> startSequence()
                else -> startRecording()
            }
        }
    }

    // ---------- UI ----------
    if (!hasCameraPermission) {
        PermissionGate(
            permanentlyDenied = permanentlyDenied,
            onRequest = requestPermissions,
            onOpenSettings = openAppSettings,
        )
        return
    }

    Box(modifier = Modifier.fillMaxSize().background(Color.Black)) {
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { ctx ->
                PreviewView(ctx).apply {
                    layoutParams = ViewGroup.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.MATCH_PARENT,
                    )
                    implementationMode = PreviewView.ImplementationMode.PERFORMANCE
                    scaleType = PreviewView.ScaleType.FILL_CENTER
                    previewView.value = this
                    previewReady = true
                }
            },
            update = { view ->
                if (previewView.value !== view) previewView.value = view
            },
        )

        // Escurecimento sutil no topo/rodapé para legibilidade dos controles
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(110.dp)
                .align(Alignment.TopCenter)
                .background(Color(0x66000000)),
        )

        // ---- Barra superior (oculta durante contagem/gravação/processamento) ----
        if (!cameraBusy && !sequenceRunning) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .align(Alignment.TopCenter)
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 10.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                val facingLabel = stringResource(
                    if (boundFacing == CameraSelector.LENS_FACING_BACK) R.string.camera_lens_back else R.string.camera_lens_front,
                )
                PillButton(
                    text = "${stringResource(R.string.camera_lens_switch)} · $facingLabel",
                    enabled = !cameraBusy && cameraReady,
                    onClick = {
                        val startMs = System.currentTimeMillis()
                        container.cameraBindController.add("TROCAR", "clique iniciado; thread=${Thread.currentThread().name}")
                        scope.launch(Dispatchers.IO) {
                            runCatching { cameraProviderRef.value?.unbindAll() }
                            val elapsed = System.currentTimeMillis() - startMs
                            withContext(Dispatchers.Main) {
                                container.cameraBindController.add("TROCAR", "unbind/espera concluída em ${elapsed} ms; Plano: manter processor EGL vivo e reutilizar em cada bind")
                                requestedFacing = if (requestedFacing == CameraSelector.LENS_FACING_FRONT) {
                                    CameraSelector.LENS_FACING_BACK
                                } else {
                                    CameraSelector.LENS_FACING_FRONT
                                }
                                scope.launch(Dispatchers.IO) {
                                    container.settingsRepository.setActiveLens(if (requestedFacing == CameraSelector.LENS_FACING_BACK) "back" else "front")
                                }
                                bindNonce++
                            }
                        }
                    },
                )
                PillButton(
                    text = stringResource(if (settings.cameraLocked) R.string.camera_lock_locked else R.string.camera_lock_unlocked),
                    enabled = true,
                    onClick = {
                        scope.launch(Dispatchers.IO) { container.settingsRepository.setCameraLocked(!settings.cameraLocked) }
                    },
                )
                if (isPhotoMode && !settings.cameraLocked) {
                    PillButton(
                        text = stringResource(if (showMenuBar) R.string.camera_menu_hide else R.string.camera_menu_show),
                        enabled = true,
                        onClick = { showMenuBar = !showMenuBar },
                    )
                }
                PillButton(
                    text = stringResource(R.string.camera_timer_chip, timerLabel(settings.timer)),
                    enabled = !cameraBusy && cameraReady,
                    onClick = {
                        val next = when (settings.timer) {
                            TimerOption.OFF -> TimerOption.S3
                            TimerOption.S3 -> TimerOption.S5
                            TimerOption.S5 -> TimerOption.S10
                            TimerOption.S10 -> TimerOption.OFF
                        }
                        scope.launch { runCatching { container.settingsRepository.setTimer(next) } }
                    },
                )
                if (isPhotoMode) {
                    if (settings.cameraMode == com.francoestaile.fotosfaceis.data.CameraModeOption.BURST) {
                        PillButton(text = "${settings.sequenceCount} fotos", enabled = !sequenceRunning, onClick = {
                            val next = when (settings.sequenceCount) {
                                3 -> 5
                                5 -> 10
                                10 -> 20
                                else -> 3
                            }
                            scope.launch { container.settingsRepository.setSequenceCount(next) }
                        })
                        PillButton(text = "⏱️ ${settings.burstInterval.ms / 1000f} s", enabled = !sequenceRunning, onClick = {
                            val next = when (settings.burstInterval) {
                                com.francoestaile.fotosfaceis.data.BurstIntervalOption.MS500 -> com.francoestaile.fotosfaceis.data.BurstIntervalOption.S1
                                com.francoestaile.fotosfaceis.data.BurstIntervalOption.S1 -> com.francoestaile.fotosfaceis.data.BurstIntervalOption.S1500
                                com.francoestaile.fotosfaceis.data.BurstIntervalOption.S1500 -> com.francoestaile.fotosfaceis.data.BurstIntervalOption.S2
                                com.francoestaile.fotosfaceis.data.BurstIntervalOption.S2 -> com.francoestaile.fotosfaceis.data.BurstIntervalOption.MS500
                                else -> com.francoestaile.fotosfaceis.data.BurstIntervalOption.MS750
                            }
                            scope.launch { container.settingsRepository.setBurstInterval(next) }
                        })
                    }
                    val aspectText = when (settings.photoAspect) {
                        com.francoestaile.fotosfaceis.data.PhotoAspectOption.P34 -> "3:4"
                        com.francoestaile.fotosfaceis.data.PhotoAspectOption.P916 -> "9:16"
                        com.francoestaile.fotosfaceis.data.PhotoAspectOption.P11 -> "1:1"
                    }
                    PillButton(text = aspectText, enabled = !cameraBusy && cameraReady, onClick = {
                        val next = when (settings.photoAspect) {
                            com.francoestaile.fotosfaceis.data.PhotoAspectOption.P34 -> com.francoestaile.fotosfaceis.data.PhotoAspectOption.P916
                            com.francoestaile.fotosfaceis.data.PhotoAspectOption.P916 -> com.francoestaile.fotosfaceis.data.PhotoAspectOption.P11
                            com.francoestaile.fotosfaceis.data.PhotoAspectOption.P11 -> com.francoestaile.fotosfaceis.data.PhotoAspectOption.P34
                        }
                        scope.launch { container.settingsRepository.setPhotoAspect(next) }
                    })
                    PillButton(text = if (settings.photoGrid) "▦" else "▤", enabled = !cameraBusy && cameraReady, onClick = {
                        scope.launch { container.settingsRepository.setPhotoGrid(!settings.photoGrid) }
                    })
                    if (hasFlashUnit && boundFacing == CameraSelector.LENS_FACING_BACK) {
                        val flashLabel = stringResource(
                            when (settings.photoFlash) {
                                com.francoestaile.fotosfaceis.data.PhotoFlashOption.OFF -> R.string.camera_flash_off
                                com.francoestaile.fotosfaceis.data.PhotoFlashOption.AUTO -> R.string.camera_flash_auto
                                com.francoestaile.fotosfaceis.data.PhotoFlashOption.ON -> R.string.camera_flash_on
                            },
                        )
                        PillButton(text = flashLabel, enabled = !cameraBusy && cameraReady, onClick = {
                            val next = when (settings.photoFlash) {
                                com.francoestaile.fotosfaceis.data.PhotoFlashOption.OFF -> com.francoestaile.fotosfaceis.data.PhotoFlashOption.AUTO
                                com.francoestaile.fotosfaceis.data.PhotoFlashOption.AUTO -> com.francoestaile.fotosfaceis.data.PhotoFlashOption.ON
                                com.francoestaile.fotosfaceis.data.PhotoFlashOption.ON -> com.francoestaile.fotosfaceis.data.PhotoFlashOption.OFF
                            }
                            scope.launch { container.settingsRepository.setPhotoFlash(next) }
                        })
                    }
                }
                if (settings.cameraMode == com.francoestaile.fotosfaceis.data.CameraModeOption.VIDEO) {
                    PillButton(
                        text = stringResource(R.string.camera_duration_chip, durationLabel(settings.maxDuration)),
                        enabled = !cameraBusy && cameraReady,
                        onClick = {
                            val next = when (settings.maxDuration) {
                                MaxDurationOption.LIVRE -> MaxDurationOption.S15
                                MaxDurationOption.S15 -> MaxDurationOption.S30
                                MaxDurationOption.S30 -> MaxDurationOption.S60
                                MaxDurationOption.S60 -> MaxDurationOption.LIVRE
                            }
                            scope.launch { runCatching { container.settingsRepository.setMaxDuration(next) } }
                        },
                    )
                }
            }
        }

        // ---- Mensagem de status / avisos ----
        val msg = statusMessage
        if (msg != null) {
            Surface(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = 62.dp, start = 16.dp, end = 16.dp)
                    .clickable { statusMessage = null },
                shape = RoundedCornerShape(10.dp),
                color = if (statusIsError) Color(0xCC7A1E1E) else Color(0xCC1E5E3A),
                contentColor = Color.White,
            ) {
                Text(
                    text = msg,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                    style = MaterialTheme.typography.bodySmall,
                    textAlign = TextAlign.Center,
                )
            }
        }

        // ---- Indicador de gravação ----
        val state = recState
        if (state is RecState.Recording) {
            val elapsedText = VideoPaths.formatDuration(state.elapsedMs)
            val limitSeconds = settings.maxDuration.seconds
            Column(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = if (msg != null) 108.dp else 60.dp, start = 24.dp, end = 24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(
                    text = if (limitSeconds != null) {
                        stringResource(R.string.camera_recording_limit, elapsedText, VideoPaths.formatDuration(limitSeconds * 1000L))
                    } else {
                        stringResource(R.string.camera_recording_elapsed, elapsedText)
                    },
                    color = Color.White,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                )
                if (limitSeconds != null && limitSeconds > 0) {
                    val limitMs = limitSeconds * 1000L
                    val progress = (state.elapsedMs.toFloat() / limitMs.toFloat()).coerceIn(0f, 1f)
                    LinearProgressIndicator(
                        progress = { progress },
                        modifier = Modifier.width(180.dp),
                        color = Color(0xFFFF5252),
                        trackColor = Color(0x55FFFFFF),
                    )
                }
            }
        }

        // ---- Slider vertical de exposição ----
        if (cameraReady && exposureSupported && !cameraBusy) {
            ExposureControl(
                modifier = Modifier.align(Alignment.CenterEnd).padding(end = 6.dp),
                value = exposureValue,
                min = exposureMin,
                max = exposureMax,
                stepNumerator = exposureStepNumerator,
                stepDenominator = exposureStepDenominator,
                onChange = { idx ->
                    val snapped = ExposureLogic.snapIndex(idx.toFloat(), exposureMin, exposureMax)
                    if (snapped != exposureValue) {
                        exposureValue = snapped
                        val lensKey = boundFacing ?: requestedFacing
                        exposureByFacing[lensKey] = snapped
                        scope.launch(Dispatchers.IO) {
                            if (lensKey == CameraSelector.LENS_FACING_BACK) container.settingsRepository.setExposureBack(snapped)
                            else container.settingsRepository.setExposureFront(snapped)
                        }
                        runCatching { cameraRef.value?.cameraControl?.setExposureCompensationIndex(snapped) }
                    }
                },
            )
        }

        // ---- Pill "preview simplificado" ----
        if (previewSimplified) {
            Surface(
                modifier = Modifier
                    .align(Alignment.CenterStart)
                    .padding(start = 12.dp),
                shape = RoundedCornerShape(8.dp),
                color = Color(0x88000000),
                contentColor = Color.White,
            ) {
                Text(
                    text = stringResource(R.string.camera_simplified_preview),
                    style = MaterialTheme.typography.labelSmall,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                )
            }
        }

        // ---- Overlay de countdown (toque em qualquer lugar do overlay cancela) ----
        if (state is RecState.Countdown) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                    ) { cancelCountdown() },
                contentAlignment = Alignment.Center,
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        text = stringResource(R.string.camera_countdown_seconds, state.remaining),
                        fontSize = 150.sp,
                        fontWeight = FontWeight.Bold,
                        color = Color.White.copy(alpha = 0.80f),
                    )
                    Text(
                        text = stringResource(R.string.camera_countdown_cancel),
                        color = Color.White.copy(alpha = 0.80f),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
            }
        }

        // ---- Processando ----
        if (state is RecState.Processing) {
            Box(
                modifier = Modifier.fillMaxSize().background(Color(0x99000000)),
                contentAlignment = Alignment.Center,
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    CircularProgressIndicator(color = Color.White)
                    Text(
                        text = stringResource(R.string.camera_processing),
                        color = Color.White,
                        style = MaterialTheme.typography.titleMedium,
                    )
                }
            }
        }

        // ---- Preparando / erro de câmera ----
        if ((!cameraReady && cameraError == null) || binding) {
            if (state is RecState.Idle && cameraError == null) {
                Column(
                    modifier = Modifier.align(Alignment.Center),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    CircularProgressIndicator(color = Color.White)
                    Text(stringResource(R.string.camera_loading), color = Color.White)
                }
            }
        }
        val camErr = cameraError
        if (camErr != null && state is RecState.Idle) {
            Column(
                modifier = Modifier
                    .align(Alignment.Center)
                    .padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(camErr, color = Color.White, textAlign = TextAlign.Center)
                Button(onClick = { bindNonce++ }) {
                    Text(stringResource(R.string.camera_retry))
                }
            }
        }

        if (photoFlashVisual) {
            Box(modifier = Modifier.fillMaxSize().background(Color.White.copy(alpha = 0.75f)))
        }

        if ((settings.cameraMode == com.francoestaile.fotosfaceis.data.CameraModeOption.PHOTO || settings.cameraMode == com.francoestaile.fotosfaceis.data.CameraModeOption.BURST) && settings.photoGrid) {
            androidx.compose.foundation.Canvas(modifier = Modifier.fillMaxSize()) {
                val w = size.width
                val h = size.height
                val lineColor = Color.White.copy(alpha = 0.45f)
                val lineWidth = 1.dp.toPx()
                drawLine(lineColor, androidx.compose.ui.geometry.Offset(w / 3f, 0f), androidx.compose.ui.geometry.Offset(w / 3f, h), lineWidth)
                drawLine(lineColor, androidx.compose.ui.geometry.Offset(2f * w / 3f, 0f), androidx.compose.ui.geometry.Offset(2f * w / 3f, h), lineWidth)
                drawLine(lineColor, androidx.compose.ui.geometry.Offset(0f, h / 3f), androidx.compose.ui.geometry.Offset(w, h / 3f), lineWidth)
                drawLine(lineColor, androidx.compose.ui.geometry.Offset(0f, 2f * h / 3f), androidx.compose.ui.geometry.Offset(w, 2f * h / 3f), lineWidth)
            }
        }

        if (sequenceRunning) {
            Row(
                modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 154.dp).background(Color(0x99000000)).padding(horizontal = 12.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text("$sequenceTaken / ${settings.sequenceCount}", color = Color.White, fontWeight = FontWeight.Bold)
                TextButton(onClick = stopSequence) { Text("Parar", color = Color.White) }
            }
        }

        // ---- Seletor de modo Foto/Vídeo (oculto durante contagem/gravação/travado) ----
        if (!cameraBusy && !sequenceRunning && !settings.cameraLocked) {
            Row(
                modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 112.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                TextButton(onClick = {
                    scope.launch { container.settingsRepository.setCameraMode(com.francoestaile.fotosfaceis.data.CameraModeOption.PHOTO) }
                }) {
                    Text(
                        text = stringResource(R.string.camera_mode_photo),
                        color = if (settings.cameraMode == com.francoestaile.fotosfaceis.data.CameraModeOption.PHOTO) Color.White else Color(0xAAFFFFFF),
                        fontWeight = if (settings.cameraMode == com.francoestaile.fotosfaceis.data.CameraModeOption.PHOTO) FontWeight.Bold else FontWeight.Normal,
                    )
                }
                TextButton(onClick = {
                    scope.launch { container.settingsRepository.setCameraMode(com.francoestaile.fotosfaceis.data.CameraModeOption.BURST) }
                }) {
                    Text(
                        text = stringResource(R.string.camera_mode_sequence),
                        color = if (settings.cameraMode == com.francoestaile.fotosfaceis.data.CameraModeOption.BURST) Color.White else Color(0xAAFFFFFF),
                        fontWeight = if (settings.cameraMode == com.francoestaile.fotosfaceis.data.CameraModeOption.BURST) FontWeight.Bold else FontWeight.Normal,
                    )
                }
                TextButton(onClick = {
                    scope.launch { container.settingsRepository.setCameraMode(com.francoestaile.fotosfaceis.data.CameraModeOption.VIDEO) }
                    if (!hasAudioPermission) runCatching { permissionLauncher.launch(arrayOf(Manifest.permission.RECORD_AUDIO)) }
                }) {
                    Text(
                        text = stringResource(R.string.camera_mode_video),
                        color = if (settings.cameraMode == com.francoestaile.fotosfaceis.data.CameraModeOption.VIDEO) Color.White else Color(0xAAFFFFFF),
                        fontWeight = if (settings.cameraMode == com.francoestaile.fotosfaceis.data.CameraModeOption.VIDEO) FontWeight.Bold else FontWeight.Normal,
                    )
                }
            }
        }

        // ---- Controles inferiores ----
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .align(Alignment.BottomCenter)
                .padding(horizontal = 26.dp, vertical = 20.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            // Botão 🎨
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier
                    .width(78.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .clickable(enabled = cameraReady) { showSheet = true }
                    .padding(vertical = 4.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(54.dp)
                        .clip(CircleShape)
                        .background(Color(0x99000000)),
                    contentAlignment = Alignment.Center,
                ) {
                    Text("🎨", fontSize = 24.sp)
                }
                Text(
                    text = stringResource(R.string.camera_filter_cd),
                    color = Color.White,
                    style = MaterialTheme.typography.labelSmall,
                )
            }

            // Botão de gravar / parar
            val recordEnabled = when (state) {
                is RecState.Idle -> cameraReady
                is RecState.Countdown -> true
                is RecState.Recording -> !stopRequested
                is RecState.Processing -> false
            }
            Box(
                modifier = Modifier
                    .size(86.dp)
                    .clip(CircleShape)
                    .background(Color(0x55000000))
                    .border(4.dp, Color.White, CircleShape)
                    .clickable(enabled = recordEnabled) {
                        when (state) {
                            is RecState.Idle -> {
                                when (settings.cameraMode) {
                                    com.francoestaile.fotosfaceis.data.CameraModeOption.PHOTO -> startCountdown()
                                    com.francoestaile.fotosfaceis.data.CameraModeOption.BURST -> if (sequenceRunning) stopSequence() else startCountdown()
                                    else -> startCountdown()
                                }
                            }
                            is RecState.Countdown -> cancelCountdown()
                            is RecState.Recording -> {
                                stopRequested = true
                                runCatching { recordingHolder.value?.stop() }
                            }
                            is RecState.Processing -> Unit
                        }
                    },
                contentAlignment = Alignment.Center,
            ) {
                when (state) {
                    is RecState.Recording -> {
                        if (stopRequested) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(40.dp),
                                color = Color.White,
                                strokeWidth = 3.dp,
                            )
                        } else {
                            Box(
                                modifier = Modifier
                                    .size(34.dp)
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(Color(0xFFE53935)),
                            )
                        }
                    }
                    is RecState.Processing -> {
                        CircularProgressIndicator(
                            modifier = Modifier.size(40.dp),
                            color = Color.White,
                            strokeWidth = 3.dp,
                        )
                    }
                    is RecState.Countdown -> {
                        Text("✖", color = Color.White, fontSize = 30.sp, fontWeight = FontWeight.Bold)
                    }
                    is RecState.Idle -> {
                        Box(
                            modifier = Modifier
                                .size(62.dp)
                                .clip(CircleShape)
                                .background(if (cameraReady) {
                                    if ((settings.cameraMode == com.francoestaile.fotosfaceis.data.CameraModeOption.PHOTO || settings.cameraMode == com.francoestaile.fotosfaceis.data.CameraModeOption.BURST)) Color.White else Color(0xFFE53935)
                                } else Color(0xFF7A3B3B)),
                        )
                    }
                }
            }

            val currentThumbUri = lastPhotoUri
            val thumb by produceState<android.graphics.Bitmap?>(initialValue = null, currentThumbUri) {
                value = if (currentThumbUri != null) {
                    withContext(Dispatchers.IO) {
                        MediaStoreSaver.decodeSampledBitmap(context, currentThumbUri, 220)
                    }
                } else null
            }
            Box(
                modifier = Modifier
                    .size(58.dp)
                    .clip(CircleShape)
                    .background(Color(0x99000000))
                    .border(2.dp, Color.White.copy(alpha = 0.65f), CircleShape)
                    .clickable(enabled = !cameraBusy) {
                        val opened = if (currentThumbUri != null) {
                            runCatching {
                                val viewIntent = Intent(Intent.ACTION_VIEW)
                                    .setDataAndType(currentThumbUri, "image/jpeg")
                                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                context.startActivity(viewIntent)
                            }.isSuccess
                        } else false
                        if (!opened) {
                            val fallbackOpened = runCatching {
                                val galleryIntent = Intent(Intent.ACTION_VIEW, MediaStore.Images.Media.EXTERNAL_CONTENT_URI)
                                context.startActivity(galleryIntent)
                            }.isSuccess
                            if (!fallbackOpened) {
                                showError(context.getString(R.string.camera_gallery_open_failed))
                            }
                        }
                    },
                contentAlignment = Alignment.Center,
            ) {
                if (thumb != null) {
                    androidx.compose.foundation.Image(
                        bitmap = thumb!!.asImageBitmap(),
                        contentDescription = null,
                        modifier = Modifier.fillMaxSize(),
                        contentScale = androidx.compose.ui.layout.ContentScale.Crop,
                    )
                } else {
                    Text("🖼️", fontSize = 22.sp)
                }
            }
        }
    }

    if (showSheet) {
        PresetSheet(
            recipe = recipe,
            luts = luts,
            onUpdate = { transform -> container.cameraUiState.update(transform) },
            onDismiss = { showSheet = false },
            onImportPhoto = onPickPhotoToEdit?.let { picker ->
                {
                    showSheet = false
                    picker()
                }
            },
        )
    }
}

@Composable
private fun PillButton(text: String, enabled: Boolean, onClick: () -> Unit) {
    Surface(
        shape = RoundedCornerShape(50),
        color = if (enabled) Color(0x99000000) else Color(0x55000000),
        contentColor = if (enabled) Color.White else Color(0x88FFFFFF),
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .clickable(enabled = enabled, onClick = onClick),
    ) {
        Text(
            text = text,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
            style = MaterialTheme.typography.labelMedium,
        )
    }
}

@Composable
private fun PermissionGate(
    permanentlyDenied: Boolean,
    onRequest: () -> Unit,
    onOpenSettings: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xFF0E0F12))
            .padding(28.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text("📷", fontSize = 56.sp)
        Text(
            text = stringResource(R.string.camera_permission_title),
            style = MaterialTheme.typography.headlineSmall,
            color = Color.White,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(top = 12.dp, bottom = 10.dp),
        )
        Text(
            text = stringResource(if (permanentlyDenied) R.string.camera_permission_denied else R.string.camera_permission_rationale),
            style = MaterialTheme.typography.bodyMedium,
            color = Color(0xFFC4C7CF),
            textAlign = TextAlign.Center,
        )
        Spacer(modifier = Modifier.height(20.dp))
        if (permanentlyDenied) {
            Button(onClick = onOpenSettings) {
                Text(stringResource(R.string.camera_permission_open_settings))
            }
        } else {
            Button(onClick = onRequest) {
                Text(stringResource(R.string.camera_permission_grant))
            }
        }
    }
}

private fun buildQualitySelector(quality: Quality, supported: List<Quality>): QualitySelector {
    val ordered = LinkedHashSet<Quality>()
    ordered += quality
    supported
        .filter { it != quality && qualityRank(it) <= qualityRank(quality) }
        .sortedByDescending { qualityRank(it) }
        .forEach { ordered += it }
    supported
        .filter { it != quality && qualityRank(it) > qualityRank(quality) }
        .sortedBy { qualityRank(it) }
        .forEach { ordered += it }
    return QualitySelector.fromOrderedList(ordered.toList())
}
