package com.example.bookreader.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import com.example.bookreader.AppContainer
import com.example.bookreader.reader.ReaderActivity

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
                onBookClick = { bookId -> ReaderActivity.start(context, bookId) }
            )
        }
    }
}
