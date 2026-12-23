package com.sahalikhon.yoink.engine

import android.content.Context
import android.util.Log
import com.sahalikhon.yoink.data.model.VideoInfo
import com.yausername.ffmpeg.FFmpeg
import com.yausername.youtubedl_android.YoutubeDL
import com.yausername.youtubedl_android.YoutubeDLRequest
import com.yausername.youtubedl_android.YoutubeDLResponse
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import java.util.zip.ZipFile
import kotlin.coroutines.cancellation.CancellationException

/**
 * Wrapper around youtubedl-android 0.18.1 (Python 3.12, QuickJS JS runtime,
 * bundled yt-dlp nightly 2026.12.14.235905 via res/raw/ytdlp override,
 * channel-aware updater).
 *
 * Every yt-dlp argument is written to a per-job config file passed with
 * --config-location, so repeated flags and arbitrary values are safe and no
 * shell is ever involved. The library itself appends --js-runtimes
 * quickjs:<libqjs.so> and --ffmpeg-location to every invocation, which
 * current yt-dlp needs for YouTube's JS challenges. The probe removes only
 * the tv_samsung client from yt-dlp's maintained default set; it does not
 * pin a single client, so format/subtitle completeness stays with upstream.
 */
class YtDlpEngine(private val appContext: Context) {

    companion object {
        private const val TAG = "YtDlpEngine"
        const val MAX_PLAYLIST_ENTRIES = 500
        const val DEFAULT_TEMPLATE = "%(title).150B [%(id)s].%(ext)s"

        /**
         * yt-dlp version bundled with the app. app/src/main/res/raw/ytdlp
         * overrides the library AAR resource (which carried 2025.11.12)
         * with a current nightly, so a fresh install can fetch before any
         * in-app update. Keep this constant in sync when refreshing that file.
         */
        const val BUNDLED_YTDLP_VERSION = "2026.12.14.235905"
        fun processIdFor(jobId: Long) = "yoink-job-$jobId"

        private val URL_RE = Regex("^https?://\\S+$", RegexOption.IGNORE_CASE)
        private val FORMAT_ID_RE = Regex("^[A-Za-z0-9._\\-+/]{1,80}$")
        private val LANG_RE = Regex("^[A-Za-z]{2,3}(-[A-Za-z0-9]{2,8})*(\\.\\*)?$")
        private val ITEM_PART_RE = Regex("^-?\\d+(-\\d*)?(:-?\\d*){0,2}$")
        private val SPONSORBLOCK_CATEGORIES = setOf(
            "sponsor", "intro", "outro", "selfpromo", "preview", "filler",
            "interaction", "music_offtopic", "poi_highlight", "chapter",
            "exclusive_access", "hook", "all", "default"
        )
        private val AUDIO_FORMATS = setOf("best", "aac", "alac", "flac", "m4a", "mp3", "opus", "vorbis", "wav")
        private val VIDEO_CONTAINERS = setOf("mp4", "mkv", "webm", "flv", "ogg")
        private val CLIP_TIME_RE = Regex("""^\d+(:\d{1,2}){0,2}(\.\d+)?$""")
    }

    private val initLock = Any()
    @Volatile private var initialized = false
    @Volatile private var ffmpegInitialized = false
    private val active: MutableSet<Long> = ConcurrentHashMap.newKeySet()
    private val canceled: MutableSet<Long> = ConcurrentHashMap.newKeySet()
    private val probeSeq = AtomicLong(0)
    private val executing = AtomicInteger(0)

    /** True while any yt-dlp process (probe, download, version) is running. */
    val isExecuting: Boolean get() = executing.get() > 0

    // ------------------------------------------------------------------ init

    /**
     * Initialises yt-dlp/Python only. FFmpeg extraction is deliberately not
     * on the fetching path: a metadata probe never muxes or converts, and
     * paying FFmpeg init before the format page is pure delay.
     */
    fun ensureInitialized() {
        if (initialized) return
        synchronized(initLock) {
            if (initialized) return
            try {
                prepareInstalledYtDlp()
                YoutubeDL.getInstance().init(appContext)
                initialized = true
            } catch (e: EngineException) {
                throw e
            } catch (t: Throwable) {
                // Error (NoClassDefFoundError, UnsatisfiedLinkError, OOM)
                // must surface as an in-app engine error, never a crash.
                throw EngineException(ErrorKind.NOT_INITIALIZED, t.message, cause = t)
            }
        }
    }

    /** FFmpeg is initialised lazily, immediately before a real download. */
    fun ensureFfmpegInitialized() {
        ensureInitialized()
        if (ffmpegInitialized) return
        synchronized(initLock) {
            if (ffmpegInitialized) return
            try {
                prepareFfmpegExtraction()
                FFmpeg.getInstance().init(appContext)
                val lib = ffmpegExtractedLib()
                if (!lib.isFile || lib.length() == 0L) {
                    throw EngineException(
                        ErrorKind.NOT_INITIALIZED,
                        "FFmpeg libraries missing after extraction: ${lib.absolutePath}"
                    )
                }
                ffmpegInitialized = true
            } catch (e: EngineException) {
                throw e
            } catch (t: Throwable) {
                throw EngineException(ErrorKind.NOT_INITIALIZED, t.message, cause = t)
            }
        }
    }

    private fun ffmpegExtractedLib(): File = File(
        appContext.noBackupFilesDir,
        "youtubedl-android/packages/ffmpeg/usr/lib/libavcodec.so"
    )

    /**
     * Upgrade guard: an older build's extracted FFmpeg (versioned .so names)
     * or a half-finished extraction must not be trusted just because the
     * library's version preference matches. If the core library the bundled
     * libffmpeg.so actually links against is absent, clear the extracted
     * tree and the version preference so FFmpeg.init re-extracts the bundle
     * shipped in this APK.
     */
    private fun prepareFfmpegExtraction() {
        val lib = ffmpegExtractedLib()
        if (lib.isFile && lib.length() > 0L) return
        val dir = File(appContext.noBackupFilesDir, "youtubedl-android/packages/ffmpeg")
        if (dir.exists()) {
            Log.w(TAG, "FFmpeg core library missing; clearing stale extraction for re-extract")
            dir.deleteRecursively()
            runCatching {
                appContext.getSharedPreferences("youtubedl-android", Context.MODE_PRIVATE)
                    .edit().remove("ffmpegLibVersion").apply()
            }
        }
    }

    /** Background warm-up for app start / configure sheet; never fetches a link. */
    suspend fun prewarm() = withContext(Dispatchers.IO) { ensureInitialized() }

    /** The yt-dlp zipapp the library executes (app-private, writable). */
    private fun ytDlpFile(): File =
        File(appContext.noBackupFilesDir, "youtubedl-android/yt-dlp/yt-dlp")

    /** Actual version inside the installed yt-dlp file, or null if absent/unreadable. */
    fun installedYtDlpVersion(): String? {
        val file = ytDlpFile()
        if (!file.isFile || file.length() == 0L) return null
        return runCatching {
            ZipFile(file).use { zip ->
                val entry = zip.getEntry("yt_dlp/version.py") ?: return@use null
                val text = zip.getInputStream(entry).bufferedReader().use { it.readText() }
                Regex("""__version__\s*=\s*['"]([^'"]+)['"]""").find(text)?.groupValues?.get(1)
            }
        }.getOrNull()
    }

    /** Copy of the working yt-dlp kept for update rollback. */
    private fun ytDlpBackupFile(): File =
        File(appContext.noBackupFilesDir, "youtubedl-android/yt-dlp/yt-dlp.bak")

    /** Snapshot the current working yt-dlp before an update replaces it. */
    fun backupInstalledYtDlp(): Boolean = runCatching {
        val file = ytDlpFile()
        if (!file.isFile || file.length() == 0L) return false
        file.copyTo(ytDlpBackupFile(), overwrite = true)
        true
    }.getOrDefault(false)

