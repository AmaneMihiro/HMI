package com.example.hmi

import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.ui.graphics.toArgb
import com.example.hmi.ui.DeckScreen
import com.example.hmi.ui.theme.DeckBar
import com.example.hmi.ui.theme.HMITheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(DeckBar.toArgb()),
            navigationBarStyle = SystemBarStyle.light(Color.WHITE, Color.WHITE),
        )
        val link = HmiLink(this)
        setContent {
            HMITheme {
                DeckScreen(link)
            }
        }
    }
}
