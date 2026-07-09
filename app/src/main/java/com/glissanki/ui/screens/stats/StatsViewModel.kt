package com.glissanki.ui.screens.stats

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.glissanki.data.repository.PracticeLogRepository
import com.glissanki.data.repository.SongRepository
import com.glissanki.data.settings.SettingsRepository
import com.glissanki.domain.model.Song
import com.glissanki.domain.model.SongStatus
import com.glissanki.domain.usecase.DayBucket
import com.glissanki.domain.usecase.InstrumentTotal
import com.glissanki.domain.usecase.MasterySparkline
import com.glissanki.domain.usecase.RestTokenLogic
import com.glissanki.domain.usecase.SongTotal
import com.glissanki.domain.usecase.StatsAggregator
import com.glissanki.domain.usecase.StreakCalculator
import com.glissanki.domain.usecase.WeeklyBucket
import com.glissanki.ui.util.glissankiViewModelFactory
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import java.time.LocalDate

// ─────────────────────────────────────────────────────────────────────────────
// UI state
// ─────────────────────────────────────────────────────────────────────────────

/**
 * Immutable snapshot of everything the Stats screen needs to render.
 *
 * [hasLogs] drives the empty-state gate — false until at least one practice log exists.
 * [weekly] is always exactly 12 entries (zero-filled weeks included) once data arrives.
 * [daily] is always exactly 90 entries (zero-filled days included) once data arrives.
 */
data class StatsUiState(
    val totalMinutes: Int,
    val totalSessions: Int,
    val currentStreak: Int,
    val longestStreak: Int,
    /** Rest tokens available this week (M39 step 2) — 0 or 1, see [RestTokenLogic]. */
    val restTokensAvailable: Int,
    val activeCount: Int,
    val retiredCount: Int,
    val weekly: List<WeeklyBucket>,
    val daily: List<DayBucket>,
    val bySong: List<SongTotal>,
    val byInstrument: List<InstrumentTotal>,
    val mastery: List<MasterySparkline>,
    val retiredSongs: List<Song>,
    val hasLogs: Boolean,
    /** True while the first Flow emission is still in flight — show spinner instead of empty state. */
    val isLoading: Boolean,
) {
    companion object {
        /** Initial value while the first Flow emission is pending. */
        val EMPTY = StatsUiState(
            totalMinutes = 0,
            totalSessions = 0,
            currentStreak = 0,
            longestStreak = 0,
            restTokensAvailable = 0,
            activeCount = 0,
            retiredCount = 0,
            weekly = emptyList(),
            daily = emptyList(),
            bySong = emptyList(),
            byInstrument = emptyList(),
            mastery = emptyList(),
            retiredSongs = emptyList(),
            hasLogs = false,
            isLoading = true,
        )
    }
}

// ─────────────────────────────────────────────────────────────────────────────
// ViewModel
// ─────────────────────────────────────────────────────────────────────────────

/**
 * ViewModel for the Stats screen.
 *
 * Combines [PracticeLogRepository.observeAllLogs], [SongRepository.observeAllSongs],
 * [SongRepository.observeAllMasteryHistory], and [SettingsRepository.settings] into a
 * single [StatsUiState] via pure [StatsAggregator] and [StreakCalculator] calls. All
 * aggregation is in-memory — no additional DAO queries are needed.
 *
 * [today] is fixed at construction time — same convention as [TodayViewModel] and
 * [SchedulingViewModel].
 */
class StatsViewModel(
    private val songRepository: SongRepository,
    private val practiceLogRepository: PracticeLogRepository,
    private val settingsRepository: SettingsRepository,
) : ViewModel() {

    val today: LocalDate = LocalDate.now()

    /**
     * Full stats state, re-computed whenever logs, songs, mastery history, or settings change.
     *
     * Starts as [StatsUiState.EMPTY] (loading) and transitions to real data on first emission.
     * Retired songs are included in aggregates — they contribute to historical totals, the
     * by-song and by-instrument breakdowns, the mastery sparklines, and the retired section.
     */
    val uiState: StateFlow<StatsUiState> = combine(
        practiceLogRepository.observeAllLogs,
        songRepository.observeAllSongs,
        songRepository.observeAllMasteryHistory,
        settingsRepository.settings,
    ) { logs, songs, masteryHistory, settings ->
        val songsById = songs.associateBy { it.id }
        val practicedDates = logs.map { it.practiceDate }.toSet()

        // M39 step 2 (redesigned) — same "displayed streak reads forgivenGapDates straight from
        // settings; separately detect + grant any newly-forgivable gap" pattern as
        // TodayViewModel.streak/restTokensAvailable; see those properties' kdocs for the full
        // rationale (RestTokenLogic's kdoc explains why this must be a durable per-date fact
        // rather than a decaying weekly flag, and why the grant is bounded to the CURRENT week's
        // gap only). The detect-and-grant sequence itself lives in
        // SettingsRepository.grantRestTokenIfEligible — shared with TodayViewModel.streak rather
        // than duplicated here.
        val currentStreak = StreakCalculator.currentStreak(
            practicedDates = practicedDates,
            practiceDays = settings.practiceDays,
            today = today,
            vacationEnabled = settings.vacationModeEnabled,
            vacationStart = settings.vacationStartDate,
            vacationEnd = settings.vacationEndDate,
            forgivenGapDates = settings.restTokenForgivenDates,
        )
        val grantedGap = settingsRepository.grantRestTokenIfEligible(
            practicedDates = practicedDates,
            practiceDays = settings.practiceDays,
            today = today,
            vacationEnabled = settings.vacationModeEnabled,
            vacationStart = settings.vacationStartDate,
            vacationEnd = settings.vacationEndDate,
            existingForgivenDates = settings.restTokenForgivenDates,
        )
        val tokenAvailableForGap = grantedGap != null

        StatsUiState(
            totalMinutes = logs.sumOf { it.durationMinutes },
            totalSessions = logs.size,
            currentStreak = currentStreak,
            restTokensAvailable = if (tokenAvailableForGap) 1 else 0,
            longestStreak = StreakCalculator.longestStreak(
                practicedDates = practicedDates,
                practiceDays = settings.practiceDays,
                today = today,
                vacationEnabled = settings.vacationModeEnabled,
                vacationStart = settings.vacationStartDate,
                vacationEnd = settings.vacationEndDate,
            ),
            activeCount = songs.count { it.status == SongStatus.ACTIVE },
            retiredCount = songs.count { it.status == SongStatus.RETIRED },
            weekly = StatsAggregator.weeklyBuckets(logs, today),
            daily = StatsAggregator.dailyPracticeMinutes(logs, today),
            bySong = StatsAggregator.bySong(logs, songsById),
            byInstrument = StatsAggregator.byInstrument(logs, songsById),
            mastery = StatsAggregator.masterySparklines(masteryHistory, songs),
            retiredSongs = songs.filter { it.status == SongStatus.RETIRED },
            hasLogs = logs.isNotEmpty(),
            isLoading = false,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = StatsUiState.EMPTY,
    )

    companion object {
        val Factory: ViewModelProvider.Factory = glissankiViewModelFactory { app ->
            StatsViewModel(
                songRepository = app.container.songRepository,
                practiceLogRepository = app.container.practiceLogRepository,
                settingsRepository = app.container.settingsRepository,
            )
        }
    }
}
