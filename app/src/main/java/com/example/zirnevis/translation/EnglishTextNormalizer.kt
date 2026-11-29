package com.example.zirnevis.translation

import com.example.zirnevis.model.SubtitleCue

data class SentenceCueGroup(
    val cues: List<SubtitleCue>,
    val normalizedEnglishSentence: String,
)

/**
 * Cleans raw on-device ASR English output (Vosk), reconstructs full grammatical
 * sentences across split cues so offline NMT (ML Kit) receives complete context,
 * and maps translated Persian sentences cleanly back to subtitle cues.
 */
object EnglishTextNormalizer {

    private val fillerWordRegex = Regex("\\b(uh+|um+|erm+|hmm+)\\b", RegexOption.IGNORE_CASE)
    private val duplicateWordRegex = Regex("\\b([a-zA-Z']+)\\s+\\1\\b", RegexOption.IGNORE_CASE)
    private val whitespaceRegex = Regex("\\s+")

    private val splitApostropheReplacements: List<Pair<Regex, String>> = listOf(
        Regex("\\bi\\s+m\\b", RegexOption.IGNORE_CASE) to "I'm",
        Regex("\\bi\\s+ve\\b", RegexOption.IGNORE_CASE) to "I've",
        Regex("\\bi\\s+ll\\b", RegexOption.IGNORE_CASE) to "I'll",
        Regex("\\bi\\s+d\\b", RegexOption.IGNORE_CASE) to "I'd",
        Regex("\\bdon\\s+t\\b", RegexOption.IGNORE_CASE) to "don't",
        Regex("\\bdoesn\\s+t\\b", RegexOption.IGNORE_CASE) to "doesn't",
        Regex("\\bdidn\\s+t\\b", RegexOption.IGNORE_CASE) to "didn't",
        Regex("\\bcan\\s+t\\b", RegexOption.IGNORE_CASE) to "can't",
        Regex("\\bwon\\s+t\\b", RegexOption.IGNORE_CASE) to "won't",
        Regex("\\bisn\\s+t\\b", RegexOption.IGNORE_CASE) to "isn't",
        Regex("\\baren\\s+t\\b", RegexOption.IGNORE_CASE) to "aren't",
        Regex("\\bwasn\\s+t\\b", RegexOption.IGNORE_CASE) to "wasn't",
        Regex("\\bweren\\s+t\\b", RegexOption.IGNORE_CASE) to "weren't",
        Regex("\\bhaven\\s+t\\b", RegexOption.IGNORE_CASE) to "haven't",
        Regex("\\bhasn\\s+t\\b", RegexOption.IGNORE_CASE) to "hasn't",
        Regex("\\bcouldn\\s+t\\b", RegexOption.IGNORE_CASE) to "couldn't",
        Regex("\\bwouldn\\s+t\\b", RegexOption.IGNORE_CASE) to "wouldn't",
        Regex("\\bshouldn\\s+t\\b", RegexOption.IGNORE_CASE) to "shouldn't",
        Regex("\\bit\\s+s\\b", RegexOption.IGNORE_CASE) to "it's",
        Regex("\\bthat\\s+s\\b", RegexOption.IGNORE_CASE) to "that's",
        Regex("\\bwhat\\s+s\\b", RegexOption.IGNORE_CASE) to "what's",
        Regex("\\bthere\\s+s\\b", RegexOption.IGNORE_CASE) to "there's",
        Regex("\\bhere\\s+s\\b", RegexOption.IGNORE_CASE) to "here's",
        Regex("\\bhe\\s+s\\b", RegexOption.IGNORE_CASE) to "he's",
        Regex("\\bshe\\s+s\\b", RegexOption.IGNORE_CASE) to "she's",
        Regex("\\bwe\\s+re\\b", RegexOption.IGNORE_CASE) to "we're",
        Regex("\\bthey\\s+re\\b", RegexOption.IGNORE_CASE) to "they're",
        Regex("\\byou\\s+re\\b", RegexOption.IGNORE_CASE) to "you're",
        Regex("\\bwe\\s+ve\\b", RegexOption.IGNORE_CASE) to "we've",
        Regex("\\bthey\\s+ve\\b", RegexOption.IGNORE_CASE) to "they've",
        Regex("\\byou\\s+ve\\b", RegexOption.IGNORE_CASE) to "you've",
        Regex("\\bwe\\s+ll\\b", RegexOption.IGNORE_CASE) to "we'll",
        Regex("\\byou\\s+ll\\b", RegexOption.IGNORE_CASE) to "you'll",
        Regex("\\bthey\\s+ll\\b", RegexOption.IGNORE_CASE) to "they'll",
    )

