package com.example.zirnevis.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.zirnevis.model.AppPreferencesState
import com.example.zirnevis.model.SubtitleProject
import com.example.zirnevis.model.SubtitleStyleConfig
import com.example.zirnevis.model.TranslationMode
import com.example.zirnevis.model.VoskModelProfile
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "zirnevis_prefs")

class ProjectStore(private val context: Context) {

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    private val projectsDir: File by lazy {
        File(context.filesDir, "projects").apply { mkdirs() }
    }

    private val _projects = MutableStateFlow<List<SubtitleProject>>(emptyList())
    val projects: StateFlow<List<SubtitleProject>> = _projects.asStateFlow()

    private object Keys {
        val DARK_THEME = booleanPreferencesKey("dark_theme")
        val TRANSLATION_MODE = stringPreferencesKey("translation_mode")
        val SPEECH_MODEL_PROFILE = stringPreferencesKey("speech_model_profile")
        val FONT_SIZE_SP = floatPreferencesKey("font_size_sp")
        val BG_ALPHA = floatPreferencesKey("bg_alpha")
        val SHOW_ENGLISH = booleanPreferencesKey("show_english")
        val USE_AMBER = booleanPreferencesKey("use_amber")
    }

    val preferencesFlow: Flow<AppPreferencesState> = context.dataStore.data.map { prefs ->
        val modeName = prefs[Keys.TRANSLATION_MODE]
        val mode = TranslationMode.entries.firstOrNull { it.name == modeName }
            ?: TranslationMode.GEMINI_TEXT_ONLY
        val profileName = prefs[Keys.SPEECH_MODEL_PROFILE]
        val speechProfile = VoskModelProfile.entries.firstOrNull { it.name == profileName }
            ?: VoskModelProfile.FAST_SMALL
        AppPreferencesState(
            darkTheme = prefs[Keys.DARK_THEME] ?: true,
            translationMode = mode,
            speechModelProfile = speechProfile,
            styleConfig = SubtitleStyleConfig(
                fontSizeSp = prefs[Keys.FONT_SIZE_SP] ?: 18f,
                backgroundAlpha = prefs[Keys.BG_ALPHA] ?: 0.72f,
                showEnglishAlongside = prefs[Keys.SHOW_ENGLISH] ?: false,
                useAmberText = prefs[Keys.USE_AMBER] ?: false,
            ),
        )
    }

    suspend fun getPreferencesSnapshot(): AppPreferencesState = preferencesFlow.first()

    suspend fun setDarkTheme(enabled: Boolean) {
        context.dataStore.edit { it[Keys.DARK_THEME] = enabled }
    }

    suspend fun setTranslationMode(mode: TranslationMode) {
        context.dataStore.edit { it[Keys.TRANSLATION_MODE] = mode.name }
    }

    suspend fun setSpeechModelProfile(profile: VoskModelProfile) {
        context.dataStore.edit { it[Keys.SPEECH_MODEL_PROFILE] = profile.name }
    }

    suspend fun updateStyleConfig(style: SubtitleStyleConfig) {
        context.dataStore.edit {
            it[Keys.FONT_SIZE_SP] = style.fontSizeSp
            it[Keys.BG_ALPHA] = style.backgroundAlpha
            it[Keys.SHOW_ENGLISH] = style.showEnglishAlongside
            it[Keys.USE_AMBER] = style.useAmberText
        }
    }

    suspend fun loadProjects() = withContext(Dispatchers.IO) {
        val loaded = projectsDir.listFiles { file -> file.extension == "json" }
            ?.mapNotNull { file ->
                runCatching { json.decodeFromString<SubtitleProject>(file.readText()) }.getOrNull()
            }
            ?.sortedByDescending { it.createdAtMs }
            ?: emptyList()
        _projects.value = loaded
    }

    suspend fun saveProject(project: SubtitleProject) = withContext(Dispatchers.IO) {
        val target = File(projectsDir, "${project.id}.json")
        target.writeText(json.encodeToString(project))
        loadProjects()
    }

    suspend fun getProject(id: String): SubtitleProject? = withContext(Dispatchers.IO) {
        _projects.value.firstOrNull { it.id == id } ?: run {
            val file = File(projectsDir, "$id.json")
            if (file.exists()) {
                runCatching { json.decodeFromString<SubtitleProject>(file.readText()) }.getOrNull()
            } else {
                null
            }
        }
    }

    suspend fun deleteProject(id: String) = withContext(Dispatchers.IO) {
        File(projectsDir, "$id.json").delete()
        loadProjects()
    }
}
