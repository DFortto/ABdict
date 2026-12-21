// Copyright (c) 2026 DFortto. Licensed under GNU GPLv3.
package io.github.dfortto.abdict.data.parser

import io.github.dfortto.abdict.domain.parser.DictionaryFormat
import io.github.dfortto.abdict.domain.parser.DictionaryInputSource
import io.github.dfortto.abdict.domain.parser.DictionaryParseException
import io.github.dfortto.abdict.domain.parser.DictionaryParserRegistry
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import org.apache.commons.compress.archivers.tar.TarArchiveEntry
import org.apache.commons.compress.archivers.tar.TarArchiveOutputStream
import org.apache.commons.compress.compressors.bzip2.BZip2CompressorOutputStream
import org.apache.commons.compress.compressors.xz.XZCompressorOutputStream
import org.apache.commons.compress.compressors.zstandard.ZstdCompressorOutputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.charset.Charset
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.util.zip.Deflater
import java.util.zip.DeflaterOutputStream
import java.util.zip.GZIPOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class Ld2AndTarBz2ParserTest {

    @Test
    fun `DictionaryParserRegistry routes ld2, tar_bz2, tbz2, bgl and tsv accurately`() {
        val registry = DictionaryParserRegistry()

        assertTrue(registry.resolve("lingoes_en_pt.ld2") is Ld2Parser)
        assertTrue(registry.resolve("LINGOES.LD2") is Ld2Parser)
        assertTrue(registry.resolve("stardict_pt_br.tar.bz2") is StarDictParser)
        assertTrue(registry.resolve("stardict_pt_br.tbz2") is StarDictParser)
        assertTrue(registry.resolve("freedict-eng-por-0.3.stardict.tar.xz") is StarDictParser)
        assertTrue(registry.resolve("freedict-eng-deu.txz") is StarDictParser)
        assertTrue(registry.resolve("en-pt.tar.zst") is StarDictParser)
        assertTrue(registry.resolve("dict-pt-pt.zip") is StarDictParser)
        assertTrue(registry.resolve("stardict-en.tar.gz") is StarDictParser)
        assertTrue(registry.resolve("babylon.bgl") is BglParser)
        assertTrue(registry.resolve("glossario.tsv") is TsvDictionaryParser)

        assertEquals(DictionaryFormat.LD2, DictionaryFormat.fromFileName("dict.ld2"))
        assertEquals(DictionaryFormat.STARDICT, DictionaryFormat.fromFileName("dict.tar.bz2"))
        assertEquals(DictionaryFormat.STARDICT, DictionaryFormat.fromFileName("dict.tbz2"))
        assertEquals(DictionaryFormat.STARDICT, DictionaryFormat.fromFileName("freedict-eng-por.stardict.tar.xz"))
        assertEquals(DictionaryFormat.STARDICT, DictionaryFormat.fromFileName("freedict-eng-por.txz"))
        assertEquals(DictionaryFormat.STARDICT, DictionaryFormat.fromFileName("en-pt.tar.zst"))
        assertEquals(DictionaryFormat.STARDICT, DictionaryFormat.fromFileName("dict-pt-pt.zip"))
        assertEquals(DictionaryFormat.STARDICT, DictionaryFormat.fromFileName("stardict.tar.gz"))
    }

    @Test
    fun `Ld2Parser reads header, inflates Zlib stream, decodes UTF-16LE words and cleans Lingoes XML`() = runTest {
        val tempCacheDir = Files.createTempDirectory("ld2_test_cache").toFile()
        try {
            val ld2Parser = Ld2Parser(cacheRootProvider = { tempCacheDir })

            val ld2Bytes = buildSampleLd2Binary(
                wordCharset = StandardCharsets.UTF_16LE,
                wordCharsetCode = Ld2Parser.CHARSET_CODE_UTF16LE,
                xmlCharset = StandardCharsets.UTF_8,
                xmlCharsetCode = Ld2Parser.CHARSET_CODE_UTF8,
                entries = listOf(
                    RawLd2EntrySpec(
                        word = "casa",
                        xml = """<C><F><H><M>ˈka.zɐ</M><U>subst.</U><I><N><font color="#FF0000"><b>house</b></font>; veja <x K="moradia">moradia</x></N><Q>Voltei para casa.</Q></I></H></F></C>"""
                    ),
                    RawLd2EntrySpec(
                        word = "efêmero",
                        xml = """<C><F><H><U>adj.</U><I><N><span style="color: blue">ephemeral</span>; fugaz</N></I></H></F></C>"""
                    ),
                    // Entrada 2 referencia o XML da entrada 0 ("casa") via refs = 1
                    RawLd2EntrySpec(
                        word = "lar",
                        xml = "",
                        refIndices = listOf(0)
                    )
                )
            )

            val source = DictionaryInputSource { ByteArrayInputStream(ld2Bytes) }

            assertTrue(ld2Parser.canParse("dicionario.ld2"))
            assertTrue(ld2Parser.canParse("sem_ext", ld2Bytes.copyOfRange(0, 8)))

            val metadata = ld2Parser.parseMetadata("lingoes_pt_en.ld2", source)
            assertEquals(DictionaryFormat.LD2, metadata.format)
            assertEquals("lingoes_pt_en", metadata.title)
            assertEquals("2.0", metadata.version)
            assertEquals(3, metadata.estimatedEntryCount)

            val parsedEntries = ld2Parser.parseEntries(source).toList()
            assertEquals(3, parsedEntries.size)

            val first = parsedEntries[0]
            assertEquals("casa", first.headword)
            assertEquals("/ˈka.zɐ/", first.phonetic)
            assertEquals("subst.", first.partOfSpeech)
            assertEquals(listOf("Voltei para casa."), first.examples)
            assertTrue(first.definition.contains("house"))
            assertTrue(first.definition.contains("moradia"))
            assertNotNull(first.definitionHtml)
            assertFalse(first.definitionHtml!!.contains("#FF0000", ignoreCase = true))
            assertTrue(first.definitionHtml!!.contains("""href="bword://moradia""""))

            val second = parsedEntries[1]
            assertEquals("efêmero", second.headword)
            assertEquals("adj.", second.partOfSpeech)
            assertFalse(second.definitionHtml.orEmpty().contains("color: blue", ignoreCase = true))

            val third = parsedEntries[2]
            assertEquals("lar", third.headword)
            assertTrue(third.definition.contains("house"))

            // Confirma limpeza dos temporários no cacheDir após a leitura
            assertEquals(emptyList<String>(), tempCacheDir.list()?.toList().orEmpty())
        } finally {
            tempCacheDir.deleteRecursively()
        }
    }

    @Test
    fun `TarBz2StarDictExtractor streams tar_bz2 to cacheDir, parses StarDict and cleans up in finally`() = runTest {
        val tempCacheDir = Files.createTempDirectory("tarbz2_test_cache").toFile()
        try {
            val extractor = TarBz2StarDictExtractor(cacheRootProvider = { tempCacheDir })
            val starDictParser = StarDictParser(cacheRootProvider = { tempCacheDir })

            val archiveBytes = buildSampleStarDictTarBz2()
            val source = DictionaryInputSource { ByteArrayInputStream(archiveBytes) }

            val (metadata, entries) = extractor.withExtractedBundle("stardict_sample.tar.bz2", source) { bundle ->
                assertTrue(bundle.workingDir.exists())
                val meta = starDictParser.parseMetadataFromBundle("stardict_sample.tar.bz2", bundle)
                val list = starDictParser.parseEntriesFromBundle(bundle).toList()
                meta to list
            }

            assertEquals("StarDict Teste PT", metadata.title)
            assertEquals(2, entries.size)
            assertEquals("algoritmo", entries[0].headword)
            assertEquals("Sequência finita de instruções.", entries[0].definition)
            assertEquals("léxico", entries[1].headword)
            assertTrue(entries[1].definition.contains("Conjunto de vocábulos"))

            // Todos os arquivos extraídos devem ter sido apagados pelo bloco finally
            assertEquals(emptyList<String>(), tempCacheDir.list()?.toList().orEmpty())

            // Valida limpeza do finally mesmo em caso de falha/exceção
            try {
                extractor.withExtractedBundle("corrompido.tar.bz2", DictionaryInputSource {
                    ByteArrayInputStream("nao_eh_bzip2".toByteArray())
                }) { }
                fail("Esperava DictionaryParseException para arquivo .tar.bz2 inválido.")
            } catch (_: DictionaryParseException) {
                // Esperado
            }
            assertEquals(emptyList<String>(), tempCacheDir.list()?.toList().orEmpty())
        } finally {
            tempCacheDir.deleteRecursively()
        }
    }

    @Test
    fun `TarBz2StarDictExtractor streams FreeDict tar_xz archive, parses StarDict and cleans cache`() = runTest {
        val tempCacheDir = Files.createTempDirectory("tarxz_test_cache").toFile()
        try {
            val extractor = TarBz2StarDictExtractor(cacheRootProvider = { tempCacheDir })
            val starDictParser = StarDictParser(cacheRootProvider = { tempCacheDir })

            val archiveBytes = buildSampleStarDictTarXz()
            val source = DictionaryInputSource { ByteArrayInputStream(archiveBytes) }

            assertTrue(starDictParser.canParse("freedict-eng-por-0.3.stardict.tar.xz"))

            val (metadata, entries) = extractor.withExtractedBundle("freedict-eng-por-0.3.stardict.tar.xz", source) { bundle ->
                val meta = starDictParser.parseMetadataFromBundle("freedict-eng-por-0.3.stardict.tar.xz", bundle)
                val list = starDictParser.parseEntriesFromBundle(bundle).toList()
                meta to list
            }

            assertEquals("FreeDict English-Portuguese", metadata.title)
            assertEquals(2, entries.size)
            assertEquals("book", entries[0].headword)
            assertEquals("livro", entries[0].definition)
            assertEquals("library", entries[1].headword)
            assertEquals("biblioteca", entries[1].definition)

            assertEquals(emptyList<String>(), tempCacheDir.list()?.toList().orEmpty())
        } finally {
            tempCacheDir.deleteRecursively()
        }
    }

    @Test
    fun `TarBz2StarDictExtractor extracts tar_zst, tar_gz, and nested zip StarDict archives cleanly`() = runTest {
        val tempCacheDir = Files.createTempDirectory("multi_archive_test_cache").toFile()
        try {
            val extractor = TarBz2StarDictExtractor(cacheRootProvider = { tempCacheDir })
            val starDictParser = StarDictParser(cacheRootProvider = { tempCacheDir })

            val cases = listOf(
                "en-pt.tar.zst" to buildSampleStarDictArchive(format = "tar.zst"),
                "en-pt.tar.gz" to buildSampleStarDictArchive(format = "tar.gz"),
                "dict-pt-pt.zip" to buildSampleStarDictArchive(format = "zip")
            )

            for ((fileName, bytes) in cases) {
                assertTrue("Expected StarDictParser to accept $fileName", starDictParser.canParse(fileName))
                val source = DictionaryInputSource { ByteArrayInputStream(bytes) }
                val (metadata, entries) = extractor.withExtractedBundle(fileName, source) { bundle ->
                    val meta = starDictParser.parseMetadataFromBundle(fileName, bundle)
                    val list = starDictParser.parseEntriesFromBundle(bundle).toList()
                    meta to list
                }
                assertEquals("Wiktionary Sample", metadata.title)
                assertEquals(2, entries.size)
                assertEquals("book", entries[0].headword)
                assertEquals("livro", entries[0].definition)
                assertEquals("library", entries[1].headword)
                assertEquals("biblioteca", entries[1].definition)
                assertEquals(emptyList<String>(), tempCacheDir.list()?.toList().orEmpty())
            }
        } finally {
            tempCacheDir.deleteRecursively()
        }
    }

    @Test
    fun `TarBz2StarDictExtractor accepts root dot-slash entries and dot-slash prefixed Wiktionary tar_zst files`() = runTest {
        val tempCacheDir = Files.createTempDirectory("tarzst_dotslash_cache").toFile()
        try {
            val extractor = TarBz2StarDictExtractor(cacheRootProvider = { tempCacheDir })
            val starDictParser = StarDictParser(cacheRootProvider = { tempCacheDir })

            val archiveBytes = buildWiktionaryDotSlashTarZst()
            val source = DictionaryInputSource { ByteArrayInputStream(archiveBytes) }

            val (metadata, entries) = extractor.withExtractedBundle("en-pt.tar.zst", source) { bundle ->
                val meta = starDictParser.parseMetadataFromBundle("en-pt.tar.zst", bundle)
                val list = starDictParser.parseEntriesFromBundle(bundle).toList()
                meta to list
            }

            assertEquals("Wiktionary DotSlash", metadata.title)
            assertEquals(2, entries.size)
            assertEquals("book", entries[0].headword)
            assertEquals("livro", entries[0].definition)
            assertEquals("library", entries[1].headword)
            assertEquals("biblioteca", entries[1].definition)
            assertEquals(emptyList<String>(), tempCacheDir.list()?.toList().orEmpty())
        } finally {
            tempCacheDir.deleteRecursively()
        }
    }

    @Test
    fun `resolveSafeArchiveOutputFile accepts dot-slash paths and blocks path traversal and absolute paths`() {
        val targetDir = Files.createTempDirectory("safe_path_validator").toFile()
        try {
            // Entradas raiz "." e "./" são permitidas e retornam null (ignoradas com segurança)
            assertEquals(null, TarBz2StarDictExtractor.resolveSafeArchiveOutputFile(targetDir, "./", isDirectory = true))
            assertEquals(null, TarBz2StarDictExtractor.resolveSafeArchiveOutputFile(targetDir, ".", isDirectory = true))

            // Arquivos com prefixo "./" são aceitos e resolvidos dentro de targetDir
            val resolved = TarBz2StarDictExtractor.resolveSafeArchiveOutputFile(
                targetDir = targetDir,
                entryName = "./en-pt/en-pt.ifo",
                isDirectory = false
            )
            assertTrue(resolved != null)
            assertEquals(
                java.io.File(targetDir.canonicalFile, "en-pt/en-pt.ifo").canonicalPath,
                resolved!!.canonicalPath
            )

            // Tentativas reais de Tar Slip / Zip Slip e caminhos absolutos devem lançar SecurityException
            val maliciousPaths = listOf(
                "../evil.txt",
                "sub/../../evil.txt",
                "/tmp/evil.txt",
                "/etc/passwd"
            )
            for (badPath in maliciousPaths) {
                try {
                    TarBz2StarDictExtractor.resolveSafeArchiveOutputFile(
                        targetDir = targetDir,
                        entryName = badPath,
                        isDirectory = false
                    )
                    fail("Esperava SecurityException para caminho malicioso: $badPath")
                } catch (_: SecurityException) {
                    // Esperado
                }
            }
        } finally {
            targetDir.deleteRecursively()
        }
    }

    @Test
    fun `TarBz2StarDictExtractor rejects malicious Tar Slip entries during tar_zst extraction`() = runTest {
        val tempCacheDir = Files.createTempDirectory("tarslip_block_cache").toFile()
        try {
            val extractor = TarBz2StarDictExtractor(cacheRootProvider = { tempCacheDir })

            val maliciousNames = listOf("../evil.txt", "sub/../../evil.txt", "/tmp/evil.txt")
            for (badName in maliciousNames) {
                val badTarZst = ByteArrayOutputStream().also { out ->
                    ZstdCompressorOutputStream(out).use { zstOut ->
                        TarArchiveOutputStream(zstOut, "UTF-8").use { tarOut ->
                            val payload = "pwned".toByteArray(StandardCharsets.UTF_8)
                            val entry = TarArchiveEntry(badName, true).apply { size = payload.size.toLong() }
                            tarOut.putArchiveEntry(entry)
                            tarOut.write(payload)
                            tarOut.closeArchiveEntry()
                        }
                    }
                }.toByteArray()

                try {
                    extractor.withExtractedBundle("malicious.tar.zst", DictionaryInputSource {
                        ByteArrayInputStream(badTarZst)
                    }) { }
                    fail("Esperava SecurityException ao extrair entrada TAR maliciosa: $badName")
                } catch (_: SecurityException) {
                    // Esperado
                }
                assertEquals(emptyList<String>(), tempCacheDir.list()?.toList().orEmpty())
            }
        } finally {
            tempCacheDir.deleteRecursively()
        }
    }

    // --- Builders determinísticos de formatos binários (.ld2 e .tar.bz2) para testes JVM ---

    private data class RawLd2EntrySpec(
        val word: String,
        val xml: String,
        val refIndices: List<Int> = emptyList()
    )

    private fun buildSampleLd2Binary(
        wordCharset: Charset,
        wordCharsetCode: Int,
        xmlCharset: Charset,
        xmlCharsetCode: Int,
        entries: List<RawLd2EntrySpec>
    ): ByteArray {
        val wordsStream = ByteArrayOutputStream()
        val xmlStream = ByteArrayOutputStream()
        val indexStream = ByteArrayOutputStream()

        fun ByteArrayOutputStream.writeIntLE(v: Int) {
            val b = ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(v).array()
            write(b)
        }

        for (entry in entries) {
            val wordStart = wordsStream.size()
            val xmlStart = xmlStream.size()

            for (ref in entry.refIndices) {
                wordsStream.writeIntLE(ref)
            }
            wordsStream.write(entry.word.toByteArray(wordCharset))
            xmlStream.write(entry.xml.toByteArray(xmlCharset))

            indexStream.writeIntLE(wordStart)
            indexStream.writeIntLE(xmlStart)
            indexStream.write(0) // flags
            indexStream.write(entry.refIndices.size and 0xFF) // refs
        }

        // Registro sentinela final (N + 1) com os limites totais de words e xml
        indexStream.writeIntLE(wordsStream.size())
        indexStream.writeIntLE(xmlStream.size())
        indexStream.write(0)
        indexStream.write(0)

        val inflatedPayload = indexStream.toByteArray() + wordsStream.toByteArray() + xmlStream.toByteArray()

        // Comprime o payload usando Zlib padrão (RFC-1950 header 0x78 ...)
        val compressedChunk = ByteArrayOutputStream().also { baos ->
            val deflater = Deflater(Deflater.DEFAULT_COMPRESSION, false)
            try {
                DeflaterOutputStream(baos, deflater).use { dos ->
                    dos.write(inflatedPayload)
                }
            } finally {
                deflater.end()
            }
        }.toByteArray()

        val out = ByteArrayOutputStream()

        // 1. Cabeçalho externo de 96 bytes (0x60)
        val topHeader = ByteBuffer.allocate(0x60).order(ByteOrder.LITTLE_ENDIAN)
        topHeader.put(0, 0x3F.toByte()) // '?'
        topHeader.put(1, 0x4C.toByte()) // 'L'
        topHeader.put(2, 0x44.toByte()) // 'D'
        topHeader.put(3, 0x32.toByte()) // '2'
        topHeader.putShort(0x18, 2)     // major = 2
        topHeader.putShort(0x1A, 0)     // minor = 0
        topHeader.putInt(0x5C, 0)       // offsetData = 0 + 0x60 = 0x60
        out.write(topHeader.array())

        // 2. Cabeçalho comprimido na posição pos = 0x60 (tipo = 3, sem bloco extra de info)
        val indexArrayBytes = entries.size * 4
        // Estrutura após offsetIndex (pos + 28):
        // [idxArray: entries.size * 4]
        // [compressedDataHeader prefix: 8 bytes]
        // [streamOffsetsTable: 2 ints = 8 bytes -> (0, compressedChunk.size)]
        // [compressedChunk]
        val totalRemainingAfterPosPlus8 = 20 + indexArrayBytes + 8 + 8 + compressedChunk.size

        val dictHeader = ByteBuffer.allocate(28).order(ByteOrder.LITTLE_ENDIAN)
        dictHeader.putInt(0, 3) // dictType = 3
        dictHeader.putInt(4, totalRemainingAfterPosPlus8) // limit = pos + getInt(pos + 4) + 8
        dictHeader.putInt(8, indexArrayBytes) // offsetCompressedDataHeader = indexArrayBytes + offsetIndex
        dictHeader.putInt(12, indexStream.size()) // inflatedWordsIndexLength
        dictHeader.putInt(16, wordsStream.size()) // inflatedWordsLength
        dictHeader.putInt(20, xmlStream.size()) // inflatedXmlLength
        dictHeader.put(24, wordCharsetCode.toByte())
        dictHeader.put(25, xmlCharsetCode.toByte())
        out.write(dictHeader.array())

        // 3. idxArray (entries.size inteiros de 4 bytes)
        for (i in entries.indices) {
            out.writeIntLE(i)
        }

        // 4. Prefixo de 8 bytes do compressedDataHeader + tabela de offsets Zlib [0, compressedChunk.size]
        out.write(ByteArray(8))
        out.writeIntLE(0)
        out.writeIntLE(compressedChunk.size)

        // 5. Payload Zlib comprimido
        out.write(compressedChunk)

        return out.toByteArray()
    }

    private fun buildSampleStarDictTarBz2(): ByteArray {
        val ifoBytes = """
            StarDict's dict ifo file
            version=2.4.2
            wordcount=2
            idxfilesize=36
            bookname=StarDict Teste PT
            sametypesequence=h
        """.trimIndent().toByteArray(StandardCharsets.UTF_8)

        val def1 = "Sequência finita de instruções.".toByteArray(StandardCharsets.UTF_8)
        val def2 = "<b>Conjunto de vocábulos</b> de uma língua.".toByteArray(StandardCharsets.UTF_8)

        val rawDictBytes = def1 + def2
        val dictDzBytes = ByteArrayOutputStream().also { baos ->
            GZIPOutputStream(baos).use { gz -> gz.write(rawDictBytes) }
        }.toByteArray()

        val idxBytes = ByteArrayOutputStream().also { baos ->
            DataOutputStream(baos).use { dos ->
                dos.write("algoritmo".toByteArray(StandardCharsets.UTF_8))
                dos.writeByte(0)
                dos.writeInt(0)
                dos.writeInt(def1.size)

                dos.write("léxico".toByteArray(StandardCharsets.UTF_8))
                dos.writeByte(0)
                dos.writeInt(def1.size)
                dos.writeInt(def2.size)
            }
        }.toByteArray()

        val tarBz2Out = ByteArrayOutputStream()
        BZip2CompressorOutputStream(tarBz2Out).use { bz2Out ->
            TarArchiveOutputStream(bz2Out, "UTF-8").use { tarOut ->
                fun addEntry(path: String, data: ByteArray) {
                    val entry = TarArchiveEntry(path).apply { size = data.size.toLong() }
                    tarOut.putArchiveEntry(entry)
                    tarOut.write(data)
                    tarOut.closeArchiveEntry()
                }
                addEntry("stardict-pt/teste.ifo", ifoBytes)
                addEntry("stardict-pt/teste.idx", idxBytes)
                addEntry("stardict-pt/teste.dict.dz", dictDzBytes)
            }
        }
        return tarBz2Out.toByteArray()
    }

    private fun buildSampleStarDictTarXz(): ByteArray {
        val ifoBytes = """
            StarDict's dict ifo file
            version=2.4.2
            wordcount=2
            idxfilesize=32
            bookname=FreeDict English-Portuguese
            sametypesequence=m
        """.trimIndent().toByteArray(StandardCharsets.UTF_8)

        val def1 = "livro".toByteArray(StandardCharsets.UTF_8)
        val def2 = "biblioteca".toByteArray(StandardCharsets.UTF_8)
        val rawDictBytes = def1 + def2
        val dictDzBytes = ByteArrayOutputStream().also { baos ->
            GZIPOutputStream(baos).use { gz -> gz.write(rawDictBytes) }
        }.toByteArray()

        val idxBytes = ByteArrayOutputStream().also { baos ->
            DataOutputStream(baos).use { dos ->
                dos.write("book".toByteArray(StandardCharsets.UTF_8))
                dos.writeByte(0)
                dos.writeInt(0)
                dos.writeInt(def1.size)

                dos.write("library".toByteArray(StandardCharsets.UTF_8))
                dos.writeByte(0)
                dos.writeInt(def1.size)
                dos.writeInt(def2.size)
            }
        }.toByteArray()

        val tarXzOut = ByteArrayOutputStream()
        XZCompressorOutputStream(tarXzOut).use { xzOut ->
            TarArchiveOutputStream(xzOut, "UTF-8").use { tarOut ->
                fun addEntry(path: String, data: ByteArray) {
                    val entry = TarArchiveEntry(path).apply { size = data.size.toLong() }
                    tarOut.putArchiveEntry(entry)
                    tarOut.write(data)
                    tarOut.closeArchiveEntry()
                }
                addEntry("eng-por/eng-por.ifo", ifoBytes)
                addEntry("eng-por/eng-por.idx", idxBytes)
                addEntry("eng-por/eng-por.dict.dz", dictDzBytes)
            }
        }
        return tarXzOut.toByteArray()
    }

    private fun buildSampleStarDictArchive(format: String): ByteArray {
        val ifoBytes = """
            StarDict's dict ifo file
            version=2.4.2
            wordcount=2
            idxfilesize=32
            bookname=Wiktionary Sample
            sametypesequence=m
        """.trimIndent().toByteArray(StandardCharsets.UTF_8)

        val def1 = "livro".toByteArray(StandardCharsets.UTF_8)
        val def2 = "biblioteca".toByteArray(StandardCharsets.UTF_8)
        val rawDictBytes = def1 + def2
        val dictDzBytes = ByteArrayOutputStream().also { baos ->
            GZIPOutputStream(baos).use { gz -> gz.write(rawDictBytes) }
        }.toByteArray()

        val idxBytes = ByteArrayOutputStream().also { baos ->
            DataOutputStream(baos).use { dos ->
                dos.write("book".toByteArray(StandardCharsets.UTF_8))
                dos.writeByte(0)
                dos.writeInt(0)
                dos.writeInt(def1.size)

                dos.write("library".toByteArray(StandardCharsets.UTF_8))
                dos.writeByte(0)
                dos.writeInt(def1.size)
                dos.writeInt(def2.size)
            }
        }.toByteArray()

        // Coloca os arquivos dentro de subpasta aninhada para validar busca recursiva
        val entries = listOf(
            "nested/stardict/sample.ifo" to ifoBytes,
            "nested/stardict/sample.idx" to idxBytes,
            "nested/stardict/sample.dict.dz" to dictDzBytes
        )

        if (format == "zip") {
            val zipBaos = ByteArrayOutputStream()
            ZipOutputStream(zipBaos).use { zos ->
                for ((path, data) in entries) {
                    zos.putNextEntry(ZipEntry(path))
                    zos.write(data)
                    zos.closeEntry()
                }
            }
            return zipBaos.toByteArray()
        }

        val out = ByteArrayOutputStream()
        val compressor = when (format) {
            "tar.zst" -> ZstdCompressorOutputStream(out)
            "tar.gz" -> GZIPOutputStream(out)
            else -> error("Unsupported test archive format: $format")
        }
        compressor.use { compressedOut ->
            TarArchiveOutputStream(compressedOut, "UTF-8").use { tarOut ->
                for ((path, data) in entries) {
                    val entry = TarArchiveEntry(path).apply { size = data.size.toLong() }
                    tarOut.putArchiveEntry(entry)
                    tarOut.write(data)
                    tarOut.closeArchiveEntry()
                }
            }
        }
        return out.toByteArray()
    }

    private fun buildWiktionaryDotSlashTarZst(): ByteArray {
        val ifoBytes = """
            StarDict's dict ifo file
            version=2.4.2
            wordcount=2
            idxfilesize=32
            bookname=Wiktionary DotSlash
            sametypesequence=m
        """.trimIndent().toByteArray(StandardCharsets.UTF_8)

        val def1 = "livro".toByteArray(StandardCharsets.UTF_8)
        val def2 = "biblioteca".toByteArray(StandardCharsets.UTF_8)
        val dictDzBytes = ByteArrayOutputStream().also { baos ->
            GZIPOutputStream(baos).use { gz -> gz.write(def1 + def2) }
        }.toByteArray()

        val idxBytes = ByteArrayOutputStream().also { baos ->
            DataOutputStream(baos).use { dos ->
                dos.write("book".toByteArray(StandardCharsets.UTF_8))
                dos.writeByte(0)
                dos.writeInt(0)
                dos.writeInt(def1.size)

                dos.write("library".toByteArray(StandardCharsets.UTF_8))
                dos.writeByte(0)
                dos.writeInt(def1.size)
                dos.writeInt(def2.size)
            }
        }.toByteArray()

        val out = ByteArrayOutputStream()
        ZstdCompressorOutputStream(out).use { zstOut ->
            TarArchiveOutputStream(zstOut, "UTF-8").use { tarOut ->
                // Entradas raiz "." e "./" exatamente como geradas por `tar -cf ... .` no Wiktionary
                for (dirName in listOf("./", ".", "./en-pt/")) {
                    tarOut.putArchiveEntry(TarArchiveEntry(dirName))
                    tarOut.closeArchiveEntry()
                }
                val files = listOf(
                    "./en-pt/en-pt.ifo" to ifoBytes,
                    "./en-pt/en-pt.idx" to idxBytes,
                    "./en-pt/en-pt.dict.dz" to dictDzBytes
                )
                for ((path, data) in files) {
                    val entry = TarArchiveEntry(path).apply { size = data.size.toLong() }
                    tarOut.putArchiveEntry(entry)
                    tarOut.write(data)
                    tarOut.closeArchiveEntry()
                }
            }
        }
        return out.toByteArray()
    }
}
