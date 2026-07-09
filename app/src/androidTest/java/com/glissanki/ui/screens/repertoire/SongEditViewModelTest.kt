package com.glissanki.ui.screens.repertoire

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModelStore
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.glissanki.data.db.GlissankiDatabase
import com.glissanki.data.repository.SongRepository
import com.glissanki.data.settings.SettingsRepository
import com.glissanki.domain.model.MasteryLevel
import com.glissanki.domain.model.ReferenceLink
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.time.Instant

/**
 * Instrumented tests for [SongEditViewModel] (M27 — State Preservation Sweep).
 *
 * Uses an in-memory Room database + a real temp-file `DataStore`-backed [SettingsRepository]
 * (same harness as [com.glissanki.data.repository.DeveloperRepositoryTest]). [SongEditViewModel]
 * uses `viewModelScope`, so [Dispatchers.setMain] swaps in a [StandardTestDispatcher].
 *
 * Anything whose completion depends on a real (non-virtual) Room round-trip — the edit-mode
 * seed-from-Room coroutine, [SongEditViewModel.save] — is awaited via a genuine suspend
 * ([kotlinx.coroutines.flow.first] on a Flow, or [CompletableDeferred.await]), never via
 * `advanceUntilIdle()`. `advanceUntilIdle()` only drains whatever is already queued on the test
 * dispatcher at the moment it's called; Room's actual query/write work happens on its own real
 * background executor, so a resumption dispatched back from it may not have arrived yet — a
 * genuine suspend correctly lets the underlying test event loop keep waiting until it does.
 *
 * Process-death survival is proven by constructing a **second, independent** VM instance from
 * the **same** [SavedStateHandle] the first instance wrote to — exactly what happens when Android
 * recreates a killed process from the retained saved-instance-state Bundle.
 *
 * Every VM built via [newVm] is registered in [viewModelStore] and cleared in [tearDown] —
 * `SongEditViewModel` is a real `ViewModel` whose `viewModelScope`-backed `WhileSubscribed(5_000)`
 * flows (`distinctComposers` etc.) keep collecting from Room in the background until cleared;
 * without this, a lingering collector from one test can crash by querying [db] after a later
 * test's `db.close()`.
 */
@RunWith(AndroidJUnit4::class)
class SongEditViewModelTest {

    private lateinit var db: GlissankiDatabase
    private lateinit var songRepo: SongRepository
    private lateinit var settingsRepo: SettingsRepository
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

