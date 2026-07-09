package com.glissanki.ui.navigation

import androidx.annotation.StringRes
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.automirrored.filled.ShowChart
import androidx.compose.material.icons.automirrored.outlined.ShowChart
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material.icons.outlined.DateRange
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.MusicNote
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Timer
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.navigation.NavHostController
import androidx.navigation.compose.currentBackStackEntryAsState
import com.glissanki.R

private data class BottomNavItem(
    val route: String,
    @StringRes val labelRes: Int,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector,
)

private val bottomNavItems = listOf(
    BottomNavItem(
        route = Destinations.TODAY,
        labelRes = R.string.nav_today,
        selectedIcon = Icons.Filled.Home,
        unselectedIcon = Icons.Outlined.Home,
    ),
    BottomNavItem(
        route = Destinations.REPERTOIRE,
        labelRes = R.string.nav_repertoire,
        selectedIcon = Icons.Filled.MusicNote,
        unselectedIcon = Icons.Outlined.MusicNote,
    ),
    BottomNavItem(
        route = Destinations.SCHEDULING,
        labelRes = R.string.nav_schedule,
        selectedIcon = Icons.Filled.DateRange,
        unselectedIcon = Icons.Outlined.DateRange,
    ),
    BottomNavItem(
        route = Destinations.STATS,
        labelRes = R.string.nav_stats,
        selectedIcon = Icons.AutoMirrored.Filled.ShowChart,
        unselectedIcon = Icons.AutoMirrored.Outlined.ShowChart,
    ),
    BottomNavItem(
        route = Destinations.TIMER,
        labelRes = R.string.nav_timer,
        selectedIcon = Icons.Filled.Timer,
        unselectedIcon = Icons.Outlined.Timer,
    ),
    BottomNavItem(
        route = Destinations.SETTINGS,
        labelRes = R.string.nav_settings,
        selectedIcon = Icons.Filled.Settings,
        unselectedIcon = Icons.Outlined.Settings,
    ),
)

/**
 * Material 3 NavigationBar with six Glissanki tabs.
 *
 * The bar is hidden on secondary screens (song add/edit, song detail, etc.) — any route
 * not in [Destinations.topLevelRoutes]. While the route is unknown (null, initial frame),
 * the bar is shown so the first meaningful frame is never barless on a tab screen.
 *
 * Tab navigation uses single-top + state-restore so the back-stack stays shallow.
 */
@Composable
fun GlissankiBottomBar(navController: NavHostController) {
    val navBackStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = navBackStackEntry?.destination?.route

    // Hide on secondary (non-tab) routes; keep visible while route is still resolving.
    if (currentRoute != null && currentRoute !in Destinations.topLevelRoutes) return

    NavigationBar {
        bottomNavItems.forEach { item ->
            val selected = currentRoute == item.route
            val label = stringResource(item.labelRes)
            NavigationBarItem(
                selected = selected,
                onClick = {
                    navController.navigate(item.route) {
                        // Pop to the start destination to keep the back-stack shallow.
                        popUpTo(navController.graph.startDestinationId) {
                            saveState = true
                        }
                        launchSingleTop = true
                        restoreState = true
                    }
                },
                icon = {
                    Icon(
                        imageVector = if (selected) item.selectedIcon else item.unselectedIcon,
                        // Null: the label Text below already supplies the accessible name —
                        // a non-null description here caused TalkBack to announce it twice.
                        contentDescription = null,
                    )
                },
                label = { Text(label) },
            )
        }
    }
}
