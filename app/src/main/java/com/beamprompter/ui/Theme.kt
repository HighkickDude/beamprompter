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
    val Ready = Color(0xFF4ADE80)
    val Warn = Color(0xFFFBBF24)
    val Error = Color(0xFFF87171)
    val EyeLine = Color(0xFFEF4444)
    val Go = Color(0xFF22C55E)
    val Stop = Color(0xFFEF4444)
    val HudPanel = Color(0xE618181B)
    val Panel = Color(0xFF141416)
    val PanelRaised = Color(0xFF1E1E22)
    val Selected = Color(0xFF3A2C30)
    val Label = Color(0xFFA1A1AA)
    val Divider = Color(0xFF2A2A2E)
}

/** Preset colors offered in Settings. Kept to ones that read well through beamsplitter glass. */
object ColorPresets {
    val text = listOf(0xFFFFFFFF, 0xFFFDF6E3, 0xFFFDE047, 0xFF86EFAC, 0xFF67E8F9, 0xFFFDA4AF)
    val background = listOf(0xFF000000, 0xFF18181B, 0xFF0B1A33, 0xFF1A0B0B)
    val eyeLine = listOf(0xFFEF4444, 0xFFFBBF24, 0xFF4ADE80, 0xFF38BDF8, 0xFFFFFFFF, 0xFFC084FC)
    val cue = listOf(0xFFFBBF24, 0xFFC084FC, 0xFF4ADE80, 0xFF67E8F9, 0xFFFB7185, 0xFF9CA3AF)
    val highlight = listOf(0xFF38BDF8, 0xFFFBBF24, 0xFF4ADE80, 0xFFFB7185, 0xFFC084FC, 0xFFFFFFFF)
}

private val BeamColorScheme = darkColorScheme(
    primary = BeamColors.Primary,
    onPrimary = BeamColors.OnPrimary,
    secondaryContainer = BeamColors.Tonal,
    onSecondaryContainer = BeamColors.OnTonal,
    background = Color.Black,
    surface = BeamColors.Panel,
    surfaceContainer = BeamColors.PanelRaised,
    surfaceContainerHigh = BeamColors.PanelRaised
)

@Composable
fun BeamPrompterTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = BeamColorScheme, content = content)
}
