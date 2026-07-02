package com.glissanki.ui.theme

import androidx.compose.material3.ColorScheme

/**
 * A named, persisted color palette for Glissanki.
 *
 * Each palette carries a complete Material 3 [ColorScheme] for both light and
 * dark mode, derived from the canonical [GlissankiPaletteTokens] via
 * [toColorScheme]. The token bags are also kept on the palette so [GlissankiTheme]
 * can provide them via [LocalGlissankiColors] for components that need non-M3 tokens
 * such as rating and warning colours.
 *
 * @param id           Stable string key persisted in DataStore. Never rename existing ids.
 * @param displayName  Human-readable label shown in the Settings Appearance picker.
 * @param lightTokens  Full token set for light mode.
 * @param darkTokens   Full token set for dark mode.
 * @param light        Derived [ColorScheme] for light mode (computed from [lightTokens]).
 * @param dark         Derived [ColorScheme] for dark mode (computed from [darkTokens]).
 */
data class GlissankiPalette(
    val id: String,
    val displayName: String,
    val lightTokens: GlissankiPaletteTokens,
    val darkTokens: GlissankiPaletteTokens,
    val light: ColorScheme = lightTokens.toColorScheme(dark = false),
    val dark: ColorScheme  = darkTokens.toColorScheme(dark = true),
)

// ─────────────────────────────────────────────────────────────────────────────
// Catalog
// ─────────────────────────────────────────────────────────────────────────────

/**
 * The palette id that is selected on first launch.
 *
 * Existing DataStore values that don't match any palette id fall back to this
 * default via [paletteById].
 */
const val DEFAULT_PALETTE_ID = "parchment_journal"

/**
 * All available palettes, in display order.
 *
 * To add a new palette: define its token sets in [Color.kt] and append a new
 * entry here. The [id] must be unique and must never change once shipped (it is
 * used as a DataStore key).
 */
val GlissankiPalettes: List<GlissankiPalette> = listOf(

    // ── 1. Parchment Journal (brand default) ─────────────────────────────────
    GlissankiPalette(
        id           = DEFAULT_PALETTE_ID,
        displayName  = "Parchment Journal",
        lightTokens  = ParchmentLightTokens,
        darkTokens   = ParchmentDarkTokens,
    ),

    // ── 2. Forest Study ──────────────────────────────────────────────────────
    GlissankiPalette(
        id           = "forest_study",
        displayName  = "Forest Study",
        lightTokens  = ForestStudyLightTokens,
        darkTokens   = ForestStudyDarkTokens,
    ),

    // ── 3. Indigo Nocturne ───────────────────────────────────────────────────
    GlissankiPalette(
        id           = "indigo_nocturne",
        displayName  = "Indigo Nocturne",
        lightTokens  = IndigoNocturneLightTokens,
        darkTokens   = IndigoNocturneDarkTokens,
    ),
)

/** Returns the palette matching [id], or the default palette if not found. */
fun paletteById(id: String): GlissankiPalette =
    GlissankiPalettes.find { it.id == id } ?: GlissankiPalettes.first { it.id == DEFAULT_PALETTE_ID }
