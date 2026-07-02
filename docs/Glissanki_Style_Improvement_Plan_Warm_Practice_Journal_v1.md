# Glissanki Style Improvement Plan — Warm Practice Journal v1

## Purpose

This document defines a full style and polish improvement plan for Glissanki, a local-first Android repertoire practice app for musicians. The goal is to replace the current generic Material 3 look with a more distinctive, cohesive visual identity while keeping the app elegant, readable, practical, and simple.

The new visual identity should feel like an **elegant practice journal with warm studio materials**: parchment, paper, rosewood, amber, charcoal, wood, quiet music notation accents, and soft journal-like surfaces. It should not feel medieval, fantasy-heavy, playful, cluttered, or overly decorative.

## Core Design Identity

### Target mood

Glissanki should feel like:

- A warm music practice journal
- A refined repertoire notebook
- A quiet studio companion
- Elegant, simple, modern, and focused
- Bookish and literary without using custom fonts
- Musical without being ornamental or theatrical

### Avoid

Do not make the app feel:

- Medieval or fantasy-themed
- Bright, playful, or game-like
- Overly decorative
- Texture-heavy
- Skeuomorphic
- Generic default Material 3
- Cold or clinical

## Major Design Decisions

### 1. New default visual direction

Use a new default theme based on:

- Parchment
- Rosewood
- Muted amber
- Charcoal
- Walnut / warm wood tones

Suggested default palette ID:

```kotlin
parchment_journal
```

or:

```kotlin
parchmentRosewood
```

### 2. Replace current palette set

Replace the current five palettes with a smaller curated set of three palettes:

1. **Parchment Journal** — default
2. **Forest Study**
3. **Indigo Nocturne**

Each palette should have a complete light and dark version.

Remove palettes that do not fit the new design system unless they are fully reworked into the curated set.

### 3. Remove Material You dynamic color

Remove Material You dynamic color from the user-facing design system.

Implementation requirements:

- Remove the dynamic color toggle from Settings.
- Remove `dynamicColor` as a user-facing option.
- Do not allow wallpaper-derived colors to override Glissanki palettes.
- Preserve a consistent app identity across devices.
- Keep theme mode selection: System / Light / Dark.

### 4. Theme mode

Default theme mode should follow the system setting.

The app should still allow:

- System default
- Light mode
- Dark mode

Dark mode should receive equal or greater polish than light mode, because dark mode is expected to be a preferred use case.

### 5. Dark mode priority

Dark mode should be first-class, not an afterthought.

Dark mode design should use:

- Charcoal backgrounds
- Espresso / dark warm surfaces
- Amber primary accents
- Muted rosewood or palette-specific secondary accents
- Warm parchment/off-white text
- Low-contrast warm borders

Avoid:

- Pure black backgrounds
- Bright white text
- Neon accents
- Cold blue-gray defaults unless used intentionally in Indigo Nocturne

## Color System

## Design token strategy

Use **Glissanki-specific design tokens first**, then map them into Material 3 color roles.

This allows custom components to use meaningful visual concepts instead of only generic Material role names.

Recommended token names:

```kotlin
data class GlissankiPaletteTokens(
    val backgroundBase: Color,
    val surfacePaper: Color,
    val surfaceRaised: Color,
    val primaryAccent: Color,
    val secondaryAccent: Color,
    val tertiaryAccent: Color,
    val textPrimary: Color,
    val textMuted: Color,
    val borderSubtle: Color,
    val warningMuted: Color,
    val ratingHard: Color,
    val ratingNormal: Color,
    val ratingEasy: Color
)
```

Possible semantic token aliases:

- `parchment`
- `paper`
- `rosewood`
- `amber`
- `charcoal`
- `espresso`
- `walnut`
- `borderSubtle`
- `ratingHard`
- `ratingNormal`
- `ratingEasy`

Then map these tokens into:

- `lightColorScheme()`
- `darkColorScheme()`
- shared component defaults

## Palette 1: Parchment Journal — Default

### Light mode

