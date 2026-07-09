package com.glissanki.ui.components

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.core.content.ContextCompat
import com.glissanki.R
import com.glissanki.ui.theme.Spacing

/**
 * Record/Stop/Play/Delete control cluster for one practice-session recording (M40 Step 7 — see
 * the locked decision in `docs/M39_M40_Phases.md`). Shared by [CompletionDialog] (one per song
 * slot) and [EditLogDialog] (one per log).
 *
 * Owns exactly one piece of local state: whether the last Record tap's permission request was
 * denied, shown as a short inline message near the button. This is deliberately plain
 * [remember] rather than caller-owned state (CLAUDE.md §4.1) — it's a transient, disposable UI
 * hint ("you just denied it"), not meaningful data whose loss on rotation would matter; losing it
 * simply means the message disappears, and the user can just tap Record again to see it once
 * more if still denied.
 *
 * The actual start/stop/play/delete side effects are pushed to the caller-supplied callbacks —
 * this composable only decides *when* to invoke [onStartRecording] (after confirming/obtaining
 * the `RECORD_AUDIO` permission), never touching [com.glissanki.media.RecordingManager] directly.
 */
@Composable
internal fun RecordingControlRow(
    isRecording: Boolean,
    hasRecording: Boolean,
    isPlaying: Boolean,
    onStartRecording: () -> Unit,
    onStopRecording: () -> Unit,
    onPlayRecording: () -> Unit,
    onStopPlayback: () -> Unit,
    onDeleteRecording: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    var permissionDenied by remember { mutableStateOf(false) }
    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            permissionDenied = false
            onStartRecording()
        } else {
            permissionDenied = true
        }
    }

    Column(modifier = modifier) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(Spacing.s),
        ) {
            if (isRecording) {
                TextButton(onClick = onStopRecording) {
                    Icon(Icons.Filled.Stop, contentDescription = null)
                    Text(stringResource(R.string.recording_control_stop))
                }
            } else {
                TextButton(
                    onClick = {
                        val granted = ContextCompat.checkSelfPermission(
                            context,
                            Manifest.permission.RECORD_AUDIO,
                        ) == PackageManager.PERMISSION_GRANTED
                        if (granted) {
                            permissionDenied = false
                            onStartRecording()
                        } else {
                            permissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                        }
                    }
                ) {
                    Icon(Icons.Filled.Mic, contentDescription = null)
                    Text(stringResource(R.string.recording_control_record))
                }
            }

            if (hasRecording && !isRecording) {
                TextButton(onClick = { if (isPlaying) onStopPlayback() else onPlayRecording() }) {
                    Icon(
                        imageVector = if (isPlaying) Icons.Filled.Stop else Icons.Filled.PlayArrow,
                        contentDescription = null,
                    )
                    Text(
                        stringResource(
                            if (isPlaying) R.string.recording_control_stop else R.string.recording_control_play
                        )
                    )
                }
                TextButton(
                    onClick = onDeleteRecording,
                    colors = ButtonDefaults.textButtonColors(
                        contentColor = MaterialTheme.colorScheme.error,
                    ),
                ) {
                    Icon(Icons.Filled.Delete, contentDescription = null)
                    Text(stringResource(R.string.recording_control_delete))
                }
            }
        }

        if (permissionDenied) {
            Text(
                text = stringResource(R.string.recording_control_permission_denied),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
            )
        }
    }
}
