package com.glissanki.ui.components

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier

/**
 * Centred loading spinner.
 *
 * Used as the loading branch in the loading / empty / content tri-state pattern:
 * ```
 * when {
 *     items == null -> LoadingState()
 *     items.isEmpty() -> EmptyState(...)
 *     else -> Content(items)
 * }
 * ```
 */
@Composable
internal fun LoadingState(modifier: Modifier = Modifier) {
    Box(
        modifier = modifier.fillMaxSize(),
        contentAlignment = Alignment.Center,
    ) {
        CircularProgressIndicator()
    }
}
