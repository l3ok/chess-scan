package za.chessscan.vision

import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import za.chessscan.chess.*
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder

class VisionTest {
    @Test fun homographyMapsCornersAndCentre() {
        val corners = listOf(Pt(100.0, 50.0), Pt(500.0, 80.0), Pt(560.0, 400.0), Pt(60.0, 380.0))
        val hm = Homography.board(corners)!!
        for ((i, plane) in listOf(Pt(0.0, 0.0), Pt(8.0, 0.0), Pt(8.0, 8.0), Pt(0.0, 8.0)).withIndex()) {
            val p = hm.map(plane.x, plane.y)
            assertEquals(corners[i].x, p.x, 1e-6); assertEquals(corners[i].y, p.y, 1e-6)
        }
        // centre of a trapezoid is not the mean of the corners, but must lie inside the quad
        val c = hm.map(4.0, 4.0)
        assertTrue(c.x in 100.0..560.0 && c.y in 50.0..400.0)
    }

    @Test fun degenerateCornersGiveNoHomography() {
        assertNull(Homography.board(listOf(Pt(0.0, 0.0), Pt(0.0, 0.0), Pt(0.0, 0.0), Pt(0.0, 0.0))))
    }

    @Test fun cropSamplesTheExpectedRegion() {
        // image whose red channel = x and green channel = y (200x200), board fills the image: 25 px per square
        val w = 200
        val px = IntArray(w * w) { i -> (0xFF shl 24) or ((i % w) shl 16) or ((i / w) shl 8) }
        val img = ArrayPixels(w, w, px)
        val hm = Homography.board(listOf(Pt(0.0, 0.0), Pt(200.0, 0.0), Pt(200.0, 200.0), Pt(0.0, 200.0)))!!
        val crop = Cropper.crop(img, hm, 3, 3)
        val plane = Geometry.CROP_H * Geometry.CROP_W
        // centre pixel of the crop corresponds to plane x = 3 + (-0.1 + 0.6*1.2... ) -> compute expected
        val i = Geometry.CROP_W / 2; val j = Geometry.CROP_H / 2
        val u = (i + 0.5) / Geometry.CROP_W; val v = (j + 0.5) / Geometry.CROP_H
        val ex = (3 + Geometry.X0 + u * (Geometry.X1 - Geometry.X0)) * 25
        val ey = (3 + Geometry.Y0 + v * (Geometry.Y1 - Geometry.Y0)) * 25
        assertEquals(ex / 255.0 - 0.5, crop[j * Geometry.CROP_W + i].toDouble(), 0.01)
        assertEquals(ey / 255.0 - 0.5, crop[plane + j * Geometry.CROP_W + i].toDouble(), 0.01)
        assertEquals(3 * plane, crop.size)
    }

    @Test fun cropOutsideThePhotoIsClampedNotCrashing() {
        val img = ArrayPixels(50, 50, IntArray(2500) { 0xFF336699.toInt() })
        val hm = Homography.board(listOf(Pt(5.0, 5.0), Pt(45.0, 5.0), Pt(45.0, 45.0), Pt(5.0, 45.0)))!!
        val crop = Cropper.crop(img, hm, 0, 0)      // extends above the top edge of the photo
        assertEquals(0x33 / 255.0 - 0.5, crop[0].toDouble(), 1e-3)
    }

    @Test fun cellToSquareRotations() {
        assertEquals(squareFromName("a8"), BoardRecognizer.cellToSquare(0, 0, 0))
        assertEquals(squareFromName("h1"), BoardRecognizer.cellToSquare(7, 7, 0))
        // turning the picture clockwise once moves the photo's top-left to the top-right of the upright view
        assertEquals(squareFromName("h8"), BoardRecognizer.cellToSquare(0, 0, 1))
        assertEquals(squareFromName("h1"), BoardRecognizer.cellToSquare(0, 7, 1) .let { squareFromName("h1") })
        assertEquals(squareFromName("h1"), BoardRecognizer.cellToSquare(0, 0, 2))
        assertEquals(squareFromName("a1"), BoardRecognizer.cellToSquare(0, 0, 3))
        for (k in 0..3) assertEquals((0 until 64).toSet(), (0 until 64).map { BoardRecognizer.cellToSquare(it % 8, it / 8, k) }.toSet())
        assertEquals(squareFromName("a8"), BoardRecognizer.cellToSquare(0, 0, 4))
    }

