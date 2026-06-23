package com.glissanki.ui.screens.scheduling

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.glissanki.GlissankiApplication
import com.glissanki.data.repository.PracticeLogRepository
import com.glissanki.data.repository.ScheduleRepository
import com.glissanki.data.repository.SongRepository
import com.glissanki.data.settings.SettingsRepository
import com.glissanki.domain.model.Song
import com.glissanki.domain.scheduler.ForecastDay
import com.glissanki.domain.scheduler.PracticeScheduler
import com.glissanki.domain.scheduler.SchedulerInput
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn
import java.time.LocalDate

/**
 * ViewModel for the Scheduling screen.
 *
 * Runs a 28-day forecast starting from [today] and re-runs it whenever songs, logs, or settings
 * change. The forecast is computed on [Dispatchers.Default] via [flatMapLatest] so UI always sees
 * the latest result without stale intermediate states.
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
    ) { songs, logs, settings ->
        Triple(songs, logs, settings)
    }.flatMapLatest { (songs, logs, settings) ->
        flow {
            val tasks = scheduleRepository.getAllTasks()
            val input = SchedulerInput(
                activeSongs = songs,
                practiceLogs = logs,
                existingTasks = tasks,
                settings = settings,
                today = today,
            )
            emit(practiceScheduler.generateForecast(input, today, 28))
        }.flowOn(Dispatchers.Default)
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = null,
    )

    companion object {
        val Factory: ViewModelProvider.Factory = viewModelFactory {
            initializer {
                val app = this[APPLICATION_KEY] as GlissankiApplication
                SchedulingViewModel(
                    scheduleRepository = app.container.scheduleRepository,
                    practiceLogRepository = app.container.practiceLogRepository,
                    songRepository = app.container.songRepository,
                    settingsRepository = app.container.settingsRepository,
                    practiceScheduler = app.container.practiceScheduler,
                )
            }
        }
    }
}
