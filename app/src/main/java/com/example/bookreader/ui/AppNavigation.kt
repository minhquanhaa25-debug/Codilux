package com.example.bookreader.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.animation.core.FastOutLinearInEasing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.example.bookreader.AppContainer
import com.example.bookreader.data.OnlineBookItem
import com.example.bookreader.reader.ReaderActivity
import com.example.bookreader.ui.discover.DiscoverRoute
import com.example.bookreader.ui.settings.SettingsRoute

@Composable
fun AppNavigation(container: AppContainer) {
    val navController = rememberNavController()
    val context = LocalContext.current
    // Chia sẻ duy nhất một LibraryViewModel giữa Thư viện và Cài đặt.
    val libraryViewModel: LibraryViewModel = viewModel { LibraryViewModel(container) }

    NavHost(
        navController = navController,
        startDestination = "home",
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
        // Fade thuần, không trượt: nội dung hai màn này khá nặng lúc dựng lần
        // đầu, trượt sẽ lộ khựng từng khung; alpha thì mắt gần như không thấy.
        enterTransition = { fadeIn(tween(260, easing = FastOutSlowInEasing)) },
        exitTransition = { fadeOut(tween(200, easing = FastOutLinearInEasing)) },
        popEnterTransition = { fadeIn(tween(220, easing = FastOutSlowInEasing)) },
        popExitTransition = { fadeOut(tween(180, easing = FastOutLinearInEasing)) }
    ) {
        composable("home") {
            LibraryRoute(
                container = container,
                viewModel = libraryViewModel,
                onBookClick = { bookId -> ReaderActivity.start(context, bookId) },
                onNavigateDiscover = { query ->
                    navController.navigate("discover?q=${Uri.encode(query)}")
                },
                onNavigateSettings = {
                    navController.navigate("settings")
                }
            )
        }
        composable(
            route = "discover?q={q}",
            arguments = listOf(
                navArgument("q") {
                    type = NavType.StringType
                    defaultValue = ""
                }
            )
        ) { entry ->
            val initialQuery = entry.arguments?.getString("q").orEmpty()
            DiscoverRoute(
                container = container,
                initialQuery = initialQuery,
                onBack = { navController.popBackStack() },
                onOpenBook = { bookId -> ReaderActivity.start(context, bookId) },
                onOpenWeb = { item -> openOnlineBook(context, item) }
            )
        }
        composable("settings") {
            SettingsRoute(
                container = container,
                libraryViewModel = libraryViewModel,
                onBack = { navController.popBackStack() }
            )
        }
    }
}

private fun openOnlineBook(context: Context, item: OnlineBookItem) {
    val url = item.officialUrl
        ?: item.webUrl
        ?: ("https://openlibrary.org/search?q=" + Uri.encode(item.title))
    runCatching {
        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
    }
}
