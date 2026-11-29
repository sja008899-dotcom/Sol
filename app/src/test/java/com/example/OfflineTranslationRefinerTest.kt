package com.example

import com.example.zirnevis.model.SubtitleCue
import com.example.zirnevis.translation.OfflineTranslationRefiner
import com.example.zirnevis.translation.SentenceCueGroup
import com.example.zirnevis.translation.SourceTermFlags
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class OfflineTranslationRefinerTest {

    @Test
    fun contextDetection_distinguishesIntimateScenesFromOrdinaryDialogue() {
        val groups = listOf(
            SentenceCueGroup(listOf(SubtitleCue("1", 1, 0L, 1_500L, "I'm so horny right now.", "")), "I'm so horny right now."),
            SentenceCueGroup(listOf(SubtitleCue("2", 2, 1_600L, 2_500L, "Harder.", "")), "Harder."),
            SentenceCueGroup(listOf(SubtitleCue("3", 3, 2_600L, 3_800L, "I'm coming.", "")), "I'm coming."),
            SentenceCueGroup(listOf(SubtitleCue("4", 4, 5_000L, 6_000L, "Thanks.", "")), "Thanks."),
            SentenceCueGroup(listOf(SubtitleCue("5", 5, 6_200L, 7_000L, "Good.", "")), "Good."),
            SentenceCueGroup(listOf(SubtitleCue("6", 6, 7_200L, 8_000L, "Fine.", "")), "Fine."),
            SentenceCueGroup(listOf(SubtitleCue("7", 7, 8_200L, 9_500L, "I'm coming.", "")), "I'm coming."),
        )

        val flags = OfflineTranslationRefiner.computeGroupIntimateContext(groups)
        assertTrue(flags[2])
        assertFalse(flags[6])

        val intimateLine = OfflineTranslationRefiner.tryDirectUncensoredTranslation("I'm coming.", hasIntimateContext = flags[2])
        assertNotNull(intimateLine)
        assertTrue(intimateLine!!.contains("ارضا"))

        val normalLine = OfflineTranslationRefiner.tryDirectUncensoredTranslation("I'm coming.", hasIntimateContext = flags[6])
        assertNull(normalLine)
    }

    @Test
    fun prepareForMlKit_rewritesIdiomsAndExplicitTermsWithoutAnimalContextLeak() {
        val explicit = OfflineTranslationRefiner.prepareForMlKit(
            englishSentence = "She grabbed his cock and kissed him because she was horny.",
            hasIntimateContext = true,
        )
        assertTrue(explicit.flags.hadCockDick)
        assertTrue(explicit.flags.hadHorny)
        assertTrue(explicit.rewrittenEnglish.contains("penis"))
        assertTrue(explicit.rewrittenEnglish.contains("sexually aroused"))

        val farmSentence = OfflineTranslationRefiner.prepareForMlKit(
            englishSentence = "The rooster and the cock woke up the farm.",
            hasIntimateContext = false,
        )
        assertFalse(farmSentence.flags.hadCockDick)
        assertTrue(farmSentence.rewrittenEnglish.contains("cock"))
    }

    @Test
    fun repairMlKitPersian_fixesLiteralMistranslationsAndLeftoverEnglishWords() {
        val repairedAnimals = OfflineTranslationRefiner.repairMlKitPersian(
            rawPersian = "او خروس و گربه و الاغ او را لمس کرد و خیلی شاخ\u200Cدار بود.",
            flags = SourceTermFlags(
                hadCockDick = true,
                hadPussyCunt = true,
                hadAssButt = true,
                hadHorny = true,
            ),
        )
        assertFalse(repairedAnimals.contains("خروس"))
        assertFalse(repairedAnimals.contains("گربه"))
        assertFalse(repairedAnimals.contains("الاغ"))
        assertFalse(repairedAnimals.contains("شاخ\u200Cدار"))
        assertTrue(repairedAnimals.contains("آلت تناسلی"))
        assertTrue(repairedAnimals.contains("واژن"))
        assertTrue(repairedAnimals.contains("باسن"))
        assertTrue(repairedAnimals.contains("حشری و تحریک\u200Cشده"))

        val repairedIdiomsAndOov = OfflineTranslationRefiner.repairMlKitPersian(
            rawPersian = "او من را روشن می کند و تقلب کرده و orgasm و condom دارد.",
            flags = SourceTermFlags(
                hadTurnOn = true,
                hadCheatOn = true,
                hadOrgasm = true,
                hadCondom = true,
            ),
        )
        assertTrue(repairedIdiomsAndOov.contains("تحریک می\u200Cکند"))
        assertTrue(repairedIdiomsAndOov.contains("خیانت"))
        assertTrue(repairedIdiomsAndOov.contains("ارگاسم"))
        assertTrue(repairedIdiomsAndOov.contains("کاندوم"))
        assertEquals(false, repairedIdiomsAndOov.contains("orgasm"))
        assertEquals(false, repairedIdiomsAndOov.contains("condom"))
    }
}
