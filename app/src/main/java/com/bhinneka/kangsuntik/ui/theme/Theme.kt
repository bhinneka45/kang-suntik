package com.bhinneka.kangsuntik.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

// Kang Suntik's own palette: dark slate + teal accent + a warm orange for
// destructive/active states. Deliberately not the green-on-black look of
// the app this replaces.
val KsBackground = Color(0xFF101418)
val KsSurface = Color(0xFF1A2027)
val KsSurfaceVariant = Color(0xFF232A33)
val KsPrimary = Color(0xFF2DD4BF)
val KsOnPrimary = Color(0xFF00201C)
val KsAccent = Color(0xFFF97316)
val KsTextSecondary = Color(0xFF8A97A5)

private val KsDarkScheme = darkColorScheme(
    primary = KsPrimary,
    onPrimary = KsOnPrimary,
    secondary = KsAccent,
    background = KsBackground,
    surface = KsSurface,
    surfaceVariant = KsSurfaceVariant,
    onBackground = Color(0xFFE6EAEE),
    onSurface = Color(0xFFE6EAEE),
)

private val KsLightScheme = lightColorScheme(
    primary = Color(0xFF0F766E),
    secondary = KsAccent,
)

@Composable
fun KangSuntikTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit,
) {
    val colors = if (darkTheme) KsDarkScheme else KsLightScheme
    MaterialTheme(colorScheme = colors, content = content)
}
