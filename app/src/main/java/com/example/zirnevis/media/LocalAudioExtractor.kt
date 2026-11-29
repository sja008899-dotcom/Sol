package com.example.zirnevis.media

import android.content.Context
import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.coroutines.coroutineContext
import kotlinx.coroutines.ensureActive

/**
 * Decodes ONLY the audio track from a local gallery video Uri directly into
 * 16kHz Mono 16-bit PCM chunks on-device. Zero video frames are read or buffered,
 * and memory stays bounded (< 1 MB) even for 10+ minute videos on Samsung Galaxy A12.
 */
object LocalAudioExtractor {

    private const val TARGET_SAMPLE_RATE = 16_000
    private const val DECODE_TIMEOUT_US = 10_000L
    private const val CHUNK_SHORTS = 2_048

    suspend fun extract16kMonoPcm(
        context: Context,
        videoUri: Uri,
        totalDurationMs: Long,
        onPcmChunk: (pcmBytes: ByteArray, validBytes: Int, progressFraction: Float) -> Unit,
    ) {
        val extractor = MediaExtractor()
        var codec: MediaCodec? = null
        try {
            extractor.setDataSource(context, videoUri, null)
            var audioTrackIndex = -1
            var audioFormat: MediaFormat? = null
            for (i in 0 until extractor.trackCount) {
                val format = extractor.getTrackFormat(i)
                val mime = format.getString(MediaFormat.KEY_MIME).orEmpty()
                if (mime.startsWith("audio/")) {
                    audioTrackIndex = i
                    audioFormat = format
                    break
                }
            }
            if (audioTrackIndex < 0 || audioFormat == null) {
                throw IllegalStateException("این ویدئو مسیر صوتی قابل استخراج ندارد.")
            }

            extractor.selectTrack(audioTrackIndex)
            val mime = audioFormat.getString(MediaFormat.KEY_MIME)
                ?: throw IllegalStateException("فرمت صوتی ویدئو مشخص نیست.")
            var sourceSampleRate = if (audioFormat.containsKey(MediaFormat.KEY_SAMPLE_RATE)) {
                audioFormat.getInteger(MediaFormat.KEY_SAMPLE_RATE)
            } else {
                44_100
            }
            var sourceChannels = if (audioFormat.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) {
                audioFormat.getInteger(MediaFormat.KEY_CHANNEL_COUNT).coerceAtLeast(1)
            } else {
                1
            }
            var pcmEncoding = if (audioFormat.containsKey(MediaFormat.KEY_PCM_ENCODING)) {
                audioFormat.getInteger(MediaFormat.KEY_PCM_ENCODING)
            } else {
                AudioFormat.ENCODING_PCM_16BIT
            }

            codec = MediaCodec.createDecoderByType(mime)
            codec.configure(audioFormat, null, null, 0)
            codec.start()

            val bufferInfo = MediaCodec.BufferInfo()
            var inputDone = false
            var outputDone = false
            val resampler = StreamingLinearResampler(
                targetSampleRate = TARGET_SAMPLE_RATE,
                chunkShorts = CHUNK_SHORTS,
                onChunk = { chunkShorts, count, ptsUs ->
                    val bytes = ByteArray(count * 2)
                    ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()
                        .put(chunkShorts, 0, count)
                    val progress = if (totalDurationMs > 0L) {
                        ((ptsUs / 1_000f) / totalDurationMs.toFloat()).coerceIn(0f, 1f)
                    } else {
                        0.5f
                    }
                    onPcmChunk(bytes, bytes.size, progress)
                },
            )

            var lastPtsUs = 0L
            while (!outputDone) {
                coroutineContext.ensureActive()

                if (!inputDone) {
                    val inIndex = codec.dequeueInputBuffer(DECODE_TIMEOUT_US)
                    if (inIndex >= 0) {
                        val inputBuffer = codec.getInputBuffer(inIndex)
                        if (inputBuffer != null) {
                            val sampleSize = extractor.readSampleData(inputBuffer, 0)
                            if (sampleSize < 0) {
                                codec.queueInputBuffer(
                                    inIndex,
                                    0,
                                    0,
                                    0L,
                                    MediaCodec.BUFFER_FLAG_END_OF_STREAM,
                                )
                                inputDone = true
                            } else {
                                val ptsUs = extractor.sampleTime.coerceAtLeast(0L)
                                codec.queueInputBuffer(inIndex, 0, sampleSize, ptsUs, 0)
                                extractor.advance()
                            }
                        }
                    }
                }

                val outIndex = codec.dequeueOutputBuffer(bufferInfo, DECODE_TIMEOUT_US)
                when {
                    outIndex == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        val outFmt = codec.outputFormat
                        if (outFmt.containsKey(MediaFormat.KEY_SAMPLE_RATE)) {
                            sourceSampleRate = outFmt.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                        }
                        if (outFmt.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) {
                            sourceChannels = outFmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT).coerceAtLeast(1)
                        }
                        if (outFmt.containsKey(MediaFormat.KEY_PCM_ENCODING)) {
                            pcmEncoding = outFmt.getInteger(MediaFormat.KEY_PCM_ENCODING)
                        }
                    }

                    outIndex >= 0 -> {
                        val outBuffer = codec.getOutputBuffer(outIndex)
                        if (outBuffer != null && bufferInfo.size > 0) {
                            outBuffer.position(bufferInfo.offset)
                            outBuffer.limit(bufferInfo.offset + bufferInfo.size)
                            lastPtsUs = bufferInfo.presentationTimeUs.coerceAtLeast(lastPtsUs)
                            resampler.pushEncodedBuffer(
                                buffer = outBuffer,
                                sourceSampleRate = sourceSampleRate,
                                channels = sourceChannels,
                                pcmEncoding = pcmEncoding,
                                ptsUs = lastPtsUs,
                            )
                        }
                        codec.releaseOutputBuffer(outIndex, false)
                        if ((bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                            outputDone = true
                        }
                    }
                }
            }
            resampler.flush(lastPtsUs)
        } finally {
            runCatching { codec?.stop() }
            runCatching { codec?.release() }
            runCatching { extractor.release() }
        }
    }

    private class StreamingLinearResampler(
        private val targetSampleRate: Int,
        private val chunkShorts: Int,
        private val onChunk: (ShortArray, Int, Long) -> Unit,
    ) {
        private val outBuf = ShortArray(chunkShorts)
        private var outPos = 0
        private var phase = 0.0
        private var prevMono = 0f
        private var hasPrev = false

        fun pushEncodedBuffer(
            buffer: ByteBuffer,
            sourceSampleRate: Int,
            channels: Int,
            pcmEncoding: Int,
            ptsUs: Long,
        ) {
            val ordered = buffer.slice().order(ByteOrder.LITTLE_ENDIAN)
            val step = sourceSampleRate.toDouble() / targetSampleRate.toDouble()

            val monoSamples: FloatArray = when (pcmEncoding) {
                AudioFormat.ENCODING_PCM_FLOAT -> {
                    val floats = ordered.asFloatBuffer()
                    val frameCount = floats.remaining() / channels
                    FloatArray(frameCount) { frameIdx ->
                        var sum = 0f
                        for (c in 0 until channels) {
                            sum += floats.get(frameIdx * channels + c).coerceIn(-1f, 1f)
                        }
                        (sum / channels) * 32767f
                    }
                }

                else -> {
                    val shorts = ordered.asShortBuffer()
                    val frameCount = shorts.remaining() / channels
                    FloatArray(frameCount) { frameIdx ->
                        var sum = 0f
                        for (c in 0 until channels) {
                            sum += shorts.get(frameIdx * channels + c).toFloat()
                        }
                        sum / channels
                    }
                }
            }

            if (monoSamples.isEmpty()) return
            if (!hasPrev) {
                prevMono = monoSamples[0]
                hasPrev = true
            }

            if (sourceSampleRate == targetSampleRate) {
                for (s in monoSamples) {
                    emitSample(s.toInt().coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort(), ptsUs)
                }
                prevMono = monoSamples.last()
                return
            }

            val total = monoSamples.size
            var idx = phase
            while (idx < total) {
                val base = idx.toInt()
                val frac = (idx - base).toFloat()
                val s0 = if (base == 0) prevMono else monoSamples[base - 1]
                val s1 = monoSamples[base]
                val interp = s0 + (s1 - s0) * frac
                emitSample(
                    interp.toInt().coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort(),
                    ptsUs,
                )
                idx += step
            }
            phase = idx - total
            prevMono = monoSamples.last()
        }

        private fun emitSample(sample: Short, ptsUs: Long) {
            outBuf[outPos++] = sample
            if (outPos >= chunkShorts) {
                onChunk(outBuf, outPos, ptsUs)
                outPos = 0
            }
        }

        fun flush(ptsUs: Long) {
            if (outPos > 0) {
                onChunk(outBuf, outPos, ptsUs)
                outPos = 0
            }
        }
    }
}
