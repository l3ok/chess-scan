package za.chessscan.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import za.chessscan.AppController
import za.chessscan.EditorState
import za.chessscan.chess.*

@Composable
fun EditorScreen(e: EditorState, c: AppController) {
    val probe = Position(e.board.toIntArray(), e.whiteToMove, 0, -1)
    val possible = PositionValidator.possibleCastling(probe)
    Surface(Modifier.fillMaxSize()) {
        Column(
            Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().verticalScroll(rememberScrollState()).padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = c::editorCancel) { Text("Cancel") }
                Text("Edit position", style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
                Button(onClick = { c.editorApply() }, enabled = e.errors.isEmpty()) { Text("Analyse") }
            }
            if (e.fromPhoto) {
                Surface(color = MaterialTheme.colorScheme.secondaryContainer, shape = RoundedCornerShape(8.dp)) {
                    Text(
                        "Check this against your board before analysing. Recognition from a photo is best-effort" +
                            (if (e.suspect.isNotEmpty()) " — yellow squares are the ones it was least sure about" else "") +
                            ". Tap a piece, then another square, to move it; or pick a piece below and tap a square to place it (tap it again to remove).",
                        Modifier.padding(10.dp), style = MaterialTheme.typography.bodySmall,
                    )
                }
            }
            BoardView(
                board = e.board, flipped = e.flipped, suspect = e.suspect, selected = e.moveFrom.takeIf { it >= 0 },
                modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(4.dp)), onTap = c::editorTap,
            )
            // piece palette
            for (white in listOf(true, false)) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    for (t in listOf(KING, QUEEN, ROOK, BISHOP, KNIGHT, PAWN)) {
                        val p = makePiece(t, white)
                        Image(
                            painterResource(pieceDrawable(p)), contentDescription = null,
                            modifier = Modifier.size(46.dp).clip(RoundedCornerShape(8.dp))
                                .background(if (e.tool == p) MaterialTheme.colorScheme.primary.copy(alpha = 0.35f) else MaterialTheme.colorScheme.surfaceVariant)
                                .border(if (e.tool == p) 2.dp else 0.dp, MaterialTheme.colorScheme.primary, RoundedCornerShape(8.dp))
                                .clickable { c.editorSelectTool(p) },
                        )
                    }
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                FilterChip(selected = e.tool == 0, onClick = { c.editorSelectTool(0) }, label = { Text("Eraser") })
                Spacer(Modifier.weight(1f))
                TextButton(onClick = c::editorFlip) { Text("Flip") }
                TextButton(onClick = c::editorClear) { Text("Clear") }
                TextButton(onClick = c::editorStartPosition) { Text("Start position") }
            }
            Text("Next to move", style = MaterialTheme.typography.labelLarge)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(selected = e.whiteToMove, onClick = { c.editorSetTurn(true) }, label = { Text("White") })
                FilterChip(selected = !e.whiteToMove, onClick = { c.editorSetTurn(false) }, label = { Text("Black") })
            }
            Text("Castling still allowed", style = MaterialTheme.typography.labelLarge)
            for (white in listOf(true, false)) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    val short = if (white) CASTLE_WK else CASTLE_BK
                    val long = if (white) CASTLE_WQ else CASTLE_BQ
                    val side = if (white) "White" else "Black"
                    for ((bit, label) in listOf(short to "$side O-O", long to "$side O-O-O")) {
                        val ok = possible and bit != 0
                        MiniToggle(label, selected = ok && e.castling and bit != 0, enabled = ok, modifier = Modifier.weight(1f)) { c.editorToggleCastle(bit) }
                    }
                }
            }
            Text("En passant: file of the pawn that just moved two squares (optional)", style = MaterialTheme.typography.labelLarge)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                for (f in 0..7) MiniToggle("${'a' + f}", selected = e.epFile == f, enabled = true, modifier = Modifier.weight(1f)) { c.editorSetEp(f) }
            }
            e.errors.forEach { Text("• $it", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium) }
        }
    }
}

@Composable
private fun MiniToggle(text: String, selected: Boolean, enabled: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Surface(
        shape = RoundedCornerShape(8.dp),
        color = if (selected) scheme.primary else scheme.surfaceVariant,
        contentColor = if (selected) scheme.onPrimary else scheme.onSurface.copy(alpha = if (enabled) 1f else 0.38f),
        modifier = modifier.height(38.dp).clickable(enabled = enabled, onClick = onClick),
    ) { Box(contentAlignment = Alignment.Center) { Text(text, maxLines = 1, style = MaterialTheme.typography.labelLarge) } }
}
