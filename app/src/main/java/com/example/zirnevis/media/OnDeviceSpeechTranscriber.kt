package com.example.zirnevis.media

import android.app.ActivityManager
import android.content.Context
import android.net.Uri
import com.example.zirnevis.model.SrtFormatter
import com.example.zirnevis.model.SubtitleCue
import com.example.zirnevis.model.VoskModelProfile
import com.example.zirnevis.model.WordTimestamp
import java.io.File
import java.io.RandomAccessFile
import java.util.concurrent.atomic.AtomicLong
import kotlin.coroutines.coroutineContext
import kotlin.math.abs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONObject
import org.vosk.Model
import org.vosk.Recognizer

/**
 * High-speed, 100% on-device English speech-to-text engine using multi-core parallel Vosk
 * recognition over silence-trimmed, gain-normalized 16kHz Mono PCM.
 * Zero video or audio bytes ever leave the device.
 */
class OnDeviceSpeechTranscriber(
    private val context: Context,
    private val modelManager: VoskModelManager,
) {

    private data class SpeechSpan(
        val startSample: Long,
        val endSample: Long,
    ) {
        val sampleCount: Long get() = (endSample - startSample).coerceAtLeast(0L)
    }

    private data class VadScanResult(
        val spans: List<SpeechSpan>,
        val windowMeans: FloatArray,
        val gainMultiplier: Float,
    )

    suspend fun transcribeVideoOnDevice(
        videoUri: Uri,
        durationMs: Long,
        onAudioStageProgress: (Float) -> Unit,
        onTranscribeProgress: (Float) -> Unit,
    ): List<SubtitleCue> = withContext(Dispatchers.IO) {
        if (!modelManager.isModelInstalled()) {
            throw IllegalStateException("مدل تشخیص گفتار انگلیسی هنوز دانلود نشده است.")
        }

        val tempPcm = File(context.cacheDir, "asr_16k_${System.currentTimeMillis()}.pcm")
        var model: Model? = null

        try {
            onAudioStageProgress(0f)
            val totalSamples = LocalAudioExtractor.extract16kMonoPcmToFile(
                context = context,
                videoUri = videoUri,
                totalDurationMs = durationMs,
                outputFile = tempPcm,
                onProgress = onAudioStageProgress,
            )

            if (totalSamples <= 0L || !tempPcm.exists() || tempPcm.length() <= 0L) {
                return@withContext emptyList()
            }

            coroutineContext.ensureActive()
            val vadResult = scanSpeechSpansAndGain(tempPcm, totalSamples)
            val workerCount = determineWorkerCount(totalActiveSamples = vadResult.spans.sumOf { it.sampleCount })
            val balancedSpans = splitSpansAtQuietPoints(
                spans = vadResult.spans,
                windowMeans = vadResult.windowMeans,
                targetPartitions = workerCount,
            )
            val workerBuckets = distributeSpansToWorkers(balancedSpans, workerCount)
            val totalSamplesToTranscribe = balancedSpans.sumOf { it.sampleCount }.coerceAtLeast(1L)

            model = Model(modelManager.modelDir.absolutePath)
            val activeModel = model

            val processedSamples = AtomicLong(0L)
            val progressMutex = Mutex()
            var lastReported = -1f
            onTranscribeProgress(0f)

            val allWords: List<WordTimestamp> = coroutineScope {
                workerBuckets.filter { it.isNotEmpty() }.map { bucket ->
                    async(Dispatchers.Default) {
                        transcribeWorkerBucket(
                            pcmFile = tempPcm,
                            model = activeModel,
                            spans = bucket,
                            gainMultiplier = vadResult.gainMultiplier,
                            onChunkDone = { chunkSamples ->
                                val done = processedSamples.addAndGet(chunkSamples)
                                val frac = (done.toFloat() / totalSamplesToTranscribe.toFloat()).coerceIn(0f, 0.99f)
                                if (frac - lastReported >= 0.02f) {
                                    progressMutex.withLock {
                                        if (frac - lastReported >= 0.02f) {
                                            lastReported = frac
                                            onTranscribeProgress(frac)
                                        }
                                    }
                                }
                            },
                        )
                    }
                }.awaitAll().flatten()
            }

            coroutineContext.ensureActive()
            onTranscribeProgress(1f)
            SrtFormatter.segmentWordsToCues(allWords, durationMs)
        } finally {
            runCatching { model?.close() }
            runCatching { tempPcm.delete() }
        }
    }

    private suspend fun transcribeWorkerBucket(
        pcmFile: File,
        model: Model,
        spans: List<SpeechSpan>,
        gainMultiplier: Float,
        onChunkDone: suspend (Long) -> Unit,
    ): List<WordTimestamp> {
        val outWords = mutableListOf<WordTimestamp>()
        val byteBuf = ByteArray(CHUNK_SHORTS * 2)
        val shortBuf = ShortArray(CHUNK_SHORTS)
        val applyGain = gainMultiplier > 1.08f

        RandomAccessFile(pcmFile, "r").use { raf ->
            for (span in spans) {
                coroutineContext.ensureActive()
                val offsetMs = (span.startSample * 1_000L) / SAMPLE_RATE
                val recognizer = Recognizer(model, SAMPLE_RATE.toFloat()).apply {
                    setWords(true)
                }
                try {
                    raf.seek(span.startSample * 2L)
                    var remainingSamples = span.sampleCount
                    while (remainingSamples > 0L) {
                        coroutineContext.ensureActive()
                        val toReadSamples = minOf(remainingSamples, CHUNK_SHORTS.toLong()).toInt()
                        val toReadBytes = toReadSamples * 2
                        val actualBytes = readFullyUpTo(raf, byteBuf, toReadBytes)
                        if (actualBytes <= 1) break
                        val validSamples = actualBytes / 2

                        for (i in 0 until validSamples) {
                            val lo = byteBuf[i * 2].toInt() and 0xFF
                            val hi = byteBuf[i * 2 + 1].toInt()
                            val sample = ((hi shl 8) or lo).toShort()
                            shortBuf[i] = if (applyGain) {
                                (sample * gainMultiplier)
                                    .toInt()
                                    .coerceIn(-32_767, 32_767)
                                    .toShort()
                            } else {
                                sample
                            }
                        }

                        if (recognizer.acceptWaveForm(shortBuf, validSamples)) {
                            parseWordsInto(recognizer.result, offsetMs, outWords)
                        }
                        remainingSamples -= validSamples
                        onChunkDone(validSamples.toLong())
                    }
                    parseWordsInto(recognizer.finalResult, offsetMs, outWords)
                } finally {
                    runCatching { recognizer.close() }
                }
            }
        }
        return outWords
    }

    private fun readFullyUpTo(raf: RandomAccessFile, dest: ByteArray, length: Int): Int {
        var total = 0
        while (total < length) {
            val n = raf.read(dest, total, length - total)
            if (n < 0) break
            total += n
        }
        return total
    }

    /**
     * Scans the extracted 16kHz Mono PCM in 50ms windows to measure speech energy,
     * compute an adaptive gain multiplier for quiet videos, and drop long dead silence
     * (> 1.2s) so Kaldi only processes actual speech.
     */
    private fun scanSpeechSpansAndGain(
        pcmFile: File,
        totalSamples: Long,
    ): VadScanResult {
        val numWindows = ((totalSamples + WINDOW_SAMPLES - 1) / WINDOW_SAMPLES).toInt().coerceAtLeast(1)
        val windowMeans = FloatArray(numWindows)
        val buf = ByteArray(WINDOW_SAMPLES * 2)

        RandomAccessFile(pcmFile, "r").use { raf ->
            for (w in 0 until numWindows) {
                val n = raf.read(buf)
                if (n <= 1) break
                val count = n / 2
                var sumAbs = 0L
                for (i in 0 until count) {
                    val lo = buf[i * 2].toInt() and 0xFF
                    val hi = buf[i * 2 + 1].toInt()
                    val s = (hi shl 8) or lo
                    sumAbs += abs(s)
                }
                windowMeans[w] = sumAbs.toFloat() / count.toFloat()
            }
        }

        val sortedMeans = windowMeans.copyOf().apply { sort() }
        val p92Level = sortedMeans[((sortedMeans.size - 1) * 0.92f).toInt().coerceIn(0, sortedMeans.lastIndex)]
        val gainMultiplier = if (p92Level in 80f..2_600f) {
            (3_100f / p92Level).coerceIn(1.0f, 4.2f)
        } else {
            1.0f
        }

        val activeThreshold = (p92Level * 0.025f).coerceIn(18f, 65f)
        val activeFlags = BooleanArray(numWindows) { idx -> windowMeans[idx] >= activeThreshold }

        // Pad active speech windows (300ms pre, 400ms post)
        val padded = BooleanArray(numWindows)
        for (i in 0 until numWindows) {
            if (activeFlags[i]) {
                val from = (i - PRE_PAD_WINDOWS).coerceAtLeast(0)
                val to = (i + POST_PAD_WINDOWS).coerceAtMost(numWindows - 1)
                for (j in from..to) padded[j] = true
            }
        }

        // Bridge short pauses <= 1.2s so natural phrasing isn't fragmented
        var lastTrue = -1
        for (i in 0 until numWindows) {
            if (padded[i]) {
                if (lastTrue >= 0 && (i - lastTrue) <= MAX_BRIDGE_WINDOWS) {
                    for (j in (lastTrue + 1) until i) padded[j] = true
                }
                lastTrue = i
            }
        }

        val spans = mutableListOf<SpeechSpan>()
        var spanStartWindow = -1
        for (i in 0 until numWindows) {
            if (padded[i] && spanStartWindow < 0) {
                spanStartWindow = i
            } else if (!padded[i] && spanStartWindow >= 0) {
                val startS = spanStartWindow.toLong() * WINDOW_SAMPLES
                val endS = (i.toLong() * WINDOW_SAMPLES).coerceAtMost(totalSamples)
                if (endS > startS) spans.add(SpeechSpan(startS, endS))
                spanStartWindow = -1
            }
        }
        if (spanStartWindow >= 0) {
            val startS = spanStartWindow.toLong() * WINDOW_SAMPLES
            if (totalSamples > startS) spans.add(SpeechSpan(startS, totalSamples))
        }

        if (spans.isEmpty()) {
            spans.add(SpeechSpan(0L, totalSamples))
        }

        return VadScanResult(
            spans = spans,
            windowMeans = windowMeans,
            gainMultiplier = gainMultiplier,
        )
    }

    /**
     * Ensures long continuous speech spans are cleanly split at the quietest local window
     * so all parallel workers stay busy without ever slicing a spoken word in half.
     */
    private fun splitSpansAtQuietPoints(
        spans: List<SpeechSpan>,
        windowMeans: FloatArray,
        targetPartitions: Int,
    ): List<SpeechSpan> {
        if (targetPartitions <= 1) return spans
        val totalActive = spans.sumOf { it.sampleCount }
        val maxSpanSamples = (totalActive / targetPartitions).coerceAtLeast(SAMPLE_RATE * 20L)

        val result = mutableListOf<SpeechSpan>()
        for (span in spans) {
            if (span.sampleCount <= maxSpanSamples + (SAMPLE_RATE * 10L)) {
                result.add(span)
                continue
            }
            val subCount = ((span.sampleCount + maxSpanSamples - 1) / maxSpanSamples).toInt().coerceAtLeast(2)
            var cursorStart = span.startSample
            val approxStep = span.sampleCount / subCount

            for (part in 1 until subCount) {
                val idealSample = span.startSample + part * approxStep
                val idealWindow = (idealSample / WINDOW_SAMPLES).toInt()
                val searchRadius = QUIET_SEARCH_RADIUS_WINDOWS
                val minWin = ((cursorStart / WINDOW_SAMPLES).toInt() + 10)
                    .coerceAtLeast(idealWindow - searchRadius)
                val maxWin = ((span.endSample / WINDOW_SAMPLES).toInt() - 10)
                    .coerceAtMost(idealWindow + searchRadius)
                    .coerceAtMost(windowMeans.lastIndex)

                var quietestWin = idealWindow.coerceIn(0, windowMeans.lastIndex)
                if (minWin <= maxWin) {
                    var bestEnergy = Float.MAX_VALUE
                    for (w in minWin..maxWin) {
                        if (windowMeans[w] < bestEnergy) {
                            bestEnergy = windowMeans[w]
                            quietestWin = w
                        }
                    }
                }
                val splitSample = (quietestWin.toLong() * WINDOW_SAMPLES)
                    .coerceIn(cursorStart + SAMPLE_RATE * 2L, span.endSample - SAMPLE_RATE * 2L)
                result.add(SpeechSpan(cursorStart, splitSample))
                cursorStart = splitSample
            }
            if (span.endSample > cursorStart) {
                result.add(SpeechSpan(cursorStart, span.endSample))
            }
        }
        return result
    }

    private fun distributeSpansToWorkers(
        spans: List<SpeechSpan>,
        workerCount: Int,
    ): List<List<SpeechSpan>> {
        if (workerCount <= 1 || spans.size <= 1) return listOf(spans)
        val buckets = List(workerCount) { mutableListOf<SpeechSpan>() }
        val bucketLoads = LongArray(workerCount)
        for (span in spans) {
            var lightestIdx = 0
            for (i in 1 until workerCount) {
                if (bucketLoads[i] < bucketLoads[lightestIdx]) {
                    lightestIdx = i
                }
            }
            buckets[lightestIdx].add(span)
            bucketLoads[lightestIdx] += span.sampleCount
        }
        return buckets.map { list -> list.sortedBy { it.startSample } }
    }

    private fun determineWorkerCount(totalActiveSamples: Long): Int {
        if (totalActiveSamples < SAMPLE_RATE * 25L) return 1
        val cores = Runtime.getRuntime().availableProcessors().coerceAtLeast(2)
        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
        val memInfo = ActivityManager.MemoryInfo()
        am?.getMemoryInfo(memInfo)
        val availMb = memInfo.availMem / (1024L * 1024L)

        if (modelManager.activeProfile == VoskModelProfile.ACCURATE_LGRAPH) {
            return if (cores >= 4 && (availMb == 0L || availMb >= 950L)) 2 else 1
        }
        return when {
            cores >= 6 && (availMb == 0L || availMb >= 850L) -> 4
            cores >= 4 && (availMb == 0L || availMb >= 500L) -> 3
            else -> 2
        }
    }

    private fun parseWordsInto(
        jsonText: String?,
        spanOffsetMs: Long,
        out: MutableList<WordTimestamp>,
    ) {
        if (jsonText.isNullOrBlank()) return
        runCatching {
            val root = JSONObject(jsonText)
            val resultArr = root.optJSONArray("result") ?: return
            val len = resultArr.length()
            for (i in 0 until len) {
                val obj = resultArr.optJSONObject(i) ?: continue
                val word = obj.optString("word").trim()
                if (word.isNotEmpty()) {
                    val startMs = spanOffsetMs + (obj.optDouble("start", 0.0) * 1000.0).toLong()
                    val endMs = spanOffsetMs + (obj.optDouble("end", 0.0) * 1000.0).toLong()
                    out.add(
                        WordTimestamp(
                            word = word,
                            startMs = startMs,
                            endMs = maxOf(endMs, startMs + 120L),
                            isUtteranceEnd = (i == len - 1),
                        ),
                    )
                }
            }
        }
    }

    companion object {
        private const val SAMPLE_RATE = LocalAudioExtractor.TARGET_SAMPLE_RATE
        private const val CHUNK_SHORTS = 16_384 // ~1.024s per JNI call
        private const val WINDOW_SAMPLES = 800 // 50ms VAD window at 16kHz
        private const val PRE_PAD_WINDOWS = 6 // 300ms
        private const val POST_PAD_WINDOWS = 10 // 500ms
        private const val MAX_BRIDGE_WINDOWS = 24 // 1.2s
        private const val QUIET_SEARCH_RADIUS_WINDOWS = 80 // +/- 4 seconds
    }
}
