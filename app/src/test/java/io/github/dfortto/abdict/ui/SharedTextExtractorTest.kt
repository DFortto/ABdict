// Copyright (c) 2026 DFortto. Licensed under GNU GPLv3.
package io.github.dfortto.abdict.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SharedTextExtractorTest {

    @Test
    fun returnsSimpleWordUnchanged() {
        assertEquals("arrangement", SharedTextExtractor.sanitizeSharedText("arrangement"))
        assertEquals("arrangement", SharedTextExtractor.sanitizeSharedText("   arrangement   "))
    }

    @Test
    fun stripsSurroundingQuotesAndPunctuation() {
        assertEquals("arrangement", SharedTextExtractor.sanitizeSharedText("“arrangement”,"))
        assertEquals("arrangement", SharedTextExtractor.sanitizeSharedText("\"arrangement\"."))
        assertEquals("arrangement", SharedTextExtractor.sanitizeSharedText("'arrangement'?!"))
        assertEquals("arrangement", SharedTextExtractor.sanitizeSharedText("‘arrangement’;"))
        assertEquals("bonjour", SharedTextExtractor.sanitizeSharedText("«bonjour»:"))
        assertEquals("ephemeral", SharedTextExtractor.sanitizeSharedText("(ephemeral)."))
        assertEquals("serendipity", SharedTextExtractor.sanitizeSharedText("[serendipity]!"))
    }

    @Test
    fun preservesShortExpressionsAndInternalHyphensOrApostrophes() {
        assertEquals("in spite of", SharedTextExtractor.sanitizeSharedText("in spite of"))
        assertEquals("in spite of", SharedTextExtractor.sanitizeSharedText("  “in   spite   of”,  "))
        assertEquals("well-known", SharedTextExtractor.sanitizeSharedText("“well-known”"))
        assertEquals("don't", SharedTextExtractor.sanitizeSharedText("'don't',"))
    }

    @Test
    fun extractsFirstValidLineFromReaderOrBrowserShareWithUrlAndMetadata() {
        val browserShare = "“resilience”\nhttps://example.com/artigo"
        assertEquals("resilience", SharedTextExtractor.sanitizeSharedText(browserShare))

        val readerShareWithMetadata = "\n  “resilience”  \r\nFrom Book Title — Author\r\nhttps://example.com/book"
        assertEquals("resilience", SharedTextExtractor.sanitizeSharedText(readerShareWithMetadata))

        val inlineUrlShare = "“resilience” https://example.com/artigo"
        assertEquals("resilience", SharedTextExtractor.sanitizeSharedText(inlineUrlShare))

        val urlFirstThenWord = "https://example.com/artigo\n“resilience”"
        assertEquals("resilience", SharedTextExtractor.sanitizeSharedText(urlFirstThenWord))
    }

    @Test
    fun returnsNullForEmptyBlankPunctuationOnlyOrUrlOnlyContent() {
        assertNull(SharedTextExtractor.sanitizeSharedText(null))
        assertNull(SharedTextExtractor.sanitizeSharedText(""))
        assertNull(SharedTextExtractor.sanitizeSharedText("   \n\t  "))
        assertNull(SharedTextExtractor.sanitizeSharedText("https://example.com/artigo"))
        assertNull(SharedTextExtractor.sanitizeSharedText("http://example.com/page?q=1&b=2\n"))
        assertNull(SharedTextExtractor.sanitizeSharedText("www.example.com/artigo"))
        assertNull(SharedTextExtractor.sanitizeSharedText("[https://example.com/artigo](https://example.com/artigo)"))
        assertNull(SharedTextExtractor.sanitizeSharedText("“...”"))
    }

    @Test
    fun recognizesStandardEbookDictionaryIntentActions() {
        assertTrue(SharedTextExtractor.isExternalDictionaryIntent("colordict.intent.action.SEARCH"))
        assertTrue(SharedTextExtractor.isExternalDictionaryIntent("android.intent.action.DEFINE"))
        assertFalse(SharedTextExtractor.isExternalDictionaryIntent("android.intent.action.SEND"))
        assertFalse(SharedTextExtractor.isExternalDictionaryIntent("android.intent.action.MAIN"))
        assertFalse(SharedTextExtractor.isExternalDictionaryIntent(null))
    }

    @Test
    fun extractsAndSanitizesColorDictExtraQueryWithFallbacks() {
        // Prioridade 1: EXTRA_QUERY (padrão ColorDict / GoldenDict)
        assertEquals(
            "arrangement",
            SharedTextExtractor.extractSanitizedDictionaryQuery(
                extraQuery = "“arrangement”,",
                extraText = "fallbackText",
                searchManagerQuery = "fallbackSearch"
            )
        )

        // Fallback 2: Intent.EXTRA_TEXT (ex.: android.intent.action.DEFINE)
        assertEquals(
            "resilience",
            SharedTextExtractor.extractSanitizedDictionaryQuery(
                extraQuery = null,
                extraText = "“resilience”\nhttps://example.com/book",
                searchManagerQuery = "fallbackSearch"
            )
        )

        // Fallback 3: SearchManager.QUERY
        assertEquals(
            "in spite of",
            SharedTextExtractor.extractSanitizedDictionaryQuery(
                extraQuery = "   ",
                extraText = "https://example.com",
                searchManagerQuery = "in spite of"
            )
        )

        // Todos inválidos ou vazios -> null (abre busca manual)
        assertNull(
            SharedTextExtractor.extractSanitizedDictionaryQuery(
                extraQuery = "",
                extraText = "https://example.com",
                searchManagerQuery = null,
                clipText = "   "
            )
        )
    }
}
