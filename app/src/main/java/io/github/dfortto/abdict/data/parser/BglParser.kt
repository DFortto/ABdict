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
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.EOFException
import java.io.IOException
import java.io.InputStream
import java.nio.charset.Charset
import java.nio.charset.StandardCharsets
import java.util.zip.GZIPInputStream

/**
 * Implementação de [DictionaryParser] para arquivos binários **Babylon Glossary (`.bgl`)**.
 *
 * Estrutura binária suportada (compatível com a especificação engenharia-reversa do GoldenDict):
 * 1. **Cabeçalho externo (não comprimido)**:
 *    - Bytes `0..3`: assinatura mágica `0x12 0x34 0x00 0x01` ou `0x12 0x34 0x00 0x02`.
 *    - Bytes `4..5`: inteiro `uint16` big-endian indicando o deslocamento (offset >= 6) onde
 *      inicia o payload comprimido em **GZIP** (`0x1F 0x8B`).
 * 2. **Stream GZIP de blocos sequenciais**:
 *    - Cada bloco inicia com 1 byte `specifier`:
 *      - Nibble inferior (`specifier & 0x0F`): `blockType` (`4` = marcador de fim do arquivo).
 *      - Nibble superior (`specifier >>> 4`): `lenSpec`. Se `lenSpec < 4`, o tamanho do payload
 *        é lido dos próximos `lenSpec + 1` bytes (big-endian); caso contrário, `length = lenSpec - 4`.
 * 3. **Tipos de blocos processados**:
 *    - `0`: parâmetros globais (ex.: subtipo `8` define o charset padrão).
 *    - `3`: metadados do dicionário (`1`=título, `2`=autor, `7`=idioma origem, `8`=idioma destino,
 *      `9`=descrição, `17`=flag UTF-8 `0x80`, `26`=charset origem, `27`=charset destino).
 *    - `1`, `7`, `10`: registros padrão de verbete (`headword` 1B + `definition` 2B + formas alternativas 1B).
 *    - `11`: registros estendidos de verbete (`flag` 1B + `headword` 4B + `alternates` 4B + `definition` 4B).
 */
class BglParser : DictionaryParser {

    override val supportedFormats: Set<DictionaryFormat> = setOf(DictionaryFormat.BGL)

    override fun canParse(fileName: String, magicBytes: ByteArray?): Boolean {
        if (magicBytes != null && magicBytes.size >= 4 && hasValidBglSignature(magicBytes)) {
            return true
        }
        val ext = fileName.substringAfterLast('.', missingDelimiterValue = "").lowercase()
        return ext in DictionaryFormat.BGL.extensions
    }

    override suspend fun parseMetadata(
        fileName: String,
        source: DictionaryInputSource
    ): DictionaryMetadata = kotlinx.coroutines.withContext(Dispatchers.IO) {
        val acc = MetadataAccumulator()

        openDecompressedPayload(source).use { gzipStream ->
            while (true) {
                val block = readNextBlock(gzipStream) ?: break
                when (block.type) {
                    BLOCK_TYPE_PARAMETER -> acc.applyParameterBlock(block.data)
                    BLOCK_TYPE_METADATA -> acc.applyMetadataBlock(block.data)
                    BLOCK_TYPE_ENTRY_1,
                    BLOCK_TYPE_ENTRY_7,
                    BLOCK_TYPE_ENTRY_10,
                    BLOCK_TYPE_ENTRY_11 -> acc.entryCount++
                }
            }
        }

        acc.toDictionaryMetadata(fileName)
    }

    override fun parseEntries(source: DictionaryInputSource): Flow<ParsedDictionaryEntry> = flow {
        val charsetState = CharsetState()

        openDecompressedPayload(source).use { gzipStream ->
            while (true) {
                val block = readNextBlock(gzipStream) ?: break
                when (block.type) {
                    BLOCK_TYPE_PARAMETER -> charsetState.applyParameterBlock(block.data)
                    BLOCK_TYPE_METADATA -> charsetState.applyMetadataBlock(block.data)
                    BLOCK_TYPE_ENTRY_1,
                    BLOCK_TYPE_ENTRY_7,
                    BLOCK_TYPE_ENTRY_10 -> {
                        parseStandardEntryBlock(block.data, charsetState)?.let { emit(it) }
                    }
                    BLOCK_TYPE_ENTRY_11 -> {
                        parseExtendedEntryBlockType11(block.data, charsetState)?.let { emit(it) }
                    }
                }
            }
        }
    }.flowOn(Dispatchers.IO)

