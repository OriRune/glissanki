package com.glissanki.domain.repository

import com.glissanki.domain.model.Song

/**
 * Role interface exposing exactly the [Song] operations [com.glissanki.domain.usecase.
 * CompletePracticeSessionUseCase] and [com.glissanki.domain.usecase.RecalculateTodayScheduleUseCase]
 * need (M30, report §6) — sized to those callers, not the full surface of
 * [com.glissanki.data.repository.SongRepository], which implements this interface alongside its
 * other members used directly by ViewModels.
 */
interface SongRepository {
    suspend fun getSong(id: String): Song?
    suspend fun updateSong(song: Song)
    suspend fun getActiveSongs(): List<Song>
}
