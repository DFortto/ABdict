// Copyright (c) 2026 DFortto. Licensed under GNU GPLv3.
package io.github.dfortto.abdict.ui

import android.content.Context
import android.content.Intent

/**
 * Extrai e higieniza texto simples recebido via [Intent.ACTION_SEND] ("Compartilhar"),
 * removendo URLs, metadados em linhas adicionais e aspas/pontuação externas adicionadas
 * por navegadores e leitores de e-books.
 */
object SharedTextExtractor {

    private val INLINE_URL_REGEX = Regex(
        pattern = """(?i)\b(?:https?://|www\.)[^\s<>\[\]()]+"""
    )

    private val WHITESPACE_RUN_REGEX = Regex("""\s+""")

    private val SURROUNDING_PUNCTUATION_CHARS: Set<Char> = setOf(
        '"', '\'', '“', '”', '‘', '’', '«', '»',
        '.', ',', ';', ':', '!', '?',
        '(', ')', '[', ']', '{', '}', '<', '>',
        '—', '–', '…'
    )

    /**
     * Lê o texto compartilhado de [Intent.EXTRA_TEXT] (String ou CharSequence) com fallback
     * para `intent.clipData?.getItemAt(0)?.coerceToText(context)` quando `EXTRA_TEXT` for nulo.
     */
    fun extractRawSharedText(intent: Intent?, context: Context): String? {
        if (intent == null) return null

        val extraString = intent.getStringExtra(Intent.EXTRA_TEXT)
        if (!extraString.isNullOrBlank()) {
            return extraString
        }

        val extraCharSeq = intent.getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString()
        if (!extraCharSeq.isNullOrBlank()) {
            return extraCharSeq
        }

        val clipData = intent.clipData ?: return null
        if (clipData.itemCount <= 0) return null
        return runCatching {
            clipData.getItemAt(0)?.coerceToText(context)?.toString()
        }.getOrNull()?.takeIf { it.isNotBlank() }
    }

    /**
     * Limpa o texto bruto compartilhado para consulta no dicionário:
     * - Seleciona a primeira linha não vazia válida (ignorando linhas contendo apenas URL ou pontuação);
     * - Remove URLs (`http://`, `https://`, `www.`) e metadados em linhas subsequentes;
     * - Remove espaços extras e pontuação/aspas ao redor do termo, preservando espaços internos,
     *   hifens e apóstrofos dentro de expressões (ex.: `"in spite of"`, `"well-known"`).
     *
     * Retorna `null` se o conteúdo estiver vazio ou não contiver nenhuma palavra válida.
     */
    fun sanitizeSharedText(rawText: String?): String? {
        if (rawText.isNullOrBlank()) return null

        val lines = rawText.split('\r', '\n')
        for (rawLine in lines) {
            val cleaned = cleanCandidateLine(rawLine)
            if (cleaned != null) {
                return cleaned
            }
        }
        return null
    }

    private fun cleanCandidateLine(line: String): String? {
        if (line.isBlank()) return null

        val withoutUrls = INLINE_URL_REGEX.replace(line, " ")
        val collapsed = WHITESPACE_RUN_REGEX.replace(withoutUrls, " ").trim()
        if (collapsed.isEmpty()) return null

        val trimmed = collapsed.trim { ch ->
            ch.isWhitespace() || ch in SURROUNDING_PUNCTUATION_CHARS
        }
        if (trimmed.isEmpty()) return null
        if (trimmed.none { it.isLetterOrDigit() }) return null

        return trimmed
    }
}
