package com.fearmikey.parley.ui

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.fearmikey.parley.ui.theme.ParleyTheme

/** Setup screen; also opened from the system TTS, recognizer and keyboard settings gears. */
class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        setContent { ParleyTheme { SetupScreen() } }
    }
}
