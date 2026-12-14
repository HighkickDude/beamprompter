package com.beamprompter.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

object BeamColors {
    val Primary = Color(0xFFFB7185)        // rose, matches the app icon
    val OnPrimary = Color(0xFF4C0519)
    val Tonal = Color(0xFF3A2C30)
    val OnTonal = Color(0xFFFFD9DE)
    val ActiveWord = Color(0xFF38BDF8)
    val SpokenText = Color(0xFF555555)
    val Ready = Color(0xFF4ADE80)
    val Warn = Color(0xFFFBBF24)
    val Error = Color(0xFFF87171)
    val EyeLine = Color(0xFFEF4444)
    val Go = Color(0xFF22C55E)
    val Stop = Color(0xFFEF4444)
    val HudPanel = Color(0xE618181B)
}

private val BeamColorScheme = darkColorScheme(
    primary = BeamColors.Primary,
    onPrimary = BeamColors.OnPrimary,
    secondaryContainer = BeamColors.Tonal,
    onSecondaryContainer = BeamColors.OnTonal
)

@Composable
fun BeamPrompterTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = BeamColorScheme, content = content)
}
