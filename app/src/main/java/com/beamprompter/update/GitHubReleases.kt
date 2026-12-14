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

data class ReleaseAsset(val id: Long, val name: String, val size: Long)

data class Release(
    val tag: String,
    val name: String,
    val draft: Boolean,
    val prerelease: Boolean,
    val assets: List<ReleaseAsset>
)

data class AppBuild(val number: Int, val release: Release, val apk: ReleaseAsset)

/**
 * Talks to the GitHub Releases of this app's (private) repository with the user's read-only token.
 * App builds are releases tagged build-N; speech models are releases tagged model-<id>.
 */
class GitHubReleases(private val repo: String, private val token: () -> String) {

    fun listReleases(): List<Release> = parseReleases(getJson("/repos/$repo/releases?per_page=30"))

    fun releaseByTag(tag: String): Release = parseRelease(JSONObject(getJson("/repos/$repo/releases/tags/$tag")))

    /** Checks the token can read the repository's releases. */
    fun verifyAccess() {
        getJson("/repos/$repo")
    }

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

        // The API answers with a redirect to a short-lived storage URL. Follow it by hand so the
        // token is only ever sent to api.github.com.
        val api = open("https://api.github.com/repos/$repo/releases/assets/${asset.id}").apply {
            setRequestProperty("Accept", "application/octet-stream")
            instanceFollowRedirects = false
        }
        val location = try {
            when (val code = api.responseCode) {
                in 300..399 -> api.getHeaderField("Location") ?: throw GitHubException("GitHub sent no download link.")
                200 -> null
                else -> throw errorFor(code)
            }
        } finally {
            if (api.responseCode != 200) api.disconnect()
        }

        val existing = if (dest.exists()) dest.length() else 0L
        val conn = if (location == null) api else (URL(location).openConnection() as HttpURLConnection).apply {
            connectTimeout = 20_000
            readTimeout = 60_000
            if (existing > 0) setRequestProperty("Range", "bytes=$existing-")
        }
        try {
            val code = conn.responseCode
            val append = code == 206
            if (code != 200 && code != 206) throw GitHubException("Download failed (HTTP $code).")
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
        val t = token().trim()
        if (t.isEmpty()) throw GitHubException("Add your GitHub token in Settings first.")
        return (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 20_000
            readTimeout = 60_000
            setRequestProperty("Authorization", "Bearer $t")
            setRequestProperty("X-GitHub-Api-Version", "2022-11-28")
            setRequestProperty("User-Agent", "BeamPrompter")
        }
    }

    private fun errorFor(code: Int) = GitHubException(
        when (code) {
            401 -> "GitHub didn't accept the token. It may be mistyped or expired."
            403 -> "GitHub refused the request (HTTP 403). The token may lack Contents: read access, or the rate limit was hit."
            404 -> "Not found. Make sure the token has access to the $repo repository."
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
                ReleaseAsset(a.getLong("id"), a.getString("name"), a.optLong("size"))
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
