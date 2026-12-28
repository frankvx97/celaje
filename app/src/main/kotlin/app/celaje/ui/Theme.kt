package app.celaje.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import app.celaje.R

/** Grises neutros para no alterar la percepción del color; el acento es el tono de un atardecer. */
object Ink {
    val back = Color(0xFF0D0D10)
    val panel = Color(0xFF16161A)
    val raised = Color(0xFF222228)
    val line = Color(0xFF34343C)
    val text = Color(0xFFF2F1EF)
    val soft = Color(0xFFA9A8AF)
    val faint = Color(0xFF74737C)
    val accent = Color(0xFFFF8A65)
    val dusk = Brush.linearGradient(listOf(Color(0xFFFFB55E), Color(0xFFFF7A6B), Color(0xFFC05A9C)))
}

@OptIn(ExperimentalTextApi::class)
private fun face(w: Int) = Font(
    R.font.manrope, FontWeight(w), variationSettings = FontVariation.Settings(FontVariation.weight(w)),
)

private val Manrope = FontFamily(face(400), face(500), face(600), face(700))

private fun style(size: Int, weight: Int, line: Int = (size * 1.4f).toInt()) =
    TextStyle(fontFamily = Manrope, fontSize = size.sp, fontWeight = FontWeight(weight), lineHeight = line.sp)

@Composable
fun ContraluzTheme(content: @Composable () -> Unit) = MaterialTheme(
    colorScheme = darkColorScheme(
        primary = Ink.accent, onPrimary = Color(0xFF2A0F06), secondary = Ink.accent,
        background = Ink.back, onBackground = Ink.text, surface = Ink.panel, onSurface = Ink.text,
        surfaceVariant = Ink.raised, onSurfaceVariant = Ink.soft, outline = Ink.line, outlineVariant = Ink.line,
        surfaceContainer = Ink.panel, surfaceContainerLow = Ink.panel, surfaceContainerHigh = Ink.raised,
        surfaceContainerHighest = Ink.raised, primaryContainer = Color(0xFF4A2418), onPrimaryContainer = Ink.text,
        secondaryContainer = Ink.raised, onSecondaryContainer = Ink.text,
    ),
    typography = Typography(
        headlineMedium = style(26, 700, 32),
        titleLarge = style(20, 700),
        titleMedium = style(16, 600),
        titleSmall = style(14, 600),
        bodyLarge = style(16, 400),
        bodyMedium = style(14, 400),
        bodySmall = style(13, 400),
        labelLarge = style(14, 600),
        labelMedium = style(12, 600),
        labelSmall = style(11, 600),
    ),
    content = content,
)
