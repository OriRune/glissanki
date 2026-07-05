package com.glissanki.domain.backup

import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * JVM tests for [GlissankiBackup] JSON serialization.
 *
 * These verify that the backup data classes round-trip correctly through
 * kotlinx.serialization without any Android context.
 */
class BackupDataTest {

    private val json = Json {
        prettyPrint = true
        ignoreUnknownKeys = true
    }

    @Test
    fun `GlissankiBackup round-trips through JSON`() {
        val backup = GlissankiBackup(
            version = 1,
            exportedAt = "2026-06-22T00:00:00Z",
            settings = BackupSettings(
                practiceDays = listOf("MONDAY", "WEDNESDAY", "FRIDAY"),
                sessionLengthMinutes = 25,
                maxSessionsPerDay = 1,
                notificationsEnabled = false,
                notificationHour = 18,
                notificationMinute = 0,
                themeMode = "SYSTEM",
                paletteId = "glissanki",
                dynamicColor = false,
                vacationModeEnabled = false,
                vacationStartDate = null,
                vacationEndDate = null,
                developerModeEnabled = false,
            ),
            songs = listOf(
                BackupSong(
                    id = "song-1",
                    title = "Clair de Lune",
                    composerArtist = "Debussy",
                    instrument = "Piano",
                    difficulty = 4,
                    masteryLevel = "FROM_MEMORY",
                    needsMoreFrequentPractice = false,
                    status = "ACTIVE",
                    createdAt = "2026-01-01T00:00:00Z",
                    updatedAt = "2026-06-01T00:00:00Z",
                    retiredAt = null,
                ),
            ),
            practiceLogs = listOf(
                BackupPracticeLog(
                    id = "log-1",
                    songId = "song-1",
                    startedAt = "2026-06-15T09:00:00Z",
                    completedAt = "2026-06-15T09:25:00Z",
                    practiceDate = "2026-06-15",
                    durationMinutes = 25,
                    rating = "GOOD",
                    notes = "Felt good today",
                    masteryLevelBefore = "SLOW_WITH_REFERENCE",
                    masteryLevelAfter = "FROM_MEMORY",
                    wasScheduled = true,
                    scheduledTaskId = "task-1",
                    createdAt = "2026-06-15T09:25:00Z",
                    updatedAt = "2026-06-15T09:25:00Z",
                ),
            ),
            masteryHistory = listOf(
                BackupMasteryHistoryEntry(
                    id = "hist-1",
                    songId = "song-1",
                    changedAt = "2026-06-15T09:25:00Z",
                    oldLevel = "SLOW_WITH_REFERENCE",
                    newLevel = "FROM_MEMORY",
                    source = "PRACTICE_COMPLETION",
                    practiceLogId = "log-1",
                ),
            ),
            scheduledTasks = listOf(
                BackupScheduledTask(
                    id = "task-1",
                    scheduledDate = "2026-06-15",
                    status = "COMPLETED",
                    isOptionalReview = false,
                    isGrouped = false,
                    createdAt = "2026-06-15T00:00:00Z",
                    updatedAt = "2026-06-15T09:25:00Z",
                    songs = listOf(
                        BackupScheduledTaskSong(
                            taskId = "task-1",
                            songId = "song-1",
                            allocatedMinutes = 25,
                            displayOrder = 0,
                        ),
                    ),
                ),
            ),
        )

        val serialized = json.encodeToString(backup)
        val deserialized = json.decodeFromString<GlissankiBackup>(serialized)

        assertEquals(backup, deserialized)
    }

    @Test
    fun `backup with nullable fields round-trips correctly`() {
        val backup = GlissankiBackup(
            version = 1,
            exportedAt = "2026-06-22T00:00:00Z",
            settings = BackupSettings(
                practiceDays = listOf("MONDAY"),
                sessionLengthMinutes = 30,
                maxSessionsPerDay = 2,
                notificationsEnabled = true,
                notificationHour = 20,
                notificationMinute = 30,
                themeMode = "DARK",
                paletteId = "glissanki",
                dynamicColor = true,
                vacationModeEnabled = true,
                vacationStartDate = "2026-07-01",
                vacationEndDate = "2026-07-14",
                developerModeEnabled = true,
            ),
            songs = listOf(
                BackupSong(
                    id = "song-ret",
                    title = "Retired Song",
                    composerArtist = "",
                    instrument = "Guitar",
                    difficulty = 2,
                    masteryLevel = "MAINTENANCE_ONLY",
                    needsMoreFrequentPractice = false,
                    status = "RETIRED",
                    createdAt = "2025-01-01T00:00:00Z",
                    updatedAt = "2026-01-01T00:00:00Z",
                    retiredAt = "2026-01-01T00:00:00Z",
                ),
            ),
            practiceLogs = emptyList(),
            masteryHistory = emptyList(),
            scheduledTasks = emptyList(),
        )

        val serialized = json.encodeToString(backup)
        val deserialized = json.decodeFromString<GlissankiBackup>(serialized)

        assertEquals(backup, deserialized)
        assertEquals("2026-07-01", deserialized.settings.vacationStartDate)
        assertEquals("2026-01-01T00:00:00Z", deserialized.songs[0].retiredAt)
    }

