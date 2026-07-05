package com.glissanki

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.compose.rememberNavController
import com.glissanki.domain.model.MasteryIndicatorStyle
import com.glissanki.domain.model.Settings
import com.glissanki.domain.model.ThemeMode
import com.glissanki.ui.components.LocalMasteryIndicatorStyle
import com.glissanki.ui.navigation.Destinations
import com.glissanki.ui.navigation.GlissankiBottomBar
import com.glissanki.ui.navigation.GlissankiNavHost
import com.glissanki.ui.screens.app.PostEventPromptViewModel
import com.glissanki.ui.screens.onboarding.OnboardingScreen
import com.glissanki.ui.theme.GlissankiTheme
import com.glissanki.ui.theme.paletteById
import kotlinx.coroutines.flow.map

class MainActivity : ComponentActivity() {

    companion object {
        /** Intent extra key for navigating to a specific tab on launch. */
        const val EXTRA_NAV_TARGET = "nav_target"

        /** Value for [EXTRA_NAV_TARGET] that opens the Timer tab. */
        const val NAV_TARGET_TIMER = "timer"

        /**
         * Value for [EXTRA_NAV_TARGET] that opens the Today tab and requests the completion
         * dialog for today's first pending task (M39 step 4 — "Mark practiced" notification
         * action). See [com.glissanki.di.MarkPracticedRequestBus].
         */
        const val NAV_TARGET_MARK_PRACTICED = "mark_practiced"
    }

    /**
     * Compose-observable nav target set from intent extras.
     * Updated in [onNewIntent] so a tap on the completion notification while the app
     * is already running also navigates to the Timer tab.
     */
    private var pendingNavTarget by mutableStateOf<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        // POST_NOTIFICATIONS is requested in context from the onboarding notifications step
        // (report §4.3 item 8, M28) — not here on cold start. See OnboardingScreen.kt.

        pendingNavTarget = intent?.getStringExtra(EXTRA_NAV_TARGET)
        intent?.removeExtra(EXTRA_NAV_TARGET)

        setContent {
            GlissankiApp(
                pendingNavTarget = pendingNavTarget,
                onNavTargetConsumed = { pendingNavTarget = null },
            )
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        pendingNavTarget = intent.getStringExtra(EXTRA_NAV_TARGET)
        intent.removeExtra(EXTRA_NAV_TARGET)
    }
}

@Composable
fun GlissankiApp(
    pendingNavTarget: String? = null,
    onNavTargetConsumed: () -> Unit = {},
) {
    val app = LocalContext.current.applicationContext as GlissankiApplication

    // Collect as Settings? (nullable) so null represents "DataStore hasn't emitted yet".
    // This prevents a first-frame flash of the onboarding screen for returning users,
    // because Settings.DEFAULT.onboardingComplete == false and would otherwise trigger
    // the onboarding branch before the persisted value arrives.
    val settings: Settings? by remember {
        app.container.settingsRepository.settings.map { it as Settings? }
    }.collectAsStateWithLifecycle(initialValue = null)

    val systemDark = isSystemInDarkTheme()
    val darkTheme = when (settings?.themeMode ?: ThemeMode.SYSTEM) {
        ThemeMode.SYSTEM -> systemDark
        ThemeMode.LIGHT  -> false
        ThemeMode.DARK   -> true
    }
    val palette = paletteById(settings?.paletteId ?: "")

    GlissankiTheme(darkTheme = darkTheme, palette = palette) {
        CompositionLocalProvider(
            LocalMasteryIndicatorStyle provides
                (settings?.masteryIndicatorStyle ?: MasteryIndicatorStyle.GRADUATED_OPACITY),
        ) {
        // Use a local val so Kotlin smart-casts work inside the when branches.
        val currentSettings = settings
        when {
            // DataStore hasn't emitted yet — show blank themed surface to avoid flicker.
            currentSettings == null -> {
                Surface(modifier = Modifier.fillMaxSize()) {}
            }

            // First launch — show full-screen onboarding without bottom bar.
            // When complete()/skip() flips onboardingComplete, the Flow re-emits and
            // this branch switches to the main app shell reactively.
            !currentSettings.onboardingComplete -> {
                OnboardingScreen()
            }

            // Normal app shell.
            else -> {
                val navController = rememberNavController()
                val snackbarHostState = remember { SnackbarHostState() }

                // Navigate to the Timer tab when the completion notification is tapped.
                LaunchedEffect(pendingNavTarget) {
                    if (pendingNavTarget == MainActivity.NAV_TARGET_TIMER) {
                        navController.navigate(Destinations.TIMER) {
                            popUpTo(navController.graph.startDestinationId) { saveState = true }
                            launchSingleTop = true
                            restoreState = true
                        }
                        onNavTargetConsumed()
                    } else if (pendingNavTarget == MainActivity.NAV_TARGET_MARK_PRACTICED) {
                        // Open Today and ask TodayViewModel (via the app-scoped one-shot bus) to
                        // open the completion dialog for today's first pending task (M39 step 4).
                        navController.navigate(Destinations.TODAY) {
                            popUpTo(navController.graph.startDestinationId) { saveState = true }
                            launchSingleTop = true
                            restoreState = true
                        }
                        app.container.markPracticedRequestBus.request()
                        onNavTargetConsumed()
                    }
                }

                // Post-event prompt (M36b) — a passed, unresolved recital date surfaces here on
                // any app open. Reactively dismisses once resolved; see PostEventPromptViewModel.
                val postEventPromptViewModel: PostEventPromptViewModel =
                    viewModel(factory = PostEventPromptViewModel.Factory)
                val promptTarget by postEventPromptViewModel.promptTarget.collectAsStateWithLifecycle()
                promptTarget?.let { setlist ->
                    AlertDialog(
                        onDismissRequest = {},
                        title = { Text(stringResource(R.string.post_event_title)) },
                        text = { Text(stringResource(R.string.post_event_body, setlist.name)) },
                        confirmButton = {
                            TextButton(onClick = { postEventPromptViewModel.onRelax(setlist.id) }) {
                                Text(stringResource(R.string.post_event_relax))
                            }
                        },
                        dismissButton = {
                            TextButton(onClick = { postEventPromptViewModel.onKeep(setlist.id) }) {
                                Text(stringResource(R.string.post_event_keep))
                            }
                        },
                    )
                }

                Scaffold(
                    modifier = Modifier.fillMaxSize(),
                    bottomBar = {
                        GlissankiBottomBar(navController = navController)
                    },
                    snackbarHost = {
                        SnackbarHost(snackbarHostState) { data ->
                            Snackbar(snackbarData = data)
                        }
                    },
                ) { innerPadding ->
                    GlissankiNavHost(
                        navController = navController,
                        snackbarHostState = snackbarHostState,
                        modifier = Modifier.padding(innerPadding)
                    )
                }
            }
        }
        } // CompositionLocalProvider
    }
}
