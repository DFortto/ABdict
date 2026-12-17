// Copyright (c) 2026 DFortto. Licensed under GNU GPLv3.
package io.github.dfortto.abdict.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import io.github.dfortto.abdict.data.catalog.CatalogSource
import io.github.dfortto.abdict.data.local.entity.DictionaryEntity
import io.github.dfortto.abdict.data.local.model.DictionarySearchResult
import java.util.Locale

data class FreeDictLine(
    val senseNumber: String? = null,
    val text: String,
    val isExample: Boolean = false
)

data class FreeDictSection(
    val partOfSpeech: String? = null,
    val lines: List<FreeDictLine>
)

data class FreeDictFormattedEntry(
    val inlinePhonetic: String? = null,
    val sections: List<FreeDictSection>,
    val plainCompactText: String
)

/**
 * Formatador dedicado exclusivamente a dicionários **FreeDict** (sem alterar os dados crus no Room
 * nem a exibição de WordNet, Wiktionary, reader.dict, Babylon `.bgl`, Lingoes `.ld2` ou TSV).
 *
 * Regras de compactação:
 * 1. Elimina marcadores órfãos (`•`, `-`) e une marcadores soltos ao texto seguinte.
 * 2. Colapsa quebras de linha excessivas entre IPA, classe gramatical e significados.
 * 3. Agrupa sequências de traduções curtas sob a mesma classe gramatical/sentido na mesma linha
 *    separadas por vírgula (`arreglo, acotejo, arreglada`).
 * 4. Preserva sentidos numerados (`1.`, `2.`, `3.`) e exemplos de uso em linhas próprias compactas.
 */
object FreeDictFormatter {

    private const val MAX_SHORT_TRANSLATION_CHARS = 46
    private const val MAX_SHORT_TRANSLATION_WORDS = 5

    private val NON_FREEDICT_CODE_PREFIXES = listOf(
        "oewn_",
        "wordnet",
        "wiktionary_",
        "readerdict_",
        "bgl_",
        "ld2_"
    )

    private val NON_FREEDICT_MARKERS = listOf(
        "wordnet",
        "wiktionary",
        "reader.dict",
        "readerdict",
        "babylon",
        "lingoes"
    )

