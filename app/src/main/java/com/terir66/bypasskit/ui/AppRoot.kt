package com.terir66.bypasskit.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.terir66.bypasskit.AppController
import com.terir66.bypasskit.Screen

@Composable
fun AppRoot() {
    val state by AppController.state.collectAsStateWithLifecycle()
    BypassKitTheme(dark = state.theme == "dark") {
        val c = BkTheme.colors
        BackHandler(enabled = state.screen != Screen.Main) {
            AppController.setScreen(Screen.Main)
        }
        Surface(modifier = Modifier.fillMaxSize(), color = c.bg) {
            Box(
                Modifier.fillMaxSize().background(c.bg)
                    .windowInsetsPadding(WindowInsets.systemBars),
            ) {
                when (state.screen) {
                    Screen.Main -> MainScreen(state)
                    Screen.Settings -> SettingsScreen(state)
                    Screen.Log -> LogScreen(state)
                }
            }
        }
    }
}
