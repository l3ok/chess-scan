package za.chessscan.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import za.chessscan.Palette
import za.chessscan.ThemeMode

class BoardColors(val light: Color, val dark: Color)

val LocalBoardColors = staticCompositionLocalOf { BoardColors(Color(0xFFEEEED2), Color(0xFF769656)) }

val LastMoveTint = Color(0x66F6F669)
val SelectedTint = Color(0x99F6F669)
val SuspectTint = Color(0x99FFC107)
val CheckTint = Color(0xCCE53935)

/** Colours of the five suggested moves, best first: used for arrows, badges and list rows. */
val LineColors = listOf(
    Color(0xFF2E9E4F), Color(0xFF2F80ED), Color(0xFFF2994A), Color(0xFF9B51E0), Color(0xFFE0457B),
)

private class Look(
    val board: BoardColors,
    val light: ColorScheme, val dark: ColorScheme,
)

private fun look(
    boardLight: Long, boardDark: Long,
    lp: Long, lSec: Long, lBg: Long, lVar: Long,
    dp: Long, dOn: Long, dSec: Long, dBg: Long, dVar: Long,
) = Look(
    BoardColors(Color(boardLight), Color(boardDark)),
    lightColorScheme(primary = Color(lp), onPrimary = Color.White, secondary = Color(lSec), background = Color(lBg), surface = Color(lBg), surfaceVariant = Color(lVar), secondaryContainer = Color(lVar),
        primaryContainer = androidx.compose.ui.graphics.lerp(Color(boardDark), Color.White, 0.55f), onPrimaryContainer = Color(0xFF1B1B1B)),
    darkColorScheme(primary = Color(dp), onPrimary = Color(dOn), secondary = Color(dSec), background = Color(dBg), surface = Color(dBg), surfaceVariant = Color(dVar), secondaryContainer = Color(dVar), onSecondaryContainer = Color(dSec),
        primaryContainer = androidx.compose.ui.graphics.lerp(Color(boardDark), Color.Black, 0.45f), onPrimaryContainer = Color.White),
)

private val Looks = mapOf(
    Palette.GREEN to look(0xFFEEEED2, 0xFF769656, 0xFF2E6B3A, 0xFF52634F, 0xFFF6F7F2, 0xFFE1E8DC, 0xFF8FD39A, 0xFF00390F, 0xFFB8CCB1, 0xFF151A15, 0xFF2B352B),
    Palette.BLUE to look(0xFFDEE3E6, 0xFF8CA2AD, 0xFF2B5C8A, 0xFF4F606E, 0xFFF3F6F9, 0xFFDDE5EC, 0xFF9CC8F2, 0xFF00315A, 0xFFB5C6D4, 0xFF11171D, 0xFF27323C),
    Palette.WOOD to look(0xFFF0D9B5, 0xFFB58863, 0xFF8B4A1F, 0xFF6B5A48, 0xFFFAF5EE, 0xFFEADFD0, 0xFFE8B48A, 0xFF4A2100, 0xFFD2C0AB, 0xFF1C1612, 0xFF372D25),
    Palette.PURPLE to look(0xFFE8E0F0, 0xFF8E75B2, 0xFF5B3F8C, 0xFF63597A, 0xFFF8F6FB, 0xFFE6E0EF, 0xFFCDB5F5, 0xFF2F1560, 0xFFCBC2DC, 0xFF17141C, 0xFF2D2837),
    Palette.MONO to look(0xFFE6E6E6, 0xFF8A8A8A, 0xFF303030, 0xFF5A5A5A, 0xFFF6F6F6, 0xFFE2E2E2, 0xFFD0D0D0, 0xFF1E1E1E, 0xFFBDBDBD, 0xFF121212, 0xFF2A2A2A),
)

@Composable
fun ChessTheme(mode: ThemeMode = ThemeMode.SYSTEM, palette: Palette = Palette.GREEN, content: @Composable () -> Unit) {
    val dark = when (mode) { ThemeMode.SYSTEM -> isSystemInDarkTheme(); ThemeMode.LIGHT -> false; ThemeMode.DARK -> true }
    val l = Looks.getValue(palette)
    CompositionLocalProvider(LocalBoardColors provides l.board) {
        MaterialTheme(colorScheme = if (dark) l.dark else l.light, content = content)
    }
}
