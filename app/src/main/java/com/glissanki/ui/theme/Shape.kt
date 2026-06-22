package com.glissanki.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Shapes
import androidx.compose.ui.unit.dp

/**
 * Glissanki shape scale.
 *
 * Centralises corner-radius tokens so they can be tuned in one place.
 * These match Material 3 defaults but are defined explicitly so future
 * polish passes can adjust them without hunting through composables.
 *
 * Passed into [MaterialTheme] in [GlissankiTheme].
 */
val GlissankiShapes = Shapes(
    extraSmall = RoundedCornerShape(4.dp),
    small      = RoundedCornerShape(8.dp),
    medium     = RoundedCornerShape(12.dp),
    large      = RoundedCornerShape(16.dp),
    extraLarge = RoundedCornerShape(28.dp),
)
