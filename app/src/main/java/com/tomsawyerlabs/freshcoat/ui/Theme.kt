package com.tomsawyerlabs.freshcoat.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color

/** One theme's colours: HA's default light or dark theme, as the Lovelace dashboard drew with. */
class ThemeColors(
    val background: Color,
    val surface: Color,
    val surfaceHigh: Color,
    val divider: Color,
    val text: Color,
    val textDim: Color,
    /** HA's `--state-icon-color`: the big buttons' icons. */
    val icon: Color,
    /** Faint fills drawn over the surface: white on dark, black on light. */
    val ink: Color,
    val error: Color,
)

private val Light = ThemeColors(
    background = Color(0xFFFAFAFA),
    surface = Color(0xFFFFFFFF),
    surfaceHigh = Color(0xFFE5E5E5),
    divider = Color(0x1F000000),
    text = Color(0xFF212121),
    textDim = Color(0xFF727272),
    icon = Color(0xFF44739E),
    ink = Color.Black,
    error = Color(0xFFDB4437),
)

private val Dark = ThemeColors(
    background = Color(0xFF111318),
    surface = Color(0xFF1C1F26),
    surfaceHigh = Color(0xFF262A33),
    divider = Color(0xFF3A3F4A),
    text = Color(0xFFE8EAED),
    textDim = Color(0xFF9AA0A6),
    icon = Color(0xFFE8EAED),
    ink = Color.White,
    error = Color(0xFFFF5252),
)

/**
 * The app's colours. The theme ones follow the system's dark-mode setting
 * ([FreshCoatTheme] sets them); reads are snapshot state, so anything drawn
 * with them redraws when it changes.
 */
object Palette {
    var colors by mutableStateOf(Light)
        internal set

    val background get() = colors.background
    val surface get() = colors.surface
    val surfaceHigh get() = colors.surfaceHigh
    val divider get() = colors.divider
    val text get() = colors.text
    val textDim get() = colors.textDim
    val icon get() = colors.icon
    val ink get() = colors.ink
    val error get() = colors.error

    val amber = Color(0xFFFFB300)
    val orange = Color(0xFFFB8C00)
    val grey = Color(0xFF969696)
    val green = Color(0xFF00C864)
    val red = Color(0xFFE53935)
    val blue = Color(0xFF1E88E5)
    val purple = Color(0xFF7C4DFF)
    val primary = Color(0xFF03A9F4)
}

@Composable
fun FreshCoatTheme(dark: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    val c = if (dark) Dark else Light
    // Set before the content composes, so its first frame has the right colours.
    if (Palette.colors !== c) Palette.colors = c
    val scheme = if (dark) {
        darkColorScheme(
            primary = Palette.primary,
            background = c.background,
            surface = c.surface,
            surfaceVariant = c.surfaceHigh,
            onBackground = c.text,
            onSurface = c.text,
            onSurfaceVariant = c.textDim,
            outline = c.divider,
            error = c.error,
        )
    } else {
        lightColorScheme(
            primary = Palette.primary,
            background = c.background,
            surface = c.surface,
            surfaceVariant = c.surfaceHigh,
            onBackground = c.text,
            onSurface = c.text,
            onSurfaceVariant = c.textDim,
            outline = c.divider,
            error = c.error,
        )
    }
    MaterialTheme(colorScheme = scheme) {
        // The Surface sets the content colour, so plain Text follows the theme.
        Surface(Modifier.fillMaxSize(), color = c.background, content = content)
    }
}
