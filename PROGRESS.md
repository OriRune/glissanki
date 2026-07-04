# Progress — M37c & M38

Tracking execution of `docs/M37c_M38_Phases.md`. One row per step. Status: `pending` / `in-progress`
/ `done` / `split` / `blocked`.

## Milestone 37c — Completion Dialog: Per-Section Rating + Section-Aware Mastery Reconciliation

Branch: `feat/m37c-section-completion-mastery` (off `feat/m37b-scheduler-section-targeting` @ `98ee229`)

| Step | Description | Status | Commit |
|---|---|---|---|
| 1 | Plumb `sectionId` through `PracticeLog` domain model + mappers | done | (pending commit) |
| 2 | `PracticeLogRepository` section-aware create/update/delete reconciliation | done | (pending commit) |
| 3 | `CompletionForm.Slot` keyed by `(songId, sectionId)` | pending | |
| 4 | `CompletionDialog` + `SongCompletionInput` surface section identity | pending | |
| 5 | `CompletePracticeSessionUseCase` threads `sectionId` end-to-end | pending | |
| 6 | ViewModel wiring (`TodayViewModel`, `TimerController`, screens) | pending | |
| 7 | Test sweep + manual verification + commit/push/memory | pending | |

## Milestone 38 — Tempo Tracking & Metronome

Branch: `feat/m38-tempo-metronome` (off M37c tip, TBD)

| Step | Description | Status | Commit |
|---|---|---|---|
| 1 | Schema: `targetTempoBpm` (song+section) + `achievedTempoBpm` (log), migration 14→15, backup bump | pending | |
| 2 | Song Detail: set/edit target tempo (song + per-section) | pending | |
| 3 | Completion dialog: optional achieved-tempo field | pending | |
| 4 | Extract `SparklineChart` as shared component | pending | |
| 5 | Song Detail: tempo-over-time chart | pending | |
| 6 | `MetronomeController` (BPM, tap-tempo, time signature, tick playback) | pending | |
| 7 | Timer screen: metronome UI wired to controller | pending | |
| 8 | Screen-off coexistence verification + tempo-milestone suggestion nudge | pending | |
| — | Commit/push/memory | pending | |