    @Test
    fun `ignoreUnknownKeys allows forward-compatible imports`() {
        val jsonWithExtra = """
            {
                "version": 1,
                "exportedAt": "2026-06-22T00:00:00Z",
                "futureField": "ignored",
                "settings": {
                    "practiceDays": ["TUESDAY"],
                    "sessionLengthMinutes": 25,
                    "maxSessionsPerDay": 1,
                    "notificationsEnabled": false,
                    "notificationHour": 18,
                    "notificationMinute": 0,
                    "themeMode": "SYSTEM",
                    "paletteId": "glissanki",
                    "dynamicColor": false,
                    "vacationModeEnabled": false,
                    "vacationStartDate": null,
                    "vacationEndDate": null,
                    "developerModeEnabled": false
                },
                "songs": [],
                "practiceLogs": [],
                "masteryHistory": [],
                "scheduledTasks": []
            }
        """.trimIndent()

        val result = json.decodeFromString<GlissankiBackup>(jsonWithExtra)
        assertEquals(1, result.version)
        assertEquals(listOf("TUESDAY"), result.settings.practiceDays)
    }

    @Test
    fun `v1 backup without arranger field deserializes arranger to empty string`() {
        // Simulates a backup created before the arranger field was added.
        val oldJson = """
            {
                "version": 1,
                "exportedAt": "2026-01-01T00:00:00Z",
                "settings": {
                    "practiceDays": ["MONDAY"],
                    "sessionLengthMinutes": 25,
                    "maxSessionsPerDay": 1,
                    "notificationsEnabled": false,
                    "notificationHour": 18,
                    "notificationMinute": 0,
                    "themeMode": "SYSTEM",
                    "paletteId": "deep_purple",
                    "dynamicColor": false,
                    "vacationModeEnabled": false,
                    "vacationStartDate": null,
                    "vacationEndDate": null,
                    "developerModeEnabled": false
                },
                "songs": [
                    {
                        "id": "song-1",
                        "title": "Clair de Lune",
                        "composerArtist": "Debussy",
                        "instrument": "Piano",
                        "difficulty": 4,
                        "masteryLevel": "FROM_MEMORY",
                        "needsMoreFrequentPractice": false,
                        "status": "ACTIVE",
                        "createdAt": "2026-01-01T00:00:00Z",
                        "updatedAt": "2026-06-01T00:00:00Z",
                        "retiredAt": null
                    }
                ],
                "practiceLogs": [],
                "masteryHistory": [],
                "scheduledTasks": []
            }
        """.trimIndent()

        val result = json.decodeFromString<GlissankiBackup>(oldJson)
        assertEquals("", result.songs[0].arranger)
    }

    @Test
    fun `v1 backup without repertoireSortMode deserializes to ALPHABETICAL default`() {
        val oldJson = """
            {
                "version": 1,
                "exportedAt": "2026-01-01T00:00:00Z",
                "settings": {
                    "practiceDays": ["MONDAY"],
                    "sessionLengthMinutes": 25,
                    "maxSessionsPerDay": 1,
                    "notificationsEnabled": false,
                    "notificationHour": 18,
                    "notificationMinute": 0,
                    "themeMode": "SYSTEM",
                    "paletteId": "deep_purple",
                    "dynamicColor": false,
                    "vacationModeEnabled": false,
                    "vacationStartDate": null,
                    "vacationEndDate": null,
                    "developerModeEnabled": false
                },
                "songs": [],
                "practiceLogs": [],
                "masteryHistory": [],
                "scheduledTasks": []
            }
        """.trimIndent()

        val result = json.decodeFromString<GlissankiBackup>(oldJson)
        assertEquals("ALPHABETICAL", result.settings.repertoireSortMode)
    }

    @Test
    fun `backup practice log with null songId round-trips`() {
        val logTimeOnly = BackupPracticeLog(
            id = "log-time-only",
            songId = null,
            startedAt = "2026-06-15T09:00:00Z",
            completedAt = "2026-06-15T09:30:00Z",
            practiceDate = "2026-06-15",
            durationMinutes = 30,
            rating = "NORMAL",
            notes = "",
            masteryLevelBefore = "NEW_UNFAMILIAR",
            masteryLevelAfter = "NEW_UNFAMILIAR",
            wasScheduled = false,
            scheduledTaskId = null,
            createdAt = "2026-06-15T09:30:00Z",
            updatedAt = "2026-06-15T09:30:00Z",
        )
        val backup = GlissankiBackup(
            version = 1,
            exportedAt = "2026-06-22T00:00:00Z",
            settings = BackupSettings(
                practiceDays = listOf("MONDAY"),
                sessionLengthMinutes = 25,
                maxSessionsPerDay = 1,
                notificationsEnabled = false,
                notificationHour = 18,
                notificationMinute = 0,
                themeMode = "SYSTEM",
                paletteId = "deep_purple",
                vacationModeEnabled = false,
                vacationStartDate = null,
                vacationEndDate = null,
                developerModeEnabled = false,
            ),
            songs = emptyList(),
            practiceLogs = listOf(logTimeOnly),
            masteryHistory = emptyList(),
            scheduledTasks = emptyList(),
        )

        val serialized = json.encodeToString(backup)
        val deserialized = json.decodeFromString<GlissankiBackup>(serialized)

        assertEquals(backup, deserialized)
        assertEquals(null, deserialized.practiceLogs[0].songId)
    }

