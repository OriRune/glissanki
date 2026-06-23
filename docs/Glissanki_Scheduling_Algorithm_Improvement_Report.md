# Glissanki Scheduling Algorithm Improvement Report

## Implementation Status (updated 2026-06-23)

**Phase 1 is complete.** All six Phase 1 improvements were implemented and unit-tested (51 passing tests). The algorithm described in §6 ("Proposed v1.1 Algorithm") is now the live implementation.

| Phase | Status | Summary |
|-------|--------|---------|
| Phase 1 — Low-risk fixes | ✅ Complete | Difficulty 1–5, score-based isDue, missed cap + reset, tightened grouping, diagnostics |
| Phase 2 — Better musical scheduling | ⬜ Pending | Stable/unstable flag, catch-up type, new-song protection, max active interval |
| Phase 3 — Per-song stability | ⬜ Pending | `SongSchedulingState` table, stability-based intervals |
| Phase 4 — Retrieval readiness | ⬜ Pending | Cold-start performance question |

Problems resolved by Phase 1: **1, 2, 3, 6**.
Problems remaining: **4** (Phase 3), **5** (future), **7** (Phase 2), **8** (pending).

---

## Purpose

This report reviews the current Glissanki scheduling algorithm and recommends improvements based on spaced repetition, retrieval practice, memory modeling, motor learning, and music-practice research.

The goal is not to turn Glissanki into a flashcard app. Musical repertoire practice is different from fact memorization: it includes procedural memory, motor control, expressive control, fluency, confidence, and cold-start performance readiness. The scheduler should borrow from spaced repetition while remaining adapted to music.

---

## 1. Current Algorithm Summary

The current scheduler (v1.1, live as of 2026-06-23) is a deterministic priority-score system.

For each active song, it:

1. Assigns a target interval based on mastery level.
2. Calculates base urgency as:

```text
baseUrgency = daysSinceLastPractice / targetInterval
```

3. Applies multipliers for:
   - difficulty (coerced to 1–5; modifier range 0.80–1.20)
   - needs-more-frequent-practice flag (×1.35)
   - most recent session rating (HARD ×1.25, NORMAL ×1.00, EASY ×0.85)
   - missed/deferred due sessions since last practice (×1.15 per miss, capped at ×1.60)

4. Classifies songs as due when the **final score** reaches 1.0 or above:

```text
isDue = score >= 1.0
```

5. Schedules due songs first (highest score first).
6. Fills remaining capacity with optional reviews.
7. Groups level-6/7 songs into two-song sessions only when both are **stable** (not flagged, not recently rated HARD, score < 1.25).
8. Generates a 28-day forecast by simulating future due completions.

This is a strong v1.1: simple, deterministic, inspectable, and corrects the key v1.0 weakness where user-facing controls (difficulty, rating, NMFP flag) affected priority order but not due status.

---

## 2. Strengths of the Current Algorithm

### 2.1 It is understandable

The formula is easy to reason about. This is important during early development because the user needs to understand why the schedule behaves the way it does.

### 2.2 It separates due practice from optional review

This is a good product decision. Optional reviews make unused capacity productive without punishing the user for skipping low-pressure review.

### 2.3 It treats missed/deferred due sessions differently from optional reviews

This matches the intended app behavior: missing something important should matter, while skipping optional review should not.

### 2.4 It respects vacation mode and practice days

The algorithm correctly avoids scheduling on non-practice days and vacation days.

### 2.5 It supports grouped maintenance sessions

Grouping fluent/maintenance repertoire is practical for musicians, as long as the grouping rules remain conservative.

### 2.6 It is replaceable

The current scheduler is pure, stateless, and isolated. That makes it easier to replace later with a more sophisticated scheduler.

---

## 3. Main Problems and Improvement Opportunities

## Problem 1: Difficulty scale mismatch ✅ RESOLVED (Phase 1)

The product spec uses difficulty 1-5, but the uploaded algorithm analysis describes difficulty as 1-10.

Current documented formula:

```text
difficultyModifier = 1.0 + ((difficulty - 3) * 0.10)
```

For a 1-5 scale, this gives:

| Difficulty | Modifier |
|---|---|
| 1 | 0.80 |
| 2 | 0.90 |
| 3 | 1.00 |
| 4 | 1.10 |
| 5 | 1.20 |

That is reasonable, but the documentation and implementation should both consistently use 1-5.

### Recommendation

Keep the formula, but enforce difficulty 1-5 everywhere.

```text
difficultyModifier = 1.0 + ((difficulty - 3) * 0.10)
```

