// Copyright (c) 2026 DFortto. Licensed under GNU GPLv3.
package io.github.dfortto.abdict.data.parser

import io.github.dfortto.abdict.domain.parser.DictionaryInputSource
import io.github.dfortto.abdict.domain.parser.DictionaryParseException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream
import org.apache.commons.compress.compressors.bzip2.BZip2CompressorInputStream
import org.apache.commons.compress.compressors.xz.XZCompressorInputStream
import org.apache.commons.compress.compressors.zstandard.ZstdCompressorInputStream
import java.io.BufferedInputStream
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.util.UUID
import java.util.zip.GZIPInputStream
import java.util.zip.ZipInputStream

/**
 * Conjunto de arquivos StarDict localizados após a extração temporária em disco.
 */
data class StarDictExtractedBundle(
    val ifoFile: File,
    val idxFile: File,
    val dictFile: File,
    val workingDir: File
)

/**
 * Manipulador de importação para pacotes StarDict compactados em `.tar.zst`/`.tzst` (Wiktionary),
 * `.tar.xz`/`.txz` (FreeDict), `.tar.bz2`/`.tbz2`, `.tar.gz`/`.tgz` e `.zip` (`reader.dict`).
 *
 * Extrai o arquivo via streaming para um subdiretório exclusivo dentro do `cacheDir` do aplicativo,
 * localiza `.ifo`, `.idx` e `.dict`/`.dict.dz` mesmo dentro de subpastas aninhadas e garante a
 * remoção recursiva dos temporários em `finally`.
 */