    @Test
    fun `v2 backup with scheduleDoubleSessions, optionalReviewsEnabled, and userInstruments round-trips`() {
        val song = BackupSong(
            id = "s1",
            title = "Clair de Lune",
            composerArtist = "Debussy",
            instrument = "Piano",
            difficulty = 4,
            masteryLevel = "FROM_MEMORY",
            needsMoreFrequentPractice = false,
            status = "ACTIVE",
            createdAt = "2026-01-01T00:00:00Z",
            updatedAt = "2026-06-01T00:00:00Z",
            retiredAt = null,
            scheduleDoubleSessions = true,
        )
        val settings = BackupSettings(
            practiceDays = listOf("MONDAY"),
            sessionLengthMinutes = 25,
            maxSessionsPerDay = 1,
            notificationsEnabled = false,
            notificationHour = 18,
            notificationMinute = 0,
            themeMode = "SYSTEM",
            paletteId = "glissanki",
            vacationModeEnabled = false,
            vacationStartDate = null,
            vacationEndDate = null,
            developerModeEnabled = false,
            optionalReviewsEnabled = false,
            userInstruments = listOf("Violin", "Baroque Guitar"),
        )
        val backup = GlissankiBackup(
            version = GlissankiBackup.CURRENT_VERSION,
            exportedAt = "2026-07-02T00:00:00Z",
            settings = settings,
            songs = listOf(song),
            practiceLogs = emptyList(),
            masteryHistory = emptyList(),
            scheduledTasks = emptyList(),
        )

        val serialized = json.encodeToString(backup)
        val deserialized = json.decodeFromString<GlissankiBackup>(serialized)

        assertEquals(backup, deserialized)
        assertEquals(true, deserialized.songs[0].scheduleDoubleSessions)
        assertEquals(false, deserialized.settings.optionalReviewsEnabled)
        assertEquals(listOf("Violin", "Baroque Guitar"), deserialized.settings.userInstruments)
    }

    @Test
    fun `v1-shaped backup missing scheduleDoubleSessions, optionalReviewsEnabled, and userInstruments deserializes to defaults`() {
        val v1Json = """
            {
                "version": 1,
                "exportedAt": "2026-01-01T00:00:00Z",
                "settings": {
                    "practiceDays": ["MONDAY"],
                    "sessionLengthMinutes": 25,
                    "maxSessionsPerDay": 1,
                    "notificationsEnabled": false,
                    "notificationHour": 18,
                    "notificationMinute": 0,
                    "themeMode": "SYSTEM",
                    "paletteId": "glissanki",
                    "vacationModeEnabled": false,
                    "vacationStartDate": null,
                    "vacationEndDate": null,
                    "developerModeEnabled": false
                },
                "songs": [
                    {
                        "id": "song-1",
                        "title": "Clair de Lune",
                        "composerArtist": "Debussy",
                        "instrument": "Piano",
                        "difficulty": 4,
                        "masteryLevel": "FROM_MEMORY",
                        "needsMoreFrequentPractice": false,
                        "status": "ACTIVE",
                        "createdAt": "2026-01-01T00:00:00Z",
                        "updatedAt": "2026-06-01T00:00:00Z",
                        "retiredAt": null
                    }
                ],
                "practiceLogs": [],
                "masteryHistory": [],
                "scheduledTasks": []
            }
        """.trimIndent()

        val result = json.decodeFromString<GlissankiBackup>(v1Json)

        assertEquals(false, result.songs[0].scheduleDoubleSessions)
        assertEquals(true, result.settings.optionalReviewsEnabled)
        assertEquals(emptyList<String>(), result.settings.userInstruments)
    }

    @Test
    fun `backup with arranger and repertoireSortMode round-trips`() {
        val song = BackupSong(
            id = "s1",
            title = "Clair de Lune",
            composerArtist = "Debussy",
            arranger = "John Williams",
            instrument = "Piano",
            difficulty = 4,
            masteryLevel = "FROM_MEMORY",
            needsMoreFrequentPractice = false,
            status = "ACTIVE",
            createdAt = "2026-01-01T00:00:00Z",
            updatedAt = "2026-06-01T00:00:00Z",
            retiredAt = null,
        )
        val settings = BackupSettings(
            practiceDays = listOf("MONDAY"),
            sessionLengthMinutes = 25,
            maxSessionsPerDay = 1,
            notificationsEnabled = false,
            notificationHour = 18,
            notificationMinute = 0,
            themeMode = "SYSTEM",
            paletteId = "deep_purple",
            dynamicColor = false,
            vacationModeEnabled = false,
            vacationStartDate = null,
            vacationEndDate = null,
            developerModeEnabled = false,
            repertoireSortMode = "BY_MASTERY",
        )
        val backup = GlissankiBackup(
            version = 1,
            exportedAt = "2026-06-23T00:00:00Z",
            settings = settings,
            songs = listOf(song),
            practiceLogs = emptyList(),
            masteryHistory = emptyList(),
            scheduledTasks = emptyList(),
        )
        val serialized = json.encodeToString(backup)
        val deserialized = json.decodeFromString<GlissankiBackup>(serialized)
        assertEquals("John Williams", deserialized.songs[0].arranger)
        assertEquals("BY_MASTERY", deserialized.settings.repertoireSortMode)
    }

    // ─────────────────────────────────────────────────────────────────────────
    // v3 — SongSchedulingState + schedulerEngine (M33)
    // ─────────────────────────────────────────────────────────────────────────

    @Test
    fun `CURRENT_VERSION is 12`() {
        assertEquals(12, GlissankiBackup.CURRENT_VERSION)
    }

    @Test
    fun `v3 backup with schedulingStates and schedulerEngine round-trips`() {
        val settings = BackupSettings(
            practiceDays = listOf("MONDAY"),
            sessionLengthMinutes = 25,
            maxSessionsPerDay = 1,
            notificationsEnabled = false,
            notificationHour = 18,
            notificationMinute = 0,
            themeMode = "SYSTEM",
            paletteId = "glissanki",
            vacationModeEnabled = false,
            vacationStartDate = null,
            vacationEndDate = null,
            developerModeEnabled = false,
            schedulerEngine = "BASIC",
        )
        val state = BackupSongSchedulingState(
            songId = "s1",
            stabilityDays = 8.4,
            hardRatingStreak = 0,
            easyRatingStreak = 3,
            lastUpdatedDate = "2026-06-20",
        )
        val backup = GlissankiBackup(
            version = GlissankiBackup.CURRENT_VERSION,
            exportedAt = "2026-07-02T00:00:00Z",
            settings = settings,
            songs = emptyList(),
            practiceLogs = emptyList(),
            masteryHistory = emptyList(),
            scheduledTasks = emptyList(),
            schedulingStates = listOf(state),
        )

        val serialized = json.encodeToString(backup)
        val deserialized = json.decodeFromString<GlissankiBackup>(serialized)

        assertEquals(backup, deserialized)
        assertEquals("BASIC", deserialized.settings.schedulerEngine)
        assertEquals(8.4, deserialized.schedulingStates[0].stabilityDays, 0.0001)
        assertEquals(3, deserialized.schedulingStates[0].easyRatingStreak)
    }

