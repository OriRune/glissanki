# Glissanki — Style & Polish Status

*Last updated: 2026-06-23*

---

## Overview

This document captures the current state of Glissanki's visual design system, UI consistency, and outstanding polish gaps. Milestone 19 (App-Wide Polish Pass) and the post-M20 usage-notes polish pass are both complete.

---

## 1. Color & Theming

### Palette system

**Status: Complete.** Five full Material 3 palettes are defined in `ui/theme/Palettes.kt`, each with a complete `lightColorScheme(…)` and `darkColorScheme(…)` covering all key roles (primary/secondary/tertiary families, error, inverse). Raw hex constants live in `ui/theme/Color.kt` grouped per palette.

| # | ID | Display name | Key color |
|---|---|---|---|
| 1 | `deep_purple` | Deep Purple *(default)* | `#4A1880` |
| 2 | `indigo_teal` | Indigo / Teal | `#3949AB` / `#00796B` |
| 3 | `forest` | Forest | `#2E7D32` |
| 4 | `warm_amber` | Warm Amber | `#C05300` |
| 5 | `slate_mono` | Slate Mono | `#455A64` |

Error colors (`Error_Light`, `Error_Dark`, etc.) are shared across all palettes — correct Material 3 pattern.

### Theme resolution

`GlissankiTheme` (`ui/theme/Theme.kt`) resolves colors in this priority order:

1. **Material You** — if `dynamicColor = true` and API ≥ 31, use wallpaper-derived colors (opt-in; default is **off**)
2. **Selected palette** — `palette.light` or `palette.dark` based on `darkTheme`

Both `paletteId` and `dynamicColor` are persisted in DataStore and exposed in **Settings ▸ Appearance** as a live radio picker (with three-dot color swatches) plus a Material You toggle. Changes re-theme the entire app instantly.

### Hardcoded colors in screens

**None.** All `ui/screens/` consume only `MaterialTheme.colorScheme.*` — no `Color(0x…)` or `Color.` literals outside `Color.kt`. The palette swatch circles in `SettingsScreen` use `2.dp` and `18.dp` for sizing (visual geometry, not semantic color).

### Dynamic color note

Material You was the prior default (`dynamicColor = true`). It is now **opt-in** (`dynamicColor = false` default) so the chosen brand palette is always visible on devices running Android 12+.

---

## 2. Shapes & Spacing

### Shapes

`ui/theme/Shape.kt` — `GlissankiShapes` is wired into `MaterialTheme`. Currently matches M3 defaults; centralised so corner radii can be adjusted from one file.

| Token | Value |
|---|---|
| extraSmall | 4 dp |
| small | 8 dp |
| medium | 12 dp |
| large | 16 dp |
| extraLarge | 28 dp |

No custom per-screen shape overrides — all components use `MaterialTheme.shapes.*`.

### Spacing

`ui/theme/Spacing.kt` — `Spacing` object with named tokens. **Migration complete (M19 Phase G)** — all `ui/screens/` and `ui/components/` files use `Spacing.*` tokens. Only a handful of fixed-geometry literals remain (e.g., palette swatch `18.dp` / `2.dp` in SettingsScreen, which are intentional pixel-precise values).

| Token | Value | Intended use |
|---|---|---|
| `xs` | 4 dp | Micro gaps, chip/icon padding |
| `s` | 8 dp | Between related items in a row/section |
| `m` | 12 dp | Between loosely related items |
| `l` | 16 dp | Screen horizontal padding, section spacing |
| `xl` | 24 dp | Between major sections, bottom clearance |
| `xxl` | 32 dp | Empty-state padding, hero spacing |
| `screenHorizontal` | 16 dp | Alias for `l` |
| `controlWidth` | 72 dp | Stepper value column |

---

## 3. Typography

`ui/theme/Type.kt` — **Currently uses the bare Material 3 default (`Typography()`).**

No custom type scale has been defined. Screens use M3 type tokens (`bodyLarge`, `titleSmall`, `headlineMedium`, etc.) consistently, but with default sizing and no custom font.

**Outstanding:** Decide whether a custom font or adjusted scale is desired before the app ships.

---

## 4. App Icon

| Layer | File | Status |
|---|---|---|
| Background | `res/drawable/ic_launcher_background.xml` | Solid deep purple; references `@color/ic_launcher_background` in `res/values/colors.xml` |
| Foreground | `res/drawable/ic_launcher_foreground.xml` | Refined eighth-note: tilted ellipse note head (−22° rotation), proportioned stem, flag curve |
| Monochrome | `res/drawable/ic_launcher_monochrome.xml` | Dedicated silhouette (same motif, black fill; system tints at runtime) |
| Adaptive XML | `mipmap-anydpi-v26/ic_launcher.xml` + `_round.xml` | All three layers wired; `<monochrome>` points at dedicated file |
| Legacy WebP | `mipmap-{mdpi…xxxhdpi}/` | **Stale** — still depict the original placeholder icon |

