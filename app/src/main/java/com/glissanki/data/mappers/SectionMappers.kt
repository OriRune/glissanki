package com.glissanki.data.mappers

import com.glissanki.data.db.entities.SectionEntity
import com.glissanki.domain.model.MasteryLevel
import com.glissanki.domain.model.Section
import java.time.Instant

/** Maps a [SectionEntity] (Room row) to the [Section] domain model. */
fun SectionEntity.toDomain(): Section = Section(
    id = id,
    songId = songId,
    name = name,
    masteryLevel = MasteryLevel.fromLevel(masteryLevel),
    displayOrder = displayOrder,
    isRetired = retiredAt != null,
    createdAt = Instant.ofEpochMilli(createdAt),
    updatedAt = Instant.ofEpochMilli(updatedAt),
    targetTempoBpm = targetTempoBpm,
)

/**
 * Maps a [Section] domain model back to a [SectionEntity] for Room persistence. [Section.isRetired]
 * is a derived flag; when true this stamps [updatedAt] as the retirement instant since the domain
 * model doesn't carry the original timestamp. [com.glissanki.data.repository.SectionRepository]'s
 * actual retire/restore writes go through the Room entity directly (`.copy(retiredAt = ...)`)
 * rather than this generic mapper, so this reconstruction only matters for tests/fixtures.
 */
fun Section.toEntity(): SectionEntity = SectionEntity(
    id = id,
    songId = songId,
    name = name,
    masteryLevel = masteryLevel.level,
    displayOrder = displayOrder,
    retiredAt = if (isRetired) updatedAt.toEpochMilli() else null,
    createdAt = createdAt.toEpochMilli(),
    updatedAt = updatedAt.toEpochMilli(),
    targetTempoBpm = targetTempoBpm,
)