    @Test
    fun `v2-shaped backup missing schedulingStates and schedulerEngine deserializes to defaults`() {
        val v2Json = """
            {
                "version": 2,
                "exportedAt": "2026-01-01T00:00:00Z",
                "settings": {
                    "practiceDays": ["MONDAY"],
                    "sessionLengthMinutes": 25,
                    "maxSessionsPerDay": 1,
                    "notificationsEnabled": false,
                    "notificationHour": 18,
                    "notificationMinute": 0,
                    "themeMode": "SYSTEM",
                    "paletteId": "glissanki",
                    "vacationModeEnabled": false,
                    "vacationStartDate": null,
                    "vacationEndDate": null,
                    "developerModeEnabled": false
                },
                "songs": [],
                "practiceLogs": [],
                "masteryHistory": [],
                "scheduledTasks": []
            }
        """.trimIndent()

        val result = json.decodeFromString<GlissankiBackup>(v2Json)

        assertEquals(emptyList<BackupSongSchedulingState>(), result.schedulingStates)
        assertEquals("ADAPTIVE", result.settings.schedulerEngine)
    }

    // ─────────────────────────────────────────────────────────────────────────
    // v4 — estimatedDurationMinutes + dailyTimeBudgetMinutes (M34)
    // ─────────────────────────────────────────────────────────────────────────

    @Test
    fun `v4 backup with estimatedDurationMinutes and dailyTimeBudgetMinutes round-trips`() {
        val song = BackupSong(
            id = "s1",
            title = "Clair de Lune",
            composerArtist = "Debussy",
            instrument = "Piano",
            difficulty = 4,
            masteryLevel = "FROM_MEMORY",
            needsMoreFrequentPractice = false,
            status = "ACTIVE",
            createdAt = "2026-01-01T00:00:00Z",
            updatedAt = "2026-06-01T00:00:00Z",
            retiredAt = null,
            estimatedDurationMinutes = 40,
        )
        val settings = BackupSettings(
            practiceDays = listOf("MONDAY"),
            sessionLengthMinutes = 25,
            maxSessionsPerDay = 1,
            notificationsEnabled = false,
            notificationHour = 18,
            notificationMinute = 0,
            themeMode = "SYSTEM",
            paletteId = "glissanki",
            vacationModeEnabled = false,
            vacationStartDate = null,
            vacationEndDate = null,
            developerModeEnabled = false,
            dailyTimeBudgetMinutes = 60,
        )
        val backup = GlissankiBackup(
            version = GlissankiBackup.CURRENT_VERSION,
            exportedAt = "2026-07-03T00:00:00Z",
            settings = settings,
            songs = listOf(song),
            practiceLogs = emptyList(),
            masteryHistory = emptyList(),
            scheduledTasks = emptyList(),
        )

        val serialized = json.encodeToString(backup)
        val deserialized = json.decodeFromString<GlissankiBackup>(serialized)

        assertEquals(backup, deserialized)
        assertEquals(40, deserialized.songs[0].estimatedDurationMinutes)
        assertEquals(60, deserialized.settings.dailyTimeBudgetMinutes)
    }

    @Test
    fun `v3-shaped backup missing estimatedDurationMinutes and dailyTimeBudgetMinutes deserializes to defaults`() {
        val v3Json = """
            {
                "version": 3,
                "exportedAt": "2026-01-01T00:00:00Z",
                "settings": {
                    "practiceDays": ["MONDAY"],
                    "sessionLengthMinutes": 25,
                    "maxSessionsPerDay": 1,
                    "notificationsEnabled": false,
                    "notificationHour": 18,
                    "notificationMinute": 0,
                    "themeMode": "SYSTEM",
                    "paletteId": "glissanki",
                    "vacationModeEnabled": false,
                    "vacationStartDate": null,
                    "vacationEndDate": null,
                    "developerModeEnabled": false
                },
                "songs": [
                    {
                        "id": "song-1",
                        "title": "Clair de Lune",
                        "composerArtist": "Debussy",
                        "instrument": "Piano",
                        "difficulty": 4,
                        "masteryLevel": "FROM_MEMORY",
                        "needsMoreFrequentPractice": false,
                        "status": "ACTIVE",
                        "createdAt": "2026-01-01T00:00:00Z",
                        "updatedAt": "2026-06-01T00:00:00Z",
                        "retiredAt": null
                    }
                ],
                "practiceLogs": [],
                "masteryHistory": [],
                "scheduledTasks": []
            }
        """.trimIndent()

        val result = json.decodeFromString<GlissankiBackup>(v3Json)

        assertEquals(null, result.songs[0].estimatedDurationMinutes)
        assertEquals(25, result.settings.dailyTimeBudgetMinutes)
    }

    // ─────────────────────────────────────────────────────────────────────────
    // v5 — notes + referenceLinks (M35b)
    // ─────────────────────────────────────────────────────────────────────────

