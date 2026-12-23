package com.sahalikhon.yoink.engine

import android.content.Context
import android.util.Log
import com.yausername.youtubedl_android.YoutubeDL
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import kotlin.coroutines.cancellation.CancellationException

enum class UpdatePhase { IDLE, CHECKING, UPDATING }

enum class UpdateResultKind { UP_TO_DATE, UPDATED, AVAILABLE, FAILED, UNSUPPORTED, BUSY }

data class UpdateResult(
    val kind: UpdateResultKind,
    val version: String? = null,
    val message: String? = null
)

data class UpdaterState(
    val phase: UpdatePhase = UpdatePhase.IDLE,
    val currentVersion: String? = null,
    val latestVersion: String? = null,
    val updateAvailable: Boolean = false,
    val lastCheckedAt: Long? = null,
    val lastResult: UpdateResult? = null
)

/**
 * Serialized yt-dlp updater for youtubedl-android 0.18.1.
 *
 * The old 0.14.0 library had no channel API, bundled yt-dlp 2022.09.01 and
 * Python 3.8, so its updater could never install a current yt-dlp. The
 * 0.18.1 library bundles Python 3.12 + QuickJS and exposes real
 * stable/nightly/master channels; this class always forwards the selected
 * channel to it.
 *
 * All operations wait on [opLock] instead of returning BUSY immediately, so
 * a first fetch that races the startup update waits for that update to
 * finish instead of probing with the stale engine. An update is only
 * refused while a yt-dlp process is actually executing ([isBusy]).
 */
