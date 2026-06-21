# Glissanki - Implementation Roadmap v1

## Purpose

This document defines a practical build sequence for Glissanki.

It is intended for use with a coding AI or developer.

Related documents:

- `Glissanki_Development_Specification_v1.md`
- `Glissanki_Technical_Architecture_Specification_v1.md`

---

# Development Strategy

Build Glissanki in layers.

Do not start with UI polish.

Recommended order:

1. Project setup
2. Database and models
3. Repositories
4. Scheduler
5. Basic screens
6. Timer
7. Notifications
8. Stats
9. Backup/import
10. Developer tools
11. Testing and refinement

Each milestone should produce a working, testable app state.

---

# Milestone 1 - Project Setup

## Goal

Create a clean Android project foundation.

## Tasks

- Create Android project
- Configure Kotlin
- Configure Jetpack Compose
- Configure Material 3
- Add Room dependencies
- Add DataStore dependencies
- Add serialization library
- Add navigation
- Set portrait-only orientation
- Create base package structure
- Create light/dark theme shell
- Create bottom navigation shell

## Acceptance Criteria

- App launches successfully.
- App shows bottom navigation tabs.
- App is portrait-only.
- App supports light/dark theme at basic level.
- Placeholder screens exist for all main tabs.

Tabs:

1. Today
2. Repertoire
3. Scheduling
4. Stats
5. Timer
6. Settings

---

# Milestone 2 - Domain Models and Room Database

## Goal

Create the app's persistent data foundation.

## Tasks

Create entities:

- SongEntity
- PracticeLogEntity
- MasteryHistoryEntity
- ScheduledTaskEntity
- ScheduledTaskSongEntity

Create enums/converters for:

- MasteryLevel
- SessionRating
- SongStatus
- ScheduledTaskStatus
- MasteryChangeSource

Create DAOs:

- SongDao
- PracticeLogDao
- MasteryHistoryDao
- ScheduledTaskDao

Create database:

- GlissankiDatabase

## Acceptance Criteria

- App compiles with Room.
- DAOs support basic CRUD.
- Database can insert, update, query, and delete songs.
- Database can insert, update, query, and delete practice logs.
- Basic unit tests pass for DAO operations.

---

# Milestone 3 - Settings with DataStore

## Goal

Implement persistent app settings.

## Tasks

Create SettingsRepository.

Support settings:

- Onboarding complete
- Practice days
- Session length
- Max sessions per day
- Notifications enabled
- Notification time
- Theme mode
- Vacation mode
- Developer mode

## Defaults

- Practice days: every day
- Session length: 25 minutes
- Max sessions per day: 1
- Notifications: off
- Theme: system default
- Vacation mode: off

## Acceptance Criteria

- Settings persist after app restart.
- Settings can be observed as Flow.
- Settings screen can display and update values.

---

# Milestone 4 - Repositories

## Goal

Create the data access layer used by ViewModels and domain logic.

## Tasks

Implement:

- SongRepository
- PracticeLogRepository
- ScheduleRepository
- SettingsRepository

Repository responsibilities:

- Hide DAO details from ViewModels
- Expose Flow-based streams where useful
- Trigger schedule recalculation hooks after relevant changes

## Acceptance Criteria

- Songs can be added, edited, retired, restored, and deleted through repository methods.
- Practice logs can be added, edited, and deleted through repository methods.
- Mastery changes are recorded when appropriate.
- Repository methods are testable without UI.

---

# Milestone 5 - Basic Scheduler Module

## Goal

Implement the first replaceable scheduling engine.

## Tasks

Create scheduler package:

```text
domain/scheduler
```

Create:

- PracticeScheduler interface
- SchedulerInput
- ScheduledSessionDraft
- ForecastDay
- SongPriorityScore
- BasicPracticeScheduler implementation

Implement:

- Baseline mastery intervals
- Priority scoring
- Difficulty modifier
- Needs More Frequent Practice modifier
- Rating modifier
- Missed/deferred modifier
- Optional review filling
- Grouped level 6/7 maintenance sessions
- 4-week forecast generation

## Acceptance Criteria

- Scheduler can rank songs by priority.
- New songs are scheduled immediately.
- Harder songs receive higher priority.
- Needs More Frequent Practice increases priority.
- Missed/deferred due sessions roll forward.
- Optional reviews fill unused capacity.
- Optional reviews have no missed penalty.
- Grouped sessions include max 2 songs.
- Each grouped song receives at least 10 minutes.
- Unit tests cover core scheduler behavior.

---

# Milestone 6 - Onboarding Flow

## Goal

Collect initial user setup.

## Tasks

Create onboarding screens for:

1. Practice days
2. Session length
3. Max sessions per practice day
4. Notification time
5. Skip option

## Behavior

If skipped, use defaults.

