// Copyright (c) 2026 DFortto. Licensed under GNU GPLv3.
package io.github.dfortto.abdict.ui.theme

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp

private val DarkColorScheme = darkColorScheme(
    primary = LexiconPrimaryDark,
    onPrimary = LexiconOnPrimaryDark,
    primaryContainer = LexiconPrimaryContainerDark,
    onPrimaryContainer = LexiconOnPrimaryContainerDark,
    secondary = LexiconSecondaryDark,
    onSecondary = LexiconOnSecondaryDark,
    secondaryContainer = LexiconSecondaryContainerDark,
    onSecondaryContainer = LexiconOnSecondaryContainerDark,
    tertiary = LexiconTertiaryDark,
    onTertiary = LexiconOnTertiaryDark,
    tertiaryContainer = LexiconTertiaryContainerDark,
    onTertiaryContainer = LexiconOnTertiaryContainerDark
)

private val LightColorScheme = lightColorScheme(
    primary = LexiconPrimaryLight,
    onPrimary = LexiconOnPrimaryLight,
    primaryContainer = LexiconPrimaryContainerLight,
    onPrimaryContainer = LexiconOnPrimaryContainerLight,
    secondary = LexiconSecondaryLight,
    onSecondary = LexiconOnSecondaryLight,
    secondaryContainer = LexiconSecondaryContainerLight,
    onSecondaryContainer = LexiconOnSecondaryContainerLight,
    tertiary = LexiconTertiaryLight,
    onTertiary = LexiconOnTertiaryLight,
    tertiaryContainer = LexiconTertiaryContainerLight,
    onTertiaryContainer = LexiconOnTertiaryContainerLight
)

// Paleta vibrante de fallback no estilo Material You Expressive para API < 31
private val ExpressiveFallbackLightScheme = LightColorScheme.copy(
    primary = Color(0xFF1D4ED8),
    primaryContainer = Color(0xFFDBEAFE),
    onPrimaryContainer = Color(0xFF1E3A8A),
    tertiary = Color(0xFF7E22CE),
    tertiaryContainer = Color(0xFFF3E8FF),
    onTertiaryContainer = Color(0xFF4C1D95)
)

val DictExpressiveShapes = Shapes(
    extraSmall = RoundedCornerShape(10.dp),
    small = RoundedCornerShape(14.dp),
    medium = RoundedCornerShape(20.dp),
    large = RoundedCornerShape(28.dp),
    extraLarge = RoundedCornerShape(36.dp)
)

/**
 * Tema Material 3 padrão do aplicativo com suporte a Dynamic Color (Material You) no Android 12+ (API 31+).
 */
@Composable
fun DictAppTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    dynamicColor: Boolean = true,
    content: @Composable () -> Unit
) {
    val colorScheme = when {
        dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
            val context = LocalContext.current
            if (darkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        }
        darkTheme -> DarkColorScheme
        else -> LightColorScheme
    }

    MaterialTheme(
        colorScheme = colorScheme,
        typography = DictTypography,
        shapes = DictExpressiveShapes,
        content = content
    )
}

/**
 * Tema Material You Expressive usado pelo card flutuante (`PopupTranslateActivity`), combinando
 * Dynamic Color do papel de parede, cantos expressivos (`DictExpressiveShapes` de 36.dp) e tipografia serifada.
 */
@Composable
fun DictExpressiveTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    dynamicColor: Boolean = true,
    content: @Composable () -> Unit
) {
    val colorScheme = when {
        dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
            val context = LocalContext.current
            if (darkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        }
        darkTheme -> DarkColorScheme
        else -> ExpressiveFallbackLightScheme
    }

    MaterialTheme(
        colorScheme = colorScheme,
        shapes = DictExpressiveShapes,
        typography = DictTypography,
        content = content
    )
}