    /** Restore the pre-update yt-dlp after a failed/corrupt update. */
    fun restoreYtDlpBackup(): Boolean = runCatching {
        val backup = ytDlpBackupFile()
        if (!backup.isFile || backup.length() == 0L) return false
        backup.copyTo(ytDlpFile(), overwrite = true)
        installedYtDlpVersion() != null
    }.getOrDefault(false)

    /**
     * Upgrade migration: an older Yoink build may have left a yt-dlp older
     * than the one bundled now (the 0.14.0 library bundled 2022.09.01, and
     * its Python 3.8 could not run a current yt-dlp). The library only
     * extracts its bundled yt-dlp when the file is absent, so a stale or
     * corrupt file is removed here and the recorded update version cleared,
     * letting init extract the bundled engine and the updater fetch the
     * channel's latest. A newer installed yt-dlp is kept.
     */
    private fun prepareInstalledYtDlp() {
        val file = ytDlpFile()
        if (!file.isFile) return
        val version = installedYtDlpVersion()
        if (version != null && compareVersions(version, BUNDLED_YTDLP_VERSION) >= 0) return
        Log.i(TAG, "Replacing stale yt-dlp (${version ?: "unreadable"}) with bundled $BUNDLED_YTDLP_VERSION")
        if (!file.delete()) {
            Log.w(TAG, "Could not delete stale yt-dlp at ${file.absolutePath}")
            return
        }
        runCatching {
            appContext.getSharedPreferences("youtubedl-android", Context.MODE_PRIVATE)
                .edit()
                .remove("dlpVersion")
                .remove("dlpVersionName")
                .apply()
        }
    }

    private fun compareVersions(a: String, b: String): Int {
        val pa = a.split('.', '-').map { it.filter(Char::isDigit).toLongOrNull() ?: 0L }
        val pb = b.split('.', '-').map { it.filter(Char::isDigit).toLongOrNull() ?: 0L }
        for (i in 0 until maxOf(pa.size, pb.size)) {
            val x = pa.getOrElse(i) { 0L }
            val y = pb.getOrElse(i) { 0L }
            if (x != y) return x.compareTo(y)
        }
        return 0
    }

    /** Real installed yt-dlp version (the library only records it after an update). */
    suspend fun engineVersion(): String? = withContext(Dispatchers.IO) {
        runCatching {
            ensureInitialized()
            val req = YoutubeDLRequest(emptyList<String>())
            req.addOption("--version")
            executeReflective(req, "yoink-version-${probeSeq.incrementAndGet()}") { _, _, _ -> }
                .out?.lineSequence()?.firstOrNull { it.isNotBlank() }?.trim()
        }.getOrNull()
    }

    // ------------------------------------------------------------------ info / formats / playlists

    /** Single video (or a playlist summary when the URL is a pure playlist) mapped to Part 2 VideoInfo. */
    suspend fun fetchInfo(url: String, settings: EngineSettings): VideoInfo =
        Part2Bridge.toVideoInfo(fetchProbe(url, settings, playlistItems = null, singleOnly = true))

    /** Playlist expansion: flat entries only (no per-item format fetch). */
    suspend fun fetchPlaylistEntries(
        url: String,
        playlistItems: String?,
        settings: EngineSettings
    ): List<ProbeEntry> {
        val info = fetchProbe(url, settings, playlistItems, singleOnly = false)
        if (info.isPlaylist) {
            if (info.entries.size > MAX_PLAYLIST_ENTRIES) {
                Log.w(TAG, "Playlist truncated to $MAX_PLAYLIST_ENTRIES of ${info.entries.size} entries")
            }
            return info.entries.take(MAX_PLAYLIST_ENTRIES)
        }
        val self = info.url ?: url
        return listOf(
            ProbeEntry(1, info.id, self, info.title, info.uploader, info.durationSec, info.thumbnail)
        )
    }

    suspend fun fetchProbe(
        url: String,
        settings: EngineSettings,
        playlistItems: String?,
        singleOnly: Boolean,
        fastProbe: Boolean = true
    ): ProbeInfo = withContext(Dispatchers.IO) {
        val startedAt = System.nanoTime()
        val cleanUrl = requireHttpUrl(url)
        ensureInitialized()
        val initMs = (System.nanoTime() - startedAt) / 1_000_000
        val pid = "yoink-probe-${probeSeq.incrementAndGet()}"
        val dir = File(appContext.cacheDir, "yoink-probe").apply { mkdirs() }
        val argFile = File(dir, "$pid.conf")
        try {
            ArgFile.write(argFile, buildProbeArgs(settings, playlistItems, singleOnly, fastProbe))
            val request = newRequest(cleanUrl, argFile)
            val response = guarded(pid) { executeReflective(request, pid) { _, _, _ -> } }
            val extractMs = (System.nanoTime() - startedAt) / 1_000_000
            val parsed = ProbeParser.parse(response.out ?: "")
            val totalMs = (System.nanoTime() - startedAt) / 1_000_000
            Log.i(TAG, "probe timing init=${initMs}ms extract=${extractMs}ms total=${totalMs}ms formats=${parsed.formats.size}")
            return@withContext parsed
        } catch (e: EngineException) {
            throw e
        } catch (e: CancellationException) {
            throw e
        } catch (t: Throwable) {
            throw wrap(t, emptyList())
        } finally {
            argFile.delete()
        }
    }

    // ------------------------------------------------------------------ download

    /**
     * Runs one yt-dlp download into [workDir] (the job's private directory) and reports progress.
     * Blocking work runs on Dispatchers.IO; coroutine cancellation or [cancel] kills the process.
     */
    suspend fun download(
        jobId: Long,
        request: EngineRequest,
        settings: EngineSettings,
        workDir: File,
        infoJsonFile: File? = null,
        onProgress: (ProgressUpdate) -> Unit
    ): DownloadOutcome {
        // Pinterest's HLS byte-range segments break under --http-chunk-size /
        // parallel fragments ("Conflicting range (start=X > end=X-1)" on
        // every fragment, then "The downloaded file is empty"), so known
        // Pinterest hosts go straight to safe args. Any other site hitting
        // the same failure retries once with safe args instead of failing.
        val safeFirst = isRangeSensitiveHost(request.url)
        // aria2 is an accelerator, never a single point of failure: if the
        // pack is not downloaded yet, kick the background fetch and use the
        // built-in downloader now; if an aria2 download fails for any
        // reason, retry once without it before surfacing an error.
        val aria2Used = settings.useAria2 && !safeFirst && aria2Ready()
        if (settings.useAria2 && !aria2Used) {
            Aria2Pack.ensureAsync(appContext, unmeteredOnly = settings.wifiOnly)
        }
        try {
            return downloadOnce(jobId, request, settings, workDir, infoJsonFile, safeFirst, onProgress)
        } catch (e: EngineException) {
            if (e.kind == ErrorKind.CANCELED) throw e
            if (aria2Used) {
                Log.w(TAG, "aria2 download failed for ${request.url}; retrying without aria2")
                cleanPartialOutputs(workDir)
                return downloadOnce(
                    jobId, request, settings.copy(useAria2 = false),
                    workDir, infoJsonFile, safeFirst, onProgress
                )
            }
            if (safeFirst || !isRangeFailure(e)) throw e
            Log.w(TAG, "Range failure for ${request.url}; retrying once with safe args")
            cleanPartialOutputs(workDir)
            return downloadOnce(jobId, request, settings, workDir, infoJsonFile, true, onProgress)
        }
    }

    private fun isRangeFailure(e: EngineException): Boolean {
        if (e.kind == ErrorKind.NO_OUTPUT) return true
        val text = (e.detail.orEmpty() + "\n" + e.log.joinToString("\n"))
        return text.contains("Conflicting range", ignoreCase = true) ||
            text.contains("downloaded file is empty", ignoreCase = true)
    }

    private fun isRangeSensitiveHost(rawUrl: String): Boolean {
        val host = runCatching { android.net.Uri.parse(rawUrl).host }
            .getOrNull()?.lowercase() ?: return false
        return host == "pin.it" || host == "pinterest.com" ||
            host.endsWith(".pinterest.com") ||
            Regex("""(^|\.)pinterest\.[a-z]{2,3}(\.[a-z]{2})?$""").containsMatchIn(host)
    }

