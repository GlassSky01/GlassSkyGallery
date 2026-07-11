package com.glasssky.privateapp.glassskygallery.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val WarmLightColors = lightColorScheme(
    primary = Color(0xFF111111),
    onPrimary = Color(0xFFFFFFFF),
    secondary = Color(0xFF787774),
    onSecondary = Color(0xFFFFFFFF),
    background = Color(0xFFFBFBFA),
    onBackground = Color(0xFF111111),
    surface = Color(0xFFFFFFFF),
    onSurface = Color(0xFF111111),
    surfaceVariant = Color(0xFFF9F9F8),
    outline = Color(0xFFEAEAEA),
)

@Composable
fun GlassSkyGalleryTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = WarmLightColors,
        typography = Typography(),
        content = content,
    )
}
