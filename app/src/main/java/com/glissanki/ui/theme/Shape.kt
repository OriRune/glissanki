package com.glissanki.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Shapes
import androidx.compose.ui.unit.dp

/**
 * Glissanki shape scale.
 *
 * Centralises corner-radius tokens so they can be tuned in one place.
 * Shapes are slightly softened compared to M3 defaults to feel paper-like
 * without becoming playful or bubbly.
 *
 * | Token      | Radius | Typical use                          |
 * |------------|--------|--------------------------------------|
 * | extraSmall |  4 dp  | Small chips, trailing icons          |
 * | small      |  8 dp  | Small controls, compact chips        |
 * | medium     | 16 dp  | Standard cards, dialogs              |
 * | large      | 20 dp  | Elevated / focus cards, sheets       |
 * | extraLarge | 24 dp  | Large panels (pill handled per-site) |
 *
 * Passed into [MaterialTheme] in [GlissankiTheme].
 */
val GlissankiShapes = Shapes(
    extraSmall = RoundedCornerShape(4.dp),
    small      = RoundedCornerShape(8.dp),
    medium     = RoundedCornerShape(16.dp),
    large      = RoundedCornerShape(20.dp),
    extraLarge = RoundedCornerShape(24.dp),
)
