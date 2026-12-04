// Copyright (c) 2026 DFortto. Licensed under GNU GPLv3.
package io.github.dfortto.abdict.domain.parser

import io.github.dfortto.abdict.data.parser.BglParser
import io.github.dfortto.abdict.data.parser.Ld2Parser
import io.github.dfortto.abdict.data.parser.StarDictParser
import io.github.dfortto.abdict.data.parser.TsvDictionaryParser
import java.io.File

/**
 * Fábrica e registro unificado de [DictionaryParser]:
 * - `.bgl` -> [BglParser] (Babylon)
 * - `.ld2` -> [Ld2Parser] (Lingoes)
 * - `.tar.bz2`, `.tbz2`, `.ifo`, `.dict.dz`, `.stardict.zip` -> [StarDictParser] (StarDict)
 * - `.tsv`, `.tab` -> [TsvDictionaryParser] (TSV)
 */
class DictionaryParserRegistry(
    private val parsers: List<DictionaryParser> = defaultParsers()
) {
    fun resolve(fileName: String, magicBytes: ByteArray? = null): DictionaryParser {
        return parsers.firstOrNull { it.canParse(fileName, magicBytes) }
            ?: throw DictionaryParseException(
                "Nenhum DictionaryParser registrado suporta o arquivo '$fileName'."
            )
    }

    fun availableFormats(): Set<DictionaryFormat> =
        parsers.flatMapTo(linkedSetOf()) { it.supportedFormats }

    companion object {
        fun defaultParsers(
            cacheRootProvider: () -> File = { File(System.getProperty("java.io.tmpdir") ?: "/tmp") }
        ): List<DictionaryParser> = listOf(
            BglParser(),
            Ld2Parser(cacheRootProvider),
            StarDictParser(cacheRootProvider),
            TsvDictionaryParser()
        )
    }
}
