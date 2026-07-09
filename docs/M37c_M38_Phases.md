# Phase file — Milestone 37c & Milestone 38

Step-by-step execution plan. Each step: delegate to `implementer` (step text + contracts + file
scope) → verify via `test-runner` → on pass, update `PROGRESS.md` + commit → on fail, retry once
with the failure summary → on second failure, delegate to a debugging agent. Security-sensitive
diffs (none currently anticipated — no new permissions, network, or crypto surface) route through a
security-review pass before committing. Splits that don't change other steps/contracts are folded
back into this file in place; splits that *would* change another step or a contract already fixed
here stop for a report rather than improvising.

Branch: `feat/m37c-section-completion-mastery`, forked from `feat/m37b-scheduler-section-targeting`
tip (verify local == origin before forking, per the standing branch-topology check). M38 continues
on a new branch off M37c's tip once M37c is merged-in-spirit (still not merged to `main` — same as
M37a/b, only feature branches get pushed).

---

## Milestone 37c — Completion Dialog: Per-Section Rating + Section-Aware Mastery Reconciliation

### Locked design decisions (do not re-litigate; these resolve the "improvise architecture" risk)

1. **Section mastery is fully independent of song mastery** (unchanged invariant from M37a/M37b): a
   practice log with a non-null `sectionId` updates *only* that section's `masteryLevel`
   (`SectionRepository.setSectionMastery`) — the parent song's `Song.masteryLevel` is untouched.
   Symmetrically, a whole-song log (`sectionId == null`) behaves exactly as it does today (song
   mastery only). `PracticeLogRepository`'s reconciliation therefore branches its *target* (song vs.
   section) on `log.sectionId`, but the "last-word owner" algorithm itself (compare current level to
   the log's `masteryLevelAfter`, revert/apply accordingly) is identical in shape for both targets.
2. **`CompletionForm.Slot` becomes keyed by `(songId, sectionId)`**, not `songId` alone — this is
   forced by the M37b section-split case (multiple `ScheduledTaskSong` rows, same `songId`, distinct
   `sectionId`s) and is the direct mechanism for "per-section rating." A whole-song task still
   produces exactly one `Slot` per song with `sectionId = null`, so this is additive, not a breaking
   change to the single-section-per-song case.
3. **No new "reassign section" UI in the Edit Log dialog.** The acceptance bar is: (a) a
   section-targeted log's `sectionId` survives an edit unchanged (today it's silently nulled — see
   Step 2), and (b) reconciliation on edit/delete targets the correct entity (section vs. song). Users
   cannot retarget which section a log belongs to via Edit Log in this milestone — out of scope, not
   asked for by the acceptance criteria.
