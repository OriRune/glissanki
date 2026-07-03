# Glissanki M31 — Manual Test Checklist

Two checklists for the on-device stabilization pass milestone M31 calls for. Both require a physical
device or emulator with TalkBack available (Settings → Accessibility → TalkBack) — TalkBack quality
cannot be verified from unit/instrumented tests. Run after `feat/m31-strings-a11y` is installed.

## 1 — TalkBack walkthrough

Enable TalkBack, then navigate every screen with swipe-to-next-element gestures only (no touch
exploration shortcuts). For each row, confirm the announcement is complete and non-redundant.

| Screen | Check | Expected |
|---|---|---|
| Bottom nav bar | Swipe through all 6 tabs | Each tab name announced **once** (not "Today, Today" or icon-name + label both read) |
| Today | Streak flame (top bar) | Announces "N-day streak" (or similar), not "fire, 3" |
| Today | Song-picker row (Add session dialog) | Announced as a **button** |
| Today | Complete / Defer / Skip actions | Each reachable and announced with its action label |
| Settings | Palette picker rows | Announced as **radio buttons**, current selection stated |
| Settings | Vacation start/end date rows | Announced as **buttons** |
| Settings | Notification time row | Announced as a **button** |
| Settings | All switches (notifications, vacation mode, etc.) | Announced as switches with on/off state |
| Repertoire | Song row | Announced as a **button**, reads song title |
| Song Detail | Practice log row | Announced as a **button** |
| Song Detail | History lists | Scrollable via swipe, no skipped/duplicated entries |
| Onboarding | Instrument chip grid | Each chip reachable and announced individually |
| Stats | Streak metric rows | Reads "N day(s)" correctly for both count 1 and count > 1 |
| All screens | Decorative icons (empty-state art, section motifs) | **Not** announced (silently skipped) |

## 2 — Original Roadmap M20 stabilization scenarios

Source: `Glissanki_Implementation_Roadmap_v1.md`, "Milestone 20 — Testing and Stabilization." Execute
end-to-end on a physical device.

### Repertoire
- [ ] Add song
- [ ] Edit song
- [ ] Retire song
- [ ] Restore song
- [ ] Delete song

### Practice
- [ ] Complete scheduled session
- [ ] Complete optional review
- [ ] Log unscheduled practice
- [ ] Edit practice log
- [ ] Delete practice log
- [ ] Multiple same-day sessions

### Scheduling
- [ ] New songs scheduled immediately
- [ ] Missed/deferred due sessions roll forward
- [ ] Optional reviews skipped without penalty
- [ ] Vacation mode pauses scheduling
- [ ] Changing settings recalculates schedule
- [ ] Retired songs excluded from future schedule

### Timer
- [ ] Timer foreground
- [ ] Timer background
- [ ] Timer locked phone
- [ ] Pause/resume
- [ ] Cancel
- [ ] Complete after notification

### Backup
- [ ] Export
- [ ] Import
- [ ] Import invalid file
- [ ] Import replaces current data
- [ ] Data remains consistent after import

### Acceptance
- [ ] No obvious data-loss bugs.
- [ ] Scheduler behavior is explainable in Developer Mode.
- [ ] Backup/import round trip works.
- [ ] App is ready for personal daily use.

## Regression guard for the string sweep

Built-in Android lint's `HardcodedText` check only inspects XML layouts, not Compose `Text(...)`
calls, so there's no built-in lint rule to enforce this. Instead, run:

```sh
git grep -nE 'Text\(\s*"' -- 'app/src/main/java/com/glissanki/ui/**' ':!**/developer/**'
```

Expected: no output. Any hit means a new hardcoded literal was introduced outside the
`ui/screens/developer/` exclusion (internal QA tooling, never localized — see M31 plan).
