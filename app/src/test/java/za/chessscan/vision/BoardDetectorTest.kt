package za.chessscan.vision

import org.junit.Assert.*
import org.junit.Test
import kotlin.math.abs
import kotlin.random.Random

class BoardDetectorTest {
    private val light = 0xFFEBECD0.toInt()
    private val dark = 0xFF739552.toInt()

    /** A phone-screenshot-like picture: header bars, then a board of [s]-pixel squares at ([x0], [y0]) with blobs as pieces. */
    private fun screen(w: Int, h: Int, x0: Int, y0: Int, s: Double, noise: Int = 0): ArrayPixels {
        val rnd = Random(1)
        val px = IntArray(w * h) { 0xFF262421.toInt() }
        for (y in 0 until h) for (x in 0 until w) {
            val bx = (x - x0) / s; val by = (y - y0) / s
            if (bx >= 0 && by >= 0 && bx < 8 && by < 8) {
                val c = bx.toInt(); val r = by.toInt()
                var col = if ((c + r) % 2 == 0) light else dark
                val dx = bx - c - 0.5; val dy = by - r - 0.5
                if ((r < 2 || r > 5) && dx * dx + dy * dy < 0.12) col = if (r < 2) 0xFF404040.toInt() else 0xFFF8F8F8.toInt()
                if (noise > 0) {
                    val n = rnd.nextInt(-noise, noise + 1)
                    fun ch(shift: Int) = ((col shr shift and 255) + n).coerceIn(0, 255) shl shift
                    col = (0xFF shl 24) or ch(16) or ch(8) or ch(0)
                }
                px[y * w + x] = col
            } else if (y in 40..90 && x % 97 < 40) px[y * w + x] = -1
        }
        return ArrayPixels(w, h, px)
    }

    private fun assertFound(img: ArrayPixels, x0: Int, y0: Int, s: Double) {
        val c = BoardDetector.detect(img)
        assertNotNull(c)
        assertEquals(x0.toDouble(), c!![0].x, 3.0); assertEquals(y0.toDouble(), c[0].y, 3.0)
        assertTrue(abs(c[2].x - (x0 + 8 * s)) < 4 && abs(c[2].y - (y0 + 8 * s)) < 4)
        assertTrue(BoardDetector.isFlat(img, c))
    }

    @Test fun findsAFullWidthBoardInAPortraitScreenshot() = assertFound(screen(739, 1600, 0, 468, 739 / 8.0), 0, 468, 739 / 8.0)

    @Test fun findsASmallerBoardInALandscapeScreenshot() = assertFound(screen(1600, 900, 300, 60, 97.0), 300, 60, 97.0)

    @Test fun ignoresPicturesWithoutAFlatBoard() {
        assertNull(BoardDetector.detect(ArrayPixels(400, 400, IntArray(160_000) { dark })))
        val grainy = screen(600, 600, 20, 20, 70.0, noise = 45)
        assertNull(BoardDetector.detect(grainy))
    }
}
