// Copyright (c) 2026 DFortto. Licensed under GNU GPLv3.
package io.github.dfortto.abdict.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.dfortto.abdict.ui.theme.DictExpressiveTheme

/**
 * Ícone interno dinâmico do **ABdict** desenhado via [Canvas], reproduzindo a fachada da
 * Biblioteca de Alexandria com a letra 'A' integrada e a base em formato de livro deitado com
 * marcador de fita, adaptando todas as cores aos tokens do **Material You Expressive**:
 *
 * - Fundo do badge: `MaterialTheme.colorScheme.primaryContainer`
 * - Frontão, colunas, traço principal do 'A' e capa do livro: `MaterialTheme.colorScheme.primary`
 * - Arquitrave, barra transversal do 'A' e marcador de fita: `MaterialTheme.colorScheme.tertiary`
 * - Folhas internas do livro: `MaterialTheme.colorScheme.surface` com relevo em `outlineVariant`
 */
@Composable
fun ABdictLogoIcon(
    size: Dp,
    cornerRadius: Dp = size * 0.30f,
    modifier: Modifier = Modifier
) {
    val badgeBgColor = MaterialTheme.colorScheme.primaryContainer
    val primaryColor = MaterialTheme.colorScheme.primary
    val tertiaryAccentColor = MaterialTheme.colorScheme.tertiary
    val pagesColor = MaterialTheme.colorScheme.surface
    val pageLinesColor = MaterialTheme.colorScheme.outlineVariant

    Surface(
        shape = RoundedCornerShape(cornerRadius),
        color = badgeBgColor,
        border = BorderStroke(
            width = 0.8.dp,
            color = pageLinesColor.copy(alpha = 0.45f)
        ),
        modifier = modifier.size(size)
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            // Mapeia a janela útil [19..89] (70x70 unidades do grid 108x108) para todo o Canvas
            val viewMin = 19f
            val viewSpan = 70f
            val scale = minOf(this.size.width, this.size.height) / viewSpan
            val offsetX = (this.size.width - viewSpan * scale) / 2f
            val offsetY = (this.size.height - viewSpan * scale) / 2f

            fun sx(x: Float): Float = offsetX + (x - viewMin) * scale
            fun sy(y: Float): Float = offsetY + (y - viewMin) * scale
            fun sw(v: Float): Float = v * scale

            // 1. Frontão triangular arredondado (M54,25 L80,38 L28,38 Z)
            val pedimentPath = Path().apply {
                moveTo(sx(54f), sy(25f))
                lineTo(sx(80f), sy(38f))
                lineTo(sx(28f), sy(38f))
                close()
            }
            drawPath(path = pedimentPath, color = primaryColor)
            drawPath(
                path = pedimentPath,
                color = primaryColor,
                style = Stroke(width = sw(3f), join = StrokeJoin.Round, cap = StrokeCap.Round)
            )

            // 2. Arquitrave (barra horizontal de 30,40.5 até 78,43.5 com rx=1.5)
            drawRoundRect(
                color = tertiaryAccentColor,
                topLeft = Offset(sx(30f), sy(40.5f)),
                size = Size(sw(48f), sw(3f)),
                cornerRadius = CornerRadius(sw(1.5f), sw(1.5f))
            )

            // 3. Colunas laterais externas em formato pill
            // Esquerda: (31, 46) até (36.5, 66)
            drawRoundRect(
                color = primaryColor,
                topLeft = Offset(sx(31f), sy(46f)),
                size = Size(sw(5.5f), sw(20f)),
                cornerRadius = CornerRadius(sw(2.75f), sw(2.75f))
            )
            // Direita: (71.5, 46) até (77, 66)
            drawRoundRect(
                color = primaryColor,
                topLeft = Offset(sx(71.5f), sy(46f)),
                size = Size(sw(5.5f), sw(20f)),
                cornerRadius = CornerRadius(sw(2.75f), sw(2.75f))
            )

            // 4. Letra 'A' geométrica central integrada entre as colunas
            val letterAPath = Path().apply {
                moveTo(sx(43f), sy(66f))
                lineTo(sx(54f), sy(46f))
                lineTo(sx(65f), sy(66f))
            }
            drawPath(
                path = letterAPath,
                color = primaryColor,
                style = Stroke(
                    width = sw(5.2f),
                    cap = StrokeCap.Round,
                    join = StrokeJoin.Round
                )
            )
            // Barra transversal do 'A' em destaque (tertiary)
            drawLine(
                color = tertiaryAccentColor,
                start = Offset(sx(46.6f), sy(59.5f)),
                end = Offset(sx(61.4f), sy(59.5f)),
                strokeWidth = sw(4.4f),
                cap = StrokeCap.Round
            )

            // 5. Base em formato de livro deitado: capa rígida envolvente com lombada curva à esquerda
            val bookCoverPath = Path().apply {
                moveTo(sx(80f), sy(69f))
                lineTo(sx(34f), sy(69f))
                cubicTo(
                    sx(29f), sy(69f),
                    sx(27f), sy(71.5f),
                    sx(27f), sy(74.5f)
                )
                cubicTo(
                    sx(27f), sy(77.5f),
                    sx(29f), sy(80f),
                    sx(34f), sy(80f)
                )
                lineTo(sx(80f), sy(80f))
                close()
            }
            drawPath(path = bookCoverPath, color = primaryColor)
            drawPath(
                path = bookCoverPath,
                color = primaryColor,
                style = Stroke(
                    width = sw(2.2f),
                    cap = StrokeCap.Round,
                    join = StrokeJoin.Round
                )
            )

            // 6. Miolo das folhas internas (x=33..79, y=71..78) em surface
            val pagesPath = Path().apply {
                moveTo(sx(34.5f), sy(71f))
                lineTo(sx(79f), sy(71f))
                lineTo(sx(79f), sy(78f))
                lineTo(sx(34.5f), sy(78f))
                cubicTo(
                    sx(33.4f), sy(78f),
                    sx(33f), sy(76.8f),
                    sx(33f), sy(74.5f)
                )
                cubicTo(
                    sx(33f), sy(72.2f),
                    sx(33.4f), sy(71f),
                    sx(34.5f), sy(71f)
                )
                close()
            }
            drawPath(path = pagesPath, color = pagesColor)

            // 7. Três linhas horizontais finas de relevo das páginas em outlineVariant
            val lineStroke = sw(0.95f)
            for (pageY in floatArrayOf(72.75f, 74.5f, 76.25f)) {
                drawLine(
                    color = pageLinesColor,
                    start = Offset(sx(35f), sy(pageY)),
                    end = Offset(sx(77.5f), sy(pageY)),
                    strokeWidth = lineStroke,
                    cap = StrokeCap.Round
                )
            }

            // 8. Marcador de fita (ribbon bookmark) saindo das páginas à esquerda em tertiary
            val ribbonPath = Path().apply {
                moveTo(sx(35.5f), sy(73.5f))
                lineTo(sx(40.5f), sy(73.5f))
                lineTo(sx(40.5f), sy(83.5f))
                lineTo(sx(38f), sy(81.5f))
                lineTo(sx(35.5f), sy(83.5f))
                close()
            }
            drawPath(path = ribbonPath, color = tertiaryAccentColor)
            drawPath(
                path = ribbonPath,
                color = tertiaryAccentColor,
                style = Stroke(width = sw(0.5f), join = StrokeJoin.Round)
            )
        }
    }
}

@Preview(showBackground = true, name = "ABdictLogoIcon - Light")
@Composable
private fun ABdictLogoIconLightPreview() {
    DictExpressiveTheme(darkTheme = false, dynamicColor = false) {
        ABdictLogoIcon(size = 84.dp)
    }
}

@Preview(showBackground = true, backgroundColor = 0xFF121212, name = "ABdictLogoIcon - Dark")
@Composable
private fun ABdictLogoIconDarkPreview() {
    DictExpressiveTheme(darkTheme = true, dynamicColor = false) {
        ABdictLogoIcon(size = 84.dp)
    }
}
