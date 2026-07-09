package com.glissanki.data.repository

import com.glissanki.data.db.dao.SongSchedulingStateDao
import com.glissanki.data.mappers.toDomain
import com.glissanki.domain.model.SongSchedulingState
import com.glissanki.domain.repository.SongSchedulingStateRepository as DomainSongSchedulingStateRepository

/**
 * Read-side access to per-song adaptive-scheduling state (M33).
 *
 * Writes happen inside [com.glissanki.data.repository.PracticeLogRepository.createPracticeLog]'s
 * transaction (one state update per logged session) — this repository only reads, for
 * [com.glissanki.domain.usecase.RecalculateTodayScheduleUseCase] and
 * [DeveloperRepository] to assemble a [com.glissanki.domain.scheduler.SchedulerInput].
 */
class SongSchedulingStateRepository(
    private val songSchedulingStateDao: SongSchedulingStateDao,
) : DomainSongSchedulingStateRepository {
    override suspend fun getAll(): Map<String, SongSchedulingState> =
        songSchedulingStateDao.getAll().associate { it.songId to it.toDomain() }
}