    /** Removes temp/empty outputs so the safe retry cannot resume a bad range. */
    private fun cleanPartialOutputs(workDir: File) {
        workDir.walkTopDown().forEach { f ->
            if (f.isFile && (f.length() == 0L || f.name.endsWith(".part") ||
                    f.name.endsWith(".ytdl") || f.name.endsWith(".aria2") || ".part-Frag" in f.name)
            ) runCatching { f.delete() }
        }
    }

    private suspend fun downloadOnce(
        jobId: Long,
        request: EngineRequest,
        settings: EngineSettings,
        workDir: File,
        infoJsonFile: File?,
        safeMode: Boolean,
        onProgress: (ProgressUpdate) -> Unit
    ): DownloadOutcome {
        val url = requireHttpUrl(request.url)
        ensureFfmpegInitialized()
        workDir.mkdirs()
        val pid = processIdFor(jobId)
        val argFile = File(workDir, ".yoink-args-$jobId.conf")
        val args = buildDownloadArgs(request, settings, workDir, infoJsonFile, safeMode)
        val tracker = ProgressTracker(expectedStages(request), onProgress)
        // Snapshot pre-existing outputs: a stale file from an earlier run must
        // not count as this run's success (unless yt-dlp says it already
        // downloaded it). .part files are temp and excluded, so resume works.
        val before = OutputFiles.collect(workDir)
            .associate { it.absolutePath to (it.length() to it.lastModified()) }
        active.add(jobId)
        try {
            // A cancel/pause signalled before the engine started (race with
            // the manager) must not be cleared here.
            if (canceled.contains(jobId)) throw EngineException(ErrorKind.CANCELED)
            ArgFile.write(argFile, args)
            // With --load-info-json the URL must NOT also be passed, or
            // yt-dlp would process the video twice.
            val ytRequest = if (infoJsonFile != null) {
                YoutubeDLRequest(emptyList<String>()).apply {
                    addOption("--config-location", argFile.absolutePath)
                }
            } else newRequest(url, argFile)
            tracker.emitStarting()
            if (canceled.contains(jobId)) throw EngineException(ErrorKind.CANCELED)
            val response = guarded(pid) {
                executeReflective(ytRequest, pid) { progress, eta, line ->
                    tracker.onCallback(progress, eta, line)
                    if (canceled.contains(jobId)) destroy(pid)
                }
            }
            if (canceled.contains(jobId)) throw EngineException(ErrorKind.CANCELED)
            (response.out ?: "").lineSequence().filter { it.isNotBlank() }.forEach { tracker.appendLog(it) }
            val logText = tracker.logTail().joinToString("\n")
            val archiveHit = logText.contains("already been recorded in the archive", ignoreCase = true)
            val alreadyOnDisk = logText.contains("has already been downloaded", ignoreCase = true)
            val all = OutputFiles.collect(workDir).filter { it.length() > 0L }
            val fresh = all.filter { f ->
                val prev = before[f.absolutePath]
                prev == null || prev.first != f.length() || prev.second != f.lastModified()
            }
            // Existing files only count when yt-dlp itself confirmed them
            // (already-downloaded / archive), never as silent stale success.
            val files = if (fresh.isNotEmpty()) fresh else if (alreadyOnDisk || archiveHit) all else emptyList()
            val hasMedia = files.any { !OutputFiles.isSide(it.name) }
            if (files.isEmpty() || (archiveHit && !hasMedia)) {
                if (archiveHit) {
                    return DownloadOutcome(
                        emptyList(), null, tracker.logTail(),
                        skippedAlreadyDownloaded = true,
                        note = "Already downloaded (in download archive); skipped."
                    )
                }
                throw EngineException(ErrorKind.NO_OUTPUT, null, tracker.logTail())
            }
            val main = OutputFiles.pickMain(files, request.mode)
            if (main.length() == 0L) {
                throw EngineException(ErrorKind.NO_OUTPUT, "Downloaded file is empty (0 bytes).", tracker.logTail())
            }
            return DownloadOutcome(files, main, tracker.logTail())
        } catch (e: EngineException) {
            throw e
        } catch (e: CancellationException) {
            throw e
        } catch (t: Throwable) {
            if (canceled.contains(jobId) || isCancelThrowable(t)) throw EngineException(ErrorKind.CANCELED)
            val wrapped = wrap(t, tracker.logTail())
            // Salvage: postprocess (merge/convert/embed) can fail after the
            // media itself downloaded fine. Deliver the finished media file
            // instead of failing the whole job and losing it.
            if (wrapped.kind == ErrorKind.POSTPROCESS) {
                val fresh = OutputFiles.collect(workDir).filter { f ->
                    f.length() > 0L && !f.name.endsWith(".part") &&
                        before[f.absolutePath].let { prev ->
                            prev == null || prev.first != f.length() ||
                                prev.second != f.lastModified()
                        }
                }
                val main = fresh.filter { !OutputFiles.isSide(it.name) }
                    .maxByOrNull { it.length() }
                if (main != null) {
                    return DownloadOutcome(
                        fresh, main, tracker.logTail(),
                        note = "Post-processing failed; saved the downloaded file as-is."
                    )
                }
            }
            throw wrapped
        } finally {
            active.remove(jobId)
            canceled.remove(jobId)
            argFile.delete()
        }
    }

    /**
     * Kills the running yt-dlp process of [jobId]. The signal is recorded even
     * when the download has not started yet, so [download] honours it instead
     * of clearing it. Returns false when no process was running here; the
     * caller must [clearCancel] once the job is settled without the engine.
     */
    fun cancel(jobId: Long): Boolean {
        canceled.add(jobId)
        if (!active.contains(jobId)) return false
        destroy(processIdFor(jobId))
        return true
    }

    /** Drops a retained cancel signal after the job settled (pause/cancel/finish). */
    fun clearCancel(jobId: Long) {
        if (!active.contains(jobId)) canceled.remove(jobId)
    }

    // ------------------------------------------------------------------ argument building (pure, unit-testable)

    internal fun buildCommonArgs(
        s: EngineSettings,
        forProbe: Boolean = false,
        safeMode: Boolean = false
    ): List<String> {
        val a = ArrayList<String>()
        s.proxy?.trim()?.takeIf { it.isNotEmpty() }?.let { a += "--proxy"; a += it }
        if (!forProbe && s.rateLimitBytesPerSec > 0) { a += "--limit-rate"; a += s.rateLimitBytesPerSec.toString() }
        if (forProbe) {
            // A probe only reads metadata: fragment options do nothing, and
            // download-grade retries/timeout turn one slow request into a
            // ~30 s wait. Cap both; a failed probe still force-updates+retries.
            a += "--retries"; a += s.retries.coerceIn(0, 2).toString()
            a += "--socket-timeout"; a += s.socketTimeoutSec.coerceIn(5, 10).toString()
        } else {
            // Safe mode: one fragment at a time. Parallel byte-range
            // fragments are what Pinterest's CDN rejects (see download()).
            if (safeMode) { a += "--concurrent-fragments"; a += "1" }
            else if (s.concurrentFragments > 1) { a += "--concurrent-fragments"; a += s.concurrentFragments.coerceAtMost(16).toString() }
            a += "--retries"; a += s.retries.coerceIn(0, 100).toString()
            a += "--fragment-retries"; a += s.fragmentRetries.coerceIn(0, 100).toString()
            a += "--socket-timeout"; a += s.socketTimeoutSec.coerceIn(5, 300).toString()
        }
        if (s.forceIpv4) a += "-4"
        s.geoBypassCountry?.trim()?.takeIf { it.matches(Regex("^[A-Za-z]{2}$")) }?.let {
            a += "--geo-bypass-country"; a += it.uppercase()
        }
        s.cookiesFilePath?.takeIf { File(it).isFile }?.let { a += "--cookies"; a += it }
        return a
    }