class TarBz2StarDictExtractor(
    private val cacheRootProvider: () -> File = { File(System.getProperty("java.io.tmpdir") ?: "/tmp") }
) {

    suspend fun <T> withExtractedBundle(
        fileName: String,
        source: DictionaryInputSource,
        action: suspend (StarDictExtractedBundle) -> T
    ): T {
        val tempDir = File(cacheRootProvider(), "stardict_archive_${UUID.randomUUID()}")
        try {
            val bundle = withContext(Dispatchers.IO) {
                if (!tempDir.mkdirs() && !tempDir.exists()) {
                    throw DictionaryParseException("Não foi possível criar diretório temporário em cacheDir.")
                }
                extractArchiveStreaming(fileName = fileName, source = source, destDir = tempDir)
                locateStarDictFiles(tempDir)
            }
            return action(bundle)
        } finally {
            withContext(Dispatchers.IO) {
                runCatching { tempDir.deleteRecursively() }
            }
        }
    }

    private suspend fun extractArchiveStreaming(
        fileName: String,
        source: DictionaryInputSource,
        destDir: File
    ) {
        val canonicalDestPath = destDir.canonicalPath + File.separator
        val buffer = ByteArray(STREAM_BUFFER_SIZE)

        try {
            BufferedInputStream(source.openStream(), STREAM_BUFFER_SIZE).use { rawBuffered ->
                rawBuffered.mark(MAGIC_PROBE_BYTES)
                val header = ByteArray(MAGIC_PROBE_BYTES)
                val readHeader = rawBuffered.read(header)
                rawBuffered.reset()

                val isZip = isZipMagic(header, readHeader) ||
                    (readHeader <= 0 && isZipFileName(fileName))

                if (isZip) {
                    extractZipStreaming(rawBuffered, destDir, canonicalDestPath, buffer)
                } else {
                    openDecompressedTarStream(fileName, rawBuffered, header, readHeader).use { decompressed ->
                        TarArchiveInputStream(decompressed, "UTF-8").use { tarIn ->
                            while (true) {
                                val entry = tarIn.nextEntry ?: break
                                val cleanName = entry.name.trimStart('/', '\\')
                                if (cleanName.isEmpty()) continue

                                val outFile = File(destDir, cleanName)
                                val canonicalOutPath = outFile.canonicalPath
                                if (!canonicalOutPath.startsWith(canonicalDestPath)) {
                                    throw DictionaryParseException(
                                        "Entrada TAR insegura detectada fora do diretório alvo: ${entry.name}"
                                    )
                                }

                                if (entry.isDirectory) {
                                    outFile.mkdirs()
                                } else {
                                    outFile.parentFile?.mkdirs()
                                    FileOutputStream(outFile).use { fos ->
                                        while (true) {
                                            val read = tarIn.read(buffer)
                                            if (read <= 0) break
                                            fos.write(buffer, 0, read)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        } catch (e: DictionaryParseException) {
            throw e
        } catch (e: Exception) {
            throw DictionaryParseException(
                message = "Falha ao descomprimir o arquivo '$fileName' (StarDict).",
                cause = e
            )
        }
    }

    private fun extractZipStreaming(
        rawBuffered: BufferedInputStream,
        destDir: File,
        canonicalDestPath: String,
        buffer: ByteArray
    ) {
        ZipInputStream(rawBuffered).use { zipIn ->
            while (true) {
                val entry = zipIn.nextEntry ?: break
                val cleanName = entry.name.trimStart('/', '\\')
                if (cleanName.isEmpty()) {
                    zipIn.closeEntry()
                    continue
                }

                val outFile = File(destDir, cleanName)
                val canonicalOutPath = outFile.canonicalPath
                if (!canonicalOutPath.startsWith(canonicalDestPath)) {
                    throw DictionaryParseException(
                        "Entrada ZIP insegura detectada fora do diretório alvo: ${entry.name}"
                    )
                }

                if (entry.isDirectory) {
                    outFile.mkdirs()
                } else {
                    outFile.parentFile?.mkdirs()
                    FileOutputStream(outFile).use { fos ->
                        while (true) {
                            val read = zipIn.read(buffer)
                            if (read <= 0) break
                            fos.write(buffer, 0, read)
                        }
                    }
                }
                zipIn.closeEntry()
            }
        }
    }

    private fun openDecompressedTarStream(
        fileName: String,
        bufferedStream: BufferedInputStream,
        header: ByteArray,
        read: Int
    ): InputStream {
        val lower = fileName.lowercase()
        return when {
            isZstdMagic(header, read) -> ZstdCompressorInputStream(bufferedStream)
            isXzMagic(header, read) -> XZCompressorInputStream(bufferedStream, true)
            isBzip2Magic(header, read) -> BZip2CompressorInputStream(bufferedStream, true)
            isGzipMagic(header, read) -> GZIPInputStream(bufferedStream, STREAM_BUFFER_SIZE)
            isTarZstFileName(lower) -> ZstdCompressorInputStream(bufferedStream)
            isTarXzFileName(lower) -> XZCompressorInputStream(bufferedStream, true)
            isTarGzFileName(lower) -> GZIPInputStream(bufferedStream, STREAM_BUFFER_SIZE)
            else -> BZip2CompressorInputStream(bufferedStream, true)
        }
    }

    private fun locateStarDictFiles(rootDir: File): StarDictExtractedBundle {
        val allFiles = rootDir.walkTopDown().filter { it.isFile }.toList()

        val ifoFile = allFiles.firstOrNull { it.name.lowercase().endsWith(".ifo") }
            ?: throw DictionaryParseException("Arquivo .ifo não encontrado dentro do pacote StarDict.")

        val stem = ifoFile.name.substringBeforeLast('.')
        val siblingOrAny = { predicate: (String) -> Boolean ->
            allFiles.firstOrNull {
                it.parentFile == ifoFile.parentFile &&
                    it.name.startsWith("$stem.", ignoreCase = true) &&
                    predicate(it.name.lowercase())
            } ?: allFiles.firstOrNull { predicate(it.name.lowercase()) }
        }

        val idxFile = siblingOrAny { name ->
            name.endsWith(".idx") || name.endsWith(".idx.gz")
        } ?: throw DictionaryParseException("Arquivo .idx não encontrado dentro do pacote StarDict.")

        val dictFile = siblingOrAny { name ->
            name.endsWith(".dict") || name.endsWith(".dict.dz") || name.endsWith(".dict.gz")
        } ?: throw DictionaryParseException("Arquivo .dict / .dict.dz não encontrado dentro do pacote StarDict.")

        return StarDictExtractedBundle(
            ifoFile = ifoFile,
            idxFile = idxFile,
            dictFile = dictFile,
            workingDir = rootDir
        )
    }

    companion object {
        private const val STREAM_BUFFER_SIZE = 16 * 1024
        private const val MAGIC_PROBE_BYTES = 6

        fun isTarBz2FileName(fileName: String): Boolean {
            val lower = fileName.lowercase()
            return lower.endsWith(".tar.bz2") || lower.endsWith(".tbz2")
        }

        fun isTarXzFileName(fileName: String): Boolean {
            val lower = fileName.lowercase()
            return lower.endsWith(".tar.xz") || lower.endsWith(".txz")
        }

        fun isTarGzFileName(fileName: String): Boolean {
            val lower = fileName.lowercase()
            return lower.endsWith(".tar.gz") || lower.endsWith(".tgz")
        }

        fun isTarZstFileName(fileName: String): Boolean {
            val lower = fileName.lowercase()
            return lower.endsWith(".tar.zst") || lower.endsWith(".tzst")
        }

        fun isZipFileName(fileName: String): Boolean =
            fileName.lowercase().endsWith(".zip")

        fun isSupportedTarArchiveFileName(fileName: String): Boolean =
            isTarBz2FileName(fileName) ||
                isTarXzFileName(fileName) ||
                isTarGzFileName(fileName) ||
                isTarZstFileName(fileName) ||
                isZipFileName(fileName)

        internal fun isZstdMagic(bytes: ByteArray, length: Int = bytes.size): Boolean =
            length >= 4 &&
                bytes[0] == 0x28.toByte() &&
                bytes[1] == 0xB5.toByte() &&
                bytes[2] == 0x2F.toByte() &&
                bytes[3] == 0xFD.toByte()

        internal fun isZipMagic(bytes: ByteArray, length: Int = bytes.size): Boolean =
            length >= 4 &&
                bytes[0] == 0x50.toByte() &&
                bytes[1] == 0x4B.toByte() &&
                (bytes[2] == 0x03.toByte() || bytes[2] == 0x05.toByte() || bytes[2] == 0x07.toByte()) &&
                (bytes[3] == 0x04.toByte() || bytes[3] == 0x06.toByte() || bytes[3] == 0x08.toByte())

        internal fun isXzMagic(bytes: ByteArray, length: Int = bytes.size): Boolean =
            length >= 6 &&
                bytes[0] == 0xFD.toByte() &&
                bytes[1] == 0x37.toByte() &&
                bytes[2] == 0x7A.toByte() &&
                bytes[3] == 0x58.toByte() &&
                bytes[4] == 0x5A.toByte() &&
                bytes[5] == 0x00.toByte()

        internal fun isBzip2Magic(bytes: ByteArray, length: Int = bytes.size): Boolean =
            length >= 3 &&
                bytes[0] == 'B'.code.toByte() &&
                bytes[1] == 'Z'.code.toByte() &&
                bytes[2] == 'h'.code.toByte()

        internal fun isGzipMagic(bytes: ByteArray, length: Int = bytes.size): Boolean =
            length >= 2 &&
                bytes[0] == 0x1F.toByte() &&
                bytes[1] == 0x8B.toByte()
    }
}