    /**
     * Valida o cabeçalho externo `.bgl`, avança até o offset indicado pelos bytes `4..5`
     * e retorna um [GZIPInputStream] posicionado sobre o payload comprimido.
     */
    private suspend fun openDecompressedPayload(source: DictionaryInputSource): GZIPInputStream {
        val rawStream = BufferedInputStream(source.openStream())
        try {
            val header = ByteArray(MIN_BGL_HEADER_SIZE)
            val bytesRead = readFullyOrLess(rawStream, header, MIN_BGL_HEADER_SIZE)
            if (bytesRead < MIN_BGL_HEADER_SIZE || !hasValidBglSignature(header)) {
                throw DictionaryParseException(
                    "Assinatura binária BGL inválida: esperado 0x12 0x34 0x00 (0x01|0x02)."
                )
            }

            val gzipOffset = ((header[4].toInt() and 0xFF) shl 8) or (header[5].toInt() and 0xFF)
            if (gzipOffset < MIN_BGL_HEADER_SIZE) {
                throw DictionaryParseException(
                    "Offset do payload GZIP inválido no cabeçalho BGL: $gzipOffset."
                )
            }

            val extraHeaderBytes = (gzipOffset - MIN_BGL_HEADER_SIZE).toLong()
            skipFully(rawStream, extraHeaderBytes)

            return try {
                GZIPInputStream(rawStream, GZIP_BUFFER_SIZE)
            } catch (e: IOException) {
                throw DictionaryParseException(
                    message = "Falha ao inicializar descompressão GZIP do payload BGL.",
                    cause = e
                )
            }
        } catch (t: Throwable) {
            runCatching { rawStream.close() }
            if (t is DictionaryParseException) throw t
            throw DictionaryParseException("Erro de I/O ao abrir arquivo BGL.", cause = t)
        }
    }

    private fun readNextBlock(stream: InputStream): BglBlock? {
        val specifier = try {
            stream.read()
        } catch (e: EOFException) {
            return null
        } catch (e: IOException) {
            throw DictionaryParseException("Payload GZIP truncado ou corrompido ao ler cabeçalho de bloco.", cause = e)
        }

        if (specifier == -1) return null

        val blockType = specifier and 0x0F
        if (blockType == BLOCK_TYPE_EOF) return null

        val lenSpec = (specifier ushr 4) and 0x0F
        val blockLength = if (lenSpec < 4) {
            readBigEndianUnsigned(stream, lenSpec + 1) ?: return null
        } else {
            lenSpec - 4
        }

        if (blockLength < 0 || blockLength > MAX_REASONABLE_BLOCK_SIZE) {
            throw DictionaryParseException("Tamanho de bloco BGL inválido: $blockLength bytes.")
        }

        val payload = ByteArray(blockLength)
        if (blockLength > 0) {
            val readCount = try {
                readFullyOrLess(stream, payload, blockLength)
            } catch (e: IOException) {
                throw DictionaryParseException("Erro ao descomprimir bytes do bloco BGL (tipo $blockType).", cause = e)
            }
            if (readCount < blockLength) {
                throw DictionaryParseException(
                    "Bloco BGL truncado (tipo $blockType): esperado $blockLength bytes, lido $readCount."
                )
            }
        }

        return BglBlock(type = blockType, data = payload)
    }

    /**
     * Decodifica blocos de verbete tipos `1`, `7` e `10`:
     * `[headwordLen: 1B] [headword] [defLen: 2B BE] [definitionPayload] ([altLen: 1B] [alt])*`
     */
    private fun parseStandardEntryBlock(
        data: ByteArray,
        charsetState: CharsetState
    ): ParsedDictionaryEntry? {
        if (data.size < 3) return null
        var pos = 0

        val headwordLen = data[pos++].toInt() and 0xFF
        if (pos + headwordLen + 2 > data.size) return null

        val rawHeadword = decodeBytes(data, pos, headwordLen, charsetState.resolveSourceCharset())
        pos += headwordLen

        val defLen = readUint16BE(data, pos)
        pos += 2
        if (pos + defLen > data.size) return null

        val decodedDef = decodeDefinitionPayload(
            data = data,
            startOffset = pos,
            length = defLen,
            targetCharset = charsetState.resolveTargetCharset()
        )
        pos += defLen

        val alternates = mutableListOf<String>()
        while (pos < data.size) {
            val altLen = data[pos++].toInt() and 0xFF
            if (pos + altLen > data.size) break
            val alt = cleanHtmlAndEntities(
                decodeBytes(data, pos, altLen, charsetState.resolveSourceCharset())
            ).trim()
            pos += altLen
            if (alt.isNotEmpty()) {
                alternates.add(alt)
            }
        }

        return buildParsedEntry(
            rawHeadword = rawHeadword,
            decodedDef = decodedDef,
            alternates = alternates
        )
    }