    private val FREEDICT_HTML_ORPHAN_LI_REGEX = Regex(
        """<li\b[^>]*>\s*(?:<br\s*/?>\s*)*</li>|<li\b[^>]*>\s*<p\b[^>]*>""",
        RegexOption.IGNORE_CASE
    )
    private val ORPHAN_BULLET_LINE_REGEX = Regex("""^\s*[•·▪◦\-–—*]+\s*$""")
    private val LEADING_BULLET_REGEX = Regex("""^\s*[•·▪◦\-–—*]+\s+""")
    private val ORPHAN_SENSE_NUMBER_REGEX = Regex("""^\s*(\d{1,2})\s*[.)]\s*$""")
    private val INLINE_SENSE_NUMBER_REGEX = Regex("""^\s*(\d{1,2})\s*[.)]\s+(.+)$""")
    private val IPA_LINE_REGEX = Regex("""^\s*(/[^/\n]{1,64}/|\[[^\[\]\n]{1,64}\])\s*$""")
    private val HTML_SCRIPT_STYLE_REGEX = Regex("""<(script|style)\b[^>]*>.*?</\1>""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
    private val HTML_LI_OPEN_REGEX = Regex("""<li\b[^>]*>""", RegexOption.IGNORE_CASE)
    private val HTML_BLOCK_BREAK_REGEX = Regex("""<(?:br\s*/?|/?p\b[^>]*|/?div\b[^>]*|/?ul\b[^>]*|/?ol\b[^>]*|/?li\b[^>]*|/?tr\b[^>]*|/?blockquote\b[^>]*|/?ex\b[^>]*|/?pos\b[^>]*|/?dtrn\b[^>]*|/?sense\b[^>]*)>""", RegexOption.IGNORE_CASE)
    private val HTML_ANY_TAG_REGEX = Regex("""<[^>]+>""")
    private val NUMERIC_ENTITY_REGEX = Regex("""&#(x?[0-9a-fA-F]+);""")
    private val MULTI_SPACE_REGEX = Regex("""[ \t]{2,}""")
    private val EXAMPLE_PREFIX_REGEX = Regex("""^(?:ex\.?|e\.g\.|exemplo|example|ejemplo|beispiel)\s*:""", RegexOption.IGNORE_CASE)

    /**
     * Classes gramaticais reconhecidas em verbetes FreeDict (inglês e idiomas europeus comuns).
     */
    private val KNOWN_POS_TOKENS: Set<String> = setOf(
        "noun", "n", "n.", "subst", "subst.", "substantivo", "sustantivo", "nom", "nomen",
        "verb", "v", "v.", "vt", "vt.", "vi", "vi.", "v.t.", "v.i.", "verbo", "verbe",
        "transitive verb", "intransitive verb", "reflexive verb", "auxiliary verb", "modal verb",
        "adjective", "adj", "adj.", "adjetivo", "adjectif", "adjektiv", "aggettivo",
        "adverb", "adv", "adv.", "advérbio", "adverbio", "adverbe",
        "pronoun", "pron", "pron.", "pronome", "pronombre", "pronom",
        "preposition", "prep", "prep.", "preposição", "preposición", "préposition",
        "conjunction", "conj", "conj.", "conjunção", "conjunción",
        "interjection", "interj", "interj.", "interjeição", "interjección",
        "article", "art", "art.", "artigo", "artículo",
        "numeral", "num", "num.", "determiner", "det", "det.",
        "abbreviation", "abbr", "abbr.", "acronym", "prefix", "suffix", "particle", "phrase",
        "masculine", "feminine", "neuter", "plural", "singular",
        "s.m.", "s.f.", "m.", "f.", "pl.", "pl"
    )

    private val POS_QUALIFIER_WORDS: Set<String> = setOf(
        "masculine", "feminine", "neuter", "plural", "singular", "countable", "uncountable",
        "transitive", "intransitive", "reflexive", "colloquial", "informal", "formal",
        "figurative", "archaic", "obsolete", "m", "f", "n", "pl", "sg"
    )

    /**
     * Identifica se o verbete pertence a um dicionário FreeDict (por metadados explícitos ou,
     * como fallback para dicionários FreeDict já instalados, pela assinatura estrutural do texto).
     */
    fun isFreeDictEntry(
        entry: DictionarySearchResult,
        dictionary: DictionaryEntity? = null,
        sourceName: String? = null
    ): Boolean {
        if (sourceName.equals(CatalogSource.FREEDICT.displayName, ignoreCase = true)) {
            return true
        }
        if (!sourceName.isNullOrBlank()) {
            return false
        }

        val code = dictionary?.code.orEmpty().lowercase(Locale.ROOT)
        val author = dictionary?.author.orEmpty().lowercase(Locale.ROOT)
        val description = dictionary?.description.orEmpty().lowercase(Locale.ROOT)
        val title = (dictionary?.title ?: entry.dictionaryTitle).lowercase(Locale.ROOT)

        val hasExplicitFreeDictMetadata = code.startsWith("freedict") ||
            author.contains("freedict") ||
            description.contains("freedict") ||
            title.contains("freedict")
        if (hasExplicitFreeDictMetadata) {
            return true
        }

        val isKnownOtherDictionary = NON_FREEDICT_CODE_PREFIXES.any { code.startsWith(it) } ||
            NON_FREEDICT_MARKERS.any { marker ->
                title.contains(marker) || author.contains(marker) || description.contains(marker)
            }
        if (isKnownOtherDictionary) {
            return false
        }

        val rawBody = entry.definitionHtml?.takeIf { it.isNotBlank() } ?: entry.definition
        return hasFreeDictStructuralSignature(rawBody)
    }

    /**
     * Detecta a assinatura típica de verbetes FreeDict já instalados antes desta atualização:
     * marcadores órfãos (`•` seguido de quebra de linha), listas HTML vazias (`<li></li>`) ou
     * bloco IPA + classe gramatical isolada + sequência de bullets.
     */
    internal fun hasFreeDictStructuralSignature(rawText: String): Boolean {
        if (rawText.isBlank()) return false
        if (FREEDICT_HTML_ORPHAN_LI_REGEX.containsMatchIn(rawText)) {
            return true
        }
        val normalized = normalizeHtmlToLinesSource(rawText)
        val rawLines = normalized.split('\n')
        val hasOrphanBulletFollowedByContent = rawLines.indices.any { idx ->
            ORPHAN_BULLET_LINE_REGEX.matches(rawLines[idx]) &&
                rawLines.drop(idx + 1).any { it.isNotBlank() && !ORPHAN_BULLET_LINE_REGEX.matches(it) }
        }
        if (hasOrphanBulletFollowedByContent) {
            return true
        }

        // Fallback secundário: bloco com linha POS isolada + >= 2 linhas com bullet e linhas vazias extras
        val hasExcessiveBlankLines = normalized.contains("\n\n\n")
        val hasStandalonePos = rawLines.any { isPartOfSpeechHeading(it.trim()) }
        val bulletLineCount = rawLines.count { LEADING_BULLET_REGEX.containsMatchIn(it) }
        return hasExcessiveBlankLines && hasStandalonePos && bulletLineCount >= 2
    }

    /**
     * Aplica o formatador apenas se o verbete for identificado como FreeDict; retorna `null` para
     * todos os demais dicionários (WordNet, Wiktionary, reader.dict, BGL, LD2, TSV).
     */
    fun formatIfFreeDict(
        entry: DictionarySearchResult,
        dictionary: DictionaryEntity? = null,
        sourceName: String? = null
    ): FreeDictFormattedEntry? {
        if (!isFreeDictEntry(entry = entry, dictionary = dictionary, sourceName = sourceName)) {
            return null
        }
        val rawBody = entry.definitionHtml?.takeIf { it.isNotBlank() } ?: entry.definition
        return formatRawText(
            rawText = rawBody,
            headword = entry.headword,
            existingHeaderPhonetic = entry.phonetic,
            existingHeaderPartOfSpeech = entry.partOfSpeech
        )
    }

    /**
     * Formata e compacta o conteúdo bruto (texto puro ou HTML) de um verbete FreeDict.
     */
    fun formatRawText(
        rawText: String,
        headword: String? = null,
        existingHeaderPhonetic: String? = null,
        existingHeaderPartOfSpeech: String? = null
    ): FreeDictFormattedEntry {
        val decoded = normalizeHtmlToLinesSource(rawText)
        val rawLines = decoded.split('\n')

        val cleanedUnits = ArrayList<ParsedUnit>()
        var pendingBullet = false
        var pendingSenseNumber: String? = null

        for (rawLine in rawLines) {
            val trimmed = collapseInternalSpaces(rawLine.trim())
            if (trimmed.isEmpty()) continue

            if (ORPHAN_BULLET_LINE_REGEX.matches(trimmed)) {
                pendingBullet = true
                continue
            }

            val orphanSense = ORPHAN_SENSE_NUMBER_REGEX.matchEntire(trimmed)
            if (orphanSense != null) {
                pendingSenseNumber = orphanSense.groupValues[1]
                pendingBullet = false
                continue
            }

            val hadLeadingBullet = LEADING_BULLET_REGEX.containsMatchIn(trimmed)
            val withoutBullet = if (hadLeadingBullet) {
                trimmed.replaceFirst(LEADING_BULLET_REGEX, "").trim()
            } else {
                trimmed
            }
            if (withoutBullet.isEmpty() || ORPHAN_BULLET_LINE_REGEX.matches(withoutBullet)) {
                pendingBullet = true
                continue
            }

            // Verifica se havia número de sentido após um bullet (ex.: "• 1." ou "• 1. arreglo")
            val orphanSenseAfterBullet = ORPHAN_SENSE_NUMBER_REGEX.matchEntire(withoutBullet)
            if (orphanSenseAfterBullet != null) {
                pendingSenseNumber = orphanSenseAfterBullet.groupValues[1]
                pendingBullet = false
                continue
            }

            val inlineSense = INLINE_SENSE_NUMBER_REGEX.matchEntire(withoutBullet)
            val senseNumber: String?
            val bodyText: String
            if (inlineSense != null) {
                senseNumber = inlineSense.groupValues[1]
                bodyText = inlineSense.groupValues[2].trim()
                pendingSenseNumber = null
            } else {
                senseNumber = pendingSenseNumber
                bodyText = withoutBullet
                pendingSenseNumber = null
            }

            val isBulletItem = hadLeadingBullet || pendingBullet
            pendingBullet = false

            if (bodyText.isNotEmpty()) {
                cleanedUnits.add(
                    ParsedUnit(
                        text = bodyText,
                        isBulletItem = isBulletItem,
                        senseNumber = senseNumber
                    )
                )
            }
        }

        if (cleanedUnits.isEmpty()) {
            val fallback = collapseInternalSpaces(decoded.trim())
            return FreeDictFormattedEntry(
                inlinePhonetic = null,
                sections = if (fallback.isNotEmpty()) {
                    listOf(FreeDictSection(partOfSpeech = null, lines = listOf(FreeDictLine(text = fallback))))
                } else {
                    emptyList()
                },
                plainCompactText = fallback
            )
        }

        // Remove eventual repetição literal do headword na primeira linha (comum em StarDict FreeDict)
        var cursor = 0
        if (headword != null &&
            cleanedUnits.size > 1 &&
            cleanedUnits[0].senseNumber == null &&
            cleanedUnits[0].text.equals(headword.trim(), ignoreCase = true)
        ) {
            cursor = 1
        }

        // Extrai transcrição fonética IPA do topo para evitar bloco vazio entre IPA e significado
        var inlinePhonetic: String? = null
        if (cursor < cleanedUnits.size &&
            cleanedUnits[cursor].senseNumber == null &&
            IPA_LINE_REGEX.matches(cleanedUnits[cursor].text)
        ) {
            val extractedIpa = cleanedUnits[cursor].text.trim()
            val normalizedExisting = existingHeaderPhonetic?.trim()
            if (normalizedExisting.isNullOrEmpty() || !normalizedExisting.equals(extractedIpa, ignoreCase = true)) {
                inlinePhonetic = extractedIpa
            }
            cursor++
        }

        val sections = mutableListOf<FreeDictSection>()
        var currentPos: String? = null
        val currentLines = mutableListOf<FreeDictLine>()
        val pendingShortTerms = mutableListOf<String>()
        var pendingShortSense: String? = null

        fun flushShortTerms() {
            if (pendingShortTerms.isEmpty()) return
            val deduped = LinkedHashMap<String, String>()
            for (term in pendingShortTerms) {
                val cleaned = term.trim().trimEnd(',', ';')
                if (cleaned.isNotEmpty()) {
                    deduped.putIfAbsent(cleaned.lowercase(Locale.ROOT), cleaned)
                }
            }
            if (deduped.isNotEmpty()) {
                currentLines.add(
                    FreeDictLine(
                        senseNumber = pendingShortSense,
                        text = deduped.values.joinToString(", "),
                        isExample = false
                    )
                )
            }
            pendingShortTerms.clear()
            pendingShortSense = null
        }

        fun flushSection() {
            flushShortTerms()
            if (currentLines.isNotEmpty()) {
                val effectivePos = currentPos?.takeUnless { pos ->
                    sections.isEmpty() &&
                        !existingHeaderPartOfSpeech.isNullOrBlank() &&
                        existingHeaderPartOfSpeech.equals(pos, ignoreCase = true)
                }
                sections.add(
                    FreeDictSection(
                        partOfSpeech = effectivePos,
                        lines = currentLines.toList()
                    )
                )
                currentLines.clear()
            }
            currentPos = null
        }

        for (i in cursor until cleanedUnits.size) {
            val unit = cleanedUnits[i]

            if (unit.senseNumber == null && isPartOfSpeechHeading(unit.text)) {
                if (currentLines.isNotEmpty() || pendingShortTerms.isNotEmpty()) {
                    flushSection()
                }
                currentPos = normalizePosHeading(unit.text)
                continue
            }

            if (unit.senseNumber != null) {
                flushShortTerms()
                if (isShortTranslation(unit.text)) {
                    pendingShortSense = unit.senseNumber
                    pendingShortTerms.add(unit.text)
                } else {
                    currentLines.add(
                        FreeDictLine(
                            senseNumber = unit.senseNumber,
                            text = unit.text,
                            isExample = isExampleSentence(unit.text)
                        )
                    )
                }
                continue
            }

            if (isExampleSentence(unit.text)) {
                flushShortTerms()
                currentLines.add(
                    FreeDictLine(
                        senseNumber = null,
                        text = unit.text,
                        isExample = true
                    )
                )
                continue
            }

            if (isShortTranslation(unit.text)) {
                pendingShortTerms.add(unit.text)
            } else {
                flushShortTerms()
                currentLines.add(
                    FreeDictLine(
                        senseNumber = null,
                        text = unit.text,
                        isExample = false
                    )
                )
            }
        }
        flushSection()

        val plainCompactText = buildString {
            if (!inlinePhonetic.isNullOrBlank()) {
                append(inlinePhonetic)
            }
            sections.forEach { section ->
                if (isNotEmpty()) append('\n')
                if (!section.partOfSpeech.isNullOrBlank()) {
                    append(section.partOfSpeech)
                }
                section.lines.forEach { line ->
                    if (isNotEmpty()) append('\n')
                    if (!line.senseNumber.isNullOrBlank()) {
                        append(line.senseNumber).append(". ")
                    }
                    append(line.text)
                }
            }
        }.trim()

        return FreeDictFormattedEntry(
            inlinePhonetic = inlinePhonetic,
            sections = sections,
            plainCompactText = plainCompactText
        )
    }

    internal fun isPartOfSpeechHeading(candidate: String): Boolean {
        val cleaned = candidate
            .trim()
            .removePrefix("<")
            .removeSuffix(">")
            .removePrefix("(")
            .removeSuffix(")")
            .trimEnd(':', ';')
            .trim()
            .lowercase(Locale.ROOT)
        if (cleaned.isEmpty() || cleaned.length > 36) return false
        if (cleaned in KNOWN_POS_TOKENS) return true

        // Aceita padrões compostos como "noun, masculine" ou "verb (transitive)"
        val parts = cleaned.split(',', '/', '(', ')', ' ')
            .map { it.trim() }
            .filter { it.isNotEmpty() }
        if (parts.size in 2..3 && parts[0] in KNOWN_POS_TOKENS) {
            return parts.drop(1).all { it in KNOWN_POS_TOKENS || it in POS_QUALIFIER_WORDS }
        }
        return false
    }

    private fun normalizePosHeading(raw: String): String = raw
        .trim()
        .removePrefix("<")
        .removeSuffix(">")
        .trimEnd(':', ';')
        .trim()

    private fun isExampleSentence(text: String): Boolean {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) return false
        if ((trimmed.startsWith('"') && trimmed.endsWith('"')) ||
            (trimmed.startsWith('“') && trimmed.endsWith('”')) ||
            (trimmed.startsWith('«') && trimmed.endsWith('»'))
        ) {
            return true
        }
        return EXAMPLE_PREFIX_REGEX.containsMatchIn(trimmed)
    }

