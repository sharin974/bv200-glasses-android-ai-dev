package com.bvlab.app.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

/** Couleurs tirées du logo : bleu nuit, turquoise ; rouge réservé à l'enregistrement. */
object Bv {
    val Night = Color(0xFF0B1830)      // barre de navigation, fonds profonds
    val Bg = Color(0xFF0F1F3D)         // fond d'écran
    val Surface = Color(0xFF172A4D)    // cartes
    val Surface2 = Color(0xFF1E3560)   // séparateurs, boutons secondaires
    val Track = Color(0xFF24406E)      // jauges vides
    val Off = Color(0xFF3D5A8C)        // interrupteurs éteints, contours
    val Teal = Color(0xFF2CCFBF)
    val TealSoft = Color(0x242CCFBF)   // fond des pastilles turquoise
    val Text = Color(0xFFEAF2F8)
    val Muted = Color(0xFF9FB3C8)
    val Red = Color(0xFFE5333F)
    val RedText = Color(0xFFFF6B74)
    val RedSoft = Color(0x29E5333F)
    val Amber = Color(0xFFF2B84B)
    val AmberSoft = Color(0x1FF2B84B)
}

private val scheme = darkColorScheme(
    primary = Bv.Teal, onPrimary = Bv.Bg,
    primaryContainer = Bv.TealSoft, onPrimaryContainer = Bv.Teal,
    secondaryContainer = Bv.TealSoft, onSecondaryContainer = Bv.Teal,
    background = Bv.Bg, onBackground = Bv.Text,
    surface = Bv.Bg, onSurface = Bv.Text,
    surfaceVariant = Bv.Surface, onSurfaceVariant = Bv.Muted,
    surfaceContainer = Bv.Night, surfaceContainerHigh = Bv.Surface, surfaceContainerHighest = Bv.Surface2,
    surfaceContainerLow = Bv.Surface,
    outline = Bv.Off, outlineVariant = Bv.Surface2,
    error = Bv.Red, onError = Bv.Text,
)

private val type = Typography(
    headlineSmall = TextStyle(fontSize = 24.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.2).sp),
    titleLarge = TextStyle(fontSize = 20.sp, fontWeight = FontWeight.Bold),
    titleMedium = TextStyle(fontSize = 16.sp, fontWeight = FontWeight.SemiBold),
    bodyLarge = TextStyle(fontSize = 15.sp, lineHeight = 21.sp),
    bodyMedium = TextStyle(fontSize = 14.sp, lineHeight = 20.sp),
    bodySmall = TextStyle(fontSize = 13.sp, lineHeight = 18.sp),
    labelLarge = TextStyle(fontSize = 15.sp, fontWeight = FontWeight.SemiBold),
    labelMedium = TextStyle(fontSize = 12.sp, fontWeight = FontWeight.Medium),
    labelSmall = TextStyle(fontSize = 11.sp, fontWeight = FontWeight.Medium),
)

@Composable
fun BvTheme(content: @Composable () -> Unit) = MaterialTheme(colorScheme = scheme, typography = type, content = content)