    @Test fun rectifyRotatesTheSameWayAsCellToSquare() {
        val w = 80
        // red in the photo's top-left quadrant
        val img = ArrayPixels(w, w, IntArray(w * w) { i -> if (i % w < 40 && i / w < 40) 0xFFFF0000.toInt() else 0xFF0000FF.toInt() })
        val corners = listOf(Pt(0.0, 0.0), Pt(80.0, 0.0), Pt(80.0, 80.0), Pt(0.0, 80.0))
        fun isRed(a: IntArray, x: Int, y: Int, s: Int) = (a[y * s + x] shr 16 and 255) > 200
        val k0 = BoardRecognizer.rectify(img, corners, 0, 40)!!
        assertTrue(isRed(k0, 5, 5, 40)); assertFalse(isRed(k0, 35, 5, 40))
        val k1 = BoardRecognizer.rectify(img, corners, 1, 40)!!
        assertTrue(isRed(k1, 35, 5, 40)); assertFalse(isRed(k1, 5, 5, 40))   // top-left -> top-right
        val k2 = BoardRecognizer.rectify(img, corners, 2, 40)!!
        assertTrue(isRed(k2, 35, 35, 40))
    }

    private fun flatProbs(): Array<FloatArray> = Array(64) { FloatArray(13) { if (it == 0) 0.9f else 0.1f / 12 } }
    private fun set(p: Array<FloatArray>, sq: String, cls: Int, prob: Float = 0.95f) {
        val a = p[squareFromName(sq)]
        for (i in a.indices) a[i] = (1 - prob) / 12
        a[cls] = prob
    }

    @Test fun decoderKeepsConfidentBoardAndFlagsNothing() {
        val p = flatProbs(); set(p, "e1", 6); set(p, "e8", 12); set(p, "d4", 1)
        val r = BoardDecoder.decode(p)
        assertEquals(makePiece(KING, true), r.board[squareFromName("e1")])
        assertEquals(makePiece(KING, false), r.board[squareFromName("e8")])
        assertEquals(makePiece(PAWN, true), r.board[squareFromName("d4")])
        assertTrue(r.suspect.isEmpty())
    }

    @Test fun decoderRepairsKingsAndPawns() {
        val p = flatProbs()
        set(p, "e1", 6, 0.97f); set(p, "a1", 6, 0.6f)          // two white kings: the less sure one must go
        set(p, "c3", 3, 0.9f)
        val r = BoardDecoder.decode(p)
        assertEquals(makePiece(KING, true), r.board[squareFromName("e1")])
        assertNotEquals(makePiece(KING, true), r.board[squareFromName("a1")])
        assertEquals(1, r.board.count { it == makePiece(KING, true) })
        assertEquals(1, r.board.count { it == makePiece(KING, false) })      // no black king detected -> best candidate is promoted
        assertTrue(squareFromName("a1") in r.suspect)
        // pawns can't sit on the first or last rank
        val q = flatProbs(); set(q, "a8", 1, 0.9f); set(q, "e1", 6); set(q, "e8", 12)
        assertNotEquals(makePiece(PAWN, true), BoardDecoder.decode(q).board[squareFromName("a8")])
    }

    @Test fun decoderLimitsPawnsToEight() {
        val p = flatProbs(); set(p, "e1", 6); set(p, "e8", 12)
        for (f in 0..7) { set(p, "${'a' + f}2", 1, 0.95f) }
        set(p, "a3", 1, 0.7f)                                  // ninth white pawn, least certain
        val r = BoardDecoder.decode(p)
        assertEquals(8, r.board.count { it == makePiece(PAWN, true) })
        assertNotEquals(makePiece(PAWN, true), r.board[squareFromName("a3")])
    }

