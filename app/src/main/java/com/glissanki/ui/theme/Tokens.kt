package com.glissanki.ui.theme

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp

/**
 * Glissanki-specific design tokens for a single palette + mode.
 *
 * These tokens express the visual identity in meaningful domain names
 * (paper, rosewood, charcoal…) rather than generic Material roles, making
 * component code self-documenting. They are mapped into a full Material 3
 * [ColorScheme] via [toColorScheme].
 *
 * The three non-Material tokens ([ratingHard], [ratingNormal], [ratingEasy])
 * have no direct M3 role equivalent and are accessed via [MaterialTheme.glissanki]
 * from a [LocalGlissankiColors] CompositionLocal provided in [GlissankiTheme].
 */
data class GlissankiPaletteTokens(
    val backgroundBase: Color,
    val surfacePaper: Color,
    val surfaceRaised: Color,
    val primaryAccent: Color,
    val secondaryAccent: Color,
    val tertiaryAccent: Color,
    val textPrimary: Color,
    val textMuted: Color,
    val borderSubtle: Color,
    val warningMuted: Color,
    val ratingHard: Color,
    val ratingNormal: Color,
    val ratingEasy: Color,
)

// ─────────────────────────────────────────────────────────────────────────────
// Token → Material 3 ColorScheme mapping
// ─────────────────────────────────────────────────────────────────────────────

/**
 * Maps Glissanki tokens into a complete Material 3 [ColorScheme].
 *
 * The 13 explicit token fields cover every color directly named in the
 * Warm Practice Journal style plan. All other Material 3 roles are derived
 * algorithmically so nothing falls back to a jarring M3 baseline purple:
 *
 * - onX colors   — [Color.White] (light mode) or [backgroundBase] (dark mode)
 *                  for primary / secondary / tertiary / error.
 * - Containers   — 82 % blend toward [surfacePaper] in light mode;
 *                  72 % blend toward [backgroundBase] in dark mode.
 * - Surface chain — graduated between [backgroundBase] and [surfaceRaised].
 * - Inverse, scrim, surfaceTint — conservative warm derivations.
 *
 * This function is pure (no Composable context required) so it can be called
 * at object initialisation time when building [GlissankiPalettes].
 */
fun GlissankiPaletteTokens.toColorScheme(dark: Boolean): ColorScheme = if (dark) {
    val containerBlend = 0.72f
    darkColorScheme(
        background              = backgroundBase,
        surface                 = surfacePaper,
        surfaceVariant          = surfaceRaised,
        onBackground            = textPrimary,
        onSurface               = textPrimary,
        onSurfaceVariant        = textMuted,
        primary                 = primaryAccent,
        onPrimary               = backgroundBase,
        primaryContainer        = lerp(primaryAccent, backgroundBase, containerBlend),
        onPrimaryContainer      = textPrimary,
        secondary               = secondaryAccent,
        onSecondary             = backgroundBase,
        secondaryContainer      = lerp(secondaryAccent, backgroundBase, containerBlend),
        onSecondaryContainer    = textPrimary,
        tertiary                = tertiaryAccent,
        onTertiary              = backgroundBase,
        tertiaryContainer       = lerp(tertiaryAccent, backgroundBase, containerBlend),
        onTertiaryContainer     = textPrimary,
        outline                 = borderSubtle,
        outlineVariant          = lerp(borderSubtle, backgroundBase, 0.5f),
        error                   = warningMuted,
        onError                 = backgroundBase,
        errorContainer          = lerp(warningMuted, backgroundBase, containerBlend),
        onErrorContainer        = textPrimary,
        inverseSurface          = surfacePaper,
        inverseOnSurface        = backgroundBase,
        inversePrimary          = lerp(primaryAccent, backgroundBase, 0.45f),
        surfaceTint             = primaryAccent,
        scrim                   = Color.Black,
        surfaceDim              = backgroundBase,
        surfaceBright           = surfaceRaised,
        surfaceContainerLowest  = backgroundBase,
        surfaceContainerLow     = lerp(backgroundBase, surfacePaper, 0.4f),
        surfaceContainer        = surfacePaper,
        surfaceContainerHigh    = lerp(surfacePaper, surfaceRaised, 0.5f),
        surfaceContainerHighest = surfaceRaised,
    )
} else {
    val containerBlend = 0.82f
    lightColorScheme(
        background              = backgroundBase,
        surface                 = surfacePaper,
        surfaceVariant          = surfaceRaised,
        onBackground            = textPrimary,
        onSurface               = textPrimary,
        onSurfaceVariant        = textMuted,
        primary                 = primaryAccent,
        onPrimary               = Color.White,
        primaryContainer        = lerp(primaryAccent, surfacePaper, containerBlend),
        onPrimaryContainer      = textPrimary,
        secondary               = secondaryAccent,
        onSecondary             = Color.White,
        secondaryContainer      = lerp(secondaryAccent, surfacePaper, containerBlend),
        onSecondaryContainer    = textPrimary,
        tertiary                = tertiaryAccent,
        onTertiary              = Color.White,
        tertiaryContainer       = lerp(tertiaryAccent, surfacePaper, containerBlend),
        onTertiaryContainer     = textPrimary,
        outline                 = borderSubtle,
        outlineVariant          = lerp(borderSubtle, surfacePaper, 0.5f),
        error                   = warningMuted,
        onError                 = Color.White,
        errorContainer          = lerp(warningMuted, surfacePaper, containerBlend),
        onErrorContainer        = textPrimary,
        inverseSurface          = textPrimary,
        inverseOnSurface        = surfacePaper,
        inversePrimary          = lerp(primaryAccent, Color.White, 0.55f),
        surfaceTint             = primaryAccent,
        scrim                   = Color.Black,
        surfaceDim              = lerp(backgroundBase, Color.Black, 0.06f),
        surfaceBright           = surfacePaper,
        surfaceContainerLowest  = lerp(backgroundBase, Color.White, 0.2f),
        surfaceContainerLow     = backgroundBase,
        surfaceContainer        = lerp(backgroundBase, surfacePaper, 0.5f),
        surfaceContainerHigh    = surfacePaper,
        surfaceContainerHighest = surfaceRaised,
    )
}

// ─────────────────────────────────────────────────────────────────────────────
// CompositionLocal — app-wide access to extended Glissanki tokens
// ─────────────────────────────────────────────────────────────────────────────

/**
 * Provides the active [GlissankiPaletteTokens] to the entire composition.
 *
 * Initialised with a sentinel that throws if accessed before [GlissankiTheme]
 * provides a real value — this catches misconfiguration at development time.
 *
 * Provided in [GlissankiTheme] alongside the standard [MaterialTheme].
 */
internal val LocalGlissankiColors = staticCompositionLocalOf<GlissankiPaletteTokens> {
    error("LocalGlissankiColors not provided — wrap your content in GlissankiTheme")
}

/**
 * Shorthand accessor for Glissanki-specific design tokens from any composable.
 *
 * Use for tokens that have no direct Material 3 role equivalent (rating / warning
 * colours). All standard M3 roles remain accessible via the normal
 * [MaterialTheme.colorScheme]:
 *
 * ```kotlin
 * val hard    = MaterialTheme.glissanki.ratingHard
 * val warning = MaterialTheme.glissanki.warningMuted
 * val border  = MaterialTheme.colorScheme.outline   // standard M3 role
 * ```
 */
val MaterialTheme.glissanki: GlissankiPaletteTokens
    @Composable
    @ReadOnlyComposable
    get() = LocalGlissankiColors.current
