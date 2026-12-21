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
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.withContext
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.EOFException
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.InputStream
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.charset.StandardCharsets
import java.util.UUID
import java.util.zip.GZIPInputStream
import java.util.zip.ZipInputStream

/**
 * Implementação de [DictionaryParser] para dicionários **StarDict**:
 * - Suporta leitura em streaming de bundles extraídos em disco ([StarDictExtractedBundle] vindo de
 *   `.tar.bz2` / `.tbz2`), pacotes `.zip` e arquivos `.ifo`.
 * - Descomprime `.dict.dz` (DictZip compatível com GZIP) em disco e lê fatias por `FileChannel`
 *   para manter consumo mínimo de memória RAM mesmo em dicionários grandes.
 */
class StarDictParser(
    private val cacheRootProvider: () -> File = { File(System.getProperty("java.io.tmpdir") ?: "/tmp") }
) : DictionaryParser {

    private val tarBz2Extractor = TarBz2StarDictExtractor(cacheRootProvider)

    override val supportedFormats: Set<DictionaryFormat> = setOf(DictionaryFormat.STARDICT)

    override fun canParse(fileName: String, magicBytes: ByteArray?): Boolean {
        val cleanLower = fileName.substringBefore('?').substringBefore('#').trim().lowercase()
        if (TarBz2StarDictExtractor.isSupportedTarArchiveFileName(cleanLower) ||
            cleanLower.endsWith(".ifo") ||
            cleanLower.endsWith(".dict.dz")
        ) {
            return true
        }
        return magicBytes != null && (
            TarBz2StarDictExtractor.isZstdMagic(magicBytes) ||
                TarBz2StarDictExtractor.isXzMagic(magicBytes) ||
                TarBz2StarDictExtractor.isBzip2Magic(magicBytes) ||
                TarBz2StarDictExtractor.isZipMagic(magicBytes)
            )
    }

    override suspend fun parseMetadata(
        fileName: String,
        source: DictionaryInputSource
    ): DictionaryMetadata = withContext(Dispatchers.IO) {
        val lower = fileName.lowercase()
        when {
            TarBz2StarDictExtractor.isSupportedTarArchiveFileName(lower) -> {
                tarBz2Extractor.withExtractedBundle(fileName, source) { bundle ->
                    parseMetadataFromBundle(fileName, bundle)
                }
            }

            else -> {
                val ifoText = source.openStream().bufferedReader(StandardCharsets.UTF_8).use { it.readText() }
                parseIfoMetadata(fileName, ifoText)
            }
        }
    }

    override fun parseEntries(source: DictionaryInputSource): Flow<ParsedDictionaryEntry> = flow {
        // Caso parseEntries seja invocado diretamente sobre um stream compactado (.tar.zst, .tar.xz,
        // .tar.bz2, .tar.gz ou .zip), extrai em diretório temporário e delega para parseEntriesFromBundle.
        val headerProbe = ByteArray(6)
        val probeLen = source.openStream().use { stream -> stream.read(headerProbe) }
        val archiveName = when {
            TarBz2StarDictExtractor.isZstdMagic(headerProbe, probeLen) -> "bundle.tar.zst"
            TarBz2StarDictExtractor.isXzMagic(headerProbe, probeLen) -> "bundle.tar.xz"
            TarBz2StarDictExtractor.isBzip2Magic(headerProbe, probeLen) -> "bundle.tar.bz2"
            TarBz2StarDictExtractor.isGzipMagic(headerProbe, probeLen) -> "bundle.tar.gz"
            TarBz2StarDictExtractor.isZipMagic(headerProbe, probeLen) -> "bundle.zip"
            else -> null
        }

        if (archiveName != null) {
            tarBz2Extractor.withExtractedBundle(archiveName, source) { bundle ->
                parseEntriesFromBundle(bundle).collect { emit(it) }
            }
        }
    }.flowOn(Dispatchers.IO)

    fun parseMetadataFromBundle(
        archiveFileName: String,
        bundle: StarDictExtractedBundle
    ): DictionaryMetadata {
        val ifoText = bundle.ifoFile.readText(StandardCharsets.UTF_8)
        return parseIfoMetadata(archiveFileName, ifoText)
    }

    /**
     * Emite verbetes via streaming a partir dos arquivos `.ifo`, `.idx` e `.dict` / `.dict.dz`
     * extraídos em disco, sem carregar o dicionário inteiro na memória RAM.
     */
    fun parseEntriesFromBundle(bundle: StarDictExtractedBundle): Flow<ParsedDictionaryEntry> = flow {
        val ifoText = bundle.ifoFile.readText(StandardCharsets.UTF_8)
        val is64BitOffset = ifoText.contains("idxoffsetbits=64", ignoreCase = true)
        val sameTypeSequence = parseSameTypeSequence(ifoText)
        val isHtmlType = sameTypeSequence?.any { it in setOf('h', 'g', 'x') } == true

        val uncompressedDictFile = ensureUncompressedDictFile(bundle)

        RandomAccessFile(uncompressedDictFile, "r").use { dictRaf ->
            val dictChannel = dictRaf.channel
            val dictLength = dictChannel.size()

            openIdxStream(bundle.idxFile).use { rawIdxStream ->
                val dataIn = DataInputStream(BufferedInputStream(rawIdxStream, STREAM_BUFFER_SIZE))
                val wordBuffer = ByteArrayOutputStream(128)

                while (true) {
                    wordBuffer.reset()
                    val firstByte = dataIn.read()
                    if (firstByte == -1) break

                    if (firstByte != 0) {
                        wordBuffer.write(firstByte)
                        while (true) {
                            val b = dataIn.read()
                            if (b == -1) throw EOFException("Arquivo .idx truncado ao ler headword.")
                            if (b == 0) break
                            wordBuffer.write(b)
                        }
                    }

                    val headword = String(wordBuffer.toByteArray(), StandardCharsets.UTF_8).trim()
                    val dataOffset = if (is64BitOffset) {
                        dataIn.readLong()
                    } else {
                        dataIn.readInt().toLong() and 0xFFFFFFFFL
                    }
                    val dataSize = dataIn.readInt()

                    if (headword.isEmpty() ||
                        dataSize <= 0 ||
                        dataSize > MAX_ENTRY_SIZE_BYTES ||
                        dataOffset < 0L ||
                        dataOffset + dataSize > dictLength
                    ) {
                        continue
                    }

                    val entryBytes = ByteArray(dataSize)
                    val byteBuffer = ByteBuffer.wrap(entryBytes)
                    var readTotal = 0
                    while (readTotal < dataSize) {
                        val n = dictChannel.read(byteBuffer, dataOffset + readTotal)
                        if (n <= 0) break
                        readTotal += n
                    }
                    if (readTotal < dataSize) continue

                    val rawDef = decodeStarDictDataPayload(entryBytes, sameTypeSequence).trim()
                    if (rawDef.isEmpty()) continue

                    val looksHtml = isHtmlType || (rawDef.contains('<') && rawDef.contains('>'))
                    val plainDef = if (looksHtml) {
                        BglParser.cleanHtmlAndEntities(rawDef).trim()
                    } else {
                        rawDef
                    }

                    if (plainDef.isNotEmpty()) {
                        emit(
                            ParsedDictionaryEntry(
                                headword = headword,
                                definition = plainDef,
                                definitionHtml = rawDef.takeIf { looksHtml }
                            )
                        )
                    }
                }
            }
        }
    }.flowOn(Dispatchers.IO)

    private fun ensureUncompressedDictFile(bundle: StarDictExtractedBundle): File {
        val lowerName = bundle.dictFile.name.lowercase()
        if (!lowerName.endsWith(".dz") && !lowerName.endsWith(".gz")) {
            return bundle.dictFile
        }

        val targetFile = File(bundle.workingDir, "${bundle.dictFile.nameWithoutExtension}.unpacked")
        if (targetFile.exists() && targetFile.length() > 0L) {
            return targetFile
        }

        val buffer = ByteArray(STREAM_BUFFER_SIZE)
        GZIPInputStream(BufferedInputStream(FileInputStream(bundle.dictFile), STREAM_BUFFER_SIZE)).use { gzIn ->
            FileOutputStream(targetFile).use { fos ->
                while (true) {
                    val n = gzIn.read(buffer)
                    if (n <= 0) break
                    fos.write(buffer, 0, n)
                }
            }
        }
        return targetFile
    }

    private fun openIdxStream(idxFile: File): InputStream {
        val fis = FileInputStream(idxFile)
        return if (idxFile.name.lowercase().endsWith(".gz")) {
            GZIPInputStream(BufferedInputStream(fis, STREAM_BUFFER_SIZE))
        } else {
            fis
        }
    }

    private fun decodeStarDictDataPayload(
        bytes: ByteArray,
        sameTypeSequence: String?
    ): String {
        if (!sameTypeSequence.isNullOrEmpty()) {
            // Quando sametypesequence está presente no .ifo, o payload contém o texto diretamente
            // (com múltiplos campos separados por NUL caso haja mais de um tipo na sequência).
            return bytes
                .toString(StandardCharsets.UTF_8)
                .trimEnd('\u0000')
                .replace('\u0000', '\n')
        }

        // Quando sametypesequence está ausente, o primeiro byte indica o tipo ('m', 'h', 'g', 't', etc.)
        if (bytes.size >= 2 && bytes[0].toInt().toChar().isLetter()) {
            return String(bytes, 1, bytes.size - 1, StandardCharsets.UTF_8)
                .trimEnd('\u0000')
                .replace('\u0000', '\n')
        }

        return String(bytes, StandardCharsets.UTF_8).trimEnd('\u0000')
    }

    private fun parseSameTypeSequence(ifoContent: String): String? {
        for (line in ifoContent.lineSequence()) {
            val trimmed = line.trim()
            if (trimmed.startsWith("sametypesequence=", ignoreCase = true)) {
                return trimmed.substringAfter('=').trim().takeIf { it.isNotEmpty() }
            }
        }
        return null
    }

    private fun parseIfoMetadata(fileName: String, ifoContent: String): DictionaryMetadata {
        val props = mutableMapOf<String, String>()
        for (line in ifoContent.lineSequence()) {
            val trimmed = line.trim()
            val eq = trimmed.indexOf('=')
            if (eq > 0) {
                props[trimmed.substring(0, eq).trim().lowercase()] = trimmed.substring(eq + 1).trim()
            }
        }
        val cleanName = fileName
            .removeSuffix(".tar.zst")
            .removeSuffix(".tzst")
            .removeSuffix(".tar.xz")
            .removeSuffix(".txz")
            .removeSuffix(".tar.bz2")
            .removeSuffix(".tbz2")
            .removeSuffix(".tar.gz")
            .removeSuffix(".tgz")
            .removeSuffix(".stardict")
            .removeSuffix(".zip")
            .substringBeforeLast('.')
        val slug = cleanName.lowercase().replace(Regex("[^a-z0-9_-]"), "_").ifEmpty { "stardict" }
        return DictionaryMetadata(
            code = slug,
            title = props["bookname"] ?: cleanName,
            sourceLanguage = "und",
            targetLanguage = "und",
            version = props["version"] ?: "2.4.2",
            author = props["author"],
            description = props["description"],
            estimatedEntryCount = props["wordcount"]?.toIntOrNull(),
            format = DictionaryFormat.STARDICT
        )
    }

    private suspend fun extractZipEntryText(
        source: DictionaryInputSource,
        predicate: (String) -> Boolean
    ): String? {
        ZipInputStream(source.openStream()).use { zis ->
            while (true) {
                val entry = zis.nextEntry ?: break
                if (!entry.isDirectory && predicate(entry.name)) {
                    return zis.bufferedReader(StandardCharsets.UTF_8).readText()
                }
            }
        }
        return null
    }

    private suspend fun extractZipToDir(
        source: DictionaryInputSource,
        destDir: File
    ): StarDictExtractedBundle? {
        val buffer = ByteArray(STREAM_BUFFER_SIZE)
        val canonicalRoot = destDir.canonicalPath + File.separator
        ZipInputStream(source.openStream()).use { zis ->
            while (true) {
                val entry = zis.nextEntry ?: break
                if (entry.isDirectory) continue
                val outFile = File(destDir, entry.name.trimStart('/', '\\'))
                if (!outFile.canonicalPath.startsWith(canonicalRoot)) continue
                outFile.parentFile?.mkdirs()
                FileOutputStream(outFile).use { fos ->
                    while (true) {
                        val n = zis.read(buffer)
                        if (n <= 0) break
                        fos.write(buffer, 0, n)
                    }
                }
            }
        }
        val files = destDir.walkTopDown().filter { it.isFile }.toList()
        val ifo = files.firstOrNull { it.name.lowercase().endsWith(".ifo") } ?: return null
        val idx = files.firstOrNull { it.name.lowercase().endsWith(".idx") || it.name.lowercase().endsWith(".idx.gz") }
            ?: return null
        val dict = files.firstOrNull {
            val n = it.name.lowercase()
            n.endsWith(".dict") || n.endsWith(".dict.dz") || n.endsWith(".dict.gz")
        } ?: return null
        return StarDictExtractedBundle(ifo, idx, dict, destDir)
    }

    companion object {
        private const val STREAM_BUFFER_SIZE = 16 * 1024
        private const val MAX_ENTRY_SIZE_BYTES = 8 * 1024 * 1024 // 8 MB
    }
}
