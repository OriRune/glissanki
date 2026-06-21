package com.glissanki.ui.screens.timer

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier

/**
 * Timer screen — Milestone 1 placeholder.
 *
 * Full implementation: Milestones 12–13 (Timer + Background Timer).
 */
@Composable
fun TimerScreen() {
    Box(
        modifier = Modifier.fillMaxSize(),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = "Timer",
            style = MaterialTheme.typography.headlineMedium,
        )
    }
}
