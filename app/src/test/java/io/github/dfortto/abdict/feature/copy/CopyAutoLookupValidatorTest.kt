// Copyright (c) 2026 DFortto. Licensed under GNU GPLv3.
package io.github.dfortto.abdict.feature.copy

import io.github.dfortto.abdict.BuildConfig
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CopyAutoLookupValidatorTest {

    @Test
    fun acceptsValidSingleWordsAndShortExpressions() {
        assertEquals("arrangement", CopyAutoLookupValidator.sanitizeAndValidate("arrangement"))
        assertEquals("resilience", CopyAutoLookupValidator.sanitizeAndValidate("  “resilience”,  "))
        assertEquals("well-known", CopyAutoLookupValidator.sanitizeAndValidate("'well-known'"))
        assertEquals("in spite of", CopyAutoLookupValidator.sanitizeAndValidate("in spite of"))
        assertEquals("take it for granted", CopyAutoLookupValidator.sanitizeAndValidate("take it for granted"))
    }

    @Test
    fun rejectsEmptyUrlsEmailsParagraphsLongTextsAndNonWords() {
        assertNull(CopyAutoLookupValidator.sanitizeAndValidate(null))
        assertNull(CopyAutoLookupValidator.sanitizeAndValidate(""))
        assertNull(CopyAutoLookupValidator.sanitizeAndValidate("   "))
        assertNull(CopyAutoLookupValidator.sanitizeAndValidate("https://example.com/article"))
        assertNull(CopyAutoLookupValidator.sanitizeAndValidate("http://example.org/test"))
        assertNull(CopyAutoLookupValidator.sanitizeAndValidate("www.example.com"))
        assertNull(CopyAutoLookupValidator.sanitizeAndValidate("github.com/DFortto/ABdict"))
        assertNull(CopyAutoLookupValidator.sanitizeAndValidate("user.name@example.com"))
        assertNull(CopyAutoLookupValidator.sanitizeAndValidate("first line\nsecond line"))
        assertNull(CopyAutoLookupValidator.sanitizeAndValidate("one two three four five"))
        assertNull(CopyAutoLookupValidator.sanitizeAndValidate("a".repeat(51)))
        assertNull(CopyAutoLookupValidator.sanitizeAndValidate("123456"))
        assertNull(CopyAutoLookupValidator.sanitizeAndValidate("“...”"))
    }

    @Test
    fun ignoresRecentInternalCopiesFromAbdict() {
        val guard = CopyLookupGuard(cooldownMs = 2_000L, internalCopyWindowMs = 5_000L)

        // Cópia interna do botão "Copy" de uma definição do próprio ABdict
        guard.markInternalCopy("resilience", nowMs = 1_000L)
        assertNull(guard.validateAndAccept("resilience", nowMs = 1_500L))
        assertNull(guard.validateAndAccept("“resilience”", nowMs = 2_000L))

        // Outra palavra copiada externamente continua sendo aceita normalmente
        assertEquals("arrangement", guard.validateAndAccept("arrangement", nowMs = 2_200L))

        // Após expirar a janela de cópia interna, o mesmo termo volta a ser aceito
        assertEquals("resilience", guard.validateAndAccept("resilience", nowMs = 7_000L))
    }

    @Test
    fun enforcesShortCooldownForRepeatedTermWithoutBlockingDifferentTerms() {
        val guard = CopyLookupGuard(cooldownMs = 2_000L)

        assertEquals("ephemeral", guard.validateAndAccept("ephemeral", nowMs = 10_000L))
        // Mesmo termo dentro do cooldown de 2s -> ignorado
        assertNull(guard.validateAndAccept("Ephemeral", nowMs = 11_500L))
        // Termo diferente dentro do cooldown -> aceito imediatamente
        assertEquals("serendipity", guard.validateAndAccept("serendipity", nowMs = 11_600L))
        // Mesmo termo novamente após expirar o cooldown -> aceito
        assertEquals("serendipity", guard.validateAndAccept("serendipity", nowMs = 13_700L))
    }

    @Test
    fun featureSupportMatchesFlavorBuildConfig() {
        assertEquals(
            BuildConfig.HAS_COPY_AUTO_LOOKUP,
            CopyAutoLookupFeatureProvider.get().isSupported
        )
    }
}
