package com.glissanki.ui.screens.setlists

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModelStore
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.glissanki.data.db.GlissankiDatabase
import com.glissanki.data.repository.SetlistRepository
import com.glissanki.data.repository.SongRepository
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

/**
 * Instrumented tests for [SetlistDetailViewModel] (M35d) — mirrors [SongEditViewModelTest]'s
 * harness. Songs are created via a co-located [SongRepository] so title resolution and the
 * "Add songs" picker exercise real repertoire data, not stubs.
 */
@RunWith(AndroidJUnit4::class)
class SetlistDetailViewModelTest {

    private lateinit var db: GlissankiDatabase
    private lateinit var repo: SetlistRepository
    private lateinit var songRepo: SongRepository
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
        repo = SetlistRepository(
            setlistDao = db.setlistDao(),
            now = { fixedNow },
            newId = { "id-${++idCounter}" },
            database = db,
        )
        songRepo = SongRepository(
            songDao = db.songDao(),
            masteryHistoryDao = db.masteryHistoryDao(),
            songTagDao = db.songTagDao(),
            now = { fixedNow },
            newId = { "song-${++idCounter}" },
            database = db,
        )
    }

    @After
    fun tearDown() {
        viewModelStore.clear()
        db.close()
        Dispatchers.resetMain()
    }

    private fun newVm(setlistId: String, handle: SavedStateHandle = SavedStateHandle()): SetlistDetailViewModel =
        SetlistDetailViewModel(
            repo = repo,
            songRepository = songRepo,
            setlistId = setlistId,
            savedStateHandle = handle,
        ).also { viewModelStore.put("vm-${vmCounter++}", it) }

    private suspend fun createSong(title: String = "Test Song") = songRepo.createSong(
        title = title,
        composerArtist = "Composer",
        instrument = "Piano",
        difficulty = 3,
    )

    // ─────────────────────────────────────────────────────────────────────────
    // orderedSongs — title resolution
    // ─────────────────────────────────────────────────────────────────────────

    @Test
    fun orderedSongs_resolvesTitlesInDisplayOrder() = runTest(mainDispatcher) {
        val setlistId = repo.createSetlist("Autumn Recital")
        val s1 = createSong("First")
        val s2 = createSong("Second")
        repo.addSongToSetlist(setlistId, s1)
        repo.addSongToSetlist(setlistId, s2)

        val vm = newVm(setlistId)
        val ordered = vm.orderedSongs.first { it.size == 2 }

        assertEquals(listOf("First", "Second"), ordered.map { it.title })
    }

    // ─────────────────────────────────────────────────────────────────────────
    // Reorder / remove
    // ─────────────────────────────────────────────────────────────────────────

    @Test
    fun moveDown_swapsAdjacentSongs() = runTest(mainDispatcher) {
        val setlistId = repo.createSetlist("Autumn Recital")
        val s1 = createSong("First")
        val s2 = createSong("Second")
        repo.addSongToSetlist(setlistId, s1)
        repo.addSongToSetlist(setlistId, s2)

        val vm = newVm(setlistId)
        vm.orderedSongs.first { it.size == 2 }

        vm.moveDown(s1)

        val ordered = vm.orderedSongs.first { it.map { s -> s.id } == listOf(s2, s1) }
        assertEquals(listOf(s2, s1), ordered.map { it.id })
    }

    @Test
    fun moveUp_onFirstSong_isNoOp() = runTest(mainDispatcher) {
        val setlistId = repo.createSetlist("Autumn Recital")
        val s1 = createSong("First")
        val s2 = createSong("Second")
        repo.addSongToSetlist(setlistId, s1)
        repo.addSongToSetlist(setlistId, s2)

        val vm = newVm(setlistId)
        vm.orderedSongs.first { it.size == 2 }

        vm.moveUp(s1)

        // Give the (no-op) launch a chance to run, then assert order is unchanged.
        val ordered = vm.setlist.first { it != null }!!.songs.map { it.songId }
        assertEquals(listOf(s1, s2), ordered)
    }

    @Test
    fun removeSong_removesOnlyThatSong() = runTest(mainDispatcher) {
        val setlistId = repo.createSetlist("Autumn Recital")
        val s1 = createSong("First")
        val s2 = createSong("Second")
        repo.addSongToSetlist(setlistId, s1)
        repo.addSongToSetlist(setlistId, s2)

        val vm = newVm(setlistId)
        vm.orderedSongs.first { it.size == 2 }

        vm.removeSong(s1)

        val ordered = vm.orderedSongs.first { it.size == 1 }
        assertEquals(listOf(s2), ordered.map { it.id })
    }

    // ─────────────────────────────────────────────────────────────────────────
    // Rename
    // ─────────────────────────────────────────────────────────────────────────

    @Test
    fun startRename_seedsDraftFromCurrentName() = runTest(mainDispatcher) {
        val setlistId = repo.createSetlist("Old Name")
        val vm = newVm(setlistId)
        vm.setlist.first { it != null }

        vm.startRename()

        assertEquals("Old Name", vm.renameDraft.value)
    }

    @Test
    fun confirmRename_persistsNewName() = runTest(mainDispatcher) {
        val setlistId = repo.createSetlist("Old Name")
        val vm = newVm(setlistId)
        vm.setlist.first { it != null }

        vm.setRenameDraft("New Name")
        vm.confirmRename()

        val renamed = vm.setlist.first { it?.name == "New Name" }
        assertEquals("New Name", renamed?.name)
    }

    // ─────────────────────────────────────────────────────────────────────────
    // Add songs picker
    // ─────────────────────────────────────────────────────────────────────────

    @Test
    fun openAddSongsPicker_seedsPendingSelectionFromCurrentMembership() = runTest(mainDispatcher) {
        val setlistId = repo.createSetlist("Autumn Recital")
        val s1 = createSong("First")
        repo.addSongToSetlist(setlistId, s1)

        val vm = newVm(setlistId)
        vm.setlist.first { it != null }

        vm.openAddSongsPicker()

        assertEquals(setOf(s1), vm.pendingSelection.value)
    }

    @Test
    fun togglePickerSong_addsThenRemoves() = runTest(mainDispatcher) {
        val setlistId = repo.createSetlist("Autumn Recital")
        val s1 = createSong("First")
        val vm = newVm(setlistId)
        vm.setlist.first { it != null }
        vm.openAddSongsPicker()

        vm.togglePickerSong(s1)
        assertTrue(s1 in vm.pendingSelection.value)

        vm.togglePickerSong(s1)
        assertTrue(s1 !in vm.pendingSelection.value)
    }

    @Test
    fun pendingSelection_survivesAcrossFreshVmFromSameHandle() = runTest(mainDispatcher) {
        val setlistId = repo.createSetlist("Autumn Recital")
        val s1 = createSong("First")
        val handle = SavedStateHandle()
        val vm1 = newVm(setlistId, handle)
        vm1.togglePickerSong(s1)

        // Simulate process death: a brand-new VM instance, constructed from the SAME handle.
        val vm2 = newVm(setlistId, handle)

        assertEquals(setOf(s1), vm2.pendingSelection.value)
    }

    @Test
    fun confirmAddSongsPicker_appendsNewlyCheckedAfterExistingOrder() = runTest(mainDispatcher) {
        val setlistId = repo.createSetlist("Autumn Recital")
        val s1 = createSong("First")
        val s2 = createSong("Second")
        repo.addSongToSetlist(setlistId, s1)

        val vm = newVm(setlistId)
        vm.setlist.first { it != null }
        // confirmAddSongsPicker() reads activeSongs.value synchronously; force its
        // WhileSubscribed(5_000) flow to actually start collecting from Room first — the real
        // screen does this implicitly via collectAsStateWithLifecycle() before the picker opens.
        vm.activeSongs.first { it.size == 2 }
        vm.openAddSongsPicker()
        vm.togglePickerSong(s2)

        vm.confirmAddSongsPicker()

        val ordered = vm.orderedSongs.first { it.size == 2 }
        assertEquals(listOf(s1, s2), ordered.map { it.id })
    }

    @Test
    fun confirmAddSongsPicker_uncheckingExistingSongRemovesIt() = runTest(mainDispatcher) {
        val setlistId = repo.createSetlist("Autumn Recital")
        val s1 = createSong("First")
        val s2 = createSong("Second")
        repo.addSongToSetlist(setlistId, s1)
        repo.addSongToSetlist(setlistId, s2)

        val vm = newVm(setlistId)
        vm.setlist.first { it != null && it.songs.size == 2 }
        vm.openAddSongsPicker()
        vm.togglePickerSong(s1) // uncheck s1

        vm.confirmAddSongsPicker()

        val ordered = vm.orderedSongs.first { it.size == 1 }
        assertEquals(listOf(s2), ordered.map { it.id })
    }
}
