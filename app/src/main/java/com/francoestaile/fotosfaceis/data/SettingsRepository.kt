package com.francoestaile.fotosfaceis.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import java.io.IOException
import com.francoestaile.fotosfaceis.filter.FilterRecipe
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/** Timer de contagem regressiva antes de iniciar a gravação. */
enum class TimerOption(val seconds: Int) {
    OFF(0), S3(3), S5(5), S10(10);

    companion object {
        fun parse(name: String?): TimerOption = entries.firstOrNull { it.name == name } ?: OFF
    }
}

/** Duração máxima do vídeo (null = livre). */
enum class MaxDurationOption(val seconds: Int?) {
    LIVRE(null), S15(15), S30(30), S60(60);

    companion object {
        fun parse(name: String?): MaxDurationOption = entries.firstOrNull { it.name == name } ?: LIVRE
    }
}

enum class ResolutionOption(val label: String, val shortSide: Int) {
    FHD_1080P("1080p", 1080), UHD_4K("4K", 2160);

    companion object {
        fun parse(name: String?): ResolutionOption = entries.firstOrNull { it.name == name } ?: FHD_1080P
    }
}

enum class FpsOption(val fps: Int) {
    FPS_30(30), FPS_60(60);

    companion object {
        fun parse(name: String?): FpsOption = entries.firstOrNull { it.name == name } ?: FPS_30
    }
}

enum class BurstIntervalOption(val ms: Long) {
    MS500(500), MS750(750), S1(1000), S1500(1500), S2(2000);
    companion object { fun parse(name: String?): BurstIntervalOption = entries.firstOrNull { it.name == name } ?: MS750 }
}

enum class BurstLimitOption(val count: Int?) {
    P10(10), P20(20), P30(30), P60(60), UNTIL_STOP(null);
    companion object { fun parse(name: String?): BurstLimitOption = entries.firstOrNull { it.name == name } ?: P20 }
}

enum class CameraModeOption {
    PHOTO, BURST, VIDEO;
    companion object { fun parse(name: String?): CameraModeOption = entries.firstOrNull { it.name == name } ?: PHOTO }
}

enum class PhotoAspectOption(val width: Int, val height: Int) {
    P34(3, 4), P916(9, 16), P11(1, 1);
    companion object { fun parse(name: String?): PhotoAspectOption = entries.firstOrNull { it.name == name } ?: P34 }
}

enum class PhotoFlashOption {
    OFF, AUTO, ON;
    companion object { fun parse(name: String?): PhotoFlashOption = entries.firstOrNull { it.name == name } ?: OFF }
}

enum class TriageModeOption {
    GRID, CARD;

    companion object {
        fun parse(name: String?): TriageModeOption = entries.firstOrNull { it.name == name } ?: GRID
    }
}

enum class QualityOption(val label: String, val bitrateMultiplier: Double) {
    NORMAL("Normal", 1.0), HIGH("Alta", 1.25), MAX("Máxima", 1.55);

    companion object {
        fun parse(name: String?): QualityOption = entries.firstOrNull { it.name == name } ?: HIGH
    }
}

data class AppSettings(
    val resolution: ResolutionOption = ResolutionOption.FHD_1080P,
    val fps: FpsOption = FpsOption.FPS_30,
    val quality: QualityOption = QualityOption.HIGH,
    val mirrorSelfie: Boolean = false,
    val timer: TimerOption = TimerOption.OFF,
    val maxDuration: MaxDurationOption = MaxDurationOption.LIVRE,
    val timerFeedback: Boolean = true,
    /** Apaga a cópia privada de vídeos importados depois de exportar as fotos (padrão: desligado). */
    val deleteImportedAfterExport: Boolean = false,
    /** Último vídeo aberto na triagem (para "continuar última triagem"). */
    val lastTriageVideoId: String? = null,
    val triageMode: TriageModeOption = TriageModeOption.GRID,
    val cameraMode: CameraModeOption = CameraModeOption.PHOTO,
    val photoAspect: PhotoAspectOption = PhotoAspectOption.P34,
    val photoFlash: PhotoFlashOption = PhotoFlashOption.OFF,
    val photoGrid: Boolean = false,
    val volumeShutter: Boolean = true,
    val saveOriginalPhoto: Boolean = false,
    val burstInterval: BurstIntervalOption = BurstIntervalOption.MS750,
    val burstLimit: BurstLimitOption = BurstLimitOption.P20,
    val burstLockFocusExposure: Boolean = true,
    val burstShutterSoundOff: Boolean = true,
    val burstMaxQuality: Boolean = false,
    val deleteBurstAfterExport: Boolean = false,
    val activeLens: String = "front",
    val exposureFront: Int = 0,
    val exposureBack: Int = 0,
    val cameraLocked: Boolean = false,
    val sequenceCount: Int = 10,
    val recipeJson: String? = null,
    val lastPhotoUri: String? = null,
)

