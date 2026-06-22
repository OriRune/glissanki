package com.glissanki.ui.theme

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext

/**
 * Glissanki Material 3 theme.
 *
 * Color resolution priority:
 * 1. If [dynamicColor] is true **and** running on Android 12+ (API 31), use
 *    wallpaper-derived Material You colors — the [palette] parameter is ignored.
 * 2. Otherwise, use the [palette]'s light or dark [ColorScheme] based on [darkTheme].
 *
 * [dynamicColor] defaults to **false** so the chosen brand palette is always
 * visible. Users can opt into Material You in Settings ▸ Appearance.
 *
 * [palette] defaults to [DEFAULT_PALETTE_ID] resolved from [GlissankiPalettes].
 * [MainActivity] resolves the persisted palette and passes it in explicitly.
 */
@Composable
fun GlissankiTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    dynamicColor: Boolean = false,
    palette: GlissankiPalette = paletteById(DEFAULT_PALETTE_ID),
    content: @Composable () -> Unit
) {
    val colorScheme = when {
        dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
            val context = LocalContext.current
            if (darkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        }
        darkTheme -> palette.dark
        else      -> palette.light
    }

    MaterialTheme(
        colorScheme = colorScheme,
        typography  = Typography,
        shapes      = GlissankiShapes,
        content     = content,
    )
}
