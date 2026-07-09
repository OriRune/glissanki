package com.glissanki.ui.components

import androidx.activity.ComponentActivity
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.glissanki.domain.model.MasteryLevel
import com.glissanki.domain.model.ScheduledTask
import com.glissanki.domain.model.ScheduledTaskSong
import com.glissanki.domain.model.ScheduledTaskStatus
import com.glissanki.domain.model.Song
import com.glissanki.domain.model.SongStatus
import com.glissanki.ui.theme.GlissankiTheme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.time.Instant
import java.time.LocalDate

/**
 * The app's first Compose UI test: proves [CompletionDialog]'s hoisted [CompletionForm] state
 * survives a configuration change (report §4.1 — the whole point of moving this dialog's state
 * out of `remember`). Uses [StateRestorationTester] to force the composition to fully dispose
 * and recompose — the same teardown a real rotation causes for `remember` state — while the
 * hosting Activity (and its ViewModelStore) is left intact, exactly like a real config change.
 * A `remember`-based implementation would lose the typed notes and the changed mastery
 * selection on this teardown; this test would fail against that old implementation.
 */
@RunWith(AndroidJUnit4::class)
class CompletionDialogRotationTest {

    @get:Rule
    val composeTestRule = createAndroidComposeRule<ComponentActivity>()

    /** Holds the [CompletionForm] across recreation, the same way [TodayViewModel]/[TimerController] do. */
    class HostViewModel : ViewModel() {
        val form = CompletionForm()
    }

    private val song = Song(
        id = "s1",
        title = "Clair de Lune",
        composerArtist = "Debussy",
        instrument = "Piano",
        difficulty = 4,
        masteryLevel = MasteryLevel.LEARNING_SECTIONS,
        needsMoreFrequentPractice = false,
        status = SongStatus.ACTIVE,
        createdAt = Instant.EPOCH,
        updatedAt = Instant.EPOCH,
        retiredAt = null,
    )

    private val task = ScheduledTask(
        id = "t1",
        scheduledDate = LocalDate.of(2026, 7, 2),
        status = ScheduledTaskStatus.SCHEDULED,
        isOptionalReview = false,
        isGrouped = false,
        createdAt = Instant.EPOCH,
        updatedAt = Instant.EPOCH,
        songs = listOf(ScheduledTaskSong(taskId = "t1", songId = "s1", allocatedMinutes = 25, displayOrder = 0)),
    )

    @Test
    fun rotatingDuringCompletionDialog_preservesNotesAndMasterySelection() {
        val restorationTester = StateRestorationTester(composeTestRule)

        restorationTester.setContent {
            GlissankiTheme {
                val hostViewModel: HostViewModel = viewModel()
                LaunchedEffect(Unit) {
                    // Guarded so the state-restoration teardown/recompose below (which reruns
                    // this effect) doesn't re-open the form and clobber the user's edits — in
                    // production this only ever fires once, from a real user tap.
                    if (hostViewModel.form.state.value == null) {
                        hostViewModel.form.open(task, mapOf("s1" to song))
                    }
                }
                val state by hostViewModel.form.state.collectAsStateWithLifecycle()
                state?.let {
                    CompletionDialog(
                        state = it,
                        onRatingChange = hostViewModel.form::setRating,
                        onNotesChange = hostViewModel.form::setNotes,
                        onMasteryChange = hostViewModel.form::setMastery,
                        onNeedsMoreFrequentPracticeChange = hostViewModel.form::setNeedsMoreFrequentPractice,
                        onAchievedTempoChange = hostViewModel.form::setAchievedTempoBpm,
                        onStartRecording = { _, _ -> },
                        onStopRecording = { _, _ -> },
                        onPlayRecording = { _, _ -> },
                        onStopPlayback = { _, _ -> },
                        onDeleteRecording = { _, _ -> },
                        onConfirm = {},
                        onDismiss = {},
                    )
                }
            }
        }

        // Type notes.
        composeTestRule.onNodeWithText("Notes").performTextInput("Focused on dynamics")

        // Change the mastery selection away from the seeded LEARNING_SECTIONS.
        composeTestRule.onNodeWithText(MasteryLevel.LEARNING_SECTIONS.label).performClick()
        composeTestRule.onNodeWithText(MasteryLevel.MAINTENANCE_ONLY.label).performClick()

        // Force the composition to tear down and rebuild — the config-change-equivalent
        // teardown that a plain `remember {}` implementation would not survive.
        restorationTester.emulateSavedInstanceStateRestore()

        // Everything typed/selected before the teardown must still be visible.
        composeTestRule.onNodeWithText("Focused on dynamics").assertExists()
        composeTestRule.onNodeWithText(MasteryLevel.MAINTENANCE_ONLY.label).assertExists()
    }
}
