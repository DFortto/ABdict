// Copyright (c) 2026 DFortto. Licensed under GNU GPLv3.
package io.github.dfortto.abdict.domain.parser

import kotlinx.coroutines.flow.Flow
import java.io.InputStream

/**
 * Abstração de uma fonte de dados de dicionário (ex.: URI do Storage Access Framework, Asset, Arquivo local).
 * Fornece novas instâncias de [InputStream] sob demanda para permitir leitura separada de metadados e verbetes.
 */
fun interface DictionaryInputSource {
    suspend fun openStream(): InputStream
}

/**
 * Contrato principal para leitores/parsers de arquivos de dicionário (StarDict, DSL, JSONL, TSV, etc.).
 *
 * Projetado com [Flow] (streaming reativo) em vez de listas em memória para suportar dicionários com
 * centenas de milhares de verbetes sem causar `OutOfMemoryError` no Android.
 */
interface DictionaryParser {

    /**
     * Conjunto de formatos suportados por esta implementação.
     */
    val supportedFormats: Set<DictionaryFormat>

    /**
     * Verifica se este parser é capaz de processar o arquivo informado com base no nome/extensão
     * e, opcionalmente, nos primeiros bytes de assinatura (magic header).
     */
    fun canParse(fileName: String, magicBytes: ByteArray? = null): Boolean

    /**
     * Extrai apenas os metadados do dicionário sem carregar todos os verbetes na memória.
     */
    suspend fun parseMetadata(
        fileName: String,
        source: DictionaryInputSource
    ): DictionaryMetadata

    /**
     * Emite os verbetes de forma preguiçosa (cold [Flow]) conforme o stream é lido.
     *
     * @throws DictionaryParseException caso o conteúdo esteja malformado.
     */
    fun parseEntries(
        source: DictionaryInputSource
    ): Flow<ParsedDictionaryEntry>
}