| Role | Hex |
|---|---:|
| Background parchment | `#F5EBD8` |
| Surface paper | `#FFF8EA` |
| Raised paper | `#FAF0DC` |
| Primary rosewood | `#7A2E35` |
| Secondary muted amber | `#B7791F` |
| Tertiary walnut | `#6B4A2F` |
| Text charcoal | `#25211D` |
| Muted text | `#6F6255` |
| Subtle border | `#D8C4A8` |
| Warning rust | `#9A4A32` |
| Rating hard | `#9A4A32` |
| Rating normal | `#8A7B68` |
| Rating easy | `#8A7A2F` |

### Dark mode

| Role | Hex |
|---|---:|
| Background charcoal | `#181614` |
| Surface espresso | `#24201C` |
| Raised surface | `#2D2721` |
| Primary amber | `#D6A24A` |
| Secondary muted rosewood | `#B56A70` |
| Tertiary warm walnut | `#A9825A` |
| Text parchment | `#F3E8D2` |
| Muted text | `#C1B29C` |
| Subtle border | `#4A3A2B` |
| Warning rust | `#C97A55` |
| Rating hard | `#C97A55` |
| Rating normal | `#A99A84` |
| Rating easy | `#C3A94B` |

## Palette 2: Forest Study

### Light mode

| Role | Hex |
|---|---:|
| Background cream | `#F1EAD7` |
| Surface paper | `#FBF6E8` |
| Raised paper | `#F4EBD8` |
| Primary forest | `#2F5D3A` |
| Secondary brass | `#A7792B` |
| Tertiary walnut | `#6A4A32` |
| Text charcoal | `#20241F` |
| Muted text | `#5F6A5D` |
| Subtle border | `#CFC3A5` |
| Warning rust | `#934E36` |
| Rating hard | `#934E36` |
| Rating normal | `#78806D` |
| Rating easy | `#6F7E3A` |

### Dark mode

| Role | Hex |
|---|---:|
| Background forest charcoal | `#121812` |
| Surface deep moss | `#1D241C` |
| Raised surface | `#263022` |
| Primary moss | `#8DAA72` |
| Secondary brass | `#C29A4A` |
| Tertiary walnut | `#A47A55` |
| Text parchment | `#EEE6D2` |
| Muted text | `#B8C0AA` |
| Subtle border | `#394531` |
| Warning rust | `#C77955` |
| Rating hard | `#C77955` |
| Rating normal | `#9DA790` |
| Rating easy | `#AFC66A` |

## Palette 3: Indigo Nocturne

### Light mode

| Role | Hex |
|---|---:|
| Background ivory slate | `#EEF0E8` |
| Surface soft ivory | `#FAFAF1` |
| Raised surface | `#F1F2EA` |
| Primary muted indigo | `#4A578C` |
| Secondary dusty teal | `#3F7C78` |
| Tertiary muted plum | `#71546E` |
| Text charcoal | `#202229` |
| Muted text | `#5E6371` |
| Subtle border | `#C8CBD6` |
| Warning muted plum-rust | `#93505A` |
| Rating hard | `#93505A` |
| Rating normal | `#74798A` |
| Rating easy | `#4F827C` |

### Dark mode

| Role | Hex |
|---|---:|
| Background blue charcoal | `#12151D` |
| Surface deep slate | `#1D2230` |
| Raised surface | `#262C3D` |
| Primary soft indigo | `#A7B4E8` |
| Secondary dusty teal | `#7FC7BE` |
| Tertiary muted plum | `#C49BC0` |
| Text soft ivory | `#EEEFF4` |
| Muted text | `#B9BDCC` |
| Subtle border | `#394158` |
| Warning muted rose | `#D28A92` |
| Rating hard | `#D28A92` |
| Rating normal | `#A8ADBD` |
| Rating easy | `#8CCFC7` |

## Material 3 Role Mapping

Map Glissanki tokens into Material roles approximately like this:

```kotlin
lightColorScheme(
    background = tokens.backgroundBase,
    surface = tokens.surfacePaper,
    surfaceVariant = tokens.surfaceRaised,
    primary = tokens.primaryAccent,
    secondary = tokens.secondaryAccent,
    tertiary = tokens.tertiaryAccent,
    onBackground = tokens.textPrimary,
    onSurface = tokens.textPrimary,
    onSurfaceVariant = tokens.textMuted,
    outline = tokens.borderSubtle,
    error = tokens.warningMuted
)
```

Use actual `lightColorScheme()` and `darkColorScheme()` calls rather than constructing `ColorScheme` manually unless the current architecture already does so.

