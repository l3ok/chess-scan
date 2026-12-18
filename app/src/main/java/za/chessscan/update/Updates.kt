package za.chessscan.update

import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/** A newer release found on GitHub. [apiUrl] works with a token (private repo); [publicUrl] works without one. */
data class UpdateInfo(val version: Int, val tag: String, val notes: String, val apkName: String, val apiUrl: String, val publicUrl: String, val sizeBytes: Long)

interface UpdateSource {
    /** The newest release, or null when there is none. Blocking; throws [IOException] on network problems. */
    fun fetchLatest(token: String?): UpdateInfo?

    /** Downloads the APK into [dest]. Blocking. [progress] gets (bytes so far, total); return false from [keepGoing] to cancel. */
    fun download(info: UpdateInfo, token: String?, dest: File, progress: (Long, Long) -> Unit, keepGoing: () -> Boolean)
}

object GitHubReleases {
    /** Parses the JSON of "latest release"; the tag must look like v<number> and the release must carry an .apk. */
    fun parse(json: String): UpdateInfo? {
        val o = JSONObject(json)
        val tag = o.optString("tag_name")
        val version = tag.removePrefix("v").toIntOrNull() ?: return null
        val assets = o.optJSONArray("assets") ?: return null
        var best: JSONObject? = null
        for (i in 0 until assets.length()) {
            val a = assets.getJSONObject(i)
            if (a.optString("name").endsWith(".apk")) { best = a; break }
        }
        val a = best ?: return null
        return UpdateInfo(
            version, tag, o.optString("body").trim(), a.getString("name"),
            a.optString("url"), a.optString("browser_download_url"), a.optLong("size"),
        )
    }
}

class GitHubUpdateSource(private val repo: String) : UpdateSource {
    private fun open(url: String, token: String?, accept: String): HttpURLConnection {
        val c = URL(url).openConnection() as HttpURLConnection
        c.instanceFollowRedirects = false
        c.connectTimeout = 15_000; c.readTimeout = 30_000
        c.setRequestProperty("Accept", accept)
        c.setRequestProperty("User-Agent", "update-check")
        // The token is only ever sent to api.github.com, never to the storage host a download redirects to.
        if (!token.isNullOrBlank() && URL(url).host == "api.github.com") c.setRequestProperty("Authorization", "Bearer ${token.trim()}")
        return c
    }

    /** GET following up to 5 redirects by hand (so the token is not forwarded to another host). */
    private fun get(url: String, token: String?, accept: String): HttpURLConnection {
        var u = url
        repeat(6) {
            val c = open(u, token, accept)
            when (c.responseCode) {
                in 200..299 -> return c
                301, 302, 303, 307, 308 -> { u = c.getHeaderField("Location") ?: throw IOException("Redirect without a location"); c.disconnect() }
                401, 403 -> { c.disconnect(); throw IOException("GitHub refused access (${c.responseCode}); check the token in Settings") }
                404 -> { c.disconnect(); throw IOException("Release not found. If the repository is private, add a token in Settings") }
                else -> { val code = c.responseCode; c.disconnect(); throw IOException("GitHub answered $code") }
            }
        }
        throw IOException("Too many redirects")
    }

    override fun fetchLatest(token: String?): UpdateInfo? {
        val c = get("https://api.github.com/repos/$repo/releases/latest", token, "application/vnd.github+json")
        try { return GitHubReleases.parse(c.inputStream.bufferedReader().readText()) } finally { c.disconnect() }
    }

    override fun download(info: UpdateInfo, token: String?, dest: File, progress: (Long, Long) -> Unit, keepGoing: () -> Boolean) {
        val useApi = !token.isNullOrBlank() && info.apiUrl.isNotEmpty()
        val c = get(if (useApi) info.apiUrl else info.publicUrl, token, if (useApi) "application/octet-stream" else "*/*")
        val part = File(dest.parentFile, dest.name + ".part")
        dest.parentFile?.mkdirs()
        try {
            val total = c.contentLengthLong.takeIf { it > 0 } ?: info.sizeBytes
            var done = 0L
            c.inputStream.use { input ->
                part.outputStream().use { out ->
                    val buf = ByteArray(64 * 1024)
                    var lastReport = 0L
                    while (true) {
                        if (!keepGoing()) { part.delete(); return }
                        val n = input.read(buf)
                        if (n < 0) break
                        out.write(buf, 0, n); done += n
                        if (done - lastReport > 256 * 1024) { progress(done, total); lastReport = done }
                    }
                }
            }
            if (info.sizeBytes > 0 && done != info.sizeBytes) throw IOException("Download incomplete ($done of ${info.sizeBytes} bytes)")
            dest.delete()
            if (!part.renameTo(dest)) throw IOException("Could not save the download")
            progress(done, total)
        } catch (t: Throwable) { part.delete(); throw t } finally { c.disconnect() }
    }
}
