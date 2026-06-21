package com.glissanki.ui.screens.scheduling

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier

/**
 * Scheduling / 4-week forecast screen — Milestone 1 placeholder.
 *
 * Full implementation: Milestone 14 (Scheduling Screen).
 */
@Composable
fun SchedulingScreen() {
    Box(
        modifier = Modifier.fillMaxSize(),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = "Schedule",
            style = MaterialTheme.typography.headlineMedium,
        )
    }
}
