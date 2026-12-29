package com.terir66.bypasskit.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.terir66.bypasskit.AppController
import com.terir66.bypasskit.Screen
import com.terir66.bypasskit.UiState

@Composable
fun LogScreen(state: UiState) {
    val c = BkTheme.colors
    val scroll = rememberScrollState()
    LaunchedEffect(state.logLines.size) {
        runCatching { scroll.animateScrollTo(scroll.maxValue) }
    }
    Column(Modifier.fillMaxSize()) {
        BackHeader("Журнал", { AppController.setScreen(Screen.Main) }) {
            TextButton(onClick = { AppController.clearLog() }) {
                Text("Очистить", color = c.accent, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            }
        }
        Box(Modifier.fillMaxSize().padding(start = 16.dp, end = 16.dp, bottom = 14.dp, top = 4.dp)) {
            BkCard(modifier = Modifier.fillMaxSize(), padding = 12) {
                Column(Modifier.fillMaxSize().verticalScroll(scroll)) {
                    SelectionContainer {
                        Text(
                            if (state.logLines.isEmpty()) "Журнал пуст" else state.logLines.joinToString("\n"),
                            color = if (state.logLines.isEmpty()) c.text3 else c.text,
                            fontSize = 11.sp, lineHeight = 15.5.sp, fontFamily = FontFamily.Monospace,
                        )
                    }
                }
            }
        }
    }
}