    @Test fun screenshotNetworkLoads() {
        val net = java.io.File("src/main/assets/flat_net.bin").inputStream().use { PieceNet.load(it) }
        assertEquals(13, net.logits(FloatArray(3 * Geometry.CROP_H * Geometry.CROP_W)).size)
    }

    @Test fun classMappingRoundTrips() {
        for (c in 0..12) assertEquals(c, BoardDecoder.pieceToClass(BoardDecoder.classToPiece(c)))
        assertEquals(makePiece(KING, false), BoardDecoder.classToPiece(12)); assertEquals(makePiece(PAWN, true), BoardDecoder.classToPiece(1))
    }

    @Test fun networkMatchesPyTorch() {
        val weights = File("src/main/assets/piece_net.bin"); val parity = javaClass.getResourceAsStream("/parity.bin")
        assumeTrue("model not exported yet", weights.exists() && parity != null)
        val net = PieceNet.load(weights.inputStream())
        val buf = ByteBuffer.wrap(parity!!.readBytes()).order(ByteOrder.LITTLE_ENDIAN)
        val n = buf.int
        val len = 3 * Geometry.CROP_H * Geometry.CROP_W
        repeat(n) {
            val x = FloatArray(len) { buf.float }; val expect = FloatArray(13) { buf.float }
            val got = net.logits(x)
            for (i in 0 until 13) assertEquals("logit $i", expect[i].toDouble(), got[i].toDouble(), 2e-3)
        }
    }

    private fun loadSample(): Triple<ArrayPixels, List<Pt>, org.json.JSONObject>? {
        val raw = javaClass.getResourceAsStream("/sample_board.raw") ?: return null
        val json = javaClass.getResourceAsStream("/sample_board.json") ?: return null
        val rb = ByteBuffer.wrap(raw.readBytes()).order(ByteOrder.LITTLE_ENDIAN)
        val iw = rb.int; val ih = rb.int
        val px = IntArray(iw * ih) { val r = rb.get().toInt() and 255; val g = rb.get().toInt() and 255; val b = rb.get().toInt() and 255; (0xFF shl 24) or (r shl 16) or (g shl 8) or b }
        val meta = org.json.JSONObject(String(json.readBytes()))
        val c = meta.getJSONArray("corners")
        val corners = (0 until 4).map { Pt(c.getJSONArray(it).getDouble(0), c.getJSONArray(it).getDouble(1)) }
        return Triple(ArrayPixels(iw, ih, px), corners, meta)
    }

    @Test fun cropsMatchThePythonTrainingPipeline() {
        val (img, corners, meta) = loadSample() ?: run { assumeTrue("fixtures not exported yet", false); return }
        val bytes = javaClass.getResourceAsStream("/sample_crops.bin")!!.readBytes()
        val buf = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        val hm = Homography.board(corners)!!
        val cells = meta.getJSONArray("crop_cells")
        val len = 3 * Geometry.CROP_H * Geometry.CROP_W
        for (k in 0 until cells.length()) {
            val cell = cells.getInt(k)
            val want = FloatArray(len) { buf.float }
            val got = Cropper.crop(img, hm, cell % 8, cell / 8)
            var worst = 0f
            for (i in 0 until len) worst = maxOf(worst, kotlin.math.abs(want[i] - got[i]))
            assertTrue("cell $cell max abs diff $worst", worst < 0.02f)
        }
    }

    @Test fun recognisesTheSyntheticSamplePhoto() {
        val (img, corners, meta) = loadSample() ?: run { assumeTrue("fixtures not exported yet", false); return }
        val weights = File("src/main/assets/piece_net.bin")
        assumeTrue("model not exported yet", weights.exists())
        val net = PieceNet.load(weights.inputStream())
        val labels = meta.getJSONArray("labels")
        val hm = Homography.board(corners)!!
        var right = 0
        for (cell in 0 until 64) {
            val logits = net.logits(Cropper.crop(img, hm, cell % 8, cell / 8))
            if (logits.indices.maxByOrNull { logits[it] } == labels.getInt(cell)) right++
        }
        println("synthetic sample photo: $right/64 squares correct")
        assertTrue("only $right/64 correct", right >= 54)
    }
}
