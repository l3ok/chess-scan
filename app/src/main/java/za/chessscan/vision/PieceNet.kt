package za.chessscan.vision

import java.io.DataInputStream
import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Small CNN: 3 x (conv3x3 + ReLU + 2x2 maxpool) then two fully connected layers, 13 classes
 * (0 empty, 1..6 white P N B R Q K, 7..12 black p n b r q k). Weights come from training/export.py (BatchNorm already folded in).
 */
class PieceNet private constructor(private val layers: List<FloatArray>) {
    private val w1 = layers[0]; private val b1 = layers[1]
    private val w2 = layers[2]; private val b2 = layers[3]
    private val w3 = layers[4]; private val b3 = layers[5]
    private val f1w = layers[6]; private val f1b = layers[7]
    private val f2w = layers[8]; private val f2b = layers[9]

    /** Raw class scores for one crop (CHW, CROP_H x CROP_W). */
    fun logits(input: FloatArray): FloatArray {
        var h = Geometry.CROP_H; var w = Geometry.CROP_W
        val a1 = convReluPool(input, 3, C1, h, w, w1, b1); h /= 2; w /= 2
        val a2 = convReluPool(a1, C1, C2, h, w, w2, b2); h /= 2; w /= 2
        val a3 = convReluPool(a2, C2, C3, h, w, w3, b3); h /= 2; w /= 2
        check(a3.size == FLAT) { "feature size ${a3.size} != $FLAT" }
        val hid = FloatArray(FC)
        for (o in 0 until FC) {
            var s = f1b[o]
            val base = o * FLAT
            for (i in 0 until FLAT) s += f1w[base + i] * a3[i]
            hid[o] = if (s > 0f) s else 0f
        }
        val out = FloatArray(CLASSES)
        for (o in 0 until CLASSES) {
            var s = f2b[o]
            for (i in 0 until FC) s += f2w[o * FC + i] * hid[i]
            out[o] = s
        }
        return out
    }

    private fun convReluPool(x: FloatArray, cin: Int, cout: Int, h: Int, w: Int, wt: FloatArray, bias: FloatArray): FloatArray {
        val oh = h / 2; val ow = w / 2
        val out = FloatArray(cout * oh * ow)
        val conv = FloatArray(h * w)
        for (co in 0 until cout) {
            java.util.Arrays.fill(conv, bias[co])
            for (ci in 0 until cin) {
                val wb = (co * cin + ci) * 9
                val xb = ci * h * w
                for (ky in 0 until 3) for (kx in 0 until 3) {
                    val k = wt[wb + ky * 3 + kx]
                    if (k == 0f) continue
                    val dy = ky - 1; val dx = kx - 1
                    for (y in maxOf(0, -dy) until minOf(h, h - dy)) {
                        val row = xb + (y + dy) * w + dx
                        val crow = y * w
                        for (xx in maxOf(0, -dx) until minOf(w, w - dx)) conv[crow + xx] += k * x[row + xx]
                    }
                }
            }
            val ob = co * oh * ow
            for (y in 0 until oh) for (xx in 0 until ow) {
                val i = (2 * y) * w + 2 * xx
                var m = conv[i]
                if (conv[i + 1] > m) m = conv[i + 1]
                if (conv[i + w] > m) m = conv[i + w]
                if (conv[i + w + 1] > m) m = conv[i + w + 1]
                out[ob + y * ow + xx] = if (m > 0f) m else 0f      // ReLU commutes with max-pool
            }
        }
        return out
    }

    companion object {
        const val C1 = 16; const val C2 = 32; const val C3 = 64; const val FC = 128; const val CLASSES = 13
        val FLAT = C3 * (Geometry.CROP_H / 8) * (Geometry.CROP_W / 2 / 2 / 2)   // 64 * 6 * 4

        private val shapes = listOf(
            C1 * 3 * 9, C1, C2 * C1 * 9, C2, C3 * C2 * 9, C3, FC * FLAT, FC, CLASSES * FC, CLASSES,
        )

        fun load(stream: InputStream): PieceNet {
            val bytes = stream.readBytes()
            require(bytes.size >= 4 && String(bytes, 0, 4, Charsets.US_ASCII) == "CSN1") { "Not a piece-net file" }
            val total = shapes.sum()
            require(bytes.size == 4 + total * 4) { "Unexpected piece-net size ${bytes.size}" }
            val buf = ByteBuffer.wrap(bytes, 4, bytes.size - 4).order(ByteOrder.LITTLE_ENDIAN).asFloatBuffer()
            return PieceNet(shapes.map { n -> FloatArray(n).also { buf.get(it) } })
        }
    }
}