Do not hardcode colors inside screens.

## Surfaces and Cards

## Soft paper card direction

Cards should feel like soft paper panels rather than generic Material cards.

Use:

- Warm paper surfaces
- Slightly softened rounded corners
- Subtle borders
- Very gentle elevation or tonal separation
- Minimal shadow
- Clear but quiet section separation

Avoid:

- Bright white cards
- Heavy drop shadows
- Strong outlines
- Overly rounded/bubbly shapes
- Real texture assets or noise overlays

## Shared `GlissankiCard`

Create a shared `GlissankiCard` component.

Initial variants:

```kotlin
enum class GlissankiCardEmphasis {
    Standard,
    Elevated,
    Quiet,
    Highlight,
    Warning
}
```

Possible use:

- `Standard`: normal paper card
- `Elevated`: Today top card / Timer focus card
- `Quiet`: optional reviews, secondary settings panels
- `Highlight`: next-up session, selected states
- `Warning`: destructive confirmations or risky actions

Do not overbuild variants at first. Start with the cases needed by Today, Timer, Stats, and Settings.

## Shapes

Current shapes are already centralized. Adjust them slightly softer, but do not make them playful.

Suggested direction:

- Small controls: 8dp
- Chips: pill shape
- Standard cards: 16dp
- Elevated cards / dialogs: 20dp
- Large panels: 24dp
- Keep extra-large shapes controlled; avoid bubbly 28dp+ everywhere

## Typography

## Direction

Typography should feel:

- Bookish
- Literary
- Calm
- Practice-journal-like
- Clear and readable

Do not add custom fonts in this pass.

Use Material typography with small adjustments only:

- Slightly stronger title hierarchy
- Better section headers
- Comfortable body text
- Muted metadata text
- Avoid decorative typography

Possible adjustments:

- Use slightly heavier `titleMedium` / `titleLarge`
- Use muted color for metadata
- Use letter spacing sparingly for section labels
- Keep forms and dense lists highly readable

## Buttons and Actions

## Button hierarchy

Use mixed hierarchy.

### Primary actions

Use filled rosewood/amber primary buttons depending on palette and mode.

Examples:

- Start session
- Complete session
- Save
- Add song

### Secondary actions

Use paper-outline or tonal buttons.

Examples:

- Skip
- Defer
- Cancel
- Edit
- View details

### Destructive actions

Use muted rust/rose tones, not harsh bright red.

Examples:

- Delete song
- Delete log
- Reset data
- Clear history

Destructive states should be serious and unmistakable, but still visually compatible with the palette.

## Chips and Badges

Create a shared subtle chip style.

Recommended component names:

```kotlin
GlissankiChip
InfoChip
RatingChip
DifficultyChip
StatusChip
```

Use chips for:

- Difficulty
- Session rating
- Optional review
- Status labels
- Small metadata tags

## Difficulty chips

Difficulty should be subtle.

Example:

```text
Difficulty 3/5
```

Do not use loud color coding.

## Rating chips

Ratings should be subtle warm badges:

- Hard: muted rust / rosewood
- Normal: neutral parchment / muted gray-brown
- Easy: muted amber / olive

Avoid bright red/green feedback unless required for accessibility.

## Forms and Inputs

Forms should use soft paper-style fields.

Requirements:

- Keep standard Material behavior.
- Use warm paper backgrounds.
- Use warm border colors.
- Focused border should use rosewood, amber, forest, or indigo depending on palette.
- Text should use charcoal or warm off-white.
- Helper text should be muted.
- Error text and borders should use muted rust/rose.
- Autocomplete fields should match the same visual treatment.

Likely implementation targets:

- `AutocompleteTextField`
- Add/edit song fields
- Settings rows with text inputs
- Log/session dialogs
- Any search/filter fields if added later

## Section Headers

Section headers should combine:

1. A subtle accent line
2. A small musical icon or mark

Direction:

- Small note, staff-line, ledger-line, bookmark, or journal mark
- Very quiet; not decorative clutter
- Use the current palette accent
- Keep text readable and simple

Possible shared component update:

```kotlin
SectionHeader(
    title = "Today",
    icon = ...
)
```

or:

```kotlin
SectionHeader(
    title = "Due today",
    motif = SectionMotif.MusicNote
)
```

## Empty States

