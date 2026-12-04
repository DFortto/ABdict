// Copyright (c) 2026 DFortto. Licensed under GNU GPLv3.
package io.github.dfortto.abdict.data.parser

import io.github.dfortto.abdict.domain.parser.DictionaryFormat
import io.github.dfortto.abdict.domain.parser.DictionaryInputSource
import io.github.dfortto.abdict.domain.parser.DictionaryMetadata
import io.github.dfortto.abdict.domain.parser.DictionaryParseException
import io.github.dfortto.abdict.domain.parser.DictionaryParser
import io.github.dfortto.abdict.domain.parser.ParsedDictionaryEntry
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.withContext
import java.io.BufferedInputStream
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.channels.FileChannel
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction
import java.nio.charset.StandardCharsets
import java.util.UUID
import java.util.zip.GZIPInputStream
import java.util.zip.Inflater
import java.util.zip.InflaterInputStream

/**
 * Implementação de [DictionaryParser] para dicionários **Lingoes (`.ld2`)**.
 *
 * Características de arquitetura e baixo consumo de RAM:
 * 1. Lê o cabeçalho `.ld2` (`?LD2`, ponteiro em `0x5C + 0x60`, cabeçalho do dicionário comprimido,
 *    tamanhos inflados e códigos/detecção de charset `UTF-8` / `UTF-16LE` / `UTF-16BE` / `EUC-JP`).
 * 2. Descomprime os blocos Zlib/Deflate/GZIP via streaming diretamente para um arquivo temporário
 *    no `cacheDir` (apagado sempre no bloco `finally`), sem alocar o arquivo inteiro na RAM.
 * 3. Percorre a tabela de offsets de 10 bytes por entrada via `FileChannel`, resolvendo referências
 *    cruzadas, decodificando `headword` e definições XML/HTML em `UTF-8` ou `UTF-16LE`, limpando
 *    tags XML proprietárias do Lingoes e cores fixas antigas para o tema **Material You**, e
 *    emitindo os verbetes de forma preguiçosa (`Flow`) para gravação em lotes de 1.000 no Room/FTS5.
 */
