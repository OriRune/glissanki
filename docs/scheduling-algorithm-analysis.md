# Scheduling Algorithm Analysis

## Overview

Glissanki schedules practice sessions using a **priority-score system** inspired by spaced repetition. Rather than fixed review intervals, each song receives a numerical urgency score every day, and the scheduler ranks songs by that score to decide what to practice. Songs that are overdue, difficult, or flagged for extra attention rise to the top; songs practiced recently fall to the bottom.

The algorithm lives entirely in `BasicPracticeScheduler.kt` (domain layer). It is **pure, stateless, and deterministic** — given the same inputs (songs, practice history, settings, and date), it always produces the same output. No randomness is involved.

---

## Plain-English Walkthrough

### Step 1 — Assign a Target Interval to Each Song

Every song belongs to one of seven **mastery levels**, from "New / unfamiliar" (level 1) to "Maintenance only" (level 7). The mastery level determines how many days should ideally pass between practice sessions — its **target interval**:

| Level | Name | Target Interval |
|-------|------|-----------------|
| 1 | New / unfamiliar | 1 day |
| 2 | Learning sections | 1 day |
| 3 | Can play through slowly with reference | 2 days |
| 4 | Can play through at target tempo with reference | 3 days |
| 5 | Can play from memory | 5 days |
| 6 | Performance-ready / fluent | 8 days |
| 7 | Maintenance only | 12 days |

A brand-new piece you're just starting should be practiced every day. A polished performance piece only needs to come up once every eight days. A song in maintenance barely needs touching — once every twelve days is fine.

### Step 2 — Compute Base Urgency

For each song, the scheduler looks at how many days have passed since the last practice session. It divides that by the target interval to get a **base urgency** between 0 and (potentially well above) 1:

```
baseUrgency = daysSinceLastPractice / targetInterval
```

- A value of **1.0** means the song is exactly on schedule — due today.
- A value of **< 1.0** means the song was practiced recently and doesn't need attention yet.
- A value of **> 1.0** means the song is overdue.

**Brand-new songs** (never practiced) are seeded with `daysSinceLastPractice = targetInterval`, making their base urgency exactly 1.0 — they appear as immediately due on the day they're added.

### Step 3 — Apply Multiplier Modifiers

Base urgency is adjusted by four independent multipliers. Together they produce the final **priority score**:

```
score = baseUrgency × difficultyModifier × needsMorePracticeModifier × ratingModifier × missedModifier
```

#### Difficulty Modifier

Each song has a user-assigned difficulty from **1 to 5** (entered via the song-edit stepper). Songs rated above the midpoint (3) are pushed up the queue; songs rated below it drift down slightly. Difficulty is coerced to the 1–5 range before the formula is applied:

```
difficultyModifier = 1.0 + ((difficulty.coerceIn(1, 5) - 3) × 0.10)
```

| Difficulty | Modifier |
|------------|----------|
| 1 | 0.80 |
| 2 | 0.90 |
| 3 | 1.00 (neutral) |
| 4 | 1.10 |
| 5 | 1.20 |

The hardest piece (difficulty 5) gets a 20% urgency boost relative to the baseline. An easy piece (difficulty 1) gets a 20% reduction.

#### Needs-More-Frequent-Practice Modifier

Each song has a boolean flag (`needsMoreFrequentPractice`) the user can toggle. When enabled, the song's score is permanently boosted by 35%:

```
needsMorePracticeModifier = 1.35   (if flagged)
                          = 1.00   (otherwise)
```

This is useful for a song that's stuck, a new piece you want to push through quickly, or a piece you're actively preparing for performance.

#### Session Rating Modifier

After each practice session the user logs a rating: **Hard**, **Normal**, or **Easy**. The most recent rating for a song is remembered and fed back into the next scheduling cycle. Harder sessions indicate the song needs more frequent attention:

```
ratingModifier = 1.25   (HARD)
               = 1.00   (NORMAL)
               = 0.85   (EASY)
```

A song that felt hard last time will appear sooner next time. A song that felt easy is gently deprioritized.

#### Missed Session Modifier

Every time a scheduled (non-optional) session for a song is marked **Missed** or **Deferred** after the song's last practice date, the song accumulates a penalty that raises its urgency. The modifier is capped at 1.60:

```
missedDueCount  = count of MISSED/DEFERRED non-optional tasks scheduled after lastPracticedDate
missedModifier  = min(1.60, 1.0 + (missedDueCount × 0.15))
```

| Missed/Deferred | Modifier |
|-----------------|----------|
| 0 | 1.00 |
| 1 | 1.15 |
| 2 | 1.30 |
| 3 | 1.45 |
| 4+ | 1.60 (capped) |

This ensures that repeatedly skipping a song escalates its priority rather than letting it silently slide, while preventing unbounded score distortion. Completing a practice session resets the missed penalty — only misses scheduled **after** the last practice date count.

### Step 4 — Classify Due vs. Optional

Songs with `score >= 1.0` are **due** — they belong in the main session slots. Songs below 1.0 are **not yet due** and can only appear as optional reviews to fill leftover capacity.

