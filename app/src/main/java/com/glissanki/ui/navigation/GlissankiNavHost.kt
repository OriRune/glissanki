package com.glissanki.ui.navigation

import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.navArgument
import com.glissanki.ui.screens.repertoire.RepertoireScreen
import com.glissanki.ui.screens.repertoire.SongDetailScreen
import com.glissanki.ui.screens.repertoire.SongEditScreen
import com.glissanki.ui.screens.scheduling.SchedulingScreen
import com.glissanki.ui.screens.developer.DeveloperToolsScreen
import com.glissanki.ui.screens.settings.SettingsScreen
import com.glissanki.ui.screens.setlists.SetlistDetailScreen
import com.glissanki.ui.screens.setlists.SetlistListScreen
import com.glissanki.ui.screens.stats.StatsScreen
import com.glissanki.ui.screens.timer.TimerScreen
import com.glissanki.ui.screens.today.TodayScreen

/**
 * Root navigation graph.
 *
 * Start destination is Today (the home screen).
 * Secondary destinations (song add/edit, song detail, session completion, etc.) are
 * declared alongside their parent tab below.
 *
 * All transitions use a slide+fade pair so pushes and pops feel intentional.
 */
@Composable
fun GlissankiNavHost(
    navController: NavHostController,
    snackbarHostState: SnackbarHostState,
    modifier: Modifier = Modifier,
) {
    NavHost(
        navController = navController,
        startDestination = Destinations.TODAY,
        modifier = modifier,
        enterTransition = {
            slideInHorizontally(initialOffsetX = { it / 4 }) + fadeIn()
        },
        exitTransition = {
            slideOutHorizontally(targetOffsetX = { -it / 4 }) + fadeOut()
        },
        popEnterTransition = {
            slideInHorizontally(initialOffsetX = { -it / 4 }) + fadeIn()
        },
        popExitTransition = {
            slideOutHorizontally(targetOffsetX = { it / 4 }) + fadeOut()
        },
    ) {
        composable(Destinations.TODAY) {
            TodayScreen(
                snackbarHostState = snackbarHostState,
                onNavigateToTimerTab = {
                    navController.navigate(Destinations.TIMER) {
                        popUpTo(navController.graph.startDestinationId) { saveState = true }
                        launchSingleTop = true
                        restoreState = true
                    }
                },
            )
        }

        // ── Repertoire tab + secondary screens ────────────────────────────────
        composable(Destinations.REPERTOIRE) {
            RepertoireScreen(
                snackbarHostState = snackbarHostState,
                onAddSong = { navController.navigate(Destinations.songEditRoute()) },
                onSongClick = { id -> navController.navigate(Destinations.songDetailRoute(id)) },
                onOpenSetlists = { navController.navigate(Destinations.SETLISTS) },
            )
        }
        composable(
            route = Destinations.SONG_DETAIL_ROUTE,
            arguments = listOf(
                navArgument(Destinations.SONG_DETAIL_ARG) { type = NavType.StringType },
            ),
        ) {
            val songId = it.arguments?.getString(Destinations.SONG_DETAIL_ARG)!!
            SongDetailScreen(
                snackbarHostState = snackbarHostState,
                onBack = { navController.popBackStack() },
                onEdit = { navController.navigate(Destinations.songEditRoute(songId)) },
            )
        }
        composable(
            route = Destinations.SONG_EDIT_ROUTE,
            arguments = listOf(
                navArgument(Destinations.SONG_EDIT_ARG) {
                    type = NavType.StringType
                    nullable = true
                    defaultValue = null
                },
            ),
        ) {
            SongEditScreen(
                snackbarHostState = snackbarHostState,
                onDone = { navController.popBackStack() },
            )
        }

        // ── Setlists (M35d) ───────────────────────────────────────────────────
        composable(Destinations.SETLISTS) {
            SetlistListScreen(
                snackbarHostState = snackbarHostState,
                onBack = { navController.popBackStack() },
                onSetlistClick = { id -> navController.navigate(Destinations.setlistDetailRoute(id)) },
            )
        }
        composable(
            route = Destinations.SETLIST_DETAIL_ROUTE,
            arguments = listOf(
                navArgument(Destinations.SETLIST_DETAIL_ARG) { type = NavType.StringType },
            ),
        ) {
            SetlistDetailScreen(
                snackbarHostState = snackbarHostState,
                onBack = { navController.popBackStack() },
            )
        }

        composable(Destinations.SCHEDULING) { SchedulingScreen() }
        composable(Destinations.STATS) { StatsScreen() }
        composable(Destinations.TIMER) { TimerScreen(snackbarHostState = snackbarHostState) }
        composable(Destinations.SETTINGS) {
            SettingsScreen(
                onOpenDeveloperTools = {
                    navController.navigate(Destinations.DEVELOPER_TOOLS)
                },
            )
        }

        composable(Destinations.DEVELOPER_TOOLS) {
            DeveloperToolsScreen(onBack = { navController.popBackStack() })
        }
    }
}
