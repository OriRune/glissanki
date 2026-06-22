package com.glissanki.ui.theme

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme

/**
 * A named, persisted color palette for Glissanki.
 *
 * Each palette carries a complete Material 3 [ColorScheme] for both light and dark
 * mode. Selecting a palette and toggling dark mode are independent choices — the
 * correct scheme is resolved at composition time in [GlissankiTheme].
 *
 * @param id          Stable string key persisted in DataStore. Never rename existing ids.
 * @param displayName Human-readable label shown in the Settings Appearance picker.
 * @param light       Full [ColorScheme] for light mode.
 * @param dark        Full [ColorScheme] for dark mode.
 */
data class GlissankiPalette(
    val id: String,
    val displayName: String,
    val light: ColorScheme,
    val dark: ColorScheme,
)

// ─────────────────────────────────────────────────────────────────────────────
// Catalog
// ─────────────────────────────────────────────────────────────────────────────

/** The palette id that is selected on first launch. */
const val DEFAULT_PALETTE_ID = "deep_purple"

/**
 * All available palettes, in display order.
 *
 * To add a new palette: define its color constants in [Color.kt] and append a new
 * entry here. The [id] must be unique and must never change once shipped (it is
 * used as a DataStore key).
 */
val GlissankiPalettes: List<GlissankiPalette> = listOf(

    // ── 1. Deep Purple (brand default) ───────────────────────────────────────
    GlissankiPalette(
        id = DEFAULT_PALETTE_ID,
        displayName = "Deep Purple",
        light = lightColorScheme(
            primary            = DeepPurple_Primary,
            onPrimary          = DeepPurple_OnPrimary,
            primaryContainer   = DeepPurple_PrimaryContainer,
            onPrimaryContainer = DeepPurple_OnPrimaryContainer,
            secondary            = DeepPurple_Secondary,
            onSecondary          = DeepPurple_OnSecondary,
            secondaryContainer   = DeepPurple_SecondaryContainer,
            onSecondaryContainer = DeepPurple_OnSecondaryContainer,
            tertiary             = DeepPurple_Tertiary,
            onTertiary           = DeepPurple_OnTertiary,
            tertiaryContainer    = DeepPurple_TertiaryContainer,
            onTertiaryContainer  = DeepPurple_OnTertiaryContainer,
            inversePrimary       = DeepPurple_InversePrimary,
            error            = Error_Light,
            onError          = OnError_Light,
            errorContainer   = ErrorContainer_Light,
            onErrorContainer = OnErrorContainer_Light,
        ),
        dark = darkColorScheme(
            primary            = DeepPurple_D_Primary,
            onPrimary          = DeepPurple_D_OnPrimary,
            primaryContainer   = DeepPurple_D_PrimaryContainer,
            onPrimaryContainer = DeepPurple_D_OnPrimaryContainer,
            secondary            = DeepPurple_D_Secondary,
            onSecondary          = DeepPurple_D_OnSecondary,
            secondaryContainer   = DeepPurple_D_SecondaryContainer,
            onSecondaryContainer = DeepPurple_D_OnSecondaryContainer,
            tertiary             = DeepPurple_D_Tertiary,
            onTertiary           = DeepPurple_D_OnTertiary,
            tertiaryContainer    = DeepPurple_D_TertiaryContainer,
            onTertiaryContainer  = DeepPurple_D_OnTertiaryContainer,
            inversePrimary       = DeepPurple_D_InversePrimary,
            error            = Error_Dark,
            onError          = OnError_Dark,
            errorContainer   = ErrorContainer_Dark,
            onErrorContainer = OnErrorContainer_Dark,
        ),
    ),

    // ── 2. Indigo / Teal ─────────────────────────────────────────────────────
    GlissankiPalette(
        id = "indigo_teal",
        displayName = "Indigo / Teal",
        light = lightColorScheme(
            primary            = IndigoTeal_Primary,
            onPrimary          = IndigoTeal_OnPrimary,
            primaryContainer   = IndigoTeal_PrimaryContainer,
            onPrimaryContainer = IndigoTeal_OnPrimaryContainer,
            secondary            = IndigoTeal_Secondary,
            onSecondary          = IndigoTeal_OnSecondary,
            secondaryContainer   = IndigoTeal_SecondaryContainer,
            onSecondaryContainer = IndigoTeal_OnSecondaryContainer,
            tertiary             = IndigoTeal_Tertiary,
            onTertiary           = IndigoTeal_OnTertiary,
            tertiaryContainer    = IndigoTeal_TertiaryContainer,
            onTertiaryContainer  = IndigoTeal_OnTertiaryContainer,
            inversePrimary       = IndigoTeal_InversePrimary,
            error            = Error_Light,
            onError          = OnError_Light,
            errorContainer   = ErrorContainer_Light,
            onErrorContainer = OnErrorContainer_Light,
        ),
        dark = darkColorScheme(
            primary            = IndigoTeal_D_Primary,
            onPrimary          = IndigoTeal_D_OnPrimary,
            primaryContainer   = IndigoTeal_D_PrimaryContainer,
            onPrimaryContainer = IndigoTeal_D_OnPrimaryContainer,
            secondary            = IndigoTeal_D_Secondary,
            onSecondary          = IndigoTeal_D_OnSecondary,
            secondaryContainer   = IndigoTeal_D_SecondaryContainer,
            onSecondaryContainer = IndigoTeal_D_OnSecondaryContainer,
            tertiary             = IndigoTeal_D_Tertiary,
            onTertiary           = IndigoTeal_D_OnTertiary,
            tertiaryContainer    = IndigoTeal_D_TertiaryContainer,
            onTertiaryContainer  = IndigoTeal_D_OnTertiaryContainer,
            inversePrimary       = IndigoTeal_D_InversePrimary,
            error            = Error_Dark,
            onError          = OnError_Dark,
            errorContainer   = ErrorContainer_Dark,
            onErrorContainer = OnErrorContainer_Dark,
        ),
    ),

    // ── 3. Forest ────────────────────────────────────────────────────────────
    GlissankiPalette(
        id = "forest",
        displayName = "Forest",
        light = lightColorScheme(
            primary            = Forest_Primary,
            onPrimary          = Forest_OnPrimary,
            primaryContainer   = Forest_PrimaryContainer,
            onPrimaryContainer = Forest_OnPrimaryContainer,
            secondary            = Forest_Secondary,
            onSecondary          = Forest_OnSecondary,
            secondaryContainer   = Forest_SecondaryContainer,
            onSecondaryContainer = Forest_OnSecondaryContainer,
            tertiary             = Forest_Tertiary,
            onTertiary           = Forest_OnTertiary,
            tertiaryContainer    = Forest_TertiaryContainer,
            onTertiaryContainer  = Forest_OnTertiaryContainer,
            inversePrimary       = Forest_InversePrimary,
            error            = Error_Light,
            onError          = OnError_Light,
            errorContainer   = ErrorContainer_Light,
            onErrorContainer = OnErrorContainer_Light,
        ),
        dark = darkColorScheme(
            primary            = Forest_D_Primary,
            onPrimary          = Forest_D_OnPrimary,
            primaryContainer   = Forest_D_PrimaryContainer,
            onPrimaryContainer = Forest_D_OnPrimaryContainer,
            secondary            = Forest_D_Secondary,
            onSecondary          = Forest_D_OnSecondary,
            secondaryContainer   = Forest_D_SecondaryContainer,
            onSecondaryContainer = Forest_D_OnSecondaryContainer,
            tertiary             = Forest_D_Tertiary,
            onTertiary           = Forest_D_OnTertiary,
            tertiaryContainer    = Forest_D_TertiaryContainer,
            onTertiaryContainer  = Forest_D_OnTertiaryContainer,
            inversePrimary       = Forest_D_InversePrimary,
            error            = Error_Dark,
            onError          = OnError_Dark,
            errorContainer   = ErrorContainer_Dark,
            onErrorContainer = OnErrorContainer_Dark,
        ),
    ),

    // ── 4. Warm Amber ────────────────────────────────────────────────────────
    GlissankiPalette(
        id = "warm_amber",
        displayName = "Warm Amber",
        light = lightColorScheme(
            primary            = Amber_Primary,
            onPrimary          = Amber_OnPrimary,
            primaryContainer   = Amber_PrimaryContainer,
            onPrimaryContainer = Amber_OnPrimaryContainer,
            secondary            = Amber_Secondary,
            onSecondary          = Amber_OnSecondary,
            secondaryContainer   = Amber_SecondaryContainer,
            onSecondaryContainer = Amber_OnSecondaryContainer,
            tertiary             = Amber_Tertiary,
            onTertiary           = Amber_OnTertiary,
            tertiaryContainer    = Amber_TertiaryContainer,
            onTertiaryContainer  = Amber_OnTertiaryContainer,
            inversePrimary       = Amber_InversePrimary,
            error            = Error_Light,
            onError          = OnError_Light,
            errorContainer   = ErrorContainer_Light,
            onErrorContainer = OnErrorContainer_Light,
        ),
        dark = darkColorScheme(
            primary            = Amber_D_Primary,
            onPrimary          = Amber_D_OnPrimary,
            primaryContainer   = Amber_D_PrimaryContainer,
            onPrimaryContainer = Amber_D_OnPrimaryContainer,
            secondary            = Amber_D_Secondary,
            onSecondary          = Amber_D_OnSecondary,
            secondaryContainer   = Amber_D_SecondaryContainer,
            onSecondaryContainer = Amber_D_OnSecondaryContainer,
            tertiary             = Amber_D_Tertiary,
            onTertiary           = Amber_D_OnTertiary,
            tertiaryContainer    = Amber_D_TertiaryContainer,
            onTertiaryContainer  = Amber_D_OnTertiaryContainer,
            inversePrimary       = Amber_D_InversePrimary,
            error            = Error_Dark,
            onError          = OnError_Dark,
            errorContainer   = ErrorContainer_Dark,
            onErrorContainer = OnErrorContainer_Dark,
        ),
    ),

    // ── 5. Slate Mono ────────────────────────────────────────────────────────
    GlissankiPalette(
        id = "slate_mono",
        displayName = "Slate Mono",
        light = lightColorScheme(
            primary            = Slate_Primary,
            onPrimary          = Slate_OnPrimary,
            primaryContainer   = Slate_PrimaryContainer,
            onPrimaryContainer = Slate_OnPrimaryContainer,
            secondary            = Slate_Secondary,
            onSecondary          = Slate_OnSecondary,
            secondaryContainer   = Slate_SecondaryContainer,
            onSecondaryContainer = Slate_OnSecondaryContainer,
            tertiary             = Slate_Tertiary,
            onTertiary           = Slate_OnTertiary,
            tertiaryContainer    = Slate_TertiaryContainer,
            onTertiaryContainer  = Slate_OnTertiaryContainer,
            inversePrimary       = Slate_InversePrimary,
            error            = Error_Light,
            onError          = OnError_Light,
            errorContainer   = ErrorContainer_Light,
            onErrorContainer = OnErrorContainer_Light,
        ),
        dark = darkColorScheme(
            primary            = Slate_D_Primary,
            onPrimary          = Slate_D_OnPrimary,
            primaryContainer   = Slate_D_PrimaryContainer,
            onPrimaryContainer = Slate_D_OnPrimaryContainer,
            secondary            = Slate_D_Secondary,
            onSecondary          = Slate_D_OnSecondary,
            secondaryContainer   = Slate_D_SecondaryContainer,
            onSecondaryContainer = Slate_D_OnSecondaryContainer,
            tertiary             = Slate_D_Tertiary,
            onTertiary           = Slate_D_OnTertiary,
            tertiaryContainer    = Slate_D_TertiaryContainer,
            onTertiaryContainer  = Slate_D_OnTertiaryContainer,
            inversePrimary       = Slate_D_InversePrimary,
            error            = Error_Dark,
            onError          = OnError_Dark,
            errorContainer   = ErrorContainer_Dark,
            onErrorContainer = OnErrorContainer_Dark,
        ),
    ),
)

/** Returns the palette matching [id], or the default palette if not found. */
fun paletteById(id: String): GlissankiPalette =
    GlissankiPalettes.find { it.id == id } ?: GlissankiPalettes.first { it.id == DEFAULT_PALETTE_ID }
