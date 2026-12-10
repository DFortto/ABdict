// Copyright (c) 2026 DFortto. Licensed under GNU GPLv3.
package io.github.dfortto.abdict.ui.tts

import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Test

class AndroidTtsLocaleResolutionTest {

    @Test
    fun resolvesEnglishHintsToUsOrUkLocale() {
        assertEquals(Locale.US, AndroidTtsManager.resolveLocale("en"))
        assertEquals(Locale.US, AndroidTtsManager.resolveLocale("en-US"))
        assertEquals(Locale.US, AndroidTtsManager.resolveLocale("English"))
        assertEquals(Locale.UK, AndroidTtsManager.resolveLocale("en-GB"))
        assertEquals(Locale.UK, AndroidTtsManager.resolveLocale("en_UK"))
    }

    @Test
    fun resolvesOtherLanguagesAndFallbacksSafely() {
        assertEquals(Locale.forLanguageTag("pt-BR"), AndroidTtsManager.resolveLocale("pt"))
        assertEquals(Locale.forLanguageTag("pt-BR"), AndroidTtsManager.resolveLocale("pt_BR"))
        assertEquals(Locale.FRENCH, AndroidTtsManager.resolveLocale("fr"))
        assertEquals(Locale.US, AndroidTtsManager.resolveLocale(null))
        assertEquals(Locale.US, AndroidTtsManager.resolveLocale("   "))
        assertEquals(Locale.US, AndroidTtsManager.resolveLocale("und"))
    }
}
