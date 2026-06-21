# Glissanki - Technical Architecture Specification v1

## Purpose

This document defines the technical architecture for Glissanki, a local-first Android app for musical repertoire spaced repetition.

It is intended to guide implementation by a coding AI or developer.

Primary app specification:
- `Glissanki_Development_Specification_v1.md`

---

# 1. Recommended Stack

## Platform

- Android
- Modern Android phones
- Portrait-only
- Local-only personal-use app

## Language

- Kotlin

## UI

- Jetpack Compose
- Material 3 components where practical

## Architecture Pattern

- MVVM
- Repository pattern
- Room for local database
- DataStore for settings
- Replaceable scheduler module

## Core Libraries / Components

Recommended:

- Room
- Kotlin Coroutines
- Flow / StateFlow
- DataStore Preferences
- WorkManager for daily scheduling/reminder work
- Android Notification APIs
- Kotlinx Serialization or Moshi for JSON backup/export

---

# 2. High-Level Architecture

Use a layered architecture:

```text
UI Layer
  Compose screens
  ViewModels
  UI state models

Domain Layer
  Scheduler interface
  Scheduling algorithm implementation
  Use cases / interactors
  Domain models

Data Layer
  Room database
  DAOs
  Repositories
  DataStore settings
  Backup/import services
```

The UI should never directly call DAOs.

The scheduler should not know about Compose.

Repositories should expose Flow-based streams where useful.

---

# 3. Main App Modules / Packages

Suggested package structure:

```text
com.glissanki

  data
    db
      GlissankiDatabase.kt
      entities
      dao
      converters
    repository
    backup
    settings

  domain
    model
    scheduler
    usecase

  ui
    navigation
    screens
      today
      repertoire
      songdetail
      scheduling
      stats
      timer
      settings
      onboarding
      developer
    components
    theme

  notifications

  timer

  util
```

---

# 4. Core Domain Models

## Song

Represents one repertoire item.

Fields:

- id
- title
- composerArtist
- instrument
- difficulty
- masteryLevel
- needsMoreFrequentPractice
- status
- createdAt
- updatedAt
- retiredAt nullable
- deletedAt nullable, if soft delete is desired

Recommended v1 behavior:

- Retired songs remain in the database.
- Deleted songs may be hard deleted, but only after confirmation.
- If hard deleting, cascade delete related logs and schedule tasks.

## MasteryLevel

Use a fixed enum.

```kotlin
enum class MasteryLevel(val level: Int, val label: String) {
    NEW_UNFAMILIAR(1, "New / unfamiliar"),
    LEARNING_SECTIONS(2, "Learning sections"),
    SLOW_WITH_REFERENCE(3, "Can play through slowly with reference"),
    AT_TEMPO_WITH_REFERENCE(4, "Can play through at target tempo with reference"),
    FROM_MEMORY(5, "Can play from memory"),
    PERFORMANCE_READY(6, "Performance-ready / fluent"),
    MAINTENANCE_ONLY(7, "Maintenance only")
}
```

## Difficulty

Use an integer from 1 to 5.

Suggested validation:

- 1 = Very easy
- 2 = Easy
- 3 = Moderate
- 4 = Hard
- 5 = Very hard

## PracticeLog

Represents a completed practice session.

Fields:

- id
- songId
- startedAt
- completedAt
- practiceDate
- durationMinutes
- rating
- notes
- masteryLevelBefore
- masteryLevelAfter
- wasScheduled
- scheduledTaskId nullable
- createdAt
- updatedAt

Important rule:

- Date/time and duration are not editable after creation.
- Editable fields:
  - songId
  - rating
  - notes
  - masteryLevelAfter

If the songId changes, recalculate both old and new song stats/schedules.

## SessionRating

```kotlin
enum class SessionRating {
    HARD,
    NORMAL,
    EASY
}
```

Default:

```kotlin
SessionRating.NORMAL
```

## ScheduledTask