Note: the final score is used for due classification, not just `baseUrgency`. This means a song flagged as needing more practice, rated HARD, or assigned a high difficulty can become due before its base interval expires — making the user-facing controls directly meaningful.

### Step 5 — Build the Day's Sessions

The scheduler fills the day's session slots in this order:

1. Sort all **due** songs by their final priority score, highest first.
2. Pull them off the queue one at a time, consuming one slot each, until `maxSessionsPerDay` is reached.
3. If slots remain, fill them with **not-due** songs (sorted by score), marked as optional reviews.

On days outside the user's configured practice days, or within a vacation window, the output is an empty list — no sessions are scheduled.

### Step 6 — Pair High-Mastery Songs into Grouped Sessions

Songs at mastery levels 6 (Performance-ready) and 7 (Maintenance only) are mature pieces that may share a session slot. The scheduler uses a **greedy pairing** strategy: when it pulls a groupable level-6/7 song off the queue, it looks ahead in the remaining queue for another groupable song and pairs them into a single grouped draft. If no groupable partner is found, it emits a solo draft.

A song is **groupable** only when it is stable:
```
isGroupable = masteryLevel.level >= 6
           && needsMoreFrequentPractice == false
           && mostRecentRating != HARD          (ratingModifier < 1.25)
           && score < 1.25
```

A song that is flagged, recently rated HARD, or urgently overdue (score ≥ 1.25) receives its own full session rather than being paired. This prevents a struggling piece from being short-changed by sharing time.

Time is split between the two songs like this:
- Each song's share is roughly half the total session length.
- If each half would be at least 10 minutes, the higher-priority song gets the odd minute (e.g. 13/12 for a 25-minute session).
- If half the session length would be less than 10 minutes, both songs each get a minimum of 10 minutes, making the session 20 minutes total.

This avoids scheduling too many separate sessions for polished repertoire.

### Step 7 — Tie-Breaking

When two songs have equal priority scores, the scheduler breaks ties deterministically using:
1. Lower target interval first (songs that need more frequent practice come first).
2. Lower song ID first (ensures stable ordering across runs).

### Step 8 — The 28-Day Forecast

The Scheduling screen shows a four-week preview. The forecast simulates the full algorithm forward in time, day by day:

- On each simulated day, the scheduler scores all songs using their **simulated** last-practice dates.
- It builds that day's sessions.
- For each due session it "checks off", it advances the song's simulated last-practice date to that day.
- Optional reviews are **not** checked off — they don't consume the song's practice slot in simulation, preserving a realistic minimum schedule.
- Missed-session counts and session ratings are **frozen** at today's real values for the entire forecast horizon (they don't cascade).

---

## Technical Specification

### Inputs (`SchedulerInput`)

| Field | Type | Description |
|-------|------|-------------|
| `activeSongs` | `List<Song>` | All songs with `status == ACTIVE` |
| `practiceLogs` | `List<PracticeLog>` | All historical practice log entries |
| `existingTasks` | `List<ScheduledTask>` | All scheduled tasks (all dates, all statuses) |
| `settings` | `Settings` | User configuration |
| `today` | `LocalDate` | The reference date |

### Settings Fields That Affect Scheduling

| Field | Type | Default | Effect |
|-------|------|---------|--------|
| `practiceDays` | `Set<DayOfWeek>` | All 7 days | Days on which sessions are generated |
| `sessionLengthMinutes` | `Int` | 25 | Total minutes per session slot |
| `maxSessionsPerDay` | `Int` | 1 | Maximum session slots per day |
| `vacationModeEnabled` | `Boolean` | false | Enables vacation window check |
| `vacationStartDate` | `String?` | null | ISO-8601 start of vacation (inclusive) |
| `vacationEndDate` | `String?` | null | ISO-8601 end of vacation (inclusive) |

### Song Fields That Affect Scheduling

| Field | Type | Range | Effect |
|-------|------|-------|--------|
| `masteryLevel` | `MasteryLevel` | Levels 1–7 | Determines `targetInterval` |
| `difficulty` | `Int` | 1–5 | Feeds `difficultyModifier` (coerced to 1–5 in the formula) |
| `needsMoreFrequentPractice` | `Boolean` | — | Applies 1.35× boost when `true` |
| `status` | `SongStatus` | ACTIVE / RETIRED | Only ACTIVE songs are scheduled |

### Per-Song Derived Values

| Variable | Formula / Source | Notes |
|----------|-----------------|-------|
| `targetInterval` | Lookup by `masteryLevel.level` | Days between practice sessions |
| `lastPracticedDate` | Max `LocalDate` across all `PracticeLog` entries for the song | Collapses multiple same-day logs |
| `daysSinceLastPractice` | `ChronoUnit.DAYS.between(lastPracticed, date)` | If no logs: set to `targetInterval` |
| `mostRecentRating` | `SessionRating` of latest log on `lastPracticedDate` | Defaults to `NORMAL` if no logs |
| `missedDueCount` | Count of MISSED or DEFERRED non-optional tasks for this song scheduled after `lastPracticedDate` | Optional-review tasks excluded; pre-practice misses excluded |