**Outstanding:** Regenerate mipmap WebP files via **Android Studio ▸ Image Asset** pointing at the updated `ic_launcher_foreground.xml` and `ic_launcher_background.xml`.

**Safe zone compliance:** All foreground content sits within the 66 dp adaptive safe zone (108 dp viewport, ~21 dp margins each side). Round-mask clipping is safe.

---

## 5. Shared Components

### All components in `ui/components/`

| Component | Location | Used by |
|---|---|---|
| `SectionHeader` | `ui/components/SectionHeader.kt` | RepertoireScreen, TodayScreen, SongDetailScreen, SettingsScreen, DeveloperToolsScreen |
| `ConfirmDialog` | `ui/components/ConfirmDialog.kt` | SongDetailScreen, SettingsScreen (import + data tools), TodayScreen (timer conflict), DeveloperToolsScreen |
| `LoadingState` | `ui/components/LoadingState.kt` | RepertoireScreen, SongDetailScreen, SchedulingScreen, StatsScreen |
| `EmptyState` | `ui/components/EmptyState.kt` | RepertoireScreen, SongDetailScreen (×2 history sections), StatsScreen, TodayScreen (×2) |
| `SwitchRow` | `ui/components/SettingsControls.kt` | SettingsScreen, OnboardingScreen, SongDetailScreen, TodayScreen |
| `StepperRow` | `ui/components/SettingsControls.kt` | SettingsScreen, OnboardingScreen, TodayScreen, TimerScreen |
| `ThemeModeRow` | `ui/components/SettingsControls.kt` | SettingsScreen, OnboardingScreen |
| `MasteryLevelDropdown` | `ui/components/MasteryLevelDropdown.kt` | SongEditScreen, CompletionDialog, UnscheduledLogDialog |
| `MasteryLevelDot` | `ui/components/MasteryLevelIndicator.kt` | TodayScreen (all 4 row types), RepertoireScreen (SongRow), SongDetailScreen (mastery row) |
| `AutocompleteTextField` | `ui/components/AutocompleteTextField.kt` | SongEditScreen (Composer, Arranger, Instrument fields) |
| `EditLogDialog` | `ui/components/EditLogDialog.kt` | SongDetailScreen, TodayScreen |
| `CompletionDialog` | `ui/components/CompletionDialog.kt` | TodayScreen |
| `UnscheduledLogDialog` | `ui/components/UnscheduledLogDialog.kt` | TodayScreen |
| `SessionRatingLabel` | `ui/components/SessionRatingLabel.kt` | EditLogDialog, CompletionDialog, UnscheduledLogDialog |

All shared components are in active use. No orphaned or unadopted components remain.

---

## 6. Screen-by-Screen UI Inventory

### Today Screen

| Item | Current state |
|---|---|
| Empty state | `EmptyState` component — two variants (no sessions scheduled; no sessions forecast) |
| Loading state | Null-guarded; spinner shown until ViewModel emits |
| Error feedback | `SnackbarHost` wired; VM emits `UiEvent` on write failure |
| Animations | `animateItem()` on all list rows; `AnimatedVisibility` for section appearance |
| Accessibility | Date nav arrows, all `IconButton`s, and `StepperRow` ±  have `contentDescription` |
| Mastery dots | `MasteryLevelDot` on all 4 session row types (scheduled, completed, optional, custom) |
| SectionHeader | ✅ Uses shared component |

### Repertoire Screen

| Item | Current state |
|---|---|
| Empty state | `EmptyState` component ("No songs yet. Tap + to add one.") |
| Loading state | `LoadingState` (spinner) — null-guarded tri-state |
| Animations | `animateItem()` on song rows; `AnimatedVisibility` for retired section expand/collapse |
| Sort picker | `IconButton` (Sort icon) + `DropdownMenu` — ALPHABETICAL / BY_MASTERY / BY_COMPOSER / BY_DIFFICULTY; persisted to DataStore |
| FAB | ✅ `contentDescription = "Add song"` |
| Mastery dots | `MasteryLevelDot` on each `SongRow` |
| SectionHeader | ✅ Uses shared component |

### Song Detail Screen

| Item | Current state |
|---|---|
| Loading state | `LoadingState` (spinner) — null-guarded tri-state |
| History empty states | `EmptyState` component — "No practice sessions yet." / "No mastery changes yet." |
| Delete confirm | ✅ `ConfirmDialog(destructive = true)` |
| Retire / Restore | ✅ Immediate (no confirm needed — reversible) |
| Error feedback | `SnackbarHost` wired |
| Mastery dot | `MasteryLevelDot` beside the mastery level label |
| SectionHeader | ✅ Uses shared component |

### Song Edit Screen