class YtDlpUpdater(
    private val appContext: Context,
    private val engine: YtDlpEngine,
    private val isBusy: () -> Boolean
) {
    private companion object {
        const val TAG = "YtDlpUpdater"
        const val STABLE_API = "https://api.github.com/repos/yt-dlp/yt-dlp/releases/latest"
        const val NIGHTLY_API = "https://api.github.com/repos/yt-dlp/yt-dlp-nightly-builds/releases/latest"
        const val MASTER_API = "https://api.github.com/repos/yt-dlp/yt-dlp-master-builds/releases/latest"

        /** How long a successful update counts as current (persisted). */
        const val CURRENT_WINDOW_MS = 12L * 60L * 60L * 1000L

        const val KEY_CHANNEL = "last_success_channel"
        const val KEY_AT = "last_success_at"

        /** Bundled engine younger than this needs no blocking first update. */
        const val BUNDLED_FRESH_MS = 7L * 24L * 60L * 60L * 1000L
    }

    private val _state = MutableStateFlow(UpdaterState())
    val state: StateFlow<UpdaterState> = _state.asStateFlow()
    private val opLock = Mutex()

    // Persisted across process restarts: without this, every app restart
    // re-ran a blocking yt-dlp update check and the first fetch waited on
    // it (Likhon's ~30 s fetch, 15 Dec). Stored in its own prefs file so
    // the library's prefs migration never touches it.
    private val prefs = appContext.getSharedPreferences("yoink-updater", Context.MODE_PRIVATE)

    @Volatile private var lastSuccessfulChannel: EngineUpdateChannel? =
        prefs.getString(KEY_CHANNEL, null)?.let {
            runCatching { EngineUpdateChannel.valueOf(it) }.getOrNull()
        }
    @Volatile private var lastSuccessfulAt: Long = prefs.getLong(KEY_AT, 0L)

    private fun recordSuccess(channel: EngineUpdateChannel) {
        lastSuccessfulChannel = channel
        lastSuccessfulAt = System.currentTimeMillis()
        prefs.edit()
            .putString(KEY_CHANNEL, channel.name)
            .putLong(KEY_AT, lastSuccessfulAt)
            .apply()
    }

    /** Reads the installed yt-dlp version and publishes it. */
    suspend fun refreshVersion(): String? = opLock.withLock {
        withContext(Dispatchers.IO) {
            val v = runCatching {
                engine.ensureInitialized()
                readInstalledVersion()
            }.getOrNull() ?: engine.engineVersion()
            _state.update { it.copy(currentVersion = v) }
            v
        }
    }

    /**
     * Makes sure the engine is initialized and, when auto-update is on, that
     * a successful update for [channel] has completed in this process before
     * returning. Callers (first fetch, playlist probe, download job) await
     * this, so they never race the startup update.
     *
     * Returns null when auto-update is off (bundled/current engine is used
     * as-is). A FAILED/BUSY result does not block the caller: it may still
     * try with the installed engine and surface the real fetch error.
     */
    suspend fun ensureCurrent(channel: EngineUpdateChannel, autoUpdate: Boolean): UpdateResult? {
        if (!autoUpdate) {
            withContext(Dispatchers.IO) { engine.ensureInitialized() }
            return null
        }
        if (isCurrent(channel)) {
            return UpdateResult(UpdateResultKind.UP_TO_DATE, _state.value.currentVersion)
        }
        // First-ever run with a fresh bundled engine: the bundled nightly
        // is current enough, so do not make the first fetch wait ~30 s on
        // an update download. Record it as checked; the next window expiry
        // (or a fetch failure's force-update retry) updates for real.
        if (lastSuccessfulAt == 0L) {
            val fresh = withContext(Dispatchers.IO) {
                runCatching {
                    engine.ensureInitialized()
                    val installed = readInstalledVersion()
                    installed != null &&
                        compareVersions(installed, YtDlpEngine.BUNDLED_YTDLP_VERSION) >= 0 &&
                        bundledAgeMs(installed) in 0..BUNDLED_FRESH_MS
                }.getOrDefault(false)
            }
            if (fresh) {
                recordSuccess(channel)
                return UpdateResult(UpdateResultKind.UP_TO_DATE, _state.value.currentVersion)
            }
        }
        return update(channel, force = false)
    }

    /** True when a background update is due; fetching must never wait for it. */
    fun isUpdateDue(channel: EngineUpdateChannel, autoUpdate: Boolean): Boolean =
        autoUpdate && !isCurrent(channel)

    /**
     * Background-only update path. If a probe/download is executing, this
     * returns BUSY instead of replacing the engine underneath it; the next
     * idle opportunity can retry. Callers must not await this before fetch.
     */
    suspend fun updateInBackgroundIfDue(channel: EngineUpdateChannel, autoUpdate: Boolean): UpdateResult? {
        if (!isUpdateDue(channel, autoUpdate)) return null
        if (isBusy()) return UpdateResult(UpdateResultKind.BUSY)
        return ensureCurrent(channel, autoUpdate = true)
    }

    /** Compares installed vs latest published version for the channel. Does not install anything. */
    suspend fun checkForUpdate(channel: EngineUpdateChannel): UpdateResult = opLock.withLock {
        _state.update { it.copy(phase = UpdatePhase.CHECKING) }
        val result = withContext(Dispatchers.IO) {
            try {
                engine.ensureInitialized()
                val installed = readInstalledVersion()
                val latest = fetchLatestTag(apiFor(channel))
                val available = installed == null || compareVersions(latest, installed) > 0
                _state.update {
                    it.copy(
                        currentVersion = installed,
                        latestVersion = latest,
                        updateAvailable = available,
                        lastCheckedAt = System.currentTimeMillis()
                    )
                }
                if (available) UpdateResult(UpdateResultKind.AVAILABLE, latest)
                else UpdateResult(UpdateResultKind.UP_TO_DATE, installed)
            } catch (e: CancellationException) {
                throw e
            } catch (t: Throwable) {
                Log.w(TAG, "update check failed", t)
                UpdateResult(UpdateResultKind.FAILED, message = t.message)
            }
        }
        finish(result)
    }

    /**
     * Downloads/installs the newest yt-dlp for [channel] using the library's
     * channel-aware updater. Waits for any in-flight update/check. Unless
     * [force] is set, a channel already updated successfully in this process
     * is not downloaded again.
     */
    suspend fun update(channel: EngineUpdateChannel, force: Boolean = false): UpdateResult =
        opLock.withLock {
            if (!force && isCurrent(channel)) {
                return@withLock finish(
                    UpdateResult(UpdateResultKind.UP_TO_DATE, _state.value.currentVersion)
                )
            }
            if (isBusy()) {
                return@withLock finish(UpdateResult(UpdateResultKind.BUSY))
            }
            _state.update { it.copy(phase = UpdatePhase.UPDATING) }
            val result = withContext(Dispatchers.IO) {
                try {
                    engine.ensureInitialized()
                    val before = readInstalledVersion()
                    // Rollback safety: keep the working engine until the new
                    // one is verified readable; a half-written update must
                    // not brick fetching until the next successful update.
                    val backedUp = engine.backupInstalledYtDlp()
                    val status = try {
                        invokeLibraryUpdate(channel)
                    } catch (t: Throwable) {
                        if (backedUp) engine.restoreYtDlpBackup()
                        throw t
                    }
                    val after = readInstalledVersion()
                    if (after == null && backedUp && engine.restoreYtDlpBackup()) {
                        throw java.io.IOException(
                            "Updated yt-dlp was unreadable; restored previous version."
                        )
                    }
                    val afterVersion = after ?: before
                    _state.update {
                        it.copy(
                            currentVersion = afterVersion,
                            latestVersion = afterVersion ?: it.latestVersion,
                            updateAvailable = false,
                            lastCheckedAt = System.currentTimeMillis()
                        )
                    }
                    recordSuccess(channel)
                    if (status == "ALREADY_UP_TO_DATE") {
                        UpdateResult(UpdateResultKind.UP_TO_DATE, afterVersion)
                    } else {
                        UpdateResult(UpdateResultKind.UPDATED, afterVersion)
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (t: Throwable) {
                    Log.w(TAG, "update failed", t)
                    UpdateResult(UpdateResultKind.FAILED, message = t.message)
                }
            }
            finish(result)
        }

    // ------------------------------------------------------------------ internals

    private fun isCurrent(channel: EngineUpdateChannel): Boolean =
        lastSuccessfulChannel == channel &&
            System.currentTimeMillis() - lastSuccessfulAt < CURRENT_WINDOW_MS

    /** Age of a dated yt-dlp version ("2026.12.14.235905"), or -1 if unparsable. */
    private fun bundledAgeMs(version: String): Long {
        val p = version.split('.').map { it.toIntOrNull() ?: return -1L }
        if (p.size < 3) return -1L
        val cal = java.util.Calendar.getInstance(java.util.TimeZone.getTimeZone("UTC")).apply {
            clear()
            set(p[0], p[1] - 1, p[2])
        }
        return System.currentTimeMillis() - cal.timeInMillis
    }

    private fun finish(result: UpdateResult): UpdateResult {
        _state.update { it.copy(phase = UpdatePhase.IDLE, lastResult = result) }
        return result
    }

    private fun apiFor(channel: EngineUpdateChannel): String = when (channel) {
        EngineUpdateChannel.STABLE -> STABLE_API
        EngineUpdateChannel.NIGHTLY -> NIGHTLY_API
        EngineUpdateChannel.MASTER -> MASTER_API
    }

    /** Returns the library status name (DONE / ALREADY_UP_TO_DATE). */
    private fun invokeLibraryUpdate(channel: EngineUpdateChannel): String {
        val libraryChannel = when (channel) {
            EngineUpdateChannel.STABLE -> YoutubeDL.UpdateChannel.STABLE
            EngineUpdateChannel.NIGHTLY -> YoutubeDL.UpdateChannel.NIGHTLY
            EngineUpdateChannel.MASTER -> YoutubeDL.UpdateChannel.MASTER
        }
        return YoutubeDL.getInstance().updateYoutubeDL(appContext, libraryChannel)?.name ?: "DONE"
    }

    /**
     * Actual installed version from the yt-dlp file itself, falling back to
     * the library's recorded version. The file is authoritative: the
     * recorded value is absent for the bundled engine and can be stale if
     * the file was replaced.
     */
    private fun readInstalledVersion(): String? {
        engine.installedYtDlpVersion()?.let { return it }
        return runCatching {
            YoutubeDL.getInstance().version(appContext)?.trim()?.takeIf { it.isNotEmpty() }
        }.getOrNull()
    }

    private fun fetchLatestTag(api: String): String {
        val conn = (URL(api).openConnection() as HttpURLConnection).apply {
            connectTimeout = 10_000
            readTimeout = 15_000
            setRequestProperty("Accept", "application/vnd.github+json")
            setRequestProperty("User-Agent", "Nabbo-Android")
        }
        try {
            if (conn.responseCode !in 200..299) throw java.io.IOException("HTTP ${conn.responseCode}")
            val body = conn.inputStream.bufferedReader().use { it.readText() }
            return JSONObject(body).getString("tag_name").trim()
        } finally {
            conn.disconnect()
        }
    }

    /** Numeric dotted-version comparison ("2025.01.26" vs "2025.01.26.232857"). */
    internal fun compareVersions(a: String, b: String): Int {
        val pa = a.split('.', '-').map { it.filter(Char::isDigit).toLongOrNull() ?: 0L }
        val pb = b.split('.', '-').map { it.filter(Char::isDigit).toLongOrNull() ?: 0L }
        for (i in 0 until maxOf(pa.size, pb.size)) {
            val x = pa.getOrElse(i) { 0L }
            val y = pb.getOrElse(i) { 0L }
            if (x != y) return x.compareTo(y)
        }
        return 0
    }
}
