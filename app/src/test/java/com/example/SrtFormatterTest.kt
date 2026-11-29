package com.example

import com.example.zirnevis.model.SrtFormatter
import com.example.zirnevis.model.SubtitleCue
import com.example.zirnevis.model.WordTimestamp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SrtFormatterTest {

    @Test
    fun segmentWordsToCues_splitsOnNaturalPauseAndFormatsSrt() {
        val words = listOf(
            WordTimestamp("hello", 0L, 400L),
            WordTimestamp("world", 450L, 900L),
            WordTimestamp("welcome", 2_000L, 2_500L),
            WordTimestamp("back", 2_550L, 2_950L),
        )
        val cues = SrtFormatter.segmentWordsToCues(words, totalDurationMs = 10_000L)
        assertEquals(2, cues.size)
        assertEquals("hello world", cues[0].englishText)
        assertEquals("welcome back", cues[1].englishText)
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
