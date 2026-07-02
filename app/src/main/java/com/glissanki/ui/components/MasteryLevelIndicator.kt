package com.glissanki.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.glissanki.domain.model.MasteryIndicatorStyle
import com.glissanki.domain.model.MasteryLevel
import com.glissanki.domain.model.Song
import com.glissanki.ui.theme.Spacing
import kotlin.math.cos
import kotlin.math.sin

// ─────────────────────────────────────────────────────────────────────────────
// CompositionLocal — app-wide style fed from GlissankiApp
// ─────────────────────────────────────────────────────────────────────────────

/**
 * Provides the active [MasteryIndicatorStyle] to the entire composition.
 * Set in [com.glissanki.GlissankiApp] from the live settings flow so every
 * [MasteryLevelDot] updates when the developer switches styles without any
 * call-site changes.
 */
val LocalMasteryIndicatorStyle = compositionLocalOf { MasteryIndicatorStyle.GRADUATED_OPACITY }

// ─────────────────────────────────────────────────────────────────────────────
// Emoji glyph tables — one list per style, easy to swap
// ─────────────────────────────────────────────────────────────────────────────

private val MOON_EMOJI  = listOf("🌑", "🌒", "🌓", "🌔", "🌕", "⭐", "🌟")
private val PLANT_EMOJI = listOf("🌱", "🌿", "🪴", "🌳", "🌸", "🏆", "⭐")
private val HEAT_EMOJI  = listOf("🔴", "🟠", "🟡", "🟢", "🔵", "🟣", "⭐")

/**
 * Returns the emoji glyph for [level] (1–7) in the given emoji [style].
 * Level is clamped so out-of-range values never throw.
 */
internal fun masteryEmoji(style: MasteryIndicatorStyle, level: Int): String {
    val list = when (style) {
        MasteryIndicatorStyle.EMOJI_MOON  -> MOON_EMOJI
        MasteryIndicatorStyle.EMOJI_PLANT -> PLANT_EMOJI
        MasteryIndicatorStyle.EMOJI_HEAT  -> HEAT_EMOJI
        else -> MOON_EMOJI
    }
    return list[level.coerceIn(1, 7) - 1]
}

// ─────────────────────────────────────────────────────────────────────────────
// Color helper — GRADUATED_OPACITY branch
// ─────────────────────────────────────────────────────────────────────────────

/**
 * Returns the mastery indicator color for this level.
 *
 * Uses [MaterialTheme.colorScheme.primary] at a graduated alpha so the dot reads
 * as a "progress fill" that works with all five swappable palettes and Material You.
 * Level 1 (new) is faint; level 7 (maintenance) is full opacity.
 */
@Composable
internal fun MasteryLevel.indicatorColor(): Color {
    val alpha = masteryAlpha(level)
    return MaterialTheme.colorScheme.primary.copy(alpha = alpha)
}

/** Maps a mastery [level] (1–7) to a display alpha in [0.20f, 1.0f]. */
internal fun masteryAlpha(level: Int): Float = when (level) {
    1 -> 0.20f
    2 -> 0.33f
    3 -> 0.47f
    4 -> 0.60f
    5 -> 0.73f
    6 -> 0.87f
    else -> 1.00f
}

// ─────────────────────────────────────────────────────────────────────────────
// MasteryLevelDot — public surface, dispatches by active style
// ─────────────────────────────────────────────────────────────────────────────

/**
 * Renders a mastery-level indicator whose visual style is controlled by
 * [LocalMasteryIndicatorStyle]. All existing call sites need only [level]; the
 * style is resolved internally so switching styles in Developer Tools updates
 * every indicator in the app without touching any call site.
 */
@Composable
internal fun MasteryLevelDot(
    level: MasteryLevel,
    modifier: Modifier = Modifier,
) {
    when (val style = LocalMasteryIndicatorStyle.current) {
        MasteryIndicatorStyle.GRADUATED_OPACITY -> {
            Box(
                modifier = modifier
                    .size(Spacing.s)
                    .clip(CircleShape)
                    .background(level.indicatorColor())
                    .semantics { contentDescription = level.label },
            )
        }
        MasteryIndicatorStyle.EMOJI_MOON,
        MasteryIndicatorStyle.EMOJI_PLANT,
        MasteryIndicatorStyle.EMOJI_HEAT -> {
            Text(
                text = masteryEmoji(style, level.level),
                fontSize = 14.sp,
                modifier = modifier.semantics { contentDescription = level.label },
            )
        }
        MasteryIndicatorStyle.CUSTOM_SHAPES -> {
            MasteryShapeIcon(level = level, modifier = modifier)
        }
    }
}

// ─────────────────────────────────────────────────────────────────────────────
// CUSTOM_SHAPES renderer
// ─────────────────────────────────────────────────────────────────────────────

private val MasteryShapeSize = 18.dp

/**
 * Canvas-drawn mastery indicator with 7 distinct shapes progressing from
 * hollow (new/unfamiliar) to star (mastered):
 *
 *  1. Hollow circle
 *  2. Hollow circle + small center dot
 *  3. Hollow circle + larger center dot
 *  4. Filled circle
 *  5. Filled circle + diamond overlay
 *  6. Filled circle + star overlay
 *  7. Star only
 */
