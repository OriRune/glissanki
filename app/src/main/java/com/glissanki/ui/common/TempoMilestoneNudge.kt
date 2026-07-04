package com.glissanki.ui.common

import com.glissanki.data.repository.SectionRepository
import com.glissanki.data.repository.SongRepository
import com.glissanki.domain.model.MasteryLevel
import com.glissanki.domain.model.Section
import com.glissanki.domain.model.Song
import com.glissanki.domain.usecase.TempoMilestoneCrossing

/**
 * Shared helpers for the M38 "tempo-milestone nudge" — a suggest-never-auto-apply snackbar shown
 * after [com.glissanki.domain.usecase.CompletePracticeSessionUseCase.completeScheduled] reports a
 * [TempoMilestoneCrossing]. Used identically by
 * [com.glissanki.ui.screens.today.TodayViewModel] (Today-tab scheduled completions) and
 * [com.glissanki.ui.screens.timer.TimerController] (Timer-tab scheduled completions) — both call
 * the same use case and need the same label-resolution + apply-on-tap logic, so it's factored out
 * here rather than duplicated in both.
 */

/**
 * Resolves a human-readable label for [crossing] for the snackbar message — the song's title, or
 * "Title (Section)" when section-targeted. Returns null if the song can no longer be resolved
 * (e.g. deleted between completion and this lookup) — callers should skip showing the snackbar
 * entirely in that case rather than show a broken message. Falls back to the bare song title if a
 * section-targeted crossing's section can't be resolved for the same reason.
 */
fun resolveTempoMilestoneLabel(
    crossing: TempoMilestoneCrossing,
    songsById: Map<String, Song>,
    sectionsBySong: Map<String, List<Section>>,
): String? {
    val song = songsById[crossing.songId] ?: return null
    val sectionId = crossing.sectionId ?: return song.title
    val sectionName = sectionsBySong[crossing.songId]?.firstOrNull { it.id == sectionId }?.name
        ?: return song.title
    return "${song.title} ($sectionName)"
}

/**
 * Applies the mastery bump the snackbar suggested. Called ONLY when the user taps the snackbar's
 * action button — never automatically; that's the entire point of a suggestion (see
 * [TempoMilestoneCrossing]'s kdoc). Song-targeted crossings go through
 * [SongRepository.updateSong] (records a MANUAL_SONG_DETAIL_CHANGE mastery-history entry, same as
 * a manual Song Detail edit); section-targeted crossings go through
 * [SectionRepository.setSectionMastery] (sections have no history table, per M37c). A null
 * [sectionRepository] (predates sections, mirrors [CompletePracticeSessionUseCase]'s own nullable
 * precedent) silently no-ops a section-targeted crossing rather than crashing.
 */
suspend fun applyTempoMilestoneCrossing(
    crossing: TempoMilestoneCrossing,
    songRepository: SongRepository,
    sectionRepository: SectionRepository?,
) {
    val sectionId = crossing.sectionId
    if (sectionId != null) {
        sectionRepository?.setSectionMastery(sectionId, MasteryLevel.AT_TEMPO_WITH_REFERENCE)
    } else {
        val song = songRepository.getSong(crossing.songId) ?: return
        songRepository.updateSong(song.copy(masteryLevel = MasteryLevel.AT_TEMPO_WITH_REFERENCE))
    }
}
