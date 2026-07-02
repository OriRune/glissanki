# Glissanki — Fix & Improvement Implementation Plan v1

**Date:** 2026-07-02
**Source:** `docs/Glissanki_Code_Review_and_Improvement_Report_v1.md` (all § references below point there)
**Baseline:** Milestone 19 complete (commit `841f95c`), ~58 uncommitted style-polish files on `main`.

This plan continues the numbering of `Glissanki_Implementation_Roadmap_v1.md`, which ended at Milestone 20 ("Testing and Stabilization"). That milestone is **superseded**: its test scenarios are distributed into the milestones below (each milestone carries its own test requirements), and a final stabilization milestone (M31) closes out Phase 3.

**Ground rules for every milestone:**

- One milestone = one branch = one commit series ending in a working build with all tests green.
- Every bug fix lands with a regression test that fails before the fix and passes after.
- Milestones within a phase should be done in order (later ones assume earlier fixes); phases 4–5 milestones can be reordered by taste.

---

## Phase overview

| Phase | Milestones | Theme | Outcome |
|-------|------------|-------|---------|
| 1 | M20–M25 | Critical correctness | The 4 high-severity bugs and all crash paths fixed |
| 2 | M26–M29 | Integrity & robustness | No data corruption paths; rotation-safe UI; reliable background behavior |
| 3 | M30–M31 | Structural quality | Clean architecture, localizable strings, accessibility, stabilization pass |
| 4 | M32–M34 | Scheduler evolution | Adaptive, time-budgeted, trust-building scheduling |
| 5 | M35–M40 | Feature expansion | Performance prep, practice depth, engagement, data tooling |

---

# Phase 1 — Critical Correctness

## Milestone 20 — Repo Hygiene & Safety Net

### Goal
Get the repository into a state where the fix work can proceed safely: committed baseline, portable build, automated tests on every push.

### Tasks
1. Review and commit the ~58 uncommitted style-polish files as their own commit (style work must not tangle with bug fixes).
2. Remove the machine-specific `org.gradle.java.home` from `gradle.properties` (§5) — the foojay toolchain resolver in `settings.gradle.kts` already covers JDK resolution. Verify a clean build afterward.
3. Add minimal CI (GitHub Actions or equivalent): `assembleDebug` + JVM unit tests on push/PR.
4. Adopt branch discipline: each milestone below on its own branch, merged to `main` when green.
5. Update outdated pins flagged in §5: `activity-compose`, `junitExt`, `espresso`. Build + smoke test after each bump.

### Acceptance Criteria
- `main` is clean (`git status` empty) with the style work committed.
- A fresh clone on a machine without the hardcoded JDK path builds successfully.
- CI runs and passes on `main`.

---

## Milestone 21 — Scheduler Correctness Fixes

### Goal
Fix every scheduler correctness bug from §1.1 and §2.1 so the scheduling engine's output can be trusted before deeper algorithm work (Phase 4) builds on it.

### Tasks
1. **New-song due fix (§1.1, HIGH):**
   - Add `dateAdded` to `Song` / `SongEntity` (Room migration v3→v4; backfill existing rows with a sensible default such as the earliest of first-log date or migration date).
   - Compute `daysSince` for never-practiced songs from `dateAdded` so `baseUrgency` grows with calendar time (`BasicPracticeScheduler.kt:181-186`).
   - Exempt never-practiced songs from the score-based due gate: force `isDue = true` (new-song protection — promotes Phase 2 item 3 of the algorithm improvement report to an immediate fix).
2. **Slot budget after completion (§2.1 item 2):** pass today's completed-task count into `SchedulerInput`; subtract it from the slot budget in `BasicPracticeScheduler.kt:240` so `maxSessionsPerDay` is honored across recalculations.
3. **Same-day optional-review floor (§2.1 item 2):** never offer a song as optional review on a day it was already practiced.
4. **Inject the clock into `CompletePracticeSessionUseCase` (§2.1 item 3):** replace hard-coded `Instant.now()`/`LocalDate.now()` with injected clock/date (matching `RecalculateTodayScheduleUseCase`), making the midnight-rollover behavior deterministic and testable.
5. **Clamp negative `daysSince` to 0 (§2.1 item 4)** in `BasicPracticeScheduler.kt:184`.
6. **Vacation window validation (§2.1 item 5):** validate `start ≤ end` at input time (Settings) and make malformed/reversed windows surface an error instead of failing open. (The picker UI half of this lands in M25.)
7. **Deferred-task duplication (§2.1 item 7):** when recalculating, exclude songs that already have a surviving DEFERRED task for today from fresh SCHEDULED insertion.
8. **Streak fixes (§2.1 item 6):** remove the 730-iteration cap (or make it date-based, e.g. walk back to the earliest log); count practice performed during vacation days toward streaks; deduplicate the two ~90%-identical loops in `StreakCalculator` while in there.

