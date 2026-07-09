package com.glissanki.domain.model

import kotlinx.serialization.Serializable

/**
 * A single user-added reference link on a [Song] (M35b) — e.g. a performance video, a score, or
 * a tutorial. [label] is optional (blank falls back to displaying [url] itself); [url] is required.
 *
 * `@Serializable` because this type is round-tripped both by [com.glissanki.data.db.Converters]
 * (JSON-encoded into a single Room column) and by the backup layer's
 * [com.glissanki.domain.backup.BackupReferenceLink] mapping.
 */
@Serializable
data class ReferenceLink(
    val label: String = "",
    val url: String,
)