    private val colloquialReplacements: List<Pair<Regex, String>> = listOf(
        Regex("\\bgonna\\b", RegexOption.IGNORE_CASE) to "going to",
        Regex("\\bwanna\\b", RegexOption.IGNORE_CASE) to "want to",
        Regex("\\bgotta\\b", RegexOption.IGNORE_CASE) to "have to",
        Regex("\\bkinda\\b", RegexOption.IGNORE_CASE) to "kind of",
        Regex("\\bsorta\\b", RegexOption.IGNORE_CASE) to "sort of",
        Regex("\\blemme\\b", RegexOption.IGNORE_CASE) to "let me",
        Regex("\\bgimme\\b", RegexOption.IGNORE_CASE) to "give me",
        Regex("\\boutta\\b", RegexOption.IGNORE_CASE) to "out of",
        Regex("\\bdunno\\b", RegexOption.IGNORE_CASE) to "don't know",
        Regex("\\bain't\\b", RegexOption.IGNORE_CASE) to "isn't",
        Regex("\\b(?:'cause|cuz)\\b", RegexOption.IGNORE_CASE) to "because",
        Regex("\\by'?all\\b", RegexOption.IGNORE_CASE) to "you all",
    )

    private val standaloneIRegex = Regex("\\bi(?=('m|'ve|'ll|'d|\\b))")

    private val questionPattern = Regex(
        "^((who|what|where|when|why|how)\\s+(is|are|was|were|do|does|did|can|could|will|would|should|have|has)|" +
            "(do|does|did|can|could|will|would|should|is|are|was|were|have|has)\\s+(you|we|they|he|she|it|this|that|there|i)\\b).*",
        RegexOption.IGNORE_CASE,
    )

    private val persianMiPrefixRegex = Regex("(?<=^|[\\s،؛.!؟])(ن?می)\\s+(?=[آ-ی])")
    private val persianPluralSuffixRegex = Regex("(?<=[آ-ی])\\s+(ها|های|هایی)(?=[\\s،؛.!؟]|$)")
    private val persianPunctSpaceRegex = Regex("\\s+([،؛.!؟])")

    private val persianClauseStarters = setOf(
        "و",
        "که",
        "تا",
        "اما",
        "ولی",
        "چون",
        "پس",
        "اگر",
        "زیرا",
        "وقتی",
        "یا",
        "بنابراین",
    )

    fun cleanAsrEnglishText(
        raw: String,
        addTerminalPunctuation: Boolean = false,
    ): String {
        var text = raw.trim()
        if (text.isEmpty()) return ""

        for ((pattern, replacement) in splitApostropheReplacements) {
            text = pattern.replace(text, replacement)
        }
        for ((pattern, replacement) in colloquialReplacements) {
            text = pattern.replace(text, replacement)
        }

        val withoutFillers = fillerWordRegex.replace(text, " ").replace(whitespaceRegex, " ").trim()
        if (withoutFillers.isNotEmpty()) {
            text = withoutFillers
        }

        // Collapse accidental consecutive duplicate tokens from speech stutters
        var deduped = duplicateWordRegex.replace(text, "$1")
        while (deduped != text) {
            text = deduped
            deduped = duplicateWordRegex.replace(text, "$1")
        }

        text = standaloneIRegex.replace(text, "I")
        text = text.replace(whitespaceRegex, " ").trim()
        if (text.isEmpty()) return ""

        // Capitalize first letter
        val firstChar = text[0]
        if (firstChar.isLowerCase()) {
            text = firstChar.uppercaseChar() + text.substring(1)
        }

        if (addTerminalPunctuation && text.last() !in charArrayOf('.', '?', '!')) {
            text += if (questionPattern.matches(text)) "?" else "."
        }
        return text
    }

    private val danglingEndingWords = setOf(
        "to", "the", "a", "an", "of", "in", "on", "at", "for", "with", "from", "by", "as",
        "and", "but", "or", "so", "because", "if", "when", "while", "that", "which", "who",
        "is", "are", "was", "were", "be", "been", "being", "will", "would", "can", "could",
        "should", "may", "might", "must", "have", "has", "had", "do", "does", "did",
        "my", "your", "his", "her", "its", "our", "their", "this", "these", "those", "into",
    )

    fun endsWithDanglingWord(text: String): Boolean {
        val lastToken = text.trim()
            .trimEnd('.', '?', '!', ',', ';')
            .substringAfterLast(' ')
            .lowercase()
        return lastToken in danglingEndingWords
    }

