package com.example.hmi.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val LightColorScheme = lightColorScheme(
    primary = HmiBlue,
    onPrimary = Color.White,
    secondary = HmiGreen,
    background = HmiBg,
    surface = HmiCard,
    onBackground = HmiInk,
    onSurface = HmiInk,
    error = HmiAlarm,
)

@Composable
fun HMITheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = LightColorScheme,
        typography = Typography,
        content = content,
    )
}
