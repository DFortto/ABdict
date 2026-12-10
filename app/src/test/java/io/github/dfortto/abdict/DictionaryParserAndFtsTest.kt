// Copyright (c) 2026 DFortto. Licensed under GNU GPLv3.
package io.github.dfortto.abdict

import io.github.dfortto.abdict.data.local.fts.Fts5QuerySanitizer
import io.github.dfortto.abdict.data.parser.TsvDictionaryParser
import io.github.dfortto.abdict.data.repository.DictionaryRepository
import io.github.dfortto.abdict.domain.parser.DictionaryInputSource
import io.github.dfortto.abdict.security.AppIntegrityChecker
import io.github.dfortto.abdict.security.InstallOrigin
import io.github.dfortto.abdict.security.SignatureIntegrity
import io.github.dfortto.abdict.ui.popup.FeedbackDiagnosticInfo
import io.github.dfortto.abdict.ui.popup.FeedbackReportBuilder
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.File
import java.io.FileInputStream
import java.net.URLDecoder
import java.nio.charset.StandardCharsets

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

    @Test
    fun `FeedbackReportBuilder builds safe technical diagnostics and encoded GitHub and mailto URIs`() {
        val sampleInfo = FeedbackDiagnosticInfo(
            versionName = "1.0.2",
            versionCode = 3,
            androidRelease = "16",
            androidSdkInt = 36,
            deviceManufacturer = "Google",
            deviceModel = "Pixel 8",
            appLanguageTag = "pt-BR",
            importedDictionariesCount = 2,
            totalActiveDictionariesCount = 3
        )

        val deviceBlock = FeedbackReportBuilder.buildDeviceInfoBlock(sampleInfo)
        assertTrue(deviceBlock.contains("1.0.2 (3)"))
        assertTrue(deviceBlock.contains("16 (API 36)"))
        assertTrue(deviceBlock.contains("Google Pixel 8"))
        assertTrue(deviceBlock.contains("pt-BR"))
        assertTrue(deviceBlock.contains("Imported dictionaries: 2 (active: 3)"))

        assertEquals("Google Pixel 8", FeedbackReportBuilder.formatDeviceName("Google", "Google Pixel 8"))

        val githubUrl = FeedbackReportBuilder.buildGitHubIssueUrl(sampleInfo)
        assertTrue(githubUrl.startsWith("https://github.com/DFortto/ABdict/issues/new?title="))
        assertFalse(githubUrl.contains("+"))
        val decodedGitHub = URLDecoder.decode(githubUrl, StandardCharsets.UTF_8.name())
        assertTrue(decodedGitHub.contains("[Bug / Feedback] v1.0.2: "))
        assertTrue(decodedGitHub.contains("Google Pixel 8"))

        val mailtoUrl = FeedbackReportBuilder.buildMailtoUriString(sampleInfo, "support@example.org")
        assertTrue(mailtoUrl.startsWith("mailto:support%40example.org?subject="))
        assertFalse(mailtoUrl.contains("+"))
        val decodedMailto = URLDecoder.decode(mailtoUrl, StandardCharsets.UTF_8.name())
        assertTrue(decodedMailto.contains("subject=[ABdict Bug Report] v1.0.2"))
        assertTrue(decodedMailto.contains("Imported dictionaries: 2 (active: 3)"))
    }

    @Test
    fun `Built-in Open English WordNet 2025 gzipped asset parses cleanly via streaming`() = runTest {
        val assetFile = listOf(
            File("src/main/assets/${DictionaryRepository.BUILTIN_DICTIONARY_ASSET_PATH}"),
            File("app/src/main/assets/${DictionaryRepository.BUILTIN_DICTIONARY_ASSET_PATH}")
        ).firstOrNull { it.isFile }
        assertNotNull("Expected bundled Open English WordNet asset to exist", assetFile)
        assertFalse(
            "Asset must not end with .gz: AGP strips the extension and gunzips it when packaging",
            DictionaryRepository.BUILTIN_DICTIONARY_ASSET_PATH.endsWith(".gz", ignoreCase = true)
        )

        val parser = TsvDictionaryParser()
        assertTrue(parser.canParse("oewn_2025_en.tsv.gz"))

        val source = DictionaryInputSource { FileInputStream(assetFile!!) }
        val metadata = parser.parseMetadata("oewn_2025_en.tsv.gz", source)
        assertEquals("oewn_2025_en", metadata.code)
        assertEquals("Open English WordNet 2025", metadata.title)
        assertEquals("en", metadata.sourceLanguage)
        assertEquals("en", metadata.targetLanguage)
        assertTrue((metadata.author ?: "").contains("CC BY 4.0"))
        assertTrue((metadata.estimatedEntryCount ?: 0) > 100_000)

        var count = 0
        var algorithmDef: String? = null
        var ephemeralIpa: String? = null
        var ephemeralSyns: List<String> = emptyList()
        var ableMultiLine = false

        parser.parseEntries(source).collect { entry ->
            count++
            when {
                entry.headword.equals("algorithm", ignoreCase = true) && entry.partOfSpeech == "noun" -> {
                    algorithmDef = entry.definition
                }
                entry.headword.equals("ephemeral", ignoreCase = true) && entry.partOfSpeech == "adjective" -> {
                    ephemeralIpa = entry.phonetic
                    ephemeralSyns = entry.synonyms
                }
                entry.headword.equals("able", ignoreCase = true) && entry.partOfSpeech == "adjective" -> {
                    ableMultiLine = entry.definition.contains("\n")
                }
            }
        }

        assertEquals(metadata.estimatedEntryCount, count)
        assertNotNull(algorithmDef)
        assertTrue(algorithmDef!!.contains("rule", ignoreCase = true))
        assertNotNull(ephemeralIpa)
        assertTrue(ephemeralSyns.any { it.equals("transient", ignoreCase = true) })
        assertTrue("Expected multi-sense definition to unescape newlines", ableMultiLine)
    }
}
