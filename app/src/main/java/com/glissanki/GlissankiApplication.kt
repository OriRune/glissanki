package com.glissanki

import android.app.Application
import com.glissanki.di.AppContainer

/**
 * Application class for Glissanki.
 *
 * Exposes [container], the manual DI container holding application-scoped singletons
 * (repositories, database, etc.). ViewModels obtain their dependencies from here via
 * the [androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.APPLICATION_KEY]
 * factory pattern.
 */
class GlissankiApplication : Application() {

    val container: AppContainer by lazy { AppContainer(this) }
}
