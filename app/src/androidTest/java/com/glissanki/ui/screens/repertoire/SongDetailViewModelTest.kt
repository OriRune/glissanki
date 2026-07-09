package com.glissanki.ui.screens.repertoire

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModelStore
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.glissanki.data.db.GlissankiDatabase
import com.glissanki.data.repository.PracticeLogRepository
import com.glissanki.data.repository.SectionRepository
import com.glissanki.data.repository.SetlistRepository
import com.glissanki.data.repository.SongRepository
import com.glissanki.domain.model.MasteryLevel
import com.glissanki.domain.model.SessionRating
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.time.Instant
import java.time.LocalDate

/**
 * Instrumented tests for [SongDetailViewModel]'s M35d setlist-membership additions
 * ([SongDetailViewModel.setlistsForSong], [SongDetailViewModel.allSetlists],
 * [SongDetailViewModel.toggleSetlistMembership]). Same harness as [SongEditViewModelTest].
 */
@RunWith(AndroidJUnit4::class)
class SongDetailViewModelTest {

    private lateinit var db: GlissankiDatabase
    private lateinit var songRepo: SongRepository
    private lateinit var practiceLogRepo: PracticeLogRepository
    private lateinit var setlistRepo: SetlistRepository
    private lateinit var sectionRepo: SectionRepository
    private var idCounter = 0
    private var vmCounter = 0
    private val fixedNow = Instant.ofEpochMilli(1_000_000L)
    private val mainDispatcher = StandardTestDispatcher()
    private val viewModelStore = ViewModelStore()

    @Before
    fun setUp() {
        Dispatchers.setMain(mainDispatcher)

        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        db = Room.inMemoryDatabaseBuilder(context, GlissankiDatabase::class.java)
            .allowMainThreadQueries()
            .build()

        idCounter = 0
        songRepo = SongRepository(
            songDao = db.songDao(),
            masteryHistoryDao = db.masteryHistoryDao(),
            songTagDao = db.songTagDao(),
            now = { fixedNow },
            newId = { "id-${++idCounter}" },
            database = db,
        )
        practiceLogRepo = PracticeLogRepository(
            practiceLogDao = db.practiceLogDao(),
            songDao = db.songDao(),
            masteryHistoryDao = db.masteryHistoryDao(),
            database = db,
        )
        setlistRepo = SetlistRepository(
            setlistDao = db.setlistDao(),
            now = { fixedNow },
            newId = { "setlist-${++idCounter}" },
            database = db,
        )
        sectionRepo = SectionRepository(
            sectionDao = db.sectionDao(),
            now = { fixedNow },
            newId = { "section-${++idCounter}" },
        )
    }

    @After
    fun tearDown() {
        viewModelStore.clear()
        db.close()
        Dispatchers.resetMain()
    }

    private fun newVm(songId: String): SongDetailViewModel =
        SongDetailViewModel(
            songRepository = songRepo,
            practiceLogRepository = practiceLogRepo,
            setlistRepository = setlistRepo,
            sectionRepository = sectionRepo,
            songId = songId,
            savedStateHandle = SavedStateHandle(),
            recordingManager = com.glissanki.media.RecordingManager(
                ApplicationProvider.getApplicationContext()
            ),
        ).also { viewModelStore.put("vm-${vmCounter++}", it) }

    private suspend fun createSong(title: String = "Test Song") = songRepo.createSong(
        title = title,
        composerArtist = "Composer",
        instrument = "Piano",
        difficulty = 3,
    )

    @Test
    fun setlistsForSong_emptyWhenSongInNoSetlists() = runTest(mainDispatcher) {
        val songId = createSong()
        val vm = newVm(songId)
        assertTrue(vm.setlistsForSong.first { it.isEmpty() }.isEmpty())
    }

    @Test
    fun setlistsForSong_reflectsMembership() = runTest(mainDispatcher) {
        val songId = createSong()
        val setlistId = setlistRepo.createSetlist("Autumn Recital")
        setlistRepo.addSongToSetlist(setlistId, songId)

        val vm = newVm(songId)
        val forSong = vm.setlistsForSong.first { it.isNotEmpty() }

        assertEquals(listOf("Autumn Recital"), forSong.map { it.name })
    }

