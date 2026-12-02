package com.oppocam.wear.theme

import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import androidx.wear.compose.material3.ColorScheme
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.dynamicColorScheme

/**
 * Wear OS Material 3 Expressive theme using Pixel Watch system Dynamic Color
 * when available, falling back to Google's dark expressive Wear M3 palette.
 */
@Composable
fun OppoCamWearTheme(
    content: @Composable () -> Unit
) {
    val context = LocalContext.current
    val dynamicScheme = dynamicColorScheme(context)

    MaterialTheme(
        colorScheme = dynamicScheme ?: ColorScheme(),
        content = content
    )
}
