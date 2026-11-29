package com.example

import com.example.zirnevis.model.SrtFormatter
import com.example.zirnevis.model.SubtitleCue
import com.example.zirnevis.model.SubtitleProject
import com.example.zirnevis.model.TranslationMode
import com.example.zirnevis.model.WordTimestamp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ExampleUnitTest {

    @Test
    fun tenMinuteVideoWordSegmentationProducesBalancedCues() {
        // Simulate ~10 minutes of spoken speech (word every ~350ms, pause every 7 words)
        var t = 0L
        val words = (0 until 1200).map { i ->
            val start = t
            val end = start + 260L
            t = if (i % 7 == 6) end + 800L else end + 90L
            WordTimestamp(
                word = "word$i",
                startMs = start,
                endMs = end,
            )
        }
        val totalMs = t + 1_000L
        val cues = SrtFormatter.segmentWordsToCues(words, totalDurationMs = totalMs)
        assertTrue("Expected balanced cue count, got ${cues.size}", cues.size in 120..350)
        assertTrue(cues.all { it.startMs < it.endMs && it.endMs <= totalMs })
    }

    @Test
    fun projectModelDefaultsToTextOnlyTranslationAndZeroOffset() {
        val project = SubtitleProject(
            id = "p1",
            videoUriString = "content://media/external/video/media/42",
            videoTitle = "English_Lecture_8min",
            durationMs = 480_000L,
            fileSizeBytes = 120_000_000L,
            width = 1280,
            height = 720,
            createdAtMs = 1_700_000_000_000L,
            cues = listOf(
                SubtitleCue(
                    id = "c1",
                    index = 1,
                    startMs = 0L,
                    endMs = 2_000L,
                    englishText = "Hello everyone",
                    persianText = "سلام به همگی",
                ),
            ),
        )
        assertEquals(TranslationMode.GEMINI_TEXT_ONLY, project.translationMode)
        assertEquals(0L, project.subtitleOffsetMs)
        assertEquals("08:00", SrtFormatter.formatReadableDuration(project.durationMs))
    }
}