### Test Requirements
- New song at difficulty 1 and 2 is due on day one and stays due (regression for §1.1).
- New song's score grows daily from `dateAdded` (starvation regression).
- Completing 1 of N due songs with `maxSessionsPerDay = 2` results in ≤ 2 total sessions today; the completed song is not re-offered the same day.
- Session completed at 00:05 with an injected "yesterday" date logs to the intended day.
- Negative days-since, reversed vacation window, malformed vacation date: all covered.
- Deferred song does not get a duplicate SCHEDULED task.
- 3-year streak reports correctly; practicing through vacation extends the streak.

### Acceptance Criteria
- All new tests green; the existing 35-test scheduler suite still green.
- Manual check: add a difficulty-1 song to a fresh install → it appears in Today immediately.

---

## Milestone 22 — Timer & Foreground Service Reliability

### Goal
Eliminate the timer crash paths and false-completion states (§1.3), and give the timer's core promise (completion alert) a process-death-proof backstop.

### Tasks
1. **Background FGS guard (§1.3):** gate the `startForegroundService` call in `GlissankiApplication.kt:49-60` on foreground state via `ProcessLifecycleOwner` (add `androidx.lifecycle:lifecycle-process`); wrap the call in try/catch for `ForegroundServiceStartNotAllowedException` as defense in depth. When the app is backgrounded during restore, defer service start until the app next comes to foreground (or handle the phase in-process without the FGS).
2. **Prep-expiry restore fix (§1.3):** in `TimerController.kt:374-399`, restore an expired PREP snapshot into RUNNING with the full main duration remaining — never into COMPLETED.
3. **Unconditional `startForeground` (§1.3):** in `PracticeTimerService.kt:89-98`, call `startForeground()` immediately in `onStartCommand` regardless of phase, then `stopSelf()` if the phase is IDLE.
4. **AlarmManager completion fallback (§5):** on entering RUNNING, schedule `setExactAndAllowWhileIdle` for the expected completion time; cancel on pause/cancel/complete. The alarm posts the completion notification if the process/service was killed. Handle the `SCHEDULE_EXACT_ALARM` permission gracefully (fall back to inexact if not granted).
5. **Exclude `timer_state` from Android auto-backup (§5):** add backup/data-extraction rules excluding the timer DataStore (consider excluding everything, since the app has its own JSON backup) — prevents phantom "session complete" on a restored device.
6. **TimerController test suite (§6):** the class was designed for testability (injectable clock/persistence/scope) but has zero tests. Cover: phase transitions, persistence round-trip, restore of fresh/expired RUNNING, restore of fresh/expired PREP (regression for task 2), restore with no snapshot, pause/resume math.

### Acceptance Criteria
- Simulated background process start with a stale RUNNING snapshot does not crash and does not start the FGS.
- Kill the process during the 15-second prep, relaunch → timer resumes as RUNNING, not COMPLETED.
- Start then immediately cancel a timer repeatedly → no `ForegroundServiceDidNotStartInTimeException`.
- With the service force-stopped mid-session, the completion notification still fires (alarm fallback).
- TimerController suite ≥ ~15 tests, all green.

---

## Milestone 23 — Completion Dialog & Dialog State Hoisting

### Goal
Fix the mastery-corruption bug (§1.2) at the root by moving dialog state to the ViewModel layer (the pattern `BackupViewModel` already uses), which also makes these dialogs rotation-safe — the first slice of the §4.1 sweep.

