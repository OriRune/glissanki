package com.glissanki.ui.screens.today

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier

/**
 * Today's Practice screen — Milestone 1 placeholder.
 *
 * Full implementation: Milestone 9 (Today Screen).
 */
@Composable
fun TodayScreen() {
    Box(
        modifier = Modifier.fillMaxSize(),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = "Today's Practice",
            style = MaterialTheme.typography.headlineMedium,
        )
    }
}
