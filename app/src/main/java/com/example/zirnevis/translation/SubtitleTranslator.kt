package com.example.zirnevis.translation

import android.content.Context
import android.util.Log
import com.example.zirnevis.model.SubtitleCue
import com.example.zirnevis.model.TranslationMode
import com.google.firebase.Firebase
import com.google.firebase.FirebaseApp
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.Schema
import com.google.firebase.ai.type.ThinkingLevel
import com.google.firebase.ai.type.generationConfig
import com.google.firebase.ai.type.thinkingConfig
import com.google.mlkit.common.model.DownloadConditions
import com.google.mlkit.common.model.RemoteModelManager
import com.google.mlkit.nl.translate.TranslateLanguage
import com.google.mlkit.nl.translate.TranslateRemoteModel
import com.google.mlkit.nl.translate.Translation
import com.google.mlkit.nl.translate.TranslatorOptions
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.json.JSONArray
import org.json.JSONObject

data class TranslationResult(
    val cues: List<SubtitleCue>,
    val textBytesSent: Long,
    val effectiveMode: TranslationMode,
    val usedFallbackNotice: String? = null,
)

/**
 * Translates ONLY the extracted English subtitle strings into Persian.
 * Video files and audio streams are NEVER accessed or transmitted by this class.
 */
class SubtitleTranslator(private val context: Context) {

    fun ensureFirebaseReady(): Boolean {
        if (FirebaseApp.getApps(context).isNotEmpty()) return true
        return runCatching {
            FirebaseApp.initializeApp(context) != null || FirebaseApp.getApps(context).isNotEmpty()
        }.getOrDefault(false)
    }

    private val translationSchema = Schema.obj(
        properties = mapOf(
            "items" to Schema.array(
                items = Schema.obj(
                    properties = mapOf(
                        "index" to Schema.integer(description = "1-based cue index matching the input"),
                        "persian" to Schema.string(description = "Natural, idiomatic Persian subtitle translation"),
                    ),
                ),
                description = "List of translated Persian subtitle entries in order",
            ),
        ),
    )

    private val geminiModel by lazy {
        Firebase.ai.generativeModel(
            modelName = "gemini-3.8-flash",
            generationConfig = generationConfig {
                responseMimeType = "application/json"
                responseSchema = translationSchema
                temperature = 0.2f
                thinkingConfig = thinkingConfig {
                    thinkingLevel = ThinkingLevel.MINIMAL
                }
            },
        )
    }

    suspend fun isOfflinePersianPackDownloaded(): Boolean = withContext(Dispatchers.IO) {
        runCatching {
            val model = TranslateRemoteModel.Builder(TranslateLanguage.PERSIAN).build()
            suspendCancellableCoroutine { cont ->
                RemoteModelManager.getInstance().isModelDownloaded(model)
                    .addOnSuccessListener { downloaded -> if (cont.isActive) cont.resume(downloaded) }
                    .addOnFailureListener { if (cont.isActive) cont.resume(false) }
            }
        }.getOrDefault(false)
    }