Empty states should feel like encouraging journal notes.

Direction:

- Soft paper card
- Small music/staff/note accent
- Warm concise copy
- Gentle encouragement
- No large illustrations
- No heavy moon/star decoration except mastery/progress contexts

Examples:

```text
No songs due today.
Your practice desk is clear.
```

```text
No repertoire yet.
Add your first piece to begin building your practice journal.
```

## Mastery Level Visuals

The app already uses a moon/star identity for mastery levels. Preserve this.

Do not replace the mastery system with generic dots or progress bars.

## Context-aware mastery display

Use different visual treatments depending on density/context.

### Dense rows

Use plain emoji markers.

Example:

```text
🌗 Level 4
```

### Detail screens, headers, dialogs

Use framed chips.

Example:

```text
🌕 Performance-ready
```

inside a small warm chip.

### Stats/history

Use emoji plus text.

Example:

```text
🌙 Learning sections
```

## Main Screen Motifs

Use one coherent design language everywhere, with very subtle screen-specific motifs.

## Today

Motif: practice desk / daily practice journal.

Direction:

- Slightly elevated home feel
- Strongest visual hierarchy
- Next-up session should be clearly prominent
- Due sessions should use rosewood/amber accent
- Optional review should be quieter
- Completed sessions should be muted and calm
- Missed/deferred should be clear but not punitive
- Custom/unscheduled sessions should be distinct but not loud

## Timer

Motif: music stand / focused practice space.

Direction:

- Warm focus card
- Slightly more expressive motion than the rest of the app
- Gentle progress animation
- Large readable time display
- Calm controls
- Avoid gamified countdown energy
- Completion should feel satisfying but quiet

## Repertoire

Motif: library/catalog.

Direction:

- Paper-like list rows
- Clear title hierarchy
- Subtle metadata chips
- Plain mastery emoji in dense rows
- Avoid clutter

## Song Detail

Motif: journal entry / repertoire page.

Direction:

- Framed mastery chip
- Paper panels for metadata/history
- Clear session history
- Subtle chips for difficulty, status, rating
- Avoid dense unstyled text blocks

## Scheduling

Motif: practice forecast.

Direction:

- Warm forecast cards
- Due/optional/future states visually distinct
- Avoid alarmist overdue styling
- Use subtle schedule explanation affordances if available
- Keep practical readability above ornament

## Stats

Motif: ledger / practice record book.

Direction:

- Warm stat cards
- Rosewood/amber chart accents
- Subtle ledger-like structure
- Avoid dashboard clutter
- Retain readability and numeric clarity

## Settings

Motif: elegant control panel.

Direction:

- Clean settings cards
- Simple labels
- Clear state controls
- Theme/palette controls should preview the new curated palettes
- Remove Material You controls

## Developer Tools

Motif: utilitarian/debug.

Direction:

- More plain and functional than the user-facing app
- Still uses theme colors
- Do not over-style debug screens
- Warning/destructive actions still use muted rust/rose treatment

## Bottom Navigation

Keep standard bottom navigation layout.

Style:

- Selected item uses rosewood/amber/primary accent
- Inactive items use muted text
- Use warm selected container if needed
- Do not make navigation custom or ornamental

## Motion and Animation

Use subtle polish.

The app already has good animation foundations, so build on the existing system rather than replacing it.

Add:

- Soft card transitions where helpful
- Gentle button press/selection feedback
- Quiet chip selection transitions
- Timer progress motion
- Slightly more expressive motion on Timer only

Avoid:

- Bouncy motion
- Game-like transitions
- Excessive screen animation
- Decorative motion unrelated to user action

## App Icon

Keep the current eighth-note motif, but refine it to match the new style.

Direction:

- Elegant journal/music identity
- Warmer palette
- Rosewood/amber/parchment direction
- Simple and readable at launcher size
- Do not make it fantasy-themed
- Avoid overly detailed icon art

Important implementation requirement:

- Regenerate stale legacy mipmap WebP icons after the vector/icon update.

## Specific File and Code Targets

## Theme files

Likely targets:

```text
ui/theme/Color.kt
ui/theme/Palettes.kt
ui/theme/Theme.kt
ui/theme/Shape.kt
ui/theme/Spacing.kt
```

Tasks:

- Add Glissanki design tokens.
- Replace old palette set with three curated palettes.
- Add light/dark token sets for each curated palette.
- Map tokens into Material 3 schemes.
- Remove Material You dynamic color support.
- Preserve System / Light / Dark theme mode.
- Slightly soften shapes if needed.
- Keep spacing centralized.

## Shared components

Likely targets:

```text
ui/components/SectionHeader.kt
ui/components/ConfirmDialog.kt
ui/components/LoadingState.kt
ui/components/EmptyState.kt
ui/components/SwitchRow.kt
ui/components/StepperRow.kt
ui/components/ThemeModeRow.kt
ui/components/MasteryLevelDropdown.kt
ui/components/MasteryLevelDot.kt
ui/components/AutocompleteTextField.kt
ui/components/EditLogDialog.kt
ui/components/CompletionDialog.kt
ui/components/UnscheduledLogDialog.kt
ui/components/SessionRatingLabel.kt
```

Add or update:

```text
GlissankiCard.kt
GlissankiChip.kt
DifficultyChip.kt
RatingChip.kt
StatusChip.kt
```

Tasks:

- Introduce shared paper card component.
- Introduce subtle chip/badge components.
- Update section headers with accent line and optional motif.
- Update empty states to journal-style cards.
- Update inputs to paper-style fields.
- Update mastery display to context-aware emoji/chip treatment.
- Update destructive dialogs with muted rust/rose styling.

## Screen files

Apply styling to:

```text
Today screen
Timer screen
Repertoire screen
Song detail screen
Scheduling screen
Stats screen
Settings screen
Developer tools screen
Onboarding screens
```

Tasks:

- Use `GlissankiCard` where appropriate.
- Use shared chips instead of one-off labels.
- Preserve existing behavior.
- Do not hardcode colors.
- Use Material theme roles and/or Glissanki tokens.
- Verify dense rows remain readable.

## Implementation Phases

## Phase 1 — Theme foundation

Implement:

- New token system
- Three curated palettes
- Light/dark mode for each palette
- Material 3 role mapping
- Remove Material You dynamic color setting
- Preserve System / Light / Dark theme mode
- Update palette selection UI

Acceptance criteria:

- App compiles.
- Theme switching works.
- All three palettes work in light and dark mode.
- Material You toggle is gone.
- No screen behavior changes.

## Phase 2 — Shared visual components

Implement:

- `GlissankiCard`
- Shared chip/badge components
- Updated `SectionHeader`
- Updated `EmptyState`
- Updated input field styling
- Context-aware mastery marker/chip
- Muted destructive/warning styling

Acceptance criteria:

- Shared components render correctly in all palettes.
- Dense rows remain readable.
- Chips are subtle, not loud.
- Error/destructive states are clear but palette-compatible.

## Phase 3 — Main screen polish

Apply new style to:

- Today
- Timer
- Repertoire
- Song Detail
- Scheduling
- Stats
- Settings
- Developer Tools

Prioritize:

1. Today
2. Timer
3. Repertoire / Song Detail
4. Stats
5. Settings
6. Developer Tools

Acceptance criteria:

- Today feels like the app home.
- Timer feels focused and slightly more expressive.
- Stats feel like a warm practice ledger.
- Developer Tools remain functional and not over-designed.

## Phase 4 — Motion polish

Implement:

- Subtle card transitions
- Gentle button/chip feedback
- Timer progress animation
- Slightly more expressive timer motion

Acceptance criteria:

- Motion feels calm.
- No bouncy/game-like behavior.
- Existing animations are preserved unless improved.
- App still feels fast and responsive.

## Phase 5 — App icon and assets

Implement:

- Refined eighth-note icon
- Palette-consistent icon colors
- Regenerate legacy mipmap WebP assets
- Confirm adaptive icon appearance

Acceptance criteria:

- Launcher icon looks intentional.
- Legacy icons are no longer stale.
- Icon remains readable at small sizes.

## Phase 6 — QA and verification

Verify:

- Light mode for all three palettes
- Dark mode for all three palettes
- Compact-width screens
- Long song titles
- Dense repertoire lists
- Empty states
- Dialogs
- Error states
- Destructive confirmations
- Timer in foreground/background/lock notification if relevant
- Basic accessibility contrast
- Touch target sizing
- Text scale behavior

## Final Verification Checklist

