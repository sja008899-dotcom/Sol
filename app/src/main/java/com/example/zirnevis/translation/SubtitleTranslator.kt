package com.example.zirnevis.translation

import android.util.Log
import com.example.zirnevis.model.SubtitleCue
import com.example.zirnevis.model.TranslationMode
import com.google.firebase.Firebase
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.Schema
import com.google.firebase.ai.type.generationConfig
import com.google.mlkit.common.model.DownloadConditions
import com.google.mlkit.nl.translate.TranslateLanguage
import com.google.mlkit.nl.translate.Translation
import com.google.mlkit.nl.translate.TranslatorOptions
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.json.JSONArray
import org.json.JSONObject

data class TranslationResult(
    val cues: List<SubtitleCue>,
    val textBytesSent: Long,
)

/**
 * Translates ONLY the extracted English subtitle strings into Persian.
 * Video files and audio streams are NEVER accessed or transmitted by this class.
 */
class SubtitleTranslator {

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
            },
        )
    }

    suspend fun translateCues(
        cues: List<SubtitleCue>,
        mode: TranslationMode,
        onProgress: (Float) -> Unit,
    ): TranslationResult {
        if (cues.isEmpty()) return TranslationResult(cues, 0L)
        return when (mode) {
            TranslationMode.GEMINI_TEXT_ONLY -> translateWithGeminiTextOnly(cues, onProgress)
            TranslationMode.OFFLINE_ML_KIT -> translateWithMlKitOffline(cues, onProgress)
        }
    }

    private suspend fun translateWithGeminiTextOnly(
        cues: List<SubtitleCue>,
        onProgress: (Float) -> Unit,
    ): TranslationResult = withContext(Dispatchers.IO) {
        val batchSize = 20
        val batches = cues.chunked(batchSize)
        val translatedMap = HashMap<Int, String>(cues.size)
        var totalBytesSent = 0L

        batches.forEachIndexed { batchIdx, batch ->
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
                append("Translate each English subtitle cue below into concise, natural, conversational Persian suitable for reading on a mobile video screen.\n")
                append("Keep every index exact. Do not omit items. Return valid JSON matching the schema.\n")
                append("Input cues JSON:\n")
                append(inputArray.toString())
            }
            totalBytesSent += prompt.toByteArray(Charsets.UTF_8).size

            val response = try {
                withTimeout(60_000L) {
                    geminiModel.generateContent(prompt)
                }
            } catch (e: TimeoutCancellationException) {
                Log.e(TAG, "Gemini subtitle translation timed out on batch $batchIdx", e)
                throw IllegalStateException("ترجمه متن به دلیل کندی اینترنت بیش از ۶۰ ثانیه طول کشید. لطفاً دوباره امتحان کنید.", e)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Gemini subtitle translation failed on batch $batchIdx", e)
                throw IllegalStateException(
                    "خطا در ترجمه متن (فقط متن ارسال می‌شود): ${e.localizedMessage ?: "اتصال اینترنت یا تنظیمات را بررسی کنید"}",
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
                val fa = item.optString("persian", "").trim()
                if (idx >= 0 && fa.isNotEmpty()) {
                    translatedMap[idx] = fa
                }
            }
            onProgress((batchIdx + 1).toFloat() / batches.size.toFloat())
        }

        val updated = cues.map { cue ->
            cue.copy(persianText = translatedMap[cue.index] ?: cue.englishText)
        }
        TranslationResult(cues = updated, textBytesSent = totalBytesSent)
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

            val updated = ArrayList<SubtitleCue>(cues.size)
            cues.forEachIndexed { idx, cue ->
                val fa = suspendCancellableCoroutine<String> { cont ->
                    translator.translate(cue.englishText)
                        .addOnSuccessListener { result -> if (cont.isActive) cont.resume(result) }
                        .addOnFailureListener { ex -> if (cont.isActive) cont.resumeWithException(ex) }
                }
                updated.add(cue.copy(persianText = fa.trim().ifBlank { cue.englishText }))
                onProgress((idx + 1).toFloat() / cues.size.toFloat())
            }
            TranslationResult(cues = updated, textBytesSent = 0L)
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
    }
}
