package com.example.bookreader

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import com.example.bookreader.ui.AppNavigation
import com.example.bookreader.ui.components.MeoMucLaunchSplash
import com.example.bookreader.ui.theme.BookReaderTheme

class MainActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val container = (application as BookReaderApp).container
        setContent {
            BookReaderTheme {
                MeoMucLaunchSplash {
                    AppNavigation(container)
                }
            }
        }
    }
}
