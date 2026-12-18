package za.chessscan.ui

import android.graphics.Paint
import android.graphics.Typeface
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.imageResource
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import za.chessscan.R
import za.chessscan.chess.*

data class BoardArrow(val from: Int, val to: Int, val color: Color, val label: String)

private val pieceRes = mapOf(
    makePiece(KING, true) to R.drawable.piece_wk, makePiece(QUEEN, true) to R.drawable.piece_wq,
    makePiece(ROOK, true) to R.drawable.piece_wr, makePiece(BISHOP, true) to R.drawable.piece_wb,
    makePiece(KNIGHT, true) to R.drawable.piece_wn, makePiece(PAWN, true) to R.drawable.piece_wp,
    makePiece(KING, false) to R.drawable.piece_bk, makePiece(QUEEN, false) to R.drawable.piece_bq,
    makePiece(ROOK, false) to R.drawable.piece_br, makePiece(BISHOP, false) to R.drawable.piece_bb,
    makePiece(KNIGHT, false) to R.drawable.piece_bn, makePiece(PAWN, false) to R.drawable.piece_bp,
)

@Composable
fun rememberPieceImages(): Map<Int, ImageBitmap> {
    val out = HashMap<Int, ImageBitmap>()
    for ((piece, res) in pieceRes) out[piece] = ImageBitmap.imageResource(res)
    return out
}

fun pieceDrawable(piece: Int): Int = pieceRes.getValue(piece)

/** Display column/row (0 = top-left) of a square for the given orientation. */
private fun displayCol(sq: Int, flipped: Boolean) = if (flipped) 7 - file(sq) else file(sq)
private fun displayRow(sq: Int, flipped: Boolean) = if (flipped) rank(sq) else 7 - rank(sq)

@Composable
fun BoardView(
    board: List<Int>,
    flipped: Boolean,
    modifier: Modifier = Modifier,
    lastMove: Move? = null,
    selected: Int? = null,
    targets: Set<Int> = emptySet(),
    checkSquare: Int = -1,
    suspect: Set<Int> = emptySet(),
    arrows: List<BoardArrow> = emptyList(),
    onTap: (Int) -> Unit = {},
) {
    val images = rememberPieceImages()
    val boardColors = LocalBoardColors.current
    val BoardLight = boardColors.light
    val BoardDark = boardColors.dark
    val label = remember { Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Typeface.DEFAULT_BOLD } }
    Canvas(
        modifier
            .aspectRatio(1f)
            .pointerInput(flipped) {
                detectTapGestures { o ->
                    val cell = size.width / 8f
                    val col = (o.x / cell).toInt().coerceIn(0, 7)
                    val row = (o.y / cell).toInt().coerceIn(0, 7)
                    val f = if (flipped) 7 - col else col
                    val r = if (flipped) row else 7 - row
                    onTap(square(f, r))
                }
            },
    ) {
        val cell = size.width / 8f
        fun topLeft(sq: Int) = Offset(displayCol(sq, flipped) * cell, displayRow(sq, flipped) * cell)
        fun center(sq: Int) = topLeft(sq) + Offset(cell / 2, cell / 2)

        for (sq in 0 until 64) {
            val light = (file(sq) + rank(sq)) % 2 == 1
            drawRect(if (light) BoardLight else BoardDark, topLeft(sq), Size(cell, cell))
        }
        lastMove?.let { m ->
            drawRect(LastMoveTint, topLeft(m.from), Size(cell, cell)); drawRect(LastMoveTint, topLeft(m.to), Size(cell, cell))
        }
        for (sq in suspect) drawRect(SuspectTint, topLeft(sq), Size(cell, cell))
        if (checkSquare >= 0) drawCircle(CheckTint, cell * 0.55f, center(checkSquare))
        selected?.let { drawRect(SelectedTint, topLeft(it), Size(cell, cell)) }

        // coordinates
        drawIntoCanvas { c ->
            label.textSize = cell * 0.2f
            for (i in 0..7) {
                val bottomSq = if (flipped) square(7 - i, 7) else square(i, 0)
                label.color = (if ((file(bottomSq) + rank(bottomSq)) % 2 == 1) BoardDark else BoardLight).toArgb()
                val tl = topLeft(bottomSq)
                c.nativeCanvas.drawText("${'a' + file(bottomSq)}", tl.x + cell * 0.82f, tl.y + cell * 0.95f, label)
                val sideSq = if (flipped) square(7, i) else square(0, 7 - i)
                label.color = (if ((file(sideSq) + rank(sideSq)) % 2 == 1) BoardDark else BoardLight).toArgb()
                val tl2 = topLeft(sideSq)
                c.nativeCanvas.drawText("${'1' + rank(sideSq)}", tl2.x + cell * 0.04f, tl2.y + cell * 0.22f, label)
            }
        }

        for (sq in 0 until 64) {
            val p = board[sq]
            if (p == EMPTY) continue
            val img = images[p] ?: continue
            val tl = topLeft(sq)
            drawImage(
                img, srcOffset = IntOffset.Zero, srcSize = IntSize(img.width, img.height),
                dstOffset = IntOffset(tl.x.toInt(), tl.y.toInt()), dstSize = IntSize(cell.toInt() + 1, cell.toInt() + 1),
                filterQuality = FilterQuality.High,
            )
        }
        for (sq in targets) {
            if (board[sq] == EMPTY) drawCircle(Color(0x66000000), cell * 0.16f, center(sq))
            else drawCircle(Color(0x66000000), cell * 0.46f, center(sq), style = androidx.compose.ui.graphics.drawscope.Stroke(cell * 0.08f))
        }
        for (a in arrows.reversed()) drawArrow(a, ::center, cell, label)
    }
}

