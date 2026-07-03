package com.glissanki.ui.screens.setlists

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModelStore
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.glissanki.data.db.GlissankiDatabase
import com.glissanki.data.repository.SetlistRepository
import kotlinx.coroutines.CompletableDeferred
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
 * Instrumented tests for [SetlistListViewModel] (M35d) — mirrors [SongEditViewModelTest]'s harness
 * (in-memory Room, [StandardTestDispatcher] main-dispatcher swap, [ViewModelStore]-registered VMs
 * cleared in [tearDown], genuine suspends rather than `advanceUntilIdle()`).
 */
@RunWith(AndroidJUnit4::class)
class SetlistListViewModelTest {

    private lateinit var db: GlissankiDatabase
    private lateinit var repo: SetlistRepository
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
    }

    @After
    fun tearDown() {
        viewModelStore.clear()
        db.close()
        Dispatchers.resetMain()
    }

    private fun newVm(handle: SavedStateHandle = SavedStateHandle()): SetlistListViewModel =
        SetlistListViewModel(repo = repo, savedStateHandle = handle)
            .also { viewModelStore.put("vm-${vmCounter++}", it) }

    @Test
    fun setNewSetlistName_updatesDraft() = runTest(mainDispatcher) {
        val vm = newVm()
        vm.setNewSetlistName("Autumn Recital")
        assertEquals("Autumn Recital", vm.newSetlistName.value)
    }

    @Test
    fun newSetlistName_survivesAcrossFreshVmFromSameHandle() = runTest(mainDispatcher) {
        val handle = SavedStateHandle()
        val vm1 = newVm(handle)
        vm1.setNewSetlistName("Autumn Recital")

        // Simulate process death: a brand-new VM instance, constructed from the SAME handle.
        val vm2 = newVm(handle)

        assertEquals("Autumn Recital", vm2.newSetlistName.value)
    }

    @Test
    fun createSetlist_blankDraft_isNoOp() = runTest(mainDispatcher) {
        val vm = newVm()
        vm.setNewSetlistName("   ")
        vm.createSetlist()
        assertTrue(repo.observeSetlists().first().isEmpty())
    }

    @Test
    fun createSetlist_persistsAndClearsDraft() = runTest(mainDispatcher) {
        val vm = newVm()
        vm.setNewSetlistName("Autumn Recital")

        val createdId = CompletableDeferred<String>()
        vm.createSetlist(onSuccess = { createdId.complete(it) })
        val id = createdId.await()

        val setlists = repo.observeSetlists().first()
        assertEquals(1, setlists.size)
        assertEquals("Autumn Recital", setlists.first { it.id == id }.name)
        assertEquals("", vm.newSetlistName.value)
    }

    @Test
    fun setlists_reflectsRepositoryState() = runTest(mainDispatcher) {
        repo.createSetlist("First")
        repo.createSetlist("Second")

        val vm = newVm()
        val setlists = vm.setlists.first { it != null && it.size == 2 }!!

        assertEquals(setOf("First", "Second"), setlists.map { it.name }.toSet())
    }

    @Test
    fun deleteSetlist_removesIt() = runTest(mainDispatcher) {
        val id = repo.createSetlist("Autumn Recital")
        val vm = newVm()
        vm.setlists.first { it != null && it.isNotEmpty() }

        vm.deleteSetlist(id)

        vm.setlists.first { it != null && it.isEmpty() }
    }
}