## Acceptance Criteria

- Onboarding appears on first launch.
- User can complete onboarding.
- User can skip onboarding.
- App does not show onboarding again after completion.
- Settings are saved.

---

# Milestone 7 - Repertoire Screen

## Goal

Allow users to manage songs.

## Tasks

Implement Repertoire tab.

Features:

- Active songs section
- Retired songs section
- Alphabetical sorting
- Add song
- Tap song to open detail

Add/Edit song fields:

- Title
- Composer/artist
- Instrument
- Difficulty 1-5
- Mastery level

## Acceptance Criteria

- User can add one song at a time.
- User can edit song metadata.
- Active songs display alphabetically.
- Retired songs display separately.
- Song display shows title, level, and difficulty.

---

# Milestone 8 - Song Detail Screen

## Goal

Allow detailed song management.

## Tasks

Display:

- Title
- Composer/artist
- Instrument
- Difficulty
- Mastery level
- Needs More Frequent Practice flag
- Total sessions
- Total practice time
- Practice history
- Session notes
- Mastery history

Allow:

- Change difficulty
- Change mastery level
- Toggle Needs More Frequent Practice
- Retire song
- Restore song
- Delete song

## Acceptance Criteria

- Changing difficulty recalculates schedule.
- Changing mastery level creates history entry.
- Retiring song removes it from future scheduling.
- Retired song keeps history/stats.
- Delete requires confirmation and removes song data.

---

# Milestone 9 - Today Screen

## Goal

Create the practical home screen.

## Tasks

Implement:

- One-day calendar view
- Swipe previous/next day
- Current streak display
- Scheduled sessions
- Optional review markers
- Completed logs
- Complete session action
- Defer session action
- Schedule additional practice session
- Log unscheduled practice

Additional session options:

- Add next recommended
- Add custom active song

## Acceptance Criteria

- Today shows scheduled sessions.
- Past days show completed logs.
- Future days show forecasted sessions.
- User can complete a session.
- User can defer a due session.
- Optional review skipped/deferred has no penalty.
- User can log unscheduled practice.
- Completing/logging practice recalculates future schedule.

---

# Milestone 10 - Session Completion Flow

## Goal

Implement the session completion popup.

## Fields

- Rating
- Notes
- Mastery level update
- Needs More Frequent Practice toggle

## Defaults

- Rating: Normal / okay
- Notes: empty
- Mastery level: unchanged

## Grouped Sessions

Each song gets separate:

- Rating
- Notes
- Mastery level update
- Needs More Frequent Practice toggle

## Acceptance Criteria

- Completing a session creates practice log.
- Completion updates song last practiced date.
- Mastery changes create history entry.
- Grouped sessions create separate logs per song.
- Scheduler recalculates afterward.

---

# Milestone 11 - Editing and Deleting Logs

## Goal

Allow correction of past practice records.

## Tasks

From past/today practice ledger and song detail:

Allow editing:

- Song
- Rating
- Notes
- Mastery level after

Do not allow editing:

- Date/time
- Duration

Allow deleting logs with confirmation.

## Acceptance Criteria

- Editing a log updates stats.
- Changing a log's song recalculates both old and new songs.
- Deleting a log removes it from stats/streaks/scheduler history.
- Schedule recalculates after edit/delete.

---

# Milestone 12 - Timer

## Goal

Implement usable practice timer.

## Features

- 15-second prep countdown
- Main countdown
- Pause
- Resume
- Cancel
- Optional song/session selection
- Start timer from Today screen
- Start timer from Timer tab

## Completion

When timer ends:

- Show notification
- Require confirmation
- Open completion popup

If no song selected:

- Ask user to select an active song before saving

## Acceptance Criteria

- Timer can start from a scheduled task.
- Timer can start standalone.
- Timer can pause/resume/cancel.
- Timer completion does not automatically log practice.
- Completion flow creates log only after user confirms.

---

# Milestone 13 - Background Timer and Notifications

## Goal

Make timer useful when the phone is locked/backgrounded.

## Tasks

Implement:

- Timer state persistence
- Completion notification
- Notification cancellation on pause/cancel
- Daily reminder notification
- Notification permission handling

## Acceptance Criteria

- Timer completion notification appears when app is backgrounded.
- Timer completion notification appears when phone is locked.
- Daily reminder uses generic text.
- Vacation mode pauses reminders.
- Notifications can be disabled.

---

# Milestone 14 - Scheduling Screen

## Goal

Show 4-week dynamic forecast.

## Tasks

Implement Scheduling tab.

Display:

- Calendar-style forecast
- Practice days
- Forecasted sessions
- Optional reviews
- Grouped sessions

## Acceptance Criteria

- Scheduling tab shows 4 weeks.
- Forecast recalculates after relevant data changes.
- Future days are clearly forecasted, not fixed.
- Vacation mode appears as no-practice days.

