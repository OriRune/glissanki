package com.glissanki.ui.screens.repertoire

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModelStore
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.glissanki.R
import com.glissanki.data.db.GlissankiDatabase
import com.glissanki.data.repository.SongRepository
import com.glissanki.data.settings.SettingsRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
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
 * Instrumented tests for [RepertoireViewModel] (M35a — Repertoire Search & Swipe-to-Retire).
 *
 * Same harness as [SongEditViewModelTest]: in-memory Room + temp-file DataStore-backed
 * [SettingsRepository], [Dispatchers.setMain] with a [StandardTestDispatcher].
 *
 * Query-persistence is proven the same way M27 process-death tests prove it elsewhere: a
 * **second, independent** VM built from the **same** [SavedStateHandle] the first instance wrote to.
 */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(AndroidJUnit4::class)
class RepertoireViewModelTest {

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
        val dsFile = File(context.cacheDir, "repertoire_vm_test_${System.nanoTime()}.preferences_pb")
        val dataStore = PreferenceDataStoreFactory.create(scope = testScope) { dsFile }
        settingsRepo = SettingsRepository(dataStore)
    }

    @After
    fun tearDown() {
        viewModelStore.clear()
        db.close()
        Dispatchers.resetMain()
    }

    private fun newVm(handle: SavedStateHandle = SavedStateHandle()): RepertoireViewModel =
        RepertoireViewModel(songRepo = songRepo, settingsRepo = settingsRepo, savedStateHandle = handle)
            .also { viewModelStore.put("vm-${vmCounter++}", it) }

    // ─────────────────────────────────────────────────────────────────────────
    // Search query — process-death survival
    // ─────────────────────────────────────────────────────────────────────────

    @Test
    fun query_survivesAcrossFreshVmFromSameHandle() = runTest(mainDispatcher) {
        val handle = SavedStateHandle()
        val vm1 = newVm(handle)
        vm1.setQuery("Chopin")

        // Simulate process death: a brand-new VM instance, constructed from the SAME handle.
        val vm2 = newVm(handle)

        assertEquals("Chopin", vm2.query.value)
    }

    @Test
    fun query_defaultsToEmptyString() = runTest(mainDispatcher) {
        val vm = newVm()
        assertEquals("", vm.query.value)
    }

    // ─────────────────────────────────────────────────────────────────────────
    // Search filtering — end to end through observeActiveSongs
    // ─────────────────────────────────────────────────────────────────────────

    @Test
    fun setQuery_filtersGroupedActiveSongsByTitle() = runTest(mainDispatcher) {
        songRepo.createSong(title = "Moonlight Sonata", composerArtist = "Beethoven", instrument = "Piano", difficulty = 3)
        songRepo.createSong(title = "Clair de Lune", composerArtist = "Debussy", instrument = "Piano", difficulty = 3)

        val vm = newVm()
        // Wait for the first real (unfiltered) Room emission before applying the query.
        vm.groupedActiveSongs.first { it != null && it.flatMap { g -> g.songs }.size == 2 }

        vm.setQuery("moonlight")

        val groups = vm.groupedActiveSongs.first { it != null && it.flatMap { g -> g.songs }.size == 1 }
        assertEquals(listOf("Moonlight Sonata"), groups!!.flatMap { it.songs }.map { it.title })
    }

    // ─────────────────────────────────────────────────────────────────────────
    // Swipe-to-retire + undo
    // ─────────────────────────────────────────────────────────────────────────

    @Test
    fun retireSong_movesSongToRetired_andEmitsActionSnackbar() = runTest(mainDispatcher) {
        val songId = songRepo.createSong(
            title = "Nocturne",
            composerArtist = "Chopin",
            instrument = "Piano",
            difficulty = 3,
        )

        val vm = newVm()
        vm.retireSong(songId)

        val event = vm.actionEvents.first()
        assertEquals(R.string.repertoire_retire_snackbar, event.messageResId)
        assertEquals(R.string.repertoire_retire_undo, event.actionResId)

        val retired = songRepo.observeRetiredSongs.first { it.isNotEmpty() }
        assertEquals(songId, retired.first().id)
        assertTrue(songRepo.observeActiveSongs.first().none { it.id == songId })
    }

    @Test
    fun undoLastRetire_restoresTheSongToActive() = runTest(mainDispatcher) {
        val songId = songRepo.createSong(
            title = "Nocturne",
            composerArtist = "Chopin",
            instrument = "Piano",
            difficulty = 3,
        )

        val vm = newVm()
        vm.retireSong(songId)
        vm.actionEvents.first()
        songRepo.observeRetiredSongs.first { it.isNotEmpty() }

        vm.undoLastRetire()

        val active = songRepo.observeActiveSongs.first { it.isNotEmpty() }
        assertEquals(songId, active.first().id)
        assertTrue(songRepo.observeRetiredSongs.first().none { it.id == songId })
    }

    @Test
    fun undoLastRetire_withoutPriorRetire_isANoOp() = runTest(mainDispatcher) {
        val songId = songRepo.createSong(
            title = "Nocturne",
            composerArtist = "Chopin",
            instrument = "Piano",
            difficulty = 3,
        )

        val vm = newVm()
        vm.undoLastRetire()

        // Song is untouched — still active.
        val active = songRepo.observeActiveSongs.first()
        assertEquals(songId, active.first().id)
    }

    // ─────────────────────────────────────────────────────────────────────────
    // Tag filter (M35c) — toggle, AND semantics, combines with query, process-death survival
    // ─────────────────────────────────────────────────────────────────────────

    @Test
    fun toggleTag_selectsThenDeselects() = runTest(mainDispatcher) {
        val vm = newVm()
        assertTrue(vm.selectedTags.value.isEmpty())

        vm.toggleTag("recital")
        assertEquals(setOf("recital"), vm.selectedTags.value)

        vm.toggleTag("recital")
        assertTrue(vm.selectedTags.value.isEmpty())
    }

    @Test
    fun selectedTags_survivesAcrossFreshVmFromSameHandle() = runTest(mainDispatcher) {
        val handle = SavedStateHandle()
        val vm1 = newVm(handle)
        vm1.toggleTag("recital")
        vm1.toggleTag("gig")

        // Simulate process death: a brand-new VM instance, constructed from the SAME handle.
        val vm2 = newVm(handle)

        assertEquals(setOf("recital", "gig"), vm2.selectedTags.value)
    }

    @Test
    fun toggleTag_narrowsGroupedActiveSongsToThoseCarryingTheTag() = runTest(mainDispatcher) {
        songRepo.createSong(
            title = "Moonlight Sonata", composerArtist = "Beethoven", instrument = "Piano",
            difficulty = 3, tags = listOf("recital"),
        )
        songRepo.createSong(
            title = "Clair de Lune", composerArtist = "Debussy", instrument = "Piano",
            difficulty = 3, tags = listOf("sight-reading"),
        )

        val vm = newVm()
        vm.groupedActiveSongs.first { it != null && it.flatMap { g -> g.songs }.size == 2 }

        vm.toggleTag("recital")

        val groups = vm.groupedActiveSongs.first { it != null && it.flatMap { g -> g.songs }.size == 1 }
        assertEquals(listOf("Moonlight Sonata"), groups!!.flatMap { it.songs }.map { it.title })
    }

    @Test
    fun toggleTag_combinesWithSearchQuery() = runTest(mainDispatcher) {
        songRepo.createSong(
            title = "Moonlight Sonata", composerArtist = "Beethoven", instrument = "Piano",
            difficulty = 3, tags = listOf("recital"),
        )
        songRepo.createSong(
            title = "Fur Elise", composerArtist = "Beethoven", instrument = "Piano",
            difficulty = 3,
        )

        val vm = newVm()
        vm.groupedActiveSongs.first { it != null && it.flatMap { g -> g.songs }.size == 2 }

        vm.setQuery("Beethoven")
        vm.toggleTag("recital")

        val groups = vm.groupedActiveSongs.first { it != null && it.flatMap { g -> g.songs }.size == 1 }
        assertEquals(listOf("Moonlight Sonata"), groups!!.flatMap { it.songs }.map { it.title })
    }

    @Test
    fun distinctTags_reflectsAllTagsAcrossRepertoire() = runTest(mainDispatcher) {
        songRepo.createSong(
            title = "Moonlight Sonata", composerArtist = "Beethoven", instrument = "Piano",
            difficulty = 3, tags = listOf("recital"),
        )
        songRepo.createSong(
            title = "Clair de Lune", composerArtist = "Debussy", instrument = "Piano",
            difficulty = 3, tags = listOf("gig"),
        )

        val vm = newVm()
        val distinct = vm.distinctTags.first { it.size == 2 }
        assertEquals(setOf("recital", "gig"), distinct.toSet())
    }
}