/** Mapeamento puro Preferences ↔ AppSettings (testável em JVM). */
object SettingsKeys {
    val resolution = stringPreferencesKey("resolution")
    val fps = stringPreferencesKey("fps")
    val quality = stringPreferencesKey("quality")
    val mirrorSelfie = booleanPreferencesKey("mirror_selfie")
    val timer = stringPreferencesKey("timer")
    val maxDuration = stringPreferencesKey("max_duration")
    val timerFeedback = booleanPreferencesKey("timer_feedback")
    val deleteImportedAfterExport = booleanPreferencesKey("delete_imported_after_export")
    val lastTriageVideoId = stringPreferencesKey("last_triage_video_id")
    val triageMode = stringPreferencesKey("triage_mode")
    val cameraMode = stringPreferencesKey("camera_mode")
    val photoAspect = stringPreferencesKey("photo_aspect")
    val photoFlash = stringPreferencesKey("photo_flash")
    val photoGrid = booleanPreferencesKey("photo_grid")
    val volumeShutter = booleanPreferencesKey("volume_shutter")
    val saveOriginalPhoto = booleanPreferencesKey("save_original_photo")
    val burstInterval = stringPreferencesKey("burst_interval")
    val burstLimit = stringPreferencesKey("burst_limit")
    val burstLockFocusExposure = booleanPreferencesKey("burst_lock_focus_exposure")
    val burstShutterSoundOff = booleanPreferencesKey("burst_shutter_sound_off")
    val burstMaxQuality = booleanPreferencesKey("burst_max_quality")
    val deleteBurstAfterExport = booleanPreferencesKey("delete_burst_after_export")
    val activeLens = stringPreferencesKey("active_lens")
    val exposureFront = androidx.datastore.preferences.core.intPreferencesKey("exposure_front")
    val exposureBack = androidx.datastore.preferences.core.intPreferencesKey("exposure_back")
    val cameraLocked = booleanPreferencesKey("camera_locked")
    val sequenceCount = androidx.datastore.preferences.core.intPreferencesKey("sequence_count")
    val recipeJson = stringPreferencesKey("camera_recipe_json")
    val lastPhotoUri = stringPreferencesKey("last_photo_uri")

    fun fromPreferences(prefs: Preferences): AppSettings = AppSettings(
        resolution = ResolutionOption.parse(prefs[resolution]),
        fps = FpsOption.parse(prefs[fps]),
        quality = QualityOption.parse(prefs[quality]),
        mirrorSelfie = prefs[mirrorSelfie] ?: false,
        timer = TimerOption.parse(prefs[timer]),
        maxDuration = MaxDurationOption.parse(prefs[maxDuration]),
        timerFeedback = prefs[timerFeedback] ?: true,
        deleteImportedAfterExport = prefs[deleteImportedAfterExport] ?: false,
        lastTriageVideoId = prefs[lastTriageVideoId]?.takeIf { it.isNotBlank() },
        triageMode = TriageModeOption.parse(prefs[triageMode]),
        cameraMode = CameraModeOption.parse(prefs[cameraMode]),
        photoAspect = PhotoAspectOption.parse(prefs[photoAspect]),
        photoFlash = PhotoFlashOption.parse(prefs[photoFlash]),
        photoGrid = prefs[photoGrid] ?: false,
        volumeShutter = prefs[volumeShutter] ?: true,
        saveOriginalPhoto = prefs[saveOriginalPhoto] ?: false,
        burstInterval = BurstIntervalOption.parse(prefs[burstInterval]),
        burstLimit = BurstLimitOption.parse(prefs[burstLimit]),
        burstLockFocusExposure = prefs[burstLockFocusExposure] ?: true,
        burstShutterSoundOff = prefs[burstShutterSoundOff] ?: true,
        burstMaxQuality = prefs[burstMaxQuality] ?: false,
        deleteBurstAfterExport = prefs[deleteBurstAfterExport] ?: false,
        activeLens = prefs[activeLens]?.takeIf { it == "back" } ?: "front",
        exposureFront = prefs[exposureFront] ?: 0,
        exposureBack = prefs[exposureBack] ?: 0,
        cameraLocked = prefs[cameraLocked] ?: false,
        sequenceCount = (prefs[sequenceCount] ?: 10).coerceIn(1, 150),
        recipeJson = prefs[recipeJson]?.takeIf { it.isNotBlank() },
        lastPhotoUri = prefs[lastPhotoUri]?.takeIf { it.isNotBlank() },
    )
}