This is a good v1 scale:
- Easy songs get a mild reduction.
- Hard songs get a mild boost.
- Difficulty does not overpower recency.

---

## Problem 2: Due classification ignores modifiers ✅ RESOLVED (Phase 1)

The current algorithm decides whether a song is due using only:

```text
baseUrgency >= 1.0
```

This means difficulty, hard ratings, and the needs-more-practice flag can raise priority after a song is due, but they do not make the song become due sooner.

Example:

```text
Level 7 maintenance song
Target interval: 12 days
Days since practice: 9
baseUrgency = 0.75
Difficulty: 5
Needs more practice: true
Last rating: HARD

score = 0.75 * 1.20 * 1.35 * 1.25
score = 1.52
```

This song has a high final priority score, but under the current rule it is still technically not due because `baseUrgency` is below 1.0. It may only appear as optional review, even though the user explicitly marked it as unstable.

### Recommendation

Classify due status using final priority score, not base urgency.

Change:

```text
isDue = baseUrgency >= 1.0
```

To:

```text
isDue = score >= 1.0
```

This makes the modifiers meaningful. A hard, difficult, flagged song can become due earlier. An easy, recently successful song can wait.

### Alternative

Use an effective interval:

```text
effectiveInterval = targetInterval / (difficultyModifier * needsMorePracticeModifier * ratingModifier)
isDue = daysSinceLastPractice >= effectiveInterval
```

However, using `score >= 1.0` is simpler and matches the current formula.

---

## Problem 3: Missed/deferred penalty can grow without useful limit ✅ RESOLVED (Phase 1)

The current missed modifier is:

```text
missedModifier = 1.0 + (missedDueCount * 0.15)
```

This is useful at low values, but if a user repeatedly misses a song, the score can become distorted. A song skipped many times might dominate the schedule even if the user is avoiding it for a good reason.

### Recommendation

Cap the missed modifier.

```text
missedModifier = min(1.60, 1.0 + (missedDueCount * 0.15))
```

Also reset or reduce the missed count after the song is completed.

Suggested v1 behavior:

```text
After completion:
    missedDueCount for that song should no longer affect future score.
```

A missed-session boost should mean "do not let this disappear," not "punish the user forever."

---

## Problem 4: The algorithm does not model song-specific stability ⬜ PENDING (Phase 3)

The current algorithm uses mastery level as the main interval source. That is fine for v1, but it means all level-5 songs start with the same target interval, even if one has been stable for months and another has only recently reached level 5.

Modern spaced repetition systems tend to model memory state per item rather than relying only on fixed boxes or levels. The most important concepts to borrow are:

- difficulty: how hard the item is for this learner
- stability: how long the item can go before it meaningfully decays
- retrievability: how likely the learner is to recall or perform it successfully today

For Glissanki, these should be adapted to music:

- difficulty = user-entered song difficulty
- stability = how stable the piece has proven across recent practice
- retrievability = how ready the song is likely to be today, based on time since practice and recent ratings

### Recommendation

Add a future `SongSchedulingState` model.

Suggested fields:

```kotlin
data class SongSchedulingState(
    val songId: String,
    val stabilityDays: Double,
    val lastComputedRetrievability: Double?,
    val hardRatingStreak: Int,
    val easyRatingStreak: Int,
    val lastUpdatedDate: LocalDate
)
```

For v1.1 or v2, use `stabilityDays` instead of only mastery-level target interval.

---

## Problem 5: The most recent rating may overreact to one unusual session ⬜ PENDING (future)

The scheduler currently uses only the most recent rating. This is simple and consistent with the current product decision, but one bad practice session can be noisy.

Musicians have off days. A song can feel bad due to fatigue, instrument setup, tempo choice, lack of warmup, or mood.

### Recommendation

Keep most-recent rating for v1, but later switch to a recency-weighted rating trend.

Simple version:

```text
ratingTrend = weighted average of last 3 ratings
weights = 0.60, 0.30, 0.10
```

Mapping:

```text
HARD = 1.25
NORMAL = 1.00
EASY = 0.85
```

This keeps recent feedback important but reduces overreaction.

---

## Problem 6: Grouping can be too aggressive for unstable fluent songs ✅ RESOLVED (Phase 1)

Currently, level 6 and 7 songs can be grouped. This is a good idea, but a fluent song marked "needs more frequent practice" or recently rated HARD may need a full session.

### Recommendation

Only group high-mastery songs when they are stable.

A song should be groupable only if:

```text
masteryLevel >= 6
needsMoreFrequentPractice == false
mostRecentRating != HARD
score < 1.25
```

If a level-6/7 song is due because it is unstable, difficult, recently hard, or flagged, give it its own session.

