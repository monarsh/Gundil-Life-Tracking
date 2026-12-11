package com.gundil.lifetracking.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

val Teal = Color(0xFF00897B)
val TealDark = Color(0xFF005B4F)
val Sunset = Color(0xFFFF7043)
val SosRed = Color(0xFFD32F2F)

private val Light = lightColorScheme(
    primary = Teal, onPrimary = Color.White, primaryContainer = Color(0xFFB2DFDB), onPrimaryContainer = TealDark,
    secondary = Sunset, onSecondary = Color.White, error = SosRed,
)
private val Dark = darkColorScheme(
    primary = Color(0xFF4DB6AC), onPrimary = Color(0xFF00332C), primaryContainer = TealDark, onPrimaryContainer = Color(0xFFB2DFDB),
    secondary = Color(0xFFFFAB91), error = Color(0xFFEF9A9A),
)

@Composable
fun GundilTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = if (isSystemInDarkTheme()) Dark else Light, content = content)
}