    internal fun buildProbeArgs(s: EngineSettings, playlistItems: String?, singleOnly: Boolean, fastProbe: Boolean = true): List<String> {
        val a = ArrayList<String>()
        a += "--dump-single-json"
        a += "--skip-download"
        a += "--no-warnings"
        // The sheet only lists formats; verifying every format URL would add
        // requests before the user can choose anything.
        a += "--no-check-formats"
        a += "--extractor-retries"; a += "1"
        // Translated auto-caption lists are huge and unused in the sheet.
        // Removing tv_samsung from the default client set avoids its extra
        // JS-challenge work while keeping the maintained default clients.
        a += "--extractor-args"
        // Fast path (no cookies): skip the watch webpage, client configs and
        // initial data — three sequential round trips plus a large HTML
        // parse before the player response. Measured ~1 s faster per probe.
        // With cookies (age/login content may need the webpage) or on the
        // caller's retry after a fast-probe failure, use the full path.
        val hasCookies = s.cookiesFilePath?.takeIf { File(it).isFile } != null
        a += if (fastProbe && !hasCookies) {
            "youtube:skip=translated_subs;player_client=default,-tv_samsung;" +
                "player_skip=webpage,configs,initial_data"
        } else {
            "youtube:skip=translated_subs;player_client=default,-tv_samsung"
        }
        // Single-video probes use --no-playlist only. Playlist expansion is
        // flat so a playlist URL can never trigger full per-item extraction.
        if (singleOnly) {
            a += "--no-playlist"
        } else {
            a += "--flat-playlist"
            a += "--yes-playlist"
        }
        validatePlaylistItems(playlistItems)?.let { a += "--playlist-items"; a += it }
        a += buildCommonArgs(s, forProbe = true)
        return a
    }

    internal fun buildDownloadArgs(
        r: EngineRequest,
        s: EngineSettings,
        workDir: File,
        infoJsonFile: File? = null,
        safeMode: Boolean = false
    ): List<String> {
        val a = ArrayList<String>()
        a += buildCommonArgs(s, safeMode = safeMode)
        if (infoJsonFile != null) { a += "--load-info-json"; a += infoJsonFile.absolutePath }
        a += "--newline"
        a += "--no-mtime"
        // Larger read buffer + chunked HTTP requests counter per-connection
        // throttling on progressive downloads; DASH/HLS speed comes from
        // --concurrent-fragments in buildCommonArgs.
        a += "--buffer-size"; a += "64K"
        // Safe mode drops chunked range requests entirely: combined with
        // HLS byte-range segments (Pinterest) they produce off-by-one
        // "Conflicting range" errors on every fragment.
        if (!safeMode) { a += "--http-chunk-size"; a += "10M" }
        a += "-P"; a += workDir.absolutePath
        // Extras go before the mode block so a custom command's own tokens
        // (appended last) can still override them.
        addExtraArgs(a, r, s, safeMode)

        when (r.mode) {
            EngineMode.COMMAND -> {
                val tokens = CommandLine.stripPositionalUrls(
                    CommandLine.parse(r.customCommand.orEmpty())
                )
                CommandLine.validate(tokens)
                if (tokens.none { it == "--yes-playlist" }) a += "--no-playlist"
                if (tokens.none { it == "-o" || it == "--output" || it.startsWith("--output=") }) {
                    a += "-o"; a += outputTemplateFor(r, s)
                }
                a += tokens
            }

            EngineMode.VIDEO -> {
                a += "--no-playlist"
                a += "-o"; a += outputTemplateFor(r, s)
                a += "-f"; a += videoSelector(r)
                if (r.remuxMkv) {
                    // Remuxing to MKV supersedes the merge container choice.
                    a += "--remux-video"; a += "mkv"
                } else {
                    r.videoContainer?.lowercase()?.takeIf { it in VIDEO_CONTAINERS }?.let {
                        a += "--merge-output-format"; a += it
                    }
                }
                addSubtitleArgs(a, r)
                addThumbnailAndMetadataArgs(a, r)
            }

            EngineMode.AUDIO -> {
                a += "--no-playlist"
                a += "-o"; a += outputTemplateFor(r, s)
                a += "-f"; a += audioSelector(r)
                a += "-x"
                val audioFormat = if (r.convertToMp3) {
                    "mp3"
                } else {
                    r.audioFormat?.lowercase()?.takeIf { it in AUDIO_FORMATS } ?: "best"
                }
                a += "--audio-format"; a += audioFormat
                // --audio-quality is only a conversion bitrate. With format
                // "best" (no re-encode) the bitrate cap lives in the selector
                // (ba[abr<=X]/ba/b) instead of being silently ignored.
                if (audioFormat != "best") {
                    a += "--audio-quality"
                    a += (r.audioBitrateKbps?.takeIf { it in 16..512 }?.let { "${it}K" } ?: "0")
                }
                addSubtitleArgs(a, r)
                addThumbnailAndMetadataArgs(a, r)
                if (r.cropArtwork && r.embedThumbnail) {
                    // Square centre-crop of the embedded cover art. scale+crop
                    // with fixed numbers avoids ffmpeg expression escaping;
                    // small artwork is upscaled to 720x720.
                    a += "--ppa"
                    a += "EmbedThumbnail+ffmpeg_o:-vf " +
                        "scale=720:720:force_original_aspect_ratio=increase,crop=720:720 -c:v mjpeg"
                }
            }
        }
        return a
    }

    /** Cross-mode extras from the request snapshot (SponsorBlock, archive, clip, ...). */
    private fun addExtraArgs(a: MutableList<String>, r: EngineRequest, s: EngineSettings, safeMode: Boolean = false) {
        if (r.detailedOutput) a += "-v"
        when (r.sponsorBlockMode) {
            EngineSponsorBlock.OFF -> Unit
            EngineSponsorBlock.REMOVE ->
                sponsorBlockCategories(r)?.let { a += "--sponsorblock-remove"; a += it }
            EngineSponsorBlock.MARK ->
                sponsorBlockCategories(r)?.let { a += "--sponsorblock-mark"; a += it }
        }
        if (r.downloadArchive) {
            a += "--download-archive"; a += downloadArchivePath(s)
        }
        if (r.restrictFilenames || s.restrictFilenames) a += "--restrict-filenames"
        // Original language first: yt-dlp's `lang` sort field is the
        // extractor's language_preference (YouTube original = 10, default
        // track = 5, dubs = -1). Putting it ahead of any user sorting
        // keeps auto/quick/playlist downloads in the video's own language
        // instead of an English dub; explicit format picks are unaffected.
        val userSort = r.formatSorting.trim()
            .takeIf { it.isNotEmpty() && !it.startsWith("-") && it.none { c -> c.isISOControl() } }
            ?.take(200)
        val sortSpec = when {
            userSort.isNullOrEmpty() -> "lang"
            userSort.split(',').any {
                it.trim().trimStart('+').substringBefore('~').substringBefore(':')
                    .lowercase() in setOf("lang", "language_preference")
            } -> userSort
            else -> "lang,$userSort"
        }
        a += "-S"; a += sortSpec
        addClipArgs(a, r)
        if (r.mergeMultipleAudio && r.mode == EngineMode.VIDEO) a += "--audio-multistreams"
        if (s.useAria2 && !safeMode && aria2Ready()) {
            // The APK's libaria2c.so is a tiny launcher; it execs the real
            // aria2c from the downloaded pack via the system linker (see
            // Aria2Pack / aria2c-wrapper.c). yt-dlp already passes aria2c
            // -x16 -s16 --min-split-size 1M; add 1 s progress summaries and
            // the CA bundle from the Python package (aria2's GnuTLS does
            // not read Android's trust store).
            val launcher = Aria2Pack.launcherFile(appContext)!!
            a += "--external-downloader"; a += launcher.absolutePath
            val cert = File(
                appContext.noBackupFilesDir,
                "youtubedl-android/packages/python/usr/etc/tls/cert.pem"
            )
            a += "--external-downloader-args"
            a += "aria2c:--summary-interval=1" +
                if (cert.isFile) " --ca-certificate=${cert.absolutePath}" else ""
        }
    }