Before considering the style pass complete, confirm:

- [ ] Three curated palettes replace the previous five-palette set.
- [ ] Parchment Journal is the default palette.
- [ ] Each palette has a complete light and dark scheme.
- [ ] Dark mode has been manually checked for each palette.
- [ ] Theme mode follows system by default.
- [ ] Manual Light / Dark / System selection still works.
- [ ] Material You dynamic color has been removed from Settings.
- [ ] No screen-level hardcoded colors were introduced.
- [ ] Glissanki design tokens exist and map into Material 3 roles.
- [ ] `GlissankiCard` or equivalent shared card component exists.
- [ ] Chips/badges are shared components.
- [ ] Difficulty and rating chips are subtle.
- [ ] Inputs use the warmer paper-style field treatment.
- [ ] Section headers use subtle accent line + optional music mark.
- [ ] Empty states feel like warm journal notes.
- [ ] Mastery moon/star identity is preserved.
- [ ] Dense rows use plain mastery emoji.
- [ ] Detail/dialog contexts use framed mastery chips.
- [ ] Today screen has stronger home hierarchy.
- [ ] Timer has warm focus styling and slightly richer motion.
- [ ] Stats use warm ledger-style cards and rosewood/amber accents.
- [ ] Settings are elegant but simple.
- [ ] Developer Tools remain plain and practical.
- [ ] Destructive/warning states use muted rust/rose tones.
- [ ] App icon is refined.
- [ ] Legacy mipmap WebP icons are regenerated.
- [ ] Compact-width layout is checked.
- [ ] Accessibility contrast is checked.
- [ ] Existing behavior is preserved.

## Ready-to-Paste Coding AI Prompt

```text
I have a Kotlin / Jetpack Compose Android app called Glissanki. I want you to execute the attached style improvement plan.

Goal:
Replace the current generic Material 3 look with a cohesive “Warm Practice Journal” visual identity: elegant, simple, bookish, musical, parchment/rosewood/amber/charcoal, soft paper cards, subtle musical accents, and polished dark mode. Do not make it medieval, fantasy-themed, playful, cluttered, or texture-heavy.

Use the implementation plan as the source of truth. Prioritize architecture cleanliness and shared components over one-off screen styling.

Key requirements:
1. Replace the current five-palette system with three curated palettes:
   - Parchment Journal, default
   - Forest Study
   - Indigo Nocturne
2. Each palette must have complete light and dark mode versions using the hex values in the plan.
3. Remove Material You dynamic color from the user-facing app and Settings.
4. Keep theme mode selection: System / Light / Dark, with System as default.
5. Add Glissanki-specific design tokens, then map them into Material 3 color roles.
6. Do not hardcode colors inside screens.
7. Create or update shared components:
   - GlissankiCard
   - subtle chip/badge components
   - difficulty chip
   - rating chip
   - status/info chip
   - updated SectionHeader
   - updated EmptyState
   - paper-style input fields
   - context-aware mastery marker/chip
8. Preserve the existing moon/star mastery identity:
   - dense rows: plain emoji
   - details/dialogs: framed chip
   - stats/history: emoji plus text
9. Style major screens according to the plan:
   - Today: elevated practice desk / daily journal feel
   - Timer: warm music-stand-like focus card with slightly more expressive but calm motion
   - Repertoire: library/catalog feel
   - Song Detail: journal entry feel
   - Scheduling: practice forecast feel
   - Stats: warm practice ledger
   - Settings: elegant control panel
   - Developer Tools: plain/debug-like, not over-designed
10. Use muted rose/rust for warnings/destructive actions, not harsh bright red.
11. Keep animations subtle, with slightly more expressiveness only on the Timer screen.
12. Refine the app icon around the existing eighth-note motif and regenerate stale legacy mipmap WebP icons.
13. Preserve all existing behavior unless a style-only refactor requires internal cleanup.
14. After implementation, run through the verification checklist in the plan.

Work in phases:
1. Theme tokens, palettes, dark mode, remove Material You.
2. Shared components.
3. Main screen polish.
4. Motion polish.
5. App icon/assets.
6. QA verification.

Before making large changes, inspect the existing theme/component structure and reuse it where possible. Keep changes idiomatic to Kotlin, Jetpack Compose, Material 3, MVVM, and the current project architecture.
```
