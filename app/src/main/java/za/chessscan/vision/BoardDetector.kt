package za.chessscan.vision

import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Finds a flat on-screen chess board (a screenshot): an upright square grid of 8x8 squares in two plain, alternating colours.
 * Photos of real boards are tilted, shaded and textured, so they do not pass and keep the manual corners and the photo network.
 */
object BoardDetector {
    private const val TOLERANCE = 14
    /** Share of squares that must show their expected colour (highlights and arrows may spoil a few). */
    private const val FIND_SCORE = 0.9
    private const val CHECK_SCORE = 0.85

    /** Corners TL, TR, BR, BL of the board, or null when the picture has no flat board in it. */
    fun detect(img: PixelSource): List<Pt>? {
        val w = img.width
        val h = img.height
        val side = minOf(w, h)
        if (side < 160) return null
        val cols = profile(w, h) { x, y -> diff(img.argb(x, y), img.argb(x - 1, y)) }
        var best: DoubleArray? = null    // score, x0, y0, square
        var bestLines = 0.0
        for ((_, x0, s) in candidates(cols, side / 20.0, side / 8.0, 40)) {
            val from = x0.roundToInt().coerceIn(0, w - 1)
            val to = (x0 + 8 * s).roundToInt().coerceIn(from + 1, w)
            val rows = profile(h, to - from) { y, i -> diff(img.argb(from + i, y), img.argb(from + i, y - 1)) }
            for ((lines, y0, _) in candidates(rows, s, s, 4)) {
                val score = colourScore(img, x0, y0, s)
                val cur = best
                if (score >= FIND_SCORE && (cur == null || score > cur[0] || (score == cur[0] && lines > bestLines))) {
                    best = doubleArrayOf(score, x0, y0, s); bestLines = lines
                }
            }
        }
        val (_, x0, y0, s) = best ?: return null
        val x1 = x0 + 8 * s
        val y1 = y0 + 8 * s
        return listOf(Pt(x0, y0), Pt(x1, y0), Pt(x1, y1), Pt(x0, y1))
    }

    /** True when these corners mark an upright, flat-coloured board, which the screenshot network reads. */
    fun isFlat(img: PixelSource, corners: List<Pt>): Boolean {
        val (tl, tr, br, bl) = corners
        val width = (tr.x - tl.x + br.x - bl.x) / 2
        val height = (bl.y - tl.y + br.y - tr.y) / 2
        if (width < 64 || height < 64 || abs(width - height) > 0.04 * width) return false
        val slack = 0.02 * width
        if (abs(tl.y - tr.y) > slack || abs(bl.y - br.y) > slack || abs(tl.x - bl.x) > slack || abs(tr.x - br.x) > slack) return false
        return colourScore(img, (tl.x + bl.x) / 2, (tl.y + tr.y) / 2, (width + height) / 16) >= CHECK_SCORE
    }

    private fun diff(a: Int, b: Int): Int =
        abs((a shr 16 and 255) - (b shr 16 and 255)) + abs((a shr 8 and 255) - (b shr 8 and 255)) + abs((a and 255) - (b and 255))

    /** Mean edge strength at each position along one axis (index i = the boundary between pixel i-1 and i). */
    private inline fun profile(length: Int, across: Int, edge: (Int, Int) -> Int): DoubleArray {
        val out = DoubleArray(length + 1)
        for (i in 1 until length) {
            var sum = 0L
            var n = 0
            var j = 0
            while (j < across) { sum += minOf(edge(i, j), 80); n++; j += 2 }
            out[i] = sum.toDouble() / maxOf(1, n)
        }
        return out
    }

    /** Best (score, start, square size) grids: the score rewards strong edges on the seven inner lines. */
    private fun candidates(p: DoubleArray, minS: Double, maxS: Double, keep: Int): List<Triple<Double, Double, Double>> {
        val length = p.size - 1
        fun at(x: Double): Double {
            val i = x.roundToInt()
            var m = 0.0
            for (k in maxOf(0, i - 1)..minOf(length, i + 1)) if (p[k] > m) m = p[k]
            return m
        }
        val found = ArrayList<Triple<Double, Double, Double>>()
        val inner = DoubleArray(7)
        var s = minS
        while (s <= maxS + 1e-9) {
            var x0 = 0.0
            while (x0 + 8 * s <= length + 1.0) {
                for (i in 1..7) inner[i - 1] = at(x0 + i * s)
                inner.sort()
                if (inner[2] > 2.0) {
                    // The outer edges count a little, to prefer the grid that sits exactly on the board.
                    val score = inner[1] + inner[2] + inner[3] + 0.25 * (exact(p, x0, s))
                    found.add(Triple(score, x0, s))
                }
                x0 += 1.0
            }
            s += 0.25
        }
        found.sortByDescending { it.first }
        val picked = ArrayList<Triple<Double, Double, Double>>()
        for (c in found) {
            if (picked.none { abs(it.second - c.second) < 3 && abs(it.third - c.third) < 0.6 }) picked.add(c)
            if (picked.size == keep) break
        }
        return picked
    }

    private fun exact(p: DoubleArray, x0: Double, s: Double): Double {
        var sum = 0.0
        for (i in 1..7) sum += p[(x0 + i * s).roundToInt().coerceIn(0, p.size - 1)]
        return sum / 7
    }

    private fun colourScore(img: PixelSource, x0: Double, y0: Double, s: Double): Double {
        // Points near the edges of a square, away from the piece and from the coordinate labels.
        val at = arrayOf(0.93 to 0.07, 0.07 to 0.93, 0.05 to 0.5, 0.95 to 0.5)
        val samples = Array(64) { sq ->
            IntArray(4) { k ->
                val x = (x0 + (sq % 8 + at[k].first) * s).toInt().coerceIn(0, img.width - 1)
                val y = (y0 + (sq / 8 + at[k].second) * s).toInt().coerceIn(0, img.height - 1)
                img.argb(x, y)
            }
        }
        val refs = Array(2) { parity ->
            val all = (0 until 64).filter { (it % 8 + it / 8) % 2 == parity }.flatMap { samples[it].asList() }
            IntArray(3) { ch -> all.map { it shr (16 - 8 * ch) and 255 }.sorted()[all.size / 2] }
        }
        if ((0..2).sumOf { abs(refs[0][it] - refs[1][it]) } < 40) return 0.0
        var good = 0
        for (sq in 0 until 64) {
            val ref = refs[(sq % 8 + sq / 8) % 2]
            if (samples[sq].count { c -> (0..2).all { abs((c shr (16 - 8 * it) and 255) - ref[it]) <= TOLERANCE } } >= 3) good++
        }
        return good / 64.0
    }
}
