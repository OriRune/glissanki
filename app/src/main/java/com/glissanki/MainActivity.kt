package com.glissanki

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.compose.rememberNavController
import com.glissanki.domain.model.Settings
import com.glissanki.domain.model.ThemeMode
import com.glissanki.ui.navigation.GlissankiBottomBar
import com.glissanki.ui.navigation.GlissankiNavHost
import com.glissanki.ui.screens.onboarding.OnboardingScreen
import com.glissanki.ui.theme.GlissankiTheme
import com.glissanki.ui.theme.paletteById
import kotlinx.coroutines.flow.map

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            GlissankiApp()
        }
    }
}

@Composable
fun GlissankiApp() {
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
    val dynamicColor = settings?.dynamicColor ?: false

    GlissankiTheme(darkTheme = darkTheme, palette = palette, dynamicColor = dynamicColor) {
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
                Scaffold(
                    modifier = Modifier.fillMaxSize(),
                    bottomBar = {
                        GlissankiBottomBar(navController = navController)
                    }
                ) { innerPadding ->
                    GlissankiNavHost(
                        navController = navController,
                        modifier = Modifier.padding(innerPadding)
                    )
                }
            }
        }
    }
}
