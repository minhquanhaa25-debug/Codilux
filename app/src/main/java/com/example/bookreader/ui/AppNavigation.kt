package com.example.bookreader.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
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

    NavHost(
        navController = navController,
        startDestination = "home"
    ) {
        composable("home") {
            LibraryRoute(
                container = container,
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
                onBack = { navController.popBackStack() }
            )
        }
    }
}

private fun openOnlineBook(context: Context, item: OnlineBookItem) {
    val url = item.webUrl
        ?: ("https://openlibrary.org/search?q=" + Uri.encode(item.title))
    context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
}
