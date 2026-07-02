# Glissanki — Code Review & Improvement Report v1

**Date:** 2026-07-02
**Scope:** Full repository audit — domain/scheduler logic, data layer, UI/ViewModels, build/services/notifications, test coverage — plus improvement recommendations and feature proposals.
**Codebase state:** Milestone 19 complete (commit `841f95c`), with ~58 uncommitted files of style-polish work in progress on `main`.

**Related documents** (this report builds on, and does not repeat, these):
- `docs/scheduling-algorithm-analysis.md` — plain-English + technical description of the current v1.1 algorithm.
- `docs/Glissanki_Scheduling_Algorithm_Improvement_Report.md` — algorithm improvement plan; Phase 1 implemented 2026-06-23, Phases 2–4 pending.
- `docs/Glissanki_Style_Improvement_Plan_Warm_Practice_Journal_v1.md` — visual design plan.

---

## Executive Summary

Glissanki is in good overall shape for a v1: the architecture cleanly separates domain/data/UI, the scheduler is pure and replaceable as the spec demands, the domain and data layers carry substantial test suites (~4,800 lines across unit + instrumented tests), and repo hygiene is solid (no secrets, schemas exported, sensible `.gitignore`).

The audit nonetheless found **4 high-severity bugs**, a systemic **rotation/process-death fragility** across the UI, **silent data loss in the backup system**, and a cluster of **non-transactional multi-step writes** that risk data corruption. The scheduling algorithm, while much improved by Phase 1, has two newly-found correctness bugs *introduced by* Phase 1's score-based due classification, plus structural limitations for music practice that Phases 2–4 only partially address.

### Top issues at a glance

| # | Severity | Area | Issue |
|---|----------|------|-------|
| 1 | **High** | Scheduler | New songs with difficulty 1–2 are **never due, permanently** (score frozen below 1.0) |
| 2 | **High** | UI | CompletionDialog can silently **reset a song's mastery to level 1** after timer restore |
| 3 | **High** | Platform | Background foreground-service start can **crash the app** on Android 12+ |
| 4 | **High** | Backup | Export/import silently **loses `scheduleDoubleSessions`**, `optionalReviewsEnabled`, and `userInstruments` |
| 5 | Medium | UI | **Zero `rememberSaveable`** in the app — every form, dialog, and wizard loses state on rotation |
| 6 | Medium | Data | Multi-step repository writes are **not transactional** (log + history + song updates can half-apply) |
| 7 | Medium | Scheduler | Completing a session **violates `maxSessionsPerDay`** and can re-offer the same song the same day |
| 8 | Medium | Timer | Process death during the 15-second prep countdown **marks the session complete** on restore |
| 9 | Medium | UI | Duplicate LazyColumn key **crash** on forecast days containing a double-session song |
| 10 | Medium | Platform | Changing the reminder time makes the daily reminder **fire at the wrong time** (WorkManager `UPDATE` policy) |

---

## 1. Critical & High-Severity Bugs

### 1.1 New easy songs are never scheduled (Scheduler) — HIGH

`BasicPracticeScheduler.kt:181-186` seeds a never-practiced song with `daysSince = targetInterval`, pinning its `baseUrgency` at exactly **1.0 forever** — the value does not grow as calendar days pass. Phase 1 changed due classification to use the *final* score (`isDue = score >= 1.0`, line 207), and the difficulty modifier at line 187 yields 0.80/0.90 for difficulty 1/2.

**Failure:** Add a new song with difficulty 1 → score = 1.0 × 0.8 = **0.8 < 1.0** → not due today, tomorrow, or ever. The song only ever appears as an optional review, directly contradicting the code's own comment ("new song: immediately due per spec") and the spec's acceptance criterion that new songs are scheduled immediately.

**Related starvation problem:** because an unpracticed song's score is date-independent, it never rises while overdue practiced songs' scores grow without bound. In a crowded repertoire with `maxSessionsPerDay = 1`, a new song can be outranked indefinitely — and since no task is ever created for it, no MISSED penalty accrues to rescue it.

**Fix:** track the song's `dateAdded` and compute `daysSince` from it (so urgency grows), and/or exempt never-practiced songs from the score-based due gate (force `isDue = true`). This is also "new-song protection," already sketched as Phase 2 item 3 in the improvement report — it should be promoted to an immediate fix.

### 1.2 CompletionDialog can silently downgrade mastery to level 1 (UI) — HIGH

`CompletionDialog.kt:60-73`: the per-song mastery and needs-more-practice maps are seeded **once** via `remember { }` with no key, from `songsById[slot.songId]?.masteryLevel ?: MasteryLevel.NEW_UNFAMILIAR`.

