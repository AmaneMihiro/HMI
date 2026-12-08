package com.example.hmi.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val DeckColors = lightColorScheme(
    primary = DeckInk,
    onPrimary = Color.White,
    background = DeckBg,
    onBackground = DeckInk,
    surface = DeckBg,
    onSurface = DeckInk,
    error = DeckAlarm,
)

@Composable
fun HMITheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = DeckColors,
        typography = Typography,
        content = content,
    )
}
