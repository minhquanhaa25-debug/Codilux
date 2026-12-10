package com.example.bookreader.ui

import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.net.Uri
import androidx.compose.animation.core.FastOutLinearInEasing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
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
import com.example.bookreader.mcp.McpAppBridge
import com.example.bookreader.reader.ReaderActivity
import com.example.bookreader.ui.components.MeoMucActions
import com.example.bookreader.ui.components.MeoMucCompanion
import com.example.bookreader.ui.discover.DiscoverRoute
import com.example.bookreader.ui.settings.SettingsRoute

@Composable
fun AppNavigation(container: AppContainer) {
    val navController = rememberNavController()
    val context = LocalContext.current
    // Chia sẻ duy nhất một LibraryViewModel giữa Thư viện và Cài đặt.
    val libraryViewModel: LibraryViewModel = viewModel { LibraryViewModel(container) }

    // MCP tool "open_book" cần mở ReaderActivity từ tiến trình server (IO thread)
    // nên đăng ký một launcher đẩy về main thread.
    DisposableEffect(context) {
        McpAppBridge.openBook = { bookId ->
            Handler(Looper.getMainLooper()).post {
                ReaderActivity.start(context, bookId)
            }
        }
        onDispose { McpAppBridge.openBook = null }
    }

    val meoActions = remember(navController) {
        MeoMucActions(
            openHome = {
                navController.navigate("home") {
                    popUpTo("home") { inclusive = false }
                    launchSingleTop = true
                }
            },
            openLibrary = {
                navController.navigate("home") {
                    popUpTo("home") { inclusive = false }
                    launchSingleTop = true
                }
            },
            openStore = {
                navController.navigate("home") {
                    popUpTo("home") { inclusive = false }
                    launchSingleTop = true
                }
            },
            openSettings = {
                navController.navigate("settings") { launchSingleTop = true }
            },
            openDiscover = { query ->
                navController.navigate("discover?q=${Uri.encode(query)}") {
                    launchSingleTop = true
                }
            }
        )
    }

    MeoMucCompanion(
        container = container,
        actions = meoActions,
        modifier = Modifier.fillMaxSize()
    ) {
    NavHost(
        navController = navController,
        startDestination = "home",
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
        // Chuyển màn có hướng theo thứ tự tab (Trang chủ -> Tìm kiếm -> Cài đặt):
        // màn mới trượt nhẹ (1/6 bề ngang) + mờ dần vào, màn cũ trượt ngược ít
        // hơn — đủ "đẩy" thị giác nhưng không lộ khựng khi dựng nội dung nặng lần đầu.
        enterTransition = {
            val forward = routeOrder(targetState.destination.route) >=
                routeOrder(initialState.destination.route)
            slideInHorizontally(
                animationSpec = tween(360, easing = FastOutSlowInEasing),
                initialOffsetX = { if (forward) it / 6 else -it / 6 }
            ) + fadeIn(animationSpec = tween(320, easing = FastOutSlowInEasing))
        },
        exitTransition = {
            val forward = routeOrder(targetState.destination.route) >=
                routeOrder(initialState.destination.route)
            slideOutHorizontally(
                animationSpec = tween(280, easing = FastOutSlowInEasing),
                targetOffsetX = { if (forward) -it / 8 else it / 8 }
            ) + fadeOut(animationSpec = tween(240, easing = FastOutLinearInEasing))
        },
        popEnterTransition = {
            val forward = routeOrder(targetState.destination.route) >=
                routeOrder(initialState.destination.route)
            slideInHorizontally(
                animationSpec = tween(340, easing = FastOutSlowInEasing),
                initialOffsetX = { if (forward) it / 6 else -it / 9 }
            ) + fadeIn(animationSpec = tween(300, easing = FastOutSlowInEasing))
        },
        popExitTransition = {
            val forward = routeOrder(targetState.destination.route) >=
                routeOrder(initialState.destination.route)
            slideOutHorizontally(
                animationSpec = tween(260, easing = FastOutSlowInEasing),
                targetOffsetX = { if (forward) -it / 8 else it / 6 }
            ) + fadeOut(animationSpec = tween(220, easing = FastOutLinearInEasing))
        }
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
}

/** Thứ tự logic của các tab chính để chuyển cảnh trượt đúng hướng tiến/lùi. */
private fun routeOrder(route: String?): Int = when (route?.substringBefore('?')) {
    "discover" -> 1
    "settings" -> 2
    else -> 0
}

private fun openOnlineBook(context: Context, item: OnlineBookItem) {
    val url = item.officialUrl
        ?: item.webUrl
        ?: ("https://openlibrary.org/search?q=" + Uri.encode(item.title))
    runCatching {
        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
    }
}
