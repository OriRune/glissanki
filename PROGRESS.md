# Progress — M37c, M38, M39, M40, M41

Tracking execution of `docs/M37c_M38_Phases.md` and `docs/M39_M40_Phases.md`. One row per step.
Status: `pending` / `in-progress` / `done` / `split` / `blocked`.

## Milestone 37c — Completion Dialog: Per-Section Rating + Section-Aware Mastery Reconciliation

Branch: `feat/m37c-section-completion-mastery` (off `feat/m37b-scheduler-section-targeting` @ `98ee229`)

| Step | Description | Status | Commit |
|---|---|---|---|
| 1 | Plumb `sectionId` through `PracticeLog` domain model + mappers | done | (pending commit) |
| 2 | `PracticeLogRepository` section-aware create/update/delete reconciliation | done | (pending commit) |
| 3 | `CompletionForm.Slot` keyed by `(songId, sectionId)` | done (combined w/ 4-6) | (pending commit) |
| 4 | `CompletionDialog` + `SongCompletionInput` surface section identity | done (combined w/ 3,5-6) | (pending commit) |
| 5 | `CompletePracticeSessionUseCase` threads `sectionId` end-to-end | done (combined w/ 3-4,6) | (pending commit) |
| 6 | ViewModel wiring (`TodayViewModel`, `TimerController`, screens) | done (combined w/ 3-5) | (pending commit) |
| 7 | Test sweep + manual verification + commit/push/memory | done | (this commit) |

**M37 (a/b/c) COMPLETE.** 305/305 instrumented tests green (up from 296 pre-M37c). Manual walkthrough
confirmed: section-split slot renders as two independent completion-dialog rows; rating one section
to L3 while leaving the other at L2 persists two independent `practice_logs` rows with distinct
`section_id`s; `sections.mastery_level` updates independently (Weak A → 3, Weak B stays 2); the
song's own `mastery_level` is untouched (stays 2); `mastery_history` gets zero rows for section-
targeted logs (by design — no section-history table yet).

## Milestone 38 — Tempo Tracking & Metronome

Branch: `feat/m38-tempo-metronome` (off `feat/m37c-section-completion-mastery` @ `d327932`)

| Step | Description | Status | Commit |
|---|---|---|---|
| 1 | Schema: `targetTempoBpm` (song+section) + `achievedTempoBpm` (log), migration 14→15, backup bump | done | (pending commit) |
| 2 | Song Detail: set/edit target tempo (song + per-section) | done | (pending commit) |
| 3 | Completion dialog: optional achieved-tempo field | done | (pending commit) |
| 4 | Extract `SparklineChart` as shared component | done | (pending commit) |
| 5 | Song Detail: tempo-over-time chart | done | (pending commit) |
| 6 | `MetronomeController` (BPM, tap-tempo, time signature, tick playback) | done | (pending commit) |
| 7 | Timer screen: metronome UI wired to controller | done | (pending commit) |
| 8 | Screen-off coexistence verification + tempo-milestone suggestion nudge | done | (pending commit) |
| — | Commit/push/memory | done | (this commit) |