On the Timer screen the dialog appears the instant `phase == COMPLETED` (`TimerScreen.kt:75`). After process-death restore, `TimerController.restorePersistedState` can enter COMPLETED immediately while `songsById` is still the empty initial `StateFlow` value (`TimerController.kt:104-113`). The dialog then seeds every song to `NEW_UNFAMILIAR` / `nmfp = false`; if the user taps Complete, a level-7 song's mastery is **written back as level 1**, with a mastery-history entry created.

**Fix:** key the `remember` blocks on `songsById` (or better, hoist the dialog state into a ViewModel — see §4.3), and don't show the dialog until song data has loaded.

### 1.3 Background FGS start crash on Android 12+ (Platform) — HIGH

`GlissankiApplication.kt:49-60` launches a collector in `Application.onCreate` that calls `ContextCompat.startForegroundService(...)` on any IDLE→non-IDLE timer phase transition — including the **restore path** (`TimerController.kt:149-154`), which fires at process start if a persisted timer snapshot exists.

**Failure:** the process is started in the background (WorkManager launching it to run `DailyReminderWorker` is the routine case) while a stale RUNNING/PREP snapshot exists → `startForegroundService` from the background → `ForegroundServiceStartNotAllowedException` on Android 12+ → **process crash**. Nothing on this path is wrapped in try/catch.

**Fix:** only start the FGS from the restore path when the app is in the foreground (e.g., gate on `ProcessLifecycleOwner` state), and wrap the call defensively.

Two adjacent timer-service issues:

- **Prep-expiry restore skips the whole session** (`TimerController.kt:374-399`): RUNNING and PREP are restored identically — if `endAtMillis` has passed, the phase jumps to COMPLETED. But for PREP, `endAtMillis` only covers the 15-second countdown. Process death during prep + relaunch 20 seconds later → "session complete" for a session that never ran, and the completion dialog invites the user to log practice they didn't do (which then feeds false data into the scheduler). Expired PREP should transition into RUNNING with the main duration.
- **`startForeground` race** (`PracticeTimerService.kt:89-98`): after `startForegroundService()`, `onStartCommand` only calls `startForeground()` if `phase != IDLE`. If the user cancels in the gap, the service never posts its notification → `ForegroundServiceDidNotStartInTimeException`. Narrow window, but a hard crash when hit. Call `startForeground()` unconditionally, then stop if idle.

### 1.4 Backup silently loses data (Data) — HIGH

The backup format has drifted from the schema without a version bump (still `version = 1` at `BackupRepository.kt:90`):

- **`scheduleDoubleSessions` is not exported at all.** `BackupSong` (`BackupData.kt:50-64`) never gained the field when schema v3 added the column. Export → import resets every double-session flag to `false`. Silent, irreversible.
- **`optionalReviewsEnabled` and `userInstruments` are missing from `BackupSettings`** (`BackupData.kt:27-47`), and `restoreSettings` (`BackupRepository.kt:184-202`) never restores them. After import, the optional-reviews toggle reverts to default and the user's instrument list (which powers the autocomplete and new-song defaults) is emptied.

**Additional import problems:**

- **Settings restore is non-atomic and triggers a recalculation storm.** The DB restore is correctly wrapped in `database.withTransaction { }`, but settings are then restored via ~13 separate `dataStore.edit` calls (`BackupRepository.kt:161-182`), five of which each fire `onDataChanged` → a full schedule recalculation (`SettingsRepository.kt:105-155`, wired in `AppContainer.kt:76`). The just-imported SCHEDULED tasks for today are deleted and regenerated multiple times under *mixed* old/new settings, and the regenerated task IDs no longer match imported `practice_logs.scheduled_task_id` references. A crash mid-way leaves settings half old, half imported. **Fix:** batch settings into one `dataStore.edit`, suppress `onDataChanged` during import, recalculate once at the end.
- **Export is not a consistent snapshot** (`BackupRepository.kt:63-98`): settings, four table reads, and N+1 per-task song fetches run outside any transaction; a concurrent recalculation can produce a backup with tasks missing their song rows.
- **Unguarded `Instant.parse`** on every timestamp during import (`BackupRepository.kt:289-332`): one malformed timestamp in a hand-edited backup throws a raw `DateTimeParseException` after `parse()` already reported the file valid. Enum fields use `runCatching` fallbacks; timestamps should too (or validation should be completed inside `parse()`).
- **No round-trip test exists.** `BackupRepositoryTest.kt` covers only the destructive data tools — `exportBackup`/`serialize`/`parse`/`importBackup` have zero coverage. A single export→import→compare test would have caught all of the above.

---

## 2. The Scheduling Algorithm

The current v1.1 algorithm is well documented in `docs/scheduling-algorithm-analysis.md`. Phase 1 of the improvement report fixed real problems (difficulty scale, missed-penalty cap/reset, grouping eligibility). This section covers **new bugs the Phase 1 changes introduced or left**, then structural weaknesses.