    /** Validated categories, or null (= no SponsorBlock flag) when none survive. */
    private fun sponsorBlockCategories(r: EngineRequest): String? {
        val valid = r.sponsorBlockCategories.lowercase()
            .split(',')
            .map { it.trim() }
            .filter { it in SPONSORBLOCK_CATEGORIES }
            .distinct()
        if (valid.isEmpty()) {
            Log.w(TAG, "No valid SponsorBlock categories in '${r.sponsorBlockCategories}'; flag omitted")
            return null
        }
        return valid.joinToString(",")
    }

    /** App-private archive file; yt-dlp creates/appends it. Never user-visible. */
    private fun downloadArchivePath(s: EngineSettings): String {
        s.downloadArchivePath?.takeIf { it.isNotBlank() }?.let { return it }
        val file = File(appContext.noBackupFilesDir, "download-archive.txt")
        file.parentFile?.mkdirs()
        return file.absolutePath
    }

    /** aria2 usable right now: launcher in the APK + verified pack downloaded. */
    private fun aria2Ready(): Boolean =
        Aria2Pack.launcherFile(appContext) != null && Aria2Pack.isReady(appContext)

    /**
     * Output template with the optional metadata subdirectory in front. The
     * job work dir then contains one subfolder, and delivery preserves that
     * relative path in the target folder.
     */
    internal fun outputTemplateFor(r: EngineRequest, s: EngineSettings): String {
        val mode = if (r.subdirectoryMode != EngineSubdirectory.NONE) {
            r.subdirectoryMode
        } else {
            s.subdirectoryMode
        }
        val prefix = when (mode) {
            EngineSubdirectory.NONE -> ""
            EngineSubdirectory.UPLOADER -> "%(uploader)s/"
            EngineSubdirectory.PLAYLIST -> "%(playlist_title)s/"
            EngineSubdirectory.SITE -> "%(extractor_key)s/"
        }
        return prefix + sanitizeTemplate(r.outputTemplate)
    }

    private fun addSubtitleArgs(a: MutableList<String>, r: EngineRequest) {
        if (!(r.writeSubtitles || r.embedSubtitles || r.autoSubtitles)) return
        val langs = r.subtitleLanguages.map { it.trim() }
            .filter { it.equals("all", true) || it.equals("live_chat", true) || LANG_RE.matches(it) }
            .distinct()
        if (langs.isEmpty()) {
            // Never fall back to yt-dlp's default English silently.
            Log.w(TAG, "Subtitles on but no valid language in ${r.subtitleLanguages}; subtitles skipped")
            return
        }
        a += "--write-subs"
        // Auto-captions too: many videos have no manual subtitles at all.
        a += "--write-auto-subs"
        a += "--sub-langs"; a += langs.joinToString(",")
        a += "--sub-format"; a += "srt/best"
        if (r.embedSubtitles && r.mode == EngineMode.VIDEO) a += "--embed-subs"
    }

    /** One-sided clips work (*start-inf / *0-end); a bad range is a plain error. */
    private fun addClipArgs(a: MutableList<String>, r: EngineRequest) {
        val start = r.clipStart.trim()
        val end = r.clipEnd.trim()
        if (start.isEmpty() && end.isEmpty()) return
        if (start.isNotEmpty() && !CLIP_TIME_RE.matches(start)) {
            throw EngineException(ErrorKind.INVALID_REQUEST, "Invalid clip start time: $start")
        }
        if (end.isNotEmpty() && !CLIP_TIME_RE.matches(end)) {
            throw EngineException(ErrorKind.INVALID_REQUEST, "Invalid clip end time: $end")
        }
        val startSec = if (start.isEmpty()) 0.0 else clipSeconds(start)
        val endSec = if (end.isEmpty()) Double.POSITIVE_INFINITY else clipSeconds(end)
        if (endSec <= startSec) {
            throw EngineException(
                ErrorKind.INVALID_REQUEST,
                "Clip end (${end.ifEmpty { "end" }}) must be after clip start (${start.ifEmpty { "0" }})."
            )
        }
        a += "--download-sections"
        a += "*${start.ifEmpty { "0" }}-${end.ifEmpty { "inf" }}"
        a += "--force-keyframes-at-cuts"
    }

    private fun clipSeconds(t: String): Double =
        t.split(':').fold(0.0) { acc, part -> acc * 60 + (part.toDoubleOrNull() ?: 0.0) }

    /**
     * Validates a --playlist-items spec ("1,3,5-8,-2,1:10:2"). Long specs are
     * supported; an invalid spec is a plain error, never silently dropped.
     */
    internal fun validatePlaylistItems(spec: String?): String? {
        val s = spec?.trim().orEmpty()
        if (s.isEmpty()) return null
        val invalid = s.length > 2000 || s.split(',').any { part ->
            part.isEmpty() || !ITEM_PART_RE.matches(part) ||
                part.split(':', '-').any { (it.toLongOrNull() ?: 0L) > 1_000_000L }
        }
        if (invalid) {
            throw EngineException(
                ErrorKind.INVALID_REQUEST,
                "Invalid playlist items: ${s.take(80)}. Use e.g. 1,3,5-8."
            )
        }
        return s
    }

    private fun addThumbnailAndMetadataArgs(a: MutableList<String>, r: EngineRequest) {
        if (r.writeThumbnail || r.embedThumbnail) {
            a += "--write-thumbnail"
            a += "--convert-thumbnails"; a += "jpg"
        }
        if (r.embedThumbnail) a += "--embed-thumbnail"
        if (r.embedMetadata) a += "--embed-metadata"
    }

    internal fun videoSelector(r: EngineRequest): String {
        val custom = r.videoFormatId?.trim()
        if (!r.autoQuality && !custom.isNullOrEmpty() && FORMAT_ID_RE.matches(custom)) {
            if (custom.contains('/')) return custom
            // Explicit ids get a sane fallback if they vanish between probe
            // and download, instead of a hard format error.
            if (custom.contains('+')) return "$custom/bv*+ba/b"
            val aud = r.audioFormatId?.trim()?.takeIf { FORMAT_ID_RE.matches(it) }
            return if (aud != null) "$custom+$aud/$custom/bv*+ba/b" else "$custom+ba/$custom/bv*+ba/b"
        }
        val h = r.maxHeight?.takeIf { it > 0 }
        if (r.mergeMultipleAudio) {
            // mergeall[vcodec=none] + --audio-multistreams (addExtraArgs)
            // merges every audio stream (all languages), not just one.
            return if (h != null) {
                "bv*[height<=$h]+mergeall[vcodec=none]/bv*[height<=$h]+ba/b[height<=$h]/w"
            } else {
                "bv*+mergeall[vcodec=none]/bv*+ba/b"
            }
        }
        // Height cap: the last-resort /w (worst) only fires when nothing at
        // or under the cap exists; it never silently upgrades past the cap
        // while a capped format is available.
        // At the exact capped height prefer H.264 + AAC: VP9/AV1 + Opus in
        // an MP4 container is a black screen in MediaPlayer-based players
        // on many phones. The exact-height guard means this never lowers
        // quality (e.g. a 2160p cap still gets VP9 2160p, not AVC 1080p).
        return if (h != null) {
            "bv*[vcodec^=avc1][height=$h]+ba[acodec^=mp4a]" +
                "/bv*[height<=$h]+ba/b[height<=$h]/w"
        } else {
            "bv*+ba/b"
        }
    }

    internal fun audioSelector(r: EngineRequest): String {
        val custom = r.audioFormatId?.trim()
        if (!r.autoQuality && !custom.isNullOrEmpty() && FORMAT_ID_RE.matches(custom)) {
            return if (custom.contains('/') || custom.contains('+')) custom else "$custom/ba/b"
        }
        val abr = r.audioBitrateKbps?.takeIf { it in 16..512 }
        return if (abr != null) "ba[abr<=$abr]/ba/b" else "ba/b"
    }