    @Test
    fun allSetlists_listsEverySetlistRegardlessOfMembership() = runTest(mainDispatcher) {
        val songId = createSong()
        setlistRepo.createSetlist("First")
        setlistRepo.createSetlist("Second")

        val vm = newVm(songId)
        val all = vm.allSetlists.first { it.size == 2 }

        assertEquals(setOf("First", "Second"), all.map { it.name }.toSet())
    }

    @Test
    fun toggleSetlistMembership_addsWhenNotMember() = runTest(mainDispatcher) {
        val songId = createSong()
        val setlistId = setlistRepo.createSetlist("Autumn Recital")

        val vm = newVm(songId)
        vm.allSetlists.first { it.isNotEmpty() }

        vm.toggleSetlistMembership(setlistId, isMember = false)

        val forSong = vm.setlistsForSong.first { it.isNotEmpty() }
        assertEquals(listOf(setlistId), forSong.map { it.id })
    }

    @Test
    fun toggleSetlistMembership_removesWhenMember() = runTest(mainDispatcher) {
        val songId = createSong()
        val setlistId = setlistRepo.createSetlist("Autumn Recital")
        setlistRepo.addSongToSetlist(setlistId, songId)

        val vm = newVm(songId)
        vm.setlistsForSong.first { it.isNotEmpty() }

        vm.toggleSetlistMembership(setlistId, isMember = true)

        val forSong = vm.setlistsForSong.first { it.isEmpty() }
        assertTrue(forSong.isEmpty())
    }

    // ─────────────────────────────────────────────────────────────────────────
    // Tempo history (M38 Step 5)
    // ─────────────────────────────────────────────────────────────────────────

    @Test
    fun tempoSparkline_emptyWhenNoLogsHaveTempo() = runTest(mainDispatcher) {
        val songId = createSong()
        val vm = newVm(songId)
        assertTrue(vm.tempoSparkline.first { true }.isEmpty())
    }

    @Test
    fun tempoSparkline_reflectsPracticeLogsOldestToNewestSkippingNulls() = runTest(mainDispatcher) {
        val songId = createSong()
        practiceLogRepo.createPracticeLog(
            songId = songId,
            startedAt = Instant.ofEpochMilli(1000),
            completedAt = Instant.ofEpochMilli(1000),
            practiceDate = LocalDate.of(2026, 6, 1),
            durationMinutes = 10,
            rating = SessionRating.NORMAL,
            notes = "",
            masteryLevelBefore = MasteryLevel.NEW_UNFAMILIAR,
            masteryLevelAfter = MasteryLevel.NEW_UNFAMILIAR,
            wasScheduled = false,
            scheduledTaskId = null,
            sectionId = null,
            achievedTempoBpm = 80,
        )
        practiceLogRepo.createPracticeLog(
            songId = songId,
            startedAt = Instant.ofEpochMilli(2000),
            completedAt = Instant.ofEpochMilli(2000),
            practiceDate = LocalDate.of(2026, 6, 2),
            durationMinutes = 10,
            rating = SessionRating.NORMAL,
            notes = "",
            masteryLevelBefore = MasteryLevel.NEW_UNFAMILIAR,
            masteryLevelAfter = MasteryLevel.NEW_UNFAMILIAR,
            wasScheduled = false,
            scheduledTaskId = null,
            sectionId = null,
            achievedTempoBpm = null, // no tempo recorded — should be skipped
        )
        practiceLogRepo.createPracticeLog(
            songId = songId,
            startedAt = Instant.ofEpochMilli(3000),
            completedAt = Instant.ofEpochMilli(3000),
            practiceDate = LocalDate.of(2026, 6, 3),
            durationMinutes = 10,
            rating = SessionRating.NORMAL,
            notes = "",
            masteryLevelBefore = MasteryLevel.NEW_UNFAMILIAR,
            masteryLevelAfter = MasteryLevel.NEW_UNFAMILIAR,
            wasScheduled = false,
            scheduledTaskId = null,
            sectionId = null,
            achievedTempoBpm = 100,
        )

        val vm = newVm(songId)
        val points = vm.tempoSparkline.first { it.size == 2 }

        assertEquals(listOf(80, 100), points)
    }

