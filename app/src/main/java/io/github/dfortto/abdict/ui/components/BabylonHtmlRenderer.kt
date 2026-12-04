// Copyright (c) 2026 DFortto. Licensed under GNU GPLv3.
package io.github.dfortto.abdict.ui.components

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.BaselineShift
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.em
import java.net.URLDecoder
import java.nio.charset.StandardCharsets

/**
 * Renderizador de HTML para verbetes Babylon (`.bgl`) e StarDict em Jetpack Compose:
 * - Ignora atributos legados de cores fixas (`<font color="...">`, `style="color: ...; background: ..."`),
 *   aplicando exclusivamente as cores dinâmicas do tema **Material You**.
 * - Preserva formatação semântica (`<b>`, `<strong>`, `<i>`, `<em>`, `<u>`, `<s>`, `<sup>`, `<sub>`,
 *   `<br>`, `<p>`, `<li>`).
 * - Intercepta links `bword://` (e `entry://`) convertendo-os em [LinkAnnotation.Clickable] para
 *   disparar a busca da palavra clicada diretamente dentro do próprio pop-up.
 */
@Composable
fun BabylonHtmlText(
    html: String,
    onBwordClick: (String) -> Unit,
    modifier: Modifier = Modifier,
    style: TextStyle = MaterialTheme.typography.bodyLarge,
    textColor: Color = MaterialTheme.colorScheme.onSurface,
    linkColor: Color = MaterialTheme.colorScheme.primary
) {
    val annotated = remember(html, linkColor, onBwordClick) {
        BabylonHtmlParser.parseToAnnotatedString(
            html = html,
            linkColor = linkColor,
            onBwordClick = onBwordClick
        )
    }

    Text(
        text = annotated,
        style = style,
        color = textColor,
        modifier = modifier
    )
}

object BabylonHtmlParser {

    private sealed interface ActiveTag {
        data object Bold : ActiveTag
        data object Italic : ActiveTag
        data object Underline : ActiveTag
        data object Strikethrough : ActiveTag
        data object Superscript : ActiveTag
        data object Subscript : ActiveTag
        data class BwordLink(val targetWord: String) : ActiveTag
    }

    private data class OpenSpan(
        val tagName: String,
        val activeTag: ActiveTag?,
        val startIndex: Int
    )

    private val HREF_ATTR_REGEX = Regex(
        """href\s*=\s*(?:"([^"]*)"|'([^']*)'|([^\s>]+))""",
        RegexOption.IGNORE_CASE
    )
    private val NUMERIC_ENTITY_REGEX = Regex("&#(x?[0-9a-fA-F]+);")

