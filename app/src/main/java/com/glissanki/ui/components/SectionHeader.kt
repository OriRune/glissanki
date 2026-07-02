package com.glissanki.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Bookmark
import androidx.compose.material.icons.outlined.MusicNote
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.glissanki.ui.theme.Spacing

/** Optional small motif shown to the right of a [SectionHeader] title. */
enum class SectionMotif {
    /** No icon; only the accent line is shown (default). */
    None,
    /** Small music note icon — use for practice / musical content headers. */
    MusicNote,
    /** Small bookmark icon — use for history / ledger / reference headers. */
    Bookmark,
}

/**
 * Standard section header used across all screens.
 *
 * Renders [title] in [MaterialTheme.typography.titleSmall] with the primary color,
 * prefixed by a slim warm accent bar that gives each section a subtle
 * journal-edge marker. An optional trailing [motif] icon adds musical character
 * without clutter; leave it at [SectionMotif.None] (the default) for plain headers.
 *
 * All call sites that previously used a parameter-less `SectionHeader("title")` continue
 * to work unchanged — the motif and icon are purely additive.
 */
@Composable
internal fun SectionHeader(
    title: String,
    modifier: Modifier = Modifier,
    motif: SectionMotif = SectionMotif.None,
) {
    Row(
        modifier = modifier
            .padding(horizontal = Spacing.screenHorizontal, vertical = Spacing.s),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // Slim vertical accent bar — quiet journal edge mark
        Box(
            modifier = Modifier
                .size(width = 3.dp, height = 14.dp)
                .background(
                    color = MaterialTheme.colorScheme.primary.copy(alpha = 0.38f),
                    shape = RoundedCornerShape(2.dp),
                ),
        )

        Spacer(modifier = Modifier.width(Spacing.s))

        Text(
            text     = title,
            style    = MaterialTheme.typography.titleSmall,
            color    = MaterialTheme.colorScheme.primary,
            modifier = Modifier.weight(1f),
        )

        if (motif != SectionMotif.None) {
            val imageVector = when (motif) {
                SectionMotif.MusicNote -> Icons.Outlined.MusicNote
                SectionMotif.Bookmark  -> Icons.Outlined.Bookmark
                SectionMotif.None      -> null
            }
            if (imageVector != null) {
                Icon(
                    imageVector    = imageVector,
                    contentDescription = null,
                    modifier       = Modifier.size(14.dp),
                    tint           = MaterialTheme.colorScheme.primary.copy(alpha = 0.38f),
                )
            }
        }
    }
}