---

## Problem 7: Optional reviews should not crowd out true due work in the forecast ⬜ PENDING (Phase 2)

The current forecast simulates due sessions as completed but does not simulate optional reviews as completed. This is a reasonable conservative choice.

However, the app should clearly treat optional reviews as extra useful practice, not part of the minimum maintenance plan.

### Recommendation

Keep optional reviews out of simulated last-practice updates.

But label forecast types internally:

```kotlin
enum class ForecastSessionType {
    DUE,
    CATCH_UP,
    OPTIONAL_REVIEW
}
```

This gives the UI and developer tools clearer diagnostics.

---

## Problem 8: The algorithm does not yet support capacity awareness ⬜ PENDING

For v1, Glissanki intentionally allows overloaded schedules. That is acceptable.

But the scheduler should still calculate an internal capacity pressure metric for Developer Mode.

### Recommendation

Add debug-only capacity metrics:

```text
activeSongCount
dueSongCountToday
practiceSlotsPerWeek
estimatedMinimumSlotsPerWeek
capacityRatio = estimatedMinimumSlotsPerWeek / practiceSlotsPerWeek
```

Do not warn users in v1 unless desired later. But expose this in Developer Mode.

---

## 4. Research-Aligned Design Principles for Glissanki

## Principle 1: Spacing should remain central

Spaced practice is strongly supported across learning domains. For Glissanki, the core insight is that songs should not be practiced only in bursts and then ignored. They should return after increasing or stable intervals, with difficult songs recurring sooner.

### Product implication

Keep the scheduler centered on days since last practice and target interval.

---

## Principle 2: Retrieval matters, not just exposure

For flashcards, retrieval means recalling the answer. For music, retrieval means being able to start and perform the piece from memory, from notation, or from a cold start without excessive relearning.

### Product implication

The completion flow should encourage the user to rate how the piece actually performed, not how familiar it felt.

Potential future wording:

```text
How did this feel from a cold start?
- Hard / unstable
- Normal / okay
- Easy / confident
```

This better aligns the rating with retrieval/performance readiness.

---

## Principle 3: Early learning and maintenance should behave differently

New and difficult pieces benefit from focused, blocked practice. Mature pieces can benefit from spacing, review, and sometimes interleaving.

### Product implication

Use different scheduling behavior by mastery level:

| Level | Scheduling style |
|---|---|
| 1-2 | frequent, full-session, not grouped |
| 3-4 | frequent, mostly full-session |
| 5 | moderate spacing, usually full-session |
| 6-7 | maintenance spacing, can group if stable |

---

## Principle 4: Interleaving should be used carefully

Research on contextual interference and interleaving is mixed in music. Interleaving can improve retention and transfer, but difficult musical tasks can overload working memory, especially when the material is hard or unfamiliar.

### Product implication

Do not interleave/group new or struggling songs.

Use grouping/interleaving primarily for stable, high-mastery repertoire.

---

## Principle 5: Sleep and day-level spacing matter for motor learning

Music practice involves procedural memory. Evidence from musician skill-learning research suggests that spacing practice across longer intervals, especially across sleep, can improve consolidation.

### Product implication

The current rule that multiple same-day practices count as one practiced day for scheduling is good. Keep it.

Do not let same-day extra sessions push a song far into the future multiple times.

---

## Principle 6: Deliberate practice quality matters

The scheduler can decide when to practice, but it cannot guarantee that practice is effective. Music performance improvement depends heavily on focused, effortful practice with feedback.

### Product implication

The algorithm should not optimize only for total minutes. It should prioritize songs that the user reports as difficult, unstable, or needing more focused work.

---

## 5. Recommended Implementation Plan

## Phase 1: Low-Risk Fixes Now ✅ COMPLETE (2026-06-23)

All six items were implemented in `BasicPracticeScheduler.kt` and verified by 51 passing unit tests.

### 1. Correct difficulty scale ✅

```kotlin
val difficultyModifier = 1.0 + ((song.difficulty.coerceIn(1, 5) - 3) * 0.10)
```

`Song.difficulty` docstring updated to 1–5. `scheduling-algorithm-analysis.md` updated.

### 2. Use final score for due classification ✅

```kotlin
val isDue = score >= 1.0
```

`SongPriorityScore.isDue` KDoc and `PracticeScheduler` interface docstrings updated.

### 3. Cap missed/deferred modifier ✅

```kotlin
val missedModifier = minOf(1.60, 1.0 + missedDueCount * 0.15)
```

### 4. Reset missed penalty after completion ✅

