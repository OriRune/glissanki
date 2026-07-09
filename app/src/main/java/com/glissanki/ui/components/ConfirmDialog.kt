package com.glissanki.ui.components

import androidx.compose.foundation.layout.Row
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.glissanki.R
import com.glissanki.ui.theme.glissanki

/**
 * Generic confirmation dialog.
 *
 * Used for any action that requires explicit user confirmation before
 * proceeding — typically destructive operations such as delete or retire.
 *
 * @param title          Short dialog title ("Delete song?", "Retire song?").
 * @param body           Optional supporting text explaining what will happen.
 * @param confirmLabel   Label on the confirm button. Defaults to "Confirm".
 * @param dismissLabel   Label on the dismiss button. Defaults to "Cancel".
 * @param destructive    When true, the confirm button is rendered in the muted rust/rose
 *                       [warningMuted] color to signal that the action cannot be undone,
 *                       while remaining visually compatible with the active palette.
 * @param secondaryLabel Optional label for a third, non-destructive action button (M40 Step 6 —
 *                       e.g. backup import's "Merge" alongside "Import"/"Cancel"). When null (the
 *                       default), only the confirm/dismiss pair is shown, matching every other
 *                       caller's existing 2-button layout unchanged.
 * @param onSecondary    Called when the user picks [secondaryLabel]'s action. Must be non-null
 *                       when [secondaryLabel] is non-null.
 * @param onConfirm      Called when the user confirms.
 * @param onDismiss      Called when the user cancels or dismisses the dialog.
 */
@Composable
internal fun ConfirmDialog(
    title: String,
    body: String? = null,
    confirmLabel: String = stringResource(R.string.common_confirm),
    dismissLabel: String = stringResource(R.string.common_cancel),
    destructive: Boolean = false,
    secondaryLabel: String? = null,
    onSecondary: (() -> Unit)? = null,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = if (body != null) ({ Text(body) }) else null,
        confirmButton = {
            TextButton(onClick = onConfirm) {
                Text(
                    text  = confirmLabel,
                    color = if (destructive) MaterialTheme.glissanki.warningMuted
                            else MaterialTheme.colorScheme.primary,
                )
            }
        },
        dismissButton = {
            // Compose Material3's AlertDialog has no distinct "neutral button" slot, so a third
            // action (M40 Step 6) is rendered as a second TextButton inside this slot, alongside
            // the actual dismiss/cancel button — a common M3 pattern for a 3-button dialog.
            Row {
                if (secondaryLabel != null && onSecondary != null) {
                    TextButton(onClick = onSecondary) { Text(secondaryLabel) }
                }
                TextButton(onClick = onDismiss) { Text(dismissLabel) }
            }
        },
    )
}