    /**
     * Decodifica blocos estendidos de verbete tipo `11`:
     * `[flag: 1B] [headwordLen: 4B BE] [headword] [altsCount: 4B BE] ([altLen: 4B BE] [alt])* [defLen: 4B BE] [defPayload]`
     */
    private fun parseExtendedEntryBlockType11(
        data: ByteArray,
        charsetState: CharsetState
    ): ParsedDictionaryEntry? {
        if (data.size < 13) return null
        var pos = 1 // Byte inicial de flags do bloco tipo 11

        val headwordLen = readInt32BE(data, pos)
        pos += 4
        if (headwordLen < 0 || pos + headwordLen + 8 > data.size) return null

        val rawHeadword = decodeBytes(data, pos, headwordLen, charsetState.resolveSourceCharset())
        pos += headwordLen

        val altsCount = readInt32BE(data, pos)
        pos += 4
        if (altsCount < 0) return null

        val alternates = mutableListOf<String>()
        for (i in 0 until altsCount) {
            if (pos + 4 > data.size) return null
            val altLen = readInt32BE(data, pos)
            pos += 4
            if (altLen < 0 || pos + altLen > data.size) return null
            val alt = cleanHtmlAndEntities(
                decodeBytes(data, pos, altLen, charsetState.resolveSourceCharset())
            ).trim()
            pos += altLen
            if (alt.isNotEmpty()) {
                alternates.add(alt)
            }
        }

        if (pos + 4 > data.size) return null
        val defLen = readInt32BE(data, pos)
        pos += 4
        if (defLen < 0 || pos + defLen > data.size) return null

        val decodedDef = decodeDefinitionPayload(
            data = data,
            startOffset = pos,
            length = defLen,
            targetCharset = charsetState.resolveTargetCharset()
        )
        pos += defLen

        // Alguns arquivos híbridos também anexam formas alternativas de 1 byte após a definição
        while (pos < data.size) {
            val altLen = data[pos++].toInt() and 0xFF
            if (pos + altLen > data.size) break
            val alt = cleanHtmlAndEntities(
                decodeBytes(data, pos, altLen, charsetState.resolveSourceCharset())
            ).trim()
            pos += altLen
            if (alt.isNotEmpty()) {
                alternates.add(alt)
            }
        }

        return buildParsedEntry(
            rawHeadword = rawHeadword,
            decodedDef = decodedDef,
            alternates = alternates
        )
    }