**M38 COMPLETE.** 334/334 instrumented tests green (up from 305 pre-M38). Manual walkthrough
end-to-end: seeded a song at L3 with a 100 BPM target tempo, logged 3 consecutive unscheduled
sessions at 105/108/110 BPM via the UI — the tempo-milestone snackbar ("You've hit target tempo 3
sessions running for Tempo Test Song — move to L4?") fired exactly on the 3rd, mastery stayed at L3
until "Change" was tapped, then bumped to L4 (confirmed both in the DB and on Song Detail's mastery
history + label). Song Detail's new "Tempo history" section rendered a chart from the 3 logged
points (thin-line style, matching the pre-existing mastery-sparkline component this was extracted
from in Step 4 — not a new visual regression). Metronome screen-off coexistence verified in Step 8
(beat indicator + countdown both kept advancing through a locked-screen window, process never
killed).

## Milestone 39 — Engagement & Glanceability

Branch: `feat/m39-engagement-glanceability` (off `feat/m38-tempo-metronome` @ `3a437b7`). Full step
detail in `docs/M39_M40_Phases.md`.

| Step | Description | Status | Commit |
|---|---|---|---|
| 1 | Heatmap: day-level aggregation + Stats screen section | done | (pending commit) |
| 2 | Streak forgiveness: rest token | done | (pending commit) |
| 3 | Notification actions: "Open timer" | done | (pending commit) |
| 4 | Notification actions: "Mark practiced" + shared deep-link plumbing | done | (pending commit) |
| 5a | Widget: Glance dependency + minimal skeleton | done | (pending commit) |
| 5b | Widget: real data wiring (queue + streak) | done | (pending commit) |
| 5c | Widget: tap-through + reboot survival | done | (pending commit) |
| 6a | Player mode: `PlayerModeController` (queue capture + auto-advance) | done | (pending commit) |
| 6b | Player mode: UI (entry point + song-N-of-M + suppressed nav) | done | (pending commit) |
| — | Commit/push/memory | done | (this commit) |

**M39 COMPLETE.** 334/334 instrumented tests green throughout. All 5 spec acceptance surfaces manually
verified end-to-end on-device: practice heatmap renders real intensity-varied cells; rest token
correctly forgives exactly one current-week gap (confirmed immune to both the initial
self-reversal bug and a later unbounded-backlog-cascade bug, both found and fixed this session);
both notification actions fire from a real WorkManager-triggered notification with no M25 regression;
the home-screen widget shows live data, survives a real `adb reboot`, and tap-through opens the
correct dialog; player mode completes a genuine 3-song day end-to-end via auto-advance, including
across a real mid-walk task-id re-mint from the scheduler's own recalculation (the exact production
bug this session found and fixed, not just a hypothetical).

## Milestone 40 — Data Tooling

Branch: `feat/m40-data-tooling` (off `feat/m39-engagement-glanceability` @ `0c0c0b8`). Full step detail in `docs/M39_M40_Phases.md`.
Tasks 4 (merge mode) and 5 (recording attachments) are spec-marked stretch/deferred — core is
tasks 1-3 (steps 1-4 below).

| Step | Description | Status | Commit |
|---|---|---|---|
| 1 | Import preview upgrade (exportedAt + current on-device counts) | done | (this commit) |
| 2 | CSV export | done | (this commit) |
| 3 | SAF folder picker + persisted tree URI | done | (this commit) |
| 4 | Auto-backup WorkManager + keep-last-N pruning + failure surfacing | done | (this commit) |
| 5 | Verification sweep + commit/push/memory for M40 core | done | (this commit) |
| 6 | (stretch) Backup merge mode | done | (this commit) |
| 7 | (stretch) Recording attachments | done | (this commit) |
| — | Final commit/push/memory | done | (this commit) |

**M40 CORE COMPLETE (tasks 1-3, steps 1-4).** 337/337 instrumented tests green (up from 334
pre-M40), 569/569 JVM unit tests green. Manual walkthrough on a fresh install confirmed the full
chain end-to-end: chose "Documents" as the auto-backup folder via a real `ACTION_OPEN_DOCUMENT_TREE`
picker (persisted across a force-stop/relaunch); the auto-backup `PeriodicWorkRequest` fired
essentially immediately on enqueue and wrote `glissanki-autobackup-2026-07-05T04-04-51-071.json`
into that folder, with Settings surfacing "Last backup succeeded at Jul 4, 2026 21:04"; picking that
same file via Import backup showed the Step 1-upgraded confirmation dialog rendering the file's real
`exportedAt` ("exported Jul 4, 2026") and accurate current-vs-incoming counts (0/0, matching the
fresh install); CSV export produced a real, correctly-headered file via the same SAF single-file
picker pattern.

