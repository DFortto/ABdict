// Copyright (c) 2026 DFortto. Licensed under GNU GPLv3.
package io.github.dfortto.abdict.ui.tts

import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AndroidTtsLocaleResolutionTest {

    private class FakeTtsVoiceController(
        private val defaultVoiceLocale: Locale?,
        private val supportedLanguages: Set<String> = setOf("en", "de", "es", "pt", "fr")
    ) : TtsVoiceController {
        var activeLocale: Locale? = defaultVoiceLocale
        var usedDefaultVoice: Boolean = defaultVoiceLocale != null
        val appliedEvents = mutableListOf<String>()

        override fun getDefaultVoiceLocale(): Locale? = defaultVoiceLocale

        override fun applyDefaultVoice(): Boolean {
            if (defaultVoiceLocale == null) return false
            activeLocale = defaultVoiceLocale
            usedDefaultVoice = true
            appliedEvents.add("defaultVoice:${defaultVoiceLocale.toLanguageTag()}")
            return true
        }

        override fun isLanguageAvailable(locale: Locale): Boolean {
            return locale.language.lowercase(Locale.ROOT) in supportedLanguages
        }

        override fun applyLocale(locale: Locale): Boolean {
            if (!isLanguageAvailable(locale)) return false
            activeLocale = locale
            usedDefaultVoice = false
            appliedEvents.add("locale:${locale.toLanguageTag()}")
            return true
        }
    }

    @Test
    fun normalizesIso639TwoAndThreeLetterCodesAndUnknownHints() {
        assertEquals("en", AndroidTtsManager.normalizeBaseLanguage("en"))
        assertEquals("en", AndroidTtsManager.normalizeBaseLanguage("eng"))
        assertEquals("en", AndroidTtsManager.normalizeBaseLanguage("en-GB"))
        assertEquals("en", AndroidTtsManager.normalizeBaseLanguage("English"))
        assertEquals("pt", AndroidTtsManager.normalizeBaseLanguage("por"))
        assertEquals("pt", AndroidTtsManager.normalizeBaseLanguage("pt_BR"))
        assertEquals("es", AndroidTtsManager.normalizeBaseLanguage("spa"))
        assertEquals("fr", AndroidTtsManager.normalizeBaseLanguage("fra"))
        assertEquals("fr", AndroidTtsManager.normalizeBaseLanguage("fre"))
        assertEquals("de", AndroidTtsManager.normalizeBaseLanguage("deu"))
        assertEquals("de", AndroidTtsManager.normalizeBaseLanguage("ger"))
        assertNull(AndroidTtsManager.normalizeBaseLanguage(null))
        assertNull(AndroidTtsManager.normalizeBaseLanguage("   "))
        assertNull(AndroidTtsManager.normalizeBaseLanguage("und"))
        assertNull(AndroidTtsManager.normalizeBaseLanguage("auto"))
    }

    @Test
    fun normalizesBengaliTurkishSomaliUkrainianDariPersianWolofAndBambaraForTts() {
        assertEquals("bn", AndroidTtsManager.normalizeBaseLanguage("bn"))
        assertEquals("bn", AndroidTtsManager.normalizeBaseLanguage("ben"))
        assertEquals("bn", AndroidTtsManager.normalizeBaseLanguage("Bengali"))
        assertEquals("bn", AndroidTtsManager.normalizeBaseLanguage("Bangla"))

        assertEquals("tr", AndroidTtsManager.normalizeBaseLanguage("tr"))
        assertEquals("tr", AndroidTtsManager.normalizeBaseLanguage("tur"))
        assertEquals("tr", AndroidTtsManager.normalizeBaseLanguage("Turkish"))

        assertEquals("so", AndroidTtsManager.normalizeBaseLanguage("so"))
        assertEquals("so", AndroidTtsManager.normalizeBaseLanguage("som"))
        assertEquals("so", AndroidTtsManager.normalizeBaseLanguage("Somali"))

        assertEquals("uk", AndroidTtsManager.normalizeBaseLanguage("uk"))
        assertEquals("uk", AndroidTtsManager.normalizeBaseLanguage("ukr"))
        assertEquals("uk", AndroidTtsManager.normalizeBaseLanguage("Ukrainian"))

        assertEquals("fa", AndroidTtsManager.normalizeBaseLanguage("prs"))
        assertEquals("fa", AndroidTtsManager.normalizeBaseLanguage("fa-AF"))
        assertEquals("fa", AndroidTtsManager.normalizeBaseLanguage("fas"))
        assertEquals("fa", AndroidTtsManager.normalizeBaseLanguage("Dari"))
        assertEquals("fa", AndroidTtsManager.normalizeBaseLanguage("Persian"))
        assertEquals("fa", AndroidTtsManager.normalizeLocaleBaseLanguage(Locale.forLanguageTag("prs")))

        assertEquals("wo", AndroidTtsManager.normalizeBaseLanguage("wo"))
        assertEquals("wo", AndroidTtsManager.normalizeBaseLanguage("wol"))
        assertEquals("wo", AndroidTtsManager.normalizeBaseLanguage("Wolof"))

        assertEquals("bm", AndroidTtsManager.normalizeBaseLanguage("bm"))
        assertEquals("bm", AndroidTtsManager.normalizeBaseLanguage("bam"))
        assertEquals("bm", AndroidTtsManager.normalizeBaseLanguage("Bambara"))

        assertEquals("অভিধান", TtsVoiceCatalogBuilder.samplePreviewWord(Locale.forLanguageTag("bn")))
        assertEquals("sözlük", TtsVoiceCatalogBuilder.samplePreviewWord(Locale.forLanguageTag("tr")))
        assertEquals("qaamuus", TtsVoiceCatalogBuilder.samplePreviewWord(Locale.forLanguageTag("so")))
        assertEquals("словник", TtsVoiceCatalogBuilder.samplePreviewWord(Locale.forLanguageTag("uk")))
        assertEquals("فرهنگ", TtsVoiceCatalogBuilder.samplePreviewWord(Locale.forLanguageTag("prs")))
        assertEquals("baat", TtsVoiceCatalogBuilder.samplePreviewWord(Locale.forLanguageTag("wo")))
        assertEquals("daɲɛgafe", TtsVoiceCatalogBuilder.samplePreviewWord(Locale.forLanguageTag("bm")))
    }

    @Test
    fun englishDictionaryWithUkDefaultVoicePreservesUkVoiceNeverUs() {
        val enGb = Locale.UK
        assertEquals(
            TtsTarget.UseDefaultVoice,
            AndroidTtsManager.resolveTtsTarget(
                languageHint = "en",
                defaultVoiceLocale = enGb,
                systemLocale = enGb
            )
        )
        assertEquals(
            TtsTarget.UseDefaultVoice,
            AndroidTtsManager.resolveTtsTarget(
                languageHint = "eng",
                defaultVoiceLocale = enGb,
                systemLocale = enGb
            )
        )

        val controller = FakeTtsVoiceController(defaultVoiceLocale = enGb)
        val outcome = AndroidTtsManager.applyResolvedTarget(
            controller = controller,
            languageHint = "eng",
            systemLocale = enGb
        )
        assertTrue(outcome.success)
        assertTrue(controller.usedDefaultVoice)
        assertEquals(Locale.UK, controller.activeLocale)
        assertFalse(controller.activeLocale == Locale.US)
    }

    @Test
    fun englishDictionaryWithNullDefaultVoiceAndUkSystemSelectsUkLocale() {
        val enGb = Locale.UK
        val targetEn = AndroidTtsManager.resolveTtsTarget(
            languageHint = "en",
            defaultVoiceLocale = null,
            systemLocale = enGb,
            isLanguageAvailable = { true }
        )
        val targetEng = AndroidTtsManager.resolveTtsTarget(
            languageHint = "eng",
            defaultVoiceLocale = null,
            systemLocale = enGb,
            isLanguageAvailable = { true }
        )

        assertEquals(TtsTarget.UseLocale(enGb), targetEn)
        assertEquals(TtsTarget.UseLocale(enGb), targetEng)

        val controller = FakeTtsVoiceController(defaultVoiceLocale = null)
        val outcome = AndroidTtsManager.applyResolvedTarget(
            controller = controller,
            languageHint = "en",
            systemLocale = enGb
        )
        assertTrue(outcome.success)
        assertEquals(Locale.UK, controller.activeLocale)
    }

    @Test
    fun germanDictionaryWithUkSystemSelectsGermanLocale() {
        val enGb = Locale.UK
        val expectedGerman = Locale.forLanguageTag("de")

        assertEquals(
            TtsTarget.UseLocale(expectedGerman),
            AndroidTtsManager.resolveTtsTarget(
                languageHint = "de",
                defaultVoiceLocale = enGb,
                systemLocale = enGb
            )
        )
        assertEquals(
            TtsTarget.UseLocale(expectedGerman),
            AndroidTtsManager.resolveTtsTarget(
                languageHint = "deu",
                defaultVoiceLocale = enGb,
                systemLocale = enGb
            )
        )
    }

    @Test
    fun returningToEnglishAfterGermanRestoresUserUkVoice() {
        val enGb = Locale.UK
        val controller = FakeTtsVoiceController(defaultVoiceLocale = enGb)

        // 1. Fala em alemão (muda temporariamente para 'de')
        val germanOutcome = AndroidTtsManager.applyResolvedTarget(
            controller = controller,
            languageHint = "deu",
            systemLocale = enGb,
            wasOverridden = false
        )
        assertTrue(germanOutcome.success)
        assertTrue(germanOutcome.overriddenDefaultVoice)
        assertEquals("de", controller.activeLocale?.language)
        assertFalse(controller.usedDefaultVoice)

        // 2. Retorna para dicionário de inglês -> restaura exatamente tts.defaultVoice (en-GB)
        val englishOutcome = AndroidTtsManager.applyResolvedTarget(
            controller = controller,
            languageHint = "eng",
            systemLocale = enGb,
            wasOverridden = germanOutcome.overriddenDefaultVoice
        )
        assertTrue(englishOutcome.success)
        assertFalse(englishOutcome.overriddenDefaultVoice)
        assertTrue(controller.usedDefaultVoice)
        assertEquals(Locale.UK, controller.activeLocale)
        assertEquals(listOf("locale:de", "defaultVoice:en-GB"), controller.appliedEvents)
    }

    @Test
    fun returningToEnglishAfterGermanWithoutDefaultVoiceRestoresSystemUkLocale() {
        val enGb = Locale.UK
        val controller = FakeTtsVoiceController(defaultVoiceLocale = null)

        val germanOutcome = AndroidTtsManager.applyResolvedTarget(
            controller = controller,
            languageHint = "de",
            systemLocale = enGb,
            wasOverridden = false
        )
        assertTrue(germanOutcome.success)
        assertEquals("de", controller.activeLocale?.language)

        val englishOutcome = AndroidTtsManager.applyResolvedTarget(
            controller = controller,
            languageHint = "en",
            systemLocale = enGb,
            wasOverridden = germanOutcome.overriddenDefaultVoice
        )
        assertTrue(englishOutcome.success)
        assertEquals(Locale.UK, controller.activeLocale)
    }

    @Test
    fun unknownLanguageHintRestoresDefaultVoiceWithoutOverridingToUs() {
        val enGb = Locale.UK
        assertEquals(
            TtsTarget.UseDefaultVoice,
            AndroidTtsManager.resolveTtsTarget(
                languageHint = null,
                defaultVoiceLocale = enGb,
                systemLocale = enGb
            )
        )

        val controller = FakeTtsVoiceController(defaultVoiceLocale = enGb)
        val germanOutcome = AndroidTtsManager.applyResolvedTarget(
            controller = controller,
            languageHint = "de",
            systemLocale = enGb
        )
        assertEquals("de", controller.activeLocale?.language)

        val unknownOutcome = AndroidTtsManager.applyResolvedTarget(
            controller = controller,
            languageHint = null,
            systemLocale = enGb,
            wasOverridden = germanOutcome.overriddenDefaultVoice
        )
        assertTrue(unknownOutcome.success)
        assertTrue(controller.usedDefaultVoice)
        assertEquals(Locale.UK, controller.activeLocale)
    }
}