    internal fun sanitizeTemplate(t: String?): String {
        if (t.isNullOrBlank()) return DEFAULT_TEMPLATE
        val parts = t.replace('\\', '/').filter { !it.isISOControl() }.split('/')
            .map { it.trim() }
            .filter { it.isNotEmpty() && it != "." && it != ".." }
        val joined = parts.joinToString("/")
        return if (joined.isBlank()) DEFAULT_TEMPLATE else joined
    }

    private fun expectedStages(r: EngineRequest): Int =
        if (r.mode == EngineMode.VIDEO && videoSelector(r).contains('+')) 2 else 1

    // ------------------------------------------------------------------ library plumbing

    private fun requireHttpUrl(url: String): String {
        val u = url.trim()
        if (!URL_RE.matches(u)) throw EngineException(ErrorKind.UNSUPPORTED_URL, u.take(200))
        return u
    }

    private fun newRequest(url: String, argFile: File): YoutubeDLRequest {
        val r = YoutubeDLRequest(url)
        r.addOption("--config-location", argFile.absolutePath)
        return r
    }

    private fun destroy(processId: String) {
        try {
            YoutubeDL.getInstance().destroyProcessById(processId)
        } catch (t: Throwable) {
            Log.w(TAG, "destroyProcessById failed", t)
        }
    }

    /** Runs blocking [block] on IO; if the calling coroutine is cancelled, the yt-dlp process is destroyed. */
    private suspend fun <T> guarded(processId: String, block: () -> T): T = coroutineScope {
        val done = AtomicBoolean(false)
        val watcher = launch(start = CoroutineStart.UNDISPATCHED) {
            try {
                awaitCancellation()
            } finally {
                if (!done.get()) destroy(processId)
            }
        }
        try {
            withContext(Dispatchers.IO) { block() }
        } finally {
            done.set(true)
            watcher.cancel()
        }
    }

    /**
     * Runs one yt-dlp invocation through the library. Blocking; callers run
     * it on Dispatchers.IO via [guarded]. The executing counter lets the
     * updater refuse to replace the yt-dlp file mid-run.
     */
    private fun executeReflective(
        request: YoutubeDLRequest,
        processId: String,
        listener: (Float, Long, String?) -> Unit
    ): YoutubeDLResponse {
        executing.incrementAndGet()
        try {
            return YoutubeDL.getInstance().execute(request, processId, false) { progress, eta, line ->
                try {
                    listener(progress, eta, line)
                } catch (t: Throwable) {
                    Log.w(TAG, "progress listener failed", t)
                }
            }
        } finally {
            executing.decrementAndGet()
        }
    }

    private fun isCancelThrowable(t: Throwable): Boolean {
        var c: Throwable? = t
        var depth = 0
        while (c != null && depth < 6) {
            if (c.javaClass.simpleName == "CanceledException") return true
            c = c.cause
            depth++
        }
        return false
    }

    private fun wrap(t: Throwable, log: List<String>): EngineException {
        val text = buildString {
            append(t.message.orEmpty())
            t.cause?.message?.let { append('\n').append(it) }
        }
        return EngineException(ErrorClassifier.classify(text), text.take(4000).ifBlank { null }, log, t)
    }
}

// ====================================================================== helpers

/** Maps yt-dlp / library error text to an [ErrorKind]. */
object ErrorClassifier {
    private fun has(text: String, vararg needles: String) = needles.any { text.contains(it, ignoreCase = true) }

    fun classify(text: String): ErrorKind = when {
        has(text, "No space left") -> ErrorKind.STORAGE_FULL
        has(text, "Permission denied", "Read-only file system") -> ErrorKind.STORAGE
        has(text, "Unsupported URL") -> ErrorKind.UNSUPPORTED_URL
        has(text, "HTTP Error 429", "Too Many Requests",
            // Instagram/TikTok throttling wording (22 Dec 2026).
            "rate-limit reached", "rate limit reached",
            "please wait a few minutes before you try again") -> ErrorKind.RATE_LIMITED
        has(text, "Private video", "This video is private", "is private",
            "This post is private", "private account") -> ErrorKind.PRIVATE_MEDIA
        has(text, "confirm your age", "age-restricted", "age restricted",
            "inappropriate for some users", "Sign in to confirm your age") -> ErrorKind.AGE_RESTRICTED
        has(text, "Sign in to confirm", "login required",
            "members-only", "Join this channel",
            "requires authentication", "cookies",
            // Instagram anonymous access now commonly returns 401 / an empty
            // shared-data payload; that is a login wall, not a generic error.
            "HTTP Error 401", "401: Unauthorized", "unable to extract shared data",
            "Unable to download JSON metadata",
            // Instagram/TikTok login walls and audience gates: a signed-in
            // account (cookies) is the fix, not a generic retry.
            "empty media response", "login required to access",
            "isn't available to everyone", "is not available to everyone",
            "can't be seen by certain audiences", "certain audiences",
            "checkpoint required", "challenge_required", "feedback_required",
            "sign in to confirm you're not a bot",
            "confirm you're not a bot") -> ErrorKind.LOGIN_REQUIRED
        has(text, "not available in your country", "geo-restricted", "geo restriction",
            "blocked it in your country") -> ErrorKind.GEO_BLOCKED
        has(text, "Requested format is not available", "No video formats found",
            "No formats found") -> ErrorKind.FORMAT_UNAVAILABLE
        has(text, "Video unavailable", "has been removed", "does not exist", "HTTP Error 404",
            "This video is not available", "is no longer available",
            "requested content is not available", "this content is not available",
            "content isn't available", "video not available") -> ErrorKind.UNAVAILABLE
        has(text, "ffmpeg", "ffprobe", "Postprocessing", "Conversion failed") -> ErrorKind.POSTPROCESS
        // "Unable to download webpage/API page: HTTP Error 403" is extractor
        // breakage (stale yt-dlp), not the user's connection: its own kind so
        // the UI suggests updating yt-dlp instead of showing a raw UNKNOWN.
        has(text, "HTTP Error 403", "403: Forbidden",
            // Extractor breakage after a site change: updating yt-dlp is
            // the fix, and the fetch path force-updates + retries these.
            "unable to extract", "extractor error", "nsig",
            "signature extraction failed") -> ErrorKind.HTTP_FORBIDDEN
        has(text, "getaddrinfo", "Network is unreachable", "Temporary failure in name resolution",
            "timed out", "Connection reset", "Connection refused", "SSL", "URLError",
            "Unable to connect", "No address associated", "Name or service not known") -> ErrorKind.NETWORK
        else -> ErrorKind.UNKNOWN
    }
}

/** Safe custom-command tokenizer (shell-like quoting, but no shell is ever started). */
object CommandLine {
    private val BLOCKED_LONG = setOf(
        "--exec", "--exec-before-download", "--config-location", "--config-locations", "--plugin-dirs",
        "--cache-dir", "--ffmpeg-location", "--paths", "--batch-file", "--load-info-json",
        "--netrc-cmd", "--netrc-location", "--cookies", "--cookies-from-browser", "--download-archive",
        "--print-to-file", "--update", "--update-to",
        // Program-execution options: external downloaders and postprocessor
        // argument injection must never run from a custom command.
        "--external-downloader", "--external-downloader-args",
        "--downloader", "--downloader-args",
        "--ppa", "--postprocessor-args", "--js-runtimes", "--remote-components",
        "--ap-mso", "--ap-username", "--ap-password", "--video-password",
        "--username", "--password", "--twofactor"
    )

    /** Long options whose next token is a value (never a positional URL). */
    private val VALUE_LONG = setOf(
        "--proxy", "--referer", "--add-header", "--user-agent", "--output", "--format",
        "--format-sort", "--sub-langs", "--sub-format", "--audio-format", "--audio-quality",
        "--merge-output-format", "--remux-video", "--recode-video", "--playlist-items",
        "--download-sections", "--sponsorblock-remove", "--sponsorblock-mark",
        "--limit-rate", "--retries", "--fragment-retries", "--socket-timeout",
        "--concurrent-fragments", "--buffer-size", "--http-chunk-size",
        "--geo-bypass-country", "--extractor-args", "--match-filter", "--break-match-filter",
        "--date", "--datebefore", "--dateafter", "--min-filesize", "--max-filesize",
        "--min-views", "--max-views", "--age-limit", "--sleep-requests", "--sleep-interval",
        "--max-sleep-interval", "--throttled-rate", "--source-address", "--xff",
        "--impersonate", "--client-certificate", "--client-certificate-key",
        "--client-certificate-password", "--convert-subs", "--convert-thumbnails",
        "--print", "--progress-template", "--output-na-placeholder",
        "--trim-filenames"
    )
    private const val VALUE_SHORT = "ofSPrib"
    private val POSITIONAL_URL_RE = Regex("^https?://\\S+$", RegexOption.IGNORE_CASE)

