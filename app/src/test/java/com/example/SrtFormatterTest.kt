package com.example

import com.example.zirnevis.model.SrtFormatter
import com.example.zirnevis.model.SubtitleCue
import com.example.zirnevis.model.WordTimestamp
import com.example.zirnevis.translation.EnglishTextNormalizer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SrtFormatterTest {

    @Test
    fun segmentWordsToCues_splitsOnNaturalPauseAndNormalizesEnglish() {
        val words = listOf(
            WordTimestamp("hello", 0L, 400L),
            WordTimestamp("world", 450L, 900L),
            WordTimestamp("welcome", 2_000L, 2_500L),
            WordTimestamp("back", 2_550L, 2_950L),
        )
        val cues = SrtFormatter.segmentWordsToCues(words, totalDurationMs = 10_000L)
        assertEquals(2, cues.size)
        assertEquals("Hello world.", cues[0].englishText)
        assertEquals("Welcome back.", cues[1].englishText)
        assertTrue(cues[0].endMs <= cues[1].startMs)

        val translated = listOf(
            cues[0].copy(persianText = "سلام دنیا"),
            cues[1].copy(persianText = "خوش برگشتی"),
        )
        val srt = SrtFormatter.formatSrt(translated, offsetMs = 0L, includeEnglish = false)
        assertTrue(srt.contains("00:00:00,000 -->"))
        assertTrue(srt.contains("سلام دنیا"))
        assertTrue(srt.contains("خوش برگشتی"))
    }

    @Test
    fun englishNormalizer_cleansContractionsAndGroupsIncompleteClauses() {
        val cleaned = EnglishTextNormalizer.cleanAsrEnglishText(
            raw = "uh i m gonna show you how it works",
            addTerminalPunctuation = true,
        )
        assertEquals("I'm going to show you how it works.", cleaned)

        val cues = listOf(
            SubtitleCue("1", 1, 0L, 2_000L, "I'm going to show you", ""),
            SubtitleCue("2", 2, 2_120L, 4_200L, "how to fix this problem.", ""),
            SubtitleCue("3", 3, 5_400L, 7_000L, "How does it work?", ""),
        )
        val groups = EnglishTextNormalizer.groupCuesIntoSentences(cues)
        assertEquals(2, groups.size)
        assertEquals(2, groups[0].cues.size)
        assertEquals("I'm going to show you how to fix this problem.", groups[0].normalizedEnglishSentence)
        assertEquals(1, groups[1].cues.size)
        assertEquals("How does it work?", groups[1].normalizedEnglishSentence)
    }

    @Test
    fun segmentWordsToCues_doesNotPunctuateMidSentenceUtteranceEndOrDanglingWord() {
        val words = listOf(
            WordTimestamp("we", 0L, 200L),
            WordTimestamp("want", 220L, 450L),
            WordTimestamp("to", 470L, 650L, isUtteranceEnd = true),
            WordTimestamp("explain", 900L, 1_250L),
            WordTimestamp("this", 1_270L, 1_500L),
            WordTimestamp("clearly", 1_520L, 1_900L),
        )
        val cues = SrtFormatter.segmentWordsToCues(words, totalDurationMs = 5_000L)
        assertEquals(2, cues.size)
        assertEquals("We want to", cues[0].englishText)
        assertEquals("Explain this clearly.", cues[1].englishText)

        val groups = EnglishTextNormalizer.groupCuesIntoSentences(cues)
        assertEquals(1, groups.size)
        assertEquals("We want to explain this clearly.", groups[0].normalizedEnglishSentence)
    }

    @Test
    fun persianClauseSplitter_distributesTranslationWithoutEmptyFragments() {
        val cues = listOf(
            SubtitleCue("1", 1, 0L, 2_000L, "First I open the settings menu", ""),
            SubtitleCue("2", 2, 2_100L, 4_200L, "and then I save the video file", ""),
        )
        val parts = EnglishTextNormalizer.splitTranslatedPersianAcrossCues(
            persianSentence = "ابتدا منوی تنظیمات را باز مي كنم و سپس فایل ویدئو را ذخیره می کنم.",
            cues = cues,
        )
        assertEquals(2, parts.size)
        assertTrue(parts[0].isNotBlank())
        assertTrue(parts[1].isNotBlank())
        assertTrue(parts.joinToString(" ").contains("می\u200Cکنم"))
        assertTrue(parts.joinToString(" ").contains("کنم"))
    }

    @Test
    fun formatTimestampAndDuration_handlesTenMinuteVideos() {
        assertEquals("00:09:45,123", SrtFormatter.formatTimestamp(585_123L))
        assertEquals("09:45", SrtFormatter.formatReadableDuration(585_123L))
        assertEquals("1:05:00", SrtFormatter.formatReadableDuration(3_900_000L))
    }

    @Test
    fun formatSrt_appliesOffsetSafelyWithoutNegativeTimestamps() {
        val cue = SubtitleCue(
            id = "1",
            index = 1,
            startMs = 200L,
            endMs = 1_500L,
            englishText = "hi",
            persianText = "سلام",
        )
        val srt = SrtFormatter.formatSrt(listOf(cue), offsetMs = -500L)
        assertTrue(srt.contains("00:00:00,000 --> 00:00:01,000"))
    }
}