    private fun isShortTranslation(text: String): Boolean {
        val trimmed = text.trim()
        if (trimmed.isEmpty() || trimmed.length > MAX_SHORT_TRANSLATION_CHARS) return false
        if (trimmed.endsWith('.') || trimmed.endsWith('!') || trimmed.endsWith('?')) return false
        if (trimmed.contains('\n')) return false
        val wordCount = trimmed.split(' ').count { it.isNotBlank() }
        return wordCount in 1..MAX_SHORT_TRANSLATION_WORDS
    }

    private fun normalizeHtmlToLinesSource(raw: String): String {
        val unix = raw
            .replace("\r\n", "\n")
            .replace('\r', '\n')
            .replace('\u00A0', ' ')

        val stripped = if (unix.contains('<') && unix.contains('>')) {
            unix
                .replace(HTML_SCRIPT_STYLE_REGEX, "")
                .replace(HTML_LI_OPEN_REGEX, "\n• ")
                .replace(HTML_BLOCK_BREAK_REGEX, "\n")
                .replace(HTML_ANY_TAG_REGEX, "")
        } else {
            unix
        }

        return decodeHtmlEntities(stripped)
    }

    private fun decodeHtmlEntities(text: String): String {
        if (!text.contains('&')) return text
        val decodedNamed = text
            .replace("&nbsp;", " ", ignoreCase = true)
            .replace("&amp;", "&", ignoreCase = true)
            .replace("&lt;", "<", ignoreCase = true)
            .replace("&gt;", ">", ignoreCase = true)
            .replace("&quot;", "\"", ignoreCase = true)
            .replace("&apos;", "'", ignoreCase = true)
            .replace("&#39;", "'")
            .replace("&mdash;", "—", ignoreCase = true)
            .replace("&ndash;", "–", ignoreCase = true)
            .replace("&hellip;", "…", ignoreCase = true)

        return NUMERIC_ENTITY_REGEX.replace(decodedNamed) { match ->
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

    private fun collapseInternalSpaces(text: String): String =
        MULTI_SPACE_REGEX.replace(text, " ")

    private data class ParsedUnit(
        val text: String,
        val isBulletItem: Boolean,
        val senseNumber: String?
    )
}

/**
 * Renderização compacta em Material 3 exclusiva para verbetes **FreeDict**, eliminando linhas em
 * branco extras e destacando a classe gramatical de forma discreta junto às traduções agrupadas.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun FreeDictFormattedContent(
    formatted: FreeDictFormattedEntry,
    modifier: Modifier = Modifier
) {
    Column(
        verticalArrangement = Arrangement.spacedBy(5.dp),
        modifier = modifier.fillMaxWidth()
    ) {
        formatted.inlinePhonetic?.takeIf { it.isNotBlank() }?.let { ipa ->
            Text(
                text = ipa,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        formatted.sections.forEach { section ->
            Column(
                verticalArrangement = Arrangement.spacedBy(3.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                val singleUnnumberedLine = section.lines.size == 1 &&
                    section.lines[0].senseNumber == null &&
                    !section.lines[0].isExample &&
                    !section.partOfSpeech.isNullOrBlank()

                if (singleUnnumberedLine) {
                    // Classe gramatical compacta em linha com as traduções agrupadas
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        FreeDictPosBadge(partOfSpeech = section.partOfSpeech!!)
                        Text(
                            text = section.lines[0].text,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.align(Alignment.CenterVertically)
                        )
                    }
                } else {
                    section.partOfSpeech?.takeIf { it.isNotBlank() }?.let { pos ->
                        FreeDictPosBadge(partOfSpeech = pos)
                    }
                    section.lines.forEach { line ->
                        if (line.isExample) {
                            Text(
                                text = line.text,
                                style = MaterialTheme.typography.bodySmall,
                                fontStyle = FontStyle.Italic,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        } else if (!line.senseNumber.isNullOrBlank()) {
                            val primaryColor = MaterialTheme.colorScheme.primary
                            val annotated = remember(line.senseNumber, line.text, primaryColor) {
                                buildAnnotatedString {
                                    withStyle(
                                        SpanStyle(
                                            color = primaryColor,
                                            fontWeight = FontWeight.SemiBold
                                        )
                                    ) {
                                        append(line.senseNumber)
                                        append(". ")
                                    }
                                    append(line.text)
                                }
                            }
                            Text(
                                text = annotated,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        } else {
                            Row(modifier = Modifier.fillMaxWidth()) {
                                Text(
                                    text = line.text,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun FreeDictPosBadge(partOfSpeech: String) {
    Surface(
        shape = RoundedCornerShape(6.dp),
        color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.72f)
    ) {
        Text(
            text = partOfSpeech,
            style = MaterialTheme.typography.labelSmall,
            fontStyle = FontStyle.Italic,
            color = MaterialTheme.colorScheme.onSecondaryContainer,
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.dp)
        )
    }
}
