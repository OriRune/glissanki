# Progress — M37c, M38, M39, M40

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
| — | Commit/push/memory | in-progress | |

## Milestone 39 — Engagement & Glanceability

Branch: `feat/m39-engagement-glanceability` (off M38 tip, TBD). Full step detail in
`docs/M39_M40_Phases.md`.

| Step | Description | Status | Commit |
|---|---|---|---|
| 1 | Heatmap: day-level aggregation + Stats screen section | pending | |
| 2 | Streak forgiveness: rest token | pending | |
| 3 | Notification actions: "Open timer" | pending | |
| 4 | Notification actions: "Mark practiced" + shared deep-link plumbing | pending | |
| 5 | Home-screen widget (Glance) | pending | |
| 6 | Practice-session player mode | pending | |
| — | Commit/push/memory | pending | |

## Milestone 40 — Data Tooling

Branch: `feat/m40-data-tooling` (off M39 tip, TBD). Full step detail in `docs/M39_M40_Phases.md`.
Tasks 4 (merge mode) and 5 (recording attachments) are spec-marked stretch/deferred — core is
tasks 1-3 (steps 1-4 below).

| Step | Description | Status | Commit |
|---|---|---|---|
| 1 | Import preview upgrade (exportedAt + current on-device counts) | pending | |
| 2 | CSV export | pending | |
| 3 | SAF folder picker + persisted tree URI | pending | |
| 4 | Auto-backup WorkManager + keep-last-N pruning + failure surfacing | pending | |
| 5 | Verification sweep + commit/push/memory for M40 core | pending | |
| 6 | (stretch) Backup merge mode | pending | |
| 7 | (stretch) Recording attachments | pending | |
| — | Final commit/push/memory | pending | |