class Ld2Parser(
    private val cacheRootProvider: () -> File = { File(System.getProperty("java.io.tmpdir") ?: "/tmp") }
) : DictionaryParser {

    override val supportedFormats: Set<DictionaryFormat> = setOf(DictionaryFormat.LD2)

    override fun canParse(fileName: String, magicBytes: ByteArray?): Boolean {
        if (magicBytes != null && magicBytes.size >= 4 && hasValidLd2Signature(magicBytes)) {
            return true
        }
        val ext = fileName.substringAfterLast('.', missingDelimiterValue = "").lowercase()
        return ext in DictionaryFormat.LD2.extensions
    }

    override suspend fun parseMetadata(
        fileName: String,
        source: DictionaryInputSource
    ): DictionaryMetadata = withContext(Dispatchers.IO) {
        val tempRawFile = copySourceToTempFile(source, prefix = "ld2_meta_")
        try {
            RandomAccessFile(tempRawFile, "r").use { raf ->
                val header = parseLd2Header(raf.channel)
                val baseName = fileName.substringBeforeLast('.')
                val slug = baseName.lowercase().replace(Regex("[^a-z0-9_-]"), "_").ifEmpty { "lingoes_ld2" }
                DictionaryMetadata(
                    code = slug,
                    title = baseName,
                    sourceLanguage = "und",
                    targetLanguage = "und",
                    version = "${header.versionMajor}.${header.versionMinor}",
                    estimatedEntryCount = header.entriesCount.takeIf { it > 0 },
                    format = DictionaryFormat.LD2
                )
            }
        } finally {
            runCatching { tempRawFile.delete() }
        }
    }

    override fun parseEntries(source: DictionaryInputSource): Flow<ParsedDictionaryEntry> = flow {
        val cacheRoot = cacheRootProvider()
        cacheRoot.mkdirs()
        val tempRawFile = copySourceToTempFile(source, prefix = "ld2_src_")
        val tempInflatedFile = File(cacheRoot, "ld2_inflated_${UUID.randomUUID()}.bin")

        try {
            val header = RandomAccessFile(tempRawFile, "r").use { rawRaf ->
                val parsedHeader = parseLd2Header(rawRaf.channel)
                inflateStreamsToDisk(
                    rawFile = tempRawFile,
                    header = parsedHeader,
                    outputFile = tempInflatedFile
                )
                parsedHeader
            }

            RandomAccessFile(tempInflatedFile, "r").use { inflatedRaf ->
                val channel = inflatedRaf.channel
                val totalInflatedSize = channel.size()
                if (totalInflatedSize <= 0L || header.entriesCount <= 0) return@use

                val offsetWords = header.inflatedWordsIndexLength.toLong()
                val offsetXml = offsetWords + header.inflatedWordsLength.toLong()

                val wordCharset = resolveSectionCharset(
                    channel = channel,
                    headerCode = header.wordCharsetCode,
                    sectionOffset = offsetWords,
                    sectionLength = header.inflatedWordsLength
                )
                val xmlCharset = resolveSectionCharset(
                    channel = channel,
                    headerCode = header.xmlCharsetCode,
                    sectionOffset = offsetXml,
                    sectionLength = header.inflatedXmlLength
                )

                val idxScratch = ByteBuffer.allocate(20).order(ByteOrder.LITTLE_ENDIAN)

                for (entryIdx in 0 until header.entriesCount) {
                    val idxRecord = readIndexRecord(
                        channel = channel,
                        entryIndex = entryIdx,
                        header = header,
                        scratch = idxScratch
                    ) ?: continue

                    val refOffsetsBytes = idxRecord.refs * 4
                    val wordByteStart = offsetWords + idxRecord.wordStart + refOffsetsBytes
                    val wordByteLen = idxRecord.wordEnd - idxRecord.wordStart - refOffsetsBytes
                    if (wordByteLen <= 0 || wordByteLen > MAX_WORD_BYTES || wordByteStart + wordByteLen > offsetXml) {
                        continue
                    }

                    val headword = decodeSlice(channel, wordByteStart, wordByteLen, wordCharset).trim()
                    if (headword.isEmpty()) continue

                    val xmlFragments = ArrayList<String>(1 + idxRecord.refs)

                    // Lê eventuais definições referenciadas (sinônimos/formas flexionadas apontando para outro índice)
                    for (r in 0 until idxRecord.refs) {
                        val refPos = offsetWords + idxRecord.wordStart + (r * 4L)
                        if (refPos + 4L <= offsetXml) {
                            val refTargetIdx = readInt32LE(channel, refPos)
                            if (refTargetIdx in 0 until header.entriesCount && refTargetIdx != entryIdx) {
                                val refRecord = readIndexRecord(
                                    channel = channel,
                                    entryIndex = refTargetIdx,
                                    header = header,
                                    scratch = idxScratch
                                )
                                if (refRecord != null) {
                                    val refXmlLen = refRecord.xmlEnd - refRecord.xmlStart
                                    val refXmlStart = offsetXml + refRecord.xmlStart
                                    if (refXmlLen in 1..MAX_XML_BYTES && refXmlStart + refXmlLen <= totalInflatedSize) {
                                        val frag = decodeSlice(channel, refXmlStart, refXmlLen, xmlCharset).trim()
                                        if (frag.isNotEmpty()) xmlFragments.add(frag)
                                    }
                                }
                            }
                        }
                    }

                    // Lê a própria fatia XML do verbete
                    val ownXmlLen = idxRecord.xmlEnd - idxRecord.xmlStart
                    val ownXmlStart = offsetXml + idxRecord.xmlStart
                    if (ownXmlLen in 1..MAX_XML_BYTES && ownXmlStart + ownXmlLen <= totalInflatedSize) {
                        val ownFrag = decodeSlice(channel, ownXmlStart, ownXmlLen, xmlCharset).trim()
                        if (ownFrag.isNotEmpty()) xmlFragments.add(ownFrag)
                    }

                    if (xmlFragments.isEmpty()) continue

                    val combinedRawXml = xmlFragments.distinct().joinToString(separator = "<br/>")
                    val normalized = normalizeLingoesXmlForMaterialYou(combinedRawXml)
                    if (normalized.plainText.isBlank()) continue

                    emit(
                        ParsedDictionaryEntry(
                            headword = BglParser.cleanHtmlAndEntities(headword).trim(),
                            definition = normalized.plainText,
                            definitionHtml = normalized.materialHtml,
                            phonetic = normalized.phonetic,
                            partOfSpeech = normalized.partOfSpeech,
                            examples = normalized.examples
                        )
                    )
                }
            }
        } finally {
            runCatching { tempRawFile.delete() }
            runCatching { tempInflatedFile.delete() }
        }
    }.flowOn(Dispatchers.IO)

    private suspend fun copySourceToTempFile(
        source: DictionaryInputSource,
        prefix: String
    ): File {
        val dir = cacheRootProvider()
        dir.mkdirs()
        val tempFile = File(dir, "${prefix}${UUID.randomUUID()}.ld2.tmp")
        val buffer = ByteArray(STREAM_BUFFER_SIZE)
        try {
            source.openStream().use { input ->
                FileOutputStream(tempFile).use { output ->
                    while (true) {
                        val n = input.read(buffer)
                        if (n <= 0) break
                        output.write(buffer, 0, n)
                    }
                }
            }
            return tempFile
        } catch (e: Exception) {
            runCatching { tempFile.delete() }
            throw DictionaryParseException("Falha ao ler stream do arquivo .ld2.", cause = e)
        }
    }

    private fun parseLd2Header(channel: FileChannel): Ld2Header {
        val fileSize = channel.size()
        if (fileSize < MIN_LD2_HEADER_SIZE) {
            throw DictionaryParseException("Arquivo .ld2 muito pequeno ou truncado ($fileSize bytes).")
        }

        val topHeader = ByteArray(MIN_LD2_HEADER_SIZE)
        readChannelFully(channel, 0L, topHeader)
        if (!hasValidLd2Signature(topHeader)) {
            throw DictionaryParseException("Assinatura binária .ld2 inválida: esperado '?LD2' (0x3F 0x4C 0x44 0x32).")
        }

        val topBuf = ByteBuffer.wrap(topHeader).order(ByteOrder.LITTLE_ENDIAN)
        val versionMajor = topBuf.getShort(0x18).toInt() and 0xFFFF
        val versionMinor = topBuf.getShort(0x1A).toInt() and 0xFFFF
        val offsetData = topBuf.getInt(0x5C).toLong() + 0x60L

        if (offsetData < 0x60L || offsetData + 12L > fileSize) {
            throw DictionaryParseException("Offset principal de dados .ld2 fora dos limites: $offsetData.")
        }

        val dictType = readInt32LE(channel, offsetData)
        val offsetWithInfo = readInt32LE(channel, offsetData + 4L).toLong() + offsetData + 12L

        val pos = when {
            dictType == 3 -> offsetData
            offsetWithInfo + 0x1CL <= fileSize -> offsetWithInfo
            else -> throw DictionaryParseException("Cabeçalho comprimido .ld2 inválido (tipo=$dictType).")
        }

        if (pos + 0x1CL > fileSize) {
            throw DictionaryParseException("Cabeçalho de índices .ld2 truncado na posição $pos.")
        }

        val limit = pos + readInt32LE(channel, pos + 4L).toLong() + 8L
        val offsetIndex = pos + 0x1CL
        val offsetCompressedDataHeader = readInt32LE(channel, pos + 8L).toLong() + offsetIndex
        val inflatedWordsIndexLength = readInt32LE(channel, pos + 12L)
        val inflatedWordsLength = readInt32LE(channel, pos + 16L)
        val inflatedXmlLength = readInt32LE(channel, pos + 20L)
        val wordCharsetCode = readUByte(channel, pos + 24L)
        val xmlCharsetCode = readUByte(channel, pos + 25L)

        if (inflatedWordsIndexLength < 0 || inflatedWordsLength < 0 || inflatedXmlLength < 0) {
            throw DictionaryParseException("Tamanhos descomprimidos inválidos no cabeçalho .ld2.")
        }

        if (offsetCompressedDataHeader + 12L > fileSize) {
            throw DictionaryParseException("Tabela de streams Deflate/Zlib fora dos limites do arquivo .ld2.")
        }

        // Lê a lista de offsets finais cumulativos dos blocos comprimidos Zlib/Deflate
        val deflateStreamEndOffsets = ArrayList<Int>()
        var cursor = offsetCompressedDataHeader + 8L
        var currentOffset = readInt32LE(channel, cursor)
        cursor += 4L

        while (cursor + 4L <= fileSize && (currentOffset.toLong() + cursor) < limit) {
            currentOffset = readInt32LE(channel, cursor)
            cursor += 4L
            deflateStreamEndOffsets.add(currentOffset)
        }

        val offsetCompressedData = cursor
        val definitionsFromIndexArray = ((offsetCompressedDataHeader - offsetIndex) / 4L).toInt()
        val maxRecordsInWordIdx = inflatedWordsIndexLength / INDEX_RECORD_BYTES
        val entriesCount = when {
            definitionsFromIndexArray in 1..maxRecordsInWordIdx -> {
                if (maxRecordsInWordIdx == definitionsFromIndexArray + 1) {
                    definitionsFromIndexArray
                } else {
                    definitionsFromIndexArray.coerceAtMost(maxRecordsInWordIdx)
                }
            }
            maxRecordsInWordIdx > 1 -> maxRecordsInWordIdx - 1
            else -> maxRecordsInWordIdx
        }

        return Ld2Header(
            versionMajor = versionMajor,
            versionMinor = versionMinor,
            entriesCount = entriesCount,
            inflatedWordsIndexLength = inflatedWordsIndexLength,
            inflatedWordsLength = inflatedWordsLength,
            inflatedXmlLength = inflatedXmlLength,
            wordCharsetCode = wordCharsetCode,
            xmlCharsetCode = xmlCharsetCode,
            offsetCompressedData = offsetCompressedData,
            deflateStreamEndOffsets = deflateStreamEndOffsets
        )
    }

    /**
     * Descomprime cada chunk Zlib/Deflate/GZIP sequencialmente para [outputFile] usando buffer fixo,
     * evitando manter o payload descomprimido inteiro na memória RAM.
     */
    private fun inflateStreamsToDisk(
        rawFile: File,
        header: Ld2Header,
        outputFile: File
    ) {
        val fileLength = rawFile.length()
        val copyBuffer = ByteArray(STREAM_BUFFER_SIZE)

        FileOutputStream(outputFile).use { outStream ->
            var chunkStart = header.offsetCompressedData
            for (relativeEnd in header.deflateStreamEndOffsets) {
                val chunkEnd = header.offsetCompressedData + relativeEnd.toLong()
                val chunkSize = chunkEnd - chunkStart
                if (chunkSize <= 0L || chunkEnd > fileLength) break

                decompressSingleChunk(
                    rawFile = rawFile,
                    chunkStart = chunkStart,
                    chunkSize = chunkSize,
                    outStream = outStream,
                    buffer = copyBuffer
                )
                chunkStart = chunkEnd
            }
        }
    }

    private fun decompressSingleChunk(
        rawFile: File,
        chunkStart: Long,
        chunkSize: Long,
        outStream: FileOutputStream,
        buffer: ByteArray
    ) {
        RandomAccessFile(rawFile, "r").use { raf ->
            raf.seek(chunkStart)
            val b0 = raf.read()
            val b1 = raf.read()
            raf.seek(chunkStart)

            val boundedIn = BoundedRandomAccessInputStream(raf, chunkStart, chunkSize)

            // Detecta GZIP (0x1F 0x8B), Zlib com cabeçalho RFC-1950 (ex.: 0x78 0x9C / 0x78 0x01 / 0x78 0xDA) ou raw Deflate
            if (b0 == 0x1F && b1 == 0x8B) {
                GZIPInputStream(BufferedInputStream(boundedIn, STREAM_BUFFER_SIZE)).use { gz ->
                    while (true) {
                        val n = gz.read(buffer)
                        if (n <= 0) break
                        outStream.write(buffer, 0, n)
                    }
                }
            } else {
                val looksZlibWrapped = b0 == 0x78 && b1 >= 0 && (((b0 shl 8) or b1) % 31 == 0)
                val inflater = Inflater(!looksZlibWrapped)
                try {
                    InflaterInputStream(
                        BufferedInputStream(boundedIn, STREAM_BUFFER_SIZE),
                        inflater,
                        STREAM_BUFFER_SIZE
                    ).use { infStream ->
                        while (true) {
                            val n = infStream.read(buffer)
                            if (n <= 0) break
                            outStream.write(buffer, 0, n)
                        }
                    }
                } finally {
                    inflater.end()
                }
            }
        }
    }

    private fun readIndexRecord(
        channel: FileChannel,
        entryIndex: Int,
        header: Ld2Header,
        scratch: ByteBuffer
    ): Ld2IndexRecord? {
        val recordOffset = entryIndex.toLong() * INDEX_RECORD_BYTES
        if (recordOffset + INDEX_RECORD_BYTES > header.inflatedWordsIndexLength) return null

        val hasNextSentinel = recordOffset + 18L <= header.inflatedWordsIndexLength
        val bytesToRead = if (hasNextSentinel) 18 else INDEX_RECORD_BYTES

        scratch.clear()
        scratch.limit(bytesToRead)
        var total = 0
        while (total < bytesToRead) {
            val n = channel.read(scratch, recordOffset + total)
            if (n <= 0) return null
            total += n
        }
        scratch.flip()

        val wordStart = scratch.getInt(0)
        val xmlStart = scratch.getInt(4)
        val flags = scratch.get(8).toInt() and 0xFF
        val refs = scratch.get(9).toInt() and 0xFF
        val wordEnd = if (hasNextSentinel) scratch.getInt(10) else header.inflatedWordsLength
        val xmlEnd = if (hasNextSentinel) scratch.getInt(14) else header.inflatedXmlLength

        return Ld2IndexRecord(
            wordStart = wordStart,
            xmlStart = xmlStart,
            flags = flags,
            refs = refs,
            wordEnd = wordEnd,
            xmlEnd = xmlEnd
        )
    }

    /**
     * Determina o [Charset] da seção (palavras ou XML) respeitando o código do cabeçalho `.ld2`
     * (`0=UTF-8`, `1=UTF-16LE`, `2=UTF-16BE`, `3=EUC-JP`) e validando por amostragem para suportar
     * dicionários antigos que deixam o byte do cabeçalho zerado mesmo usando `UTF-16LE`.
     */
    private fun resolveSectionCharset(
        channel: FileChannel,
        headerCode: Int,
        sectionOffset: Long,
        sectionLength: Int
    ): Charset {
        when (headerCode) {
            CHARSET_CODE_UTF16LE -> return StandardCharsets.UTF_16LE
            CHARSET_CODE_UTF16BE -> return StandardCharsets.UTF_16BE
            CHARSET_CODE_EUC_JP -> return runCatching { Charset.forName("EUC-JP") }
                .getOrDefault(StandardCharsets.UTF_8)
        }

        // Quando headerCode == 0 (padrão UTF-8 ou não declarado), inspeciona amostra inicial
        val sampleLen = sectionLength.coerceAtMost(512)
        if (sampleLen < 2) return StandardCharsets.UTF_8

        val sample = ByteArray(sampleLen)
        readChannelFully(channel, sectionOffset, sample)

        // Heurística clássica para textos ASCII/latinos em UTF-16LE (ex.: '<', 0x00, 'C', 0x00)
        var evenNulls = 0
        var oddNulls = 0
        val pairs = sampleLen / 2
        for (i in 0 until pairs) {
            if (sample[i * 2] == 0.toByte()) evenNulls++
            if (sample[i * 2 + 1] == 0.toByte()) oddNulls++
        }
        if (pairs >= 2 && oddNulls > pairs / 2 && evenNulls == 0) {
            return StandardCharsets.UTF_16LE
        }
        if (pairs >= 2 && evenNulls > pairs / 2 && oddNulls == 0) {
            return StandardCharsets.UTF_16BE
        }

        // Valida decodificação estrita UTF-8 (ignorando até 3 bytes finais que podem ter sido cortados na amostra)
        val validUtf8CheckLen = (sampleLen - 3).coerceAtLeast(1)
        val utf8Decoder = StandardCharsets.UTF_8.newDecoder()
            .onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT)
        val isStrictUtf8 = runCatching {
            utf8Decoder.decode(ByteBuffer.wrap(sample, 0, validUtf8CheckLen))
            true
        }.getOrDefault(false)

        return if (isStrictUtf8) StandardCharsets.UTF_8 else StandardCharsets.UTF_16LE
    }

    private fun decodeSlice(
        channel: FileChannel,
        offset: Long,
        length: Int,
        charset: Charset
    ): String {
        val bytes = ByteArray(length)
        readChannelFully(channel, offset, bytes)
        return String(bytes, charset).trim('\u0000')
    }

    private data class Ld2Header(
        val versionMajor: Int,
        val versionMinor: Int,
        val entriesCount: Int,
        val inflatedWordsIndexLength: Int,
        val inflatedWordsLength: Int,
        val inflatedXmlLength: Int,
        val wordCharsetCode: Int,
        val xmlCharsetCode: Int,
        val offsetCompressedData: Long,
        val deflateStreamEndOffsets: List<Int>
    )

    private data class Ld2IndexRecord(
        val wordStart: Int,
        val xmlStart: Int,
        val flags: Int,
        val refs: Int,
        val wordEnd: Int,
        val xmlEnd: Int
    )

    internal data class NormalizedLingoesContent(
        val plainText: String,
        val materialHtml: String?,
        val phonetic: String?,
        val partOfSpeech: String?,
        val examples: List<String>
    )

    /**
     * InputStream limitado a uma janela `[startOffset, startOffset + maxBytes)` de um [RandomAccessFile].
     */
    private class BoundedRandomAccessInputStream(
        private val raf: RandomAccessFile,
        startOffset: Long,
        maxBytes: Long
    ) : InputStream() {
        private var currentPos = startOffset
        private val endPos = startOffset + maxBytes

        override fun read(): Int {
            if (currentPos >= endPos) return -1
            raf.seek(currentPos)
            val b = raf.read()
            if (b != -1) currentPos++
            return b
        }

        override fun read(b: ByteArray, off: Int, len: Int): Int {
            val remaining = (endPos - currentPos).coerceAtMost(len.toLong()).toInt()
            if (remaining <= 0) return -1
            raf.seek(currentPos)
            val readCount = raf.read(b, off, remaining)
            if (readCount > 0) {
                currentPos += readCount
            }
            return readCount
        }
    }

    companion object {
        const val CHARSET_CODE_UTF8 = 0
        const val CHARSET_CODE_UTF16LE = 1
        const val CHARSET_CODE_UTF16BE = 2
        const val CHARSET_CODE_EUC_JP = 3

        private const val MIN_LD2_HEADER_SIZE = 0x60 // 96 bytes
        private const val INDEX_RECORD_BYTES = 10
        private const val STREAM_BUFFER_SIZE = 16 * 1024
        private const val MAX_WORD_BYTES = 4 * 1024
        private const val MAX_XML_BYTES = 2 * 1024 * 1024

        private val PHONETIC_TAG_REGEX = Regex("<[MmHh]>([^<]+)</[MmHh]>")
        private val POS_TAG_REGEX = Regex("<[UuCc]>([^<]+)</[UuCc]>")
        private val EXAMPLE_TAG_REGEX = Regex("<Q>(.*?)</Q>", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
        private val XREF_WITH_ATTR_REGEX = Regex(
            """<x\s+[^>]*K\s*=\s*(?:"([^"]+)"|'([^']+)')[^>]*>(.*?)</x>""",
            setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)
        )
        private val XREF_SIMPLE_REGEX = Regex("<x>([^<]+)</x>", RegexOption.IGNORE_CASE)
        private val BLOCK_CLOSE_TAGS_REGEX = Regex("</\\s*(N|I|P|DIV|TR|LI)\\s*>", RegexOption.IGNORE_CASE)
        private val LIST_OPEN_TAG_REGEX = Regex("<\\s*N\\s*>", RegexOption.IGNORE_CASE)
        private val EXAMPLE_TRANSLATION_REGEX = Regex("<T>(.*?)</T>", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
        private val COLOR_STYLE_ATTR_REGEX = Regex(
            """\s+(?:color|bgcolor|face)\s*=\s*(?:"[^"]*"|'[^']*'|[^\s>]+)""",
            RegexOption.IGNORE_CASE
        )
        private val INLINE_COLOR_CSS_REGEX = Regex(
            """(?:background-color|color|background)\s*:[^;"']+;?""",
            RegexOption.IGNORE_CASE
        )
        private val LINGOES_WRAPPER_TAGS_REGEX = Regex(
            "</?\\s*(?:C|F|H|E|W|I|G|K|V|Y|Z|n|g)(?:\\s+[^>]*)?>",
            RegexOption.IGNORE_CASE
        )
        private val MULTI_BR_REGEX = Regex("(?:<br\\s*/?>\\s*){3,}", RegexOption.IGNORE_CASE)

        fun hasValidLd2Signature(bytes: ByteArray): Boolean {
            if (bytes.size < 4) return false
            return bytes[0] == 0x3F.toByte() && // '?'
                bytes[1] == 0x4C.toByte() &&    // 'L'
                bytes[2] == 0x44.toByte() &&    // 'D'
                bytes[3] == 0x32.toByte()       // '2'
        }

        /**
         * Limpa o XML interno do Lingoes (`.ld2`), extraindo fonética (`<M>`), classe gramatical (`<U>`),
         * exemplos (`<Q>`), convertendo referências `<x>` em links `bword://` compatíveis com o pop-up
         * e removendo cores fixas legadas para adaptação fiel ao tema **Material You**.
         */
        internal fun normalizeLingoesXmlForMaterialYou(rawXml: String): NormalizedLingoesContent {
            var working = rawXml.trim()

            val phonetic = PHONETIC_TAG_REGEX.find(working)
                ?.groupValues
                ?.get(1)
                ?.let { BglParser.cleanHtmlAndEntities(it).trim() }
                ?.takeIf { it.isNotEmpty() }
                ?.let { if (it.startsWith("/") || it.startsWith("[")) it else "/$it/" }
            working = working.replace(PHONETIC_TAG_REGEX, "")

            val partOfSpeech = POS_TAG_REGEX.find(working)
                ?.groupValues
                ?.get(1)
                ?.let { BglParser.cleanHtmlAndEntities(it).trim() }
                ?.takeIf { it.isNotEmpty() }
            working = working.replace(POS_TAG_REGEX, "")

            val examples = EXAMPLE_TAG_REGEX.findAll(working)
                .map { BglParser.cleanHtmlAndEntities(it.groupValues[1]).trim() }
                .filter { it.isNotEmpty() }
                .toList()
            working = working.replace(EXAMPLE_TAG_REGEX, "")
            working = working.replace(EXAMPLE_TRANSLATION_REGEX) { match ->
                val tr = BglParser.cleanHtmlAndEntities(match.groupValues[1]).trim()
                if (tr.isNotEmpty()) " <i>($tr)</i>" else ""
            }

            // Converte referências internas Lingoes <x K="termo">texto</x> em links clicáveis bword://
            working = working.replace(XREF_WITH_ATTR_REGEX) { m ->
                val target = (m.groupValues[1].ifEmpty { m.groupValues[2] }).trim()
                val label = m.groupValues[3].trim().ifEmpty { target }
                """<a href="bword://$target">$label</a>"""
            }
            working = working.replace(XREF_SIMPLE_REGEX) { m ->
                val word = m.groupValues[1].trim()
                """<a href="bword://$word">$word</a>"""
            }

            // Remove atributos legados de cores fixas (<font color="..."> e CSS color/background)
            working = working.replace(COLOR_STYLE_ATTR_REGEX, "")
            working = working.replace(INLINE_COLOR_CSS_REGEX, "")

            // Converte blocos estruturais do Lingoes em quebras semânticas limpas
            working = working.replace(LIST_OPEN_TAG_REGEX, "• ")
            working = working.replace(BLOCK_CLOSE_TAGS_REGEX, "<br/>")
            working = working.replace(LINGOES_WRAPPER_TAGS_REGEX, "")
            working = working.replace(MULTI_BR_REGEX, "<br/><br/>")
                .trim()
                .removePrefix("<br/>")
                .removeSuffix("<br/>")
                .trim()

            val plainText = BglParser.cleanHtmlAndEntities(working).trim()
            val hasHtml = working.contains('<') && working.contains('>')

            return NormalizedLingoesContent(
                plainText = plainText,
                materialHtml = working.takeIf { hasHtml && plainText.isNotEmpty() },
                phonetic = phonetic,
                partOfSpeech = partOfSpeech,
                examples = examples
            )
        }

        private fun readInt32LE(channel: FileChannel, offset: Long): Int {
            val buf = ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN)
            readChannelFully(channel, offset, buf)
            return buf.getInt(0)
        }

        private fun readUByte(channel: FileChannel, offset: Long): Int {
            val buf = ByteBuffer.allocate(1)
            readChannelFully(channel, offset, buf)
            return buf.get(0).toInt() and 0xFF
        }

        private fun readChannelFully(channel: FileChannel, offset: Long, target: ByteArray) {
            readChannelFully(channel, offset, ByteBuffer.wrap(target))
        }

        private fun readChannelFully(channel: FileChannel, offset: Long, buffer: ByteBuffer) {
            var total = 0
            val targetLen = buffer.remaining()
            while (total < targetLen) {
                val n = channel.read(buffer, offset + total)
                if (n <= 0) {
                    throw DictionaryParseException("Fim prematuro do arquivo .ld2 na posição ${offset + total}.")
                }
                total += n
            }
        }
    }
}
