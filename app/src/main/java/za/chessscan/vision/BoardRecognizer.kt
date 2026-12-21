package za.chessscan.vision

import za.chessscan.chess.*
import kotlin.math.exp

class Recognition(
    /** Piece codes indexed by chess square (a1 = 0). */
    val board: IntArray,
    /** Probability of the chosen class per chess square. */
    val confidence: FloatArray,
    /** Squares worth double-checking (low confidence, or altered by the chess-rule constraints). */
    val suspect: Set<Int>,
)

object BoardDecoder {
    const val SUSPECT_BELOW = 0.85f

    /** Network class (0 empty, 1..6 white PNBRQK, 7..12 black pnbrqk) -> piece code. */
    fun classToPiece(cls: Int): Int = if (cls == 0) EMPTY else if (cls <= 6) cls else cls + 2
    fun pieceToClass(p: Int): Int = if (p == EMPTY) 0 else if (p <= 6) p else p - 2

    fun softmax(logits: FloatArray): FloatArray {
        val m = logits.max()
        val e = FloatArray(logits.size) { exp((logits[it] - m).toDouble()).toFloat() }
        val s = e.sum()
        return FloatArray(e.size) { e[it] / s }
    }

    /**
     * [probs] holds 13 class probabilities per chess square. Picks the most likely class per square, then repairs
     * what chess forbids: pawns on the first/last rank, and anything but exactly one king per colour (and at most 8 pawns).
     */
    fun decode(probs: Array<FloatArray>): Recognition {
        val p = Array(64) { probs[it].copyOf() }
        for (sq in 0 until 64) if (rank(sq) == 0 || rank(sq) == 7) { p[sq][1] = 0f; p[sq][7] = 0f }
        val cls = IntArray(64) { sq -> p[sq].indices.maxByOrNull { p[sq][it] }!! }
        val changed = HashSet<Int>()

        fun next(sq: Int, banned: Set<Int>): Int = p[sq].indices.filter { it !in banned }.maxByOrNull { p[sq][it] }!!

        for ((king, pawn) in listOf(6 to 1, 12 to 7)) {
            // kings
            var kings = (0 until 64).filter { cls[it] == king }
            if (kings.size > 1) {
                val keep = kings.maxByOrNull { p[it][king] }!!
                for (sq in kings) if (sq != keep) { cls[sq] = next(sq, setOf(king)); changed.add(sq) }
            } else if (kings.isEmpty()) {
                val sq = (0 until 64).maxByOrNull { p[it][king] - p[it][cls[it]] }!!
                cls[sq] = king; changed.add(sq)
            }
            // pawns
            val pawns = (0 until 64).filter { cls[it] == pawn }.sortedBy { p[it][pawn] }
            if (pawns.size > 8) for (sq in pawns.take(pawns.size - 8)) { cls[sq] = next(sq, setOf(pawn)); changed.add(sq) }
        }
        val board = IntArray(64) { classToPiece(cls[it]) }
        val conf = FloatArray(64) { probs[it][cls[it]] }
        val suspect = (0 until 64).filter { conf[it] < SUSPECT_BELOW || it in changed }.toSet()
        return Recognition(board, conf, suspect)
    }
}

object BoardRecognizer {
    /**
     * Chess square shown in photo cell ([col], [row]) (row 0 = top) once the picture has been turned clockwise [rotation] times
     * (0..3) so that White is at the bottom.
     */
    fun cellToSquare(col: Int, row: Int, rotation: Int): Int {
        var c = col
        var r = row
        repeat(((rotation % 4) + 4) % 4) { val nc = 7 - r; r = c; c = nc }
        return square(c, 7 - r)
    }

    /** [corners] are the board's TL, TR, BR, BL in the photo. Returns null if the corners are degenerate. */
    fun recognize(img: PixelSource, corners: List<Pt>, rotation: Int, net: PieceNet, screenNet: PieceNet? = null): Recognition? {
        // A screenshot is read by its own network, which looks at exactly one square at a time.
        val flat = screenNet != null && BoardDetector.isFlat(img, corners)
        val hm = Homography.board(corners) ?: return null
        val probs = Array(64) { FloatArray(PieceNet.CLASSES) }
        val buf = FloatArray(3 * Geometry.CROP_H * Geometry.CROP_W)
        for (row in 0 until 8) for (col in 0 until 8) {
            if (flat) Cropper.crop(img, hm, col, row, buf, 0.0, 1.0, 0.0, 1.0) else Cropper.crop(img, hm, col, row, buf)
            probs[cellToSquare(col, row, rotation)] = BoardDecoder.softmax((if (flat) screenNet!! else net).logits(buf))
        }
        return BoardDecoder.decode(probs)
    }

    /** Upright, rectified picture of the board (size x size ARGB) for the orientation preview. */
    fun rectify(img: PixelSource, corners: List<Pt>, rotation: Int, size: Int): IntArray? {
        val hm = Homography.board(corners) ?: return null
        val out = IntArray(size * size)
        val maxX = img.width - 1.001
        val maxY = img.height - 1.001
        for (py in 0 until size) for (px in 0 until size) {
            var x = (px + 0.5) / size * 8
            var y = (py + 0.5) / size * 8
            repeat(((rotation % 4) + 4) % 4) { val nx = y; y = 8 - x; x = nx }    // undo the clockwise turns
            val p = hm.map(x, y)
            val sx = (p.x - 0.5).coerceIn(0.0, maxX)
            val sy = (p.y - 0.5).coerceIn(0.0, maxY)
            out[py * size + px] = img.argb(sx.toInt(), sy.toInt()) or (0xFF shl 24)
        }
        return out
    }
}