### Priority Score Formula

```
baseUrgency             = daysSinceLastPractice / targetInterval
difficultyModifier      = 1.0 + ((difficulty.coerceIn(1,5) - 3) × 0.10)
needsMorePracticeModifier = 1.35 if needsMoreFrequentPractice else 1.0
ratingModifier          = 1.25 (HARD) | 1.00 (NORMAL) | 0.85 (EASY)
missedModifier          = min(1.60, 1.0 + (missedDueCount × 0.15))

score = baseUrgency × difficultyModifier × needsMorePracticeModifier × ratingModifier × missedModifier
```

### Due Classification

```
isDue = score >= 1.0
```

### Target Interval Lookup

Defined in `SongPriorityScore.targetIntervalForLevel()`:

```kotlin
when (level) {
    1 -> 1   // NEW_UNFAMILIAR
    2 -> 1   // LEARNING_SECTIONS
    3 -> 2   // SLOW_WITH_REFERENCE
    4 -> 3   // AT_TEMPO_WITH_REFERENCE
    5 -> 5   // FROM_MEMORY
    6 -> 8   // PERFORMANCE_READY
    7 -> 12  // MAINTENANCE_ONLY
}
```

### Grouping Logic (Level 6/7 Pairing)

```
isGroupable = masteryLevel.level >= 6
           && needsMoreFrequentPractice == false
           && ratingModifier < 1.25   (mostRecentRating != HARD)
           && score < 1.25

If primary song isGroupable:
    Search remaining queue for next isGroupable song
    If found: emit grouped session (1 slot, 2 songs)
    If not found: emit single session (1 slot, 1 song)

Grouped time allocation:
    half = sessionLengthMinutes / 2
    if (half >= 10):
        firstMinutes  = sessionLengthMinutes - half  // higher-priority song, gets the odd minute
        secondMinutes = half
        totalDuration = sessionLengthMinutes
    else:
        firstMinutes  = 10  // floor override
        secondMinutes = 10
        totalDuration = 20
```

### Tie-Breaking Comparator

```kotlin
compareByDescending<SongPriorityScore> { it.score }
    .thenBy { it.targetInterval }
    .thenBy { it.songId }
```

### Vacation Day Check

```
isVacationDay = vacationModeEnabled == true
             && vacationStartDate != null (parseable ISO-8601)
             && vacationEndDate   != null (parseable ISO-8601)
             && date >= vacationStartDate
             && date <= vacationEndDate
```

Both bounds are inclusive. Malformed or null dates return `false`.

### Forecast Simulation State

The 28-day forward forecast tracks:

| State | Type | Initialization |
|-------|------|---------------|
| `simLastPracticed` | `MutableMap<String, LocalDate>` | Real last-practiced date per song |
| `frozenMissedCounts` | `Map<String, Int>` | Real missed-due count, frozen for entire horizon |
| `frozenRatings` | `Map<String, SessionRating>` | Real most-recent rating, frozen for entire horizon |

On each simulated day:
1. Score all songs using `simLastPracticed` (not real logs).
2. Build sessions.
3. For every **due** (non-optional) session, advance `simLastPracticed[songId] = date`.
4. Optional-review sessions do not update `simLastPracticed`.

---

## Data Flow

```
User action (practice logged, song edited, settings changed)
    │
    ▼
onDataChanged hook in AppContainer
    │
    ▼
RecalculateTodayScheduleUseCase
    ├── fetch activeSongs, all practiceLogs, all existingTasks, settings
    ├── call scheduler.generateTodaySchedule(input)
    ├── delete SCHEDULED (not yet acted-upon) tasks for today
    └── persist new ScheduledTask + ScheduledTaskSong rows
```

The SchedulingScreen's 28-day forecast reacts to the same data via Kotlin `Flow` streams:

```
observeActiveSongs + observeAllLogs + settings
    │
    ▼ (combined Flow)
scheduler.generateForecast(input, today, 28 days)
    │
    ▼
ForecastDay list → UI
```

---

## Key Source Files

| Purpose | File |
|---------|------|
| Algorithm core | `domain/scheduler/BasicPracticeScheduler.kt` |
| Scheduler interface + data types | `domain/scheduler/PracticeScheduler.kt` |
| Mastery level definitions | `domain/model/MasteryLevel.kt` |
| Session rating enum | `domain/model/SessionRating.kt` |
| Song domain model | `domain/model/Song.kt` |
| Practice log model | `domain/model/PracticeLog.kt` |
| Scheduled task model | `domain/model/ScheduledTask.kt` |
| Task status enum | `domain/model/ScheduledTaskStatus.kt` |
| Settings model | `domain/model/Settings.kt` |
| Today schedule use case | `domain/usecase/RecalculateTodayScheduleUseCase.kt` |
| Session completion use case | `domain/usecase/CompletePracticeSessionUseCase.kt` |
| Scheduling screen ViewModel | `ui/screens/scheduling/SchedulingViewModel.kt` |