### Tasks
1. **Immediate guard (small diff, do first):** don't render `CompletionDialog` until `songsById` contains every song in the task; key the `remember` blocks in `CompletionDialog.kt:50-73` on `songsById` so late-arriving data reseeds correctly.
2. **Hoist completion-dialog state** into the owning ViewModels (Today and Timer flows): per-song rating/notes/mastery/NMFP live in VM `StateFlow`, seeded when the dialog is requested *and song data is loaded*. The composable becomes stateless.
3. Apply the same VM-state-driven idiom to `UnscheduledLogDialog` and `EditLogDialog` (§4.1) — their content currently dies on rotation.
4. **Standalone-timer dead end (§4.3 item 7):** when a standalone session completes with zero active songs, offer "log as unscheduled practice" (or a clear explanation) instead of discard-only.

### Test Requirements
- ViewModel test: completion state seeded from a level-7 song yields `masteryLevelAfter == 7` when unchanged (regression for §1.2).
- ViewModel test: dialog is not shown while song data is still loading.
- Compose UI test (first in the app — `ui-test-junit4` is already declared): open completion dialog, rotate (recreate activity), notes and mastery selection survive.

### Acceptance Criteria
- Process-death-restore into COMPLETED with slow-loading song data can no longer write mastery level 1 over a higher level.
- Rotating during a completion dialog with typed notes preserves everything.

---

## Milestone 24 — Backup Integrity

### Goal
Make backup export/import lossless, atomic, and covered by round-trip tests (§1.4).

### Tasks
1. **Add missing fields:** `scheduleDoubleSessions` to `BackupSong` (`BackupData.kt:50-64`); `optionalReviewsEnabled` and `userInstruments` to `BackupSettings` (`BackupData.kt:27-47`); restore all three in `BackupRepository.restoreSettings`.
2. **Bump format version to 2** (`BackupRepository.kt:90`); importer accepts version 1 with schema defaults for the missing fields. Reject versions > 2 with a clear message.
3. **Atomic settings restore (§1.4):** batch all settings into a single `dataStore.edit`; suppress `onDataChanged` during import; trigger exactly one schedule recalculation at the end. (M26 adds the general debounce; this milestone needs the import-specific suppression regardless.)
4. **Consistent export snapshot:** wrap the export reads (`BackupRepository.kt:63-98`) in `database.withTransaction`; replace the N+1 per-task song fetches with a joined query.
5. **Guarded timestamp parsing:** wrap every `Instant.parse` in import (`BackupRepository.kt:289-332`) with the same `runCatching` fallback treatment enums get — or validate all timestamps inside `parse()` so a file reported valid cannot later throw.
6. **Round-trip tests (§6):** export → import → field-by-field compare of songs (including `scheduleDoubleSessions`), logs, tasks, mastery history, and all settings; import of a version-1 file; import of a file with a malformed timestamp (graceful error, no partial import).

### Acceptance Criteria
- Export → wipe → import reproduces the exact prior state, including double-session flags, the optional-reviews toggle, and the instrument list.
- Import triggers exactly one recalculation (verifiable via §M26 logging or a counting test double).
- A malformed backup file produces a user-readable error and leaves existing data untouched.

---

## Milestone 25 — Quick UI Bug Sweep

### Goal
Clear the concrete, small-diff UI bugs from §4.2 — crashes first, then broken interactions.

### Tasks
1. **Duplicate LazyColumn key crash (§4.2):** make the forecast item key unique (`TodayScreen.kt:396`) — include a per-draft index or task ordinal so double-session days don't collide. Add the first `scheduleDoubleSessions` scheduler test while here (the feature currently has zero tests anywhere).
2. **Notification deep-link re-fire (§4.2):** clear the nav extra from the intent after consuming it (`MainActivity.kt:71, 137-146`).
3. **Vacation date picker (§4.2):** seed the picker with the stored date; don't overwrite with `null` when confirmed without a selection; enforce end ≥ start in the UI (pairs with M21 task 6).
4. **Autocomplete dropdown (§4.2):** fix `isFocused` handling in `AutocompleteTextField.kt:153-159` so suggestions reappear after selecting one.
5. **Settings stepper races (§4.2):** make increments compute from current stored value (functional update) rather than the collected snapshot (`SettingsScreen.kt:150-177`).
6. **Per-page flow churn (§4.2):** `remember(date)` the `tasksFor(date)` flow (`TodayScreen.kt:300-301`) to stop flicker and redundant Room queries.
7. **Onboarding insets (§4.2):** add system-bar insets handling to `OnboardingScreen.kt:92-98`.
8. **Empty-state centering (§4.2):** fix the no-op `fillMaxSize` inside the unbounded LazyColumn item (`TodayScreen.kt:489-497`), e.g. `fillParentMaxHeight`.
9. **Lost error snackbars (§4.2):** make save/retire/delete on `SongDetailScreen`/`SongEditScreen` await the result before `onBack()`, or route errors through an app-level host that outlives the screen.

