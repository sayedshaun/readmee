package com.readmee.app.ui

import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.readmee.app.di.AppContainer
import com.readmee.app.ui.library.LibraryScreen
import com.readmee.app.ui.library.LibraryViewModel
import com.readmee.app.ui.player.PlayerScreen
import com.readmee.app.ui.player.PlayerViewModel
import com.readmee.app.ui.settings.SettingsScreen
import com.readmee.app.ui.settings.SettingsViewModel

private object Routes {
    const val LIBRARY = "library"
    const val SETTINGS = "settings"
    const val PLAYER = "player/{bookId}"
    fun player(bookId: String) = "player/$bookId"
}

@Composable
fun ReadMeeNavHost(
    container: AppContainer,
    onPickPdf: () -> Unit,
    pendingBook: String?,
    onPendingBookConsumed: () -> Unit,
) {
    val nav = rememberNavController()

    fun openPlayer(bookId: String) {
        nav.navigate(Routes.player(bookId)) {
            popUpTo(Routes.LIBRARY)
            launchSingleTop = true
        }
    }

    LaunchedEffect(pendingBook) {
        pendingBook?.let {
            openPlayer(it)
            onPendingBookConsumed()
        }
    }

    NavHost(
        navController = nav,
        startDestination = Routes.LIBRARY,
        enterTransition = { fadeIn(tween(220)) },
        exitTransition = { fadeOut(tween(180)) },
    ) {
        composable(Routes.LIBRARY) {
            val vm: LibraryViewModel = viewModel(factory = LibraryViewModel.factory(container))
            LibraryScreen(
                viewModel = vm,
                onAddPdf = onPickPdf,
                onOpenBook = ::openPlayer,
                onOpenSettings = { nav.navigate(Routes.SETTINGS) { launchSingleTop = true } },
            )
        }
        composable(
            Routes.SETTINGS,
            enterTransition = { slideInHorizontally(tween(300)) { it / 3 } + fadeIn(tween(300)) },
            popExitTransition = { slideOutHorizontally(tween(250)) { it / 3 } + fadeOut(tween(200)) },
        ) {
            val vm: SettingsViewModel = viewModel(factory = SettingsViewModel.factory(container))
            SettingsScreen(vm, onBack = { nav.popBackStack() })
        }
        composable(
            Routes.PLAYER,
            arguments = listOf(navArgument("bookId") { type = NavType.StringType }),
            enterTransition = { slideInVertically(tween(340)) { it / 4 } + fadeIn(tween(300)) },
            popExitTransition = { slideOutVertically(tween(280)) { it / 4 } + fadeOut(tween(240)) },
        ) { entry ->
            val bookId = entry.arguments?.getString("bookId") ?: return@composable
            val vm: PlayerViewModel = viewModel(key = bookId, factory = PlayerViewModel.factory(bookId, container))
            PlayerScreen(vm, onBack = { nav.popBackStack() })
        }
    }
}