```kotlin
missedDueCount = missed/deferred due tasks scheduled AFTER lastPracticedDate
```

Implemented via `missedDueCountFor(songId, tasks, since = lastPracticedDate)`. Forecast seed also updated to use real `lastPracticedDate` as the filter boundary for consistency with `calculatePriorityScores`.

### 5. Tighten grouping eligibility ✅

```kotlin
private fun isGroupable(score: SongPriorityScore, song: Song): Boolean =
    song.masteryLevel.level >= 6 &&
        !song.needsMoreFrequentPractice &&
        score.ratingModifier < 1.25 &&   // mostRecentRating != HARD
        score.score < 1.25
```

Both primary and partner must satisfy `isGroupable`.

### 6. Add score diagnostics ✅

`DeveloperToolsScreen.kt` `PriorityScoreRow` and `DeveloperRepository.buildDebugSnapshot()` now show all score components including `missedDueCount` (`missN`). DUE/opt badge reflects score-based isDue automatically.

---

## Phase 2: Better Musical Scheduling ⬜ PENDING

These changes still keep the algorithm simple but make it more music-aware.

### 1. Add stable/unstable classification internally

Even before adding a full memory-state model, classify a song internally:

```text
stable = level >= 6
      && mostRecentRating != HARD
      && needsMoreFrequentPractice == false
```

Use this to decide:

- whether grouping is allowed
- whether optional review is appropriate
- whether a song should get a full session

### 2. Add catch-up session type

Distinguish:

- Due
- Catch-up
- Optional review

Catch-up means:

```text
missed/deferred due task carried forward
```

Catch-up sessions should outrank optional review.

### 3. Make new songs more protected

For levels 1-2:

- Never group
- Never treat as optional review
- Prefer daily scheduling when capacity allows
- Do not allow an Easy rating to push them too far out

Suggested rule:

```text
If level <= 2:
    max interval = 1 day
```

### 4. Avoid over-rewarding Easy on maintenance songs

For active repertoire maintenance, even very easy songs should not disappear for too long.

Suggested rule:

```text
maximumActiveInterval = 14 days
```

This preserves the requirement that active maintenance songs should be played at least every two weeks when capacity allows.

---

## Phase 3: Add Per-Song Stability ⬜ PENDING

This is the best long-term improvement.

Add a scheduler state table:

```kotlin
@Entity(tableName = "song_scheduling_state")
data class SongSchedulingStateEntity(
    val songId: String,
    val stabilityDays: Double,
    val hardRatingStreak: Int,
    val easyRatingStreak: Int,
    val lastUpdatedDate: String
)
```

### Initial stability by mastery level

```text
Level 1: 1.0
Level 2: 1.0
Level 3: 2.0
Level 4: 3.0
Level 5: 5.0
Level 6: 8.0
Level 7: 12.0
```

### Update after each completed session

Suggested starting rules:

```text
If HARD:
    stabilityDays = max(1.0, stabilityDays * 0.70)

If NORMAL:
    stabilityDays = min(maxForLevel, stabilityDays * 1.05)

If EASY:
    stabilityDays = min(14.0, stabilityDays * 1.15)
```

Difficulty should affect growth:

```text
difficultyGrowthPenalty = 1.0 - ((difficulty - 3) * 0.05)
```

So harder songs gain stability more slowly.

### Due score

```text
dueScore = daysSinceLastPractice / stabilityDays
```

Then apply smaller modifiers:

```text
priority = dueScore
         * needsMorePracticeModifier
         * missedModifier
```

In this model, difficulty is partly baked into stability growth rather than constantly multiplying priority forever.

---

## Phase 4: Add Retrieval/Performance Readiness Later ⬜ PENDING

A future version could ask one additional question after a session:

```text
Could you play it from a cold start?
- No
- Partly
- Yes
```

This would be more musically meaningful than rating alone.

But do not add this until the basic app is stable. The current Hard / Normal / Easy rating is enough for v1.

---

## 6. Proposed v1.1 Algorithm ✅ IMPLEMENTED (2026-06-23)

This is now the live algorithm in `BasicPracticeScheduler.kt`.

```text
targetInterval = intervalForMasteryLevel(level)

daysSinceLastPractice =
    if no logs:
        targetInterval
    else:
        days between last practice date and schedule date

baseUrgency = daysSinceLastPractice / targetInterval

difficultyModifier =
    1.0 + ((difficulty - 3) * 0.10)

needsMorePracticeModifier =
    1.35 if needsMoreFrequentPractice else 1.0

ratingModifier =
    HARD: 1.25
    NORMAL: 1.00
    EASY: 0.85

missedModifier =
    min(1.60, 1.0 + missedDueCountSinceLastPractice * 0.15)

score =
    baseUrgency
    * difficultyModifier
    * needsMorePracticeModifier
    * ratingModifier
    * missedModifier

isDue =
    score >= 1.0

isGroupable =
    level >= 6
    && needsMoreFrequentPractice == false
    && mostRecentRating != HARD
    && score < 1.25
```

