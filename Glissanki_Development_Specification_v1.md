# Glissanki - Development Specification v1

## Project Overview

### Working Name
Glissanki

### Purpose
Glissanki is an Android application designed to help musicians learn, maintain, and review musical repertoire using a spaced-repetition-inspired scheduling system.

The application functions similarly to a flashcard spaced repetition system, except the units being reviewed are complete musical pieces rather than cards.

The primary goal is to help musicians:
- Learn new songs
- Maintain existing repertoire
- Prevent repertoire decay
- Optimize limited practice time
- Track long-term progress

The application is intended for personal use and local device storage.

## Platform Requirements

### Target Platform
- Android only
- Modern Android devices
- Phone-sized screens only
- Portrait orientation only

### Technology Stack
- Kotlin
- Jetpack Compose
- MVVM
- Room Database
- DataStore
- Android Notifications
- JSON Export/Import

## Core Design Principles

### Function First
Prioritize functionality and usability over visual polish.

### Local First
- All user data stored locally
- No accounts
- No cloud sync
- No online dependencies

### Replaceable Scheduler
The scheduling engine must be implemented as an isolated module with a well-defined interface.

## Mastery Levels

1. New / unfamiliar
2. Learning sections
3. Can play through slowly with reference
4. Can play through at target tempo with reference
5. Can play from memory
6. Performance-ready / fluent
7. Maintenance only

## Song Data Model

- Title
- Composer/Artist
- Instrument
- Difficulty (1-5)
- Mastery Level
- Needs More Frequent Practice flag
- Active/Retired status
- Practice history
- Session notes

## Scheduling System

### Philosophy
Prioritize:
1. New songs
2. Difficult songs
3. Songs marked Needs More Frequent Practice
4. Songs not practiced recently
5. Maintenance songs

### Baseline Intervals

| Level | Interval |
|---------|---------|
| 1 | Daily |
| 2 | Daily |
| 3 | 1-2 days |
| 4 | 2-4 days |
| 5 | 4-7 days |
| 6 | 7-10 days |
| 7 | 10-14 days |

### Inputs
- Mastery level
- Difficulty
- Days since last practice
- Session rating
- Missed/deferred sessions
- Needs More Frequent Practice flag
- User capacity
- Unscheduled practice logs

### Forecast
- Dynamic 4-week forecast
- Recalculates automatically
- Future schedule is not fixed

## App Tabs

1. Today's Practice
2. Repertoire
3. Scheduling
4. Stats
5. Timer
6. Settings

## Today's Practice

Home screen of the application.

Features:
- Current streak
- Today's sessions
- Optional review sessions
- Completed sessions
- Add practice session
- Log unscheduled practice
- Swipe between days

## Repertoire

### Active Songs
Alphabetical order.

Display:
- Title
- Level
- Difficulty

### Retired Songs
Separate alphabetical section.

## Timer

Features:
- 15-second preparation countdown
- Pause/Resume
- Cancel
- Background support
- Lock-screen support
- Completion notification

Completion requires confirmation.

## Practice Logging

Session completion includes:
- Rating (Hard / Normal / Easy)
- Notes
- Mastery level update
- Needs More Frequent Practice toggle

Default rating:
- Normal / okay

## Statistics

Track:
- Practice time
- Session count
- Current streak
- Longest streak
- Active songs
- Retired songs

Charts:
- Practice time over time
- Sessions over time
- Practice time by song
- Practice time by instrument
- Song mastery over time

## Settings

User-configurable:
- Practice days
- Session length
- Max sessions per day
- Notification time
- Theme
- Vacation mode

Data management:
- Export backup
- Import backup
- Reset schedule
- Delete history
- Delete all data

## Backup System

### Export
Readable JSON.

Example:
glissanki-backup-v1-YYYY-MM-DD.json

### Import
- Replace all existing data
- No merge support
- Version validation required

## Notifications

Daily reminder:
"You have practice scheduled today."

No song names in v1.

## Developer Mode

Includes:
- Recalculate schedule
- Generate sample repertoire
- Simulate missed days
- Simulate vacation mode
- Export debug data
- Scheduler diagnostics
- Database diagnostics
- Debug logging

## Deferred Features

### Scheduling
- Manual schedule editing
- Schedule explanations
- Overdue indicators
- Recently unstable state
- Song pause state
- Performance dates
- Capacity warnings

### Repertoire
- Bulk import
- Search/filtering
- Custom sorting

### Practice
- General song notes
- Partial sessions
- Per-session timer lengths
- Start date for new songs

### Data
- Backup merging
- Encrypted backups
- Cloud sync

### Customization
- Custom mastery levels
- Custom day rollover time
- Daily routine variations

## Success Criteria

A successful v1 allows a musician to:
1. Enter repertoire
2. Receive daily practice assignments
3. Practice using a timer
4. Log session outcomes
5. Track progress over time
6. Maintain repertoire efficiently
7. Export/import data safely
8. Operate entirely offline
