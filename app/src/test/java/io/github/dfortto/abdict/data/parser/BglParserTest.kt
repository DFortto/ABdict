// Copyright (c) 2026 DFortto. Licensed under GNU GPLv3.
package io.github.dfortto.abdict.data.parser

import io.github.dfortto.abdict.domain.parser.DictionaryFormat
import io.github.dfortto.abdict.domain.parser.DictionaryInputSource
import io.github.dfortto.abdict.domain.parser.DictionaryParseException
import io.github.dfortto.abdict.domain.parser.DictionaryParserRegistry
import io.github.dfortto.abdict.ui.components.BabylonHtmlParser
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.LinkAnnotation
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.nio.charset.Charset
import java.nio.charset.StandardCharsets
import java.util.zip.GZIPOutputStream

class BglParserTest {

    private val parser = BglParser()

    @Test
    fun `canParse recognizes bgl extension and magic header bytes`() {
        assertTrue(parser.canParse("babylon_pt_en.bgl"))
        assertTrue(parser.canParse("BABYLON.BGL"))
        assertFalse(parser.canParse("stardict.ifo"))

        val validMagicV1 = byteArrayOf(0x12, 0x34, 0x00, 0x01, 0x00, 0x06)
        val validMagicV2 = byteArrayOf(0x12, 0x34, 0x00, 0x02, 0x00, 0x10)
        val invalidMagic = byteArrayOf(0x50, 0x4B, 0x03, 0x04, 0x00, 0x06)

        assertTrue(parser.canParse("sem_extensao", validMagicV1))
        assertTrue( parser.canParse("sem_extensao", validMagicV2) )
        assertFalse(parser.canParse("sem_extensao", invalidMagic))
    }

    @Test
    fun `DictionaryParserRegistry selects BglParser for bgl and StarDictParser for ifo`() {
        val registry = DictionaryParserRegistry()
        assertTrue(registry.resolve("Babylon_English_Portuguese.bgl") is BglParser)
        assertTrue(registry.resolve("dict_bundle.ifo") is StarDictParser)
        assertTrue(registry.resolve("glossario.tsv") is TsvDictionaryParser)
    }

