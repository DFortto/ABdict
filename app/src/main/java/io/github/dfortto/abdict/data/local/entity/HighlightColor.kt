// Copyright (c) 2026 DFortto. Licensed under GNU GPLv3.
package io.github.dfortto.abdict.data.local.entity

import kotlin.random.Random

/**
 * Cores de destaque estilo marca-texto disponíveis para organizar palavras salvas na aba Saved Words.
 */
enum class HighlightColor {
    NONE,
    YELLOW,
    GREEN,
    BLUE,
    PINK;

    companion object {
        val ACTIVE_COLORS: List<HighlightColor> = listOf(YELLOW, GREEN, BLUE, PINK)

        fun fromStorage(rawValue: String?): HighlightColor {
            val normalized = rawValue?.trim() ?: return NONE
            return entries.firstOrNull { it.name.equals(normalized, ignoreCase = true) } ?: NONE
        }

        /**
         * Sorteia aleatoriamente uma das 4 cores ativas (nunca [NONE]), excluindo
         * [lastUsedColor] quando informado para evitar duas palavras seguidas com a mesma cor.
         */
        fun pickRandomHighlightColor(
            lastUsedColor: HighlightColor? = null,
            random: Random = Random.Default
        ): HighlightColor {
            val candidates = if (lastUsedColor != null && lastUsedColor != NONE) {
                ACTIVE_COLORS.filter { it != lastUsedColor }
            } else {
                ACTIVE_COLORS
            }
            return candidates[random.nextInt(candidates.size)]
        }
    }
}
