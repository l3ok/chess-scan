package za.chessscan

import android.app.Application
import android.content.Context
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.lifecycle.AndroidViewModel
import za.chessscan.engine.ProcessTransport
import za.chessscan.engine.UciEngine
import za.chessscan.online.HttpOnlineApi
import za.chessscan.online.Seat
import za.chessscan.train.ProgressStore
import za.chessscan.train.Puzzle
import za.chessscan.train.PuzzleThemes
import za.chessscan.train.TrainProgress
import za.chessscan.update.GitHubUpdateSource
import za.chessscan.ui.ChessTheme
import za.chessscan.ui.UpdateDialog
import za.chessscan.ui.WhatsNewDialog
import za.chessscan.ui.EditorScreen
import za.chessscan.ui.MainScreen
import za.chessscan.ui.ScanScreen
import za.chessscan.vision.ScanCoordinator
import java.io.File

class PrefsSettings(ctx: Context) : SettingsStore {
    private val p = ctx.getSharedPreferences("settings", Context.MODE_PRIVATE)
    override fun load(): Settings {
        val d = Settings()
        return Settings(
            thinkSeconds = p.getInt("think", d.thinkSeconds), opponentElo = p.getInt("elo", d.opponentElo),
            showHints = p.getBoolean("hints", d.showHints), lines = p.getInt("lines", d.lines),
            saveSamples = p.getBoolean("samples", d.saveSamples),
            themeMode = runCatching { ThemeMode.valueOf(p.getString("themeMode", null) ?: "") }.getOrDefault(d.themeMode),
            palette = runCatching { Palette.valueOf(p.getString("palette", null) ?: "") }.getOrDefault(d.palette),
            lastSeenVersion = p.getInt("lastSeen", d.lastSeenVersion),
            autoUpdateCheck = p.getBoolean("autoUpdate", d.autoUpdateCheck), updateToken = p.getString("updateToken", "") ?: "",
            lastUpdateCheckMs = p.getLong("lastUpdateCheck", 0), skippedVersion = p.getInt("skippedVersion", 0),
        )
    }
    override fun save(s: Settings) {
        p.edit().putInt("think", s.thinkSeconds).putInt("elo", s.opponentElo).putBoolean("hints", s.showHints).putInt("lines", s.lines).putBoolean("samples", s.saveSamples)
            .putString("themeMode", s.themeMode.name).putString("palette", s.palette.name).putInt("lastSeen", s.lastSeenVersion)
            .putBoolean("autoUpdate", s.autoUpdateCheck).putString("updateToken", s.updateToken).putLong("lastUpdateCheck", s.lastUpdateCheckMs).putInt("skippedVersion", s.skippedVersion).apply()
    }
}

/** Remembers the online game in progress, so it survives the app being closed. */
class PrefsSession(ctx: Context) : SessionStore {
    private val p = ctx.getSharedPreferences("online", Context.MODE_PRIVATE)
    override fun load(): Seat? {
        val code = p.getString("code", null) ?: return null
        val secret = p.getString("secret", null) ?: return null
        return Seat(code, secret, p.getBoolean("white", true), p.getString("clock", "none") ?: "none")
    }
    override fun save(seat: Seat?) {
        if (seat == null) p.edit().clear().apply()
        else p.edit().putString("code", seat.code).putString("secret", seat.secret).putBoolean("white", seat.white).putString("clock", seat.clockKey).apply()
    }
}

/** Puzzles solved, drills done and opening review dates; kept as one small text value. */
class PrefsProgress(ctx: Context) : ProgressStore {
    private val p = ctx.getSharedPreferences("train", Context.MODE_PRIVATE)
    override fun load(): TrainProgress = TrainProgress.decode(p.getString("progress", null))
    override fun save(p: TrainProgress) { this.p.edit().putString("progress", p.encode()).apply() }
}

class MainViewModel(app: Application) : AndroidViewModel(app) {
    private val handler = Handler(Looper.getMainLooper())
    val controller = AppController(
        engineFactory = {
            // The engine ships as libstockfish.so so that Android extracts it somewhere executable.
            val bin = File(app.applicationInfo.nativeLibraryDir, "libstockfish.so")
            if (!bin.exists()) null else {
                val threads = (Runtime.getRuntime().availableProcessors() / 2).coerceIn(1, 4)
                UciEngine(ProcessTransport(listOf(bin.absolutePath)), threads = threads, hashMb = 64)
            }
        },
        settingsStore = PrefsSettings(app),
        updateSource = GitHubUpdateSource("l3ok/chess-scan"),
        onlineApi = HttpOnlineApi(),
        sessionStore = PrefsSession(app),
        puzzleSource = { runCatching { app.assets.open("puzzles.tsv").bufferedReader().use { PuzzleThemes.parse(it.readText()) } }.getOrDefault(emptyList()) },
        progressStore = PrefsProgress(app),
        post = { r -> if (Looper.myLooper() == Looper.getMainLooper()) r() else handler.post(r) },
    ).also { it.start() }

    val scan = ScanCoordinator(app)