| Item | Current state |
|---|---|
| Fields | Title, Composer (autocomplete), Arranger (autocomplete, optional), Instrument (autocomplete), Difficulty (stepper), Mastery level (dropdown) |
| Autocomplete | `AutocompleteTextField` with per-project suggestions (distinct values from existing songs) |
| Instrument default | Pre-filled with most recent instrument in Add mode |
| Capitalization | Title → Sentences; Composer / Arranger / Instrument → Words |
| Validation | Save button disabled when title is blank |
| Error feedback | `SnackbarHost` wired |

### Settings Screen

| Item | Current state |
|---|---|
| Palette picker | ✅ Radio list with three-dot swatches, live re-theme |
| Material You toggle | ✅ With explanatory caption |
| Data tools | Export, Import, Reset Schedule, Delete History, Delete All — all behind `BackupViewModel` state machine |
| Destructive confirms | ✅ `ConfirmDialog(destructive = true)` via `BackupViewModel.State.ConfirmDestructive` |
| Error dialogs | ✅ `AlertDialog` via `BackupViewModel.State.Error` |
| Success dialogs | ✅ `AlertDialog` via `BackupViewModel.State.Success` |
| Developer Tools | Row visible only when `developerModeEnabled`; navigates to `DeveloperToolsScreen` |
| SectionHeader | ✅ Uses shared component |

### Onboarding Screen

| Item | Current state |
|---|---|
| Step indicator | Dot row with size/color animation (`animateFloatAsState`) |
| Transitions | `AnimatedContent` cross-fade between steps |

### Scheduling Screen

| Item | Current state |
|---|---|
| Loading state | `LoadingState` spinner via `Crossfade` while forecast generates |
| Empty state | None (data always present once settings exist) |

### Stats Screen

| Item | Current state |
|---|---|
| Loading / empty / content | Tri-state via `Crossfade` — "loading" → spinner, "empty" → `EmptyState`, else content |

### Timer Screen

| Item | Current state |
|---|---|
| State machine | IDLE → PREP (15 s countdown) → RUNNING ⇄ PAUSED → COMPLETED |
| Background | `PracticeTimerService` (`LifecycleService`) with ongoing notification |
| Completion | Opens `CompletionDialog` overlay |

### Developer Tools Screen

| Item | Current state |
|---|---|
| Confirm dialogs | ✅ `ConfirmDialog` for destructive two-phase actions |
| Loading indicators | Inline `CircularProgressIndicator` for async counts/scores |
| SectionHeader | ✅ Uses shared component |

---

## 7. Navigation & Animations

**Status: Complete (M19 Phase F).**

| Animation | Location |
|---|---|
| NavHost slide + fade transitions | `GlissankiNavHost` — `enterTransition` / `exitTransition` on all composables |
| List item reorder/add/remove | `Modifier.animateItem()` on all `LazyColumn` rows (Today, Repertoire) |
| Retired section expand/collapse | `AnimatedVisibility(expandVertically + fadeIn / shrinkVertically + fadeOut)` in RepertoireScreen |
| Empty↔content swap | `Crossfade` in SchedulingScreen and StatsScreen |
| Onboarding step cross-fade | `AnimatedContent` in OnboardingScreen |
| Onboarding dot scale | `animateFloatAsState` on step indicator dots |

---

## 8. Error Surfacing

**Status: Complete (M19 Phase A).**

- `SnackbarHostState` created in `MainActivity` and threaded into `GlissankiNavHost` and all screens via parameter.
- `UiEvent.kt` (`ui/common/`) defines the one-shot event sealed interface.
- `TodayViewModel`, `SongDetailViewModel`, `SongEditViewModel`, `RepertoireViewModel` all emit `UiEvent` on write failures.
- A `LaunchedEffect` in each screen collects the VM's event flow and forwards to `snackbarHostState.showSnackbar(…)`.

---

## 9. Outstanding Polish Gaps

These items were not part of M19's scope and remain open.

| Gap | Priority | Details |
|---|---|---|
| **Legacy icon WebP** | High | Mipmap WebP files (mdpi–xxxhdpi) still show the original placeholder. Regenerate via Android Studio ▸ Image Asset after confirming icon design is final. |
| **Custom typography** | Low | `Type.kt` uses bare `Typography()`. No custom font or adjusted scale. Decide before public release. |
| **Strings / localization** | Low | `strings.xml` contains only `app_name`. All user-facing strings are hardcoded Kotlin literals. Migrate at minimum destructive-action labels and empty-state strings. |
| **Dark mode verification** | Manual | All screens need a dark-mode pass on device. |
| **Compact-width verification** | Manual | All screens need a compact-width (small phone) layout pass. |
| **Broader accessibility audit** | Low | `StepperRow` ± and `MasteryLevelDot` both have `contentDescription`. A full TalkBack walkthrough on device has not been done. |
