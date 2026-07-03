package com.glissanki.ui.util

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.viewmodel.CreationExtras
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.lifecycle.viewmodel.initializer
import com.glissanki.GlissankiApplication

/**
 * Shared `val app = this[APPLICATION_KEY] as GlissankiApplication` boilerplate repeated across
 * every ViewModel's companion-object `Factory` (M30, report §6 — "~15 lines × 11 ViewModels").
 * Each ViewModel keeps its own specific `app.container.*` wiring inline; only the cast/initializer
 * scaffolding is shared.
 */
inline fun <reified VM : ViewModel> glissankiViewModelFactory(
    crossinline create: CreationExtras.(GlissankiApplication) -> VM,
): ViewModelProvider.Factory = viewModelFactory {
    initializer { create(this[APPLICATION_KEY] as GlissankiApplication) }
}

/** [glissankiViewModelFactory] variant for ViewModels that also need a [SavedStateHandle]. */
inline fun <reified VM : ViewModel> glissankiViewModelFactoryWithSavedState(
    crossinline create: CreationExtras.(GlissankiApplication, SavedStateHandle) -> VM,
): ViewModelProvider.Factory = viewModelFactory {
    initializer { create(this[APPLICATION_KEY] as GlissankiApplication, createSavedStateHandle()) }
}
