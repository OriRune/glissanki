# Phase file — Milestone 39 & Milestone 40

Same execution model as `docs/M37c_M38_Phases.md`: delegate each step to a general-purpose agent
acting as "implementer" → verify with a general-purpose agent acting as "test-runner" (or trust
thorough self-verification for low-risk steps) → commit. Split oversized steps into lettered
substeps recorded back into this file. Stop and report on any contract-changing split.

Research for both milestones (Explore agents against the actual current codebase, not improvised
from the one-paragraph spec) is summarized in each milestone's "Locked design decisions" section
below before its steps.

---

## Milestone 39 — Engagement & Glanceability

### Research summary (confirmed this session)

- **Home-screen widget (Glance)**: 100% greenfield. No Glance dependency in `libs.versions.toml`, no
  widget code, no manifest `<receiver>` for an `AppWidgetProvider` anywhere.
- **Notification actions**: 100% greenfield. `buildReminderNotification` (`ReminderNotifications.kt`)
  has zero `addAction()` calls today — plain tap-to-open. Two structural precedents exist to borrow
  from but neither does what's needed as-is: `PracticeTimerService.pauseIntent`-style
  `PendingIntent.getService` (action buttons on a foreground-service notification) and
  `TimerCompletionAlarmReceiver` (a `BroadcastReceiver` + manifest entry + `PendingIntent.getBroadcast`
  precedent, but it only posts a notification today — it deliberately avoids touching `TimerController`
  because of cold-process-restart races, per its own KDoc).
- **Practice heatmap**: `StatsAggregator.kt` has no day-level aggregation today — `weeklyBuckets` is
  the finest granularity. `PracticeLog.practiceDate` is already the raw data needed; a new
  `dailyPracticeMinutes`-style pure function is needed, following `StatsAggregator`'s existing
  "pure object, no repositories, no Android context" convention.
- **Streak forgiveness ("rest token")**: 100% greenfield — no schema, no settings field, no UI (grep
  for "rest token"/"restToken"/"forgiveness" found zero code hits). Streak itself is never stored —
  `StreakCalculator` (pure object) derives it at read time from `PracticeLog.practiceDate` sets +
  `Settings`. Two read-only UI surfaces exist today: Stats screen `SummarySection` and a Today-screen
  flame chip (`TodayScreen.kt`, `TodayViewModel.streak: StateFlow<Int>`).
- **Practice-session player mode**: 100% new work. `TimerController` is an app-scoped singleton
  handling exactly ONE task per cycle (`IDLE → PREP → RUNNING ⇄ PAUSED → COMPLETED → IDLE`, no queue
  concept at all) — `completeScheduled()` calls `resetToIdle()` which returns to standalone mode, it
  does not advance to a next task. Nothing today captures "today's ordered queue" outside of the
  per-`DayPage` `tasks` Flow in `TodayScreen`.
- **Deep-linking / M25 regression class**: `MainActivity.kt` has exactly one nav-target value today
  (`EXTRA_NAV_TARGET` / `NAV_TARGET_TIMER`), cleared via `intent.removeExtra(...)` in both `onCreate`
  and `onNewIntent`, plus a second "consume once" layer nulling the Compose-side `pendingNavTarget`
  after the one-shot `LaunchedEffect` fires. A widget/notification tap-through needs a NEW extra value
  and must replicate BOTH halves of this pattern to avoid reintroducing the exact bug M25 fixed.
- **Correction to the spec's framing**: the app does NOT use Hilt — DI is a manual `AppContainer` +
  `glissankiViewModelFactory` pattern throughout. Any M39 work assumes this, not Hilt-injected Workers
  (WorkManager Workers in this app reach dependencies via `applicationContext as GlissankiApplication`
  → `.container.xRepository`, see `DailyReminderWorker`).

### Locked design decisions

