package com.glissanki.ui.components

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
 * @param title        Short dialog title ("Delete song?", "Retire song?").
 * @param body         Optional supporting text explaining what will happen.
 * @param confirmLabel Label on the confirm button. Defaults to "Confirm".
 * @param dismissLabel Label on the dismiss button. Defaults to "Cancel".
 * @param destructive  When true, the confirm button is rendered in the muted rust/rose
 *                     [warningMuted] color to signal that the action cannot be undone,
 *                     while remaining visually compatible with the active palette.
 * @param onConfirm    Called when the user confirms.
 * @param onDismiss    Called when the user cancels or dismisses the dialog.
 */
@Composable
internal fun ConfirmDialog(
    title: String,
    body: String? = null,
    confirmLabel: String = stringResource(R.string.common_confirm),
    dismissLabel: String = stringResource(R.string.common_cancel),
    destructive: Boolean = false,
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
            TextButton(onClick = onDismiss) { Text(dismissLabel) }
        },
    )
}
