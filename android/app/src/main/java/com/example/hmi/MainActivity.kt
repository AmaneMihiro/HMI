package com.example.hmi

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.example.hmi.ui.SmcScreen
import com.example.hmi.ui.theme.HMITheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val link = HmiLink(this)
        setContent {
            HMITheme {
                SmcScreen(link)
            }
        }
    }
}