    @Test
    fun `v5 backup with notes and referenceLinks round-trips`() {
        val song = BackupSong(
            id = "s1",
            title = "Clair de Lune",
            composerArtist = "Debussy",
            instrument = "Piano",
            difficulty = 4,
            masteryLevel = "FROM_MEMORY",
            needsMoreFrequentPractice = false,
            status = "ACTIVE",
            createdAt = "2026-01-01T00:00:00Z",
            updatedAt = "2026-06-01T00:00:00Z",
            retiredAt = null,
            notes = "Watch the pedaling in the arpeggios",
            referenceLinks = listOf(
                BackupReferenceLink(label = "Performance", url = "https://example.com/video"),
                BackupReferenceLink(url = "https://example.com/score"),
            ),
        )
        val backup = GlissankiBackup(
            version = GlissankiBackup.CURRENT_VERSION,
            exportedAt = "2026-07-03T00:00:00Z",
            settings = defaultSettings(),
            songs = listOf(song),
            practiceLogs = emptyList(),
            masteryHistory = emptyList(),
            scheduledTasks = emptyList(),
        )

        val serialized = json.encodeToString(backup)
        val deserialized = json.decodeFromString<GlissankiBackup>(serialized)

        assertEquals(backup, deserialized)
        assertEquals("Watch the pedaling in the arpeggios", deserialized.songs[0].notes)
        assertEquals(2, deserialized.songs[0].referenceLinks.size)
        assertEquals("Performance", deserialized.songs[0].referenceLinks[0].label)
        assertEquals("https://example.com/score", deserialized.songs[0].referenceLinks[1].url)
    }

    @Test
    fun `v4-shaped backup missing notes and referenceLinks deserializes to defaults`() {
        val v4Json = """
            {
                "version": 4,
                "exportedAt": "2026-01-01T00:00:00Z",
                "settings": {
                    "practiceDays": ["MONDAY"],
                    "sessionLengthMinutes": 25,
                    "maxSessionsPerDay": 1,
                    "notificationsEnabled": false,
                    "notificationHour": 18,
                    "notificationMinute": 0,
                    "themeMode": "SYSTEM",
                    "paletteId": "glissanki",
                    "vacationModeEnabled": false,
                    "vacationStartDate": null,
                    "vacationEndDate": null,
                    "developerModeEnabled": false
                },
                "songs": [
                    {
                        "id": "song-1",
                        "title": "Clair de Lune",
                        "composerArtist": "Debussy",
                        "instrument": "Piano",
                        "difficulty": 4,
                        "masteryLevel": "FROM_MEMORY",
                        "needsMoreFrequentPractice": false,
                        "status": "ACTIVE",
                        "createdAt": "2026-01-01T00:00:00Z",
                        "updatedAt": "2026-06-01T00:00:00Z",
                        "retiredAt": null
                    }
                ],
                "practiceLogs": [],
                "masteryHistory": [],
                "scheduledTasks": []
            }
        """.trimIndent()

        val result = json.decodeFromString<GlissankiBackup>(v4Json)

        assertEquals("", result.songs[0].notes)
        assertEquals(emptyList<BackupReferenceLink>(), result.songs[0].referenceLinks)
    }

    // ─────────────────────────────────────────────────────────────────────────
    // v6 — tags (M35c)
    // ─────────────────────────────────────────────────────────────────────────

    @Test
    fun `v6 backup with tags round-trips`() {
        val song = BackupSong(
            id = "s1",
            title = "Clair de Lune",
            composerArtist = "Debussy",
            instrument = "Piano",
            difficulty = 4,
            masteryLevel = "FROM_MEMORY",
            needsMoreFrequentPractice = false,
            status = "ACTIVE",
            createdAt = "2026-01-01T00:00:00Z",
            updatedAt = "2026-06-01T00:00:00Z",
            retiredAt = null,
            tags = listOf("recital", "sight-reading"),
        )
        val backup = GlissankiBackup(
            version = GlissankiBackup.CURRENT_VERSION,
            exportedAt = "2026-07-03T00:00:00Z",
            settings = defaultSettings(),
            songs = listOf(song),
            practiceLogs = emptyList(),
            masteryHistory = emptyList(),
            scheduledTasks = emptyList(),
        )

        val serialized = json.encodeToString(backup)
        val deserialized = json.decodeFromString<GlissankiBackup>(serialized)

        assertEquals(backup, deserialized)
        assertEquals(listOf("recital", "sight-reading"), deserialized.songs[0].tags)
    }

    @Test
    fun `v5-shaped backup missing tags deserializes to an empty list`() {
        val v5Json = """
            {
                "version": 5,
                "exportedAt": "2026-01-01T00:00:00Z",
                "settings": {
                    "practiceDays": ["MONDAY"],
                    "sessionLengthMinutes": 25,
                    "maxSessionsPerDay": 1,
                    "notificationsEnabled": false,
                    "notificationHour": 18,
                    "notificationMinute": 0,
                    "themeMode": "SYSTEM",
                    "paletteId": "glissanki",
                    "vacationModeEnabled": false,
                    "vacationStartDate": null,
                    "vacationEndDate": null,
                    "developerModeEnabled": false
                },
                "songs": [
                    {
                        "id": "song-1",
                        "title": "Clair de Lune",
                        "composerArtist": "Debussy",
                        "instrument": "Piano",
                        "difficulty": 4,
                        "masteryLevel": "FROM_MEMORY",
                        "needsMoreFrequentPractice": false,
                        "status": "ACTIVE",
                        "createdAt": "2026-01-01T00:00:00Z",
                        "updatedAt": "2026-06-01T00:00:00Z",
                        "retiredAt": null
                    }
                ],
                "practiceLogs": [],
                "masteryHistory": [],
                "scheduledTasks": []
            }
        """.trimIndent()

        val result = json.decodeFromString<GlissankiBackup>(v5Json)

        assertEquals(emptyList<String>(), result.songs[0].tags)
    }

