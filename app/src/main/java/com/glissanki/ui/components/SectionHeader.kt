package com.glissanki.ui.components

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.layout.padding

/**
 * Standard section header used across all screens.
 *
 * Renders [title] in [MaterialTheme.typography.titleSmall] with the
 * primary color and 16dp horizontal / 8dp vertical padding. Identical to
 * the private `SectionHeader` that was previously duplicated in
 * RepertoireScreen, TodayScreen, SongDetailScreen, and SettingsScreen.
 */
@Composable
internal fun SectionHeader(
    title: String,
    modifier: Modifier = Modifier,
) {
    Text(
        text = title,
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.primary,
        modifier = modifier.padding(horizontal = 16.dp, vertical = 8.dp),
    )
}
