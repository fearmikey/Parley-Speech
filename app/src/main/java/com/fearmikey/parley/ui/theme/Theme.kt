package com.fearmikey.parley.ui.theme

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext

private val Light = lightColorScheme(
    primary = Color(0xFF0F6B6B), onPrimary = Color.White,
    primaryContainer = Color(0xFFA6F0EF), onPrimaryContainer = Color(0xFF002020),
    secondary = Color(0xFF4A6362), onSecondary = Color.White,
    secondaryContainer = Color(0xFFCCE8E6), onSecondaryContainer = Color(0xFF051F1F),
    background = Color(0xFFF7F9FC), surface = Color(0xFFF7F9FC),
    surfaceContainer = Color(0xFFEBEFF2), surfaceContainerHigh = Color(0xFFE4E9EC),
)

private val Dark = darkColorScheme(
    primary = Color(0xFF4FD8D6), onPrimary = Color(0xFF003737),
    primaryContainer = Color(0xFF004F4F), onPrimaryContainer = Color(0xFFA6F0EF),
    secondary = Color(0xFFB0CCCA), onSecondary = Color(0xFF1B3534),
    secondaryContainer = Color(0xFF324B4A), onSecondaryContainer = Color(0xFFCCE8E6),
    background = Color(0xFF101417), surface = Color(0xFF101417),
    surfaceContainer = Color(0xFF1C2124), surfaceContainerHigh = Color(0xFF262B2E),
)

@Composable
fun ParleyTheme(content: @Composable () -> Unit) {
    val dark = isSystemInDarkTheme()
    val ctx = LocalContext.current
    val scheme = when {
        Build.VERSION.SDK_INT >= 31 -> if (dark) dynamicDarkColorScheme(ctx) else dynamicLightColorScheme(ctx)
        dark -> Dark
        else -> Light
    }
    MaterialTheme(colorScheme = scheme, content = content)
}