        val testScope = TestScope(UnconfinedTestDispatcher())
        val dsFile = File(context.cacheDir, "song_edit_vm_test_${System.nanoTime()}.preferences_pb")
        val dataStore = PreferenceDataStoreFactory.create(scope = testScope) { dsFile }
        settingsRepo = SettingsRepository(dataStore)
    }

    @After
    fun tearDown() {
        viewModelStore.clear() // cancels every VM's viewModelScope before the DB/DataStore go away
        db.close()
        Dispatchers.resetMain()
    }

    private fun newVm(songId: String?, handle: SavedStateHandle = SavedStateHandle()): SongEditViewModel =
        SongEditViewModel(repo = songRepo, settingsRepo = settingsRepo, songId = songId, savedStateHandle = handle)
            .also { viewModelStore.put("vm-${vmCounter++}", it) }

    // ─────────────────────────────────────────────────────────────────────────
    // Setters
    // ─────────────────────────────────────────────────────────────────────────

    @Test
    fun setters_updateDraftFlows() = runTest(mainDispatcher) {
        val vm = newVm(songId = null)
        vm.setTitle("Nocturne")
        vm.setComposerArtist("Chopin")
        vm.setArranger("Arr")
        vm.setInstrument("Piano")
        vm.setDifficulty(4)
        vm.setMasteryLevel(MasteryLevel.FROM_MEMORY)
        vm.setScheduleDoubleSessions(true)

        assertEquals("Nocturne", vm.title.value)
        assertEquals("Chopin", vm.composerArtist.value)
        assertEquals("Arr", vm.arranger.value)
        assertEquals("Piano", vm.instrument.value)
        assertEquals(4, vm.difficulty.value)
        assertEquals(MasteryLevel.FROM_MEMORY.level, vm.masteryLevel.value)
        assertTrue(vm.scheduleDoubleSessions.value)
    }

    // ─────────────────────────────────────────────────────────────────────────
    // Process-death survival
    // ─────────────────────────────────────────────────────────────────────────

    @Test
    fun addMode_draftsSurviveAcrossFreshVmFromSameHandle() = runTest(mainDispatcher) {
        val handle = SavedStateHandle()
        val vm1 = newVm(songId = null, handle = handle)
        vm1.setTitle("Waltz")
        vm1.setInstrument("Violin")
        vm1.setDifficulty(3)
        vm1.setMasteryLevel(MasteryLevel.SLOW_WITH_REFERENCE)
        vm1.setScheduleDoubleSessions(true)

        // Simulate process death: a brand-new VM instance, constructed from the SAME handle.
        // All of these are direct SavedStateHandle-backed flows, so vm2 reflects vm1's writes
        // synchronously — no async wait needed.
        val vm2 = newVm(songId = null, handle = handle)

        assertEquals("Waltz", vm2.title.value)
        assertEquals("Violin", vm2.instrument.value)
        assertEquals(3, vm2.difficulty.value)
        assertEquals(MasteryLevel.SLOW_WITH_REFERENCE.level, vm2.masteryLevel.value)
        assertTrue(vm2.scheduleDoubleSessions.value)
    }

    @Test
    fun targetTempoBpm_survivesAcrossFreshVmFromSameHandle() = runTest(mainDispatcher) {
        val handle = SavedStateHandle()
        val vm1 = newVm(songId = null, handle = handle)
        vm1.setTargetTempoBpm(96)

        // Simulate process death: a brand-new VM instance, constructed from the SAME handle.
        val vm2 = newVm(songId = null, handle = handle)

        assertEquals(96, vm2.targetTempoBpm.value)
    }

    @Test
    fun editMode_seedsTargetTempoBpmFromRoom() = runTest(mainDispatcher) {
        val songId = songRepo.createSong(
            title = "Nocturne",
            composerArtist = "Chopin",
            instrument = "Piano",
            difficulty = 3,
            targetTempoBpm = 120,
        )

        val vm = newVm(songId = songId)
        vm.title.first { it.isNotEmpty() }

        assertEquals(120, vm.targetTempoBpm.value)
    }

    @Test
    fun save_addMode_persistsNullTargetTempoBpmByDefault() = runTest(mainDispatcher) {
        val vm = newVm(songId = null)
        vm.setTitle("Nocturne")
        vm.setInstrument("Piano")

        val succeeded = CompletableDeferred<Boolean>()
        vm.save(onSuccess = { succeeded.complete(true) })
        assertTrue(succeeded.await())

        val song = songRepo.observeAllSongs.first().first()
        assertEquals(null, song.targetTempoBpm)
    }

    @Test
    fun save_editMode_updatesTargetTempoBpmFromDraft() = runTest(mainDispatcher) {
        val songId = songRepo.createSong(
            title = "Original",
            composerArtist = "Composer",
            instrument = "Piano",
            difficulty = 2,
        )

        val vm = newVm(songId = songId)
        vm.title.first { it.isNotEmpty() }
        vm.song.first { it != null }

        vm.setTargetTempoBpm(140)

        val succeeded = CompletableDeferred<Boolean>()
        vm.save(onSuccess = { succeeded.complete(true) })
        assertTrue(succeeded.await())

        val song = songRepo.getSong(songId)
        assertEquals(140, song?.targetTempoBpm)
    }

    @Test
    fun editMode_guardedReseed_doesNotClobberRestoredEdit() = runTest(mainDispatcher) {
        val songId = songRepo.createSong(
            title = "Original Title",
            composerArtist = "Composer",
            instrument = "Piano",
            difficulty = 2,
        )

        val handle = SavedStateHandle()
        val vm1 = newVm(songId = songId, handle = handle)
        // Genuine suspend: waits for the edit-mode seed-from-Room coroutine to actually write the
        // title, however long its real Room round-trip takes.
        assertEquals("Original Title", vm1.title.first { it.isNotEmpty() })

        vm1.setTitle("Edited Title")

        // Simulate process death: a brand-new VM from the SAME handle + same songId. KEY_SEEDED is
        // already true in the handle, so vm2's init block skips the Room re-seed entirely — no
        // async wait needed, title is synchronously "Edited Title" the moment vm2 is constructed.
        val vm2 = newVm(songId = songId, handle = handle)

        // Must stay "Edited Title" — a naive re-seed would overwrite it with "Original Title".
        assertEquals("Edited Title", vm2.title.value)
    }

    // ─────────────────────────────────────────────────────────────────────────
    // Reference links (M35b) — add / update / remove + process-death survival
    // ─────────────────────────────────────────────────────────────────────────

    @Test
    fun addReferenceLink_appendsBlankRow() = runTest(mainDispatcher) {
        val vm = newVm(songId = null)
        assertTrue(vm.referenceLinks.value.isEmpty())

        vm.addReferenceLink()

        assertEquals(1, vm.referenceLinks.value.size)
        assertEquals("", vm.referenceLinks.value[0].url)
    }

    @Test
    fun updateReferenceLink_overwritesLabelAndUrlAtIndex() = runTest(mainDispatcher) {
        val vm = newVm(songId = null)
        vm.addReferenceLink()

        vm.updateReferenceLink(0, "Performance", "https://example.com/video")

        assertEquals(ReferenceLink("Performance", "https://example.com/video"), vm.referenceLinks.value[0])
    }

    @Test
    fun removeReferenceLink_removesRowAtIndex() = runTest(mainDispatcher) {
        val vm = newVm(songId = null)
        vm.addReferenceLink()
        vm.updateReferenceLink(0, "First", "https://example.com/1")
        vm.addReferenceLink()
        vm.updateReferenceLink(1, "Second", "https://example.com/2")

        vm.removeReferenceLink(0)

        assertEquals(1, vm.referenceLinks.value.size)
        assertEquals("Second", vm.referenceLinks.value[0].label)
    }

    @Test
    fun referenceLinks_surviveAcrossFreshVmFromSameHandle() = runTest(mainDispatcher) {
        val handle = SavedStateHandle()
        val vm1 = newVm(songId = null, handle = handle)
        vm1.addReferenceLink()
        vm1.updateReferenceLink(0, "Performance", "https://example.com/video")

        // Simulate process death: a brand-new VM instance, constructed from the SAME handle.
        val vm2 = newVm(songId = null, handle = handle)

        assertEquals(1, vm2.referenceLinks.value.size)
        assertEquals(ReferenceLink("Performance", "https://example.com/video"), vm2.referenceLinks.value[0])
    }

    @Test
    fun editMode_seedsNotesAndReferenceLinksFromRoom() = runTest(mainDispatcher) {
        val songId = songRepo.createSong(
            title = "Nocturne",
            composerArtist = "Chopin",
            instrument = "Piano",
            difficulty = 3,
            notes = "Watch the pedaling",
            referenceLinks = listOf(ReferenceLink(label = "Performance", url = "https://example.com/video")),
        )

        val vm = newVm(songId = songId)
        // referenceLinks is seeded before tags (see the KEY_SEEDED-guarded init block), so
        // waiting on it also guarantees notes has already been seeded — it's not the LAST field
        // seeded anymore (tags is, since M35c), but it's still seeded strictly after notes.
        vm.referenceLinks.first { it.isNotEmpty() }

        assertEquals("Watch the pedaling", vm.notes.value)
        assertEquals(1, vm.referenceLinks.value.size)
        assertEquals("Performance", vm.referenceLinks.value[0].label)
    }

    // ─────────────────────────────────────────────────────────────────────────
    // Tags (M35c) — add / remove + process-death survival + edit-mode seed
    // ─────────────────────────────────────────────────────────────────────────

    @Test
    fun addTag_appendsTrimmedTag() = runTest(mainDispatcher) {
        val vm = newVm(songId = null)
        assertTrue(vm.tags.value.isEmpty())

        vm.addTag("  recital  ")

        assertEquals(listOf("recital"), vm.tags.value)
    }

    @Test
    fun addTag_blankInput_isIgnored() = runTest(mainDispatcher) {
        val vm = newVm(songId = null)
        vm.addTag("   ")
        assertTrue(vm.tags.value.isEmpty())
    }

    @Test
    fun addTag_caseInsensitiveDuplicate_isIgnored() = runTest(mainDispatcher) {
        val vm = newVm(songId = null)
        vm.addTag("Recital")
        vm.addTag("recital")
        assertEquals(listOf("Recital"), vm.tags.value)
    }

    @Test
    fun removeTag_removesMatchingEntry() = runTest(mainDispatcher) {
        val vm = newVm(songId = null)
        vm.addTag("recital")
        vm.addTag("gig")

        vm.removeTag("recital")

        assertEquals(listOf("gig"), vm.tags.value)
    }

    @Test
    fun tags_surviveAcrossFreshVmFromSameHandle() = runTest(mainDispatcher) {
        val handle = SavedStateHandle()
        val vm1 = newVm(songId = null, handle = handle)
        vm1.addTag("recital")
        vm1.addTag("gig")

        // Simulate process death: a brand-new VM instance, constructed from the SAME handle.
        val vm2 = newVm(songId = null, handle = handle)

        assertEquals(listOf("recital", "gig"), vm2.tags.value)
    }

    @Test
    fun editMode_seedsTagsFromRoom() = runTest(mainDispatcher) {
        val songId = songRepo.createSong(
            title = "Nocturne",
            composerArtist = "Chopin",
            instrument = "Piano",
            difficulty = 3,
            tags = listOf("recital", "sight-reading"),
        )

        val vm = newVm(songId = songId)
        // tags is the LAST field the KEY_SEEDED-guarded init block assigns, so waiting on it
        // guarantees every other seeded field has already landed too.
        vm.tags.first { it.isNotEmpty() }

        assertEquals(setOf("recital", "sight-reading"), vm.tags.value.toSet())
    }

    // ─────────────────────────────────────────────────────────────────────────
    // save()
    // ─────────────────────────────────────────────────────────────────────────

    @Test
    fun save_addMode_createsSongFromDrafts() = runTest(mainDispatcher) {
        val vm = newVm(songId = null)
        vm.setTitle("Nocturne")
        vm.setComposerArtist("Chopin")
        vm.setInstrument("Piano")
        vm.setDifficulty(4)
        vm.setMasteryLevel(MasteryLevel.FROM_MEMORY)

        val succeeded = CompletableDeferred<Boolean>()
        vm.save(onSuccess = { succeeded.complete(true) })
        assertTrue(succeeded.await())

        val songs = songRepo.observeAllSongs.first()
        assertEquals(1, songs.size)
        val song = songs.first()
        assertEquals("Nocturne", song.title)
        assertEquals("Chopin", song.composerArtist)
        assertEquals("Piano", song.instrument)
        assertEquals(4, song.difficulty)
        assertEquals(MasteryLevel.FROM_MEMORY, song.masteryLevel)
    }

    @Test
    fun save_addMode_persistsNotesAndCleanedReferenceLinks() = runTest(mainDispatcher) {
        val vm = newVm(songId = null)
        vm.setTitle("Nocturne")
        vm.setInstrument("Piano")
        vm.setNotes("Watch the pedaling")
        vm.addReferenceLink()
        vm.updateReferenceLink(0, "  Performance  ", "  https://example.com/video  ")
        // A second, blank-url row must be dropped by save() rather than persisted.
        vm.addReferenceLink()

        val succeeded = CompletableDeferred<Boolean>()
        vm.save(onSuccess = { succeeded.complete(true) })
        assertTrue(succeeded.await())

        val song = songRepo.observeAllSongs.first().first()
        assertEquals("Watch the pedaling", song.notes)
        assertEquals(1, song.referenceLinks.size)
        assertEquals(ReferenceLink("Performance", "https://example.com/video"), song.referenceLinks[0])
    }

    @Test
    fun save_addMode_persistsTags() = runTest(mainDispatcher) {
        val vm = newVm(songId = null)
        vm.setTitle("Nocturne")
        vm.setInstrument("Piano")
        vm.addTag("recital")
        vm.addTag("gig")

        val succeeded = CompletableDeferred<Boolean>()
        vm.save(onSuccess = { succeeded.complete(true) })
        assertTrue(succeeded.await())

        val song = songRepo.observeAllSongs.first().first()
        assertEquals(setOf("recital", "gig"), song.tags.toSet())
    }

    @Test
    fun save_editMode_replacesTagsViaSetSongTags() = runTest(mainDispatcher) {
        val songId = songRepo.createSong(
            title = "Original",
            composerArtist = "Composer",
            instrument = "Piano",
            difficulty = 2,
            tags = listOf("recital"),
        )

        val vm = newVm(songId = songId)
        vm.title.first { it.isNotEmpty() }
        vm.tags.first { it.isNotEmpty() }
        vm.song.first { it != null }

        vm.removeTag("recital")
        vm.addTag("gig")

        val succeeded = CompletableDeferred<Boolean>()
        vm.save(onSuccess = { succeeded.complete(true) })
        assertTrue(succeeded.await())

        // getSong() intentionally doesn't populate tags (see SongRepository's KDoc) — use
        // observeSong() to read the post-save tag set back.
        val song = songRepo.observeSong(songId).first()
        assertEquals(listOf("gig"), song?.tags)
    }

    @Test
    fun save_editMode_updatesSongFromDrafts() = runTest(mainDispatcher) {
        val songId = songRepo.createSong(
            title = "Original",
            composerArtist = "Composer",
            instrument = "Piano",
            difficulty = 2,
        )

        val vm = newVm(songId = songId)
        // Wait for the edit-mode seed AND activate `song` (WhileSubscribed(5_000) — save()'s edit
        // branch reads `song.value`, which only starts collecting from Room once it has a
        // subscriber, exactly as collectAsStateWithLifecycle() would in the real screen).
        vm.title.first { it.isNotEmpty() }
        vm.song.first { it != null }

        vm.setTitle("Updated")
        vm.setDifficulty(5)

        val succeeded = CompletableDeferred<Boolean>()
        vm.save(onSuccess = { succeeded.complete(true) })
        assertTrue(succeeded.await())

        val song = songRepo.getSong(songId)
        assertEquals("Updated", song?.title)
        assertEquals(5, song?.difficulty)
    }
}