    // ─────────────────────────────────────────────────────────────────────────
    // Sections (M37a)
    // ─────────────────────────────────────────────────────────────────────────

    @Test
    fun confirmSectionDialog_addsNewSectionWithDraftNameAndMastery() = runTest(mainDispatcher) {
        val songId = createSong()
        val vm = newVm(songId)
        vm.startAddSection()
        vm.setSectionNameDraft("Development")
        vm.setSectionMasteryDraft(MasteryLevel.LEARNING_SECTIONS)

        vm.confirmSectionDialog()

        // addSection() inserts at the default mastery, then setSectionMastery() updates it in a
        // second write — wait for the settled mastery value, not just the first non-empty emission.
        val sections = vm.sections.first { it.isNotEmpty() && it[0].masteryLevel == MasteryLevel.LEARNING_SECTIONS }
        assertEquals(1, sections.size)
        assertEquals("Development", sections[0].name)
    }

    @Test
    fun confirmSectionDialog_editsExistingSection() = runTest(mainDispatcher) {
        val songId = createSong()
        val sectionId = sectionRepo.addSection(songId, "Old Name")
        val vm = newVm(songId)
        val existing = vm.sections.first { it.isNotEmpty() }.first()

        vm.startEditSection(existing)
        vm.setSectionNameDraft("New Name")
        vm.confirmSectionDialog()

        val sections = vm.sections.first { it.first().name == "New Name" }
        assertEquals(1, sections.size)
        assertEquals(sectionId, sections[0].id)
    }

    @Test
    fun confirmSectionDialog_addsNewSectionWithDraftTargetTempo() = runTest(mainDispatcher) {
        val songId = createSong()
        val vm = newVm(songId)
        vm.startAddSection()
        vm.setSectionNameDraft("Development")
        vm.setSectionTargetTempoDraft(96)

        vm.confirmSectionDialog()

        val sections = vm.sections.first { it.isNotEmpty() && it[0].targetTempoBpm != null }
        assertEquals(96, sections[0].targetTempoBpm)
    }

    @Test
    fun startEditSection_seedsTargetTempoDraftFromSection() = runTest(mainDispatcher) {
        val songId = createSong()
        val sectionId = sectionRepo.addSection(songId, "Development")
        sectionRepo.setSectionTargetTempo(sectionId, 132)
        val vm = newVm(songId)
        val existing = vm.sections.first { it.isNotEmpty() }.first { it.targetTempoBpm == 132 }

        vm.startEditSection(existing)

        assertEquals(132, vm.sectionTargetTempoDraft.value)
    }

    @Test
    fun confirmSectionDialog_editingExistingSection_updatesTargetTempo() = runTest(mainDispatcher) {
        val songId = createSong()
        val sectionId = sectionRepo.addSection(songId, "Development")
        val vm = newVm(songId)
        val existing = vm.sections.first { it.isNotEmpty() }.first()

        vm.startEditSection(existing)
        vm.setSectionTargetTempoDraft(160)
        vm.confirmSectionDialog()

        val sections = vm.sections.first { it.isNotEmpty() && it[0].targetTempoBpm != null }
        assertEquals(sectionId, sections[0].id)
        assertEquals(160, sections[0].targetTempoBpm)
    }

    @Test
    fun retireSection_thenUndoRetireSection_restoresIt() = runTest(mainDispatcher) {
        val songId = createSong()
        sectionRepo.addSection(songId, "Development")
        val vm = newVm(songId)
        val section = vm.sections.first { it.isNotEmpty() }.first()

        vm.retireSection(section.id)
        vm.sections.first { it.isEmpty() }

        vm.undoRetireSection()

        val restored = vm.sections.first { it.isNotEmpty() }
        assertEquals(section.id, restored[0].id)
    }
}
