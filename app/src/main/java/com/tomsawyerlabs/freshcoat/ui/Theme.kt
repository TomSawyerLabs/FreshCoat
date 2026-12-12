package com.tomsawyerlabs.freshcoat.ui

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color

/** The colours the Lovelace dashboard used, so the door looks the same. */
object Palette {
    val background = Color(0xFF111318)
    val surface = Color(0xFF1C1F26)
    val surfaceHigh = Color(0xFF262A33)
    val divider = Color(0xFF3A3F4A)
    val text = Color(0xFFE8EAED)
    val textDim = Color(0xFF9AA0A6)
    val amber = Color(0xFFFFB300)
    val orange = Color(0xFFFB8C00)
    val grey = Color(0xFF969696)
    val green = Color(0xFF00C864)
    val red = Color(0xFFE53935)
    val blue = Color(0xFF1E88E5)
    val purple = Color(0xFF7C4DFF)
    val error = Color(0xFFFF5252)
    val primary = Color(0xFF03A9F4)
}

@Composable
fun FreshCoatTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = darkColorScheme(
            primary = Palette.primary,
            background = Palette.background,
            surface = Palette.surface,
            surfaceVariant = Palette.surfaceHigh,
            onBackground = Palette.text,
            onSurface = Palette.text,
            onSurfaceVariant = Palette.textDim,
            outline = Palette.divider,
            error = Palette.error,
        ),
    ) {
        // The Surface sets the content colour, so plain Text is light on dark.
        Surface(Modifier.fillMaxSize(), color = Palette.background, content = content)
    }
}
