package de.marween.spielebacklog.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

val Blue = Color(0xFF5B8CFF)
val Violet = Color(0xFF9B7BFF)
val Gold = Color(0xFFFFD54A)
val Green = Color(0xFF4CD48A)
val Bg = Color(0xFF0D1020)
val Card = Color(0xFF171B30)
val CardHigh = Color(0xFF20263F)
val Muted = Color(0xFFA2A9C8)
val Danger = Color(0xFFFF6B6B)

private val scheme = darkColorScheme(
    primary = Blue,
    onPrimary = Color(0xFF00133D),
    primaryContainer = Color(0xFF26346B),
    onPrimaryContainer = Color(0xFFDCE4FF),
    secondary = Violet,
    onSecondary = Color(0xFF1E0B4D),
    tertiary = Gold,
    background = Bg,
    surface = Bg,
    surfaceVariant = Card,
    surfaceContainer = Card,
    surfaceContainerHigh = CardHigh,
    surfaceContainerHighest = Color(0xFF2A3150),
    surfaceContainerLow = Color(0xFF12152A),
    onBackground = Color(0xFFECEEFA),
    onSurface = Color(0xFFECEEFA),
    onSurfaceVariant = Muted,
    outline = Color(0xFF3A4168),
    error = Danger,
)

@Composable
fun BacklogTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = scheme, content = content)
}