    /**
     * Interpreta os bytes internos do campo de definição BGL, separando o corpo textual
     * dos marcadores binários de controle (`0x14` classe gramatical, `0x50/0x60 0x1B` transcrição fonética,
     * `0x18`/`0x28` displayed headword, etc.).
     */
    private fun decodeDefinitionPayload(
        data: ByteArray,
        startOffset: Int,
        length: Int,
        targetCharset: Charset
    ): DecodedDefinition {
        val bodyBytes = ByteArrayOutputStream(length)
        var displayedHeadword: String? = null
        var phonetic: String? = null
        var partOfSpeech: String? = null
        var defBodyEnded = false

        var a = 0
        var pos = startOffset
        val limit = startOffset + length

        while (a < length && pos < limit) {
            val b = data[pos].toInt() and 0xFF
            val remaining = length - a

            when {
                b == 0x0A -> {
                    bodyBytes.write('\n'.code)
                    pos++
                    a++
                }

                b == 0x06 && remaining >= 2 -> {
                    bodyBytes.write(' '.code)
                    pos += 2
                    a += 2
                }

                b >= 0x40 && remaining >= 2 && (data[pos + 1].toInt() and 0xFF) == 0x18 -> {
                    // Hidden displayed headword
                    val skipLen = b - 0x3F
                    if (skipLen > remaining - 2) break
                    pos += skipLen + 2
                    a += skipLen + 2
                }

                b == 0x18 && remaining >= 2 -> {
                    // 1-byte sized displayed headword
                    val dispLen = data[pos + 1].toInt() and 0xFF
                    if (dispLen > remaining - 2) break
                    displayedHeadword = decodeBytes(data, pos + 2, dispLen, targetCharset)
                    pos += dispLen + 2
                    a += dispLen + 2
                }

                b == 0x28 && defBodyEnded && remaining >= 3 -> {
                    // 2-byte sized displayed headword
                    val dispLen = readUint16BE(data, pos + 1)
                    if (dispLen > remaining - 3) break
                    displayedHeadword = decodeBytes(data, pos + 3, dispLen, targetCharset)
                    pos += dispLen + 3
                    a += dispLen + 3
                }

                b == 0x50 && remaining >= 3 && (data[pos + 1].toInt() and 0xFF) == 0x1B -> {
                    // 1-byte sized phonetic transcription
                    val trnLen = data[pos + 2].toInt() and 0xFF
                    if (trnLen > remaining - 3) break
                    val trnCharset = if (targetCharset == StandardCharsets.UTF_8) {
                        StandardCharsets.UTF_8
                    } else {
                        WINDOWS_1252
                    }
                    phonetic = decodeBytes(data, pos + 3, trnLen, trnCharset).trim()
                    pos += trnLen + 3
                    a += trnLen + 3
                }

                b == 0x60 && remaining >= 4 && (data[pos + 1].toInt() and 0xFF) == 0x1B -> {
                    // 2-byte sized phonetic transcription
                    val trnLen = readUint16BE(data, pos + 2)
                    if (trnLen > remaining - 4) break
                    val trnCharset = if (targetCharset == StandardCharsets.UTF_8) {
                        StandardCharsets.UTF_8
                    } else {
                        WINDOWS_1252
                    }
                    phonetic = decodeBytes(data, pos + 4, trnLen, trnCharset).trim()
                    pos += trnLen + 4
                    a += trnLen + 4
                }

                b >= 0x40 && remaining >= 2 && (data[pos + 1].toInt() and 0xFF) == 0x1B -> {
                    // Hidden transcription
                    val skipLen = b - 0x3F
                    if (skipLen > remaining - 2) break
                    pos += skipLen + 2
                    a += skipLen + 2
                }

                b == 0x1E || b == 0x1F -> {
                    // Marcadores de referência de recurso (bres://)
                    pos++
                    a++
                }

                b == 0x14 && remaining >= 3 && (data[pos + 1].toInt() and 0xFF) == 0x02 -> {
                    // Código de classe gramatical (Part of Speech)
                    val posIdx = (data[pos + 2].toInt() and 0xFF) - 0x30
                    if (posIdx in BGL_PARTS_OF_SPEECH.indices) {
                        partOfSpeech = BGL_PARTS_OF_SPEECH[posIdx]
                    }
                    defBodyEnded = true
                    pos += 3
                    a += 3
                }

                b == 0x14 -> {
                    defBodyEnded = true
                    pos++
                    a++
                }

                b < 0x20 -> {
                    if (b == 0x09) {
                        bodyBytes.write(' '.code)
                    }
                    pos++
                    a++
                }

                else -> {
                    if (!defBodyEnded) {
                        bodyBytes.write(b)
                    }
                    pos++
                    a++
                }
            }
        }

        val rawBody = bodyBytes.toByteArray()
        val decodedHtmlOrText = decodeBytes(rawBody, 0, rawBody.size, targetCharset)
            .replace(CHARSET_PREFIX_REGEX, "")
            .trim()
        return DecodedDefinition(
            text = cleanHtmlAndEntities(decodedHtmlOrText),
            rawHtml = decodedHtmlOrText.takeIf { looksLikeHtml(it) },
            displayedHeadword = displayedHeadword?.let(::cleanHtmlAndEntities)?.trim()?.takeIf { it.isNotEmpty() },
            phonetic = phonetic?.let(::cleanHtmlAndEntities)?.trim()?.takeIf { it.isNotEmpty() },
            partOfSpeech = partOfSpeech
        )
    }

