package com.example.zirnevis.media

import android.content.Context
import android.net.Uri
import com.example.zirnevis.model.SrtFormatter
import com.example.zirnevis.model.SubtitleCue
import com.example.zirnevis.model.WordTimestamp
import kotlin.coroutines.coroutineContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import org.json.JSONObject
import org.vosk.Model
import org.vosk.Recognizer

/**
 * Performs 100% on-device English speech-to-text on extracted PCM audio chunks
 * using Vosk, returning word-aligned subtitle cues without sending audio or video
 * outside the device.
 */
class OnDeviceSpeechTranscriber(
    private val context: Context,
    private val modelManager: VoskModelManager,
) {

    suspend fun transcribeVideoOnDevice(
        videoUri: Uri,
        durationMs: Long,
        onAudioStageStarted: () -> Unit,
        onTranscribeProgress: (Float) -> Unit,
    ): List<SubtitleCue> = withContext(Dispatchers.IO) {
        if (!modelManager.isModelInstalled()) {
            throw IllegalStateException("مدل تشخیص گفتار انگلیسی هنوز دانلود نشده است.")
        }

        val words = mutableListOf<WordTimestamp>()
        var model: Model? = null
        var recognizer: Recognizer? = null

        try {
            model = Model(modelManager.modelDir.absolutePath)
            recognizer = Recognizer(model, 16_000f).apply {
                setWords(true)
            }

            onAudioStageStarted()
            var lastReported = -1f

            LocalAudioExtractor.extract16kMonoPcm(
                context = context,
                videoUri = videoUri,
                totalDurationMs = durationMs,
            ) { pcmBytes, validBytes, progressFraction ->
                if (validBytes > 0) {
                    val finalized = recognizer.acceptWaveForm(pcmBytes, validBytes)
                    if (finalized) {
                        parseWordsInto(recognizer.result, words)
                    }
                }
                if (progressFraction - lastReported >= 0.02f || progressFraction >= 0.99f) {
                    lastReported = progressFraction
                    onTranscribeProgress(progressFraction)
                }
            }

            coroutineContext.ensureActive()
            parseWordsInto(recognizer.finalResult, words)
            onTranscribeProgress(1f)

            SrtFormatter.segmentWordsToCues(words, durationMs)
        } finally {
            runCatching { recognizer?.close() }
            runCatching { model?.close() }
        }
    }

    private fun parseWordsInto(jsonText: String?, out: MutableList<WordTimestamp>) {
        if (jsonText.isNullOrBlank()) return
        runCatching {
            val root = JSONObject(jsonText)
            val resultArr = root.optJSONArray("result") ?: return
            for (i in 0 until resultArr.length()) {
                val obj = resultArr.optJSONObject(i) ?: continue
                val word = obj.optString("word").trim()
                if (word.isNotEmpty()) {
                    val startMs = (obj.optDouble("start", 0.0) * 1000.0).toLong()
                    val endMs = (obj.optDouble("end", 0.0) * 1000.0).toLong()
                    out.add(
                        WordTimestamp(
                            word = word,
                            startMs = startMs,
                            endMs = maxOf(endMs, startMs + 120L),
                        ),
                    )
                }
            }
        }
    }
}
