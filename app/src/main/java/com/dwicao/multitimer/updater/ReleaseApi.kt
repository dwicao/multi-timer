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

/**
 * GitHub Releases client for `dwicao/multi-timer` (latest published release).
 *
 * Core resolution deliberately avoids `api.github.com`: unauthenticated API
 * calls are limited to 60/hour per IP, so shared carrier/NAT addresses get
 * HTTP 403. Instead the tag is resolved from the github.com `/releases/latest`
 * redirect and asset URLs are constructed from CI's naming convention.
 * The API is used only as a best-effort enrichment (release notes) and as a
 * fallback parser; its failure never fails the check when the redirect worked.
 */
object ReleaseApi {
    const val LATEST_RELEASE_URL =
        "https://api.github.com/repos/dwicao/multi-timer/releases/latest"
    const val LATEST_WEB_URL =
        "https://github.com/dwicao/multi-timer/releases/latest"
    private const val APK_SUFFIX = "-release-testkey.apk"
    private const val USER_AGENT = "MultiTimer-Updater (Android)"

    /**
     * Resolve the latest release. Primary path is the github.com redirect
     * (no API quota); release notes are enriched best-effort via the API.
     * @throws IOException when both resolution paths fail (e.g. offline, HTTP 403).
     * @return parsed release, or null when no signed APK asset is published.
     */
    fun fetchLatest(): RemoteRelease? {
        val viaRedirect = try {
            fetchViaRedirect()
        } catch (e: Exception) {
            null
        }
        if (viaRedirect != null) {
            val notes = try {
                fetchLatestFromApi()?.let {
                    if (it.tagName == viaRedirect.tagName) it.notes else ""
                } ?: ""
            } catch (e: Exception) {
                ""
            }
            return if (notes.isNotBlank()) viaRedirect.copy(notes = notes) else viaRedirect
        }
        return fetchLatestFromApi()
    }

    /** Full API parse (fallback + notes enrichment). Throws IOException on HTTP errors. */
    fun fetchLatestFromApi(): RemoteRelease? {
        val text = httpGetText(LATEST_RELEASE_URL)
        return parseRelease(text)
    }

    private fun fetchViaRedirect(): RemoteRelease? {
        val conn = (URL(LATEST_WEB_URL).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 15_000
            readTimeout = 30_000
            instanceFollowRedirects = false
            setRequestProperty("User-Agent", USER_AGENT)
        }
        try {
            val code = conn.responseCode
            if (code !in REDIRECT_CODES) return null
            val tag = tagFromLocation(conn.getHeaderField("Location")) ?: return null
            val version = tag.removePrefix("v").removePrefix("V")
            val assetName = assetNameForVersion(version)
            val apkUrl = downloadUrlFor(tag, assetName)
            return RemoteRelease(
                tagName = tag,
                versionName = version,
                notes = "",
                apkUrl = apkUrl,
                apkAssetName = assetName,
                apkSizeBytes = bestEffortContentLength(apkUrl),
                checksumUrl = checksumUrlFor(apkUrl),
            )
        } finally {
            conn.disconnect()
        }
    }

    private fun bestEffortContentLength(urlStr: String): Long = try {
        val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
            requestMethod = "HEAD"
            connectTimeout = 10_000
            readTimeout = 15_000
            instanceFollowRedirects = true
            setRequestProperty("User-Agent", USER_AGENT)
        }
        try {
            if (conn.responseCode in 200..299) conn.contentLengthLong.coerceAtLeast(0L) else 0L
        } finally {
            conn.disconnect()
        }
    } catch (e: Exception) {
        0L
    }

    /** Extract `<tag>` from a `.../releases/tag/<tag>` redirect target (pure, JVM-testable). */
    fun tagFromLocation(location: String?): String? {
        if (location.isNullOrBlank()) return null
        val marker = "/releases/tag/"
        val index = location.indexOf(marker)
        if (index < 0) return null
        val tag = location.substring(index + marker.length)
            .substringBefore("/")
            .substringBefore("?")
            .substringBefore("#")
            .trim()
        return tag.takeIf { Version.parse(it) != null }
    }

    /** CI asset naming convention (see .github/workflows/ci.yml signing step). */
    fun assetNameForVersion(versionName: String): String =
        "multi-timer-$versionName-release-testkey.apk"

    fun downloadUrlFor(tag: String, assetName: String): String =
        "https://github.com/dwicao/multi-timer/releases/download/$tag/$assetName"

    fun checksumUrlFor(apkUrl: String): String = "$apkUrl.sha256"

    private val REDIRECT_CODES = setOf(301, 302, 303, 307, 308)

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