4. **Revised after reading the actual code (was: "gains a dependency on `SectionRepository`"):**
   `PracticeLogRepository` gains a direct constructor dependency on **`SectionDao`** (nullable,
   defaulted `null`, exactly mirroring the existing `songSchedulingStateDao: SongSchedulingStateDao? =
   null` pattern), not `SectionRepository`. Rationale: `PracticeLogRepository` already accesses
   `songDao: SongDao` directly rather than going through `SongRepository`, and it already has its own
   `onDataChanged()` hook fired at the end of every write (wired to `scheduleRecalculator.request(...)`
   in `AppContainer`) — adding a `SectionRepository` dependency would introduce a second,
   redundant `onSchedulingDataChanged` trigger path for the same recalculation. Section mastery writes
   go through `sectionDao.getById(id)` / `sectionDao.update(...)` directly (the exact two calls
   `SectionRepository.setSectionMastery` itself makes internally, minus its own hook call — this
   repository's own `onDataChanged()` already covers it). Wired in `AppContainer.kt` as
   `sectionDao = database.sectionDao()` alongside the existing `songDao = database.songDao()` line.

### Step 1 — Plumb `sectionId` through the `PracticeLog` domain model + mappers

**Files:** `domain/model/PracticeLog.kt`, `data/mappers/PracticeLogMappers.kt`.
**Change:** add `sectionId: String? = null` to `PracticeLog` (defaulted — every existing construction
call site, including ~26 test methods in `PracticeLogRepositoryTest.kt`, stays source-compatible).
`PracticeLogMappers.toDomain()`/`toEntity()` map it both directions (the Room column
`PracticeLogEntity.sectionId` already exists since M37a's `MIGRATION_12_13` — no schema change here).
**Pure plumbing, no behavior change.** No DB migration needed.
**Acceptance:** `MappersTest` gets a new "PracticeLogEntity/PracticeLog with a sectionId round-trips"
case (mirrors the existing `ScheduledTaskSongEntity with a sectionId round-trips` test from M37b).
Full existing `PracticeLogRepositoryTest` suite (26 tests) still green untouched — this step must not
change any existing test's expected behavior.

### Step 2 — `PracticeLogRepository`: section-aware create/update/delete reconciliation

**Files:** `data/repository/PracticeLogRepository.kt`, `domain/repository/PracticeLogRepository.kt`
(interface), `di/AppContainer.kt`.
**Change:**
- Interface + impl `createPracticeLog(...)` gains `sectionId: String? = null`. Sets it on the
  constructed `PracticeLogEntity`. Mastery-change branch: if `sectionId != null`, on
  `masteryLevelAfter != masteryLevelBefore` call `sectionRepository.setSectionMastery(sectionId,
  masteryLevelAfter)` and write the `MasteryHistoryEntity` keyed however `SectionEntity`-scoped
  history already works (check `MasteryHistoryEntity` — if it's song-only today, a section-mastery
  change does **not** write to `mastery_history` at all in this milestone; don't invent a new
  section-history table — flag if this looks like it needs one and stop rather than improvise a new
  entity).  If `sectionId == null`, existing song-only path is unchanged byte-for-byte.
- `updatePracticeLog`/`deletePracticeLog`: the "last-word owner" comparison (`song.masteryLevel ==
  existing.masteryLevelAfter`) becomes `(if log.sectionId != null: section's masteryLevel else
  song's masteryLevel) == existing.masteryLevelAfter`, with the write-back going to the matching
  repository call (`sectionRepository.setSectionMastery` vs. `songDao.update`). Constructor takes
  `sectionRepository: SectionRepository`.
- Fix the "edit nulls sectionId" bug directly: since Step 1 added `sectionId` to `PracticeLog`, the
  existing `log.copy(...).toEntity()` round-trip in `updatePracticeLog` now preserves it automatically
  — verify this with a test rather than assuming.
**Acceptance:** new `PracticeLogRepositoryTest` cases mirroring the existing owner/non-owner delete
and edit-reconciliation tests (list above from research), but with `sectionId` set — e.g.
`createPracticeLog_sectionTargeted_updatesSectionMasteryNotSongMastery`,
`deletePracticeLog_sectionMasteryBumpingLog_ownsLevel_revertsSectionLevel`,
`updatePracticeLog_sectionTargetedLog_preservesSectionIdAcrossEdit`. All 26 existing tests still
green. If `MasteryHistoryEntity` turns out to require a schema change to support section-scoped
history, **stop and report** — that's a contract change beyond this step's scope.

### Steps 3–6 — executed as one combined implementer pass

Steps 3 (`CompletionForm.Slot` re-key), 4 (`CompletionDialog`/`SongCompletionInput`), 5
(`CompletePracticeSessionUseCase`), and 6 (ViewModel/screen wiring) are compile-coupled: re-keying
`Slot` to `(songId, sectionId)` immediately breaks `CompletionDialog`'s callbacks, `toInputs()`'s
output shape, and every call site — there is no intermediate state where only Step 3 lands and the
module still compiles. Executed together below as a single delegated task with one commit, rather
than 4 artificially-independent commits that would each leave the build red. Acceptance criteria for
each original step still apply; this is purely an execution-grouping change, not a scope or contract
change.

### Step 3 — `CompletionForm`: `Slot` keyed by `(songId, sectionId)`

**Files:** `ui/components/CompletionForm.kt`.
**Change:** `Slot` gains `val sectionId: String? = null` and `val sectionName: String? = null`
(display only). `open(task, songsById, sectionsBySong: Map<String, List<Section>> = emptyMap())` —
new param — builds one `Slot` per distinct `(songId, sectionId)` pair actually present in
`task.songs`, seeding `mastery` from the matching `Section.masteryLevel` when `sectionId != null` (via
`sectionsBySong[songId]?.firstOrNull { it.id == sectionId }`), else `Song.masteryLevel` as today.
`updateSlot`/`setRating`/`setNotes`/`setMastery`/`setNeedsMoreFrequentPractice` re-key on
`(songId, sectionId)` instead of `songId` alone. `toInputs()` output (`SongCompletionInput`) gains
`sectionId: String? = null` passthrough.
**Acceptance:** `CompletionFormTest` — new case: opening a task with two `ScheduledTaskSong` rows
sharing one `songId` with distinct `sectionId`s produces two independent `Slot`s, and rating one
doesn't touch the other (this is the regression test for the bug research surfaced). Existing
single-slot-per-song tests unchanged/still pass with `sectionId = null` on every slot.

### Step 4 — `CompletionDialog` + `SongCompletionInput`: surface section identity

**Files:** `ui/components/CompletionDialog.kt`, `domain/model/SongCompletionInput.kt`.
**Change:** callbacks re-keyed to `(songId, sectionId, ...)` (or a single stable `slotKey: String`
computed as `"$songId|${sectionId ?: ""}"` if that's a cleaner match to Compose's `key {}` idiom —
implementer's call, follow existing list-key conventions in this file/screen). Slot title renders as
`"$title — $sectionName"` when `sectionName != null`, else `title` unchanged. `SongCompletionInput`
gains `sectionId: String? = null`.
**Acceptance:** no dedicated Compose UI test framework in this repo beyond the state-holder JVM tests
(`CompletionFormTest`) — Step 3's tests are the behavioral coverage; this step is verified by
`assembleDebug` compiling clean plus the manual walkthrough in Step 7.

### Step 5 — `CompletePracticeSessionUseCase`: thread `sectionId` end-to-end

**Files:** `domain/usecase/CompletePracticeSessionUseCase.kt`.
**Change:** in the `for (slot in task.songs)` loop, pass `slot.sectionId` into
`practiceLogRepository.createPracticeLog(...)`. `masteryLevelBefore` for a section-targeted slot
comes from the section's current `masteryLevel` (needs `sectionsBySong`/`SectionRepository` lookup
threaded into this use case — mirror how `songsById` is already available), not the song's. Match
each `SongCompletionInput` to its `task.songs` slot by `(songId, sectionId)` instead of `songId` alone
(today's lookup is presumably `completions.first { it.songId == slot.songId }` — must become
`completions.first { it.songId == slot.songId && it.sectionId == slot.sectionId }`).
**Acceptance:** new instrumented test in whichever file already covers this use case (check for
`CompletePracticeSessionUseCaseTest` — androidTest) covering: a section-split completion writes two
`PracticeLogEntity` rows with distinct `sectionId`s and updates both sections' mastery independently,
song mastery untouched; a whole-song completion is unchanged.

### Step 6 — ViewModel wiring (`TodayViewModel`, `TimerController`)

**Files:** `ui/screens/today/TodayViewModel.kt`, `service/TimerController.kt` (or wherever
`TimerController` lives per M22 — confirm path when implementing), `ui/screens/today/TodayScreen.kt`,
`ui/screens/timer/TimerScreen.kt`.
**Change:** both `completionForm.open(task, songsById)` call sites pass the already-available
`sectionsBySong` (both VMs already fetch it for M37b's scheduling display) as the new 3rd param from
Step 3. Screen-level callback wiring updated to match Step 4's re-keyed callback signatures.
**Acceptance:** `assembleDebug` clean; manual walkthrough (Step 7) exercises this path directly.

### Step 7 — Tests sweep + manual verification + commit

- Run full `testDebugUnitTest` + `connectedDebugAndroidTest`; fix any fallout from the re-keying
  across Steps 3–6 (e.g. any other call site constructing a `Slot` or calling `completionForm.open`
  directly in a test).
- Manual on-device (`Pixel_6_Pro`): reuse the M37b "Section Split Test" song (L2, sections
  Weak A/Weak B at L2, Strong at L5) — trigger its scheduled slot, open the completion dialog, confirm
  **two independent rating rows** (one per weak section, correctly labeled), rate them differently
  (e.g. bump Weak A to L3, leave Weak B at L2), confirm via sqlite that `practice_logs` gets two rows
  with distinct `section_id`s and that `sections.mastery_level` for Weak A alone changed to 3, Weak B
  stayed 2, and the song's own `mastery_level` is untouched. Then complete a plain whole-song task
  (no sections) and confirm single-row behavior is byte-for-byte as before.
- Commit on `feat/m37c-section-completion-mastery`, push feature branch only. Update
  `project_glissanki_status.md` memory: M37 (all of a/b/c) COMPLETE.

---

## Milestone 38 — Tempo Tracking & Metronome

### Locked design decisions

1. **Schema:** `targetTempoBpm: Int? = null` added to both `Song`/`SongEntity` and
   `Section`/`SectionEntity` (mirrors the `estimatedDurationMinutes: Int?` "null = unset" pattern
   already established on `Song`). `PracticeLog`/`PracticeLogEntity` gains `achievedTempoBpm: Int? =
   null`. One migration, `MIGRATION_14_15`, `@Database(version = 15)`. Backup bump alongside
   (`CURRENT_VERSION` +1, new DTO fields defaulted null).
2. **Chart reuse:** `MasterySparklineChart` (`StatsScreen.kt`, currently `private`, `List<Int>` only,
   no x-axis) is extracted into a shared file (`ui/components/SparklineChart.kt` or similar) as a
   generic `List<Int>`-consuming line chart, used both by `StatsScreen` (existing call site, behavior
   unchanged) and a new tempo-over-time chart on `SongDetailScreen`. No x-axis dates are added in this
   milestone (matches the existing sparkline's own scope) — the acceptance criterion is "renders a
   progress chart," not "renders a dated axis."
3. **Metronome scope/lifetime:** the metronome is a Timer-screen-only feature, active strictly while a
   practice session is running (never a standalone always-on tool). It therefore rides on
   `PracticeTimerService`'s existing foreground-service lifetime (already kept alive screen-off per
   M22) rather than introducing a second foreground service — a new `MetronomeController` (app-scoped
   singleton via `AppContainer`, same pattern as `TimerController`) owns BPM/tap-tempo/playing state;
   `PracticeTimerService`'s existing foreground context is reused for audio playback, no new Service
   class. If this scope assumption is wrong (i.e., the metronome must run independent of an active
   session), **that changes Step 8's contract — stop and report before implementing Step 8.**
4. **Audio:** `SoundPool` for tick playback (low-latency, appropriate for short repeated samples) —
   new infra, no existing precedent to match. Tick sound: a short generated/bundled click asset (a
   raw PCM click synthesized at runtime avoids needing a bundled audio asset file — implementer's
   call on which is simpler in this codebase; flag the choice in the step's summary).
5. **Suggestion UI:** reuse `ActionableSnackbarEvents`/`ActionSnackbar` (M34 pattern, already
   non-blocking with a single accept action) for the "hit target tempo 3 sessions running — move to
   L4?" nudge — not the blocking `PostEventPromptViewModel` dialog pattern.

### Step 1 — Schema: `targetTempoBpm` (song + section) + `achievedTempoBpm` (practice log)

**Files:** `SongEntity.kt`, `Song.kt`, `SectionEntity.kt`, `Section.kt`, `PracticeLogEntity.kt`,
`PracticeLog.kt`, `GlissankiDatabase.kt` (`MIGRATION_14_15`, version bump, `.addMigrations(...)`),
`SongMappers`/`SectionMappers`/`PracticeLogMappers` (map new fields both directions), `BackupData.kt`
+ `BackupRepository.kt` (bump `CURRENT_VERSION`, new DTO fields).
**Acceptance:** `GlissankiDatabaseMigrationTest` new `migrate14To15_*` case + extended full-chain test;
`MappersTest` new round-trip cases for all three new fields; `BackupDataTest`/`BackupRepositoryTest`
new round-trip + old-shape-defaults cases (mirrors every prior schema-bump milestone's test shape).

### Step 2 — Song Detail: set/edit target tempo (song + per-section)

**Files:** wherever Song Detail's edit form lives (`SongEditViewModel`/`SongDetailViewModel`,
`SongDetailScreen.kt`, section add/edit dialogs). Per `CLAUDE.md` §4.1: this is user input in an
editable form — must live in `SavedStateHandle`-backed VM state, not plain `remember`, matching the
existing pattern for every other editable song field.
**Acceptance:** `kotlin-test-author`-style VM test for the new field's persistence + state survival
(rotation/process-death simulation per the project's own state-preservation test convention — check
how `estimatedDurationMinutes`'s VM test is structured and mirror it).

### Step 3 — Completion dialog: optional achieved-tempo field

**Files:** `CompletionForm.kt` (`Slot.achievedTempoBpm: Int? = null`, `setAchievedTempoBpm`),
`CompletionDialog.kt` (numeric field + callback), `SongCompletionInput.kt`
(`achievedTempoBpm: Int? = null`), `CompletePracticeSessionUseCase.kt` (thread through to
`createPracticeLog`), `PracticeLogRepository.createPracticeLog` (`achievedTempoBpm` param → entity
field, no mastery-reconciliation interaction — this is a pure data field, not a mastery trigger).
**Acceptance:** `CompletionFormTest` new case; `PracticeLogRepositoryTest` new round-trip case.

### Step 4 — Extract `SparklineChart` as a shared component

**Files:** new `ui/components/SparklineChart.kt` (or similar), `StatsScreen.kt` (updated call site,
behavior-preserving refactor — existing Stats screen tests, if any, must stay green).
**Acceptance:** `assembleDebug` clean, no behavior change to the Stats screen (this is a pure
extraction step) — verify by manual/visual spot-check if no automated UI test covers this screen.

### Step 5 — Song Detail: tempo-over-time chart

**Files:** `SongDetailScreen.kt`, a new aggregator function (mirror `StatsAggregator.masterySparklines()`'s
shape but sourcing `achievedTempoBpm` from this song's practice logs, oldest→newest, skipping null
entries) — likely `StatsAggregator.tempoSparkline(songId)` or a song-detail-local equivalent; check
where `SongDetailViewModel` already aggregates this song's log history and follow that pattern.
**Acceptance:** unit test for the new aggregator function (empty-logs case, all-null-tempo case,
mixed case skips nulls correctly, ordering).

### Step 6 — Metronome: `MetronomeController` (BPM, tap-tempo, time signature, tick playback)

**Files:** new `domain`/`service`-layer `MetronomeController` (app-scoped singleton via
`AppContainer`, mirrors `TimerController`'s construction pattern), `SoundPool`-based tick player.
**Acceptance:** JVM-testable logic (BPM validation/clamping, tap-tempo averaging algorithm, time
signature beat-accent cycling) covered by unit tests; playback itself (`SoundPool`) is not
unit-testable — flag as manual-only.

### Step 7 — Timer screen: metronome UI wired to `MetronomeController`

**Files:** `TimerScreen.kt`, `TimerViewModel.kt`. Defaults BPM to the staged song's (or its
active-lowest-mastery section's, if targeting one per M37b) `targetTempoBpm` when present.
**Acceptance:** manual verification only (Compose UI + audio) — no automated coverage expected here
beyond `assembleDebug`.

### Step 8 — Screen-off coexistence verification + tempo-milestone suggestion nudge

**Files:** verification of Step 6/7 against `PracticeTimerService`'s existing foreground lifetime
(no new service, per the locked decision above — if this is wrong, STOP, this step's contract
changes); new nudge logic (wherever practice-completion side-effects are computed — likely
`CompletePracticeSessionUseCase` or a VM-level check) counting 3 consecutive sessions at/above target
tempo, emitting via `ActionableSnackbarEvents`.
**Acceptance:** unit test for the "3 consecutive sessions at target tempo" trigger logic (exact
boundary: 2 consecutive doesn't fire, 3 fires once, a dip resets the streak); manual verification of
screen-off metronome + timer coexistence on the emulator (best-effort — screen-off audio behavior is
hard to verify on an emulator; note any limitation honestly rather than claiming full verification).

### Final — commit / push / memory

One commit series on `feat/m38-tempo-metronome` (branched off M37c's tip), feature branch push only.
Update `project_glissanki_status.md`: M38 COMPLETE, M39 next (needs fresh go-ahead — not
pre-authorized by this session's "M37c then M38" instruction).