    suspend fun downloadOfflinePersianPack(): Result<Unit> = withContext(Dispatchers.IO) {
        try {
            val model = TranslateRemoteModel.Builder(TranslateLanguage.PERSIAN).build()
            val conditions = DownloadConditions.Builder().build()
            suspendCancellableCoroutine<Unit> { cont ->
                RemoteModelManager.getInstance().download(model, conditions)
                    .addOnSuccessListener { if (cont.isActive) cont.resume(Unit) }
                    .addOnFailureListener { ex -> if (cont.isActive) cont.resumeWithException(ex) }
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Failed to download ML Kit Persian language pack", e)
            Result.failure(
                IllegalStateException(
                    "خطا در دانلود بسته زبان فارسی آفلاین: ${e.localizedMessage ?: "اتصال اینترنت را بررسی کنید"}",
                    e,
                ),
            )
        }
    }

    suspend fun translateCues(
        cues: List<SubtitleCue>,
        mode: TranslationMode,
        onProgress: (Float) -> Unit,
    ): TranslationResult {
        if (cues.isEmpty()) return TranslationResult(cues, 0L, mode)
        return when (mode) {
            TranslationMode.GEMINI_TEXT_ONLY -> translateWithGeminiOrFallback(cues, onProgress)
            TranslationMode.OFFLINE_ML_KIT -> translateWithMlKitOffline(cues, onProgress)
        }
    }

    private suspend fun translateWithGeminiOrFallback(
        cues: List<SubtitleCue>,
        onProgress: (Float) -> Unit,
    ): TranslationResult = withContext(Dispatchers.IO) {
        if (!ensureFirebaseReady()) {
            Log.w(TAG, "FirebaseApp not configured in this build; seamlessly falling back to sentence-level ML Kit.")
            val fallback = translateWithMlKitOffline(cues, onProgress)
            return@withContext fallback.copy(
                usedFallbackNotice = "پیکربندی ابری در این بیلد فعال نبود؛ زیرنویس با موتور جمله‌به‌جمله داخلی ترجمه شد.",
            )
        }

        return@withContext try {
            translateWithGeminiTextOnly(cues, onProgress)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Gemini online translation unavailable (${e.message}); falling back to sentence-level ML Kit.", e)
            val fallback = translateWithMlKitOffline(cues, onProgress)
            fallback.copy(
                usedFallbackNotice = "سرویس ابری در دسترس نبود؛ زیرنویس با موتور جمله‌به‌جمله داخلی تکمیل شد.",
            )
        }
    }

    private suspend fun translateWithGeminiTextOnly(
        cues: List<SubtitleCue>,
        onProgress: (Float) -> Unit,
    ): TranslationResult = withContext(Dispatchers.IO) {
        val batchSize = GEMINI_BATCH_SIZE
        val batches = cues.chunked(batchSize)
        val translatedMap = ConcurrentHashMap<Int, String>(cues.size)
        val totalBytesSent = AtomicLong(0L)
        val completedBatches = AtomicInteger(0)
        val concurrencyGate = Semaphore(GEMINI_PARALLEL_BATCHES)

        coroutineScope {
            batches.mapIndexed { batchIdx, batch ->
                async {
                    concurrencyGate.withPermit {
                        val inputArray = JSONArray()
                        batch.forEach { cue ->
                            inputArray.put(
                                JSONObject().apply {
                                    put("index", cue.index)
                                    put("en", cue.englishText)
                                },
                            )
                        }
                        val prompt = buildString {
                            append("You are an expert English-to-Persian (Farsi) subtitle translator.\n")
                            append("The English lines come from on-device speech recognition and may lack punctuation or contain minor phonetic typos across neighboring cues.\n")
                            append("Read neighboring cues together to understand the complete sentence, silently fix minor speech-recognition errors, and translate each cue faithfully into natural, fluent, conversational Persian suitable for mobile video subtitles (with proper Persian ی/ک and half-space نیم‌فاصله) without omitting or softening romantic, adult, or colloquial phrasing.\n")
                            append("Keep every index exact and never omit items. Return valid JSON matching the schema.\n")
                            append("Input cues JSON:\n")
                            append(inputArray.toString())
                        }
                        totalBytesSent.addAndGet(prompt.toByteArray(Charsets.UTF_8).size.toLong())

                        val response = try {
                            withTimeout(60_000L) {
                                geminiModel.generateContent(prompt)
                            }
                        } catch (e: TimeoutCancellationException) {
                            Log.e(TAG, "Gemini subtitle translation timed out on batch $batchIdx", e)
                            throw IllegalStateException(
                                "ترجمه متن به دلیل کندی اینترنت بیش از ۶۰ ثانیه طول کشید.",
                                e,
                            )
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            Log.e(TAG, "Gemini subtitle translation failed on batch $batchIdx", e)
                            throw IllegalStateException(
                                "خطا در ترجمه متن ابری: ${e.localizedMessage ?: "اتصال اینترنت یا App Check"}",
                                e,
                            )
                        }

                        val rawJson = response.text
                            ?: throw IllegalStateException("پاسخ خالی از سرویس ترجمه دریافت شد.")
                        val root = JSONObject(rawJson)
                        val items = root.optJSONArray("items") ?: JSONArray()
                        for (i in 0 until items.length()) {
                            val item = items.optJSONObject(i) ?: continue
                            val idx = item.optInt("index", -1)
                            val fa = EnglishTextNormalizer.normalizePersianSubtitle(item.optString("persian", ""))
                            if (idx >= 0 && fa.isNotEmpty()) {
                                translatedMap[idx] = fa
                            }
                        }
                        val done = completedBatches.incrementAndGet()
                        onProgress(done.toFloat() / batches.size.toFloat())
                    }
                }
            }.awaitAll()
        }

        val updated = cues.map { cue ->
            cue.copy(persianText = translatedMap[cue.index] ?: cue.englishText)
        }
        TranslationResult(
            cues = updated,
            textBytesSent = totalBytesSent.get(),
            effectiveMode = TranslationMode.GEMINI_TEXT_ONLY,
        )
    }

    private suspend fun translateWithMlKitOffline(
        cues: List<SubtitleCue>,
        onProgress: (Float) -> Unit,
    ): TranslationResult = withContext(Dispatchers.IO) {
        val options = TranslatorOptions.Builder()
            .setSourceLanguage(TranslateLanguage.ENGLISH)
            .setTargetLanguage(TranslateLanguage.PERSIAN)
            .build()
        val translator = Translation.getClient(options)
        try {
            val conditions = DownloadConditions.Builder().build()
            suspendCancellableCoroutine<Unit> { cont ->
                translator.downloadModelIfNeeded(conditions)
                    .addOnSuccessListener { if (cont.isActive) cont.resume(Unit) }
                    .addOnFailureListener { ex -> if (cont.isActive) cont.resumeWithException(ex) }
            }

            // Reconstruct complete sentences across split cues so ML Kit translates
            // with full grammatical context instead of broken sentence fragments.
            val sentenceGroups = EnglishTextNormalizer.groupCuesIntoSentences(cues)
            val intimateContextFlags = OfflineTranslationRefiner.computeGroupIntimateContext(sentenceGroups)
            val translatedByCueId = HashMap<String, String>(cues.size)
            val phraseCache = HashMap<String, String>(sentenceGroups.size)

            sentenceGroups.forEachIndexed { groupIdx, group ->
                val hasIntimateContext = intimateContextFlags[groupIdx]
                val directMatch = OfflineTranslationRefiner.tryDirectUncensoredTranslation(
                    englishSentence = group.normalizedEnglishSentence,
                    hasIntimateContext = hasIntimateContext,
                )

                val fullPersian = if (directMatch != null) {
                    directMatch
                } else {
                    val prepared = OfflineTranslationRefiner.prepareForMlKit(
                        englishSentence = group.normalizedEnglishSentence,
                        hasIntimateContext = hasIntimateContext,
                    )
                    val cacheKey = "${hasIntimateContext}_${prepared.rewrittenEnglish}"
                    val rawTranslated = phraseCache[cacheKey] ?: suspendCancellableCoroutine<String> { cont ->
                        translator.translate(prepared.rewrittenEnglish)
                            .addOnSuccessListener { result -> if (cont.isActive) cont.resume(result) }
                            .addOnFailureListener { ex -> if (cont.isActive) cont.resumeWithException(ex) }
                    }.also { phraseCache[cacheKey] = it }

                    OfflineTranslationRefiner.repairMlKitPersian(
                        rawPersian = rawTranslated,
                        flags = prepared.flags,
                    )
                }

                val perCuePersian = EnglishTextNormalizer.splitTranslatedPersianAcrossCues(
                    persianSentence = fullPersian,
                    cues = group.cues,
                )
                group.cues.forEachIndexed { idx, cue ->
                    val mapped = perCuePersian.getOrElse(idx) { "" }.trim()
                    translatedByCueId[cue.id] = mapped.ifBlank { cue.englishText }
                }
                onProgress((groupIdx + 1).toFloat() / sentenceGroups.size.toFloat())
            }

            val updated = cues.map { cue ->
                cue.copy(persianText = translatedByCueId[cue.id] ?: cue.englishText)
            }
            TranslationResult(
                cues = updated,
                textBytesSent = 0L,
                effectiveMode = TranslationMode.OFFLINE_ML_KIT,
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "ML Kit offline translation failed", e)
            throw IllegalStateException(
                "خطا در ترجمه آفلاین ML Kit: ${e.localizedMessage ?: "ابتدا یک‌بار برای دریافت بسته زبان فارسی آنلاین شوید"}",
                e,
            )
        } finally {
            runCatching { translator.close() }
        }
    }

    companion object {
        private const val TAG = "SubtitleTranslator"
        private const val GEMINI_BATCH_SIZE = 45
        private const val GEMINI_PARALLEL_BATCHES = 3
    }
}