private fun DrawScope.drawArrow(a: BoardArrow, center: (Int) -> Offset, cell: Float, label: Paint) {
    val from = center(a.from)
    val to = center(a.to)
    val dx = to.x - from.x
    val dy = to.y - from.y
    val len = kotlin.math.sqrt(dx * dx + dy * dy)
    if (len < 1f) return
    val ux = dx / len
    val uy = dy / len
    val nx = -uy
    val ny = ux
    val shaft = cell * 0.075f
    val head = cell * 0.2f
    val headLen = cell * 0.36f
    val start = Offset(from.x + ux * cell * 0.22f, from.y + uy * cell * 0.22f)
    val tip = Offset(to.x - ux * cell * 0.12f, to.y - uy * cell * 0.12f)
    val neck = Offset(tip.x - ux * headLen, tip.y - uy * headLen)
    val color = a.color.copy(alpha = 0.85f)
    val path = Path().apply {
        moveTo(start.x + nx * shaft, start.y + ny * shaft)
        lineTo(neck.x + nx * shaft, neck.y + ny * shaft)
        lineTo(neck.x + nx * head, neck.y + ny * head)
        lineTo(tip.x, tip.y)
        lineTo(neck.x - nx * head, neck.y - ny * head)
        lineTo(neck.x - nx * shaft, neck.y - ny * shaft)
        lineTo(start.x - nx * shaft, start.y - ny * shaft)
        close()
    }
    drawPath(path, color)
    // numbered badge on the shaft just behind the arrow head
    val badge = Offset(neck.x - ux * cell * 0.02f, neck.y - uy * cell * 0.02f)
    drawCircle(Color.White, cell * 0.17f, badge)
    drawCircle(a.color, cell * 0.145f, badge)
    drawIntoCanvas { c ->
        label.color = android.graphics.Color.WHITE
        label.textSize = cell * 0.2f
        label.textAlign = Paint.Align.CENTER
        c.nativeCanvas.drawText(a.label, badge.x, badge.y + cell * 0.07f, label)
        label.textAlign = Paint.Align.LEFT
    }
}
