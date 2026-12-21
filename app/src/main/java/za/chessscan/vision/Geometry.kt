package za.chessscan.vision

/**
 * Shared geometry with training/common.py — keep them in sync.
 *
 * Board plane: X in [0,8] left->right, Y in [0,8] top->bottom, as the photo shows the board. Cell (c, r) = column c, row r
 * (0 = top). A cell's crop covers plane region X in [c-0.1, c+1.1], Y in [r-0.6, r+1.0] (extended upward so tall pieces that
 * lean into the square above are included), resampled to CROP_W x CROP_H with 2x2 supersampling and bilinear interpolation.
 */
object Geometry {
    const val CROP_W = 36
    const val CROP_H = 48
    const val X0 = -0.1
    const val X1 = 1.1
    const val Y0 = -0.6
    const val Y1 = 1.0
    const val SS = 2
}

data class Pt(val x: Double, val y: Double)

/** 3x3 projective transform, row-major. */
class Homography(private val m: DoubleArray) {
    fun map(x: Double, y: Double): Pt {
        val d = m[6] * x + m[7] * y + m[8]
        return Pt((m[0] * x + m[1] * y + m[2]) / d, (m[3] * x + m[4] * y + m[5]) / d)
    }

    companion object {
        /** Transform taking src[i] to dst[i] (4 point pairs). */
        fun from(src: List<Pt>, dst: List<Pt>): Homography? {
            require(src.size == 4 && dst.size == 4)
            val a = Array(8) { DoubleArray(9) }
            for (i in 0 until 4) {
                val (x, y) = src[i]
                val (u, v) = dst[i]
                a[2 * i] = doubleArrayOf(x, y, 1.0, 0.0, 0.0, 0.0, -u * x, -u * y, u)
                a[2 * i + 1] = doubleArrayOf(0.0, 0.0, 0.0, x, y, 1.0, -v * x, -v * y, v)
            }
            // Gaussian elimination with partial pivoting
            for (c in 0 until 8) {
                var piv = c
                for (r in c + 1 until 8) if (kotlin.math.abs(a[r][c]) > kotlin.math.abs(a[piv][c])) piv = r
                if (kotlin.math.abs(a[piv][c]) < 1e-12) return null
                val t = a[c]; a[c] = a[piv]; a[piv] = t
                for (r in 0 until 8) if (r != c) {
                    val f = a[r][c] / a[c][c]
                    for (k in c until 9) a[r][k] -= f * a[c][k]
                }
            }
            val h = DoubleArray(9)
            for (i in 0 until 8) h[i] = a[i][8] / a[i][i]
            h[8] = 1.0
            return Homography(h)
        }

        /** Plane (8x8 board units) -> image, from the board's four corners in photo order TL, TR, BR, BL. */
        fun board(corners: List<Pt>): Homography? =
            from(listOf(Pt(0.0, 0.0), Pt(8.0, 0.0), Pt(8.0, 8.0), Pt(0.0, 8.0)), corners)
    }
}

/** Read access to image pixels as 0xAARRGGBB (kept abstract so the maths is testable off-device). */
interface PixelSource {
    val width: Int
    val height: Int
    fun argb(x: Int, y: Int): Int
}

class ArrayPixels(override val width: Int, override val height: Int, private val px: IntArray) : PixelSource {
    override fun argb(x: Int, y: Int): Int = px[y * width + x]
}

object Cropper {
    /** Normalised CHW crop (values v/255 - 0.5) for cell ([col], [row]). */
    fun crop(img: PixelSource, hm: Homography, col: Int, row: Int, out: FloatArray = FloatArray(3 * Geometry.CROP_H * Geometry.CROP_W),
             left: Double = Geometry.X0, right: Double = Geometry.X1, top: Double = Geometry.Y0, bottom: Double = Geometry.Y1): FloatArray {
        val w = Geometry.CROP_W
        val h = Geometry.CROP_H
        val ss = Geometry.SS
        val plane = h * w
        java.util.Arrays.fill(out, 0f)
        val maxX = img.width - 1.001
        val maxY = img.height - 1.001
        for (j in 0 until h) for (i in 0 until w) {
            var r = 0.0; var g = 0.0; var b = 0.0
            for (sj in 0 until ss) for (si in 0 until ss) {
                val u = (i * ss + si + 0.5) / (w * ss)
                val v = (j * ss + sj + 0.5) / (h * ss)
                val p = hm.map(col + left + u * (right - left), row + top + v * (bottom - top))
                val x = (p.x - 0.5).coerceIn(0.0, maxX)
                val y = (p.y - 0.5).coerceIn(0.0, maxY)
                val x0 = x.toInt(); val y0 = y.toInt()
                val fx = x - x0; val fy = y - y0
                val c00 = img.argb(x0, y0); val c10 = img.argb(x0 + 1, y0)
                val c01 = img.argb(x0, y0 + 1); val c11 = img.argb(x0 + 1, y0 + 1)
                fun ch(shift: Int): Double {
                    val a = (c00 shr shift) and 255; val bb = (c10 shr shift) and 255
                    val c = (c01 shr shift) and 255; val d = (c11 shr shift) and 255
                    return (a * (1 - fx) + bb * fx) * (1 - fy) + (c * (1 - fx) + d * fx) * fy
                }
                r += ch(16); g += ch(8); b += ch(0)
            }
            val n = ss * ss * 255.0
            out[i + j * w] = (r / n - 0.5).toFloat()
            out[plane + i + j * w] = (g / n - 0.5).toFloat()
            out[2 * plane + i + j * w] = (b / n - 0.5).toFloat()
        }
        return out
    }
}