    /**
     * Groups neighboring cues that belong to the same spoken clause/sentence so offline
     * ML Kit translates grammatically complete English sentences instead of broken fragments.
     */
    fun groupCuesIntoSentences(cues: List<SubtitleCue>): List<SentenceCueGroup> {
        if (cues.isEmpty()) return emptyList()
        val groups = mutableListOf<SentenceCueGroup>()
        val current = mutableListOf<SubtitleCue>()
        var currentLen = 0

        fun lowercaseContinuationStart(piece: String): String {
            if (piece.isEmpty()) return piece
            if (piece == "I" || piece.startsWith("I'")) return piece
            val firstWord = piece.substringBefore(' ').trimEnd('.', '?', '!', ',')
            if (firstWord.length >= 2 && firstWord.all { it.isUpperCase() }) return piece
            return if (piece.length >= 2 && piece[0].isUpperCase() && piece[1].isLowerCase()) {
                piece[0].lowercaseChar() + piece.substring(1)
            } else {
                piece
            }
        }

        fun flush() {
            if (current.isEmpty()) return
            val joined = buildString {
                current.forEachIndexed { idx, item ->
                    val piece = item.englishText.trim()
                    if (piece.isNotEmpty()) {
                        if (isNotEmpty()) append(' ')
                        append(if (idx == 0) piece else lowercaseContinuationStart(piece))
                    }
                }
            }
            groups.add(
                SentenceCueGroup(
                    cues = current.toList(),
                    normalizedEnglishSentence = cleanAsrEnglishText(joined, addTerminalPunctuation = true),
                ),
            )
            current.clear()
            currentLen = 0
        }

        for (cue in cues) {
            if (current.isNotEmpty()) {
                val prev = current.last()
                val gapMs = cue.startMs - prev.endMs
                val prevText = prev.englishText.trim()
                val endsSentence = (prevText.endsWith('.') || prevText.endsWith('?') || prevText.endsWith('!')) &&
                    !endsWithDanglingWord(prevText)
                val hardPause = gapMs >= 750L
                val wouldOverflow = current.size >= 4 || (currentLen + 1 + cue.englishText.length) > 280

                if (endsSentence || hardPause || wouldOverflow) {
                    flush()
                }
            }
            current.add(cue)
            currentLen += (if (currentLen == 0) 0 else 1) + cue.englishText.length
        }
        flush()
        return groups
    }

    /**
     * Maps a full translated Persian sentence cleanly back onto the 1..3 English cues
     * that formed it, preferring natural Persian punctuation/conjunction boundaries.
     */
    fun splitTranslatedPersianAcrossCues(
        persianSentence: String,
        cues: List<SubtitleCue>,
    ): List<String> {
        val cleaned = normalizePersianSubtitle(persianSentence)
        if (cues.size <= 1) return listOf(cleaned)

        val words = cleaned.split(whitespaceRegex).filter { it.isNotEmpty() }
        if (words.isEmpty()) return cues.map { "" }
        if (words.size <= cues.size) {
            return cues.indices.map { idx ->
                if (idx < words.size) words[idx] else words.last()
            }
        }

        val weights = cues.map { cue ->
            cue.englishText.split(whitespaceRegex).count { it.isNotBlank() }.coerceAtLeast(1)
        }
        val totalWeight = weights.sum().coerceAtLeast(1)

        val splitIndices = mutableListOf(0)
        var cumulativeWeight = 0
        for (i in 0 until cues.size - 1) {
            cumulativeWeight += weights[i]
            val prevStart = splitIndices.last()
            val remainingCues = cues.size - 1 - i
            val minSplit = prevStart + 1
            val maxSplit = (words.size - remainingCues).coerceAtLeast(minSplit)
            val ideal = ((cumulativeWeight.toFloat() / totalWeight.toFloat()) * words.size)
                .toInt()
                .coerceIn(minSplit, maxSplit)
            val snapped = snapToPersianClauseBoundary(words, ideal, minSplit, maxSplit)
            splitIndices.add(snapped)
        }
        splitIndices.add(words.size)

        return (0 until cues.size).map { idx ->
            val from = splitIndices[idx]
            val to = splitIndices[idx + 1]
            words.subList(from, to).joinToString(" ").trim()
        }
    }

    private fun snapToPersianClauseBoundary(
        words: List<String>,
        ideal: Int,
        minSplit: Int,
        maxSplit: Int,
    ): Int {
        var bestIdx = ideal
        var bestScore = Int.MIN_VALUE
        val searchFrom = (ideal - 3).coerceAtLeast(minSplit)
        val searchTo = (ideal + 3).coerceAtMost(maxSplit)

        for (candidate in searchFrom..searchTo) {
            val prevWord = words[candidate - 1]
            val nextWord = words[candidate]
            var score = -kotlin.math.abs(candidate - ideal)
            if (prevWord.endsWith('،') || prevWord.endsWith('؛') || prevWord.endsWith('.')) {
                score += 6
            }
            val cleanNext = nextWord.trim('،', '؛', '.', '!', '؟')
            if (cleanNext in persianClauseStarters) {
                score += 4
            }
            if (score > bestScore) {
                bestScore = score
                bestIdx = candidate
            }
        }
        return bestIdx
    }

    fun normalizePersianSubtitle(raw: String): String {
        var text = raw.trim()
            .replace('\u064A', '\u06CC') // Arabic Yeh -> Persian Yeh
            .replace('\u0643', '\u06A9') // Arabic Kaf -> Persian Kaf
            .replace(whitespaceRegex, " ")

        text = persianMiPrefixRegex.replace(text) { m -> "${m.groupValues[1]}\u200C" }
        text = persianPluralSuffixRegex.replace(text) { m -> "\u200C${m.groupValues[1]}" }
        text = persianPunctSpaceRegex.replace(text, "$1")
        return text.trim()
    }
}
