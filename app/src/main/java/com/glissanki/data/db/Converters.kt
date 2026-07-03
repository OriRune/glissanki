package com.glissanki.data.db

import androidx.room.TypeConverter
import com.glissanki.domain.model.ReferenceLink
import kotlinx.serialization.json.Json

/**
 * Room [androidx.room.TypeConverters] for [GlissankiDatabase] — the app's first, introduced in
 * M35b for [ReferenceLink].
 *
 * A [List] of [ReferenceLink] is persisted as one `TEXT` column holding a JSON array, matching
 * how [com.glissanki.domain.backup.BackupRepository] already serializes structured data — rather
 * than a join table, since reference links have no independent identity outside their song.
 */
class Converters {

    private val json = Json { ignoreUnknownKeys = true }

    @TypeConverter
    fun fromReferenceLinks(links: List<ReferenceLink>): String = json.encodeToString(links)

    @TypeConverter
    fun toReferenceLinks(value: String): List<ReferenceLink> =
        if (value.isBlank()) emptyList() else runCatching { json.decodeFromString<List<ReferenceLink>>(value) }
            .getOrDefault(emptyList())
}
