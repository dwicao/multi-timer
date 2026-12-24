package com.dwicao.multitimer.updater

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.core.content.FileProvider
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

sealed interface UpdateUiState {
    data object Idle : UpdateUiState
    data object Checking : UpdateUiState
    data class UpToDate(val currentVersion: String) : UpdateUiState
    data class Available(val release: RemoteRelease) : UpdateUiState
    data class Downloading(
        val percent: Int,
        val downloadedBytes: Long,
        val totalBytes: Long,
    ) : UpdateUiState

    data object Verifying : UpdateUiState
    data class ReadyToInstall(val file: File, val release: RemoteRelease) : UpdateUiState
    data class Error(val message: String) : UpdateUiState
}

/**
 * Owns update checking, throttling, download (with progress/cancel),
 * checksum verification, and the install handoff to the system installer.
 */
class UpdateManager(private val appContext: Context) {
    private val prefs = appContext.getSharedPreferences("updater", Context.MODE_PRIVATE)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val _state = MutableStateFlow<UpdateUiState>(UpdateUiState.Idle)
    val state: StateFlow<UpdateUiState> = _state.asStateFlow()

    private var downloadJob: Job? = null

    fun currentVersion(): String =
        try {
            @Suppress("DEPRECATION")
            appContext.packageManager.getPackageInfo(appContext.packageName, 0).versionName
                ?: "0.0.0"
        } catch (e: Exception) {
            "0.0.0"
        }

    /** Automatic check at most once per 24h; failures stay silent (back to Idle). */
    fun maybeAutoCheck() {
        val last = prefs.getLong(KEY_LAST_CHECK_MS, 0L)
        if (System.currentTimeMillis() - last < AUTO_CHECK_INTERVAL_MS) return
        checkNow(manual = false)
    }

    fun checkNow(manual: Boolean) {
        val current = _state.value
        if (current is UpdateUiState.Checking || current is UpdateUiState.Downloading) return
        scope.launch {
            _state.value = UpdateUiState.Checking
            try {
                val release = withContext(Dispatchers.IO) { ReleaseApi.fetchLatest() }
                prefs.edit().putLong(KEY_LAST_CHECK_MS, System.currentTimeMillis()).apply()
                when {
                    release == null -> fail(
                        "No signed APK is published for the latest release.", manual
                    )
                    Version.isNewer(release.versionName, currentVersion()) ->
                        _state.value = UpdateUiState.Available(release)
                    manual -> _state.value = UpdateUiState.UpToDate(currentVersion())
                    else -> _state.value = UpdateUiState.Idle
                }
            } catch (e: CancellationException) {
                _state.value = UpdateUiState.Idle
                throw e
            } catch (e: Exception) {
                fail(friendlyError(e), manual)
            }
        }
    }

    fun download(release: RemoteRelease) {
        downloadJob?.cancel()
        downloadJob = scope.launch {
            val outDir = File(appContext.cacheDir, "updates").apply { mkdirs() }
            val out = File(outDir, release.apkAssetName)
            _state.value = UpdateUiState.Downloading(0, 0, release.apkSizeBytes)
            try {
                downloadApk(release, out)
                _state.value = UpdateUiState.Verifying
                verifyChecksum(release, out)
                _state.value = UpdateUiState.ReadyToInstall(out, release)
            } catch (e: CancellationException) {
                out.delete()
                _state.value = UpdateUiState.Idle
                throw e
            } catch (e: Exception) {
                out.delete()
                _state.value = UpdateUiState.Error(
                    e.message ?: "Download failed."
                )
            }
        }
    }

    fun cancelDownload() {
        downloadJob?.cancel()
    }

    fun dismiss() {
        if (_state.value !is UpdateUiState.Downloading &&
            _state.value !is UpdateUiState.Verifying
        ) {
            _state.value = UpdateUiState.Idle
        }
    }

    /** Human-readable text for manual-check failures (auto-check stays silent). */
    private fun friendlyError(e: Exception): String {
        val message = e.message ?: return "Network error while checking for updates."
        return if (message.contains("403")) {
            "GitHub is currently rate-limiting update checks from this network " +
                "(HTTP 403). Try again later, or download the update manually " +
                "from the GitHub release page."
        } else {
            message
        }
    }

    private fun fail(message: String, manual: Boolean) {
        _state.value = if (manual) UpdateUiState.Error(message) else UpdateUiState.Idle
    }

    private suspend fun downloadApk(release: RemoteRelease, out: File) {
        val conn = (URL(release.apkUrl).openConnection() as HttpURLConnection).apply {
            connectTimeout = 15_000
            readTimeout = 30_000
            instanceFollowRedirects = true
            setRequestProperty("User-Agent", "MultiTimer-Updater (Android)")
        }
        try {
            val code = conn.responseCode
            if (code !in 200..299) throw IOException("HTTP $code while downloading update")
            val total = if (conn.contentLengthLong > 0) {
                conn.contentLengthLong
            } else {
                release.apkSizeBytes
            }
            var downloaded = 0L
            conn.inputStream.use { input ->
                out.outputStream().use { output ->
                    val buffer = ByteArray(16 * 1024)
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        val read = input.read(buffer)
                        if (read == -1) break
                        output.write(buffer, 0, read)
                        downloaded += read
                        val percent =
                            if (total > 0) ((downloaded * 100) / total).toInt() else 0
                        _state.value =
                            UpdateUiState.Downloading(percent, downloaded, total)
                    }
                }
            }
        } finally {
            conn.disconnect()
        }
    }

    private fun verifyChecksum(release: RemoteRelease, file: File) {
        val checksumUrl = release.checksumUrl
            ?: throw IOException("No checksum published for this release; refusing to install.")
        val expected = ReleaseApi.fetchChecksumHex(checksumUrl)
            ?: throw IOException("Published checksum is empty; refusing to install.")
        val actual = ReleaseApi.sha256Hex(file)
        if (!actual.equals(expected, ignoreCase = true)) {
            throw IOException("Checksum mismatch: download is corrupt or tampered with.")
        }
    }

    companion object {
        private const val KEY_LAST_CHECK_MS = "last_check_ms"
        private const val AUTO_CHECK_INTERVAL_MS = 24L * 60 * 60 * 1000
    }
}

/** System-installer handoff (API 26+ `canRequestPackageInstalls`, FileProvider URI). */
object UpdateInstaller {

    fun canInstall(context: Context): Boolean =
        context.packageManager.canRequestPackageInstalls()

    fun openInstallPermissionSettings(context: Context) {
        val intent = Intent(
            Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
            Uri.parse("package:${context.packageName}"),
        ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        runCatching { context.startActivity(intent) }.onFailure {
            // Fall back to the general unknown-sources list settings page.
            val fallback = Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            runCatching { context.startActivity(fallback) }
        }
    }

    fun openInstaller(context: Context, file: File) {
        val uri = FileProvider.getUriForFile(
            context, "${context.packageName}.fileprovider", file
        )
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(
                Intent.FLAG_GRANT_READ_URI_PERMISSION or
                    Intent.FLAG_ACTIVITY_NEW_TASK
            )
        }
        context.startActivity(intent)
    }
}
