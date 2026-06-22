package com.glissanki.ui.theme

import androidx.compose.ui.unit.dp

/**
 * Glissanki spacing / dimension tokens.
 *
 * Use these named constants rather than ad-hoc `.dp` literals so that layout
 * density and whitespace can be adjusted from one place.
 *
 * Convention:
 *   xs  =  4.dp   micro gaps, chip/icon padding
 *   s   =  8.dp   between related items within a row/section
 *   m   = 12.dp   between loosely related items
 *   l   = 16.dp   screen horizontal padding, between sections
 *   xl  = 24.dp   between major sections, bottom clearance
 *   xxl = 32.dp   empty-state padding, hero spacing
 */
object Spacing {
    val xs  =  4.dp
    val s   =  8.dp
    val m   = 12.dp
    val l   = 16.dp
    val xl  = 24.dp
    val xxl = 32.dp

    /** Horizontal padding applied to all full-width screen content. */
    val screenHorizontal = l

    /** Standard width for the value column in stepper/value rows. */
    val controlWidth = 72.dp

    /** Vertical padding above/below section dividers. */
    val dividerVertical = xs

    /** Vertical padding inside a settings row (top + bottom). */
    val rowVertical = xs

    /** Vertical padding inside a tappable action row. */
    val actionRowVertical = m
}
