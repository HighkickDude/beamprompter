package com.beamprompter.update

import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import kotlin.coroutines.cancellation.CancellationException

class GitHubException(message: String) : IOException(message)

data class ReleaseAsset(val name: String, val size: Long, val downloadUrl: String)

data class Release(
    val tag: String,
    val name: String,
    val draft: Boolean,
    val prerelease: Boolean,
    val assets: List<ReleaseAsset>
)

data class AppBuild(val number: Int, val release: Release, val apk: ReleaseAsset)

/**
 * Reads public GitHub releases anonymously.
 * App builds are releases tagged build-N; speech models are releases tagged model-<id>.
 */
class GitHubReleases(private val repo: String) {

    fun listReleases(): List<Release> = parseReleases(getJson("/repos/$repo/releases?per_page=30"))

    fun releaseByTag(tag: String): Release = parseRelease(JSONObject(getJson("/repos/$repo/releases/tags/$tag")))

    /**
     * Downloads [asset] into [dest], resuming a partial download if one is there.
     * Calls [onProgress] with (bytes so far, total bytes).
     */
    fun download(asset: ReleaseAsset, dest: File, isActive: () -> Boolean, onProgress: (Long, Long) -> Unit) {
        dest.parentFile?.mkdirs()
        if (dest.exists() && dest.length() == asset.size) {
            onProgress(asset.size, asset.size)
            return
        }
        if (dest.exists() && dest.length() > asset.size) dest.delete()

        // Direct public asset links avoid an additional API request for every model file.
        val existing = dest.length()
        val conn = open(asset.downloadUrl).apply {
            setRequestProperty("Accept-Encoding", "identity")
            if (existing > 0) setRequestProperty("Range", "bytes=$existing-")
        }
        try {
            val code = conn.responseCode
            val append = code == 206
            if (code != 200 && code != 206) throw errorFor(code)
            if (append && conn.getHeaderField("Content-Range")?.startsWith("bytes $existing-") != true) {
                throw GitHubException("Unexpected file range. Try the download again.")
            }
            var done = if (append) existing else 0L
            conn.inputStream.use { input ->
                FileOutputStream(dest, append).use { out ->
                    val buffer = ByteArray(256 * 1024)
                    var lastReport = 0L
                    while (true) {
                        if (!isActive()) throw CancellationException("Download cancelled")
                        val n = input.read(buffer)
                        if (n < 0) break
                        out.write(buffer, 0, n)
                        done += n
                        if (done - lastReport > 1_000_000 || done == asset.size) {
                            onProgress(done, asset.size)
                            lastReport = done
                        }
                    }
                }
            }
            if (dest.length() != asset.size) {
                throw GitHubException("Download of ${asset.name} was cut short. Try again to resume it.")
            }
            onProgress(asset.size, asset.size)
        } finally {
            conn.disconnect()
        }
    }

    private fun getJson(path: String): String {
        val conn = open("https://api.github.com$path").apply {
            setRequestProperty("Accept", "application/vnd.github+json")
            setRequestProperty("X-GitHub-Api-Version", "2022-11-28")
        }
        try {
            val code = conn.responseCode
            if (code != 200) throw errorFor(code)
            return conn.inputStream.bufferedReader().use { it.readText() }
        } finally {
            conn.disconnect()
        }
    }

    private fun open(url: String): HttpURLConnection {
        return (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 20_000
            readTimeout = 60_000
            setRequestProperty("User-Agent", "BeamPrompter")
        }
    }

    private fun errorFor(code: Int) = GitHubException(
        when (code) {
            403, 429 -> "GitHub temporarily refused the request. Please try again later."
            404 -> "This release isn't available yet. Try again after it has been published."
            else -> "GitHub answered HTTP $code."
        }
    )

    companion object {
        private val BUILD_TAG = Regex("^build-(\\d+)$")

        fun parseReleases(json: String): List<Release> {
            val arr = JSONArray(json)
            return (0 until arr.length()).map { parseRelease(arr.getJSONObject(it)) }
        }

        fun parseRelease(o: JSONObject): Release {
            val assetsJson = o.optJSONArray("assets") ?: JSONArray()
            val assets = (0 until assetsJson.length()).map { i ->
                val a = assetsJson.getJSONObject(i)
                ReleaseAsset(a.getString("name"), a.getLong("size"), a.getString("browser_download_url"))
            }
            return Release(
                tag = o.optString("tag_name"),
                name = o.optString("name"),
                draft = o.optBoolean("draft"),
                prerelease = o.optBoolean("prerelease"),
                assets = assets
            )
        }

        /** The newest published app build: the highest build-N release that has an APK. */
        fun latestBuild(releases: List<Release>): AppBuild? = releases
            .filter { !it.draft && !it.prerelease }
            .mapNotNull { release ->
                val number = BUILD_TAG.find(release.tag)?.groupValues?.get(1)?.toIntOrNull() ?: return@mapNotNull null
                val apk = release.assets.firstOrNull { it.name.endsWith(".apk") } ?: return@mapNotNull null
                AppBuild(number, release, apk)
            }
            .maxByOrNull { it.number }
    }
}