This version fixes the biggest conceptual weakness: modifiers now affect whether a song is due, not just how due songs are sorted.

---

## 7. Suggested Coding AI Prompt

Use this prompt with the coding AI:

```text
Review the current BasicPracticeScheduler implementation and update it according to the Glissanki Scheduling Algorithm Improvement Report.

Implement only Phase 1 changes first:

1. Enforce difficulty as 1-5.
2. Use final priority score, not baseUrgency alone, to classify isDue.
3. Cap missedModifier at 1.60.
4. Compute missedDueCount only for missed/deferred due tasks after the song's last completed practice date.
5. Tighten grouping so level 6/7 songs are grouped only if:
   - needsMoreFrequentPractice is false
   - mostRecentRating is not HARD
   - final score is below 1.25
6. Add or update developer diagnostics so priority scores show all score components.

Do not implement Phase 2 or Phase 3 yet unless explicitly instructed. Add unit tests for each changed behavior.
```

---

## 8. Recommended Tests

Add unit tests for:

### Difficulty scale

- Difficulty 1 gives 0.80 modifier.
- Difficulty 3 gives 1.00.
- Difficulty 5 gives 1.20.
- Values outside 1-5 are coerced.

### Due classification

- A not-yet-due song can become due if hard/flagged/difficult.
- An easy song below threshold remains optional.
- Due classification uses final score.

### Missed modifier

- Missed modifier increases score.
- Missed modifier caps at 1.60.
- Missed tasks before last practice do not count.

### Grouping

- Level 7 normal stable song can group.
- Level 7 HARD song cannot group.
- Level 7 needs-more-practice song cannot group.
- Level 7 score >= 1.25 cannot group.
- Level 5 never groups.

### Optional review

- Optional reviews fill empty slots.
- Skipping optional review does not increase missed count.
- Completing optional review updates practice history.

### Forecast

- Due sessions advance simulated practice date.
- Optional reviews do not advance simulated practice date.
- Vacation days produce no sessions.

---

## 9. Research Basis

This report is based on the following research themes:

- Spacing and retrieval practice improve durable learning across domains.
- Adaptive scheduling should respond to learner performance rather than only fixed intervals.
- Modern SRS models often track item difficulty, stability, and retrievability.
- Music learning involves procedural memory and motor consolidation, not just factual recall.
- Practice separated by sleep can improve music-related motor learning.
- Interleaving/contextual interference can help retention in some conditions, but music research is mixed and suggests caution for difficult or unfamiliar material.
- Deliberate practice quality matters; the scheduler should prioritize difficult, unstable, or flagged repertoire rather than only accumulating minutes.

Key sources consulted:
- Carpenter, Pan, and Butler, 2022, Nature Reviews Psychology: spacing and retrieval practice.
- Cepeda et al., 2008: spacing effects and retention intervals.
- Simmons, 2012: distributed practice and procedural memory consolidation in musicians.
- Carter and Grahn, 2016: blocked and interleaved practice in advanced clarinet performance.
- Mathias and Goldman, 2025: contextual interference in high-level violin practice.
- Platz et al., 2014: deliberate practice and musical achievement.
- Free Spaced Repetition Scheduler documentation: difficulty, stability, retrievability model.
- Tabibian et al., 2019: adaptive spaced repetition optimization.

---

## 10. Final Recommendation

Phase 1 is complete. The v1.1 algorithm is live: modifiers affect due status, missed penalties are capped and reset on practice, difficulty is standardized at 1–5, and grouping is stability-gated.

**Next decision point:** Use real practice data to assess whether Phase 2 or Phase 3 is worthwhile.

- **Phase 2** is the lower-effort next step. It adds music-aware rules within the existing scoring model: a stable/unstable flag, a catch-up session type, new-song protection (L1–2 max 1-day interval), and a 14-day maximum active-maintenance interval. No new persistence required.
- **Phase 3** is the stronger long-term improvement: per-song `stabilityDays` replaces fixed mastery-level intervals, updated after each session based on rating and difficulty. Requires a new Room entity and migration.

The report's original advice stands: implement Phase 2 first if scheduling feels off after real-world use. Skip to Phase 3 only if Phase 2 proves insufficient for long-established repertoire that isn't consolidating as expected.
