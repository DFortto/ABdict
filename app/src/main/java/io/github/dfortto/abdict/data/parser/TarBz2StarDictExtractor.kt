// Copyright (c) 2026 DFortto. Licensed under GNU GPLv3.
package io.github.dfortto.abdict.data.parser

import io.github.dfortto.abdict.domain.parser.DictionaryInputSource
import io.github.dfortto.abdict.domain.parser.DictionaryParseException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream
import org.apache.commons.compress.compressors.bzip2.BZip2CompressorInputStream
import java.io.BufferedInputStream
import java.io.File
import java.io.FileOutputStream
import java.util.UUID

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
 * Manipulador de importação para pacotes StarDict compactados em `.tar.bz2` ou `.tbz2`.
 *
 * Extrai o arquivo via streaming ([BZip2CompressorInputStream] + [TarArchiveInputStream]) para
 * um subdiretório exclusivo dentro do `cacheDir` do aplicativo, localiza `.ifo`, `.idx` e
 * `.dict`/`.dict.dz` e garante a remoção recursiva dos temporários em `finally`.
 */
class TarBz2StarDictExtractor(
    private val cacheRootProvider: () -> File = { File(System.getProperty("java.io.tmpdir") ?: "/tmp") }
) {

    suspend fun <T> withExtractedBundle(
        fileName: String,
        source: DictionaryInputSource,
        action: suspend (StarDictExtractedBundle) -> T
    ): T {
        val tempDir = File(cacheRootProvider(), "stardict_tarbz2_${UUID.randomUUID()}")
        try {
            val bundle = withContext(Dispatchers.IO) {
                if (!tempDir.mkdirs() && !tempDir.exists()) {
                    throw DictionaryParseException("Não foi possível criar diretório temporário em cacheDir.")
                }
                extractTarBz2Streaming(fileName = fileName, source = source, destDir = tempDir)
                locateStarDictFiles(tempDir)
            }
            return action(bundle)
        } finally {
            withContext(Dispatchers.IO) {
                runCatching { tempDir.deleteRecursively() }
            }
        }
    }

    private suspend fun extractTarBz2Streaming(
        fileName: String,
        source: DictionaryInputSource,
        destDir: File
    ) {
        val canonicalDestPath = destDir.canonicalPath + File.separator
        val buffer = ByteArray(STREAM_BUFFER_SIZE)

        try {
            BufferedInputStream(source.openStream(), STREAM_BUFFER_SIZE).use { rawBuffered ->
                BZip2CompressorInputStream(rawBuffered, true).use { bz2In ->
                    TarArchiveInputStream(bz2In, "UTF-8").use { tarIn ->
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
        } catch (e: DictionaryParseException) {
            throw e
        } catch (e: Exception) {
            throw DictionaryParseException(
                message = "Falha ao descomprimir o arquivo '$fileName' (.tar.bz2).",
                cause = e
            )
        }
    }

    private fun locateStarDictFiles(rootDir: File): StarDictExtractedBundle {
        val allFiles = rootDir.walkTopDown().filter { it.isFile }.toList()

        val ifoFile = allFiles.firstOrNull { it.name.lowercase().endsWith(".ifo") }
            ?: throw DictionaryParseException("Arquivo .ifo não encontrado dentro do pacote .tar.bz2.")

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
        } ?: throw DictionaryParseException("Arquivo .idx não encontrado dentro do pacote .tar.bz2.")

        val dictFile = siblingOrAny { name ->
            name.endsWith(".dict") || name.endsWith(".dict.dz") || name.endsWith(".dict.gz")
        } ?: throw DictionaryParseException("Arquivo .dict / .dict.dz não encontrado dentro do pacote .tar.bz2.")

        return StarDictExtractedBundle(
            ifoFile = ifoFile,
            idxFile = idxFile,
            dictFile = dictFile,
            workingDir = rootDir
        )
    }

    companion object {
        private const val STREAM_BUFFER_SIZE = 16 * 1024

        fun isTarBz2FileName(fileName: String): Boolean {
            val lower = fileName.lowercase()
            return lower.endsWith(".tar.bz2") || lower.endsWith(".tbz2")
        }
    }
}
