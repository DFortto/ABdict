// Copyright (c) 2026 DFortto. Licensed under GNU GPLv3.
package io.github.dfortto.abdict.feature.copy

import java.util.Locale

/**
 * Valida, higieniza e deduplica textos lidos da área de transferência no modo
 * "Copiar e Abrir ABdict", garantindo que apenas palavras ou expressões curtas válidas
 * acionem o pop-up (rejeitando URLs, e-mails, parágrafos longos e cópias internas do ABdict).
 */
object CopyAutoLookupValidator {

    const val MAX_CHAR_LENGTH = 50
    const val MAX_WORD_COUNT = 4
    const val DEFAULT_COOLDOWN_MS = 2_000L
    const val DEFAULT_INTERNAL_COPY_WINDOW_MS = 5_000L

    private val URL_REGEX = Regex(
        pattern = """(?i)(?:https?://|ftp://|www\.)\S+|\b[a-z0-9-]+(?:\.[a-z0-9-]+)+(?:/\S*)?\b"""
    )

    private val EMAIL_REGEX = Regex(
        pattern = """(?i)\b[A-Z0-9._%+-]+@[A-Z0-9.-]+\.[A-Z]{2,}\b"""
    )

    private val WHITESPACE_RUN_REGEX = Regex("""\s+""")

    private val SURROUNDING_TRIM_CHARS: Set<Char> = setOf(
        '"', '\'', '“', '”', '‘', '’', '«', '»',
        '.', ',', ';', ':', '!', '?',
        '(', ')', '[', ']', '{', '}', '<', '>',
        '—', '–', '…'
    )

    /**
     * Valida e limpa o texto copiado para consulta automática no dicionário.
     *
     * Regras:
     * - Rejeita texto nulo, vazio ou com múltiplas linhas (parágrafos).
     * - Rejeita URLs e endereços de e-mail.
     * - Remove espaços extras e pontuação/aspas ao redor.
     * - Exige pelo menos uma letra, máximo de [MAX_WORD_COUNT] palavras (4) e
     *   máximo de [MAX_CHAR_LENGTH] caracteres (50).
     */
    fun sanitizeAndValidate(rawText: String?): String? {
        if (rawText.isNullOrBlank()) return null

        val outerTrimmed = rawText.trim()
        if (outerTrimmed.isEmpty()) return null

        // Rejeita trechos com múltiplas linhas (ex.: parágrafos ou listas copiadas).
        if (outerTrimmed.contains('\n') || outerTrimmed.contains('\r')) {
            return null
        }

        // Rejeita URLs e e-mails antes da remoção de pontuação.
        if (URL_REGEX.containsMatchIn(outerTrimmed) || EMAIL_REGEX.containsMatchIn(outerTrimmed)) {
            return null
        }

        val collapsed = WHITESPACE_RUN_REGEX.replace(outerTrimmed, " ")
        val cleaned = collapsed.trim { ch ->
            ch.isWhitespace() || ch in SURROUNDING_TRIM_CHARS
        }

        if (cleaned.isEmpty()) return null
        if (cleaned.length > MAX_CHAR_LENGTH) return null
        if (cleaned.none { it.isLetter() }) return null

        val words = cleaned.split(' ').filter { it.isNotEmpty() }
        if (words.isEmpty() || words.size > MAX_WORD_COUNT) {
            return null
        }

        return cleaned
    }
}

/**
 * Guarda com estado (thread-safe) responsável por:
 * 1. Ignorar textos recém-copiados pelo próprio ABdict ([markInternalCopy]);
 * 2. Validar o termo via [CopyAutoLookupValidator.sanitizeAndValidate];
 * 3. Aplicar cooldown curto (padrão 2 s) para evitar reabrir o pop-up para o mesmo termo.
 */
class CopyLookupGuard(
    private val cooldownMs: Long = CopyAutoLookupValidator.DEFAULT_COOLDOWN_MS,
    private val internalCopyWindowMs: Long = CopyAutoLookupValidator.DEFAULT_INTERNAL_COPY_WINDOW_MS
) {

    private var lastInternalRawNormalized: String? = null
    private var lastInternalCleanedNormalized: String? = null
    private var lastInternalCopyAtMs: Long = Long.MIN_VALUE

    private var lastAcceptedNormalized: String? = null
    private var lastAcceptedAtMs: Long = Long.MIN_VALUE

    @Synchronized
    fun markInternalCopy(text: String, nowMs: Long = System.currentTimeMillis()) {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) return
        lastInternalRawNormalized = trimmed.lowercase(Locale.ROOT)
        lastInternalCleanedNormalized = CopyAutoLookupValidator.sanitizeAndValidate(trimmed)
            ?.lowercase(Locale.ROOT)
        lastInternalCopyAtMs = nowMs
    }

    @Synchronized
    fun isWithinInternalCopyWindow(nowMs: Long = System.currentTimeMillis()): Boolean {
        if (lastInternalCopyAtMs == Long.MIN_VALUE) return false
        val elapsed = nowMs - lastInternalCopyAtMs
        return elapsed in 0L until internalCopyWindowMs
    }

    @Synchronized
    fun isInternalCopy(rawText: String, nowMs: Long = System.currentTimeMillis()): Boolean {
        if (!isWithinInternalCopyWindow(nowMs)) return false
        val normalizedRaw = rawText.trim().lowercase(Locale.ROOT)
        if (normalizedRaw.isEmpty()) return false
        if (normalizedRaw == lastInternalRawNormalized) return true
        val cleaned = CopyAutoLookupValidator.sanitizeAndValidate(rawText)?.lowercase(Locale.ROOT)
        if (cleaned != null && cleaned == lastInternalCleanedNormalized) return true
        return false
    }

    @Synchronized
    fun validateAndAccept(rawText: String?, nowMs: Long = System.currentTimeMillis()): String? {
        if (rawText.isNullOrBlank()) return null
        if (isInternalCopy(rawText, nowMs)) return null

        val cleaned = CopyAutoLookupValidator.sanitizeAndValidate(rawText) ?: return null
        val normalizedKey = cleaned.lowercase(Locale.ROOT)

        if (lastAcceptedNormalized == normalizedKey && lastAcceptedAtMs != Long.MIN_VALUE) {
            val elapsed = nowMs - lastAcceptedAtMs
            if (elapsed in 0L until cooldownMs) {
                return null
            }
        }

        lastAcceptedNormalized = normalizedKey
        lastAcceptedAtMs = nowMs
        return cleaned
    }

    @Synchronized
    fun reset() {
        lastInternalRawNormalized = null
        lastInternalCleanedNormalized = null
        lastInternalCopyAtMs = Long.MIN_VALUE
        lastAcceptedNormalized = null
        lastAcceptedAtMs = Long.MIN_VALUE
    }
}