    /**
     * Converte HTML de um verbete `.bgl` em [AnnotatedString] ignorando cores legadas
     * (`<font color>`, `style="color:..."`) e conectando links `bword://` a [onBwordClick].
     */
    fun parseToAnnotatedString(
        html: String,
        linkColor: Color,
        onBwordClick: (String) -> Unit
    ): AnnotatedString = buildAnnotatedString {
        val normalized = html
            .replace("\r\n", "\n")
            .replace('\r', '\n')

        val openStack = ArrayDeque<OpenSpan>()
        val out = StringBuilder(normalized.length)

        fun appendNewlineIfNeeded(maxConsecutive: Int = 2) {
            if (out.isEmpty()) return
            var trailingNewlines = 0
            var idx = out.length - 1
            while (idx >= 0 && out[idx] == '\n') {
                trailingNewlines++
                idx--
            }
            if (trailingNewlines < maxConsecutive) {
                out.append('\n')
            }
        }

        val completedSpans = mutableListOf<Triple<Int, Int, ActiveTag>>()
        var i = 0
        val len = normalized.length

        while (i < len) {
            val ch = normalized[i]
            if (ch == '<') {
                val closeBracket = normalized.indexOf('>', startIndex = i + 1)
                if (closeBracket == -1) {
                    out.append(ch)
                    i++
                    continue
                }

                val rawTagContent = normalized.substring(i + 1, closeBracket).trim()
                i = closeBracket + 1

                if (rawTagContent.isEmpty() || rawTagContent.startsWith("!") || rawTagContent.startsWith("?")) {
                    continue
                }

                val isClosing = rawTagContent.startsWith("/")
                val selfClosing = rawTagContent.endsWith("/")
                val cleanedTag = rawTagContent
                    .removePrefix("/")
                    .removeSuffix("/")
                    .trim()

                val tagName = cleanedTag
                    .takeWhile { !it.isWhitespace() }
                    .lowercase()

                if (tagName.isEmpty()) continue

                // Ignora completamente blocos <script> e <style>
                if (!isClosing && (tagName == "script" || tagName == "style")) {
                    val endTag = "</$tagName"
                    val endIdx = normalized.indexOf(endTag, startIndex = i, ignoreCase = true)
                    if (endIdx != -1) {
                        val endClose = normalized.indexOf('>', startIndex = endIdx)
                        i = if (endClose != -1) endClose + 1 else len
                    } else {
                        i = len
                    }
                    continue
                }

                if (isClosing) {
                    if (tagName == "p" || tagName == "div" || tagName == "blockquote" || tagName == "tr") {
                        appendNewlineIfNeeded(maxConsecutive = 2)
                    }
                    val matchIndex = openStack.indexOfLast { it.tagName == tagName }
                    if (matchIndex != -1) {
                        while (openStack.size > matchIndex) {
                            val popped = openStack.removeLast()
                            val active = popped.activeTag
                            if (active != null && out.length > popped.startIndex) {
                                completedSpans.add(Triple(popped.startIndex, out.length, active))
                            }
                        }
                    }
                } else {
                    when (tagName) {
                        "br" -> appendNewlineIfNeeded(maxConsecutive = 2)
                        "p", "div", "blockquote", "tr" -> appendNewlineIfNeeded(maxConsecutive = 2)
                        "li" -> {
                            appendNewlineIfNeeded(maxConsecutive = 1)
                            out.append("• ")
                        }
                        "b", "strong" -> if (!selfClosing) {
                            openStack.addLast(OpenSpan(tagName, ActiveTag.Bold, out.length))
                        }
                        "i", "em", "cite" -> if (!selfClosing) {
                            openStack.addLast(OpenSpan(tagName, ActiveTag.Italic, out.length))
                        }
                        "u" -> if (!selfClosing) {
                            openStack.addLast(OpenSpan(tagName, ActiveTag.Underline, out.length))
                        }
                        "s", "strike", "del" -> if (!selfClosing) {
                            openStack.addLast(OpenSpan(tagName, ActiveTag.Strikethrough, out.length))
                        }
                        "sup" -> if (!selfClosing) {
                            openStack.addLast(OpenSpan(tagName, ActiveTag.Superscript, out.length))
                        }
                        "sub" -> if (!selfClosing) {
                            openStack.addLast(OpenSpan(tagName, ActiveTag.Subscript, out.length))
                        }
                        "a" -> if (!selfClosing) {
                            val bwordTarget = extractBwordTarget(cleanedTag)
                            val active = bwordTarget?.let { ActiveTag.BwordLink(it) }
                            openStack.addLast(OpenSpan(tagName, active, out.length))
                        }
                        // Tags como <font color="..."> e <span style="color:..."> são intencionalmente
                        // ignoradas quanto às cores fixas antigas para respeitar o tema Material You.
                        else -> if (!selfClosing) {
                            openStack.addLast(OpenSpan(tagName, null, out.length))
                        }
                    }
                }
            } else if (ch == '&') {
                val semi = normalized.indexOf(';', startIndex = i + 1)
                if (semi != -1 && semi - i <= 12) {
                    val entity = normalized.substring(i, semi + 1)
                    out.append(decodeSingleHtmlEntity(entity))
                    i = semi + 1
                } else {
                    out.append(ch)
                    i++
                }
            } else {
                out.append(ch)
                i++
            }
        }

        // Fecha tags que tenham ficado abertas em HTML malformado de dicionários antigos
        while (openStack.isNotEmpty()) {
            val popped = openStack.removeLast()
            val active = popped.activeTag
            if (active != null && out.length > popped.startIndex) {
                completedSpans.add(Triple(popped.startIndex, out.length, active))
            }
        }

        // Trim preservando deslocamento de índices dos spans
        val rawFullText = out.toString()
        val leadingTrim = rawFullText.indexOfFirst { !it.isWhitespace() }.let { if (it == -1) rawFullText.length else it }
        val trailingTrim = rawFullText.indexOfLast { !it.isWhitespace() }.let { if (it == -1) -1 else it + 1 }

        if (leadingTrim >= trailingTrim) {
            return@buildAnnotatedString
        }

        val finalText = rawFullText.substring(leadingTrim, trailingTrim)
        append(finalText)

        for ((rawStart, rawEnd, active) in completedSpans) {
            val start = (rawStart - leadingTrim).coerceIn(0, finalText.length)
            val end = (rawEnd - leadingTrim).coerceIn(0, finalText.length)
            if (start >= end) continue

            when (active) {
                ActiveTag.Bold -> addStyle(SpanStyle(fontWeight = FontWeight.Bold), start, end)
                ActiveTag.Italic -> addStyle(SpanStyle(fontStyle = FontStyle.Italic), start, end)
                ActiveTag.Underline -> addStyle(SpanStyle(textDecoration = TextDecoration.Underline), start, end)
                ActiveTag.Strikethrough -> addStyle(SpanStyle(textDecoration = TextDecoration.LineThrough), start, end)
                ActiveTag.Superscript -> addStyle(
                    SpanStyle(baselineShift = BaselineShift.Superscript, fontSize = 0.78.em),
                    start,
                    end
                )
                ActiveTag.Subscript -> addStyle(
                    SpanStyle(baselineShift = BaselineShift.Subscript, fontSize = 0.78.em),
                    start,
                    end
                )
                is ActiveTag.BwordLink -> {
                    addLink(
                        clickable = LinkAnnotation.Clickable(
                            tag = BWORD_ANNOTATION_TAG,
                            styles = TextLinkStyles(
                                style = SpanStyle(
                                    color = linkColor,
                                    fontWeight = FontWeight.SemiBold,
                                    textDecoration = TextDecoration.Underline
                                )
                            ),
                            linkInteractionListener = {
                                onBwordClick(active.targetWord)
                            }
                        ),
                        start = start,
                        end = end
                    )
                }
            }
        }
    }

