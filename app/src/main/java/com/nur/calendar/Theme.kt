package com.nur.calendar

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

val Rose = Color(0xFFD81B60)
val RoseLight = Color(0xFFFFD9E3)
val Teal = Color(0xFF00897B)
val TealLight = Color(0xFFB2DFDB)
val Ink = Color(0xFF3E001D)
val RamadanGold = Color(0xFFFFE7A0)

private val LightColors = lightColorScheme(
    primary = Rose,
    onPrimary = Color.White,
    primaryContainer = RoseLight,
    onPrimaryContainer = Ink,
    secondary = Teal,
    background = Color(0xFFFFF8F9),
    surface = Color(0xFFFFF8F9),
    surfaceVariant = Color(0xFFF6DDE3),
    onSurface = Color(0xFF201A1B),
    onBackground = Color(0xFF201A1B)
)

@Composable
fun NurTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = LightColors, content = content)
}