---

# Milestone 15 - Stats Screen

## Goal

Show progress and usage data.

## Tasks

Display:

- Total practice time
- Total sessions
- Current streak
- Longest streak
- Active song count
- Retired song count
- Retired repertoire section

Charts:

- Practice time over time
- Sessions over time
- Practice time by song
- Practice time by instrument
- Mastery over time per song

## Acceptance Criteria

- Stats update after completing/editing/deleting logs.
- Retired songs remain included in overall stats.
- Streaks use selected practice days.
- Vacation mode does not break streak.
- Non-practice days do not break streak.

---

# Milestone 16 - Backup Export/Import

## Goal

Support local testing and phone switching.

## Export

Create readable JSON file:

```text
glissanki-backup-v1-YYYY-MM-DD.json
```

Include:

- Settings
- Songs
- Practice logs
- Mastery history
- Scheduled tasks
- Scheduled task songs
- Backup version

## Import

Behavior:

- Replace all data
- Validate version
- Require confirmation
- Recalculate schedule after import

## Acceptance Criteria

- Export creates readable JSON.
- Import restores complete app state.
- Import replaces existing data only after confirmation.
- Invalid backup files are rejected safely.

---

# Milestone 17 - Settings Screen

## Goal

Expose configuration and maintenance tools.

## Settings

- Practice days
- Session length
- Max sessions per practice day
- Notification time
- Theme
- Vacation mode
- Developer mode toggle

## Data Tools

- Export backup
- Import backup
- Reset schedule
- Delete practice history
- Delete all data

## Acceptance Criteria

- Settings persist.
- Changing practice days recalculates unfinished today/future schedule.
- Changing session length preserves historical durations.
- Destructive tools require confirmation.
- Export is encouraged before destructive resets.

---

# Milestone 18 - Developer Mode

## Goal

Provide tools for scheduler and database testing.

## Tools

- Recalculate schedule
- Generate sample repertoire
- Clear generated test data
- Simulate missed practice days
- Simulate vacation mode
- View raw priority scores
- Export debug data
- Database counts/status
- Toggle debug logging

## Acceptance Criteria

- Developer Mode is hidden unless enabled.
- Generated sample data can be removed.
- Priority scores are visible for debugging.
- Debug tools do not corrupt real data unexpectedly.

---

# Milestone 19 - App-Wide Polish Pass

## Goal

Make the app pleasant enough for daily personal use.

## Tasks

- Improve empty states
- Improve error messages
- Improve confirmation dialogs
- Review navigation
- Check dark mode
- Check small phone layouts
- Check portrait-only behavior
- Add loading states where needed

## Acceptance Criteria

- App is usable without developer knowledge.
- Empty states guide the user.
- Destructive actions are clearly labeled.
- UI remains simple and functional.

---

# Milestone 20 - Testing and Stabilization

## Goal

Make v1 dependable.

## Required Test Scenarios

### Repertoire

- Add song
- Edit song
- Retire song
- Restore song
- Delete song

### Practice

- Complete scheduled session
- Complete optional review
- Log unscheduled practice
- Edit practice log
- Delete practice log
- Multiple same-day sessions

### Scheduling

- New songs scheduled immediately
- Missed/deferred due sessions roll forward
- Optional reviews skipped without penalty
- Vacation mode pauses scheduling
- Changing settings recalculates schedule
- Retired songs excluded from future schedule

### Timer

- Timer foreground
- Timer background
- Timer locked phone
- Pause/resume
- Cancel
- Complete after notification

### Backup

- Export
- Import
- Import invalid file
- Import replaces current data
- Data remains consistent after import

## Acceptance Criteria

- No obvious data loss bugs.
- Scheduler behavior is explainable in Developer Mode.
- Backup/import round trip works.
- App is ready for personal daily use.

---

# Suggested Coding AI Prompt

Use this prompt when handing the project to a coding AI:

```text
You are helping build Glissanki, a local-first Android app for musicians to maintain repertoire with spaced repetition.

Read these documents first:
1. Glissanki_Development_Specification_v1.md
2. Glissanki_Technical_Architecture_Specification_v1.md
3. Glissanki_Implementation_Roadmap_v1.md

Follow the roadmap milestone by milestone. Do not implement deferred features unless explicitly instructed. Prioritize functional correctness over UI polish. Keep the scheduler isolated behind a replaceable interface. Use Kotlin, Jetpack Compose, MVVM, Room, DataStore, and local JSON export/import.

Before coding each milestone:
- summarize what you will implement
- list files you expect to create or modify
- implement the smallest working version
- add or update tests where appropriate
- explain how to manually verify the milestone
```

---

# Build Rule

Do not move to the next milestone until the current milestone can be run and manually verified.