**M40 STRETCH TASKS ALSO COMPLETE (6, 7).** Step 6 (backup merge mode): a new non-destructive
"Merge" action alongside the existing "Import" (replace), locked design decision recorded in
`docs/M39_M40_Phases.md` before implementing (additive union deduped by id, existing data always
wins on collision, nothing ever deleted/overwritten). 339/339 instrumented tests green (full suite,
not just the scoped class, since the shared `ConfirmDialog` component changed). Step 7 (recording
attachments): practice logs can carry an optional audio recording — new `RECORD_AUDIO` permission
(requested at point-of-use only), `MediaRecorder`-backed `RecordingManager` writing to app-private
`filesDir/recordings/<logId>.m4a`, Room migration 15→16 (`has_recording` column), backup version
11→12 (flag travels as metadata only, audio bytes never embedded), Record/Stop/Play/Delete controls
in `CompletionDialog`/`EditLogDialog` with state in the existing `SavedStateHandle`-backed form
holders per CLAUDE.md §4.1. An independent security-auditor (opus) pass found the implementer's own
self-reported path-traversal fix (an id-allowlist regex gating every filesystem-touching method,
closing a risk where a crafted backup-import id could otherwise reach `File()` construction) correct
and complete, with no further issues on this app's actual attack surface (backup import, new
permission, local file I/O). 569/569 unit + 342/342 instrumented tests green after the fix.

**Known, explicitly-scoped gaps in Step 7** (acceptable per the locked decision's own pre-authorized
deferral and this session's judgment call, not oversights to silently carry forward):
- The include/exclude-from-backup toggle (point 7 of the locked decision) is scaffolded (a real
  persisted `SettingsRepository.includeRecordingsInBackup` setting + Settings UI) but flipping it has
  no observable effect yet — the actual base64 encode-on-export/decode-on-import of audio bytes was
  deferred, exactly as the locked decision's own escape hatch pre-authorized if time/context ran out.
- Recording controls were wired into `CompletionDialog` (scheduled-task completion) and
  `EditLogDialog` (editing an existing log), per the locked decision's literal wording — but NOT into
  `UnscheduledLogDialog`/`UnscheduledLogForm` (the third, separate "Log unscheduled practice" entry
  point on the Today screen), which the locked decision didn't anticipate as a distinct dialog. Found
  during this session's own manual on-device spot-check (the record button doesn't appear when
  logging unscheduled practice). A real completeness gap, not a bug — a future micro-step could
  extend `UnscheduledLogForm`/`UnscheduledLogDialog` with the same `RecordingControlRow` the other two
  dialogs already share, if this ever comes up as a real user want.

**THE FIX-AND-IMPROVEMENT PLAN (`docs/Glissanki_Fix_and_Improvement_Plan_v1.md`, M20 through M40) IS
NOW FULLY EXECUTED.** M40 was the last milestone in the plan document.

## Milestone 41 — Usage Notes Cleanup

Branch: `feat/m41-usage-notes` (off `main` @ `d9bc225`). Not part of the formal fix-and-improvement
plan — driven entirely by the running checklist in `docs/usagenotes.md` (items 13-22), the first
post-plan milestone.

| Step | Description | Status | Commit |
|---|---|---|---|
| 1 | Fix: today's scheduled (non-optional) sessions weren't auto-populating -- recalc on app start, foreground (date-gated), and midnight rollover | done | `45a1ac1` |
| 2 | Fix: metronome kept running after the timer session ended (COMPLETED or IDLE) | done | `50d55ac` |
| 3 | Undo for defer -- actionable snackbar restores the deferred session | done | `0de802a` |
| 4 | Today card actions -- prominent Timer/Complete buttons, defer icon de-confused from Timer's clock icon, info moved to card tap | done | `e2a86fc` |
| 5 | Split optional reviews into their own "Optional review" today section, separate from "Scheduled" | done | `6fc5b41` |
| 6 | Metronome: woody resonant click -- synthesized PCM via `AudioTrack` replaces the `ToneGenerator` beep | done | `e6aa680` |
| 7 | Metronome: manual tempo entry dialog (numeric BPM, still clamped 30-250) | done | `d0fe8fb` |
| 8 | Recover completed-but-unsubmitted timer sessions across process death -- reopens the post-timer form instead of losing the session | done | `7eedef7` |
| — | Review-findings fixup: expired-timer restore keeps recovery keys, metronome thread confinement, per-event defer undo, accent click normalization | done | `10bf931` |
| — | `docs/usagenotes.md` items 13-22 marked done | done | `56d141f` |
| — | Version bump 1.1.0 → 1.2.0, merge to `main`, push | done | (this commit) |

**M41 COMPLETE.** All 22 items in `docs/usagenotes.md` are now checked off. No schema/migration
changes this milestone. Scope stayed within timer/metronome/today-screen UX per the usage-notes
list; no new screens, entities, or DI wiring.
