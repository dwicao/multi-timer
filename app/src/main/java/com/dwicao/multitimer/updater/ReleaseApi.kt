package com.dwicao.multitimer.updater

import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

data class RemoteRelease(
    val tagName: String,
    /** Tag without the leading `v`, e.g. `1.2.0`. */
    val versionName: String,
    val notes: String,
    val apkUrl: String,
    val apkAssetName: String,
    val apkSizeBytes: Long,
    val checksumUrl: String?,
)

/** GitHub Releases client for `dwicao/multi-timer` (latest published release). */
object ReleaseApi {
    const val LATEST_RELEASE_URL =
        "https://api.github.com/repos/dwicao/multi-timer/releases/latest"
    private const val APK_SUFFIX = "-release-testkey.apk"
    private const val USER_AGENT = "MultiTimer-Updater (Android)"

    /**
     * Fetch and parse the latest release.
     * @throws IOException on network failure or non-200 response.
     * @return parsed release, or null when no signed APK asset is published.
     */
    fun fetchLatest(): RemoteRelease? {
        val text = httpGetText(LATEST_RELEASE_URL)
        return parseRelease(text)
    }

    fun parseRelease(jsonText: String): RemoteRelease? {
        val root = JSONObject(jsonText)
        if (root.optBoolean("draft", false) || root.optBoolean("prerelease", false)) {
            return null
        }
        val tag = root.optString("tag_name")
        if (tag.isBlank()) return null
        val assets = root.optJSONArray("assets") ?: return null

        var apkUrl: String? = null
        var apkName: String? = null
        var apkSize = 0L
        var checksumUrl: String? = null
        for (i in 0 until assets.length()) {
            val asset = assets.getJSONObject(i)
            val name = asset.optString("name")
            val url = asset.optString("browser_download_url")
            when {
                name.endsWith(APK_SUFFIX) -> {
                    apkUrl = url
                    apkName = name
                    apkSize = asset.optLong("size", 0L)
                }
                apkName != null && name == "$apkName.sha256" -> checksumUrl = url
                name.endsWith(".apk.sha256") -> checksumUrl = url
            }
        }
        val name = apkName ?: return null
        val url = apkUrl ?: return null
        return RemoteRelease(
            tagName = tag,
            versionName = tag.removePrefix("v").removePrefix("V"),
            notes = root.optString("body", ""),
            apkUrl = url,
            apkAssetName = name,
            apkSizeBytes = apkSize,
            checksumUrl = checksumUrl,
        )
    }

    /** Small text download (the `.sha256` asset). Returns first-line, first-token trimmed content. */
    fun fetchChecksumHex(url: String): String? {
        val text = httpGetText(url).trim()
        val hash = text.split(Regex("\\s+")).firstOrNull() ?: return null
        return hash.lowercase().ifBlank { null }
    }

    fun httpGetText(urlStr: String): String {
        val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 15_000
            readTimeout = 30_000
            instanceFollowRedirects = true
            setRequestProperty("Accept", "application/vnd.github+json")
            setRequestProperty("User-Agent", USER_AGENT)
        }
        try {
            val code = conn.responseCode
            if (code !in 200..299) throw IOException("HTTP $code from $urlStr")
            return conn.inputStream.bufferedReader().use { it.readText() }
        } finally {
            conn.disconnect()
        }
    }

    /** Lowercase hex SHA-256 of [file]. */
    fun sha256Hex(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(16 * 1024)
            while (true) {
                val read = input.read(buffer)
                if (read == -1) break
                digest.update(buffer, 0, read)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }
}
