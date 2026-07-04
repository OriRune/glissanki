package com.glissanki.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.glissanki.R
import com.glissanki.domain.model.SessionRating
import com.glissanki.domain.scheduler.PerformanceRamp
import com.glissanki.ui.theme.glissanki

// ─────────────────────────────────────────────────────────────────────────────
// Base chip
// ─────────────────────────────────────────────────────────────────────────────

private val ChipShape = RoundedCornerShape(50)

/**
 * Base pill-shaped metadata chip.
 *
 * Intentionally subtle — warm tonal fill, small label text, no elevation or
 * border by default. Higher-level chip composables ([RatingChip], [DifficultyChip],
 * [StatusChip]) use this as their rendering foundation with pre-configured colors.
 *
 * Colors default to [MaterialTheme.colorScheme.surfaceVariant] /
 * [MaterialTheme.colorScheme.onSurfaceVariant] so they blend into any screen
 * without drawing undue attention.
 */
@Composable
internal fun GlissankiChip(
    text: String,
    modifier: Modifier = Modifier,
    leadingContent: (@Composable () -> Unit)? = null,
    containerColor: Color = MaterialTheme.colorScheme.surfaceVariant,
    contentColor: Color = MaterialTheme.colorScheme.onSurfaceVariant,
) {
    Surface(
        color        = containerColor,
        contentColor = contentColor,
        shape        = ChipShape,
        modifier     = modifier,
    ) {
        Row(
            modifier            = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalAlignment   = Alignment.CenterVertically,
        ) {
            if (leadingContent != null) leadingContent()
            Text(
                text  = text,
                style = MaterialTheme.typography.labelSmall,
            )
        }
    }
}

// ─────────────────────────────────────────────────────────────────────────────
// InfoChip — neutral metadata tag
// ─────────────────────────────────────────────────────────────────────────────

/**
 * Neutral metadata tag for short informational labels (instrument, key, etc.).
 * Uses [MaterialTheme.colorScheme.surfaceVariant] / [onSurfaceVariant] tones.
 */
@Composable
internal fun InfoChip(text: String, modifier: Modifier = Modifier) {
    GlissankiChip(text = text, modifier = modifier)
}

// ─────────────────────────────────────────────────────────────────────────────
// DifficultyChip — neutral difficulty badge
// ─────────────────────────────────────────────────────────────────────────────

/**
 * Subtle difficulty badge. Shows "Difficulty n/5" without loud color coding.
 * Intentionally low-contrast so it supports readability without dominating.
 */
@Composable
internal fun DifficultyChip(difficulty: Int, modifier: Modifier = Modifier) {
    GlissankiChip(
        text     = stringResource(R.string.chip_difficulty, difficulty),
        modifier = modifier,
    )
}

// ─────────────────────────────────────────────────────────────────────────────
// RatingChip — warm session-rating badge
// ─────────────────────────────────────────────────────────────────────────────

/**
 * Session rating badge with muted warm tones from the active palette.
 *
 * Hard → muted rust/rosewood  •  Normal → neutral gray-brown  •  Easy → muted amber/olive
 *
 * Colors come from [MaterialTheme.glissanki] rating tokens so they are always
 * palette-consistent and never harsh red/green.
 */
@Composable
internal fun RatingChip(rating: SessionRating, modifier: Modifier = Modifier) {
    val g = MaterialTheme.glissanki
    val (container, content) = when (rating) {
        SessionRating.HARD   -> g.ratingHard.copy(alpha = 0.16f)  to g.ratingHard
        SessionRating.NORMAL -> g.ratingNormal.copy(alpha = 0.16f) to g.ratingNormal
        SessionRating.EASY   -> g.ratingEasy.copy(alpha = 0.16f)  to g.ratingEasy
    }
    GlissankiChip(
        text           = rating.label(),
        modifier       = modifier,
        containerColor = container,
        contentColor   = content,
    )
}

// ─────────────────────────────────────────────────────────────────────────────
// StatusChip — practice-task status label
// ─────────────────────────────────────────────────────────────────────────────

/** Semantic tone for a [StatusChip]. Maps to palette-consistent colours. */
enum class StatusChipTone { Neutral, Accent, Muted, Warning }

/**
 * Status label chip for practice task states (due, optional, completed, missed…).
 *
 * Choose [tone] to signal urgency or state without deviating from the palette:
 * - [StatusChipTone.Neutral]  — default, blends with the surface.
 * - [StatusChipTone.Accent]   — subtle primary tint; for "due now / next-up" states.
 * - [StatusChipTone.Muted]    — reduced opacity; for completed or deferred states.
 * - [StatusChipTone.Warning]  — muted rust/rose; for missed or risky states.
 */
@Composable
internal fun StatusChip(
    text: String,
    modifier: Modifier = Modifier,
    tone: StatusChipTone = StatusChipTone.Neutral,
) {
    val cs = MaterialTheme.colorScheme
    val g  = MaterialTheme.glissanki
    val (container, content) = when (tone) {
        StatusChipTone.Neutral -> cs.surfaceVariant          to cs.onSurfaceVariant
        StatusChipTone.Accent  -> cs.primaryContainer        to cs.onPrimaryContainer
        StatusChipTone.Muted   -> cs.surfaceVariant.copy(alpha = 0.55f) to cs.onSurfaceVariant.copy(alpha = 0.60f)
        StatusChipTone.Warning -> g.warningMuted.copy(alpha = 0.16f) to g.warningMuted
    }
    GlissankiChip(
        text           = text,
        modifier       = modifier,
        containerColor = container,
        contentColor   = content,
    )
}

// ─────────────────────────────────────────────────────────────────────────────
// RecitalChip — performance-date countdown badge (M36b)
// ─────────────────────────────────────────────────────────────────────────────

/**
 * "Recital in N days" countdown badge for a song with an upcoming performance date.
 *
 * Only meaningful within [PerformanceRamp.RAMP_WINDOW_DAYS] of the date — callers should not
 * render this chip for a [daysUntil] outside that window. Turns [StatusChipTone.Warning] in the
 * final week ([daysUntil] <= 7) to signal rising urgency, [StatusChipTone.Accent] otherwise.
 */
@Composable
internal fun RecitalChip(daysUntil: Long, modifier: Modifier = Modifier) {
    val text = if (daysUntil <= 0L) {
        stringResource(R.string.recital_today)
    } else {
        pluralStringResource(R.plurals.recital_in_days, daysUntil.toInt(), daysUntil.toInt())
    }
    StatusChip(
        text     = text,
        modifier = modifier,
        tone     = if (daysUntil <= 7L) StatusChipTone.Warning else StatusChipTone.Accent,
    )
}
