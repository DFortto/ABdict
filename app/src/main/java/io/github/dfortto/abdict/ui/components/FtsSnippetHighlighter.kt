// Copyright (c) 2026 DFortto. Licensed under GNU GPLv3.
package io.github.dfortto.abdict.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle

/**
 * Converte marcadores `[termo]` gerados por `snippet(dictionary_entries_fts, ...)`
 * em [AnnotatedString] com destaque visual Material You.
 */
@Composable
fun rememberHighlightedFtsSnippet(
    snippet: String,
    highlightBackground: Color,
    highlightForeground: Color
): AnnotatedString = remember(snippet, highlightBackground, highlightForeground) {
    buildAnnotatedString {
        var i = 0
        while (i < snippet.length) {
            val start = snippet.indexOf('[', startIndex = i)
            if (start == -1) {
                append(snippet.substring(i))
                break
            }
            val end = snippet.indexOf(']', startIndex = start + 1)
            if (end == -1) {
                append(snippet.substring(i))
                break
            }
            if (start > i) {
                append(snippet.substring(i, start))
            }
            withStyle(
                SpanStyle(
                    fontWeight = FontWeight.Bold,
                    background = highlightBackground,
                    color = highlightForeground
                )
            ) {
                append(snippet.substring(start + 1, end))
            }
            i = end + 1
        }
    }
}
