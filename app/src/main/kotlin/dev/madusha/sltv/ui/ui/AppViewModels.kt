package dev.madusha.sltv.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewmodel.compose.viewModel
import dev.madusha.sltv.AppContainer


val LocalContainer = staticCompositionLocalOf<AppContainer> { error("AppContainer not provided") }

/** Activity-scoped ViewModel built from the manual DI container. */
@Composable
inline fun <reified VM : ViewModel> appViewModel(crossinline create: (AppContainer) -> VM): VM {
    val container = LocalContainer.current
    return viewModel { create(container) }
}
