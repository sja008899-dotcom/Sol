package com.example.zirnevis.ui

import android.app.Application
import android.content.Intent
import android.net.Uri
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.ZirnevisApplication
import com.example.zirnevis.device.DeviceHealthStatus
import com.example.zirnevis.media.VideoMetadataInspector
import com.example.zirnevis.media.VoskEnModelState
import com.example.zirnevis.model.AppPreferencesState
import com.example.zirnevis.model.ExportUiState
import com.example.zirnevis.model.OfflinePackState
import com.example.zirnevis.model.ProcessingProgress
import com.example.zirnevis.model.ProcessingStage
import com.example.zirnevis.model.RetranslateUiState
import com.example.zirnevis.model.SubtitleProject
import com.example.zirnevis.model.SubtitleStyleConfig
import com.example.zirnevis.model.TranslationMode
import com.example.zirnevis.model.VoskModelProfile
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class StudioViewModel(application: Application) : AndroidViewModel(application) {

    private val container = (application as ZirnevisApplication).container
    private val projectStore = container.projectStore
    private val voskModelManager = container.voskModelManager
    private val speechTranscriber = container.speechTranscriber
    private val subtitleTranslator = container.subtitleTranslator
    private val exporter = container.exporter
    private val deviceHealthChecker = container.deviceHealthChecker

    val projects: StateFlow<List<SubtitleProject>> = projectStore.projects

    val preferences: StateFlow<AppPreferencesState> = projectStore.preferencesFlow.stateIn(
        scope = viewModelScope,
        started = SharingStarted.Eagerly,
        initialValue = AppPreferencesState(),
    )

    val voskModelState: StateFlow<VoskEnModelState> = voskModelManager.state

    private val _offlinePackState = MutableStateFlow<OfflinePackState>(OfflinePackState.Unknown)
    val offlinePackState: StateFlow<OfflinePackState> = _offlinePackState.asStateFlow()

    private val _retranslateState = MutableStateFlow<RetranslateUiState>(RetranslateUiState.Idle)
    val retranslateState: StateFlow<RetranslateUiState> = _retranslateState.asStateFlow()

    private val _processing = MutableStateFlow(ProcessingProgress())
    val processing: StateFlow<ProcessingProgress> = _processing.asStateFlow()

    private val _exportState = MutableStateFlow<ExportUiState>(ExportUiState.Idle)
    val exportState: StateFlow<ExportUiState> = _exportState.asStateFlow()

    private val _deviceHealth = MutableStateFlow(deviceHealthChecker.inspect())
    val deviceHealth: StateFlow<DeviceHealthStatus> = _deviceHealth.asStateFlow()

    private val _lastCreatedProjectId = MutableStateFlow<String?>(null)
    val lastCreatedProjectId: StateFlow<String?> = _lastCreatedProjectId.asStateFlow()

    private var processingJob: Job? = null
    private var exportJob: Job? = null
    private var retranslateJob: Job? = null

    init {
        viewModelScope.launch {
            val prefs = projectStore.getPreferencesSnapshot()
            voskModelManager.setActiveProfile(prefs.speechModelProfile)
            projectStore.loadProjects()
            refreshOfflinePackStatus()
        }
    }

    fun refreshDeviceHealth() {
        _deviceHealth.value = deviceHealthChecker.inspect()
        voskModelManager.refreshStatus()
        viewModelScope.launch { refreshOfflinePackStatus() }
    }

    private suspend fun refreshOfflinePackStatus() {
        if (_offlinePackState.value is OfflinePackState.Downloading) return
        val downloaded = subtitleTranslator.isOfflinePersianPackDownloaded()
        _offlinePackState.value = if (downloaded) {
            OfflinePackState.Ready
        } else {
            OfflinePackState.NotDownloaded
        }
    }

    fun downloadOfflinePersianPack() {
        if (_offlinePackState.value is OfflinePackState.Downloading) return
        viewModelScope.launch {
            _offlinePackState.value = OfflinePackState.Downloading
            val res = subtitleTranslator.downloadOfflinePersianPack()
            _offlinePackState.value = res.fold(
                onSuccess = { OfflinePackState.Ready },
                onFailure = { OfflinePackState.Error(it.localizedMessage ?: "خطا در دریافت بسته آفلاین") },
            )
        }
    }

    fun downloadVoskEnglishModel() {
        viewModelScope.launch {
            val profile = projectStore.getPreferencesSnapshot().speechModelProfile
            voskModelManager.downloadEnglishModel(profile)
        }
    }

    fun setSpeechModelProfile(profile: VoskModelProfile) {
        viewModelScope.launch {
            projectStore.setSpeechModelProfile(profile)
            voskModelManager.setActiveProfile(profile)
        }
    }

    fun deleteVoskEnglishModel() {
        viewModelScope.launch {
            voskModelManager.deleteModel()
        }
    }

    fun consumeCreatedProjectNavigation() {
        _lastCreatedProjectId.value = null
    }

    fun dismissProcessingError() {
        _processing.value = ProcessingProgress()
    }

    fun cancelProcessing() {
        processingJob?.cancel()
        processingJob = null
        _processing.value = ProcessingProgress()
    }

    fun processSelectedVideo(uri: Uri) {
        if (processingJob?.isActive == true) return
        val app = getApplication<ZirnevisApplication>()

        // Try persisting read permission for SAF/Photo Picker Uris when supported
        runCatching {
            app.contentResolver.takePersistableUriPermission(
                uri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION,
            )
        }

        processingJob = viewModelScope.launch {
            try {
                _processing.value = ProcessingProgress(
                    stage = ProcessingStage.INSPECTING_VIDEO,
                    progressFraction = 0.03f,
                    statusMessage = "در حال بررسی مشخصات ویدئو داخل گوشی…",
                )

                val meta = VideoMetadataInspector.inspect(app, uri)
                if (!meta.hasAudioTrack) {
                    throw IllegalStateException("این ویدئو صدای قابل تشخیص ندارد.")
                }

                val prefs = projectStore.getPreferencesSnapshot()
                voskModelManager.setActiveProfile(prefs.speechModelProfile)

                if (!voskModelManager.isModelInstalled()) {
                    val sizeLabel = if (prefs.speechModelProfile == VoskModelProfile.ACCURATE_LGRAPH) {
                        "~۱۲۸ مگابایت"
                    } else {
                        "~۴۰ مگابایت"
                    }
                    _processing.value = ProcessingProgress(
                        stage = ProcessingStage.INSPECTING_VIDEO,
                        progressFraction = 0.05f,
                        statusMessage = "در حال دریافت مدل گفتار انگلیسی آفلاین ($sizeLabel) برای پردازش روی گوشی…",
                        videoTitle = meta.title,
                        videoSizeBytes = meta.fileSizeBytes,
                    )
                    voskModelManager.downloadEnglishModel(prefs.speechModelProfile).getOrThrow()
                }

                _processing.value = ProcessingProgress(
                    stage = ProcessingStage.EXTRACTING_AUDIO,
                    progressFraction = 0.06f,
                    statusMessage = "استخراج سریع صدای ویدئو داخل گوشی (۰ بایت ارسال)…",
                    videoTitle = meta.title,
                    videoSizeBytes = meta.fileSizeBytes,
                )

                val englishCues = speechTranscriber.transcribeVideoOnDevice(
                    videoUri = uri,
                    durationMs = meta.durationMs,
                    onAudioStageProgress = { ap ->
                        _processing.value = _processing.value.copy(
                            stage = ProcessingStage.EXTRACTING_AUDIO,
                            progressFraction = 0.06f + (ap * 0.08f),
                            statusMessage = "استخراج صدای ویدئو داخل گوشی (${(ap * 100).toInt()}٪)…",
                        )
                    },
                    onTranscribeProgress = { p ->
                        _processing.value = _processing.value.copy(
                            stage = ProcessingStage.TRANSCRIBING_ON_DEVICE,
                            progressFraction = 0.14f + (p * 0.58f),
                            statusMessage = "تشخیص گفتار چند‌هسته‌ای داخل گوشی (${(p * 100).toInt()}٪)…",
                        )
                    },
                )

                if (englishCues.isEmpty()) {
                    throw IllegalStateException("گفتار انگلیسی واضحی در این ویدئو شناسایی نشد.")
                }

                _processing.value = _processing.value.copy(
                    stage = ProcessingStage.TRANSLATING_TEXT,
                    progressFraction = 0.72f,
                    statusMessage = if (prefs.translationMode == TranslationMode.GEMINI_TEXT_ONLY) {
                        "ترجمه سریع و روان ${englishCues.size} خط متن به فارسی (بدون ارسال ویدئو و صدا)…"
                    } else {
                        "ترجمه جمله‌به‌جمله آفلاین ${englishCues.size} خط به فارسی داخل گوشی…"
                    },
                )

                val translationResult = subtitleTranslator.translateCues(
                    cues = englishCues,
                    mode = prefs.translationMode,
                    onProgress = { tp ->
                        _processing.value = _processing.value.copy(
                            progressFraction = 0.72f + (tp * 0.28f),
                        )
                    },
                )

                val project = SubtitleProject(
                    id = UUID.randomUUID().toString(),
                    videoUriString = meta.uriString,
                    videoTitle = meta.title,
                    durationMs = meta.durationMs,
                    fileSizeBytes = meta.fileSizeBytes,
                    width = meta.width,
                    height = meta.height,
                    createdAtMs = System.currentTimeMillis(),
                    cues = translationResult.cues,
                    translationMode = translationResult.effectiveMode,
                    textBytesSent = translationResult.textBytesSent,
                )
                projectStore.saveProject(project)
                refreshOfflinePackStatus()

                _processing.value = ProcessingProgress(
                    stage = ProcessingStage.COMPLETED,
                    progressFraction = 1f,
                    statusMessage = translationResult.usedFallbackNotice ?: "زیرنویس فارسی آماده شد!",
                    videoTitle = meta.title,
                    videoSizeBytes = meta.fileSizeBytes,
                    textBytesSent = translationResult.textBytesSent,
                )
                _lastCreatedProjectId.value = project.id
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Video subtitle pipeline failed", e)
                _processing.value = _processing.value.copy(
                    stage = ProcessingStage.ERROR,
                    errorMessage = e.localizedMessage ?: "خطا در پردازش ویدئو.",
                )
            }
        }
    }

    fun resetRetranslateState() {
        _retranslateState.value = RetranslateUiState.Idle
    }

    fun retranslateProject(projectId: String, mode: TranslationMode) {
        if (retranslateJob?.isActive == true) return
        retranslateJob = viewModelScope.launch {
            val current = projectStore.getProject(projectId) ?: return@launch
            try {
                _retranslateState.value = RetranslateUiState.Translating(0)
                val result = subtitleTranslator.translateCues(
                    cues = current.cues,
                    mode = mode,
                    onProgress = { p ->
                        _retranslateState.value = RetranslateUiState.Translating((p * 100).toInt().coerceIn(0, 99))
                    },
                )
                projectStore.saveProject(
                    current.copy(
                        cues = result.cues,
                        translationMode = result.effectiveMode,
                        textBytesSent = result.textBytesSent,
                    ),
                )
                _retranslateState.value = RetranslateUiState.Idle
            } catch (e: CancellationException) {
                _retranslateState.value = RetranslateUiState.Idle
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Project re-translation failed", e)
                _retranslateState.value = RetranslateUiState.Error(
                    e.localizedMessage ?: "خطا در ترجمه مجدد زیرنویس‌ها.",
                )
            }
        }
    }

    fun updateCuePersianText(projectId: String, cueId: String, newPersianText: String) {
        viewModelScope.launch {
            val current = projectStore.getProject(projectId) ?: return@launch
            val updated = current.copy(
                cues = current.cues.map { cue ->
                    if (cue.id == cueId) cue.copy(persianText = newPersianText.trim()) else cue
                },
            )
            projectStore.saveProject(updated)
        }
    }

    fun adjustSubtitleOffset(projectId: String, deltaMs: Long) {
        viewModelScope.launch {
            val current = projectStore.getProject(projectId) ?: return@launch
            val updated = current.copy(
                subtitleOffsetMs = (current.subtitleOffsetMs + deltaMs).coerceIn(-10_000L, 10_000L),
            )
            projectStore.saveProject(updated)
        }
    }

    fun deleteProject(projectId: String) {
        viewModelScope.launch {
            projectStore.deleteProject(projectId)
        }
    }

    fun resetExportState() {
        _exportState.value = ExportUiState.Idle
    }

    fun cancelMp4Export() {
        exporter.cancelActiveExport()
        exportJob?.cancel()
        exportJob = null
        _exportState.value = ExportUiState.Idle
    }

    fun exportMp4WithBurnedSubtitles(project: SubtitleProject) {
        if (exportJob?.isActive == true) return
        exportJob = viewModelScope.launch {
            try {
                _exportState.value = ExportUiState.ExportingMp4(0)
                val style = preferences.value.styleConfig
                val res = exporter.exportBurnedInMp4(
                    project = project,
                    styleConfig = style,
                    onProgressPercent = { pct ->
                        _exportState.value = ExportUiState.ExportingMp4(pct)
                    },
                )
                _exportState.value = ExportUiState.SuccessMp4(
                    savedLabel = res.displayLabel,
                    outputUriString = res.outputUriString,
                )
            } catch (e: CancellationException) {
                _exportState.value = ExportUiState.Idle
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "MP4 burn-in export failed", e)
                _exportState.value = ExportUiState.Error(
                    e.localizedMessage ?: "خطا در خروجی گرفتن ویدئو.",
                )
            }
        }
    }

    fun exportSrt(project: SubtitleProject) {
        viewModelScope.launch {
            try {
                val res = exporter.exportSrtFile(
                    project = project,
                    includeEnglish = preferences.value.styleConfig.showEnglishAlongside,
                )
                _exportState.value = ExportUiState.SuccessSrt(
                    savedLabel = res.displayLabel,
                    srtUriString = res.outputUriString,
                )
            } catch (e: Exception) {
                Log.e(TAG, "SRT export failed", e)
                _exportState.value = ExportUiState.Error(
                    e.localizedMessage ?: "خطا در ذخیره فایل SRT.",
                )
            }
        }
    }

    fun setDarkTheme(enabled: Boolean) {
        viewModelScope.launch { projectStore.setDarkTheme(enabled) }
    }

    fun setTranslationMode(mode: TranslationMode) {
        viewModelScope.launch { projectStore.setTranslationMode(mode) }
    }

    fun updateStyleConfig(style: SubtitleStyleConfig) {
        viewModelScope.launch { projectStore.updateStyleConfig(style) }
    }

    companion object {
        private const val TAG = "StudioViewModel"
    }
}
