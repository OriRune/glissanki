package com.glissanki.ui.screens.scheduling

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.glissanki.data.repository.PracticeLogRepository
import com.glissanki.data.repository.ScheduleRepository
import com.glissanki.data.repository.SectionRepository
import com.glissanki.data.repository.SetlistRepository
import com.glissanki.data.repository.SongRepository
import com.glissanki.data.settings.SettingsRepository
import com.glissanki.domain.model.PracticeLog
import com.glissanki.domain.model.Section
import com.glissanki.domain.model.Settings
import com.glissanki.domain.model.Song
import com.glissanki.domain.scheduler.ForecastDay
import com.glissanki.domain.scheduler.PerformanceRamp
import com.glissanki.domain.scheduler.PracticeScheduler
import com.glissanki.domain.scheduler.SchedulerInput
import com.glissanki.ui.util.glissankiViewModelFactory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import java.time.LocalDate

/**
 * ViewModel for the Scheduling screen.
 *
 * Runs a 28-day forecast starting from [today] and re-runs it whenever songs, logs, settings, or
 * dated-setlist membership (M36a) change. The forecast is computed on [Dispatchers.Default] via
 * [flatMapLatest] so UI always sees the latest result without stale intermediate states.
 *
 * [today] is fixed at construction time — same convention as [TodayViewModel].
 */
@OptIn(ExperimentalCoroutinesApi::class)
class SchedulingViewModel(
    private val scheduleRepository: ScheduleRepository,
    private val practiceLogRepository: PracticeLogRepository,
    private val songRepository: SongRepository,
    private val settingsRepository: SettingsRepository,
    private val practiceScheduler: PracticeScheduler,
    private val setlistRepository: SetlistRepository,
    private val sectionRepository: SectionRepository,
) : ViewModel() {

    val today: LocalDate = LocalDate.now()

    /** All songs indexed by id — used to resolve song titles in the forecast rows. */
    val songsById: StateFlow<Map<String, Song>> = combine(
        songRepository.observeActiveSongs,
        songRepository.observeRetiredSongs,
    ) { active, retired ->
        (active + retired).associateBy { it.id }
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = emptyMap(),
    )

    /**
     * 28-day forecast starting from [today].
     *
     * Re-computed whenever active songs, practice logs, or settings change. Starts as `null`
     * (loading) and transitions to 28 [ForecastDay] items once the first emission arrives.
     * An empty list here would mean 0 practice/vacation days, which the scheduler won't emit.
     */
    val forecast: StateFlow<List<ForecastDay>?> = combine(
        songRepository.observeActiveSongs,
        practiceLogRepository.observeAllLogs,
        settingsRepository.settings,
        setlistRepository.observeUpcomingPerformanceDateRows(),
        sectionRepository.observeActiveSectionsBySong(),
    ) { songs, logs, settings, performanceDateRows, sectionsBySong ->
        SchedulingInputSnapshot(songs, logs, settings, performanceDateRows, sectionsBySong)
    }.flatMapLatest { (songs, logs, settings, performanceDateRows, sectionsBySong) ->
        flow {
            val tasks = scheduleRepository.getAllTasks()
            val input = SchedulerInput(
                activeSongs = songs,
                practiceLogs = logs,
                existingTasks = tasks,
                settings = settings,
                today = today,
                performanceDates = PerformanceRamp.nearestUpcomingBySong(performanceDateRows, today),
                sectionsBySong = sectionsBySong,
            )
            emit(practiceScheduler.generateForecast(input, today, 28))
        }.flowOn(Dispatchers.Default)
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = null,
    )

    /**
     * Nearest upcoming performance date per song (M36b) — the same reduction [forecast] applies
     * for the ramp, surfaced separately so [SchedulingScreen] can render "Recital in N days" chips
     * without threading a date through [ScheduledSessionDraft]/[ForecastDay].
     */
    val performanceDatesBySong: StateFlow<Map<String, LocalDate>> =
        setlistRepository.observeUpcomingPerformanceDateRows()
            .map { rows -> PerformanceRamp.nearestUpcomingBySong(rows, today) }
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(5_000),
                initialValue = emptyMap(),
            )

    /**
     * Active sections per song (M37b), for [SchedulingScreen] to resolve a section-targeted
     * allocation's name — surfaced separately, same rationale as [performanceDatesBySong].
     */
    val sectionsBySong: StateFlow<Map<String, List<Section>>> = sectionRepository.observeActiveSectionsBySong()
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000),
            initialValue = emptyMap(),
        )

    /** Bundles the [combine]d flows above so [flatMapLatest] can destructure a single value. */
    private data class SchedulingInputSnapshot(
        val songs: List<Song>,
        val logs: List<PracticeLog>,
        val settings: Settings,
        val performanceDateRows: List<Pair<String, LocalDate>>,
        val sectionsBySong: Map<String, List<Section>>,
    )

    companion object {
        val Factory: ViewModelProvider.Factory = glissankiViewModelFactory { app ->
            SchedulingViewModel(
                scheduleRepository = app.container.scheduleRepository,
                practiceLogRepository = app.container.practiceLogRepository,
                songRepository = app.container.songRepository,
                settingsRepository = app.container.settingsRepository,
                practiceScheduler = app.container.practiceScheduler,
                setlistRepository = app.container.setlistRepository,
                sectionRepository = app.container.sectionRepository,
            )
        }
    }
}