    private fun buildParsedEntry(
        rawHeadword: String,
        decodedDef: DecodedDefinition,
        alternates: List<String>
    ): ParsedDictionaryEntry? {
        val cleanedHeadword = cleanHtmlAndEntities(rawHeadword).trim()
        val effectiveHeadword = when {
            cleanedHeadword.isNotEmpty() -> cleanedHeadword
            !decodedDef.displayedHeadword.isNullOrEmpty() -> decodedDef.displayedHeadword
            else -> return null
        }

        val definition = decodedDef.text.trim()
        if (definition.isEmpty()) return null

        val allSynonyms = buildList {
            addAll(alternates)
            val disp = decodedDef.displayedHeadword
            if (!disp.isNullOrEmpty() && !disp.equals(effectiveHeadword, ignoreCase = true)) {
                val digitCount = effectiveHeadword.count { it.isDigit() }
                if (digitCount >= 2 || disp !in this) {
                    add(disp)
                }
            }
        }.distinct()

        return ParsedDictionaryEntry(
            headword = effectiveHeadword,
            definition = definition,
            definitionHtml = decodedDef.rawHtml,
            phonetic = decodedDef.phonetic,
            partOfSpeech = decodedDef.partOfSpeech,
            synonyms = allSynonyms
        )
    }

    private data class BglBlock(
        val type: Int,
        val data: ByteArray
    )

    private data class DecodedDefinition(
        val text: String,
        val rawHtml: String?,
        val displayedHeadword: String?,
        val phonetic: String?,
        val partOfSpeech: String?
    )

    private open class CharsetState {
        var defaultCharset: Charset = WINDOWS_1252
        var sourceCharset: Charset? = null
        var targetCharset: Charset? = null
        var isUtf8File: Boolean = false

        fun applyParameterBlock(data: ByteArray) {
            if (data.size >= 3 && (data[0].toInt() and 0xFF) == 8) {
                defaultCharset = charsetFromBglCode(data[2].toInt() and 0xFF)
            }
        }

        open fun applyMetadataBlock(data: ByteArray) {
            if (data.size < 2) return
            when (data[1].toInt() and 0xFF) {
                17 -> {
                    if (data.size >= 5 && (data[4].toInt() and 0x80) != 0) {
                        isUtf8File = true
                    }
                }
                26 -> {
                    if (data.size >= 3 && sourceCharset == null) {
                        sourceCharset = charsetFromBglCode(data[2].toInt() and 0xFF)
                    }
                }
                27 -> {
                    if (data.size >= 3 && targetCharset == null) {
                        targetCharset = charsetFromBglCode(data[2].toInt() and 0xFF)
                    }
                }
            }
        }

        fun resolveSourceCharset(): Charset =
            if (isUtf8File) StandardCharsets.UTF_8 else (sourceCharset ?: defaultCharset)

        fun resolveTargetCharset(): Charset =
            if (isUtf8File) StandardCharsets.UTF_8 else (targetCharset ?: defaultCharset)
    }

    private class MetadataAccumulator : CharsetState() {
        private var rawTitle: ByteArray? = null
        private var rawAuthor: ByteArray? = null
        private var rawDescription: ByteArray? = null
        var sourceLangCode: String = "und"
        var targetLangCode: String = "und"
        var entryCount: Int = 0

        override fun applyMetadataBlock(data: ByteArray) {
            super.applyMetadataBlock(data)
            if (data.size < 2) return
            when (data[1].toInt() and 0xFF) {
                1 -> rawTitle = data.copyOfRange(2, data.size)
                2 -> rawAuthor = data.copyOfRange(2, data.size)
                7 -> if (data.size >= 6) {
                    sourceLangCode = languageFromBglCode(data[5].toInt() and 0xFF)
                }
                8 -> if (data.size >= 6) {
                    targetLangCode = languageFromBglCode(data[5].toInt() and 0xFF)
                }
                9 -> rawDescription = data.copyOfRange(2, data.size)
            }
        }

        fun toDictionaryMetadata(fileName: String): DictionaryMetadata {
            val charset = resolveTargetCharset()
            val baseName = fileName.substringBeforeLast('.')
            val title = rawTitle
                ?.let { cleanHtmlAndEntities(decodeBytes(it, 0, it.size, charset)).trim() }
                ?.takeIf { it.isNotEmpty() }
                ?: baseName

            val author = rawAuthor
                ?.let { cleanHtmlAndEntities(decodeBytes(it, 0, it.size, charset)).trim() }
                ?.takeIf { it.isNotEmpty() }

            val description = rawDescription
                ?.let { cleanHtmlAndEntities(decodeBytes(it, 0, it.size, charset)).trim() }
                ?.takeIf { it.isNotEmpty() }

            val slug = baseName.lowercase().replace(Regex("[^a-z0-9_-]"), "_").ifEmpty { "babylon_bgl" }
            return DictionaryMetadata(
                code = slug,
                title = title,
                sourceLanguage = sourceLangCode,
                targetLanguage = targetLangCode,
                author = author,
                description = description,
                estimatedEntryCount = entryCount.takeIf { it > 0 },
                format = DictionaryFormat.BGL
            )
        }
    }

