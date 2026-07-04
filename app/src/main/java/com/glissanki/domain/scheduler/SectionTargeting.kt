package com.glissanki.domain.scheduler

import com.glissanki.domain.model.Section
import com.glissanki.domain.model.Song

/**
 * Pure weak-section selection for a song's practice slot during acquisition (M37b — spec
 * §Milestone 37 task 2). Shared by [BasicPracticeScheduler] and [AdaptivePracticeScheduler]
 * (their session-layout halves are otherwise byte-identical) so the split algorithm lives in
 * exactly one place.
 *
 * Design constraints (matching [PerformanceRamp]/[StabilityUpdate]): pure domain logic, no
 * Android/Room/Compose imports, no wall-clock calls, fully deterministic.
 */
object SectionTargeting {
    /** A song's own mastery level must be at or below this to be in "acquisition". */
    const val ACQUISITION_MAX_LEVEL = 4

    /**
     * Selects which of [song]'s active [sections] should be named inside a [totalMinutes] slot.
     *
     * Returns `emptyList()` — meaning "fall back to the existing whole-song allocation,
     * unchanged" — when [song]'s own [Song.masteryLevel] is above [ACQUISITION_MAX_LEVEL] (a song
     * schedules whole-piece run-throughs once it's past acquisition, regardless of any section's
     * own level) or [sections] is empty (a song with no active sections is byte-for-byte
     * unaffected, M37's own acceptance criterion).
     *
     * Otherwise: finds the single lowest [Section.masteryLevel] among [sections], and every
     * section at exactly that level splits [totalMinutes] evenly (integer division; any remainder
     * minute goes to the earlier sections by [Section.displayOrder], for determinism). Sections
     * above that minimum get nothing in this slot — e.g. a song with sections at L2/L2/L5 splits
     * the slot between the two L2 sections; the L5 section is untouched this session.
     */
    fun selectSectionAllocations(
        song: Song,
        sections: List<Section>,
        totalMinutes: Int,
    ): List<SessionSongAllocation> {
        if (song.masteryLevel.level > ACQUISITION_MAX_LEVEL || sections.isEmpty()) return emptyList()

        val minLevel = sections.minOf { it.masteryLevel.level }
        val weakest = sections.filter { it.masteryLevel.level == minLevel }.sortedBy { it.displayOrder }
        val base = totalMinutes / weakest.size
        val remainder = totalMinutes % weakest.size
        return weakest.mapIndexed { index, section ->
            SessionSongAllocation(
                songId = song.id,
                allocatedMinutes = base + if (index < remainder) 1 else 0,
                displayOrder = index,
                sectionId = section.id,
            )
        }
    }
}
