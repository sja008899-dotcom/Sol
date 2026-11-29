package com.example.zirnevis.model

import kotlinx.serialization.Serializable

@Serializable
enum class TranslationMode {
    GEMINI_TEXT_ONLY,
    OFFLINE_ML_KIT,
}

@Serializable
data class SubtitleCue(
    val id: String,
    val index: Int,
    val startMs: Long,
    val endMs: Long,
    val englishText: String,
    val persianText: String,
)

@Serializable
data class SubtitleProject(
    val id: String,
    val videoUriString: String,
    val videoTitle: String,
    val durationMs: Long,
    val fileSizeBytes: Long,
    val width: Int,
    val height: Int,
    val createdAtMs: Long,
    val cues: List<SubtitleCue>,
    val translationMode: TranslationMode = TranslationMode.GEMINI_TEXT_ONLY,
    val textBytesSent: Long = 0L,
    val subtitleOffsetMs: Long = 0L,
)

@Serializable
data class SubtitleStyleConfig(
    val fontSizeSp: Float = 18f,
    val backgroundAlpha: Float = 0.72f,
    val showEnglishAlongside: Boolean = false,
    val useAmberText: Boolean = false,
)

data class AppPreferencesState(
    val darkTheme: Boolean = true,
    val translationMode: TranslationMode = TranslationMode.GEMINI_TEXT_ONLY,
    val styleConfig: SubtitleStyleConfig = SubtitleStyleConfig(),
)

enum class ProcessingStage {
    IDLE,
    INSPECTING_VIDEO,
    EXTRACTING_AUDIO,
    TRANSCRIBING_ON_DEVICE,
    TRANSLATING_TEXT,
    COMPLETED,
    ERROR,
}

data class ProcessingProgress(
    val stage: ProcessingStage = ProcessingStage.IDLE,
    val progressFraction: Float = 0f,
    val statusMessage: String = "",
    val videoTitle: String = "",
    val videoSizeBytes: Long = 0L,
    val textBytesSent: Long = 0L,
    val errorMessage: String? = null,
)

sealed interface ExportUiState {
    data object Idle : ExportUiState
    data class ExportingMp4(val progressPercent: Int) : ExportUiState
    data class SuccessMp4(val savedLabel: String, val outputUriString: String) : ExportUiState
    data class SuccessSrt(val savedLabel: String, val srtUriString: String) : ExportUiState
    data class Error(val message: String) : ExportUiState
}

sealed interface OfflinePackState {
    data object Unknown : OfflinePackState
    data object NotDownloaded : OfflinePackState
    data object Downloading : OfflinePackState
    data object Ready : OfflinePackState
    data class Error(val message: String) : OfflinePackState
}

sealed interface RetranslateUiState {
    data object Idle : RetranslateUiState
    data class Translating(val progressPercent: Int) : RetranslateUiState
    data class Error(val message: String) : RetranslateUiState
}

data class VideoMetadataInfo(
    val uriString: String,
    val title: String,
    val durationMs: Long,
    val fileSizeBytes: Long,
    val width: Int,
    val height: Int,
    val hasAudioTrack: Boolean,
)

data class WordTimestamp(
    val word: String,
    val startMs: Long,
    val endMs: Long,
    val isUtteranceEnd: Boolean = false,
)
