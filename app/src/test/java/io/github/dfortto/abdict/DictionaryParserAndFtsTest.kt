// Copyright (c) 2026 DFortto. Licensed under GNU GPLv3.
package io.github.dfortto.abdict

import io.github.dfortto.abdict.data.local.fts.Fts5QuerySanitizer
import io.github.dfortto.abdict.data.parser.TsvDictionaryParser
import io.github.dfortto.abdict.domain.parser.DictionaryInputSource
import io.github.dfortto.abdict.security.AppIntegrityChecker
import io.github.dfortto.abdict.security.InstallOrigin
import io.github.dfortto.abdict.security.SignatureIntegrity
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream

class DictionaryParserAndFtsTest {

    @Test
    fun `Fts5QuerySanitizer escapes punctuation and builds prefix query`() {
        val query = Fts5QuerySanitizer.toPrefixMatchQuery("ação, léxico! (teste)")
        assertEquals("\"ação\"* AND \"léxico\"* AND \"teste\"*", query)
    }

    @Test
    fun `Fts5QuerySanitizer builds broad OR query for popup multi-word selections`() {
        val query = Fts5QuerySanitizer.toBroadOrMatchQuery("um momento efêmero e fugaz")
        assertEquals("\"um\"* OR \"momento\"* OR \"efêmero\"* OR \"fugaz\"*", query)
    }

    @Test
    fun `TsvDictionaryParser parses metadata and streams entries`() = runTest {
        val rawTsv = """
            #code=pt_en
            #title=Português-Inglês
            #source_lang=pt
            #target_lang=en
            casa	house; home	/ˈka.zɐ/	substantivo	Voltei para casa cedo.	lar, moradia	Do latim casa.
            livro	book	/ˈli.vɾu/	substantivo
        """.trimIndent()

        val parser = TsvDictionaryParser()
        assertTrue(parser.canParse("meu_dic.tsv"))

        val source = DictionaryInputSource {
            ByteArrayInputStream(rawTsv.toByteArray(Charsets.UTF_8))
        }

        val metadata = parser.parseMetadata("meu_dic.tsv", source)
        assertEquals("pt_en", metadata.code)
        assertEquals("Português-Inglês", metadata.title)
        assertEquals("pt", metadata.sourceLanguage)
        assertEquals("en", metadata.targetLanguage)

        val entries = parser.parseEntries(source).toList()
        assertEquals(2, entries.size)
        assertEquals("casa", entries[0].headword)
        assertEquals(listOf("lar", "moradia"), entries[0].synonyms)
        assertEquals("livro", entries[1].headword)
        assertEquals("book", entries[1].definition)
    }

    @Test
    fun `AppIntegrityChecker classifies Play Store, F-Droid and Sideload origins`() {
        assertEquals(InstallOrigin.GOOGLE_PLAY, AppIntegrityChecker.classifyInstaller("com.android.vending"))
        assertEquals(InstallOrigin.F_DROID, AppIntegrityChecker.classifyInstaller("org.fdroid.fdroid"))
        assertEquals(InstallOrigin.F_DROID, AppIntegrityChecker.classifyInstaller("org.fdroid.fdroid.privileged"))
        assertEquals(InstallOrigin.LOCAL_OR_SIDELOAD, AppIntegrityChecker.classifyInstaller(null))
        assertEquals(InstallOrigin.LOCAL_OR_SIDELOAD, AppIntegrityChecker.classifyInstaller("com.google.android.packageinstaller"))

        assertEquals(
            SignatureIntegrity.UNCONFIGURED,
            AppIntegrityChecker.evaluateSignature(
                currentCertSha256 = "AA:BB",
                expectedReleaseSha256 = "",
                isDebugBuild = false
            )
        )
        assertEquals(
            SignatureIntegrity.OFFICIAL_MATCH,
            AppIntegrityChecker.evaluateSignature(
                currentCertSha256 = "AA:BB:CC",
                expectedReleaseSha256 = "AABBCC",
                isDebugBuild = false
            )
        )
        assertEquals(
            SignatureIntegrity.MISMATCH,
            AppIntegrityChecker.evaluateSignature(
                currentCertSha256 = "AA:BB:CC",
                expectedReleaseSha256 = "11:22:33",
                isDebugBuild = false
            )
        )
    }
}
