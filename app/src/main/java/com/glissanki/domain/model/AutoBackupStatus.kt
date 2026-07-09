package com.glissanki.domain.model

import java.time.Instant

/**
 * Outcome of the most recent [com.glissanki.work.AutoBackupWorker] run (M40 step 4), surfaced
 * directly in the Settings screen's "Auto-backup" subsection.
 *
 * There is no app-wide toast/notification system in this app to reuse for a silent background
 * failure (folder deleted, permission revoked, write error) — the spec's locked design decision
 * is that this is a piece of read state shown directly in Settings, not a transient notification.
 * See `docs/M39_M40_Phases.md`'s "Locked design decisions" §5.
 */
data class AutoBackupStatus(
    val succeeded: Boolean,
    val timestamp: Instant,
    /** Short human-readable failure reason (e.g. an exception message). Always null when [succeeded]. */
    val reason: String? = null,
)