### Acceptance Criteria
- Enabling double sessions and swiping to a forecast day containing that song does not crash.
- Rotating after arriving via a reminder notification does not yank the user back to the Timer tab.
- Opening the vacation picker with a stored date shows it; confirming without changes preserves it.
- All fixes verified on device/emulator; new tests green in CI.

**→ Phase 1 exit:** all four high-severity report bugs (§1.1–§1.4) fixed and regression-tested; no known crash paths remain.

---

# Phase 2 — Integrity & Robustness

## Milestone 26 — Transactions & Recalculation Discipline

### Goal
Make every multi-step write atomic and serialize schedule recalculation (§3.1, §3.2, §2.1 item 8) — closing the most likely source of "my schedule looks weird" corruption.

### Tasks
1. Pass the `GlissankiDatabase` handle into `SongRepository`, `PracticeLogRepository`, and `ScheduleRepository`.
2. Wrap in `database.withTransaction`: `createPracticeLog`, `updatePracticeLog`, `deletePracticeLog` (also reorder so the log row is deleted with, not after, its side effects), `insertTask` (+ join rows), and the `RecalculateTodayScheduleUseCase` delete+insert loop.
3. Funnel all `onDataChanged` callbacks in `AppContainer` into a **single debounced (e.g. ~250 ms), `Mutex`-guarded recalculation job**. Burst writes (onboarding save, import, sample-data generation) collapse into one recalculation.
4. Add debug-mode logging of recalculation triggers (feeds the M18 developer tools) so storms are observable.

### Test Requirements
- Instrumented: a failing step inside `createPracticeLog` leaves no partial rows.
- Concurrency test: N parallel `onDataChanged` bursts result in exactly one recalculation and no duplicate tasks for today.
- Existing DAO/repository suites remain green.

### Acceptance Criteria
- No repository performs a multi-step write outside a transaction (grep-verifiable).
- Rapid setting toggles / sample-data generation produce a stable, non-duplicated Today list.

---

## Milestone 27 — State Preservation Sweep

### Goal
Finish §4.1: nothing in the app loses user input on rotation or process death. (M23 already covered the completion/log dialogs.)

### Tasks
1. **Song add/edit form (`SongEditScreen.kt:75-84`):** hoist field state to `SongEditViewModel` with `SavedStateHandle` (or `rememberSaveable`); guard the `LaunchedEffect(song?.id)` re-seed so it runs only when the form is pristine — rotation must not discard uncommitted edits.
2. **Onboarding wizard (`OnboardingScreen.kt:82-90`):** persist step index and all seven draft values (VM + `SavedStateHandle`).
3. **Remaining dialogs:** settings dialogs and any other `remember`-held dialog state → VM-state or `rememberSaveable`.
4. Establish the convention in code review notes / CLAUDE.md: dialog visibility and content live in ViewModel state, not composition-local `remember`.

### Acceptance Criteria
- Rotation (and background-kill via "Don't keep activities") during: song edit, onboarding step 5, any settings dialog — all state survives.
- `rememberSaveable`/SavedStateHandle usage exists where plain `remember` held user input before (grep-verifiable).

---

## Milestone 28 — Background Behavior & Threading

### Goal
Reminders fire at the right time, permissions are asked in context, and no user-visible work runs on the main thread (§5, §4.2, §4.3 item 8).

