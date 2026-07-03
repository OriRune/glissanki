package com.glissanki.ui.screens.repertoire

import androidx.lifecycle.ViewModelStore
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.glissanki.data.db.GlissankiDatabase
import com.glissanki.data.repository.PracticeLogRepository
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
            songId = songId,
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
}