    /**
     * Extrai o termo alvo de links `bword://termo`, `bword:termo` ou `entry://termo`.
     */
    internal fun extractBwordTarget(anchorTagContent: String): String? {
        val match = HREF_ATTR_REGEX.find(anchorTagContent) ?: return null
        val href = (match.groupValues[1].ifEmpty { match.groupValues[2] }.ifEmpty { match.groupValues[3] }).trim()
        val rawTarget = when {
            href.startsWith("bword://", ignoreCase = true) -> href.substring("bword://".length)
            href.startsWith("bword:", ignoreCase = true) -> href.substring("bword:".length)
            href.startsWith("entry://", ignoreCase = true) -> href.substring("entry://".length)
            else -> return null
        }

        val withoutAnchor = rawTarget.substringBefore('#').trim('/')
        val decoded = runCatching {
            URLDecoder.decode(withoutAnchor, StandardCharsets.UTF_8.name())
        }.getOrDefault(withoutAnchor).trim()

        return decoded.takeIf { it.isNotEmpty() }
    }

    private fun decodeSingleHtmlEntity(entity: String): String {
        return when (entity.lowercase()) {
            "&nbsp;" -> " "
            "&amp;" -> "&"
            "&lt;" -> "<"
            "&gt;" -> ">"
            "&quot;" -> "\""
            "&apos;", "&#39;" -> "'"
            "&mdash;" -> "—"
            "&ndash;" -> "–"
            "&hellip;" -> "…"
            "&aacute;" -> if (entity[1].isUpperCase()) "Á" else "á"
            "&agrave;" -> if (entity[1].isUpperCase()) "À" else "à"
            "&acirc;" -> if (entity[1].isUpperCase()) "Â" else "â"
            "&atilde;" -> if (entity[1].isUpperCase()) "Ã" else "ã"
            "&eacute;" -> if (entity[1].isUpperCase()) "É" else "é"
            "&ecirc;" -> if (entity[1].isUpperCase()) "Ê" else "ê"
            "&iacute;" -> if (entity[1].isUpperCase()) "Í" else "í"
            "&oacute;" -> if (entity[1].isUpperCase()) "Ó" else "ó"
            "&ocirc;" -> if (entity[1].isUpperCase()) "Ô" else "ô"
            "&otilde;" -> if (entity[1].isUpperCase()) "Õ" else "õ"
            "&uacute;" -> if (entity[1].isUpperCase()) "Ú" else "ú"
            "&ccedil;" -> if (entity[1].isUpperCase()) "Ç" else "ç"
            else -> {
                val m = NUMERIC_ENTITY_REGEX.matchEntire(entity) ?: return entity
                val raw = m.groupValues[1]
                val codePoint = if (raw.startsWith("x", ignoreCase = true)) {
                    raw.substring(1).toIntOrNull(16)
                } else {
                    raw.toIntOrNull(10)
                }
                if (codePoint != null && Character.isValidCodePoint(codePoint)) {
                    String(Character.toChars(codePoint))
                } else {
                    entity
                }
            }
        }
    }

    const val BWORD_ANNOTATION_TAG = "bword_link"
}