    companion object {
        private const val MIN_BGL_HEADER_SIZE = 6
        private const val GZIP_BUFFER_SIZE = 16 * 1024
        private const val MAX_REASONABLE_BLOCK_SIZE = 16 * 1024 * 1024 // 16 MB

        private const val BLOCK_TYPE_PARAMETER = 0
        private const val BLOCK_TYPE_ENTRY_1 = 1
        private const val BLOCK_TYPE_METADATA = 3
        private const val BLOCK_TYPE_EOF = 4
        private const val BLOCK_TYPE_ENTRY_7 = 7
        private const val BLOCK_TYPE_ENTRY_10 = 10
        private const val BLOCK_TYPE_ENTRY_11 = 11

        private val WINDOWS_1252: Charset = runCatching { Charset.forName("windows-1252") }
            .getOrDefault(StandardCharsets.ISO_8859_1)

        private val BGL_CHARSET_NAMES = listOf(
            "windows-1252", // 0: Default
            "windows-1252", // 1: Latin
            "windows-1250", // 2: Eastern European
            "windows-1251", // 3: Cyrillic
            "x-MS932",      // 4: Japanese
            "Big5",         // 5: Traditional Chinese
            "GB18030",      // 6: Simplified Chinese
            "windows-1257", // 7: Baltic
            "windows-1253", // 8: Greek
            "EUC-KR",       // 9: Korean
            "ISO-8859-9",   // 10: Turkish
            "windows-1255", // 11: Hebrew
            "windows-1256", // 12: Arabic
            "x-windows-874" // 13: Thai
        )

        private val BGL_LANGUAGE_CODES = listOf(
            "en", "fr", "it", "es", "nl", "pt", "de", "ru", "ja", "zh-TW",
            "zh-CN", "el", "ko", "tr", "he", "ar", "th", "und", "zh-CN", "zh-TW",
            "und", "und", "ru", "ja", "und", "el", "ko", "tr", "th", "pl",
            "hu", "cs", "lt", "lv", "ca", "hr", "sr", "sk", "sq", "ur",
            "sl", "et", "bg", "da", "fi", "is", "no", "ro", "sv", "uk",
            "be", "fa", "eu", "mk", "af", "fo", "la", "eo", "ber", "hy"
        )

        private val BGL_PARTS_OF_SPEECH = listOf(
            "subst.",   // 0: n.
            "adj.",     // 1: adj.
            "v.",       // 2: v.
            "adv.",     // 3: adv.
            "interj.",  // 4: interj.
            "pron.",    // 5: pron.
            "prep.",    // 6: prep.
            "conj.",    // 7: conj.
            "suf.",     // 8: suff.
            "pref.",    // 9: pref.
            "art."      // 10: art.
        )

        private val CHARSET_PREFIX_REGEX = Regex("^<charset\\s+c=[uU]>", RegexOption.IGNORE_CASE)
        private val BR_TAG_REGEX = Regex("<\\s*(br\\s*/?|/p|p)\\s*>", RegexOption.IGNORE_CASE)
        private val ANY_HTML_TAG_REGEX = Regex("<[^>]+>")
        private val NUMERIC_ENTITY_REGEX = Regex("&#(x?[0-9a-fA-F]+);")
        private val MULTI_NEWLINE_REGEX = Regex("\\n{3,}")

        fun hasValidBglSignature(bytes: ByteArray): Boolean {
            if (bytes.size < 4) return false
            return (bytes[0].toInt() and 0xFF) == 0x12 &&
                (bytes[1].toInt() and 0xFF) == 0x34 &&
                (bytes[2].toInt() and 0xFF) == 0x00 &&
                (bytes[3].toInt() and 0xFF) in 1..2
        }

        private fun charsetFromBglCode(rawCode: Int): Charset {
            var idx = rawCode
            if (idx > 64) idx -= 65
            if (idx !in BGL_CHARSET_NAMES.indices) idx = 0
            return runCatching { Charset.forName(BGL_CHARSET_NAMES[idx]) }
                .getOrDefault(WINDOWS_1252)
        }

        private fun languageFromBglCode(rawCode: Int): String =
            BGL_LANGUAGE_CODES.getOrElse(rawCode) { "und" }

        private fun decodeBytes(bytes: ByteArray, offset: Int, length: Int, charset: Charset): String {
            if (length <= 0) return ""
            // Se o texto possuir marcador explícito `<charset c=U>`, decodifica como UTF-8
            if (length >= 13) {
                val asciiPrefix = String(bytes, offset, 13, StandardCharsets.US_ASCII)
                if (asciiPrefix.equals("<charset c=U>", ignoreCase = true)) {
                    return String(bytes, offset + 13, length - 13, StandardCharsets.UTF_8)
                }
            }
            val cleanedLength = if (bytes[offset + length - 1] == 0.toByte()) length - 1 else length
            if (cleanedLength <= 0) return ""
            return String(bytes, offset, cleanedLength, charset)
        }

        private fun looksLikeHtml(value: String): Boolean =
            value.contains('<') && value.contains('>') || value.contains("bword://", ignoreCase = true)

        internal fun cleanHtmlAndEntities(input: String): String {
            if (input.isEmpty()) return ""
            var text = input.replace(CHARSET_PREFIX_REGEX, "")
            text = text.replace("\r\n", "\n").replace('\r', '\n')
            text = text.replace(BR_TAG_REGEX, "\n")
            text = text.replace(ANY_HTML_TAG_REGEX, "")
            text = unescapeHtmlEntities(text)
            text = text.replace(MULTI_NEWLINE_REGEX, "\n\n")
            return text
        }

        private fun unescapeHtmlEntities(input: String): String {
            if (!input.contains('&')) return input
            var decoded = input
                .replace("&nbsp;", " ")
                .replace("&lt;", "<")
                .replace("&gt;", ">")
                .replace("&quot;", "\"")
                .replace("&apos;", "'")
                .replace("&#39;", "'")

            if (decoded.contains("&#")) {
                decoded = NUMERIC_ENTITY_REGEX.replace(decoded) { match ->
                    val raw = match.groupValues[1]
                    val codePoint = if (raw.startsWith("x", ignoreCase = true)) {
                        raw.substring(1).toIntOrNull(16)
                    } else {
                        raw.toIntOrNull(10)
                    }
                    if (codePoint != null && Character.isValidCodePoint(codePoint)) {
                        String(Character.toChars(codePoint))
                    } else {
                        match.value
                    }
                }
            }
            return decoded.replace("&amp;", "&")
        }

        private fun readBigEndianUnsigned(stream: InputStream, byteCount: Int): Int? {
            if (byteCount !in 1..4) return 0
            val buf = ByteArray(byteCount)
            val read = readFullyOrLess(stream, buf, byteCount)
            if (read == 0) return null
            if (read < byteCount) {
                throw DictionaryParseException("Stream BGL truncado ao ler tamanho big-endian ($byteCount bytes).")
            }
            var value = 0
            for (i in 0 until byteCount) {
                value = (value shl 8) or (buf[i].toInt() and 0xFF)
            }
            return value
        }

        private fun readUint16BE(data: ByteArray, offset: Int): Int =
            ((data[offset].toInt() and 0xFF) shl 8) or (data[offset + 1].toInt() and 0xFF)

        private fun readInt32BE(data: ByteArray, offset: Int): Int =
            ((data[offset].toInt() and 0xFF) shl 24) or
                ((data[offset + 1].toInt() and 0xFF) shl 16) or
                ((data[offset + 2].toInt() and 0xFF) shl 8) or
                (data[offset + 3].toInt() and 0xFF)

        private fun readFullyOrLess(stream: InputStream, target: ByteArray, length: Int): Int {
            var total = 0
            while (total < length) {
                val n = stream.read(target, total, length - total)
                if (n <= 0) break
                total += n
            }
            return total
        }

        private fun skipFully(stream: InputStream, bytesToSkip: Long) {
            var remaining = bytesToSkip
            while (remaining > 0) {
                val skipped = stream.skip(remaining)
                if (skipped > 0) {
                    remaining -= skipped
                } else {
                    if (stream.read() == -1) {
                        throw DictionaryParseException(
                            "Arquivo BGL terminou antes do início do payload GZIP."
                        )
                    }
                    remaining--
                }
            }
        }
    }
}