    // ─────────────────────────────────────────────────────────────────────────
    // v7 — setlists (M35d)
    // ─────────────────────────────────────────────────────────────────────────

    @Test
    fun `v7 backup with setlists round-trips`() {
        val setlist = BackupSetlist(
            id = "sl1",
            name = "Autumn Recital",
            createdAt = "2026-01-01T00:00:00Z",
            updatedAt = "2026-06-01T00:00:00Z",
            songs = listOf(
                BackupSetlistSong(setlistId = "sl1", songId = "s1", displayOrder = 0),
                BackupSetlistSong(setlistId = "sl1", songId = "s2", displayOrder = 1),
            ),
        )
        val backup = GlissankiBackup(
            version = GlissankiBackup.CURRENT_VERSION,
            exportedAt = "2026-07-03T00:00:00Z",
            settings = defaultSettings(),
            songs = emptyList(),
            practiceLogs = emptyList(),
            masteryHistory = emptyList(),
            scheduledTasks = emptyList(),
            setlists = listOf(setlist),
        )

        val serialized = json.encodeToString(backup)
        val deserialized = json.decodeFromString<GlissankiBackup>(serialized)

        assertEquals(backup, deserialized)
        assertEquals("Autumn Recital", deserialized.setlists[0].name)
        assertEquals(2, deserialized.setlists[0].songs.size)
        assertEquals("s2", deserialized.setlists[0].songs[1].songId)
    }

    @Test
    fun `v6-shaped backup missing setlists deserializes to an empty list`() {
        val v6Json = """
            {
                "version": 6,
                "exportedAt": "2026-01-01T00:00:00Z",
                "settings": {
                    "practiceDays": ["MONDAY"],
                    "sessionLengthMinutes": 25,
                    "maxSessionsPerDay": 1,
                    "notificationsEnabled": false,
                    "notificationHour": 18,
                    "notificationMinute": 0,
                    "themeMode": "SYSTEM",
                    "paletteId": "glissanki",
                    "vacationModeEnabled": false,
                    "vacationStartDate": null,
                    "vacationEndDate": null,
                    "developerModeEnabled": false
                },
                "songs": [],
                "practiceLogs": [],
                "masteryHistory": [],
                "scheduledTasks": []
            }
        """.trimIndent()

        val result = json.decodeFromString<GlissankiBackup>(v6Json)

        assertEquals(emptyList<BackupSetlist>(), result.setlists)
    }

    // ─────────────────────────────────────────────────────────────────────────
    // v8 — setlist performanceDate (M36a)
    // ─────────────────────────────────────────────────────────────────────────

    @Test
    fun `v8 backup with a dated setlist round-trips`() {
        val setlist = BackupSetlist(
            id = "sl1",
            name = "Autumn Recital",
            createdAt = "2026-01-01T00:00:00Z",
            updatedAt = "2026-06-01T00:00:00Z",
            songs = listOf(BackupSetlistSong(setlistId = "sl1", songId = "s1", displayOrder = 0)),
            performanceDate = "2026-08-15",
        )
        val backup = GlissankiBackup(
            version = GlissankiBackup.CURRENT_VERSION,
            exportedAt = "2026-07-03T00:00:00Z",
            settings = defaultSettings(),
            songs = emptyList(),
            practiceLogs = emptyList(),
            masteryHistory = emptyList(),
            scheduledTasks = emptyList(),
            setlists = listOf(setlist),
        )

        val serialized = json.encodeToString(backup)
        val deserialized = json.decodeFromString<GlissankiBackup>(serialized)

        assertEquals(backup, deserialized)
        assertEquals("2026-08-15", deserialized.setlists[0].performanceDate)
    }

    @Test
    fun `v7-shaped backup missing performanceDate deserializes to null`() {
        val v7Json = """
            {
                "version": 7,
                "exportedAt": "2026-01-01T00:00:00Z",
                "settings": {
                    "practiceDays": ["MONDAY"],
                    "sessionLengthMinutes": 25,
                    "maxSessionsPerDay": 1,
                    "notificationsEnabled": false,
                    "notificationHour": 18,
                    "notificationMinute": 0,
                    "themeMode": "SYSTEM",
                    "paletteId": "glissanki",
                    "vacationModeEnabled": false,
                    "vacationStartDate": null,
                    "vacationEndDate": null,
                    "developerModeEnabled": false
                },
                "songs": [],
                "practiceLogs": [],
                "masteryHistory": [],
                "scheduledTasks": [],
                "setlists": [
                    {
                        "id": "sl1",
                        "name": "Autumn Recital",
                        "createdAt": "2026-01-01T00:00:00Z",
                        "updatedAt": "2026-06-01T00:00:00Z",
                        "songs": []
                    }
                ]
            }
        """.trimIndent()

        val result = json.decodeFromString<GlissankiBackup>(v7Json)

        assertEquals(null, result.setlists[0].performanceDate)
    }

    // ─────────────────────────────────────────────────────────────────────────
    // v9 — sections (M37a)
    // ─────────────────────────────────────────────────────────────────────────