    @Test
    fun `BabylonHtmlParser strips legacy colors and intercepts bword links`() {
        var clickedTarget: String? = null
        val themeLinkColor = Color(0xFF28568E)
        val legacyHtml = """
            <font color="#FF0000" face="Arial"><b>casa</b></font>
            <span style="color: #0000FF; background-color: yellow"> — veja </span>
            <a href="bword://resili%C3%AAncia">resiliência</a>.
        """.trimIndent()

        val annotated = BabylonHtmlParser.parseToAnnotatedString(
            html = legacyHtml,
            linkColor = themeLinkColor,
            onBwordClick = { clickedTarget = it }
        )

        assertTrue(annotated.text.contains("casa"))
        assertTrue(annotated.text.contains("resiliência"))

        // Garante que nenhuma cor fixa legada (#FF0000 / #0000FF / yellow) foi aplicada aos SpanStyles
        for (span in annotated.spanStyles) {
            assertEquals(Color.Unspecified, span.item.color)
            assertEquals(Color.Unspecified, span.item.background)
        }

        // Verifica interceptação de bword:// com decodificação UTF-8
        val links = annotated.getLinkAnnotations(0, annotated.length)
        assertEquals(1, links.size)
        val clickable = links[0].item as LinkAnnotation.Clickable
        clickable.linkInteractionListener?.onClick(clickable)
        assertEquals("resiliência", clickedTarget)
        assertNull(BabylonHtmlParser.extractBwordTarget("""a href="https://example.com""""))
    }

    @Test
    fun `parses UTF-8 BGL with custom GZIP offset, metadata, standard blocks 1 and 10, and extended block 11`() = runTest {
        val rawBlocks = ByteArrayOutputStream().apply {
            // Bloco Tipo 3, subtipo 17: ativa flag UTF-8 (bit 0x80 no índice 4)
            writeBglBlock(
                type = 3,
                payload = byteArrayOf(0x00, 17, 0x00, 0x00, 0x80.toByte())
            )
            // Metadados Tipo 3: Título (1), Autor (2), Idioma Origem PT=5 (7), Idioma Destino EN=0 (8), Descrição (9)
            writeBglBlock(
                type = 3,
                payload = byteArrayOf(0x00, 1) + "Babylon Português-Inglês".toByteArray(StandardCharsets.UTF_8)
            )
            writeBglBlock(
                type = 3,
                payload = byteArrayOf(0x00, 2) + "Equipe DictApp".toByteArray(StandardCharsets.UTF_8)
            )
            writeBglBlock(
                type = 3,
                payload = byteArrayOf(0x00, 7, 0x00, 0x00, 0x00, 5) // 5 = pt
            )
            writeBglBlock(
                type = 3,
                payload = byteArrayOf(0x00, 8, 0x00, 0x00, 0x00, 0) // 0 = en
            )
            writeBglBlock(
                type = 3,
                payload = byteArrayOf(0x00, 9) + "Glossário bilíngue compactado em GZIP.".toByteArray(StandardCharsets.UTF_8)
            )

            // Verbete 1 (Bloco Tipo 1): com HTML, classe gramatical (0x14 0x02 0x30 -> subst.),
            // transcrição fonética (0x50 0x1B len ...) e sinônimos/formas alternativas
            writeBglBlock(
                type = 1,
                payload = buildStandardEntryPayload(
                    headword = "casa",
                    definitionHtml = "<b>house</b><br>home &amp; shelter",
                    partOfSpeechIndex = 0, // subst.
                    phonetic = "/ˈka.zɐ/",
                    alternates = listOf("lar", "moradia"),
                    charset = StandardCharsets.UTF_8
                )
            )

            // Verbete 2 (Bloco Tipo 10): adjetivo sem sinônimos extras
            writeBglBlock(
                type = 10,
                payload = buildStandardEntryPayload(
                    headword = "efêmero",
                    definitionHtml = "ephemeral; short-lived",
                    partOfSpeechIndex = 1, // adj.
                    phonetic = null,
                    alternates = emptyList(),
                    charset = StandardCharsets.UTF_8
                )
            )

            // Verbete 3 (Bloco Estendido Tipo 11 - campos big-endian de 32 bits)
            writeBglBlock(
                type = 11,
                payload = buildType11EntryPayload(
                    headword = "resiliência",
                    definitionHtml = "<p>resilience; ability to recover quickly</p>",
                    alternates = listOf("superação", "firmeza"),
                    charset = StandardCharsets.UTF_8
                )
            )

            // Bloco Tipo 4 (marcador explícito de EOF do formato BGL)
            writeBglBlock(type = 4, payload = ByteArray(0))

            // Qualquer dado após o bloco EOF tipo 4 deve ser ignorado
            writeBglBlock(
                type = 1,
                payload = buildStandardEntryPayload(
                    headword = "ignorado",
                    definitionHtml = "should not be read after EOF marker",
                    partOfSpeechIndex = null,
                    phonetic = null,
                    alternates = emptyList(),
                    charset = StandardCharsets.UTF_8
                )
            )
        }.toByteArray()

        // Cabeçalho com 8 bytes extras de padding antes do stream GZIP (offset = 6 + 8 = 14)
        val bglBytes = packBglArchive(
            version = 2,
            extraHeaderBytes = ByteArray(8) { 0x7F },
            uncompressedBlocks = rawBlocks
        )

        val source = DictionaryInputSource { ByteArrayInputStream(bglBytes) }

        val metadata = parser.parseMetadata("babylon_pt_en.bgl", source)
        assertEquals(DictionaryFormat.BGL, metadata.format)
        assertEquals("Babylon Português-Inglês", metadata.title)
        assertEquals("Equipe DictApp", metadata.author)
        assertEquals("pt", metadata.sourceLanguage)
        assertEquals("en", metadata.targetLanguage)
        assertEquals("Glossário bilíngue compactado em GZIP.", metadata.description)
        assertEquals(3, metadata.estimatedEntryCount)

        val entries = parser.parseEntries(source).toList()
        assertEquals(3, entries.size)

        val first = entries[0]
        assertEquals("casa", first.headword)
        assertEquals("house\nhome & shelter", first.definition)
        assertEquals("<b>house</b><br>home &amp; shelter", first.definitionHtml)
        assertEquals("subst.", first.partOfSpeech)
        assertEquals("/ˈka.zɐ/", first.phonetic)
        assertEquals(listOf("lar", "moradia"), first.synonyms)

        val second = entries[1]
        assertEquals("efêmero", second.headword)
        assertEquals("ephemeral; short-lived", second.definition)
        assertEquals("adj.", second.partOfSpeech)
        assertTrue(second.synonyms.isEmpty())

        val third = entries[2]
        assertEquals("resiliência", third.headword)
        assertEquals("resilience; ability to recover quickly", third.definition)
        assertEquals(listOf("superação", "firmeza"), third.synonyms)
    }

    @Test
    fun `parses legacy Windows-1252 encoded BGL and numeric HTML entities`() = runTest {
        val cp1252 = Charset.forName("windows-1252")

        val rawBlocks = ByteArrayOutputStream().apply {
            // Bloco Tipo 0: define charset default = Latin / Windows-1252 (código 0x41 = 65 -> idx 0)
            writeBglBlock(
                type = 0,
                payload = byteArrayOf(8, 0x00, 0x41)
            )
            writeBglBlock(
                type = 1,
                payload = buildStandardEntryPayload(
                    headword = "ação",
                    definitionHtml = "Ato ou efeito de agir &#8212; realiza&#231;&#227;o.",
                    partOfSpeechIndex = 0,
                    phonetic = null,
                    alternates = listOf("atuação"),
                    charset = cp1252
                )
            )
        }.toByteArray()

        val bglBytes = packBglArchive(
            version = 1,
            extraHeaderBytes = ByteArray(0), // Offset mínimo padrão = 6
            uncompressedBlocks = rawBlocks
        )

        val entries = parser.parseEntries { ByteArrayInputStream(bglBytes) }.toList()
        assertEquals(1, entries.size)
        assertEquals("ação", entries[0].headword)
        assertEquals("Ato ou efeito de agir — realização.", entries[0].definition)
        assertEquals(listOf("atuação"), entries[0].synonyms)
    }

    @Test
    fun `throws DictionaryParseException on invalid BGL header or corrupt GZIP stream`() = runTest {
        val invalidHeader = byteArrayOf(0x00, 0x01, 0x02, 0x03, 0x00, 0x06, 0x1F, 0x8B.toByte())
        try {
            parser.parseEntries { ByteArrayInputStream(invalidHeader) }.toList()
            fail("Esperava DictionaryParseException para assinatura BGL inválida.")
        } catch (expected: DictionaryParseException) {
            assertTrue(expected.message!!.contains("Assinatura", ignoreCase = true))
        }

        // Assinatura BGL válida (offset = 6), porém bytes seguintes não são um stream GZIP válido
        val validHeaderCorruptGzip = byteArrayOf(
            0x12, 0x34, 0x00, 0x01,
            0x00, 0x06,
            0xDE.toByte(), 0xAD.toByte(), 0xBE.toByte(), 0xEF.toByte()
        )
        try {
            parser.parseEntries { ByteArrayInputStream(validHeaderCorruptGzip) }.toList()
            fail("Esperava DictionaryParseException para payload GZIP corrompido.")
        } catch (expected: DictionaryParseException) {
            assertTrue(expected.message!!.contains("GZIP", ignoreCase = true))
        }
    }

    // --- Helpers para construção determinística de arquivos binários .bgl nos testes ---

    private fun packBglArchive(
        version: Int,
        extraHeaderBytes: ByteArray,
        uncompressedBlocks: ByteArray
    ): ByteArray {
        val out = ByteArrayOutputStream()
        val gzipOffset = 6 + extraHeaderBytes.size
        // Assinatura 0x12 0x34 0x00 (0x01|0x02) + uint16 big-endian do offset GZIP
        out.write(
            byteArrayOf(
                0x12,
                0x34,
                0x00,
                version.toByte(),
                ((gzipOffset ushr 8) and 0xFF).toByte(),
                (gzipOffset and 0xFF).toByte()
            )
        )
        out.write(extraHeaderBytes)
        GZIPOutputStream(out).use { gzip ->
            gzip.write(uncompressedBlocks)
        }
        return out.toByteArray()
    }

    private fun ByteArrayOutputStream.writeBglBlock(type: Int, payload: ByteArray) {
        val len = payload.size
        when {
            // Comprimento inline no nibble superior quando 0 <= len <= 11 (lenSpec = len + 4)
            len in 0..11 -> {
                val specifier = ((len + 4) shl 4) or (type and 0x0F)
                write(specifier)
            }
            // 1 byte extra de tamanho (lenSpec = 0)
            len <= 0xFF -> {
                val specifier = (0 shl 4) or (type and 0x0F)
                write(specifier)
                write(len and 0xFF)
            }
            // 2 bytes extras de tamanho big-endian (lenSpec = 1)
            len <= 0xFFFF -> {
                val specifier = (1 shl 4) or (type and 0x0F)
                write(specifier)
                write((len ushr 8) and 0xFF)
                write(len and 0xFF)
            }
            // 4 bytes extras de tamanho big-endian (lenSpec = 3)
            else -> {
                val specifier = (3 shl 4) or (type and 0x0F)
                write(specifier)
                writeInt32BE(len)
            }
        }
        write(payload)
    }

    private fun buildStandardEntryPayload(
        headword: String,
        definitionHtml: String,
        partOfSpeechIndex: Int?,
        phonetic: String?,
        alternates: List<String>,
        charset: Charset
    ): ByteArray {
        val out = ByteArrayOutputStream()
        val hwBytes = headword.toByteArray(charset)
        out.write(hwBytes.size and 0xFF)
        out.write(hwBytes)

        val defStream = ByteArrayOutputStream()
        defStream.write(definitionHtml.toByteArray(charset))
        if (partOfSpeechIndex != null) {
            defStream.write(byteArrayOf(0x14, 0x02, (0x30 + partOfSpeechIndex).toByte()))
        }
        if (phonetic != null) {
            val phBytes = phonetic.toByteArray(charset)
            if (partOfSpeechIndex == null) {
                defStream.write(0x14)
            }
            defStream.write(0x50)
            defStream.write(0x1B)
            defStream.write(phBytes.size and 0xFF)
            defStream.write(phBytes)
        }

        val defBytes = defStream.toByteArray()
        out.write((defBytes.size ushr 8) and 0xFF)
        out.write(defBytes.size and 0xFF)
        out.write(defBytes)

        for (alt in alternates) {
            val altBytes = alt.toByteArray(charset)
            out.write(altBytes.size and 0xFF)
            out.write(altBytes)
        }
        return out.toByteArray()
    }

    private fun buildType11EntryPayload(
        headword: String,
        definitionHtml: String,
        alternates: List<String>,
        charset: Charset
    ): ByteArray {
        val out = ByteArrayOutputStream()
        out.write(0x00) // Byte inicial de flag do tipo 11

        val hwBytes = headword.toByteArray(charset)
        out.writeInt32BE(hwBytes.size)
        out.write(hwBytes)

        out.writeInt32BE(alternates.size)
        for (alt in alternates) {
            val altBytes = alt.toByteArray(charset)
            out.writeInt32BE(altBytes.size)
            out.write(altBytes)
        }

        val defBytes = definitionHtml.toByteArray(charset)
        out.writeInt32BE(defBytes.size)
        out.write(defBytes)
        return out.toByteArray()
    }

    private fun ByteArrayOutputStream.writeInt32BE(value: Int) {
        write((value ushr 24) and 0xFF)
        write((value ushr 16) and 0xFF)
        write((value ushr 8) and 0xFF)
        write(value and 0xFF)
    }
}