    /**
     * Drops positional URL tokens (the manager appends the real URL itself)
     * while keeping option values that merely look like URLs, e.g.
     * `--proxy https://host:8080` or `--referer https://example.com/`.
     */
    fun stripPositionalUrls(tokens: List<String>): List<String> {
        val out = ArrayList<String>(tokens.size)
        var expectValue = false
        var positionalOnly = false
        for (t in tokens) {
            when {
                expectValue -> { out += t; expectValue = false }
                positionalOnly -> if (!POSITIONAL_URL_RE.matches(t)) out += t
                t == "--" -> { out += t; positionalOnly = true }
                t.startsWith("--") -> {
                    out += t
                    val name = t.substringBefore('=')
                    if (!t.contains('=') && name in VALUE_LONG) expectValue = true
                }
                t.length >= 2 && t[0] == '-' && t[1].isLetter() -> {
                    out += t
                    // "-o template" takes a value; "-otemplate" carries it.
                    if (t.length == 2 && t[1] in VALUE_SHORT) expectValue = true
                }
                POSITIONAL_URL_RE.matches(t) -> Unit // positional URL: drop
                else -> out += t
            }
        }
        return out
    }
    private const val BLOCKED_SHORT_CHARS = "aPU"
    private val ABSOLUTE_RE = Regex("(^|[A-Za-z_]+:)(/|~)")

    fun parse(input: String): List<String> {
        val out = ArrayList<String>()
        val sb = StringBuilder()
        var inToken = false
        var quote: Char? = null
        var i = 0
        while (i < input.length) {
            val c = input[i]
            if (c == '\u0000') throw EngineException(ErrorKind.INVALID_COMMAND, "NUL character")
            if (quote == '\'') {
                if (c == '\'') quote = null else sb.append(c)
            } else if (quote == '"') {
                if (c == '"') {
                    quote = null
                } else if (c == '\\' && i + 1 < input.length && input[i + 1] in "\"\\$`") {
                    sb.append(input[i + 1]); i++
                } else {
                    sb.append(c)
                }
            } else if (c == '\'' || c == '"') {
                quote = c; inToken = true
            } else if (c == '\\') {
                if (i + 1 >= input.length) throw EngineException(ErrorKind.INVALID_COMMAND, "Trailing backslash")
                sb.append(input[i + 1]); i++; inToken = true
            } else if (c.isWhitespace()) {
                if (inToken) { out.add(sb.toString()); sb.setLength(0); inToken = false }
            } else {
                sb.append(c); inToken = true
            }
            i++
        }
        if (quote != null) throw EngineException(ErrorKind.INVALID_COMMAND, "Unterminated quote")
        if (inToken) out.add(sb.toString())
        if (out.size > 200) throw EngineException(ErrorKind.INVALID_COMMAND, "Too many arguments")
        return out
    }

    /** Rejects options that could run programs, read/write outside the job folder, or self-update. */
    fun validate(tokens: List<String>) {
        var expectOutputValue = false
        for (t in tokens) {
            if (t.any { it == '\n' || it == '\r' }) throw EngineException(ErrorKind.INVALID_COMMAND, "Line break in argument")
            if (expectOutputValue) {
                checkOutputValue(t); expectOutputValue = false; continue
            }
            if (t.startsWith("--")) {
                val name = t.substringBefore('=')
                if (name in BLOCKED_LONG) throw EngineException(ErrorKind.BLOCKED_OPTION, name)
                if (name == "--output") {
                    if (t.contains('=')) checkOutputValue(t.substringAfter('=')) else expectOutputValue = true
                }
            } else if (t.length >= 2 && t[0] == '-' && t[1].isLetter()) {
                // Parse the whole short cluster: -io/tmp/... must not slip
                // past by hiding -o behind a boolean flag.
                val letters = t.drop(1).takeWhile { it.isLetter() }
                if (letters.any { it in BLOCKED_SHORT_CHARS }) {
                    throw EngineException(ErrorKind.BLOCKED_OPTION, t)
                }
                val oIndex = letters.indexOf('o')
                if (oIndex >= 0) {
                    val rest = t.substring(2 + oIndex)
                    if (rest.isEmpty()) expectOutputValue = true
                    else checkOutputValue(rest)
                }
            }
        }
    }

    private fun checkOutputValue(v: String) {
        if (v.contains("..") || ABSOLUTE_RE.containsMatchIn(v)) {
            throw EngineException(ErrorKind.BLOCKED_OPTION, "-o $v")
        }
    }
}

/** Per-job yt-dlp config file: one single-quoted token per line (yt-dlp splits it shlex-style). */
internal object ArgFile {
    fun quote(token: String): String {
        if (token.any { it == '\n' || it == '\r' || it == '\u0000' }) {
            throw EngineException(ErrorKind.INVALID_COMMAND, "Control character in argument")
        }
        return "'" + token.replace("'", "'\"'\"'") + "'"
    }

    fun write(file: File, args: List<String>) {
        file.parentFile?.mkdirs()
        file.writeText(args.joinToString("\n") { quote(it) } + "\n", Charsets.UTF_8)
    }
}

/** Finds and classifies the files yt-dlp left in a job's work directory. */
object OutputFiles {
    private val SIDE_EXT = setOf(
        "srt", "vtt", "ass", "lrc", "ttml", "srv1", "srv2", "srv3", "json3",
        "jpg", "jpeg", "png", "webp", "json", "description"
    )

    fun isTemp(name: String): Boolean =
        name.startsWith(".yoink-") || name.endsWith(".ytdl") || name.endsWith(".temp") ||
            name.endsWith(".tmp") || name.endsWith(".part") ||
            // Fragment temp files end in .part-FragN; a real file merely
            // containing ".part" in its name is not a temp file.
            PART_FRAG_RE.containsMatchIn(name)

    private val PART_FRAG_RE = Regex("\\.part-Frag\\d+$")

    fun isSide(name: String): Boolean = name.substringAfterLast('.', "").lowercase() in SIDE_EXT

    fun collect(workDir: File): List<File> =
        workDir.walkTopDown().filter { it.isFile && !isTemp(it.name) }.toList()

    fun pickMain(files: List<File>, mode: EngineMode): File {
        val media = if (mode == EngineMode.COMMAND) files else files.filterNot { isSide(it.name) }
        return (media.ifEmpty { files }).maxByOrNull { it.length() } ?: files.first()
    }
}

