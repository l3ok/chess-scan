package za.chessscan.ui

import android.graphics.Bitmap
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import kotlinx.coroutines.launch
import za.chessscan.AppController
import za.chessscan.vision.*
import java.io.File

@Composable
fun ScanScreen(c: AppController, scan: ScanCoordinator) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val session = scan.session

    val captureUri = remember {
        runCatching {
            val f = File(ctx.cacheDir, "photos").apply { mkdirs() }.let { File(it, "capture.jpg") }
            FileProvider.getUriForFile(ctx, "${ctx.packageName}.files", f)
        }.getOrNull()
    }
    val camera = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { ok ->
        if (ok && captureUri != null) scope.launch { scan.load(captureUri) }
    }
    val gallery = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri: Uri? -> if (uri != null) scope.launch { scan.load(uri) } }

    Surface(Modifier.fillMaxSize()) {
        Column(
            Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().verticalScroll(rememberScrollState()).padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = { scan.clear(); c.closeScan() }) { Text("Cancel") }
                Text("Scan a board", style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
            }
            scan.error?.let {
                Surface(color = MaterialTheme.colorScheme.errorContainer, shape = RoundedCornerShape(8.dp)) { Text(it, Modifier.padding(10.dp)) }
            }
            if (session == null) {
                Text("For the best result:", style = MaterialTheme.typography.titleSmall)
                Text(
                    "• Get the whole board in the frame, as close to overhead as you can.\n" +
                        "• Even light, no strong shadows or glare.\n" +
                        "• Keep the board's four corners inside the photo.\n" +
                        "• Screenshots of on-screen boards work too: the board is found for you.\n" +
                        "• You'll mark the corners next, then check and fix the result before analysing.",
                    style = MaterialTheme.typography.bodyMedium,
                )
                Button(onClick = { if (captureUri != null) camera.launch(captureUri) else scan.fail("The camera isn't available — use the gallery instead.") }, modifier = Modifier.fillMaxWidth(), enabled = !scan.busy) { Text("Take a photo") }
                FilledTonalButton(
                    onClick = { gallery.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
                    modifier = Modifier.fillMaxWidth(), enabled = !scan.busy,
                ) { Text("Choose from gallery") }
                if (scan.busy) CircularProgressIndicator(Modifier.align(Alignment.CenterHorizontally))
            } else {
                AdjustPhoto(session)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    OutlinedButton(onClick = { scan.clear() }, modifier = Modifier.weight(1f)) { Text("Different photo") }
                    Button(
                        onClick = {
                            scope.launch {
                                val r = scan.recognise() ?: return@launch
                                c.openEditorWith(r.board.toList(), whiteToMove = true, suspect = r.suspect)
                            }
                        },
                        modifier = Modifier.weight(1f), enabled = !scan.busy,
                    ) { if (scan.busy) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp, color = MaterialTheme.colorScheme.onPrimary) else Text("Recognise") }
                }
                OutlinedButton(onClick = scan::rotate, modifier = Modifier.fillMaxWidth()) { Text("Rotate board view (White should be at the bottom)") }
            }
        }
    }
}

@Composable
private fun AdjustPhoto(session: ScanSession) {
    val bmp = session.bitmap
    val image = remember(bmp) { bmp.asImageBitmap() }
    val corners = session.corners
    Text(if (session.detected) "Board found. Check the grid lines, then tap Recognise." else "Drag the four handles onto the outer corners of the 8×8 squares.", style = MaterialTheme.typography.bodyMedium)
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val density = androidx.compose.ui.platform.LocalDensity.current
        val widthPx = with(density) { maxWidth.toPx() }
        val scale = widthPx / bmp.width
        val heightDp = with(density) { (bmp.height * scale).toDp() }
        var active by remember { mutableIntStateOf(-1) }
        val grab = with(density) { 56.dp.toPx() }
        Box(Modifier.fillMaxWidth().height(heightDp).clip(RoundedCornerShape(6.dp))) {
            Image(image, contentDescription = "Your photo", contentScale = ContentScale.FillBounds, modifier = Modifier.fillMaxSize())
            Canvas(
                Modifier.fillMaxSize().pointerInput(bmp) {
                    detectDragGestures(
                        onDragStart = { o ->
                            val cur = session.corners
                            val best = cur.indices.minByOrNull { (cur[it].x * scale - o.x).let { dx -> dx * dx } + (cur[it].y * scale - o.y).let { dy -> dy * dy } } ?: -1
                            val d = Math.hypot(cur[best].x * scale - o.x, cur[best].y * scale - o.y)
                            active = if (d <= grab) best else -1
                        },
                        onDragEnd = { active = -1 }, onDragCancel = { active = -1 },
                        onDrag = { change, drag ->
                            val i = active
                            if (i >= 0) {
                                change.consume()
                                val cur = session.corners.toMutableList()
                                cur[i] = Pt((cur[i].x + drag.x / scale).coerceIn(0.0, bmp.width - 1.0), (cur[i].y + drag.y / scale).coerceIn(0.0, bmp.height - 1.0))
                                session.corners = cur
                            }
                        },
                    )
                },
            ) {
                val pts = corners.map { Offset((it.x * scale).toFloat(), (it.y * scale).toFloat()) }
                val hm = Homography.board(corners)
                if (hm != null) {
                    fun at(x: Double, y: Double) = hm.map(x, y).let { Offset((it.x * scale).toFloat(), (it.y * scale).toFloat()) }
                    for (i in 0..8) {
                        val a = if (i == 0 || i == 8) 0.95f else 0.55f
                        drawLine(Color.White.copy(alpha = a), at(i.toDouble(), 0.0), at(i.toDouble(), 8.0), strokeWidth = 2f)
                        drawLine(Color.White.copy(alpha = a), at(0.0, i.toDouble()), at(8.0, i.toDouble()), strokeWidth = 2f)
                    }
                }
                for ((i, p) in pts.withIndex()) {
                    drawCircle(Color.Black.copy(alpha = 0.5f), 22f, p)
                    drawCircle(if (i == active) Color(0xFFFFC107) else LineColors[i % 4], 16f, p)
                    drawCircle(Color.White, 16f, p, style = Stroke(3f))
                }
            }
        }
    }
    val preview = remember(corners, session.rotation) {
        BoardRecognizer.rectify(session.pixels, corners, session.rotation, 240)?.let { Bitmap.createBitmap(it, 240, 240, Bitmap.Config.ARGB_8888).asImageBitmap() }
    }
    if (preview != null) {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Image(preview, contentDescription = "Board as it will be read", modifier = Modifier.size(140.dp).clip(RoundedCornerShape(4.dp)))
            Text(
                "This is how the board will be read. White's pieces should be at the bottom and the bottom-left square should be a1. " +
                    "If not, rotate the view.",
                style = MaterialTheme.typography.bodySmall,
            )
        }
    }
}