    @Test
    fun `v9 backup with sections round-trips`() {
        val section = BackupSection(
            id = "sec1",
            songId = "s1",
            name = "Development",
            masteryLevel = "LEARNING_SECTIONS",
            displayOrder = 0,
            retiredAt = null,
            createdAt = "2026-01-01T00:00:00Z",
            updatedAt = "2026-06-01T00:00:00Z",
        )
        val log = BackupPracticeLog(
            id = "log1",
            songId = "s1",
            startedAt = "2026-07-01T00:00:00Z",
            completedAt = "2026-07-01T00:10:00Z",
            practiceDate = "2026-07-01",
            durationMinutes = 10,
            rating = "NORMAL",
            notes = "",
            masteryLevelBefore = "NEW_UNFAMILIAR",
            masteryLevelAfter = "NEW_UNFAMILIAR",
            wasScheduled = false,
            scheduledTaskId = null,
            createdAt = "2026-07-01T00:10:00Z",
            updatedAt = "2026-07-01T00:10:00Z",
            sectionId = "sec1",
        )
        val backup = GlissankiBackup(
            version = GlissankiBackup.CURRENT_VERSION,
            exportedAt = "2026-07-04T00:00:00Z",
            settings = defaultSettings(),
            songs = emptyList(),
            practiceLogs = listOf(log),
            masteryHistory = emptyList(),
            scheduledTasks = emptyList(),
            sections = listOf(section),
        )

        val serialized = json.encodeToString(backup)
        val deserialized = json.decodeFromString<GlissankiBackup>(serialized)

        assertEquals(backup, deserialized)
        assertEquals("Development", deserialized.sections[0].name)
        assertEquals("sec1", deserialized.practiceLogs[0].sectionId)
    }

    @Test
    fun `v8-shaped backup missing sections and sectionId deserializes to defaults`() {
        val v8Json = """
            {
                "version": 8,
                "exportedAt": "2026-01-01T00:00:00Z",
                "settings": {
                    "practiceDays": ["MONDAY"],
                    "sessionLengthMinutes": 25,
                    "maxSessionsPerDay": 1,
                    "notificationsEnabled": false,
                    "notificationHour": 18,
                    "notificationMinute": 0,
                    "themeMode": "SYSTEM",
                    "paletteId": "glissanki",
                    "vacationModeEnabled": false,
                    "vacationStartDate": null,
                    "vacationEndDate": null,
                    "developerModeEnabled": false
                },
                "songs": [],
                "practiceLogs": [
                    {
                        "id": "log1",
                        "songId": "s1",
                        "startedAt": "2026-07-01T00:00:00Z",
                        "completedAt": "2026-07-01T00:10:00Z",
                        "practiceDate": "2026-07-01",
                        "durationMinutes": 10,
                        "rating": "NORMAL",
                        "notes": "",
                        "masteryLevelBefore": "NEW_UNFAMILIAR",
                        "masteryLevelAfter": "NEW_UNFAMILIAR",
                        "wasScheduled": false,
                        "scheduledTaskId": null,
                        "createdAt": "2026-07-01T00:10:00Z",
                        "updatedAt": "2026-07-01T00:10:00Z"
                    }
                ],
                "masteryHistory": [],
                "scheduledTasks": []
            }
        """.trimIndent()

        val result = json.decodeFromString<GlissankiBackup>(v8Json)

        assertEquals(emptyList<BackupSection>(), result.sections)
        assertEquals(null, result.practiceLogs[0].sectionId)
    }

    // ─────────────────────────────────────────────────────────────────────────
    // v10 — scheduledTasks[].songs[].sectionId (M37b)
    // ─────────────────────────────────────────────────────────────────────────

    @Test
    fun `v10 backup with a section-targeted scheduled task song round-trips`() {
        val taskSong = BackupScheduledTaskSong(
            taskId = "task1",
            songId = "s1",
            allocatedMinutes = 12,
            displayOrder = 0,
            sectionId = "sec1",
        )
        val task = BackupScheduledTask(
            id = "task1",
            scheduledDate = "2026-07-04",
            status = "SCHEDULED",
            isOptionalReview = false,
            isGrouped = false,
            createdAt = "2026-07-04T00:00:00Z",
            updatedAt = "2026-07-04T00:00:00Z",
            songs = listOf(taskSong),
        )
        val backup = GlissankiBackup(
            version = GlissankiBackup.CURRENT_VERSION,
            exportedAt = "2026-07-04T00:00:00Z",
            settings = defaultSettings(),
            songs = emptyList(),
            practiceLogs = emptyList(),
            masteryHistory = emptyList(),
            scheduledTasks = listOf(task),
        )

        val serialized = json.encodeToString(backup)
        val deserialized = json.decodeFromString<GlissankiBackup>(serialized)

        assertEquals(backup, deserialized)
        assertEquals("sec1", deserialized.scheduledTasks[0].songs[0].sectionId)
    }

    @Test
    fun `v9-shaped backup missing scheduledTaskSong sectionId deserializes to null`() {
        val v9Json = """
            {
                "version": 9,
                "exportedAt": "2026-01-01T00:00:00Z",
                "settings": {
                    "practiceDays": ["MONDAY"],
                    "sessionLengthMinutes": 25,
                    "maxSessionsPerDay": 1,
                    "notificationsEnabled": false,
                    "notificationHour": 18,
                    "notificationMinute": 0,
                    "themeMode": "SYSTEM",
                    "paletteId": "glissanki",
                    "vacationModeEnabled": false,
                    "vacationStartDate": null,
                    "vacationEndDate": null,
                    "developerModeEnabled": false
                },
                "songs": [],
                "practiceLogs": [],
                "masteryHistory": [],
                "scheduledTasks": [
                    {
                        "id": "task1",
                        "scheduledDate": "2026-07-04",
                        "status": "SCHEDULED",
                        "isOptionalReview": false,
                        "isGrouped": false,
                        "createdAt": "2026-07-04T00:00:00Z",
                        "updatedAt": "2026-07-04T00:00:00Z",
                        "songs": [
                            {
                                "taskId": "task1",
                                "songId": "s1",
                                "allocatedMinutes": 25,
                                "displayOrder": 0
                            }
                        ]
                    }
                ]
            }
        """.trimIndent()

        val result = json.decodeFromString<GlissankiBackup>(v9Json)

        assertEquals(null, result.scheduledTasks[0].songs[0].sectionId)
    }