### Tasks
1. **Reminder rescheduling (§5):** replace `ExistingPeriodicWorkPolicy.UPDATE` with cancel + re-enqueue when the reminder time changes (`ReminderScheduler.kt:64-74`), so `millisUntilNext()` anchors correctly. Document (or implement, if precision matters) the `AlarmManager` + `SCHEDULE_EXACT_ALARM` path for doze-exact reminders.
2. **Notification permission flow (§4.3 item 8):** move the request from cold start (`MainActivity.kt:65-69`) into the onboarding notifications step; migrate to the ActivityResult API with rationale handling; Settings reflects the actual permission state and deep-links to system settings when denied.
3. **Off-main-thread I/O (§4.2):** backup export/import (`BackupViewModel.kt:82-105`) and developer-tools file I/O on `Dispatchers.IO`; Today-screen forecast simulation on `Dispatchers.Default` (mirror the existing `SchedulingViewModel.kt:85` pattern).
4. **Stale `today` (§4.2):** make Today/Timer date handling midnight-safe — observe date changes (e.g. re-read `LocalDate.now()` on resume + a date-change tick) instead of pinning at VM construction; align `TimerController.stageTask` with the Today list's date.
5. **Backup progress (§4.3 item 10):** show an indeterminate progress indicator during import/export instead of only disabled buttons.

### Acceptance Criteria
- Changing the reminder time from 9:00 to 20:00 fires next at 20:00 — not immediately, not at 9:00.
- Fresh install: no permission dialog before the onboarding notifications step; denying it shows an accurate state in Settings.
- Import of a large backup over a slow SAF provider keeps the UI responsive with visible progress.
- App left open across midnight: Today shows the new day; manual tasks insert on the correct date.

---

## Milestone 29 — Data Layer Hardening & Performance

### Goal
Close the §3.3 schema, parsing, and query-shape issues before repertoire sizes and log history grow.

