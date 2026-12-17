package za.chessscan.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

val BoardLight = Color(0xFFEEEED2)
val BoardDark = Color(0xFF769656)
val LastMoveTint = Color(0x66F6F669)
val SelectedTint = Color(0x99F6F669)
val SuspectTint = Color(0x99FFC107)
val CheckTint = Color(0xCCE53935)

/** Colours of the five suggested moves, best first: used for arrows, badges and list rows. */
val LineColors = listOf(
    Color(0xFF2E9E4F), Color(0xFF2F80ED), Color(0xFFF2994A), Color(0xFF9B51E0), Color(0xFFE0457B),
)

private val Light = lightColorScheme(
    primary = Color(0xFF2E6B3A), onPrimary = Color.White, secondary = Color(0xFF52634F),
    background = Color(0xFFF6F7F2), surface = Color(0xFFF6F7F2), surfaceVariant = Color(0xFFE1E8DC),
)
private val Dark = darkColorScheme(
    primary = Color(0xFF8FD39A), onPrimary = Color(0xFF00390F), secondary = Color(0xFFB8CCB1),
    background = Color(0xFF151A15), surface = Color(0xFF151A15), surfaceVariant = Color(0xFF2B352B),
)

@Composable
fun ChessTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = if (isSystemInDarkTheme()) Dark else Light, content = content)
}