/** Turns library callbacks (progress, eta, line) into smooth, monotonic [ProgressUpdate]s. */
internal class ProgressTracker(
    initialStages: Int,
    private val sink: (ProgressUpdate) -> Unit
) {
    private companion object {
        val SIZE_RE = Regex("""of\s+~?\s*([\d.]+)\s*([KMGT]?i?B)""")
        val SPEED_RE = Regex("""at\s+([\d.]+)\s*([KMGT]?i?B)/s""")
        val PROCESSING_PREFIXES = listOf(
            "[Merger]", "[ExtractAudio]", "[Fixup", "[EmbedThumbnail]", "[Metadata]",
            "[VideoConvertor]", "[ThumbnailsConvertor]", "[EmbedSubtitle]", "[FFmpeg"
        )
        const val LOG_MAX = 120
    }

    private var stage = 0
    private var stages = initialStages.coerceAtLeast(1)
    private var lastRaw = -1f
    private var overall = 0f
    private var phase = EnginePhase.STARTING
    private var speed = 0L
    private var total = 0L
    private var eta = -1L
    private var inSideFile = false
    private val log = ArrayDeque<String>()

    @Synchronized fun emitStarting() = push(null)

    @Synchronized fun appendLog(line: String) {
        if (log.size >= LOG_MAX) log.removeFirst()
        log.addLast(line.take(500))
    }

    @Synchronized fun logTail(): List<String> = log.toList()

    @Synchronized fun onCallback(progress: Float, etaSec: Long, line: String?) {
        if (line != null) {
            appendLog(line)
            parseSizes(line)
            if (line.contains("Destination:")) {
                val name = line.substringAfter("Destination:").trim()
                val ext = name.substringAfterLast('.', "").lowercase()
                inSideFile = OutputFiles.isSide("x.$ext")
                if (!inSideFile && lastRaw >= 0f) { stage++; lastRaw = -1f }
            }
            if (PROCESSING_PREFIXES.any { line.startsWith(it) }) phase = EnginePhase.PROCESSING
        }
        if (progress >= 0f && !inSideFile) {
            if (lastRaw >= 0f && progress + 40f < lastRaw) stage++
            lastRaw = progress
            if (stage >= stages) stages = stage + 1
            val o = (stage + progress / 100f) / stages * 100f
            if (o > overall) overall = o
            phase = if (progress >= 100f && stage >= stages - 1) EnginePhase.PROCESSING else EnginePhase.DOWNLOADING
            eta = etaSec
        }
        push(line)
    }

    private fun parseSizes(line: String) {
        SIZE_RE.find(line)?.let { total = toBytes(it.groupValues[1], it.groupValues[2]) }
        SPEED_RE.find(line)?.let { speed = toBytes(it.groupValues[1], it.groupValues[2]) }
    }

    private fun toBytes(value: String, unit: String): Long {
        val v = value.toDoubleOrNull() ?: return 0L
        val mul = when (unit.uppercase().firstOrNull()) {
            'K' -> 1024.0
            'M' -> 1024.0 * 1024
            'G' -> 1024.0 * 1024 * 1024
            'T' -> 1024.0 * 1024 * 1024 * 1024
            else -> 1.0
        }
        return (v * mul).toLong()
    }

    private fun push(line: String?) {
        val downloaded = if (total > 0 && lastRaw >= 0f) (total * (lastRaw / 100f)).toLong() else 0L
        sink(ProgressUpdate(phase, overall.coerceIn(0f, 100f), speed, eta, downloaded, total, line, log.toList()))
    }
}

/** Parses yt-dlp --dump-single-json output into engine probe models. */
object ProbeParser {

    fun parse(out: String): ProbeInfo {
        val line = out.lineSequence().map { it.trim() }.lastOrNull { it.startsWith("{") }
            ?: throw EngineException(ErrorKind.PARSE, "yt-dlp returned no JSON")
        val json = try {
            JSONObject(line)
        } catch (e: Exception) {
            throw EngineException(ErrorKind.PARSE, e.message, cause = e)
        }
        return fromJson(json, line)
    }

    private fun fromJson(j: JSONObject, rawLine: String): ProbeInfo {
        val isPlaylist = j.str("_type") == "playlist" || j.has("entries")
        val entries = if (isPlaylist) parseEntries(j.optJSONArray("entries")) else emptyList()
        val formats = if (isPlaylist) emptyList() else parseFormats(j.optJSONArray("formats"))
        return ProbeInfo(
            id = j.str("id"),
            url = j.str("webpage_url") ?: j.str("original_url"),
            title = j.str("title"),
            uploader = j.str("uploader") ?: j.str("channel") ?: j.str("uploader_id"),
            durationSec = j.lng("duration"),
            thumbnail = j.str("thumbnail") ?: lastThumbnail(j.optJSONArray("thumbnails")),
            description = j.str("description"),
            viewCount = j.lng("view_count"),
            uploadDate = j.str("upload_date"),
            isLive = j.optBoolean("is_live", false),
            extractor = j.str("extractor_key") ?: j.str("extractor"),
            formats = formats,
            subtitleLanguages = j.optJSONObject("subtitles")?.keys()?.asSequence()?.toList().orEmpty(),
            autoCaptionLanguages = j.optJSONObject("automatic_captions")?.keys()?.asSequence()?.toList().orEmpty(),
            isPlaylist = isPlaylist,
            playlistCount = j.int("playlist_count") ?: if (isPlaylist) entries.size else null,
            entries = entries,
            rawJson = if (isPlaylist) null else rawLine
        )
    }

    private fun parseEntries(arr: JSONArray?): List<ProbeEntry> {
        if (arr == null) return emptyList()
        val list = ArrayList<ProbeEntry>()
        for (i in 0 until arr.length()) {
            val e = arr.optJSONObject(i) ?: continue
            val id = e.str("id")
            var url = e.str("webpage_url") ?: e.str("url")
            if (url != null && !url.startsWith("http", ignoreCase = true)) {
                url = if (e.str("ie_key")?.equals("Youtube", true) == true && id != null)
                    "https://www.youtube.com/watch?v=$id" else null
            }
            if (url == null && id != null && e.str("ie_key")?.equals("Youtube", true) == true) {
                url = "https://www.youtube.com/watch?v=$id"
            }
            if (url == null) continue
            list += ProbeEntry(
                index = e.int("playlist_index") ?: (i + 1),
                id = id,
                url = url,
                title = e.str("title"),
                uploader = e.str("uploader") ?: e.str("channel"),
                durationSec = e.lng("duration"),
                thumbnail = e.str("thumbnail") ?: lastThumbnail(e.optJSONArray("thumbnails"))
            )
        }
        return list
    }

    private fun parseFormats(arr: JSONArray?): List<ProbeFormat> {
        if (arr == null) return emptyList()
        val list = ArrayList<ProbeFormat>()
        for (i in 0 until arr.length()) {
            val f = arr.optJSONObject(i) ?: continue
            val id = f.str("format_id") ?: continue
            val ext = f.str("ext")
            val note = f.str("format_note")
            if (ext == "mhtml" || note.equals("storyboard", true)) continue
            val v = f.str("vcodec")
            val a = f.str("acodec")
            val hasVideo = v != null && v != "none"
            val hasAudio = a != null && a != "none"
            if (!hasVideo && !hasAudio) continue
            val exact = f.lng("filesize")
            val approx = f.lng("filesize_approx")
            list += ProbeFormat(
                formatId = id, ext = ext, vcodec = v, acodec = a,
                width = f.int("width"), height = f.int("height"), fps = f.dbl("fps"),
                tbrKbps = f.dbl("tbr"), abrKbps = f.dbl("abr"), vbrKbps = f.dbl("vbr"),
                filesizeBytes = exact ?: approx, filesizeIsApprox = exact == null && approx != null,
                formatNote = note, protocol = f.str("protocol"), language = f.str("language"),
                languagePreference = f.dbl("language_preference"),
                dynamicRange = f.str("dynamic_range"), hasVideo = hasVideo, hasAudio = hasAudio
            )
        }
        return list
    }

    private fun lastThumbnail(arr: JSONArray?): String? {
        if (arr == null) return null
        for (i in arr.length() - 1 downTo 0) {
            arr.optJSONObject(i)?.str("url")?.let { return it }
        }
        return null
    }

    private fun JSONObject.str(key: String): String? =
        if (!has(key) || isNull(key)) null else optString(key).takeIf { it.isNotBlank() && it != "null" }

    private fun JSONObject.lng(key: String): Long? {
        if (!has(key) || isNull(key)) return null
        return when (val v = opt(key)) {
            is Number -> v.toLong()
            is String -> v.toDoubleOrNull()?.toLong()
            else -> null
        }
    }

    private fun JSONObject.int(key: String): Int? = lng(key)?.toInt()

    private fun JSONObject.dbl(key: String): Double? {
        if (!has(key) || isNull(key)) return null
        return when (val v = opt(key)) {
            is Number -> v.toDouble()
            is String -> v.toDoubleOrNull()
            else -> null
        }
    }
}
