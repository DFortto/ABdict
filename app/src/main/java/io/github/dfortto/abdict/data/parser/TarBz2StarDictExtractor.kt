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
        val canonicalDestDir = destDir.canonicalFile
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
                    extractZipStreaming(rawBuffered, canonicalDestDir, buffer)
                } else {
                    openDecompressedTarStream(fileName, rawBuffered, header, readHeader).use { decompressed ->
                        TarArchiveInputStream(decompressed, "UTF-8").use { tarIn ->
                            while (true) {
                                val entry = tarIn.nextEntry ?: break
                                val outFile = resolveSafeArchiveOutputFile(
                                    targetDir = canonicalDestDir,
                                    entryName = entry.name,
                                    isDirectory = entry.isDirectory,
                                    archiveLabel = "TAR"
                                )

                                if (entry.isSymbolicLink || entry.isLink) {
                                    validateSafeTarLinkTarget(
                                        targetDir = canonicalDestDir,
                                        entryName = entry.name,
                                        linkParentDir = outFile?.parentFile ?: canonicalDestDir,
                                        linkTarget = entry.linkName.orEmpty()
                                    )
                                    continue
                                }

                                if (outFile == null) continue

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
        } catch (e: SecurityException) {
            throw e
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
        buffer: ByteArray
    ) {
        ZipInputStream(rawBuffered).use { zipIn ->
            while (true) {
                val entry = zipIn.nextEntry ?: break
                val outFile = resolveSafeArchiveOutputFile(
                    targetDir = destDir,
                    entryName = entry.name,
                    isDirectory = entry.isDirectory,
                    archiveLabel = "ZIP"
                )
                if (outFile == null) {
                    zipIn.closeEntry()
                    continue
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

        private fun isAbsoluteArchivePath(path: String): Boolean =
            path.startsWith("/") ||
                path.startsWith("\\") ||
                (path.length >= 2 && path[0].isLetter() && path[1] == ':')

        /**
         * Valida e resolve o destino de uma entrada TAR ou ZIP contra [targetDir] usando
         * `canonicalFile`, permitindo entradas raiz `.` e `./` (que retornam `null` para serem
         * ignoradas no loop) e arquivos com prefixo `./`, enquanto bloqueia rigorosamente com
         * [SecurityException] tentativas reais de path traversal (`../`, `a/../../`) ou caminhos
         * absolutos (`/etc/passwd`, `/tmp/evil.txt`).
         */
        internal fun resolveSafeArchiveOutputFile(
            targetDir: File,
            entryName: String,
            isDirectory: Boolean,
            archiveLabel: String = "TAR"
        ): File? {
            val trimmed = entryName.trim()
            if (trimmed.isEmpty()) return null

            if (isAbsoluteArchivePath(trimmed)) {
                throw SecurityException(
                    "Entrada $archiveLabel insegura detectada fora do diretório alvo: $entryName"
                )
            }

            val canonicalTargetDir = targetDir.canonicalFile
            val canonicalTarget = canonicalTargetDir.path
            val canonicalOutFile = File(canonicalTargetDir, trimmed).canonicalFile
            val canonicalOut = canonicalOutFile.path

            val isInsideTarget = canonicalOut == canonicalTarget ||
                canonicalOut.startsWith(canonicalTarget + File.separator)
            if (!isInsideTarget) {
                throw SecurityException(
                    "Entrada $archiveLabel insegura detectada fora do diretório alvo: $entryName"
                )
            }

            if (canonicalOut == canonicalTarget) {
                if (isDirectory || trimmed == "." || trimmed == "./" || trimmed == ".\\") {
                    return null
                }
                throw SecurityException(
                    "Entrada $archiveLabel insegura detectada fora do diretório alvo: $entryName"
                )
            }

            return canonicalOutFile
        }

        internal fun validateSafeTarLinkTarget(
            targetDir: File,
            entryName: String,
            linkParentDir: File,
            linkTarget: String
        ) {
            val trimmedLink = linkTarget.trim()
            if (trimmedLink.isEmpty() || isAbsoluteArchivePath(trimmedLink)) {
                throw SecurityException(
                    "Link simbólico TAR inseguro detectado fora do diretório alvo: $entryName -> $linkTarget"
                )
            }
            val canonicalTarget = targetDir.canonicalFile.path
            val resolvedLink = File(linkParentDir, trimmedLink).canonicalFile.path
            val isInsideTarget = resolvedLink == canonicalTarget ||
                resolvedLink.startsWith(canonicalTarget + File.separator)
            if (!isInsideTarget) {
                throw SecurityException(
                    "Link simbólico TAR inseguro detectado fora do diretório alvo: $entryName -> $linkTarget"
                )
            }
        }

        private fun stripQueryAndFragment(fileName: String): String =
            fileName.substringBefore('?').substringBefore('#').trim().lowercase()

        fun isTarBz2FileName(fileName: String): Boolean {
            val lower = stripQueryAndFragment(fileName)
            return lower.endsWith(".tar.bz2") || lower.endsWith(".tbz2")
        }

        fun isTarXzFileName(fileName: String): Boolean {
            val lower = stripQueryAndFragment(fileName)
            return lower.endsWith(".tar.xz") || lower.endsWith(".txz")
        }

        fun isTarGzFileName(fileName: String): Boolean {
            val lower = stripQueryAndFragment(fileName)
            return lower.endsWith(".tar.gz") || lower.endsWith(".tgz")
        }

        fun isTarZstFileName(fileName: String): Boolean {
            val lower = stripQueryAndFragment(fileName)
            return lower.endsWith(".tar.zst") || lower.endsWith(".tzst")
        }

        fun isZipFileName(fileName: String): Boolean =
            stripQueryAndFragment(fileName).endsWith(".zip")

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
