package com.example.zirnevis.model

import com.example.zirnevis.translation.EnglishTextNormalizer
import java.util.Locale
import java.util.UUID

object SrtFormatter {

    private const val MAX_WORDS_PER_CUE = 13
    private const val MAX_CHARS_PER_CUE = 68
    private const val MAX_CUE_DURATION_MS = 5_500L
    private const val MIN_CUE_DURATION_MS = 900L
    private const val PAUSE_SPLIT_THRESHOLD_MS = 550L
    private const val SOFT_PAUSE_SPLIT_MS = 220L

    private val clauseBreakStarters = setOf(
        "and",
        "but",
        "so",
        "because",
        "when",
        "while",
        "if",
        "that",
        "which",
        "then",
        "or",
        "however",
        "although",
    )

    /**
     * Groups word-level timestamps from on-device Vosk ASR into natural, complete
     * subtitle cues suited for 5-10 minute spoken videos without cutting clauses mid-idiom.
     */
    fun segmentWordsToCues(
        words: List<WordTimestamp>,
        totalDurationMs: Long,
    ): List<SubtitleCue> {
        if (words.isEmpty()) return emptyList()

        val sorted = words
            .filter { it.word.isNotBlank() }
            .sortedBy { it.startMs }
        if (sorted.isEmpty()) return emptyList()

        val cues = mutableListOf<SubtitleCue>()
        val currentWords = mutableListOf<WordTimestamp>()
        var currentChars = 0

        fun flushGroup(nextStartMs: Long?, endedSentence: Boolean) {
            if (currentWords.isEmpty()) return
            val start = currentWords.first().startMs.coerceAtLeast(0L)
            val rawEnd = currentWords.last().endMs.coerceAtLeast(start + 350L)
            var end = maxOf(rawEnd, start + MIN_CUE_DURATION_MS)
            if (nextStartMs != null && end > nextStartMs - 40L) {
                end = (nextStartMs - 40L).coerceAtLeast(start + 250L)
            }
            if (totalDurationMs > 0L) {
                end = end.coerceAtMost(totalDurationMs)
            }
            val rawText = currentWords.joinToString(" ") { it.word.trim() }.trim()
            val shouldPunctuate = endedSentence && !EnglishTextNormalizer.endsWithDanglingWord(rawText)
            val text = EnglishTextNormalizer.cleanAsrEnglishText(
                raw = rawText,
                addTerminalPunctuation = shouldPunctuate,
            )
            if (text.isNotEmpty()) {
                cues.add(
                    SubtitleCue(
                        id = UUID.randomUUID().toString(),
                        index = cues.size + 1,
                        startMs = start,
                        endMs = end,
                        englishText = text,
                        persianText = "",
                    ),
                )
            }
            currentWords.clear()
            currentChars = 0
        }

        for (i in sorted.indices) {
            val w = sorted[i]
            if (currentWords.isNotEmpty()) {
                val prev = currentWords.last()
                val gapMs = w.startMs - prev.endMs
                val spanMs = w.endMs - currentWords.first().startMs
                val wouldExceedWords = currentWords.size >= MAX_WORDS_PER_CUE
                val wouldExceedChars = currentChars + 1 + w.word.length > MAX_CHARS_PER_CUE
                val wouldExceedDuration = spanMs > MAX_CUE_DURATION_MS
                val hasRealPause = gapMs >= PAUSE_SPLIT_THRESHOLD_MS
                val hasHardSplit = hasRealPause || prev.isUtteranceEnd
                val cleanWordLower = w.word.trim().lowercase(Locale.US)
                val isClauseBoundary = currentWords.size >= 7 &&
                    (cleanWordLower in clauseBreakStarters || gapMs >= SOFT_PAUSE_SPLIT_MS)

                if (hasHardSplit || isClauseBoundary || wouldExceedWords || wouldExceedChars || wouldExceedDuration) {
                    flushGroup(
                        nextStartMs = w.startMs,
                        endedSentence = hasRealPause,
                    )
                }
            }
            currentWords.add(w)
            currentChars += (if (currentChars == 0) 0 else 1) + w.word.length
        }
        flushGroup(nextStartMs = null, endedSentence = true)
        return cues
    }

    fun formatSrt(
        cues: List<SubtitleCue>,
        offsetMs: Long = 0L,
        includeEnglish: Boolean = false,
    ): String {
        val sb = StringBuilder()
        cues.forEachIndexed { idx, cue ->
            val start = (cue.startMs + offsetMs).coerceAtLeast(0L)
            val end = (cue.endMs + offsetMs).coerceAtLeast(start + 300L)
            sb.append(idx + 1).append('\n')
            sb.append(formatTimestamp(start))
                .append(" --> ")
                .append(formatTimestamp(end))
                .append('\n')
            val primary = cue.persianText.ifBlank { cue.englishText }.trim()
            // Add RLE/PDF embedding marks so Persian punctuation renders cleanly in external players
            sb.append('\u202B').append(primary).append('\u202C')
            if (includeEnglish && cue.englishText.isNotBlank() && cue.persianText.isNotBlank()) {
                sb.append('\n').append(cue.englishText.trim())
            }
            sb.append("\n\n")
        }
        return sb.toString()
    }

    fun formatTimestamp(ms: Long): String {
        val safe = ms.coerceAtLeast(0L)
        val hours = safe / 3_600_000L
        val minutes = (safe % 3_600_000L) / 60_000L
        val seconds = (safe % 60_000L) / 1_000L
        val millis = safe % 1_000L
        return String.format(Locale.US, "%02d:%02d:%02d,%03d", hours, minutes, seconds, millis)
    }

    fun formatReadableDuration(ms: Long): String {
        val safe = ms.coerceAtLeast(0L) / 1_000L
        val hours = safe / 3600L
        val mins = (safe % 3600L) / 60L
        val secs = safe % 60L
        return if (hours > 0L) {
            String.format(Locale.US, "%d:%02d:%02d", hours, mins, secs)
        } else {
            String.format(Locale.US, "%02d:%02d", mins, secs)
        }
    }

    fun formatFileSize(bytes: Long): String {
        if (bytes <= 0L) return "۰ بایت"
        val kb = bytes / 1024.0
        val mb = kb / 1024.0
        val gb = mb / 1024.0
        return when {
            gb >= 1.0 -> String.format(Locale.US, "%.2f GB", gb)
            mb >= 1.0 -> String.format(Locale.US, "%.1f MB", mb)
            kb >= 1.0 -> String.format(Locale.US, "%.1f KB", kb)
            else -> "$bytes B"
        }
    }
}