### 2.1 Correctness bugs

1. **New easy songs never due / new-song starvation** — see §1.1. This is the most user-visible scheduler bug and is a direct interaction between Phase 1's score-based `isDue` and the frozen `baseUrgency = 1.0` seed.

2. **`maxSessionsPerDay` violated after completing a session** (`RecalculateTodayScheduleUseCase.kt:68`, `BasicPracticeScheduler.kt:240`). `deletePendingForDate` preserves COMPLETED tasks, but the scheduler always starts with a full slot budget — it has no knowledge of sessions already completed today. Complete 1 of 3 due songs with `maxSessionsPerDay = 2` → recalc fills 2 fresh slots → the day totals 3 sessions. Worse, the just-completed song (score 0.0) is still eligible as an **optional review the same day** — with a 1-song repertoire, completing it immediately re-offers it. For motor learning, a same-day re-review is mostly wasted relative to a next-day retest. **Fix:** pass today's completed-task count into `SchedulerInput` and subtract it from the slot budget; add a minimum-gap floor (e.g., don't offer optional reviews for songs practiced today).

3. **Midnight/timezone leak in session completion** (`CompletePracticeSessionUseCase.kt:49-50`): `Instant.now()`/`LocalDate.now()` are hard-coded rather than injected (unlike `RecalculateTodayScheduleUseCase`). Completing Monday's task at 00:05 Tuesday logs the practice on Tuesday, breaks Monday's streak, and immediately re-scores the song as due. It also makes the use case untestable deterministically — it currently has **no unit tests** for exactly this reason (concrete data-layer dependencies).

4. **Negative days-since produces negative scores silently** (`BasicPracticeScheduler.kt:184`): a future-dated log (clock rollback, edited/imported log) yields a negative score with no clamp.

5. **Reversed or malformed vacation windows fail open** (`BasicPracticeScheduler.kt:463-472`, duplicated in `ReminderEligibility.kt:24-31`): if `end < start` or a date string is malformed, vacation simply never matches — the user believes vacation is on while scheduling and reminders continue. Validate `start ≤ end` at input time and surface parse failures.

6. **Streak calculation caps at 730 iterations** (`StreakCalculator.kt:20`): a 3-year daily streak reports as 730, and with sparse schedules (Mondays-only) only ~104 practice days are ever examined. Also, **practicing during vacation contributes nothing to streaks** (`StreakCalculator.kt:58-66, 104-111` skip vacation days before checking practice) — a user who practices through a two-week vacation gains zero streak credit, which punishes exactly the behavior the app wants to encourage.

7. **Duplicate tasks for a deferred song**: recalculation preserves DEFERRED tasks for today while the deferral raises the song's missed modifier, making it more likely to be re-inserted as a fresh SCHEDULED task alongside the surviving DEFERRED row (`RecalculateTodayScheduleUseCase.kt:68`, `BasicPracticeScheduler.kt:447`).

8. **Recalculation is neither atomic nor serialized** (`RecalculateTodayScheduleUseCase.kt:68-93`): delete-then-insert with no transaction and no mutex, invoked concurrently from three repositories' `onDataChanged` hooks. Interleaved runs can duplicate today's tasks; a crash between delete and insert loses today's schedule. **Fix:** wrap in `database.withTransaction`, guard with a `Mutex`, and debounce the `onDataChanged` storm (see §3.2).

### 2.2 Structural weaknesses (beyond the pending Phases 2–4)

The improvement report's pending phases (stable/unstable classification, catch-up sessions, per-song stability, retrieval readiness) remain the right roadmap. The findings below sharpen or extend it:

- **Intervals never adapt.** Intervals change only when the *user* manually changes mastery level — there is no automatic promotion, demotion, or ease adjustment anywhere. An L5 song rated EASY fifty times in a row stays on a 5-day interval forever. SM-2 grows intervals multiplicatively per grade; FSRS fits per-item stability. Phase 3's `SongSchedulingState` addresses this and should be the highest-priority algorithm investment.
- **Ratings are a one-shot priority nudge, not a memory signal.** Only the single most recent rating is used, as a ×1.25/×0.85 multiplier. HARD doesn't shorten the *next* interval; there's no lapse handling at all. Phase 2 item 4 (avoid over-rewarding EASY) helps but doesn't make ratings drive intervals.
- **The due gate conflates priority with scheduling.** Modifiers designed as tie-breakers also decide `isDue`, which is what creates §1.1 and also means a difficulty-2, EASY-rated song is only due at ~1.31× its interval. Consider separating: `isDue` from base urgency (plus flags), *ordering* from the full score.
- **No interval fuzz or load balancing.** Deterministic scoring keeps cohorts of songs added the same day in lockstep, producing periodic pile-up days. After a vacation ends, *every* song is overdue simultaneously with no ramp-back. Add ±10–15% deterministic fuzz (hash of songId + date) and a post-vacation catch-up mode that spreads overdue songs over several days rather than one wall.
- **The forecast freezes ratings/missed counts for the whole 28-day horizon** (`BasicPracticeScheduler.kt:77-87`): a song rated HARD yesterday carries ×1.25 for all 28 simulated days even after being "practiced" in the simulation, overstating future load.
- **Sessions are counted, not budgeted.** `maxSessionsPerDay` × one global `sessionLengthMinutes` ignores piece length and total daily time. A per-day *minutes* budget (with per-song estimated durations) would match how musicians actually plan practice.
- **Grouped-session time split is priority-blind** (`makeGroupedDraft`, lines 377-383): the higher-priority song gets only the rounding minute (13/12 of a 25-minute session). A 60/40 split by score would be more useful.
- **Music-specific gaps:** no warm-up/technique slots (every scheduled minute is repertoire); no sub-piece granularity (the mastery ladder L1–L4 implies section work, but the scheduler can only target whole songs); interleaving exists only as L6/L7 pairing, whereas motor-learning research favors interleaving contrasting material during *acquisition* (L2–L4) most of all.

