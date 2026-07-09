package com.glissanki.domain.model

import java.time.DayOfWeek
import java.time.LocalDate

/**
 * Fallback palette id used by [Settings.DEFAULT] (M30, report §6 — domain must not import
 * `ui.theme`). Must match [com.glissanki.ui.theme.DEFAULT_PALETTE_ID]'s value; kept as an
 * independent literal here rather than an import, since palette identity is a UI/theme-catalog
 * concept that domain only needs a stable default string for.
 */
private const val FALLBACK_PALETTE_ID = "parchment_journal"

/**
 * Immutable snapshot of all app settings.
 *
 * Sourced from DataStore via SettingsRepository. The repository maps raw
 * DataStore key/value pairs to this domain type and applies defaults for any
 * missing keys, so consumers always receive a fully-populated Settings object.
 *
 * @param practiceDays       Days of the week the user wants to practice.
 *                           Defaults to all 7 days.
 * @param sessionLengthMinutes Target session length in minutes. Default 25.
 * @param maxSessionsPerDay  Max practice sessions to schedule per day. Default 1.
 * @param notificationsEnabled Whether daily reminder notifications are active.
 * @param notificationHour   Hour of day for the reminder (24-hour, 0–23). Default 18.
 * @param notificationMinute Minute for the reminder (0–59). Default 0.
 * @param themeMode          App appearance mode. Default [ThemeMode.SYSTEM].
 * @param paletteId          Id of the active color palette. Default matches
 *                           [com.glissanki.ui.theme.DEFAULT_PALETTE_ID].
 * @param vacationModeEnabled Whether vacation mode is active (suppresses scheduling).
 * @param vacationStartDate  Inclusive vacation window start, or null.
 * @param vacationEndDate    Inclusive vacation window end, or null.
 * @param onboardingComplete Whether the user has completed the onboarding flow.
 * @param developerModeEnabled Whether developer tools are accessible.
 * @param debugLoggingEnabled  Whether verbose debug logging is emitted to Logcat.
 * @param repertoireSortMode      How the active-songs list is organised on the Repertoire screen.
 * @param masteryIndicatorStyle   Visual style of mastery-level indicators (developer comparison).
 * @param optionalReviewsEnabled  Whether the scheduler auto-fills empty slots with not-due songs
 *                                as optional reviews. Default true; users can turn this off.
 * @param userInstruments         Instruments the user plays, persisted from onboarding and used
 *                                to seed the instrument dropdown in song entry.
 * @param schedulerEngine         Which [com.glissanki.domain.scheduler.PracticeScheduler]
 *                                implementation is live (M33). Selectable in Developer Mode to
 *                                A/B the adaptive engine against the original. Default [SchedulerEngine.ADAPTIVE].
 * @param dailyTimeBudgetMinutes  Total minutes of due-song practice the scheduler packs into a
 *                                single day (M34), by priority. Default 25 = the pre-M34
 *                                `maxSessionsPerDay(1) × sessionLengthMinutes(25)`, so upgrading
 *                                installs see no behavior change until the user adjusts it.
 *                                `maxSessionsPerDay` remains a secondary cap.
 * @param restTokenForgivenDates The set of calendar dates permanently forgiven by a spent "rest
 *                                token" (M39 step 2, redesigned — see
 *                                [com.glissanki.domain.usecase.RestTokenLogic]'s kdoc for why this
 *                                must be a durable per-date fact rather than a decaying weekly
 *                                flag). [com.glissanki.domain.usecase.StreakCalculator.currentStreak]
 *                                treats any date in this set as neutral (never streak-breaking)
 *                                when walking backward; grows by one entry per week a token is
 *                                actually spent, via
 *                                [com.glissanki.data.settings.SettingsRepository.addRestTokenForgivenDate].
 *                                Device-local like [onboardingComplete], so it is deliberately
 *                                excluded from backup restore.
 */
data class Settings(
    val practiceDays: Set<DayOfWeek>,
    val sessionLengthMinutes: Int,
    val maxSessionsPerDay: Int,
    val notificationsEnabled: Boolean,
    val notificationHour: Int,
    val notificationMinute: Int,
    val themeMode: ThemeMode,
    val paletteId: String,
    val vacationModeEnabled: Boolean,
    val vacationStartDate: LocalDate?,
    val vacationEndDate: LocalDate?,
    val onboardingComplete: Boolean,
    val developerModeEnabled: Boolean,
    val debugLoggingEnabled: Boolean,
    val repertoireSortMode: RepertoireSortMode,
    val masteryIndicatorStyle: MasteryIndicatorStyle,
    val optionalReviewsEnabled: Boolean,
    val userInstruments: List<String>,
    val schedulerEngine: SchedulerEngine = SchedulerEngine.ADAPTIVE,
    val dailyTimeBudgetMinutes: Int = 25,
    val restTokenForgivenDates: Set<LocalDate> = emptySet(),
) {
    companion object {
        /** Stepper bounds for [dailyTimeBudgetMinutes] (M34), mirroring the session-length/max-sessions steppers. */
        const val MIN_DAILY_TIME_BUDGET_MINUTES = 5
        const val MAX_DAILY_TIME_BUDGET_MINUTES = 600
        const val DAILY_TIME_BUDGET_STEP_MINUTES = 5

        /** Sentinel used as the initial / placeholder value before DataStore emits. */
        val DEFAULT = Settings(
            practiceDays = DayOfWeek.entries.toSet(),
            sessionLengthMinutes = 25,
            maxSessionsPerDay = 1,
            notificationsEnabled = false,
            notificationHour = 18,
            notificationMinute = 0,
            themeMode = ThemeMode.SYSTEM,
            paletteId = FALLBACK_PALETTE_ID,
            vacationModeEnabled = false,
            vacationStartDate = null,
            vacationEndDate = null,
            onboardingComplete = false,
            developerModeEnabled = false,
            debugLoggingEnabled = false,
            repertoireSortMode = RepertoireSortMode.ALPHABETICAL,
            masteryIndicatorStyle = MasteryIndicatorStyle.GRADUATED_OPACITY,
            optionalReviewsEnabled = true,
            userInstruments = emptyList(),
            schedulerEngine = SchedulerEngine.ADAPTIVE,
            dailyTimeBudgetMinutes = 25,
            restTokenForgivenDates = emptySet(),
        )
    }
}