Represents a stored real task for today/past days.

Future days are usually forecasted dynamically.

Fields:

- id
- scheduledDate
- taskType
- status
- isOptionalReview
- isGrouped
- createdAt
- updatedAt

Possible task types:

- SingleSongTask
- GroupedSongTask

Because Room does not handle sealed classes directly without converters, use either:

Option A:
- `ScheduledTaskEntity`
- `ScheduledTaskSongCrossRefEntity`

Option B:
- Single task table with nullable songId1/songId2

Recommended v1:
- Use cross-reference table for flexibility.

## ScheduledTaskSong

For grouped sessions.

Fields:

- taskId
- songId
- allocatedMinutes
- displayOrder

Rules:

- Default session can group up to 2 high-mastery songs.
- Each grouped song must have at least 10 minutes.
- Completion feedback is collected separately per song.

## MasteryHistoryEntry

Tracks mastery changes, including manual changes from song detail.

Fields:

- id
- songId
- changedAt
- oldLevel
- newLevel
- source

Sources:

- PRACTICE_COMPLETION
- PRACTICE_LOG_EDIT
- MANUAL_SONG_DETAIL_CHANGE

## Settings

Stored in DataStore.

Fields:

- onboardingComplete
- practiceDays
- sessionLengthMinutes
- maxSessionsPerPracticeDay
- notificationsEnabled
- notificationTime
- themeMode
- vacationModeEnabled
- vacationStartDate nullable
- vacationEndDate nullable
- developerModeEnabled

---

# 5. Room Database Schema

## Tables

Recommended tables:

1. `songs`
2. `practice_logs`
3. `mastery_history`
4. `scheduled_tasks`
5. `scheduled_task_songs`

Optional v1/debug tables:

6. `debug_events`
7. `scheduler_snapshots`

---

## songs

Columns:

- `id: String PRIMARY KEY`
- `title: String`
- `composer_artist: String`
- `instrument: String`
- `difficulty: Int`
- `mastery_level: Int`
- `needs_more_frequent_practice: Boolean`
- `status: String`
- `created_at: Long`
- `updated_at: Long`
- `retired_at: Long?`

Indexes:

- title
- status
- instrument
- mastery_level

---

## practice_logs

Columns:

- `id: String PRIMARY KEY`
- `song_id: String`
- `started_at: Long`
- `completed_at: Long`
- `practice_date: String`
- `duration_minutes: Int`
- `rating: String`
- `notes: String`
- `mastery_level_before: Int`
- `mastery_level_after: Int`
- `was_scheduled: Boolean`
- `scheduled_task_id: String?`
- `created_at: Long`
- `updated_at: Long`

Foreign key:

- song_id references songs(id)

Indexes:

- song_id
- practice_date
- completed_at

---

## mastery_history

Columns:

- `id: String PRIMARY KEY`
- `song_id: String`
- `changed_at: Long`
- `old_level: Int`
- `new_level: Int`
- `source: String`
- `practice_log_id: String?`

Indexes:

- song_id
- changed_at

---

## scheduled_tasks

Columns:

- `id: String PRIMARY KEY`
- `scheduled_date: String`
- `status: String`
- `is_optional_review: Boolean`
- `is_grouped: Boolean`
- `created_at: Long`
- `updated_at: Long`

Statuses:

- SCHEDULED
- COMPLETED
- DEFERRED
- MISSED
- CANCELLED

Note:

- For v1, missed and deferred due tasks behave the same.
- Optional reviews have no skipped penalty.

Indexes:

- scheduled_date
- status

---

## scheduled_task_songs

Columns:

- `task_id: String`
- `song_id: String`
- `allocated_minutes: Int`
- `display_order: Int`

Primary key:

- task_id + song_id

---

# 6. DataStore Settings

Use DataStore Preferences for simple settings.

Suggested keys:

```text
onboarding_complete: Boolean
practice_days: String
session_length_minutes: Int
max_sessions_per_day: Int
notifications_enabled: Boolean
notification_time_hour: Int
notification_time_minute: Int
theme_mode: String
vacation_mode_enabled: Boolean
vacation_start_date: String?
vacation_end_date: String?
developer_mode_enabled: Boolean
```

Practice days can be stored as a comma-separated list:

```text
MONDAY,TUESDAY,WEDNESDAY
```

Or as a JSON array if using serialization.

---

# 7. Repository Layer

## SongRepository

Responsibilities:

- Create song
- Edit song metadata
- Retire song
- Restore song
- Delete song
- Observe active songs
- Observe retired songs
- Observe song detail

Important:

- Changing difficulty recalculates schedule.
- Changing mastery recalculates schedule.
- Manual mastery changes create mastery history entries.

## PracticeLogRepository

Responsibilities:

- Create practice log
- Edit practice log
- Delete practice log
- Observe logs by date
- Observe logs by song
- Calculate practice stats

Important:

- Editing/deleting logs recalculates future scheduling.
- Multiple same-day sessions count toward stats.
- Scheduler treats multiple same-day sessions for same song as one practiced day.
- Most recent same-day rating is used for scheduling.

## ScheduleRepository

Responsibilities:

- Store today/past scheduled tasks
- Mark tasks complete/deferred/missed
- Convert forecast into real tasks for current day
- Observe today's schedule
- Observe past schedule/log ledger

## SettingsRepository

Responsibilities:

- Observe settings
- Update settings
- Trigger schedule recalculation when relevant settings change

## BackupRepository

Responsibilities:

- Export all data as readable JSON
- Import backup and replace all existing data
- Validate backup schema version

---

# 8. Scheduler Module

The scheduler must be replaceable.

## Scheduler Interface

Suggested interface:

```kotlin
interface PracticeScheduler {
    suspend fun generateTodaySchedule(
        input: SchedulerInput
    ): List<ScheduledSessionDraft>

    suspend fun generateForecast(
        input: SchedulerInput,
        startDate: LocalDate,
        days: Int = 28
    ): List<ForecastDay>

    suspend fun calculatePriorityScores(
        input: SchedulerInput,
        date: LocalDate
    ): List<SongPriorityScore>
}
```

## SchedulerInput

Contains:

- Active songs
- Practice logs
- Existing scheduled tasks
- Settings
- Vacation mode state
- Current date

## ScheduledSessionDraft

Contains:

- date
- songs
- durationMinutes
- isOptionalReview
- isGrouped
- reason/debug fields, internal only

## ForecastDay

Contains:

- date
- sessions
- isPracticeDay
- isVacationDay

## SongPriorityScore

Contains:

- songId
- score
- daysSincePractice
- targetInterval
- modifiers

Priority scores should be visible in Developer Mode.

---

# 9. Suggested Scheduling Algorithm v1

This does not need to be perfect. It needs to be understandable, debuggable, and replaceable.

## Baseline Target Intervals

```text
Level 1: 1 day
Level 2: 1 day
Level 3: 2 days
Level 4: 3 days
Level 5: 5 days
Level 6: 8 days
Level 7: 12 days
```

## Priority Formula

Example:

```text
baseUrgency = daysSinceLastPractice / targetInterval

difficultyModifier = 1 + ((difficulty - 3) * 0.10)

needsMorePracticeModifier = if needsMoreFrequentPractice then 1.35 else 1.0

ratingModifier:
  HARD = 1.25
  NORMAL = 1.0
  EASY = 0.85

missedModifier = 1 + (missedDueCount * 0.15)

priority = baseUrgency
         * difficultyModifier
         * needsMorePracticeModifier
         * ratingModifier
         * missedModifier
```

For new songs with no practice history:

```text
daysSinceLastPractice = targetInterval
```

This makes them immediately eligible.

## Optional Review

After due sessions are selected, fill remaining slots with lower-priority useful review.

Optional review:

- Counts if completed
- Has no skipped penalty
- Should be marked visually

## Grouping

Group only high-mastery songs:

- Level 6
- Level 7

Rules:

- Group at most 2 songs for 25-minute sessions
- Each song must receive at least 10 minutes
- Grouping can apply to due maintenance or optional review
- Split option creates separate sessions

## Overloaded Schedules

V1 allows overload silently.

Songs that cannot fit are pushed to later practice days.

Deferred feature:
- Warn when repertoire exceeds capacity.

---

# 10. Notification Architecture

## Daily Reminder

Use WorkManager or AlarmManager depending on desired precision.

For personal v1, WorkManager is likely acceptable for reminder-style notifications.

Message:

```text
You have practice scheduled today.
```

No song names in v1.

## Timer Completion

Use high-priority notification.

Behavior:

- Sound
- Vibration if allowed
- No full-screen alarm

The timer should continue while app is in background or phone is locked.

Implementation options:

- Foreground service for active timer
- Or timestamp-based timer that calculates remaining time on resume plus scheduled notification

Recommended practical v1:

- Use timestamp-based timer state.
- Store timer start/pause state.
- Schedule notification for expected end time.
- On pause/cancel, cancel/update notification.
- On resume, reschedule notification.

---

# 11. Backup / Import Format

## File Naming

```text
glissanki-backup-v1-YYYY-MM-DD.json
```

## JSON Root

```json
{
  "app": "Glissanki",
  "backupVersion": 1,
  "createdAt": "2026-06-21T12:00:00",
  "settings": {},
  "songs": [],
  "practiceLogs": [],
  "masteryHistory": [],
  "scheduledTasks": [],
  "scheduledTaskSongs": []
}
```

## Import Behavior

V1 import replaces all existing data.

Flow:

1. User selects file.
2. App validates JSON.
3. App checks backupVersion.
4. App warns user current data will be erased.
5. User confirms.
6. App clears local database/settings.
7. App imports backup.
8. App recalculates schedule.

No merging in v1.

---

# 12. ViewModels

Recommended ViewModels:

- `OnboardingViewModel`
- `TodayViewModel`
- `RepertoireViewModel`
- `SongDetailViewModel`
- `SchedulingViewModel`
- `StatsViewModel`
- `TimerViewModel`
- `SettingsViewModel`
- `DeveloperViewModel`

Each ViewModel should expose immutable UI state objects.

Example:

```kotlin
data class TodayUiState(
    val selectedDate: LocalDate,
    val streakCount: Int,
    val scheduledSessions: List<PracticeSessionUiModel>,
    val completedLogs: List<PracticeLogUiModel>,
    val isLoading: Boolean = false
)
```

---

# 13. Navigation

Bottom tabs:

1. Today
2. Repertoire
3. Scheduling
4. Stats
5. Timer
6. Settings

Secondary screens:

- Add/Edit Song
- Song Detail
- Complete Session
- Edit Practice Log
- Onboarding
- Developer Mode

---

# 14. Testing Strategy

## Unit Tests

Prioritize:

- Scheduler priority calculations
- Target interval behavior
- Grouped session logic
- Optional review behavior
- Vacation mode behavior
- Missed/deferred session behavior
- Multiple same-day session behavior
- Import/export round trips

## UI Tests

Focus on:

- Add song
- Complete session
- Edit log
- Delete log
- Retire song
- Restore song
- Export/import
- Onboarding

## Debug Tools

Developer Mode should make scheduler testing easy without manually entering data.

---

# 15. Implementation Notes for Coding AI

When implementing:

1. Build the database and core models first.
2. Build repositories before UI screens.
3. Build a simple scheduler before advanced UI.
4. Keep scheduler isolated behind an interface.
5. Avoid over-polishing UI before flows work.
6. Make every data-changing action trigger schedule recalculation.
7. Use simple, explicit code over clever abstractions.
8. Keep deferred features out of v1 unless explicitly requested.