@Composable
private fun MasteryShapeIcon(level: MasteryLevel, modifier: Modifier = Modifier) {
    val primary = MaterialTheme.colorScheme.primary
    val onPrimary = MaterialTheme.colorScheme.onPrimary
    Box(
        modifier = modifier
            .size(MasteryShapeSize)
            .semantics { contentDescription = level.label },
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val cx = size.width / 2f
            val cy = size.height / 2f
            val r = size.minDimension / 2f * 0.82f
            val strokeW = size.minDimension * 0.12f
            when (level.level) {
                1 -> drawCircle(color = primary, radius = r, style = Stroke(width = strokeW))
                2 -> {
                    drawCircle(color = primary, radius = r, style = Stroke(width = strokeW))
                    drawCircle(color = primary, radius = r * 0.22f)
                }
                3 -> {
                    drawCircle(color = primary, radius = r, style = Stroke(width = strokeW))
                    drawCircle(color = primary, radius = r * 0.44f)
                }
                4 -> drawCircle(color = primary, radius = r)
                5 -> {
                    drawCircle(color = primary, radius = r)
                    drawPath(diamondPath(cx, cy, r * 0.52f), color = onPrimary)
                }
                6 -> {
                    drawCircle(color = primary, radius = r)
                    drawPath(starPath(cx, cy, outerR = r * 0.55f, innerR = r * 0.24f), color = onPrimary)
                }
                else -> {
                    drawPath(starPath(cx, cy, outerR = r, innerR = r * 0.42f), color = primary)
                }
            }
        }
    }
}

private fun diamondPath(cx: Float, cy: Float, r: Float): Path = Path().apply {
    moveTo(cx, cy - r)
    lineTo(cx + r * 0.65f, cy)
    lineTo(cx, cy + r)
    lineTo(cx - r * 0.65f, cy)
    close()
}

private fun starPath(cx: Float, cy: Float, outerR: Float, innerR: Float): Path {
    val pts = 5
    val step = (Math.PI / pts).toFloat()
    return Path().apply {
        for (i in 0 until pts * 2) {
            val radius = if (i % 2 == 0) outerR else innerR
            val angle = i * step - (Math.PI / 2).toFloat()
            val x = cx + radius * cos(angle)
            val y = cy + radius * sin(angle)
            if (i == 0) moveTo(x, y) else lineTo(x, y)
        }
        close()
    }
}

// ─────────────────────────────────────────────────────────────────────────────
// Context-aware mastery display components
// ─────────────────────────────────────────────────────────────────────────────

/**
 * Framed mastery chip for detail/dialog contexts.
 *
 * Shows the mastery emoji + level label inside a small warm chip — appropriate
 * for the Song Detail screen header, completion dialogs, and any place where the
 * mastery level deserves more visual weight than a plain emoji in a dense row.
 *
 * Dense-row indicator: use the existing [MasteryLevelDot].
 * Stats / history label: use [MasteryLabel].
 */
@Composable
internal fun MasteryChip(level: MasteryLevel, modifier: Modifier = Modifier) {
    val style = LocalMasteryIndicatorStyle.current
    val emoji = when {
        style == MasteryIndicatorStyle.EMOJI_MOON  ||
        style == MasteryIndicatorStyle.EMOJI_PLANT ||
        style == MasteryIndicatorStyle.EMOJI_HEAT  -> masteryEmoji(style, level.level)
        else -> masteryEmoji(MasteryIndicatorStyle.EMOJI_MOON, level.level)
    }
    GlissankiChip(
        text     = "$emoji ${level.label}",
        modifier = modifier,
    )
}

/**
 * Inline emoji + text label for stats/history contexts.
 *
 * Shows the mastery moon/emoji alongside the level's human-readable label.
 * Suitable for history lists, sparkline legends, and stats rows where a little
 * more context than a bare emoji is helpful.
 */
@Composable
internal fun MasteryLabel(
    level: MasteryLevel,
    modifier: Modifier = Modifier,
) {
    val style = LocalMasteryIndicatorStyle.current
    val emoji = when {
        style == MasteryIndicatorStyle.EMOJI_MOON  ||
        style == MasteryIndicatorStyle.EMOJI_PLANT ||
        style == MasteryIndicatorStyle.EMOJI_HEAT  -> masteryEmoji(style, level.level)
        else -> masteryEmoji(MasteryIndicatorStyle.EMOJI_MOON, level.level)
    }
    Text(
        text     = "$emoji ${level.label}",
        style    = MaterialTheme.typography.bodySmall,
        color    = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = modifier,
    )
}

// ─────────────────────────────────────────────────────────────────────────────
// Pure helper
// ─────────────────────────────────────────────────────────────────────────────

/**
 * Returns the lowest [MasteryLevel] in this list of songs, or null if empty.
 * Used by multi-song Today rows to show a single "worst-case" indicator.
 */
internal fun List<Song>.aggregateMasteryLevel(): MasteryLevel? =
    minByOrNull { it.masteryLevel.level }?.masteryLevel