private val Context.settingsDataStore: DataStore<Preferences> by preferencesDataStore(name = "fotos_faceis_settings")

/**
 * Configurações do app em DataStore Preferences.
 * Guarda também as últimas opções de timer e duração máxima, então elas são lembradas
 * entre sessões e podem ser definidas em ⚙️ Ajustes.
 */
class SettingsRepository(private val dataStore: DataStore<Preferences>) {

    constructor(context: Context) : this(context.applicationContext.settingsDataStore)

    val settings: Flow<AppSettings> = dataStore.data
        .catch { e ->
            if (e is IOException) emit(emptyPreferences()) else throw e
        }
        .map { SettingsKeys.fromPreferences(it) }

    suspend fun setResolution(value: ResolutionOption) = edit { it[SettingsKeys.resolution] = value.name }
    suspend fun setFps(value: FpsOption) = edit { it[SettingsKeys.fps] = value.name }
    suspend fun setQuality(value: QualityOption) = edit { it[SettingsKeys.quality] = value.name }
    suspend fun setMirrorSelfie(value: Boolean) = edit { it[SettingsKeys.mirrorSelfie] = value }
    suspend fun setTimer(value: TimerOption) = edit { it[SettingsKeys.timer] = value.name }
    suspend fun setMaxDuration(value: MaxDurationOption) = edit { it[SettingsKeys.maxDuration] = value.name }
    suspend fun setTimerFeedback(value: Boolean) = edit { it[SettingsKeys.timerFeedback] = value }
    suspend fun setDeleteImportedAfterExport(value: Boolean) = edit {
        it[SettingsKeys.deleteImportedAfterExport] = value
    }
    suspend fun setCameraMode(value: CameraModeOption) = edit { it[SettingsKeys.cameraMode] = value.name }
    suspend fun setPhotoAspect(value: PhotoAspectOption) = edit { it[SettingsKeys.photoAspect] = value.name }
    suspend fun setPhotoFlash(value: PhotoFlashOption) = edit { it[SettingsKeys.photoFlash] = value.name }
    suspend fun setPhotoGrid(value: Boolean) = edit { it[SettingsKeys.photoGrid] = value }
    suspend fun setVolumeShutter(value: Boolean) = edit { it[SettingsKeys.volumeShutter] = value }
    suspend fun setSaveOriginalPhoto(value: Boolean) = edit { it[SettingsKeys.saveOriginalPhoto] = value }
    suspend fun setBurstInterval(value: BurstIntervalOption) = edit { it[SettingsKeys.burstInterval] = value.name }
    suspend fun setBurstLimit(value: BurstLimitOption) = edit { it[SettingsKeys.burstLimit] = value.name }
    suspend fun setBurstLockFocusExposure(value: Boolean) = edit { it[SettingsKeys.burstLockFocusExposure] = value }
    suspend fun setBurstShutterSoundOff(value: Boolean) = edit { it[SettingsKeys.burstShutterSoundOff] = value }
    suspend fun setBurstMaxQuality(value: Boolean) = edit { it[SettingsKeys.burstMaxQuality] = value }
    suspend fun setDeleteBurstAfterExport(value: Boolean) = edit { it[SettingsKeys.deleteBurstAfterExport] = value }
    suspend fun setActiveLens(value: String) = edit { it[SettingsKeys.activeLens] = if (value == "back") "back" else "front" }
    suspend fun setExposureFront(value: Int) = edit { it[SettingsKeys.exposureFront] = value }
    suspend fun setExposureBack(value: Int) = edit { it[SettingsKeys.exposureBack] = value }
    suspend fun setCameraLocked(value: Boolean) = edit { it[SettingsKeys.cameraLocked] = value }
    suspend fun setSequenceCount(value: Int) = edit { it[SettingsKeys.sequenceCount] = value.coerceIn(1, 150) }
    suspend fun setRecipe(recipe: FilterRecipe) = edit {
        it[SettingsKeys.recipeJson] = Json.encodeToString(FilterRecipe.serializer(), recipe)
    }
    suspend fun setLastPhotoUri(uri: String?) = edit {
        if (uri.isNullOrBlank()) it.remove(SettingsKeys.lastPhotoUri) else it[SettingsKeys.lastPhotoUri] = uri
    }

    suspend fun setTriageMode(value: TriageModeOption) = edit {
        it[SettingsKeys.triageMode] = value.name
    }

    suspend fun setLastTriageVideoId(videoId: String?) = edit {
        if (videoId == null) it.remove(SettingsKeys.lastTriageVideoId) else it[SettingsKeys.lastTriageVideoId] = videoId
    }

    private suspend fun edit(block: (androidx.datastore.preferences.core.MutablePreferences) -> Unit) {
        dataStore.edit { prefs -> block(prefs) }
    }
}