---

## 3. Data Layer & Integrity

### 3.1 Transactionality (Medium — data corruption risk)

Only `BackupRepository` and `DeveloperRepository` use `database.withTransaction`. Every other multi-step write can half-apply on crash or process death:

- `PracticeLogRepository.createPracticeLog` (`:93-134`): insert log → insert mastery history → update song. Crash between steps → log exists with a mastery change but no history row.
- `PracticeLogRepository.updatePracticeLog` (`:157-233`): 4–5 non-atomic writes. `deletePracticeLog` (`:244-266`) deletes history and reverts the song's level **before** deleting the log itself.
- `ScheduleRepository.insertTask` (`:97-102`): task row + N join rows — and this repository doesn't even receive the database handle, so it *cannot* use `withTransaction` as written.
- `RecalculateTodayScheduleUseCase` delete+insert loop (§2.1 item 8).

**Fix:** pass the `GlissankiDatabase` handle into Song/PracticeLog/Schedule repositories and wrap each multi-step operation.

### 3.2 The `onDataChanged` recalculation storm (Medium)

`AppContainer` wires `onDataChanged = { recalculateTodaySchedule() }` into the songs, logs, *and* settings repositories with no debounce and no mutex. Burst writes (backup import, onboarding's multi-setting save, sample-data generation) trigger overlapping recalculations, each doing a non-transactional delete+insert of today's tasks. Combined with §3.1 this is the most likely source of "my schedule looks weird today" reports. **Fix:** funnel through a single debounced, mutex-guarded recalculation job in `AppContainer`.

### 3.3 Schema & query issues

- **Missing index on `scheduled_task_songs.song_id`** (`ScheduledTaskSongEntity.kt:7-24`): the composite PK only covers the `task_id` prefix; deleting a song full-scans the join table for the CASCADE. Same for `mastery_history.practice_log_id`, which is queried by `getByPracticeLogId`. Adding indices needs a v4 migration.
- **Whole-table loads on every write:** `RecalculateTodayScheduleUseCase` loads *all* practice logs and *all* tasks (with an N+1 `getSongsForTask` per task) on every song/log/settings change. A daily user accrues ~365+ tasks and logs per year; this is O(n) memory and N+1 queries per keystroke-level write. Add date-windowed queries (the scheduler only needs logs for last-practiced/rating and tasks after each song's last practice) and replace the N+1 with a Room `@Transaction` + `@Relation`.
- **`observeTasksForDate` doesn't re-emit when only the join table changes** (`ScheduleRepository.kt:40-49`, documented in-code) — same `@Relation` fix.
- **Unguarded `LocalDate.parse` in mappers** (`PracticeLogMappers.kt:26`, `ScheduledTaskMappers.kt:44`): enums are wrapped in `runCatching` but dates are not, contradicting the mapper's own "survive corrupt rows" KDoc — one corrupt date string kills every Flow mapping that table (whole screen dies).
- **`MasteryLevel.fromLevel` throws** on out-of-range input (`entries.first { }` → `NoSuchElementException`), unlike every sibling enum which fails safe to a default. A corrupt row or hand-edited backup with `masteryLevel: 8` crashes the app.
- **Comma-delimited `USER_INSTRUMENTS`** (`SettingsRepository.kt:93-97, 196-200`): an instrument named "Violin, Baroque" round-trips as two instruments. Use a different delimiter or JSON.
- **Hardcoded status strings in SQL** (`SongDao.kt:30-39`, `ScheduledTaskDao.kt:46`): `'ACTIVE'`/`'SCHEDULED'` literals written from `enum.name` — a rename silently empties queries.
- **`simulateMissedDays` is not idempotent** (`DeveloperRepository.kt:205`): deterministic IDs + `OnConflictStrategy.ABORT` → running it twice throws `SQLiteConstraintException`. Dev-tools only, but it's an easy crash.
- **Sample data crosses timezones** (`DeveloperRepository.kt:76-78` uses `ZoneOffset.UTC` for timestamps but local dates for `practice_date`) — for users east of UTC, generated logs straddle calendar days, which feeds inconsistent cadence into the scheduler being debugged.
- **Sample-data IDs can collide with imports**: export includes sample rows; after re-import, "Clear generated test data" (`deleteByIdPrefix("sample-")`) deletes rows the user may have edited into real data.

---

## 4. UI, UX & App Layout

### 4.1 Systemic: no state preservation (Medium, pervasive)

There are **zero uses of `rememberSaveable` in the app**. Consequences:

- **Song add/edit form wiped by rotation** (`SongEditScreen.kt:75-84`) — in edit mode, `LaunchedEffect(song?.id)` re-runs after recreation and silently re-seeds all fields from the DB, discarding uncommitted edits.
- **Onboarding wizard resets to step 0 on rotation** (`OnboardingScreen.kt:82-90`) — all seven draft values gone.
- **Every dialog dismisses and loses content on rotation** — including `CompletionDialog` per-song notes/ratings after a 25-minute session (`TodayScreen.kt:135, 303-306`; `CompletionDialog.kt:50-73`), `UnscheduledLogDialog`, `EditLogDialog`, and the settings dialogs.

The app already contains the correct pattern: `BackupViewModel.State` / `DeveloperViewModel.ActionState` drive their dialogs from ViewModel StateFlow and are rotation-safe. **Fix:** converge on the VM-state-driven idiom for dialogs (this also fixes §1.2), and use `rememberSaveable` for form fields and the wizard step.

### 4.2 Concrete UI bugs

- **Duplicate LazyColumn key crash** (`TodayScreen.kt:396`): the forecast key is `date + joined songIds`; with `scheduleDoubleSessions`, two drafts on the same day for the same song produce identical keys → `IllegalArgumentException` when swiping to that day. (Double sessions also have **zero scheduler tests** — see §6.)
- **Notification deep-link re-fires on every rotation** (`MainActivity.kt:71, 137-146`): the nav extra is never cleared from the intent, so every configuration change yanks the user back to the Timer tab.
- **Vacation date picker silently wipes dates** (`SettingsScreen.kt:415-488`): the picker isn't seeded with the stored date; confirming without a selection writes `null` over the existing value. There's also no end ≥ start validation (which then fails open in the scheduler — §2.1 item 5).
- **Per-page flows recreated on every recomposition** (`TodayScreen.kt:300-301`, `TodayViewModel.kt:171-176`): `tasksFor(date)` returns a fresh Flow each call and is collected directly in composition without `remember(date)` — visible flicker back to the empty state and wasted Room queries.
- **Forecast simulated on the main thread** (`TodayViewModel.kt:188-198` via `produceState`): swiping N days ahead simulates N+1 days of scheduling on `Dispatchers.Main` — jank grows with swipe distance. `SchedulingViewModel.kt:85` already does this correctly with `.flowOn(Dispatchers.Default)`.
- **File I/O on the main dispatcher** (`BackupViewModel.kt:82-105`, `DeveloperViewModel.kt:138-141`): export/import over a slow SAF provider (cloud documents) freezes the UI.
- **Stale `today` across midnight** (`TodayViewModel.kt:74` and friends pin `LocalDate.now()` at construction; VMs survive via the nav back stack): after midnight, manual tasks insert with yesterday's date, and `TimerController.stageTask` (`TimerController.kt:220`) uses *live* `now()` — so it looks up a different date than the Today list showed and silently degrades to standalone mode.
- **Error snackbars are lost after navigation** (`SongDetailScreen.kt:259-266`, `SongEditScreen.kt:120-129`): save/retire/delete are fire-and-forget followed by immediate `onBack()`; the event collector dies with the screen, so a failed write is indistinguishable from success.
- **Settings steppers drop rapid taps** (`SettingsScreen.kt:150-177`): `setSessionLength(settings.sessionLengthMinutes + 5)` uses the collected snapshot; double-taps before DataStore re-emits lose an increment.
- **Autocomplete suggestions stop reappearing** after selecting one (`AutocompleteTextField.kt:153-159`): local `isFocused` is set false while the field is genuinely still focused, so the dropdown never reopens until blur/refocus.
- **Onboarding drawn under system bars** (`OnboardingScreen.kt:92-98`): no insets handling while the activity is edge-to-edge — the step indicator sits under the status bar and the nav buttons collide with gesture nav.
- **Zero string resources**: every user-facing string in the app is a Kotlin literal (`stringResource` is never used). Localization is impossible without a sweep; doing it later only gets more expensive.
- **Accessibility:** decorative musical-note motif text is read aloud by TalkBack (`TimerScreen.kt:127-138`); "🔥 $streak" has no meaningful description; bottom-bar icons duplicate their labels (double announcement); clickable settings rows lack `Role.Button`.

### 4.3 UX and layout observations

The Today → Complete → dialog flow is good (2 taps, fields pre-seeded). Friction points, roughly in order of impact:

1. **No undo anywhere.** Defer/skip/complete/delete/retire are immediate. The app-level snackbar host exists and is only used for failures — add "Undone" actions to it (defer/skip are trivial status reverts; complete can revert task status + delete the created log).
2. **Action buttons buried at the bottom of the Today list.** "Log unscheduled practice" / "Add custom song" / "Add next recommended" require scrolling past all content on a busy day. A FAB (or a top-bar overflow) on Today would fix this.
3. **No repertoire search or swipe actions.** Sorting/grouping exists (M19), but a large repertoire needs text search, and retire/delete require a detail-screen round trip.
4. **Six bottom-bar tabs** exceeds Material's recommended five and crowds small screens. The Timer is arguably contextual, not a destination: starting a session from Today already stages the timer. Consider making Timer a persistent mini-bar/badge when active (which also fixes the "no ambient indication a timer is running" gap) and freeing the sixth slot.
5. **Log duration can't be edited** (`EditLogDialog.kt:40-45`, deliberate) — but duration is the most likely mis-entry; the only recourse is delete + re-log.
6. **Deferred/missed tasks in the "Other" section have no recovery actions** — a deferred task can't be un-deferred or completed from there.
7. **Standalone timer with zero active songs dead-ends** — the completion can only be discarded.
8. **Notification permission is requested on cold start** (`MainActivity.kt:65-69`), before onboarding explains why, using the legacy `requestPermissions` API with no rationale handling. If denied twice, reminders and timer-completion alerts silently vanish while Settings still shows them "enabled." Move the request into the onboarding notifications step, use the ActivityResult API, and reflect actual permission state in Settings.
9. **Empty state hugs the top of empty Today pages** (`TodayScreen.kt:489-497`): `fillMaxSize` inside an unbounded LazyColumn item is a no-op.
10. **No visible progress during backup import/export** — only disabled buttons.

---

## 5. Platform, Build & Services

- **Timer completion depends on the process staying alive.** There is no `AlarmManager` fallback; the completion alert fires only from the in-process ticker, and the service is `START_NOT_STICKY` (`PracticeTimerService.kt:106`). If an OEM kills the service mid-session, the user never gets the completion notification — for a 25-minute practice timer this is the core promise. Add `setExactAndAllowWhileIdle` as a belt-and-braces completion alarm.
- **Reminder time changes fire wrong** (`ReminderScheduler.kt:64-74`): `ExistingPeriodicWorkPolicy.UPDATE` preserves the original enqueue time, but `millisUntilNext()` is computed relative to *now* — changing the reminder time days later typically yields a next-run in the past (fires immediately, then anchors wrong). Use cancel + re-enqueue when the time changes. Note also that periodic WorkManager is inherently inexact (doze can slide a 9:00 reminder to 10:40); if precise reminders matter, this needs `AlarmManager` + `SCHEDULE_EXACT_ALARM`.
- **Auto-backup can resurrect phantom timer state**: `allowBackup="true"` with include-everything rules backs up the `timer_state` DataStore; restoring on a new device can produce an instant "session complete" dialog on first launch (interacts with §1.3's prep bug). Exclude `timer_state` — and consider excluding everything, since the app has its own JSON backup.
- **FGS type `specialUse`** is correctly declared for API 34+, but requires a Play Console declaration if ever published, and Google increasingly rejects `specialUse` where a standard type fits.
- **`gradle.properties` contains a machine-specific `org.gradle.java.home`** (Windows absolute path) — breaks every other machine/CI; the foojay toolchain resolver already applied in `settings.gradle.kts` makes it redundant.
- **Release build has R8 explicitly disabled** (`app/build.gradle.kts:45-53`) — no crash risk today, but no shrinking either; if optimization is ever enabled, kotlinx.serialization/Room keep rules are untested.
- **Outdated pins amid otherwise current versions:** `activity-compose 1.8.2` (2023-era; blocks newer predictive-back APIs), `junitExt 1.1.5`, `espresso 3.5.1`.
- **No CI.** Tests only run manually; combined with 58 uncommitted files on `main`, a minimal GitHub Actions workflow (assemble + unit tests) and branch discipline would materially de-risk development.

---

## 6. Code Quality & Test Coverage

### Code quality

- **Layering violations:** domain `Settings.kt` imports `ui.theme.DEFAULT_PALETTE_ID` (domain→UI); both use cases import concrete `data.repository` classes (domain→data), which is precisely why neither has unit tests. Introduce repository interfaces in the domain layer.
- **Duplication that has already drifted:** `isVacationDay` duplicated between scheduler and `ReminderEligibility`; `formatMinutes` has four private copies ("2h 15m") diverging from the shared `Format.kt` ("2 h 15 min") whose KDoc falsely claims centralization; `SessionRating.label()` exists twice; `StreakCalculator`'s two functions are ~90% copy-pasted loops.
- **Magic numbers inline** throughout the scheduler (0.10, 1.35, 1.25, 0.85, 0.15, 1.60, 10, 20); `ratingModifier < 1.25` as a proxy for "not HARD" is especially fragile — change the HARD multiplier and grouping silently breaks. Extract named constants.
- **Stringly-typed vacation dates** (`Settings.vacationStartDate: String?`) parsed with `runCatching` at every consumer — should be `LocalDate?` parsed once at the DataStore boundary with validation.
- **`targetIntervalForLevel` lives on the interface side** (`PracticeScheduler.kt:98`) while all other tuning constants live in `BasicPracticeScheduler` — undermines the "replaceable engine" boundary.
- **Manual DI factory boilerplate ×11 ViewModels** — a shared factory helper (or Hilt) would remove ~15 lines each.
- **`SongDetailScreen` renders full history in an eagerly-composed `Column` + `verticalScroll`** (`:145-249`) — degrades with hundreds of logs; should be a LazyColumn.

### Test coverage map

| Layer | State |
|-------|-------|
| Scheduler | **Excellent** — 802-line test suite, 35 tests |
| Domain helpers (streak, stats, reminder, backup DTOs) | Good |
| DAOs & repositories (instrumented) | Good — the tricky mastery "last-word" reconciliation is the best-tested logic in the app |
| Use cases (instrumented) | Good |
| **TimerController** | **Zero tests** — despite injectable clock/persistence/scope designed for testability, and despite being the most stateful, bug-dense class in the app (§1.3) |
| **Backup round-trip** | **Zero tests** (§1.4) |
| **Room migrations** | **Zero tests** despite exported schemas |
| ViewModels | Zero |
| Compose UI | Zero (`ui-test-junit4` is declared but unused) |
| ReminderScheduler / PracticeTimerService / DataStore persistence | Zero |

**Notable gaps within the strong scheduler suite:** no test for a new song with difficulty 1–2 (would have caught §1.1); **zero tests for `scheduleDoubleSessions` anywhere**; `optionalReviewsEnabled = false` never tested; no negative-days-since, malformed-vacation, or post-vacation pile-up tests; the same-day optional re-review behavior is enshrined by a test rather than prevented.

---

## 7. Recommended Fix Priorities

**Now (correctness, small diffs):**
1. New-song due fix + starvation fix (§1.1) — plus the missing difficulty-1/2 tests.
2. CompletionDialog seeding keys / VM-hoisted dialog state (§1.2).
3. FGS background-start guard + prep-expiry restore fix + unconditional `startForeground` (§1.3).
4. Backup: add missing fields, bump format version (accept 1 with defaults), backup round-trip test (§1.4).
5. Duplicate-key crash on forecast days (§4.2).
6. Vacation date-picker wipe + end ≥ start validation (§4.2, §2.1).

**Next (integrity & robustness):**
7. Transactions in Song/PracticeLog/Schedule repositories and the recalc use case; single debounced + mutex'd recalculation (§3.1, §3.2).
8. Batch settings restore into one `dataStore.edit`, suppress intermediate recalcs during import (§1.4).
9. `rememberSaveable` / VM-state sweep for forms, wizard, dialogs (§4.1).
10. Reminder `CANCEL_AND_REENQUEUE`; AlarmManager fallback for timer completion; exclude `timer_state` from auto-backup (§5).
11. Slot budget awareness after completion + same-day optional-review floor (§2.1).
12. `Dispatchers.IO`/`Default` for backup I/O and Today-page forecast (§4.2).
13. TimerController test suite; Room migration tests.

**Then (structural):**
14. String-resource sweep; accessibility pass.
15. Date-windowed queries + `@Relation` to kill the N+1 and whole-table loads (§3.3).
16. Domain repository interfaces; extract scheduler constants; deduplicate helpers.
17. Minimal CI (assemble + unit tests).

---

## 8. Feature Proposals — Taking Glissanki to the Next Level

Grouped by theme, roughly ordered by value-for-effort within each. Items marked ⭐ are the ones I'd build first — they compound with the app's core spaced-repetition purpose rather than adding surface area.

### 8.1 Smarter scheduling (the core loop)

- ⭐ **Adaptive intervals (Phase 3 of the algorithm report).** Per-song stability that grows with successful, well-rated sessions and shrinks on HARD ratings is the single biggest usefulness upgrade — it's what makes an SRS an SRS. The existing `SongSchedulingState` sketch is sound; FSRS-lite (stability + difficulty, no retrievability curve fitting) is achievable and testable.
- ⭐ **Daily time budget.** Replace/augment `maxSessionsPerDay` with "I have 45 minutes today" — the scheduler packs due songs (with per-song estimated durations) into the budget. Musicians think in minutes, not session counts. A "running short today" quick-adjust on the Today screen would let the scheduler gracefully drop the lowest-priority item instead of the user silently skipping.
- ⭐ **Performance dates / setlist ramping** (deferred in the spec, worth un-deferring). Attach a target date to a song or a setlist ("recital on Aug 15"); the scheduler ramps frequency as the date approaches and relaxes afterward. This is the killer feature for working musicians and students — it converts the app from "maintenance tool" to "preparation tool."
- **Post-vacation ramp-back.** Spread the returning wall of overdue songs across several days (highest-stability songs can wait longest).
- **Interval fuzz** (±10–15%, deterministic) to prevent same-day cohort pile-ups.
- **Schedule explanations** ("Why is this here today?") — the diagnostics from Phase 1 already compute the score decomposition; surfacing it as a tappable sheet builds user trust in the algorithm and is nearly free.

### 8.2 Practice depth (what happens inside a session)

- ⭐ **Sections/spots within a song.** The mastery ladder's early levels are *about* section work, but the song is the atomic unit. Let users define named sections ("development", "coda", "m. 34–52 shift") with their own mastery levels; the scheduler targets the weakest sections during acquisition and whole-piece run-throughs at higher levels. This aligns the tool with how musicians actually practice and is the most differentiating feature available.
- ⭐ **Tempo tracking.** Per-song target tempo and per-session achieved tempo (one extra field in the completion dialog). Levels 3→4 are literally defined by tempo; charting tempo-over-time per song gives the most motivating progress visual a musician can have. Pairs naturally with a simple built-in **metronome** on the timer screen.
- **Warm-up/technique slots.** A configurable non-repertoire block (scales, études) at the start of each day's plan — currently every scheduled minute is repertoire, which no teacher would endorse.
- **Practice-session player mode.** A "Start today's practice" button that walks through the day's queue: timer per song, completion dialog between items, auto-advance. Turns the Today list into a guided session and collapses many taps into a flow.
- **Recording attachments.** One-tap audio recording during/after a session, attached to the log. Self-recording is one of the highest-leverage practice techniques; even without playback analysis, a dated archive of run-throughs is valuable ("listen to last month's take"). Local files fit the local-first principle.

### 8.3 Repertoire & organization

- **Search + tags/setlists.** Text search over the repertoire, plus lightweight tags ("church gig", "jazz", "Grade 5") that double as setlists for the performance-date feature.
- **Per-song reference links & attachments** — a YouTube/IMSLP URL or a sheet-music PDF/photo per song, opened from the detail screen. Small feature, disproportionate daily value.
- **Per-song estimated duration** — feeds the time budget (§8.1) and makes grouped-session splits meaningful.
- **General song notes** (deferred in spec) — persistent notes distinct from session notes ("fingering for m. 12", "use the Peters edition").

### 8.4 Engagement & glanceability

- **Home-screen widget** showing today's queue and streak, with a tap-through to complete. For a daily-habit app this is likely the highest-retention feature per unit effort.
- **Notification actions** — "Mark practiced" / "Open timer" directly on the daily reminder.
- **Practice heatmap calendar** (GitHub-style) on the Stats screen — pairs with streaks and shows patterns streaks can't.
- **Streak forgiveness** — vacation-aware credit (fixing §2.1 item 6) plus perhaps one "rest token" a week, so a single missed day doesn't nuke motivation.

### 8.5 Data & platform

- **Scheduled automatic backups** to a user-chosen SAF folder (daily/weekly, keep last N). Manual-only export means the backup that exists is the one from three months ago. Fits local-first perfectly.
- **CSV export** of logs/stats for spreadsheet users and teachers.
- **Backup merge mode** (deferred in spec) — at minimum, an import preview ("this file: 42 songs, 310 logs, exported 2026-05-01 — replace your 58 songs / 512 logs?") before the silent wipe-and-replace (§3, R1).

---

## Appendix: Sources

Findings were produced by four parallel deep-read audits (domain/scheduler, data layer, UI/ViewModels/navigation, build/services/tests) over the full source tree, with the two highest-severity findings (§1.1, §1.2) re-verified line-by-line against `BasicPracticeScheduler.kt` and `CompletionDialog.kt`. File:line references are to the working tree as of 2026-07-02 (post-M19 with uncommitted style work).
