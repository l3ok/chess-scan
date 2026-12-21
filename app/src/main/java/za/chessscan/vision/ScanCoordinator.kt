package za.chessscan.vision

import android.content.Context
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import za.chessscan.chess.Position
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** A loaded photo and the user's corner/orientation choices for it. */
class ScanSession(val bitmap: Bitmap, val pixels: ArrayPixels) {
    var corners by mutableStateOf(defaultCorners(bitmap.width, bitmap.height))
    var rotation by mutableStateOf(0)
    /** The corners were found automatically (a screenshot). */
    var detected = false
    var recognition: Recognition? = null

    companion object {
        fun defaultCorners(w: Int, h: Int): List<Pt> {
            val s = minOf(w, h) * 0.8
            val cx = w / 2.0; val cy = h / 2.0
            return listOf(Pt(cx - s / 2, cy - s / 2), Pt(cx + s / 2, cy - s / 2), Pt(cx + s / 2, cy + s / 2), Pt(cx - s / 2, cy + s / 2))
        }
    }
}

class ScanCoordinator(private val context: Context) {
    var session by mutableStateOf<ScanSession?>(null)
        private set
    var error by mutableStateOf<String?>(null)
        private set
    var busy by mutableStateOf(false)
        private set

    private val net: PieceNet by lazy { context.assets.open("piece_net.bin").use { PieceNet.load(it) } }

    private val screenNet: PieceNet by lazy { context.assets.open("flat_net.bin").use { PieceNet.load(it) } }

    fun clear() { session = null; error = null; busy = false }

    /** Used by tests and previews to supply a photo without going through the picker. */
    fun adopt(s: ScanSession) { session = s }

    suspend fun load(uri: Uri) {
        busy = true; error = null
        try {
            val s = withContext(Dispatchers.IO) {
                val src = ImageDecoder.createSource(context.contentResolver, uri)
                val bmp = ImageDecoder.decodeBitmap(src) { dec, info, _ ->
                    val side = maxOf(info.size.width, info.size.height)
                    if (side > MAX_SIDE) dec.setTargetSize(info.size.width * MAX_SIDE / side, info.size.height * MAX_SIDE / side)
                    dec.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                }
                val px = IntArray(bmp.width * bmp.height)
                bmp.getPixels(px, 0, bmp.width, 0, 0, bmp.width, bmp.height)
                ScanSession(bmp, ArrayPixels(bmp.width, bmp.height, px)).also { s ->
                    BoardDetector.detect(s.pixels)?.let { s.corners = it; s.detected = true }
                }
            }
            session = s
        } catch (t: Throwable) {
            error = "Couldn't open that photo (${t.message})"
        } finally { busy = false }
    }

    fun fail(message: String) { error = message }

    fun rotate() { session?.let { it.rotation = (it.rotation + 1) % 4 } }

    /** Runs the recogniser on the current corners and orientation. */
    suspend fun recognise(): Recognition? {
        val s = session ?: return null
        busy = true; error = null
        return try {
            val r = withContext(Dispatchers.Default) { BoardRecognizer.recognize(s.pixels, s.corners, s.rotation, net, screenNet) }
            if (r == null) error = "The corners don't form a board — drag them onto the four corners of the squares."
            s.recognition = r
            r
        } catch (t: Throwable) {
            error = "Recognition failed: ${t.message}"; null
        } finally { busy = false }
    }

    private fun samplesDir() = File(context.getExternalFilesDir(null) ?: context.filesDir, "samples")

    fun sampleCount(): Int = samplesDir().listFiles { f -> f.extension == "json" }?.size ?: 0

    /** Zips every saved scan (photo + corners + corrected FEN) into the cache folder so it can be shared. Null if there are none. */
    fun zipSamples(): File? {
        val files = samplesDir().listFiles()?.filter { it.isFile }?.sortedBy { it.name } ?: return null
        if (files.isEmpty()) return null
        val out = File(File(context.cacheDir, "photos").apply { mkdirs() }, "chess-scan-samples.zip")
        java.util.zip.ZipOutputStream(out.outputStream().buffered()).use { zip ->
            for (f in files) { zip.putNextEntry(java.util.zip.ZipEntry(f.name)); f.inputStream().use { it.copyTo(zip) }; zip.closeEntry() }
        }
        return out
    }

    /** Stores the photo with the user-confirmed position so recognition can later be retrained on it. */
    fun saveSample(confirmed: Position) {
        val s = session ?: return
        try {
            val dir = samplesDir().apply { mkdirs() }
            val existing = dir.listFiles { f -> f.extension == "json" }?.sortedBy { it.name } ?: emptyList()
            existing.dropLast(MAX_SAMPLES - 1).forEach { it.delete(); File(dir, it.nameWithoutExtension + ".jpg").delete() }
            val stamp = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date())
            File(dir, "$stamp.jpg").outputStream().use { s.bitmap.compress(Bitmap.CompressFormat.JPEG, 90, it) }
            val meta = JSONObject()
                .put("corners", JSONArray(s.corners.map { JSONArray(listOf(it.x, it.y)) }))
                .put("rotation", s.rotation)
                .put("fen", confirmed.toFen())
                .put("recognised", s.recognition?.let { Position(it.board, true, 0, -1).toFen().substringBefore(' ') } ?: JSONObject.NULL)
            File(dir, "$stamp.json").writeText(meta.toString(2))
        } catch (_: Throwable) {
        }
    }

    companion object {
        const val MAX_SIDE = 1600
        const val MAX_SAMPLES = 300
    }
}
