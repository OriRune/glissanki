package com.glissanki.ui.screens.app

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.lifecycle.ViewModelStore
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.glissanki.data.db.GlissankiDatabase
import com.glissanki.data.repository.SetlistRepository
import com.glissanki.data.settings.SettingsRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import java.time.Instant
import java.time.LocalDate

/**
 * Instrumented tests for [PostEventPromptViewModel] (M36b).
 *
 * [SetlistRepository] has no fakeable role interface (M36a precedent — see its KDoc), so this
 * exercises a real in-memory-Room-backed instance, mirroring
 * [com.glissanki.ui.screens.setlists.SetlistDetailViewModelTest]'s harness. [SettingsRepository]
 * is backed by a real temp-file DataStore, mirroring [SettingsRepositoryTest][com.glissanki.data.settings.SettingsRepositoryTest].
 *
 * [PostEventPromptViewModel] resolves `today` from the wall clock (same non-injectable
 * convention as [com.glissanki.ui.screens.scheduling.SchedulingViewModel]), so test dates are
 * expressed relative to [LocalDate.now] rather than a fixed instant.
 */
@RunWith(AndroidJUnit4::class)
class PostEventPromptViewModelTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private lateinit var db: GlissankiDatabase
    private lateinit var setlistRepo: SetlistRepository
    private lateinit var settingsRepo: SettingsRepository
    private lateinit var dataStore: DataStore<Preferences>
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
        setlistRepo = SetlistRepository(
            setlistDao = db.setlistDao(),
            now = { fixedNow },
            newId = { "id-${++idCounter}" },
            database = db,
        )

        dataStore = PreferenceDataStoreFactory.create(
            scope = CoroutineScope(mainDispatcher),
            produceFile = { tempFolder.newFile("test_settings.preferences_pb") },
        )
        settingsRepo = SettingsRepository(dataStore)
    }

    @After
    fun tearDown() {
        viewModelStore.clear()
        db.close()
        Dispatchers.resetMain()
    }

    private fun newVm(): PostEventPromptViewModel =
        PostEventPromptViewModel(
            setlistRepository = setlistRepo,
            settingsRepository = settingsRepo,
        ).also { viewModelStore.put("vm-${vmCounter++}", it) }

    @Test
    fun promptTarget_isNull_whenSetlistHasNoDate() = runTest(mainDispatcher) {
        setlistRepo.createSetlist("Undated")

        assertNull(newVm().promptTarget.first())
    }

    @Test
    fun promptTarget_isNull_whenSetlistsDateIsInTheFuture() = runTest(mainDispatcher) {
        val id = setlistRepo.createSetlist("Future Recital")
        setlistRepo.setPerformanceDate(id, LocalDate.now().plusDays(5))

        assertNull(newVm().promptTarget.first())
    }

    @Test
    fun promptTarget_surfacesAPastDatedUnresolvedSetlist() = runTest(mainDispatcher) {
        val id = setlistRepo.createSetlist("Spring Recital")
        setlistRepo.setPerformanceDate(id, LocalDate.now().minusDays(1))

        val target = newVm().promptTarget.first { it != null }

        assertEquals(id, target?.id)
    }

    @Test
    fun promptTarget_picksTheNearestPassedSetlist_whenMultipleArePast() = runTest(mainDispatcher) {
        val older = setlistRepo.createSetlist("Winter Recital")
        setlistRepo.setPerformanceDate(older, LocalDate.now().minusDays(10))
        val nearer = setlistRepo.createSetlist("Spring Recital")
        setlistRepo.setPerformanceDate(nearer, LocalDate.now().minusDays(1))

        val target = newVm().promptTarget.first { it != null }

        assertEquals(nearer, target?.id)
    }

    @Test
    fun onRelax_clearsTheDate_andPromptTargetBecomesNull() = runTest(mainDispatcher) {
        val id = setlistRepo.createSetlist("Spring Recital")
        setlistRepo.setPerformanceDate(id, LocalDate.now().minusDays(1))
        val vm = newVm()
        vm.promptTarget.first { it != null }

        vm.onRelax(id)

        assertNull(vm.promptTarget.first { it == null })
        assertNull(setlistRepo.observeSetlist(id).first()?.performanceDate)
    }

    @Test
    fun onKeep_resolvesWithoutClearingTheDate_andPromptTargetBecomesNull() = runTest(mainDispatcher) {
        val id = setlistRepo.createSetlist("Spring Recital")
        val pastDate = LocalDate.now().minusDays(1)
        setlistRepo.setPerformanceDate(id, pastDate)
        val vm = newVm()
        vm.promptTarget.first { it != null }

        vm.onKeep(id)

        assertNull(vm.promptTarget.first { it == null })
        assertEquals(pastDate, setlistRepo.observeSetlist(id).first()?.performanceDate)
    }

    @Test
    fun onKeep_doesNotResurfaceAfterANewVmInstanceIsCreated() = runTest(mainDispatcher) {
        val id = setlistRepo.createSetlist("Spring Recital")
        setlistRepo.setPerformanceDate(id, LocalDate.now().minusDays(1))
        val firstVm = newVm()
        firstVm.promptTarget.first { it != null }
        firstVm.onKeep(id)
        firstVm.promptTarget.first { it == null }

        // A fresh VM (e.g. after an app relaunch) reads the same persisted resolved-set.
        assertNull(newVm().promptTarget.first())
    }
}