1. **Widget data path**: the Glance widget reads via a lightweight one-shot suspend query (mirroring
   `TodayViewModel.buildSchedulerInput`'s existing one-shot-snapshot idiom, not a live StateFlow
   collector — Glance widgets rebuild their content on each `GlanceAppWidget.provideGlance` call, they
   don't hold a long-lived Compose composition) directly against `AppContainer`'s repositories
   (`ScheduleRepository`/`SongRepository`/`StreakCalculator`), reached the same way `DailyReminderWorker`
   reaches its dependencies (`applicationContext as GlissankiApplication`).
2. **Widget tap-through**: reuses/extends the existing `EXTRA_NAV_TARGET` mechanism — a new
   `NAV_TARGET_COMPLETE_TASK` value plus a task-id extra, with BOTH halves of the M25 fix replicated
   (Intent-extra clear in `onCreate`/`onNewIntent`, Compose-side one-shot consumption).
3. **Notification actions**: "Open timer" reuses the existing tap-to-`MainActivity`-with-nav-target
   pattern (no new receiver needed — it's just a differently-labeled action button using the same
   `PendingIntent.getActivity` shape already used for the notification's own tap target). "Mark
   practiced" needs a NEW `BroadcastReceiver` (a sibling to `TimerCompletionAlarmReceiver`, not a reuse
   of it) that opens `MainActivity` with a nav-target driving straight to the completion dialog for
   today's first pending task — NOT direct domain-logic invocation from the receiver itself (mirroring
   `TimerCompletionAlarmReceiver`'s own documented rationale for avoiding cold-process-restart races:
   receivers should do the minimum, hand off to the Activity/ViewModel layer for anything stateful).
4. **Heatmap granularity**: day-level practiced-minutes buckets, going back a fixed window (90 days —
   long enough for a meaningful GitHub-style heatmap, short enough to keep the query/render cheap;
   revisit if the implementer finds a different existing convention for "how far back" elsewhere in
   Stats, e.g. `weeklyBuckets`'s existing `weeks: Int = 12` default — flag if 90 days conflicts with
   an established windowing convention rather than picking a number in isolation).
5. **Rest token**: a new persisted `Int` setting (`restTokensRemaining`, weekly-reset — reset logic
   lives in `StreakCalculator` or a new pure helper, NOT a scheduled job, since it's cheap to compute
   at read time: "how many Mondays have passed since last reset" style, avoiding yet another
   WorkManager job for something this can derive from `LocalDate.now()`). One token can be spent to
   convert what would otherwise be a streak-breaking gap day into a `COUNTED` day in
   `StreakCalculator.classifyDay` — this is an ADDITIVE new `DayResult` path alongside the existing
   vacation-day handling, not a replacement for it (vacation credit and rest-token credit are
   independent mechanisms per the spec's own wording: "vacation-aware credit already fixed in M21 —
   surface it in the streak UI" implies M39's job re: vacation is UI-surfacing only, not logic
   changes; rest token is the only new *logic*).
6. **Player mode**: a new `PlayerModeController` (or extend `TimerController` — implementer's call
   after reading `TimerController`'s exact current size/complexity; if it's already large, prefer a
   thin wrapper that captures the day's task queue and drives `TimerController.stageTask`/`start` in
   sequence over inlining queue logic into `TimerController` itself, to avoid bloating a class that
   M22 already hardened carefully around FGS timing) that captures `today`'s ordered pending-task list
   once at player-mode start, and on each `completeScheduled()`/`resetToIdle()` cycle, automatically
   stages the next task and restarts — with new UI state for "song N of M" and suppressing the
   normal return-to-Today-list navigation between songs.

### Steps