    // ─────────────────────────────────────────────────────────────────────────
    // v11 — tempo tracking (M38)
    // ─────────────────────────────────────────────────────────────────────────

    @Test
    fun `v11 backup with tempo fields round-trips`() {
        val song = BackupSong(
            id = "s1",
            title = "Clair de Lune",
            composerArtist = "Debussy",
            instrument = "Piano",
            difficulty = 4,
            masteryLevel = "FROM_MEMORY",
            needsMoreFrequentPractice = false,
            status = "ACTIVE",
            createdAt = "2026-01-01T00:00:00Z",
            updatedAt = "2026-06-01T00:00:00Z",
            retiredAt = null,
            targetTempoBpm = 120,
        )
        val section = BackupSection(
            id = "sec1",
            songId = "s1",
            name = "Development",
            masteryLevel = "LEARNING_SECTIONS",
            displayOrder = 0,
            retiredAt = null,
            createdAt = "2026-01-01T00:00:00Z",
            updatedAt = "2026-06-01T00:00:00Z",
            targetTempoBpm = 88,
        )
        val log = BackupPracticeLog(
            id = "log1",
            songId = "s1",
            startedAt = "2026-07-04T00:00:00Z",
            completedAt = "2026-07-04T00:10:00Z",
            practiceDate = "2026-07-04",
            durationMinutes = 10,
            rating = "NORMAL",
            notes = "",
            masteryLevelBefore = "NEW_UNFAMILIAR",
            masteryLevelAfter = "NEW_UNFAMILIAR",
            wasScheduled = false,
            scheduledTaskId = null,
            createdAt = "2026-07-04T00:10:00Z",
            updatedAt = "2026-07-04T00:10:00Z",
            achievedTempoBpm = 96,
        )
        val backup = GlissankiBackup(
            version = GlissankiBackup.CURRENT_VERSION,
            exportedAt = "2026-07-04T00:00:00Z",
            settings = defaultSettings(),
            songs = listOf(song),
            practiceLogs = listOf(log),
            masteryHistory = emptyList(),
            scheduledTasks = emptyList(),
            sections = listOf(section),
        )

        val serialized = json.encodeToString(backup)
        val deserialized = json.decodeFromString<GlissankiBackup>(serialized)

        assertEquals(backup, deserialized)
        assertEquals(120, deserialized.songs[0].targetTempoBpm)
        assertEquals(88, deserialized.sections[0].targetTempoBpm)
        assertEquals(96, deserialized.practiceLogs[0].achievedTempoBpm)
    }

    @Test
    fun `v10-shaped backup missing tempo fields deserializes to null`() {
        val v10Json = """
            {
                "version": 10,
                "exportedAt": "2026-01-01T00:00:00Z",
                "settings": {
                    "practiceDays": ["MONDAY"],
                    "sessionLengthMinutes": 25,
                    "maxSessionsPerDay": 1,
                    "notificationsEnabled": false,
                    "notificationHour": 18,
                    "notificationMinute": 0,
                    "themeMode": "SYSTEM",
                    "paletteId": "glissanki",
                    "vacationModeEnabled": false,
                    "vacationStartDate": null,
                    "vacationEndDate": null,
                    "developerModeEnabled": false
                },
                "songs": [
                    {
                        "id": "song-1",
                        "title": "Clair de Lune",
                        "composerArtist": "Debussy",
                        "instrument": "Piano",
                        "difficulty": 4,
                        "masteryLevel": "FROM_MEMORY",
                        "needsMoreFrequentPractice": false,
                        "status": "ACTIVE",
                        "createdAt": "2026-01-01T00:00:00Z",
                        "updatedAt": "2026-06-01T00:00:00Z",
                        "retiredAt": null
                    }
                ],
                "practiceLogs": [
                    {
                        "id": "log1",
                        "songId": "song-1",
                        "startedAt": "2026-07-01T00:00:00Z",
                        "completedAt": "2026-07-01T00:10:00Z",
                        "practiceDate": "2026-07-01",
                        "durationMinutes": 10,
                        "rating": "NORMAL",
                        "notes": "",
                        "masteryLevelBefore": "NEW_UNFAMILIAR",
                        "masteryLevelAfter": "NEW_UNFAMILIAR",
                        "wasScheduled": false,
                        "scheduledTaskId": null,
                        "createdAt": "2026-07-01T00:10:00Z",
                        "updatedAt": "2026-07-01T00:10:00Z"
                    }
                ],
                "masteryHistory": [],
                "scheduledTasks": [],
                "sections": [
                    {
                        "id": "sec1",
                        "songId": "song-1",
                        "name": "Development",
                        "masteryLevel": "LEARNING_SECTIONS",
                        "displayOrder": 0,
                        "retiredAt": null,
                        "createdAt": "2026-01-01T00:00:00Z",
                        "updatedAt": "2026-06-01T00:00:00Z"
                    }
                ]
            }
        """.trimIndent()

        val result = json.decodeFromString<GlissankiBackup>(v10Json)

        assertEquals(null, result.songs[0].targetTempoBpm)
        assertEquals(null, result.sections[0].targetTempoBpm)
        assertEquals(null, result.practiceLogs[0].achievedTempoBpm)
    }

    private fun defaultSettings() = BackupSettings(
        practiceDays = listOf("MONDAY"),
        sessionLengthMinutes = 25,
        maxSessionsPerDay = 1,
        notificationsEnabled = false,
        notificationHour = 18,
        notificationMinute = 0,
        themeMode = "SYSTEM",
        paletteId = "glissanki",
        vacationModeEnabled = false,
        vacationStartDate = null,
        vacationEndDate = null,
        developerModeEnabled = false,
    )
}
