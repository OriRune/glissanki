package com.glissanki.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider

/**
 * Glissanki Material 3 theme.
 *
 * Selects the correct [ColorScheme] from [palette] based on [darkTheme], then
 * provides both the Material [MaterialTheme] and the Glissanki-specific design
 * tokens via [LocalGlissankiColors] so every composable in the tree can access
 * both [MaterialTheme.colorScheme] (standard M3 roles) and
 * [MaterialTheme.glissanki] (rating / warning tokens with no M3 equivalent).
 *
 * Dynamic color (Material You / wallpaper-derived colours) has been removed from
 * the user-facing app so that the curated Warm Practice Journal palettes are
 * always applied consistently across devices.
 */
@Composable
fun GlissankiTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    palette: GlissankiPalette = paletteById(DEFAULT_PALETTE_ID),
    content: @Composable () -> Unit,
) {
    val colorScheme = if (darkTheme) palette.dark else palette.light
    val tokens      = if (darkTheme) palette.darkTokens else palette.lightTokens

    CompositionLocalProvider(LocalGlissankiColors provides tokens) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography  = Typography,
            shapes      = GlissankiShapes,
            content     = content,
        )
    }
}