**Step 1 — Heatmap: day-level aggregation + Stats screen section**
Files: `StatsAggregator.kt` (new `dailyPracticeMinutes(logs, today, days = 90): List<DayBucket>`,
pure function, matches existing convention), `StatsViewModel.kt` (wire into the existing `combine`),
`StatsScreen.kt` (new `PracticeHeatmap` composable + section, GitHub-style grid — reuse Compose
primitives, not a new charting library dependency). Lowest-risk step, no schema change, good first
step to build momentum before the greenfield-heavy ones.
Acceptance: unit test for `dailyPracticeMinutes` (empty logs, single day, multi-day, gap days show
zero); manual/visual spot-check of the rendered grid (no automated Compose UI test expected for a
static grid, matching Stats screen's existing test coverage level).

**Step 2 — Streak forgiveness: rest token**
Files: new setting field (`SettingsDataStore`/`Settings`/`SettingsRepository` — mirror an existing
Int setting's exact wiring), `StreakCalculator.kt` (new `DayResult`-adjacent rest-token-spend path in
`classifyDay`, additive alongside vacation handling), Stats screen + Today screen streak UI (surface
"tokens remaining" + vacation-aware credit, per the spec's explicit ask to surface M21's existing
vacation credit in the UI — check current UI doesn't already show it before adding, this may be a
smaller UI-only task than the streak-logic half).
Acceptance: unit tests for the weekly-reset boundary (exact Monday-rollover math) and the
token-spend-converts-a-gap-to-counted path, plus a token-exhausted case (no free pass once tokens run
out); existing `StreakCalculator` tests (vacation-day, gap-day cases) must remain green unchanged.

**Step 3 — Notification actions: "Open timer"**
Files: `ReminderNotifications.kt` (add the action button, reusing the existing tap-to-MainActivity
`PendingIntent.getActivity` pattern with the existing `NAV_TARGET_TIMER` value — this is UI-only,
no new receiver).
Acceptance: manual verification (notification actions aren't unit-testable) — confirm tapping "Open
timer" from a real posted notification navigates to the Timer tab, matching the notification's own
default tap behavior today (should be near-identical wiring, low risk).

**Step 4 — Notification actions: "Mark practiced" + widget tap-through shared plumbing**
Files: `MainActivity.kt` (new `NAV_TARGET_COMPLETE_TASK` value + task-id extra, replicating BOTH
halves of the M25 intent-clear fix), new `BroadcastReceiver` (sibling to
`TimerCompletionAlarmReceiver`, manifest `<receiver>` entry) that fires an Activity intent carrying
the new nav-target rather than touching domain logic directly, `GlissankiApp`'s nav-target
`LaunchedEffect` (extend to handle the new value by opening the completion dialog for the relevant
task). This step establishes the shared "deep-link straight to a specific action" plumbing that
Step 5 (widget) also needs — do this before the widget step, not after, so the widget can reuse it
rather than duplicating deep-link logic.
Acceptance: instrumented test mirroring however M25's original fix was tested (if a test exists for
the nav-target-consumed-once behavior, extend it for the new value); manual verification that
tapping "Mark practiced" opens the completion dialog for the right task, and that a rotation
immediately after does NOT re-fire it (the exact M25 regression class).

**Step 5 — Home-screen widget (Glance) — pre-split into 3 substeps (decided before dispatch, given
this is the largest, most greenfield piece of the whole plan: new Gradle dependency, new
manifest-registered receiver/widget classes, new layout code, new data-fetch path, and new
tap-through wiring, all with zero existing precedent to mirror)**

- **Step 5a — dependency + minimal skeleton**: add the Glance dependency
  (`libs.versions.toml` + `app/build.gradle.kts`), a bare `GlanceAppWidgetReceiver`/`GlanceAppWidget`
  pair rendering static placeholder content (e.g. "Glissanki" + a fixed string), the manifest
  `<receiver>` entry + `appwidget-provider` XML (min size, resize behavior, update period — Glance
  widgets are typically manually-updated via `GlanceAppWidget.update()` rather than a periodic
  `updatePeriodMillis`, given the data changes on user action, not on a timer — confirm this is right
  for Glance's actual API rather than assuming AppWidget-classic conventions carry over 1:1).
  Acceptance: the widget can be added to the emulator's home screen and renders the placeholder
  content, with no data wiring yet.
- **Step 5b — real data wiring**: the widget's `provideGlance` reads today's queue + streak via a
  one-shot suspend query against `AppContainer`'s repositories (mirroring
  `TodayViewModel.buildSchedulerInput`'s one-shot-snapshot idiom, reached the same way
  `DailyReminderWorker` reaches its dependencies: `context.applicationContext as
  GlissankiApplication` → `.container.xRepository`), rendering the actual queue/streak instead of
  the placeholder. Triggering a widget refresh after data changes (completing a task, a new day
  starting) needs its own mechanism — check Glance's actual update-triggering API
  (`GlanceAppWidgetManager`/`updateAll`) and wire it from wherever completions/day-rollover already
  happen, rather than relying on a blind periodic poll.
  Acceptance: widget shows live queue/streak, updates after completing a task from within the app.
- **Step 5c — tap-through + reboot survival**: a song/task tap in the widget deep-links using Step
  4's `NAV_TARGET_MARK_PRACTICED` plumbing (or a new nav-target value if tapping a specific song in
  the widget should open something more specific than "the first pending task" — your call once you
  see the actual widget layout's tap granularity). Verify reboot-survival — Glance widgets
  re-`provideGlance` automatically after `ACTION_BOOT_COMPLETED`-driven system restarts as long as
  the receiver is correctly registered, so this is mostly a registration-correctness check, not new
  code; confirm on the emulator via `adb reboot` (check this is actually reliable/fast enough on the
  target emulator before committing to it as the verification method — an `am broadcast` simulation
  of `ACTION_BOOT_COMPLETED` may be a more practical substitute if a full `adb reboot` proves slow or
  flaky in this environment).
  Acceptance (per spec): "Widget shows live queue/streak and survives reboot; tapping a song
  deep-links correctly (no M25-style intent re-fire regressions)" — fully satisfied by the end of
  this substep.

**Step 6 — Practice-session player mode — pre-split into 2 substeps (decided before dispatch:
`TimerController.kt` is already 568 lines, carefully hardened around M22's FGS timing; queue-capture
logic and UI are naturally separable and this avoids one oversized implementer pass touching both a
new controller class and two screens at once)**

- **Step 6a — `PlayerModeController` (queue capture + auto-advance logic, no new UI)**: a new
  app-scoped `PlayerModeController` (sibling to `TimerController`/`MetronomeController`, NOT an
  extension of `TimerController` itself, per the locked decision above) that: captures today's
  ordered pending-task queue once at player-mode start; on each
  `TimerController.completeScheduled()`/`resetToIdle()` cycle, automatically calls
  `TimerController.stageTask`+`start()` for the next queued task; exposes state for "song N of M" and
  a "player mode active" flag `TimerViewModel`/`TimerScreen` can react to later. Wire into
  `AppContainer` the same way `MetronomeController` was. No screen changes yet — this substep is
  verified via whatever test infrastructure `TimerControllerTest.kt` already has (a `PlayerModeController`
  test double or real instance driving `TimerController` through 3 fake tasks, asserting auto-advance
  actually happens and stops correctly after the last task).
  Acceptance: the controller alone, unit/instrumented-tested, correctly auto-advances through a
  captured queue with no manual `stageTask` calls needed between songs.

- **Step 6b — UI: "Start today's practice" entry point + song-N-of-M display + suppressed
  navigation**: `TodayScreen.kt` gets a new "Start today's practice" action (near the existing
  Add-next-recommended/Log-unscheduled buttons) that starts player mode. `TimerScreen.kt`/
  `TimerViewModel.kt` render "Song N of M" when player mode is active and suppress whatever the
  normal single-song completion flow currently does that would return the user to the Today list
  between songs (check what that current behavior actually is first — do NOT assume, read
  `TimerController`/`TimerViewModel`'s existing completion/reset flow before deciding what
  "suppressing" means concretely here).
  Acceptance (per spec): "Player mode completes a 3-song day end-to-end without returning to the
  Today list" — manual walkthrough with a 3-song seeded day, confirming this exact criterion.

**Final — commit/push/memory**
Full verification sweep, manual walkthrough of all 5 acceptance-criteria scenarios, commit series on
`feat/m39-engagement-glanceability` (off M38's tip), push feature branch only, update
`project_glissanki_status.md`.

---

## Milestone 40 — Data Tooling

### Research summary (confirmed this session)

- **Backup infrastructure**: `BackupRepository` has `exportBackup`/`serialize`/`parse`/`resetSchedule`/
  `deletePracticeHistory`/`deleteAllData`/`importBackup` — no dedicated preview/peek function, but
  **partial preview already exists** one layer up in `BackupViewModel.prepareImport(uri)` →
  `State.AwaitingConfirmation(backup, songCount, logCount)`, shown via a `ConfirmDialog` before
  `confirmImport()` actually wipes-and-replaces. The gap vs. the spec's exact wording ("this file: 42
  songs, 310 logs, exported 2026-05-01 — replace your 58 songs / 512 logs?") is: (a) no `exportedAt`
  date shown, (b) no CURRENT on-device counts shown to contrast against — only the incoming file's.
- **SAF usage**: only single-file `CreateDocument`/`OpenDocument` pickers exist today
  (`SettingsScreen.kt:114-120`) — no `ACTION_OPEN_DOCUMENT_TREE`, no `DocumentFile`, no persisted
  tree-URI, no `takePersistableUriPermission` call anywhere. Auto-backup needs all of this net-new.
- **WorkManager**: already a dependency, already used (`ReminderScheduler`/`DailyReminderWorker` —
  exact skeleton to mirror: `CoroutineWorker` reaching deps via `applicationContext as
  GlissankiApplication`, `PeriodicWorkRequestBuilder`, `enqueueUniquePeriodicWork` with a unique work
  name). This is the one piece of M40 that is NOT greenfield.
- **CSV export**: 100% greenfield, zero precedent anywhere in source.
- **Settings screen**: existing "Data" section (`SettingsScreen.kt`, flat `DataActionRow`s: Export,
  Import, Reset schedule, Delete history, Delete all) is where new auto-backup settings (frequency,
  keep-last-N, chosen folder, last-backup status) would slot in as a new subsection. Two separate
  persistence mechanisms exist and must not be conflated: general settings go through
  `data.settings.SettingsRepository` (DataStore-backed); backup-ACTION state is `BackupViewModel`'s own
  transient `MutableStateFlow<State>` (not persisted). New auto-backup config is persisted settings
  (mirror `SettingsRepository`'s existing per-field setter pattern); "last backup succeeded/failed at"
  is also plausibly a persisted DataStore field (no existing app-wide toast/banner system to reuse for
  "silent failure surfaced in Settings" — it needs to be a piece of read state directly in the
  Settings screen, not a transient notification).
- **Audio recording**: 100% greenfield (task 5, stretch) — zero `MediaRecorder`/`AudioRecord` usage
  anywhere, no attachment field on any backup DTO.

### Locked design decisions

1. **SAF folder persistence**: `ACTION_OPEN_DOCUMENT_TREE` picker (new) → `takePersistableUriPermission`
  (new — nothing in this codebase does this yet, don't skip it, an un-persisted grant is lost on
  reboot) → store the resulting tree URI string in `SettingsRepository`'s DataStore (mirroring its
  existing string-field pattern) → `DocumentFile.fromTreeUri(...)` to create/list/delete backup files
  inside it for daily/weekly writes and "keep last N" pruning.
2. **WorkManager mirror**: new `AutoBackupWorker` (CoroutineWorker, same `applicationContext as
  GlissankiApplication` dependency-reach idiom as `DailyReminderWorker`) + new `BackupScheduler`
  (mirrors `ReminderScheduler`'s `PeriodicWorkRequestBuilder`/`enqueueUniquePeriodicWork` shape,
  daily-or-weekly per the user's chosen frequency setting, `ExistingPeriodicWorkPolicy` re-enqueue on
  frequency change).
3. **Import preview upgrade**: extend the EXISTING `BackupViewModel.State.AwaitingConfirmation` (don't
  replace it) with `exportedAt: Instant` (already on `GlissankiBackup` per every prior milestone's
  version-bump convention — confirm it's already there, it should be) and current on-device
  `currentSongCount`/`currentLogCount` (a cheap `songRepository`/`practiceLogRepository` count query
  at `prepareImport` time, mirroring however `totalCount()`/similar already exists on
  `PracticeLogRepository`). Update the `ConfirmDialog`'s copy/string resources to show both the
  incoming file's export date and the contrast counts.
4. **CSV export**: a new pure `CsvExporter` object (mirrors `StatsAggregator`'s "pure object, no
  repositories" convention) taking already-loaded `List<PracticeLog>`/`List<Song>` and producing a CSV
  string, triggered from Settings via the existing `CreateDocument` single-file picker pattern (no SAF
  tree needed for a one-shot manual export, unlike auto-backup).
5. **Silent-failure surfacing**: a new persisted DataStore field (`lastAutoBackupStatus`: succeeded /
   timestamp, or failed / timestamp + a short reason string) read directly into a new Settings
   "Auto-backup" subsection row — no new app-wide notification system invented for this.
6. **Recording attachments (stretch, task 5)**: explicitly deferred to its own step at the END of M40,
   after tasks 1-3 (the acceptance-criteria-bearing tasks) are done and verified — task 4 (merge mode)
   and task 5 (recording attachments) are BOTH marked stretch/deferred in the spec itself, so they are
   lower priority than getting auto-backup/preview/CSV solid. If time/context runs out, it is
   acceptable to stop after Step 5 below and report M40's core (tasks 1-3) complete with tasks 4-5
   explicitly deferred, rather than rushing greenfield audio-recording code.

### Steps

**Step 1 — Import preview upgrade (smallest, no new infra, do first)**
Files: `BackupViewModel.kt` (`AwaitingConfirmation` gains `exportedAt`/current counts),
`SettingsScreen.kt` (dialog copy), string resources. Verify `GlissankiBackup.exportedAt` already
exists (it should, per every prior backup-version-bump milestone) before assuming it needs adding.
Acceptance: manual verification of the upgraded confirmation dialog copy; existing
`BackupViewModel`/`BackupRepository` tests extended if the state shape changed.

**Step 2 — CSV export**
Files: new `CsvExporter.kt` (domain or data layer, pure), `SettingsScreen.kt` (new `DataActionRow` +
`CreateDocument` launcher, mirroring the existing JSON-export button exactly), `BackupViewModel.kt` or
a new small `CsvExportViewModel` (implementer's call based on how much state this genuinely needs vs.
just reusing `BackupViewModel`'s existing busy/error state shape).
Acceptance: unit tests for `CsvExporter` (empty data, typical data, special-character escaping in
song titles/notes — CSV quoting correctness is the main correctness risk here); manual verification
that the exported file opens correctly in a spreadsheet-compatible viewer (or at minimum, is
structurally valid CSV — automated round-trip-parse test is a reasonable substitute if no spreadsheet
app is available on the emulator).

**Step 3 — SAF folder picker + persisted tree URI**
Files: `SettingsRepository.kt` (new persisted tree-URI string field), `SettingsScreen.kt`
(`ACTION_OPEN_DOCUMENT_TREE` launcher + `takePersistableUriPermission` + UI to show/change the chosen
folder). This is pure plumbing/UI — no actual backup-writing yet (that's Step 4).
Acceptance: manual verification that picking a folder persists across app restart and the permission
survives (check via `contentResolver.persistedUriPermissions`).

**Step 4 — Auto-backup WorkManager + keep-last-N pruning + failure surfacing**
Files: new `AutoBackupWorker.kt` (mirrors `DailyReminderWorker`), new `BackupScheduler.kt` (mirrors
`ReminderScheduler`), `SettingsRepository.kt` (frequency + keep-last-N settings, last-status field),
`SettingsScreen.kt` (new "Auto-backup" subsection: frequency picker, N stepper, folder row from Step
3, last-backup-status row), `AppContainer.kt` (wire the new worker/scheduler, started from
`GlissankiApplication.onCreate` like `ReminderScheduler.start()`).
Acceptance (per spec): "Auto-backup produces valid, importable files on schedule and prunes to N" —
instrumented test for the Worker's pruning logic (seed N+2 files, run, assert exactly N remain, oldest
pruned first) + a manual verification of an actual scheduled run producing a re-importable file
(reuse Step 1's now-upgraded preview to visually confirm the auto-backup file's counts/date look
right when manually re-imported).

**Step 5 — Verification sweep + commit/push/memory for M40's core (tasks 1-3)**
Full verification sweep, manual walkthrough, commit series, push. At this point M40's two
spec-mandated acceptance criteria are both satisfiable — this is a natural stopping/reporting point
before deciding whether to continue into the stretch tasks below.

**Step 6 (stretch, task 4) — Backup merge mode**
Only attempt if time/context remains after Step 5. Needs its own design pass (a merge strategy for
conflicting IDs/timestamps is a real design question, not a mechanical follow-on from the preview
infra) — do NOT improvise a merge algorithm silently; if reached, treat the merge strategy itself as
a decision requiring a brief locked-decision note in this file before implementing, same as any other
architecturally significant choice.

**Locked decision (M40 Step 6, made this session):** Merge = additive union, deduped by entity id,
existing on-device data always wins on an id collision (nothing is ever overwritten or deleted in
merge mode — that's what distinguishes it from the existing destructive "replace" import). Concretely,
for every backup-entity table (songs, sections, practice logs, scheduled tasks/scheduled_task_songs,
setlists, etc.): an incoming row whose id already exists on-device is skipped entirely (no field-level
reconciliation, no "newest wins" comparison — ids are stable UUIDs assigned once at creation per this
codebase's existing convention, so an id collision means "this exact record," not "a conflicting edit
to attempt to reconcile"); an incoming row with a new id is inserted as-is, including any FK-style
references (a song referenced by a new practice-log row must itself either already exist or be part of
the same inserted batch — insert in FK-safe order: songs/sections before logs/scheduled-task-songs
that reference them, same table order `BackupRepository.importBackup` already uses for replace-mode).
This deliberately does NOT attempt cross-device edit reconciliation (e.g. the same song edited
differently on two devices under the same id) — that is a real CRDT-shaped problem explicitly out of
scope; merge mode's use case is "add data from an old/other-device backup without losing current
progress," not "sync two live devices." UI: `BackupViewModel.confirmImport` gains a second entry point
(`confirmMerge`) alongside the existing destructive `confirmImport`; the `ConfirmDialog` gets a second
action button ("Merge" next to "Replace"/"Cancel") so the user explicitly picks which behavior they
want at import time — do not silently change what the existing "Import" button does today.

**Step 7 (stretch, task 5) — Recording attachments**
Only attempt if time/context remains. Needs `RECORD_AUDIO` permission handling (a genuinely new
permission this app has never requested — treat as security-sensitive, route through a
code-reviewer-persona pass before committing per the standing process rule), local file storage for
recordings, an attachment field on `PracticeLog`/`PracticeLogEntity` (new migration), and an
include/exclude-from-backup toggle. Given this is 100% greenfield with no precedent to mirror, budget
for a research-then-plan sub-pass (mirroring how M39's widget step works) rather than writing exact
file-level steps here in advance.

**Locked decision (M40 Step 7, made this session, after research confirmed: current Room version 15
with `MIGRATION_14_15` most recent → next is `MIGRATION_15_16`; backup `CURRENT_VERSION = 11` →
next is 12; zero existing local-file-write/`MediaRecorder`/`RECORD_AUDIO` precedent anywhere;
`CompletionForm`/`EditLogForm` are the existing VM-owned, `SavedStateHandle`-backed §4.1-compliant
state holders new fields slot into, exactly like M38's `achievedTempoBpm`):**

1. **Permission**: add `RECORD_AUDIO` to `AndroidManifest.xml`. Request it at point-of-use (when the
   user taps "Record" on a completion/edit-log dialog) via
   `rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission())` — never eagerly at
   app launch. Denial: show a short inline message near the record button ("Microphone permission
   needed to record") rather than a crash/silent no-op.
2. **Capture + storage**: `MediaRecorder` (AAC in an MPEG-4 container) writes to
   `File(context.filesDir, "recordings/${practiceLogId}.m4a")` — filename is deterministic from the
   owning `PracticeLog.id`, so no separate path string needs persisting, only a boolean flag.
3. **Schema**: `PracticeLogEntity`/`PracticeLog` gain `hasRecording: Boolean = false`.
   `MIGRATION_15_16`: `ALTER TABLE practice_logs ADD COLUMN has_recording INTEGER NOT NULL DEFAULT 0`.
   Full migration ritual applies (version bump, schema export, migration test) — route through the
   room-migration-guide persona/ritual, not ad hoc.
4. **Deletion cleanup**: `PracticeLogRepository`'s existing delete-log path must also delete the
   backing `.m4a` file when `hasRecording` is true, to avoid orphaned recordings accumulating in
   `filesDir`.
5. **Playback-safety**: regardless of the stored `hasRecording` flag, always check the file's actual
   existence before offering a Play control (a flag can outlive its file — e.g. after a merge-mode
   import from another device, see point 7 — and the UI must degrade gracefully to "no recording"
   rather than crash/toast an IO error).
6. **Backup metadata (v11→v12)**: `BackupPracticeLog` gains `hasRecording: Boolean = false` — the
   flag travels with every backup/export as normal (mirrors every prior field-addition convention:
   defaulted, so old backups still deserialize). The audio bytes themselves are, by default, NEVER
   embedded in the backup JSON (would bloat the existing single-file SAF-JSON convention this app
   has relied on since M1) — a restored/merged backup that references a recording whose `.m4a` file
   isn't actually present on this device just shows "no recording" per point 5, it does not error.
7. **Include/exclude-from-backup toggle (spec-mandated)**: a new device-local `SettingsRepository`
   field `includeRecordingsInBackup: Boolean` (default **false**, mirrors Step 3/4's device-local
   field convention — this setting itself is never part of the backup JSON). When **on**,
   `BackupRepository.exportBackup` additionally base64-encodes each referenced `.m4a` file into a new
   optional `BackupPracticeLog.audioBase64: String? = null` field; `importBackup`/`mergeBackup` decode
   and write it back to `filesDir/recordings/<id>.m4a` when present. When **off** (the default), only
   the `hasRecording` flag travels, never the audio payload — keeping default backups exactly as small
   as they are today. If this base64 round-trip proves too large a sub-task given remaining
   time/context, it is an acceptable, explicitly-flagged deferral to ship points 1-6 (capture, storage,
   schema, cleanup, playback-safety, metadata-only backup) and defer only the toggle's actual
   payload-embedding behavior — but do not skip the toggle's persisted setting/UI entirely without
   flagging it.
8. **UI**: `CompletionDialog.kt`/`EditLogDialog.kt` gain a small Record/Stop/Play/Delete-recording
   control cluster near the existing notes field, per-slot. State (`hasRecording`, transient
   `isRecording`) lives in `CompletionForm.Slot`/`EditLogForm`'s existing `SavedStateHandle`-backed
   state, exactly like `achievedTempoBpm` — not plain `remember`.
9. **Security**: this touches a new dangerous runtime permission and untrusted local file I/O —
   route the diff through a security-auditor-persona pass before committing, per the standing process
   rule, same as any auth/credential/untrusted-input change.

**Final — commit/push/memory**
If Steps 6-7 are attempted, their own verification sweep + commit + memory update. Either way, update
`project_glissanki_status.md` to reflect exactly how far M40 got (core complete vs. stretch tasks
attempted/deferred) — this is the last milestone in the plan document, so the memory update should
also note the fix-and-improvement plan itself is now fully executed (or state precisely what
remains, if anything was deferred).