### Tasks
1. **Room migration v4→v5** (v3→v4 was used by M21's `dateAdded`): add indices on `scheduled_task_songs.song_id` and `mastery_history.practice_log_id`.
2. **Migration tests (§6):** add `MigrationTestHelper` coverage for every migration 1→latest (schemas are already exported; this is cheap and permanent).
3. **Date-windowed queries + `@Relation` (§3.3):** stop loading all logs/tasks on every recalculation; scheduler needs only last-practice/rating per song and tasks after each song's last practice. Replace the N+1 `getSongsForTask` with Room `@Transaction` + `@Relation` — this also fixes `observeTasksForDate` not re-emitting on join-table changes.
4. **Fail-safe parsing:** `runCatching` around `LocalDate.parse` in `PracticeLogMappers.kt:26` / `ScheduledTaskMappers.kt:44` (skip corrupt rows, matching the mappers' own KDoc); make `MasteryLevel.fromLevel` clamp/default instead of throwing.
5. **`USER_INSTRUMENTS` delimiter (§3.3):** store as JSON (or unit-separator) with a one-time migration of existing comma-joined values; "Violin, Baroque" must round-trip as one instrument.
6. **SQL literals (§3.3):** pass `'ACTIVE'`/`'SCHEDULED'` as bind parameters from `enum.name` instead of hardcoded strings in `SongDao`/`ScheduledTaskDao`.
7. **Developer-tools fixes (§3.3):** make `simulateMissedDays` idempotent (REPLACE or pre-delete); use one zone consistently for sample-data timestamps vs. `practice_date`; document (or fix) the sample-ID/import collision, e.g. tag generated rows with a dedicated column instead of an ID prefix.

### Acceptance Criteria
- All migration tests pass 1→latest.
- Recalculation queries are date-windowed (no whole-table loads) — verify via Room query logging on a seeded 1,000-log database.
- A hand-corrupted date or `masteryLevel: 8` row degrades gracefully instead of killing a screen.

**→ Phase 2 exit:** every "Next" item from report §7 (items 7–13) is done.

---

# Phase 3 — Structural Quality

## Milestone 30 — Architecture & Code Quality Cleanup

### Goal
Pay down the §6 debt so Phase 4's scheduler work lands on clean foundations.

### Tasks
1. **Domain repository interfaces (§6):** define interfaces in `domain`, implement in `data`, invert the use-case dependencies — then write the previously-impossible unit tests for `CompletePracticeSessionUseCase` and `RecalculateTodayScheduleUseCase` (M21 already injected the clock).
2. **Fix the domain→UI layering violation:** move `DEFAULT_PALETTE_ID` out of `ui.theme` (or store a plain ID in `Settings` and resolve in UI).
3. **Extract scheduler constants (§6):** named constants for 0.10, 1.35, 1.25, 0.85, 0.15, 1.60, the 10/20 thresholds; replace the fragile `ratingModifier < 1.25` "not HARD" proxy with an explicit rating check. Move `targetIntervalForLevel` off the `PracticeScheduler` interface into the implementation.
4. **Deduplicate (§6):** single `isVacationDay`, single `formatMinutes` (fix the `Format.kt` KDoc lie), single `SessionRating.label()`.
5. **Vacation dates as `LocalDate?` (§6):** parse once at the DataStore boundary with validation (completing M21 task 6 / M25 task 3 at the type level).
6. **ViewModel factory helper (§6):** one shared factory utility replacing the ×11 boilerplate.
7. **`SongDetailScreen` history → LazyColumn (§6).**

### Acceptance Criteria
- `domain` has zero imports from `data` or `ui` (grep-verifiable).
- Both use cases have JVM unit tests.
- No duplicated helper implementations remain.

---

## Milestone 31 — Strings, Accessibility & Stabilization

### Goal
Make the app localizable and accessible, then run the full manual test pass the original roadmap's M20 specified.

### Tasks
1. **String-resource sweep (§4.2):** move all user-facing literals to `strings.xml`. Mechanical but large — do it before the Phase 5 features multiply the string count.
2. **Accessibility pass (§4.2):** mark the decorative note motif as not-for-accessibility; meaningful description for the streak flame; deduplicate bottom-bar announcements; `Role.Button` on clickable settings rows; a TalkBack walkthrough of every screen.
3. **Stabilization pass:** execute the original Roadmap M20 test-scenario list end-to-end (repertoire, practice, scheduling, timer, backup) on a physical device, filing/fixing anything found.
4. **R8 decision (§5):** either enable minification with tested keep rules for kotlinx.serialization/Room, or document why it stays off.

### Acceptance Criteria
- `stringResource` used for all UI text; no hardcoded user-facing literals (lint check enabled).
- TalkBack can operate every core flow.
- All original-M20 scenarios pass; release build installs and runs.

**→ Phase 3 exit:** all of report §7 complete. Tag a release (e.g. `v1.0`).

---

# Phase 4 — Scheduler Evolution

*Builds on `docs/Glissanki_Scheduling_Algorithm_Improvement_Report.md` Phases 2–4, sharpened by report §2.2. Ordered so each milestone ships user-visible value alone.*

## Milestone 32 — Scheduling Quality-of-Life

### Goal
Low-risk algorithm improvements that smooth daily load and build user trust (§2.2, §8.1).

### Tasks
1. **Interval fuzz:** ±10–15% deterministic fuzz (hash of songId + date) so same-day cohorts spread out instead of piling up.
2. **Post-vacation ramp-back:** after a vacation ends, spread overdue songs over several days — highest-mastery (most stable) songs wait longest — instead of one wall.
3. **Schedule explanations ("Why is this here today?"):** surface the Phase 1 score decomposition as a tappable sheet per Today item. The diagnostics already exist; this is mostly UI.
4. **Priority-weighted grouped-session split (§2.2):** replace the rounding-minute split in `makeGroupedDraft` with a score-proportional split (e.g. capped 60/40).
5. **Forecast fidelity (§2.2):** decay/reset rating and missed modifiers within the 28-day simulation once a song is "practiced" in it, so the forecast stops overstating load.
6. Remaining algorithm-report Phase 2 items not already landed (EASY over-reward guard, etc.).

### Acceptance Criteria
- Seeding 10 songs on the same day no longer produces synchronized pile-up days (scheduler test over a 30-day simulation).
- Ending a 2-week vacation with 15 songs due spreads them across ≥ 3 days.
- Every Today item can explain its own score.

---

## Milestone 33 — Adaptive Intervals ⭐

### Goal
The single biggest usefulness upgrade (§8.1): per-song intervals that respond to performance — what makes an SRS an SRS.

### Tasks
1. Implement `SongSchedulingState` (per the algorithm report's Phase 3 sketch) as an FSRS-lite model: per-song **stability** that grows with successful well-rated sessions and shrinks on HARD; per-song **difficulty/ease** adjusted by rating history (not just the last rating — fixes §2.2's "one-shot nudge").
2. Room migration adding the scheduling-state table/columns; backfill from existing practice-log history (a deterministic replay function — also the core test fixture).
3. Effective interval = mastery-level target interval modulated by stability; mastery level remains the user-controlled anchor (never auto-changed — preserve the spec's "mastery is the user's judgment" principle).
4. Separate `isDue` from ordering (§2.2): due-ness from base urgency + flags; the full modifier score orders the list. This retires the class of bugs behind §1.1 permanently.
5. Lapse handling: a HARD rating meaningfully shortens the next interval.
6. Feature flag in Developer Mode to A/B the old and new engines against the same repertoire (the `PracticeScheduler` interface exists exactly for this).
7. Include scheduling state in backup (format version 3, accepting v1/v2).

### Acceptance Criteria
- 50× EASY on an L5 song grows its interval well beyond 5 days; one HARD pulls the next review closer.
- Replay-based tests: identical log history always produces identical scheduling state.
- Backup round-trip preserves scheduling state; old engine remains selectable in dev mode.

---

## Milestone 34 — Daily Time Budget ⭐

### Goal
Schedule in minutes, not session counts (§8.1) — matching how musicians actually plan practice.

### Tasks
1. **Per-song estimated duration** field (edit screen + sensible default from `sessionLengthMinutes`) — also feeds grouped-session splits (§8.3).
2. Settings: daily practice-time budget (default derived from current `maxSessionsPerDay × sessionLengthMinutes` so upgrades are behavior-neutral); keep `maxSessionsPerDay` as a secondary cap.
3. Scheduler packs due songs by priority into the budget (greedy by score is sufficient; no need for optimal bin-packing).
4. **"Running short today"** quick-adjust on the Today screen: shrink today's budget and let the scheduler drop the lowest-priority items visibly, instead of the user silently skipping.
5. Update forecast and Stats to display minutes.

### Acceptance Criteria
- A 45-minute budget with 60 minutes of due songs schedules the top-priority ~45 minutes; the remainder appear as clearly-labeled overflow/optional.
- Shrinking today's budget mid-day removes the lowest-priority uncompleted items with an undo snackbar.

---

# Phase 5 — Feature Expansion

*Report §8. Milestones ordered by value-for-effort; independent enough to reorder.*

## Milestone 35 — Repertoire Search, Tags & Setlists

### Goal
Make large repertoires navigable (§8.3) and lay the data model for performance dates.

### Tasks
1. Text search over title/composer/arranger on the Repertoire screen.
2. Lightweight tags on songs (chip input; migration for a tag table); filter by tag.
3. Setlists as named tag-like collections (data model shared with M36).
4. Swipe actions on repertoire rows (retire/delete with undo — extends M25's snackbar work).
5. **General song notes** (§8.3, deferred in the spec): persistent per-song notes distinct from session notes.
6. **Per-song reference links** (§8.3): URL(s) per song, opened from the detail screen.

### Acceptance Criteria
- Search finds songs by partial title/composer; tag filters combine with existing sort/grouping.
- Retire via swipe is undoable.

---

## Milestone 36 — Performance Dates & Setlist Ramping ⭐

### Goal
The "killer feature for working musicians" (§8.1): convert Glissanki from maintenance tool to preparation tool.

### Tasks
1. Attach a target date to a song or setlist ("recital Aug 15").
2. Scheduler ramp: as the date approaches, frequency increases for attached songs (a multiplier curve over the final N weeks — constants extracted per M30 conventions); after the date, relax back to normal (feed into M33's stability rather than fighting it).
3. Today screen and forecast badge performance-bound songs ("Recital in 12 days").
4. Post-event prompt: keep the setlist in rotation, or relax it.
5. Backup format carries performance dates.

### Acceptance Criteria
- A setlist dated 4 weeks out visibly increases those songs' scheduling frequency week over week (simulation test).
- After the date passes, frequency returns to stability-driven intervals.

---

## Milestone 37 — Sections & Spots Within a Song ⭐

### Goal
Align the atomic unit with how musicians practice (§8.2): the mastery ladder's early levels are about section work, but the scheduler can only see whole songs.

### Tasks
1. Data model: named sections per song ("development", "m. 34–52 shift"), each with its own mastery level and practice history (migration; backup format bump).
2. Scheduler: during acquisition (L1–L4) target the weakest sections; at higher levels schedule whole-piece run-throughs. Section work consumes time from the song's slot/budget.
3. Completion dialog: per-section rating when a session targeted sections.
4. Song detail: section list with mastery indicators; add/edit/retire sections.
5. Keep it optional — songs without sections behave exactly as today (zero migration burden on existing users).

### Acceptance Criteria
- A song with three sections at L2/L2/L5 gets its weak sections scheduled preferentially.
- Songs without sections are byte-for-byte unaffected in scheduling behavior (regression suite green).

---

## Milestone 38 — Tempo Tracking & Metronome ⭐

### Goal
Levels 3→4 are literally defined by tempo (§8.2); make progress measurable and give the timer screen a practice tool.

### Tasks
1. Per-song (and per-section, from M37) target tempo; per-session achieved tempo as one optional field in the completion dialog.
2. Tempo-over-time chart on the song detail screen (reuse the M15 chart components).
3. Simple metronome on the timer screen: BPM, tap-tempo, time signature, audio via a low-latency player; defaults to the staged song's target tempo. Must coexist with the running session timer.
4. Tempo milestones can suggest (never auto-apply) a mastery-level change ("You've hit target tempo three sessions running — move to L4?").

### Acceptance Criteria
- Logging tempo across sessions renders a progress chart.
- Metronome runs accurately alongside an active session timer with the screen off (verify against the M22 service work).

---

## Milestone 39 — Engagement & Glanceability

### Goal
Daily-habit surface area (§8.4): make the app useful without opening it.

### Tasks
1. **Home-screen widget** (Glance): today's queue + streak, tap-through to complete — per the report, the highest-retention feature per unit effort.
2. **Notification actions** on the daily reminder: "Open timer" / "Mark practiced" (the latter opens the completion dialog rather than silently logging).
3. **Practice heatmap calendar** (GitHub-style) on the Stats screen.
4. **Streak forgiveness:** one configurable "rest token" per week; vacation-aware credit already fixed in M21 — surface it in the streak UI.
5. **Practice-session player mode** (§8.2): "Start today's practice" walks the queue — timer per song, completion dialog between, auto-advance.

### Acceptance Criteria
- Widget shows live queue/streak and survives reboot; tapping a song deep-links correctly (no M25-style intent re-fire regressions).
- Player mode completes a 3-song day end-to-end without returning to the Today list.

---

## Milestone 40 — Data Tooling

### Goal
Round out the local-first data story (§8.5).

### Tasks
1. **Scheduled automatic backups** to a user-chosen SAF folder (daily/weekly via WorkManager, keep last N, silent failure surfaced in Settings).
2. **Import preview:** before wipe-and-replace, show "this file: 42 songs, 310 logs, exported 2026-05-01 — replace your 58 songs / 512 logs?".
3. **CSV export** of logs/stats for spreadsheets and teachers.
4. (Stretch) Backup **merge mode** — deferred in the spec; preview infrastructure from task 2 is the prerequisite.
5. **Recording attachments** (§8.2, stretch): one-tap audio recording attached to a log, stored locally; include/exclude toggle for backups (size).

### Acceptance Criteria
- Auto-backup produces valid, importable files on schedule and prunes to N.
- Import always shows the preview; cancel leaves data untouched.

---

# Sequencing summary

```
Phase 1  M20 hygiene → M21 scheduler → M22 timer → M23 dialogs → M24 backup → M25 UI sweep
Phase 2  M26 transactions → M27 state → M28 background → M29 data layer
Phase 3  M30 architecture → M31 strings/a11y/stabilize  → tag v1.0
Phase 4  M32 sched QoL → M33 adaptive intervals ⭐ → M34 time budget ⭐
Phase 5  M35 search/tags → M36 performance dates ⭐ → M37 sections ⭐
         → M38 tempo/metronome ⭐ → M39 engagement → M40 data tools
```

Dependencies worth respecting even if reordering:
- M21 before M32/M33 (algorithm work assumes the correctness fixes).
- M23 + M27 before M37/M38 (new dialog fields must land on the VM-state pattern, not `remember`).
- M26 before M40 (auto-backup writes concurrently with app writes).
- M34 (durations) before or with M36/M37 (budget packing uses them).
- Every backup-format change (M33, M36, M37) bumps the version and keeps older versions importable — M24 establishes the pattern.
