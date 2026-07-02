package com.glissanki.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.unit.dp
import com.glissanki.ui.theme.glissanki

/**
 * Emphasis level for [GlissankiCard].
 *
 * Choose the variant that best conveys the semantic weight of the card content:
 *
 * - [Standard]  — default paper card for general content blocks.
 * - [Elevated]  — raised paper surface for prominent / hero cards (Today next-up, Timer focus).
 * - [Quiet]     — flat, borderless; for secondary / optional content that should not compete.
 * - [Highlight] — subtle primary tint; for selected or next-scheduled items.
 * - [Warning]   — muted rust tint; for destructive confirmations or risk-bearing actions.
 */
enum class GlissankiCardEmphasis {
    Standard,
    Elevated,
    Quiet,
    Highlight,
    Warning,
}

// ─────────────────────────────────────────────────────────────────────────────
// Clickable variant
// ─────────────────────────────────────────────────────────────────────────────

/**
 * Warm paper card — the primary surface grouping component in Glissanki.
 *
 * Replaces one-off `Column` / `HorizontalDivider` groupings with a consistent
 * surface that expresses the journal identity: soft corners, warm fill, subtle
 * border, minimal shadow. Colors are derived entirely from the active
 * [GlissankiPaletteTokens] so no hardcoded values appear here.
 *
 * Use [emphasis] to communicate the card's semantic role in the layout.
 * The [onClick] overload adds a ripple-enabled click target with proper semantics.
 *
 * @see GlissankiCardEmphasis
 */
@Composable
internal fun GlissankiCard(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    emphasis: GlissankiCardEmphasis = GlissankiCardEmphasis.Standard,
    content: @Composable ColumnScope.() -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    val (containerColor, border, shape, elevation) = cardTokens(emphasis)
    Card(
        onClick    = onClick,
        modifier   = modifier,
        shape      = shape,
        colors     = CardDefaults.cardColors(
            containerColor = containerColor,
            contentColor   = cs.onSurface,
        ),
        elevation  = CardDefaults.cardElevation(defaultElevation = elevation),
        border     = border,
        content    = content,
    )
}

// ─────────────────────────────────────────────────────────────────────────────
// Non-clickable variant
// ─────────────────────────────────────────────────────────────────────────────

/** Non-interactive paper card. Prefer this for display-only content blocks. */
@Composable
internal fun GlissankiCard(
    modifier: Modifier = Modifier,
    emphasis: GlissankiCardEmphasis = GlissankiCardEmphasis.Standard,
    content: @Composable ColumnScope.() -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    val (containerColor, border, shape, elevation) = cardTokens(emphasis)
    Card(
        modifier  = modifier,
        shape     = shape,
        colors    = CardDefaults.cardColors(
            containerColor = containerColor,
            contentColor   = cs.onSurface,
        ),
        elevation = CardDefaults.cardElevation(defaultElevation = elevation),
        border    = border,
        content   = content,
    )
}

// ─────────────────────────────────────────────────────────────────────────────
// Token derivation
// ─────────────────────────────────────────────────────────────────────────────

private data class CardTokens(
    val containerColor: Color,
    val border: BorderStroke?,
    val shape: androidx.compose.ui.graphics.Shape,
    val elevation: androidx.compose.ui.unit.Dp,
)

@Composable
private fun cardTokens(emphasis: GlissankiCardEmphasis): CardTokens {
    val cs      = MaterialTheme.colorScheme
    val g       = MaterialTheme.glissanki
    val shapes  = MaterialTheme.shapes

    val containerColor = when (emphasis) {
        GlissankiCardEmphasis.Standard  -> cs.surface
        GlissankiCardEmphasis.Elevated  -> cs.surfaceVariant
        GlissankiCardEmphasis.Quiet     -> cs.surface
        GlissankiCardEmphasis.Highlight -> cs.primaryContainer
        GlissankiCardEmphasis.Warning   -> lerp(cs.surface, g.warningMuted, 0.10f)
    }

    val borderColor: Color? = when (emphasis) {
        GlissankiCardEmphasis.Standard  -> g.borderSubtle
        GlissankiCardEmphasis.Elevated  -> null
        GlissankiCardEmphasis.Quiet     -> null
        GlissankiCardEmphasis.Highlight -> cs.primary.copy(alpha = 0.28f)
        GlissankiCardEmphasis.Warning   -> g.warningMuted.copy(alpha = 0.42f)
    }

    val shape = when (emphasis) {
        GlissankiCardEmphasis.Elevated -> shapes.large   // 20 dp
        else                           -> shapes.medium  // 16 dp
    }

    val elevation = when (emphasis) {
        GlissankiCardEmphasis.Standard  -> 0.dp
        GlissankiCardEmphasis.Elevated  -> 2.dp
        GlissankiCardEmphasis.Quiet     -> 0.dp
        GlissankiCardEmphasis.Highlight -> 1.dp
        GlissankiCardEmphasis.Warning   -> 0.dp
    }

    return CardTokens(
        containerColor = containerColor,
        border         = borderColor?.let { BorderStroke(1.dp, it) },
        shape          = shape,
        elevation      = elevation,
    )
}