    val versionCode: Int = runCatching {
        androidx.core.content.pm.PackageInfoCompat.getLongVersionCode(app.packageManager.getPackageInfo(app.packageName, 0)).toInt()
    }.getOrDefault(0)

    init {
        val dir = File(app.cacheDir, "updates")
        controller.updateDir = dir
        // Downloads of versions that are installed already are just clutter.
        dir.listFiles()?.forEach { f ->
            val n = Regex("""chess-scan-v(\d+)\.apk""").matchEntire(f.name)?.groupValues?.get(1)?.toIntOrNull()
            if (n == null || n <= versionCode) f.delete()
        }
        controller.verifyApk = { file, info ->
            @Suppress("DEPRECATION")
            val pi = app.packageManager.getPackageArchiveInfo(file.absolutePath, 0)
            when {
                pi == null -> "The downloaded file is not a valid app"
                pi.packageName != app.packageName -> "The downloaded file is not Chess Scan"
                androidx.core.content.pm.PackageInfoCompat.getLongVersionCode(pi).toInt() != info.version -> "The downloaded file has the wrong version"
                else -> null
            }
        }
        if (versionCode > 0) { controller.checkWhatsNew(versionCode); controller.checkForUpdate(versionCode) }
        controller.restoreOnline()
    }
    init {
        controller.onPhotoBoardConfirmed = { pos -> if (controller.state.value.settings.saveSamples) scan.saveSample(pos) }
    }

    override fun onCleared() { controller.shutdown() }
}

class MainActivity : ComponentActivity() {
    private val vm: MainViewModel by viewModels()

    private fun shareScans() {
        val zip = vm.scan.zipSamples() ?: run { vm.controller.showMessage("No saved scans yet"); return }
        val uri = androidx.core.content.FileProvider.getUriForFile(this, "$packageName.files", zip)
        val send = android.content.Intent(android.content.Intent.ACTION_SEND).apply {
            type = "application/zip"; putExtra(android.content.Intent.EXTRA_STREAM, uri)
            addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        startActivity(android.content.Intent.createChooser(send, "Share saved scans"))
    }

    private fun installApk(file: File) {
        if (!packageManager.canRequestPackageInstalls()) {
            vm.controller.showMessage("Allow Chess Scan to install apps, come back, and tap Install again")
            startActivity(android.content.Intent(android.provider.Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, android.net.Uri.parse("package:$packageName")))
            return
        }
        val uri = androidx.core.content.FileProvider.getUriForFile(this, "$packageName.files", file)
        startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
        })
    }

    /** chessscan://join/CODE or https://<server>/j/CODE */
    private fun handleLink(intent: android.content.Intent?) {
        val data = intent?.data ?: return
        val code = when {
            data.scheme == "chessscan" && data.host == "join" -> data.pathSegments.firstOrNull()
            data.pathSegments.size == 2 && data.pathSegments[0] == "j" -> data.pathSegments[1]
            else -> null
        } ?: return
        intent.data = null
        vm.controller.onlineJoin(code)
    }

    override fun onNewIntent(intent: android.content.Intent) { super.onNewIntent(intent); handleLink(intent) }

    private fun shareText(text: String) {
        val send = android.content.Intent(android.content.Intent.ACTION_SEND).apply { type = "text/plain"; putExtra(android.content.Intent.EXTRA_TEXT, text) }
        startActivity(android.content.Intent.createChooser(send, "Invite a friend"))
    }

    override fun onDestroy() { vm.controller.onInstallReady = null; super.onDestroy() }

    override fun onStop() { super.onStop(); vm.controller.pause() }
    override fun onStart() { super.onStart(); vm.controller.resume() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        vm.controller.onInstallReady = ::installApk
        handleLink(intent)
        setContent {
            val themeState by vm.controller.state.collectAsState()
            ChessTheme(themeState.settings.themeMode, themeState.settings.palette) {
                val state = themeState
                val editor = state.editor
                BackHandler(enabled = editor != null) { vm.controller.editorCancel() }
                BackHandler(enabled = editor == null && state.scan != null) { vm.scan.clear(); vm.controller.closeScan() }
                BackHandler(enabled = editor == null && state.scan == null && state.train != null) { vm.controller.trainer.exit() }
                if (state.whatsNew.isNotEmpty()) WhatsNewDialog(state.whatsNew, vm.controller::dismissWhatsNew)
                else if (state.update.dialog && state.update.available != null) UpdateDialog(state.update, vm.controller)
                when {
                    editor != null -> EditorScreen(editor, vm.controller)
                    state.scan != null -> ScanScreen(vm.controller, vm.scan)
                    else -> MainScreen(state, vm.controller, onScan = { vm.scan.clear(); vm.controller.openScan() },
                        savedScans = { vm.scan.sampleCount() }, onShareScans = ::shareScans,
                        onCheckUpdate = { vm.controller.checkForUpdate(vm.versionCode, manual = true) }, version = vm.versionCode, onShareText = ::shareText)
                }
            }
        }
    }
}
