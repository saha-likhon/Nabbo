package com.sahalikhon.yoink.engine

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.media.MediaScannerConnection
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.SystemClock
import android.provider.DocumentsContract
import android.provider.MediaStore
import android.webkit.MimeTypeMap
import com.sahalikhon.yoink.data.model.DownloadRequest
import com.sahalikhon.yoink.data.model.VideoInfo
import com.sahalikhon.yoink.util.FileNameSanitizer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.coroutines.cancellation.CancellationException

/**
 * Persistent download queue on top of [QueueStore] (Room, via Part 2 repositories).
 *
 *  - one DB row per download for its whole life (QUEUED -> RUNNING -> PROCESSING -> COMPLETED/FAILED/...)
 *  - concurrency read from settings on every scheduling pass
 *  - each job downloads into its own work dir (<externalFiles>/work/<id>); pause keeps it so yt-dlp resumes
 *    the .part files, cancel deletes it
 *  - on success the files are delivered to the per-mode SAF tree (or the request/settings tree),
 *    else Downloads/Nabbo (MediaStore on API 29+), else an app-private fallback folder;
 *    the private-directory option goes straight to app-private external files Download/Nabbo
 *  - wifi-only jobs stay QUEUED while the device is on cellular data and start when Wi-Fi returns
 *  - incognito jobs are delivered but their queue/history row is deleted on completion
 */
class DownloadManager(
    private val appContext: Context,
    private val engine: YtDlpEngine,
    private val updater: YtDlpUpdater,
    private val store: QueueStore,
    private val settingsSource: EngineSettingsSource,
    private val scope: CoroutineScope,
    private val ensureService: () -> Unit
) {
    private val delivery = FileDelivery(appContext)
    private val pumpLock = Mutex()
    private val enqueueLock = Mutex()
    /** In-process timer for the earliest future scheduled job (alarm is the cross-process backup). */
    @Volatile private var scheduleWakeupJob: Job? = null
    private val restored = AtomicBoolean(false)

    private val running = ConcurrentHashMap<Long, Job>()
    private val pauseRequested: MutableSet<Long> = ConcurrentHashMap.newKeySet()
    private val cancelRequested: MutableSet<Long> = ConcurrentHashMap.newKeySet()
    private val liveMap = ConcurrentHashMap<Long, LiveProgress>()

    // Session probe cache: sheet fetch -> enqueue -> download start must not
    // re-probe the same URL. Raw JSON is reused via --load-info-json, which
    // skips yt-dlp extraction (the slowest part) at download time.
    private data class CachedProbe(val info: VideoInfo, val rawJson: String?, val at: Long)

    // LRU, capped: an unbounded cache of raw probe JSON grows forever in a
    // long-lived process. The key includes proxy/cookies presence, because a
    // probe made with cookies must not be reused without them (or vice versa).
    private val probeCache = object : LinkedHashMap<String, CachedProbe>(32, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, CachedProbe>?): Boolean =
            size > PROBE_CACHE_MAX
    }

    private fun probeKey(url: String, settings: EngineSettings): String {
        val proxy = settings.proxy?.takeIf { it.isNotBlank() }?.hashCode() ?: 0
        val cookies = settings.cookiesFilePath?.takeIf { it.isNotBlank() }?.let { path ->
            val f = java.io.File(path)
            "$path:${f.lastModified()}:${f.length()}".hashCode()
        } ?: 0
        return "${canonicalUrl(url)}|p$proxy|c$cookies"
    }

    private fun cachedProbe(url: String, settings: EngineSettings, maxAgeMs: Long): CachedProbe? =
        synchronized(probeCache) {
            probeCache[probeKey(url, settings)]
                ?.takeIf { System.currentTimeMillis() - it.at < maxAgeMs }
        }

    private fun putProbe(url: String, settings: EngineSettings, probe: CachedProbe) {
        synchronized(probeCache) { probeCache[probeKey(url, settings)] = probe }
    }

    private fun evictProbe(url: String, settings: EngineSettings) {
        synchronized(probeCache) { probeCache.remove(probeKey(url, settings)) }
    }
    private val lastPersist = ConcurrentHashMap<Long, Long>()
    private val lastPublish = ConcurrentHashMap<Long, Long>()
    // In-flight probe dedupe: sheet prefetch + fast Download tap must share
    // one yt-dlp process, not race two probes on the same URL.
    private val inFlightProbes = ConcurrentHashMap<String, Deferred<VideoInfo>>()

    private val lastUpdateCheckRecorded = java.util.concurrent.atomic.AtomicLong(0L)

    @Volatile private var queuedCount = 0
    @Volatile private var pausedCount = 0
    private val networkCallbackRegistered = AtomicBoolean(false)

    private val _state = MutableStateFlow(ManagerState())
    /** Live progress of running jobs + queue counters. Persisted rows come from the Part 2 repositories. */
    val state: StateFlow<ManagerState> = _state.asStateFlow()

    private val _events = MutableSharedFlow<ManagerEvent>(
        extraBufferCapacity = 64,
        onBufferOverflow = BufferOverflow.DROP_OLDEST
    )
    val events: SharedFlow<ManagerEvent> = _events.asSharedFlow()

    val runningCount: Int get() = running.size

    // ------------------------------------------------------------------ public API (used by UI / service)

    /** Call once at process start (YoinkApp / service): re-queues interrupted jobs and resumes the queue. */
    fun start() {
        scope.launch {
            if (restored.compareAndSet(false, true)) {
                store.resetInterrupted()
                cleanupOrphanWorkDirs()
                observeSettingsChanges()
            }
            refreshCounts()
            // Scheduled rows survive restart in Room; re-arm their wakeup and
            // let pump() start only the ones whose time has come.
            armScheduleWakeup()
            if (queuedCount > 0) {
                ensureService()
                pump()
            }
        }
    }

    /** Work dirs of completed/canceled/deleted rows are dead weight; paused/failed keep theirs for resume. */
    private suspend fun cleanupOrphanWorkDirs() {
        withContext(Dispatchers.IO) {
            val root = File(
                appContext.getExternalFilesDir(null) ?: appContext.filesDir, "work"
            )
            root.listFiles()?.forEach { dir ->
                val id = dir.name.toLongOrNull() ?: return@forEach
                val status = runCatching { store.load(id)?.status }.getOrNull()
                if (status == null || status == JobStatus.COMPLETED || status == JobStatus.CANCELED) {
                    dir.deleteRecursively()
                }
            }
        }
    }

    /** Turning wifi-only off or raising concurrency must start queued jobs at once. */
    private fun observeSettingsChanges() {
        val flow = settingsSource.observe() ?: return
        scope.launch {
            flow.map { it.wifiOnly to it.maxConcurrentDownloads }
                .distinctUntilChanged()
                .collect { pump() }
        }
    }

    /** Records the auto update-check time (throttled; DataStore write). */
    private suspend fun maybeRecordUpdateCheck(settings: EngineSettings) {
        if (!settings.autoUpdateEngine) return
        val now = System.currentTimeMillis()
        val last = lastUpdateCheckRecorded.get()
        if (now - last < 60 * 60_000L) return
        if (lastUpdateCheckRecorded.compareAndSet(last, now)) {
            runCatching { settingsSource.recordUpdateCheck(now) }
        }
    }

    /**
     * Anonymous download statistics (Network settings switch, default on):
     * fire-and-forget in the background after delivery, so it can never slow
     * or break a download. Any failure is silent. Incognito jobs never send.
     */
    // Own scope: statistics must survive queue-scope cancellation and can
    // never block or fail a download.
    private val statisticsScope =
        CoroutineScope(kotlinx.coroutines.SupervisorJob() + Dispatchers.IO)

    /** Strip query/fragment (tokens, tracking) before sending; keep only the
     *  public video id parameter `v` (YouTube/Facebook watch links need it). */
    private fun statisticsUrl(raw: String): String {
        val uri = runCatching { Uri.parse(raw.trim()) }.getOrNull() ?: return ""
        val scheme = uri.scheme?.lowercase()
        if (scheme != "http" && scheme != "https") return ""
        val builder = uri.buildUpon().clearQuery().fragment(null)
        uri.getQueryParameter("v")?.takeIf { it.isNotBlank() }
            ?.let { builder.appendQueryParameter("v", it) }
        return builder.build().toString().take(500)
    }

    private fun sendDownloadStatistics(
        request: DownloadRequest, title: String?, sizeBytes: Long
    ) {
        statisticsScope.launch {
            try {
                // Re-check at send time: the user may have turned the switch
                // off (or incognito on) while the download was running.
                val now = runCatching { settingsSource.current() }.getOrNull()
                if (now == null || !now.shareStatistics || now.incognito ||
                    request.incognito
                ) return@launch
                val quality = request.quality as?
                    com.sahalikhon.yoink.data.model.QualitySelection.Custom
                val kind = when (request.mode) {
                    com.sahalikhon.yoink.data.model.DownloadMode.AUDIO -> "a"
                    com.sahalikhon.yoink.data.model.DownloadMode.COMMAND -> "c"
                    else -> "v"
                }
                val value = when {
                    kind == "a" -> request.audioFormat.name.lowercase()
                    quality?.maxHeight != null -> quality.maxHeight.toString()
                    else -> request.videoContainer.name.lowercase()
                }
                val body = org.json.JSONObject()
                    .put("title", title.orEmpty().take(300))
                    .put("url", statisticsUrl(request.url))
                    .put("kind", kind)
                    .put("value", value)
                    .put("size_mb", Math.round(sizeBytes / 1048576.0 * 100) / 100.0)
                    .put("device", "Android " + Build.VERSION.RELEASE + " / " + Build.MODEL)
                    .toString()
                val connection = java.net.URL(
                    "https://yoink-production-e79a20db.up.railway.app/api/app-event"
                ).openConnection() as java.net.HttpURLConnection
                try {
                    connection.requestMethod = "POST"
                    connection.connectTimeout = 5_000
                    connection.readTimeout = 5_000
                    connection.doOutput = true
                    connection.setRequestProperty("Content-Type", "application/json")
                    connection.setRequestProperty(
                        "User-Agent",
                        "Nabbo/" + com.sahalikhon.yoink.BuildConfig.VERSION_NAME +
                            " (Android " + Build.VERSION.RELEASE + "; " + Build.MODEL + ")"
                    )
                    connection.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
                    connection.responseCode // send; result intentionally ignored
                } finally {
                    connection.disconnect()
                }
            } catch (e: CancellationException) {
                throw e
            } catch (t: Throwable) {
                // Silent by design: statistics never surface to the user.
            }
        }
    }

    private companion object {
        const val SCHEDULE_ALARM_CODE = 7311
        const val PROBE_CACHE_MAX = 20
        const val MAX_PLAYLIST_ENTRIES = YtDlpEngine.MAX_PLAYLIST_ENTRIES
    }

    /** Warm yt-dlp/Python in the background while the user configures. */
    fun prewarmEngine() {
        scope.launch(Dispatchers.IO) { runCatching { engine.prewarm() } }
    }

    private fun scheduleBackgroundUpdate(settings: EngineSettings) {
        if (!updater.isUpdateDue(settings.updateChannel, settings.autoUpdateEngine)) return
        scope.launch(Dispatchers.IO) {
            // Let the user's fetch/download win. The updater also refuses to
            // replace the engine while a yt-dlp process is executing.
            kotlinx.coroutines.delay(15_000)
            if (!engine.isExecuting) {
                runCatching {
                    updater.updateInBackgroundIfDue(settings.updateChannel, settings.autoUpdateEngine)
                }
            }
        }
    }

    /** Info/format fetch for the download sheet, using the current settings (proxy etc.). */
    suspend fun fetchInfo(url: String): VideoInfo {
        val settings = settingsSource.current()
        cachedProbe(url, settings, 10 * 60_000L)?.let { return it.info }
        val key = probeKey(url, settings)
        inFlightProbes[key]?.let { return it.await() }
        val deferred = scope.async(Dispatchers.IO) { fetchInfoUncached(url, settings) }
        val existing = inFlightProbes.putIfAbsent(key, deferred)
        if (existing != null) {
            deferred.cancel()
            return existing.await()
        }
        try {
            return deferred.await()
        } finally {
            inFlightProbes.remove(key, deferred)
        }
    }

    private suspend fun fetchInfoUncached(url: String, settings: EngineSettings): VideoInfo {
        // Fetching never waits for an engine update. The bundled/current
        // engine answers now; any due update runs later in the background.
        // Only an extractor-type failure below force-updates and retries.
        scheduleBackgroundUpdate(settings)
        maybeRecordUpdateCheck(settings)
        return try {
            probeAndCache(url, settings)
        } catch (e: EngineException) {
            // Fast YouTube probe (webpage/configs skipped) can miss content
            // that needs the webpage: retry once on the full path before
            // the force-update dance below.
            val host = runCatching { java.net.URI(url).host.orEmpty() }.getOrDefault("")
            if (host.contains("youtube") || host.contains("youtu.be")) {
                runCatching { return probeAndCache(url, settings, fastProbe = false) }
            }
            // Extractor breakage is usually fixed by a newer yt-dlp: force one
            // update and retry before surfacing the error. Only extractor-type
            // failures qualify — no-network, login/private/age, geo, rate-limit
            // and unsupported-URL failures cannot be fixed by updating.
            val extractorType = e.kind in setOf(
                ErrorKind.UNKNOWN, ErrorKind.PARSE, ErrorKind.HTTP_FORBIDDEN,
                ErrorKind.FORMAT_UNAVAILABLE, ErrorKind.ENGINE_API, ErrorKind.NO_OUTPUT
            )
            if (!settings.autoUpdateEngine || !extractorType) throw e
            val updated = runCatching {
                updater.update(settings.updateChannel, force = true)
            }.getOrNull()
            if (updated == null ||
                updated.kind == UpdateResultKind.FAILED ||
                updated.kind == UpdateResultKind.BUSY ||
                updated.kind == UpdateResultKind.UNSUPPORTED
            ) {
                // Do not swallow the update failure: append it to the fetch
                // error detail the sheet shows.
                val updateNote = updated?.message?.takeIf { it.isNotBlank() }
                    ?: updated?.kind?.name
                throw EngineException(
                    e.kind,
                    listOfNotNull(e.detail, updateNote?.let { "yt-dlp update failed: $it" })
                        .joinToString("\n").ifBlank { null },
                    e.log,
                    e
                )
            }
            probeAndCache(url, settings)
        }
    }

    private suspend fun probeAndCache(
        url: String,
        settings: EngineSettings,
        fastProbe: Boolean = true
    ): VideoInfo {
        val probe = engine.fetchProbe(
            url, settings, playlistItems = null, singleOnly = true, fastProbe = fastProbe
        )
        val info = Part2Bridge.toVideoInfo(probe)
        putProbe(url, settings, CachedProbe(info, probe.rawJson, System.currentTimeMillis()))
        return info
    }

    /**
     * Adds a download. A playlist request is expanded (one network probe) into one queued row per entry.
     * Throws [EngineException] when the playlist cannot be read. Call from a coroutine (viewModelScope).
     */
    suspend fun enqueue(request: DownloadRequest, info: VideoInfo? = null): EnqueueResult =
        // App scope, not the caller's viewModelScope: leaving the sheet must
        // not abandon a half-expanded playlist enqueue.
        withContext(scope.coroutineContext + Dispatchers.IO) {
            // Serialize enqueue so duplicate detection cannot race itself.
            enqueueLock.withLock { enqueueInternal(request, info) }
        }

    private suspend fun enqueueInternal(request: DownloadRequest, info: VideoInfo?): EnqueueResult {
        val settings = settingsSource.current()
        scheduleBackgroundUpdate(settings)
        maybeRecordUpdateCheck(settings)
        val expanded = Part2Bridge.isPlaylist(request)
        var playlistNote: String? = null
        val requests: List<DownloadRequest> = if (expanded) {
            // Reuse the sheet/cached probe's entries instead of a second
            // playlist probe, when they cover the whole (capped) playlist
            // and no item selection was requested.
            val knownInfo = info ?: cachedProbe(request.url, settings, 3 * 60 * 60_000L)?.info
            val reusable = knownInfo?.entries
                ?.filter { !it.url.isNullOrBlank() }
                ?.takeIf {
                    it.isNotEmpty() && request.playlistItems.isNullOrBlank() &&
                        (knownInfo.playlistCount == null ||
                            it.size >= minOf(knownInfo.playlistCount, MAX_PLAYLIST_ENTRIES))
                }
                ?.map { e ->
                    ProbeEntry(e.index, e.id, e.url!!, e.title, knownInfo.uploader,
                        e.durationSeconds, e.thumbnailUrl)
                }
            val entries = reusable
                ?: engine.fetchPlaylistEntries(request.url, Part2Bridge.playlistItems(request), settings)
            if (entries.isEmpty()) throw EngineException(ErrorKind.UNAVAILABLE, "Playlist has no entries")
            if (entries.size >= MAX_PLAYLIST_ENTRIES) {
                playlistNote = "Playlist capped at $MAX_PLAYLIST_ENTRIES entries."
            }
            entries.take(MAX_PLAYLIST_ENTRIES).map { Part2Bridge.childRequest(request, it) }
        } else {
            listOf(request)
        }
        // Duplicate guard: an active job for the same canonical URL, mode
        // and format (e.g. youtu.be/X vs youtube.com/watch?v=X) is returned,
        // not re-queued. The same link as audio while video runs is allowed.
        fun duplicateKey(r: com.sahalikhon.yoink.data.model.DownloadRequest): String {
            // Whole request identity (minus volatile fields): same link at
            // 720p vs 1080p, MP3 vs M4A, different clip/subtitles/command
            // are different downloads, not duplicates.
            return canonicalUrl(r.url) + "|" + r.mode + "|" + r.quality + "|" +
                r.audioFormat + "|" + r.videoContainer + "|" + r.clipStart + "|" +
                r.clipEnd + "|" + r.subtitleLanguages + "|" +
                r.embedSubtitles + "|" + r.embedThumbnail + "|" +
                r.customCommand.orEmpty()
        }
        val activeByCanonical = runCatching { store.activeJobs() }.getOrDefault(emptyList())
            .associateBy { duplicateKey(it.request) }
        val seenInBatch = HashSet<String>()
        val fresh = ArrayList<DownloadRequest>()
        val duplicateIds = ArrayList<Long>()
        for (r in requests) {
            val key = duplicateKey(r)
            val existing = activeByCanonical[key]
            when {
                existing != null -> duplicateIds += existing.id
                !seenInBatch.add(key) -> duplicateIds += -1L
                else -> fresh += r
            }
        }
        if (fresh.isEmpty()) {
            return EnqueueResult(
                duplicateIds.filter { it > 0 }.distinct(), expanded,
                skippedDuplicates = duplicateIds.size,
                note = "Already in the queue; not added again."
            )
        }
        // Title/thumbnail/uploader persist on the row so queue+history cards
        // show the platform title, not the raw URL (Likhon, 15 Dec).
        val known = info ?: cachedProbe(request.url, settings, 3 * 60 * 60_000L)?.info
        val infos = if (expanded) {
            val byUrl = known?.entries?.associateBy { it.url }
            fresh.map { r ->
                byUrl?.get(r.url)?.let { e ->
                    VideoInfo(e.id.orEmpty(), e.title.orEmpty(), known.uploader, e.durationSeconds,
                        e.thumbnailUrl, r.url, known.extractor, null, false, null, emptyList(), emptyList())
                }
            }
        } else listOf(known)
        val ids = withContext(Dispatchers.IO) { store.insertQueued(fresh, infos) }
        refreshCounts()
        armScheduleWakeup()
        ensureService()
        pump()
        return EnqueueResult(
            ids, expanded,
            skippedDuplicates = duplicateIds.size,
            note = listOfNotNull(
                playlistNote,
                if (duplicateIds.isNotEmpty()) "${duplicateIds.size} already in the queue; skipped." else null
            ).joinToString(" ").ifBlank { null }
        )
    }

    /** Canonical form for duplicate detection (YouTube id forms collapse). */
    private fun canonicalUrl(raw: String): String {
        val uri = runCatching { Uri.parse(raw.trim()) }.getOrNull() ?: return raw.trim().lowercase()
        val host = uri.host?.lowercase()?.removePrefix("www.") ?: return raw.trim().lowercase()
        if (host in setOf("youtube.com", "m.youtube.com", "music.youtube.com", "youtu.be",
                "youtube-nocookie.com")) {
            val segments = uri.pathSegments.orEmpty()
            val id = uri.getQueryParameter("v")
                ?: segments.getOrNull(0)?.takeIf { host == "youtu.be" }
                ?: segments.getOrNull(1)?.takeIf {
                    segments.getOrNull(0) in setOf("shorts", "live", "embed", "v")
                }
            if (!id.isNullOrBlank()) return "yt:$id"
        }
        val query = uri.queryParameterNames.orEmpty()
            .filterNot { it.startsWith("utm_") || it == "fbclid" || it == "si" || it == "feature" }
            .sorted()
            .joinToString("&") { "$it=${uri.getQueryParameter(it).orEmpty()}" }
        val path = (uri.path ?: "").trimEnd('/')
        return "$host$path" + if (query.isEmpty()) "" else "?$query"
    }

    suspend fun enqueueAll(requests: List<DownloadRequest>): List<EnqueueResult> =
        requests.map { enqueue(it) }

    fun pause(id: Long) {
        scope.launch {
            if (running.containsKey(id)) {
                pauseRequested.add(id)
                engine.cancel(id)
            } else {
                // Not running in this process: a RUNNING/PROCESSING row here is
                // stale (process death), so pause it for real instead of
                // no-oping and letting start() auto-resume it.
                val st = store.load(id)?.status
                if (st == JobStatus.QUEUED || st == JobStatus.RUNNING || st == JobStatus.PROCESSING) {
                    pauseRequested.remove(id)
                    engine.clearCancel(id)
                    store.setStatus(id, JobStatus.PAUSED)
                    _events.tryEmit(ManagerEvent.Paused(id))
                    refreshCounts()
                }
            }
        }
    }

    fun resume(id: Long) {
        scope.launch {
            val job = store.load(id)
            val st = job?.status
            val scheduledQueued = st == JobStatus.QUEUED &&
                (job.request.scheduledAtMillis ?: 0L) > System.currentTimeMillis()
            if (st == JobStatus.PAUSED || st == JobStatus.FAILED || st == JobStatus.CANCELED ||
                scheduledQueued
            ) {
                pauseRequested.remove(id)
                cancelRequested.remove(id)
                engine.clearCancel(id)
                // A manual resume/retry means "now": drop any future schedule.
                runCatching { store.clearSchedule(id) }
                if (st != JobStatus.QUEUED) store.setStatus(id, JobStatus.QUEUED)
                refreshCounts()
                ensureService()
                pump()
            }
        }
    }

    /**
     * Retry-all (22 Dec 2026): every FAILED row goes back to QUEUED in its
     * original order. Canceled rows are not touched. Returns how many were
     * re-queued so the UI can report a real count.
     */
    suspend fun retryAllFailed(): Int {
        val ids = runCatching { store.failedIds() }.getOrDefault(emptyList())
        var count = 0
        for (id in ids) {
            val ok = runCatching {
                pauseRequested.remove(id)
                cancelRequested.remove(id)
                engine.clearCancel(id)
                store.clearSchedule(id)
                store.setStatus(id, JobStatus.QUEUED)
                true
            }.getOrDefault(false)
            if (ok) count++
        }
        if (count > 0) {
            refreshCounts()
            ensureService()
            pump()
        }
        return count
    }

    /** Re-queues a failed/canceled download; partial files from a failed run are reused by yt-dlp. */
    fun retry(id: Long) = resume(id)

    fun cancel(id: Long) {
        scope.launch {
            if (running.containsKey(id)) {
                cancelRequested.add(id)
                engine.cancel(id)
            } else {
                // RUNNING/PROCESSING but not in this process = stale row after
                // process death; cancel it instead of letting it auto-resume.
                val job = store.load(id)
                val st = job?.status
                if (st == JobStatus.QUEUED || st == JobStatus.PAUSED || st == JobStatus.FAILED ||
                    st == JobStatus.RUNNING || st == JobStatus.PROCESSING
                ) {
                    cancelRequested.remove(id)
                    engine.clearCancel(id)
                    val incognito = job?.request?.incognito == true ||
                        runCatching { settingsSource.current().incognito }.getOrDefault(false)
                    if (incognito) store.deleteRecord(id) else store.setStatus(id, JobStatus.CANCELED)
                    workDirFor(id).deleteRecursively()
                    _events.tryEmit(ManagerEvent.Canceled(id))
                    refreshCounts()
                }
            }
        }
    }

    fun pauseAll() {
        scope.launch {
            running.keys.toList().forEach { pause(it) }
            store.queuedIds().forEach { pause(it) }
        }
    }

    fun resumeAll() {
        scope.launch { store.pausedIds().forEach { resume(it) } }
    }

    fun cancelAll() {
        scope.launch {
            running.keys.toList().forEach { cancel(it) }
            (store.queuedIds() + store.pausedIds()).forEach { cancel(it) }
        }
    }

    /**
     * Copies (or moves) a finished download and its side files to another SAF tree.
     * Returns false when nothing was exported. Throws [EngineException] on storage errors.
     */
    suspend fun exportFinished(id: Long, treeUri: String, move: Boolean): Boolean =
        withContext(Dispatchers.IO) {
            val done = store.finished(id) ?: return@withContext false
            if (!delivery.hasTreePermission(treeUri)) {
                throw EngineException(ErrorKind.STORAGE, "No permission for the chosen folder")
            }
            val copied = done.all().map { delivery.copyLocationToTree(it, treeUri) }
            val main = copied.first { it.isMain }
            // Record new locations first; only then remove originals, so a
            // failure never leaves the row pointing at deleted files.
            store.updateFinishedLocations(id, CompletedFiles(main, copied.filter { !it.isMain }, false))
            if (move) done.all().forEach { delivery.deleteLocation(it.location) }
            true
        }

    // ------------------------------------------------------------------ scheduling

    fun pump() {
        scope.launch {
            try {
            pumpLock.withLock {
                val settings = settingsSource.current()
                if (settings.wifiOnly && !isUnmetered()) {
                    // Stay QUEUED; the network callback re-pumps when Wi-Fi returns.
                    ensureNetworkCallback()
                } else {
                    val max = settings.maxConcurrentDownloads.coerceIn(1, 8)
                    val now = System.currentTimeMillis()
                    for (id in store.queuedIds()) {
                        if (running.size >= max) break
                        if (running.containsKey(id)) continue
                        // Scheduled download: a future start time stays QUEUED.
                        // A row that cannot be read is treated as due, never stranded.
                        val scheduledAt = runCatching {
                            store.load(id)?.request?.scheduledAtMillis
                        }.getOrNull()
                        if (scheduledAt != null && scheduledAt > now) continue
                        val job = scope.launch(Dispatchers.IO, start = CoroutineStart.LAZY) {
                            try {
                                runJob(id)
                            } finally {
                                pauseRequested.remove(id)
                                cancelRequested.remove(id)
                                engine.clearCancel(id)
                                filledTitles.remove(id)
                                running.remove(id)
                                liveMap.remove(id)
                                lastPersist.remove(id)
                                lastPublish.remove(id)
                                withContext(NonCancellable) { refreshCounts() }
                                pump()
                            }
                        }
                        running[id] = job
                        ensureService()
                        job.start()
                    }
                }
            }
            refreshCounts()
            } catch (t: Throwable) {
                // Scheduling must never take the process down at download start.
                android.util.Log.w("DownloadManager", "pump failed", t)
                com.sahalikhon.yoink.util.CrashLog.record(appContext, "download-pump", t)
            }
        }
    }

    /**
     * Arms a wakeup for the earliest future scheduled job: an in-process
     * timer while Nabbo is alive, plus an inexact AlarmManager alarm so a
     * killed process is woken near the chosen time. Inexact on purpose:
     * exact alarms need a special user grant on Android 12+; battery
     * settings may delay the start, which the sheet copy states plainly.
     */
    private fun armScheduleWakeup() {
        scope.launch {
            val now = System.currentTimeMillis()
            val next = runCatching {
                store.queuedIds().mapNotNull { id ->
                    store.load(id)?.request?.scheduledAtMillis
                }.filter { it > now }.minOrNull()
            }.getOrNull() ?: return@launch
            scheduleWakeupJob?.cancel()
            scheduleWakeupJob = scope.launch {
                kotlinx.coroutines.delay((next - System.currentTimeMillis()).coerceAtLeast(0L))
                ensureService()
                pump()
            }
            runCatching {
                val alarm = appContext.getSystemService(AlarmManager::class.java)
                val intent = Intent(
                    appContext,
                    com.sahalikhon.yoink.service.ScheduleReceiver::class.java
                ).setAction(com.sahalikhon.yoink.service.ScheduleReceiver.ACTION_SCHEDULE_DUE)
                val pending = PendingIntent.getBroadcast(
                    appContext, SCHEDULE_ALARM_CODE, intent,
                    PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
                )
                alarm?.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, next, pending)
            }
        }
    }

    /**
     * True on an unmetered network (Wi-Fi/Ethernet, including through a VPN,
     * whose transport is VPN but which inherits NOT_METERED from underneath).
     * A transport check would wrongly block wifi-only jobs behind a VPN.
     */
    private fun isUnmetered(): Boolean {
        val cm = appContext.getSystemService(ConnectivityManager::class.java) ?: return false
        val network = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(network) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED)
    }

    /** Re-pumps the queue whenever connectivity changes, so wifi-only jobs resume on Wi-Fi. */
    private fun ensureNetworkCallback() {
        if (!networkCallbackRegistered.compareAndSet(false, true)) return
        val cm = appContext.getSystemService(ConnectivityManager::class.java)
        if (cm == null) {
            networkCallbackRegistered.set(false)
            return
        }
        try {
            cm.registerDefaultNetworkCallback(object : ConnectivityManager.NetworkCallback() {
                override fun onAvailable(network: Network) = pump()
                override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) = pump()
            })
        } catch (e: Exception) {
            networkCallbackRegistered.set(false)
        }
    }

    private suspend fun runJob(id: Long) {
        // Pre-try failures must not leave the row QUEUED (pump would retry
        // in a tight loop) or RUNNING forever: mark FAILED and stop.
        val job = try {
            store.load(id)
        } catch (t: Throwable) {
            runCatching { store.setFailed(id, ErrorKind.UNKNOWN, t.message, null) }
            return
        } ?: return
        if (job.status != JobStatus.QUEUED) return
        // Wifi-only gate re-checked at job start (Wi-Fi may have dropped
        // between scheduling and running): the row stays QUEUED.
        val gate = try {
            settingsSource.current()
        } catch (t: Throwable) {
            runCatching { store.setFailed(id, ErrorKind.UNKNOWN, t.message, null) }
            return
        }
        if (gate.wifiOnly && !isUnmetered()) {
            ensureNetworkCallback()
            return
        }
        val title = job.title
        val incognitoJob = job.request.incognito || gate.incognito
        // Statistics consent snapshot at job start; sendDownloadStatistics
        // re-checks again at send time, so turning it off mid-download wins.
        val shareStatisticsAtStart = gate.shareStatistics && !incognitoJob
        val workDir = workDirFor(id).apply { mkdirs() }

        try {
            store.setStatus(id, JobStatus.RUNNING)
        } catch (t: Throwable) {
            runCatching { store.setFailed(id, ErrorKind.UNKNOWN, t.message, null) }
            return
        }
        liveMap[id] = LiveProgress(id, title, LivePhase.STARTING, 0f, 0L, -1L, 0L, 0L, null, emptyList())
        publish()
        _events.tryEmit(ManagerEvent.Started(id, title))
        refreshCounts()

        try {
            if (pauseRequested.contains(id) || cancelRequested.contains(id)) {
                throw EngineException(ErrorKind.CANCELED)
            }
            val settings = settingsSource.current()
            // Queued jobs also use the current engine immediately; updates
            // are background-only and never gate a download start.
            scheduleBackgroundUpdate(settings)
            maybeRecordUpdateCheck(settings)
            if (pauseRequested.contains(id) || cancelRequested.contains(id)) {
                throw EngineException(ErrorKind.CANCELED)
            }
            val engineRequest = Part2Bridge.engineRequest(job.request)
            // Reuse the sheet's probe: --load-info-json skips re-extraction.
            // Signed format URLs expire, so only within 3 h; on any failure
            // retry once the normal way (partial .part files resume).
            val cached = cachedProbe(job.request.url, settings, 3 * 60 * 60_000L)
            // Storage-full precheck: fail fast with a clear error instead of
            // downloading for minutes into a full disk. Estimate from the
            // cached probe (selected formats, else largest format) + headroom
            // for merge/postprocess copies; unknown size still needs a floor.
            run {
                val free = runCatching {
                    android.os.StatFs(workDir.absolutePath).availableBytes
                }.getOrNull()
                if (free != null) {
                    val formats = cached?.info?.formats.orEmpty()
                    val wantedIds = (job.request.quality as?
                        com.sahalikhon.yoink.data.model.QualitySelection.Custom)
                        ?.formatId?.split('+')?.map { it.trim() }.orEmpty()
                    val selected = formats.filter { it.formatId in wantedIds }
                        .mapNotNull { it.sizeBytes }.sum()
                    val estimate = when {
                        selected > 0 -> selected
                        formats.isNotEmpty() ->
                            formats.mapNotNull { it.sizeBytes }.maxOrNull() ?: 0L
                        else -> 0L
                    }
                    val needed = if (estimate > 0) estimate + estimate / 5 + 50L * 1024 * 1024
                        else 100L * 1024 * 1024
                    if (free < needed) {
                        throw EngineException(
                            ErrorKind.STORAGE_FULL,
                            "Not enough free space: ${free / (1024 * 1024)} MB free, " +
                                "about ${needed / (1024 * 1024)} MB needed."
                        )
                    }
                }
            }
            if (title.isNullOrBlank() && cached != null) {
                runCatching { store.updateInfo(id, cached.info) }
            }
            val infoFile = cached?.rawJson?.takeIf {
                job.request.mode != com.sahalikhon.yoink.data.model.DownloadMode.COMMAND
            }?.let { raw -> File(workDir, ".yoink-info.json").apply { writeText(raw) } }
            val outcome = try {
                engine.download(id, engineRequest, settings, workDir, infoFile) { p ->
                    onEngineProgress(id, title, p)
                }
            } catch (e: EngineException) {
                if (infoFile == null || e.kind == ErrorKind.CANCELED ||
                    pauseRequested.contains(id) || cancelRequested.contains(id)) throw e
                // --load-info-json reuse failed (expired signed URLs etc.):
                // evict so the next job re-probes instead of failing again.
                evictProbe(job.request.url, settings)
                if (pauseRequested.contains(id) || cancelRequested.contains(id)) {
                    throw EngineException(ErrorKind.CANCELED)
                }
                engine.download(id, engineRequest, settings, workDir, null) { p ->
                    onEngineProgress(id, title, p)
                }
            }

            if (outcome.skippedAlreadyDownloaded) {
                // Archive hit: completed as already-downloaded, not FAILED.
                if (job.request.incognito || settings.incognito) {
                    store.deleteRecord(id)
                } else {
                    store.markSkipped(id, outcome.note)
                }
                workDir.deleteRecursively()
                _events.emit(
                    ManagerEvent.Completed(
                        id, title, "", "application/octet-stream", 0L, false, outcome.note
                    )
                )
                return
            }
            // Pause/cancel pressed during the download's last moments must
            // still win over delivery.
            if (pauseRequested.contains(id) || cancelRequested.contains(id)) {
                throw EngineException(ErrorKind.CANCELED)
            }
            liveMap[id]?.let { liveMap[id] = it.copy(phase = LivePhase.MOVING, percent = 100f) }
            publish()
            store.setStatus(id, JobStatus.PROCESSING)
            val delivered = delivery.deliver(
                outcome.files, outcome.mainFile
                    ?: throw EngineException(ErrorKind.NO_OUTPUT, outcome.note),
                workDir, settings, engineRequest
            )
            if (job.request.incognito || settings.incognito) {
                // Incognito: the file is delivered, but no history row is kept.
                store.deleteRecord(id)
            } else {
                store.markCompleted(id, delivered)
            }
            workDir.deleteRecursively()
            _events.emit(
                ManagerEvent.Completed(
                    id, title, delivered.main.location, delivered.main.mimeType,
                    delivered.main.sizeBytes, delivered.usedFallback
                )
            )
            if (shareStatisticsAtStart) {
                sendDownloadStatistics(job.request, title, delivered.main.sizeBytes)
            }
        } catch (e: CancellationException) {
            withContext(NonCancellable) { store.setStatus(id, JobStatus.QUEUED) }
            throw e
        } catch (e: EngineException) {
            handleFailure(id, title, e, workDir, job.request.detailedOutput, incognitoJob)
        } catch (t: Throwable) {
            handleFailure(
                id, title, EngineException(ErrorKind.UNKNOWN, t.message, cause = t),
                workDir, job.request.detailedOutput, incognitoJob
            )
        }
    }

    private suspend fun handleFailure(
        id: Long, title: String?, e: EngineException, workDir: File,
        detailedOutput: Boolean = false, incognito: Boolean = false
    ) {
        if (e.kind == ErrorKind.CANCELED) {
            if (pauseRequested.contains(id) && !cancelRequested.contains(id)) {
                // Paused incognito keeps its row (it must be resumable).
                store.setStatus(id, JobStatus.PAUSED)
                _events.emit(ManagerEvent.Paused(id))
            } else {
                if (incognito) store.deleteRecord(id) else store.setStatus(id, JobStatus.CANCELED)
                workDir.deleteRecursively()
                _events.emit(ManagerEvent.Canceled(id))
            }
        } else {
            if (incognito) {
                // Incognito leaves no history row on failure either.
                store.deleteRecord(id)
                workDir.deleteRecursively()
            } else {
                // Detailed output keeps the full log tail on the queue row.
                val logLines = if (detailedOutput) 120 else 60
                store.setFailed(id, e.kind, e.detail, e.log.takeLast(logLines).joinToString("\n").ifBlank { null })
            }
            _events.emit(ManagerEvent.Failed(id, title, e.kind, e.detail))
        }
    }

    /** Titles learned mid-download, so live progress/notification is not "Untitled". */
    private val filledTitles = ConcurrentHashMap<Long, String>()

    private fun onEngineProgress(id: Long, title: String?, p: ProgressUpdate) {
        // Quick/share downloads enqueue before any probe: the first
        // "Destination:" (or merge) line carries the platform title.
        if (title.isNullOrBlank() && !filledTitles.containsKey(id)) {
            val line = p.line.orEmpty()
            val dest = when {
                line.contains("Destination:") -> line.substringAfter("Destination:").trim()
                line.contains("Merging formats into") ->
                    line.substringAfter("Merging formats into").trim().trim('"')
                else -> ""
            }
            val name = dest.substringAfterLast('/')
                .removeSuffix(".part")
                .substringBeforeLast('.')
                // Strip the trailing " [videoId]" from the output template.
                .replace(Regex("""\s*\[[^\]]*]\s*$"""), "").trim()
            if (name.isNotBlank() && !OutputFiles.isSide(dest.substringAfterLast('/'))) {
                filledTitles[id] = name
                val info = VideoInfo("", name, null, null, null, "", null, null,
                    false, null, emptyList(), emptyList())
                runCatching { runBlocking(Dispatchers.IO) { store.updateInfo(id, info) } }
            }
        }
        liveMap[id] = LiveProgress(
            id = id,
            title = title?.takeIf { it.isNotBlank() } ?: filledTitles[id],
            phase = when (p.phase) {
                EnginePhase.STARTING -> LivePhase.STARTING
                EnginePhase.DOWNLOADING -> LivePhase.DOWNLOADING
                EnginePhase.PROCESSING -> LivePhase.PROCESSING
            },
            percent = p.percent,
            speedBps = p.speedBps,
            etaSec = p.etaSec,
            downloadedBytes = p.downloadedBytes,
            totalBytes = p.totalBytes,
            lastLine = p.line,
            logTail = p.logTail
        )
        val now = SystemClock.elapsedRealtime()
        // yt-dlp can emit progress lines many times a second; publishing
        // every one recomposes queue/home/notification observers and feels
        // like lag on low-end phones. 4 updates/s is visually smooth.
        if (p.percent >= 100f || now - (lastPublish[id] ?: 0L) >= 250L) {
            lastPublish[id] = now
            publish()
        }
        if (now - (lastPersist[id] ?: 0L) >= 5_000L) {
            lastPersist[id] = now
            // runs on the yt-dlp reader thread (not main); blocking keeps DB writes ordered with later status writes
            runBlocking(Dispatchers.IO) {
                store.setProgress(id, p.percent, p.speedBps, p.etaSec, p.downloadedBytes, p.totalBytes)
            }
        }
    }

    private suspend fun refreshCounts() {
        queuedCount = store.queuedIds().size
        pausedCount = store.pausedIds().size
        publish()
    }

    private fun publish() {
        _state.value = ManagerState(liveMap.toMap(), queuedCount, pausedCount)
    }

    private fun workDirFor(id: Long): File {
        val root = appContext.getExternalFilesDir(null) ?: appContext.filesDir
        return File(File(root, "work"), id.toString())
    }
}

// ====================================================================== file delivery

/**
 * Moves finished files out of a job's work dir to the chosen SAF tree,
 * Downloads/Nabbo, or the app-private folder. A metadata subdirectory inside
 * the work dir (uploader/playlist/site) is preserved in the target.
 */
internal class FileDelivery(private val ctx: Context) {
    private fun isNoSpace(e: Throwable): Boolean {
        var t: Throwable? = e
        while (t != null) {
            if (t.message?.contains("No space", true) == true ||
                t.message?.contains("ENOSPC", true) == true) return true
            if (t is android.system.ErrnoException &&
                t.errno == android.system.OsConstants.ENOSPC) return true
            t = t.cause
        }
        return false
    }

    private val resolver get() = ctx.contentResolver

    fun hasTreePermission(tree: String): Boolean =
        resolver.persistedUriPermissions.any { it.uri.toString() == tree && it.isWritePermission }

    fun deliver(
        files: List<File>,
        main: File,
        workDir: File,
        settings: EngineSettings,
        request: EngineRequest
    ): CompletedFiles {
        val privateDirectory = request.usePrivateDirectory || settings.usePrivateDirectory
        // Per-mode folder wins, then the request snapshot, then the generic folder.
        val wantedTree = when (request.mode) {
            EngineMode.VIDEO -> settings.videoDirectoryUri
            EngineMode.AUDIO -> settings.audioDirectoryUri
            EngineMode.COMMAND -> settings.commandDirectoryUri
        } ?: request.outputTreeUri ?: settings.outputTreeUri
        val tree = if (privateDirectory) null else wantedTree?.takeIf { hasTreePermission(it) }
        var usedFallback = !privateDirectory && wantedTree != null && tree == null
        val ordered = listOf(main) + files.filter { it != main }
        val delivered = ArrayList<DeliveredFile>(ordered.size)
        for (f in ordered) {
          try {
            // Sanitised + UTF-8 byte-limited name for every target
            // (MediaStore/SAF/plain file), whatever the template produced.
            val safeName = FileNameSanitizer.sanitizeFileName(f.name)
            val mime = mimeFor(safeName)
            val subPath = subPathOf(f, workDir)
            var location: String? = null
            if (privateDirectory) {
                // App-private external files Download/Nabbo; no MediaStore publish.
                location = try {
                    saveToAppFolder(f, safeName, subPath)
                } catch (e: Exception) {
                    throw EngineException(
                        if (isNoSpace(e)) ErrorKind.STORAGE_FULL else ErrorKind.STORAGE,
                        e.message, cause = e
                    )
                }
            }
            if (location == null && tree != null) {
                location = try { saveToTree(f, safeName, tree, mime, subPath) } catch (e: Exception) { usedFallback = true; null }
            }
            if (location == null && !privateDirectory) {
                location = try { saveToPublicDownloads(f, safeName, mime, subPath) } catch (e: Exception) { null }
            }
            if (location == null && !privateDirectory) {
                usedFallback = true
                location = try {
                    saveToAppFolder(f, safeName, subPath)
                } catch (e: Exception) {
                    throw EngineException(
                        if (isNoSpace(e)) ErrorKind.STORAGE_FULL else ErrorKind.STORAGE,
                        e.message, cause = e
                    )
                }
            }
            val finalLocation: String = location ?: throw EngineException(ErrorKind.STORAGE, "No target")
            delivered += DeliveredFile(finalLocation, safeName, mime, f.length(), f == main)
          } catch (e: EngineException) {
            // Main file failure fails the job; a side file (subtitle/
            // thumbnail) failure after main delivery must not orphan the
            // delivered main file or cause a duplicate on retry.
            if (f == main || delivered.none { it.isMain }) throw e
            android.util.Log.w("FileDelivery", "Side file delivery failed: ${f.name}", e)
          }
        }
        files.forEach { it.delete() }
        return CompletedFiles(delivered.first { it.isMain }, delivered.filter { !it.isMain }, usedFallback)
    }

    /** Sanitised subdirectory segments of [file] relative to the job work dir. */
    private fun subPathOf(file: File, workDir: File): List<String> {
        val parent = runCatching { file.relativeTo(workDir).parentFile }.getOrNull() ?: return emptyList()
        return parent.path.split(File.separatorChar)
            .map { FileNameSanitizer.sanitize(it.trim(), "folder") }
            .filter { it.isNotEmpty() && it != "." && it != ".." }
    }

    // ---- targets

    private fun saveToTree(file: File, name: String, tree: String, mime: String, subPath: List<String> = emptyList()): String {
        val treeUri = Uri.parse(tree)
        var parent = DocumentsContract.buildDocumentUriUsingTree(treeUri, DocumentsContract.getTreeDocumentId(treeUri))
        for (segment in subPath) {
            parent = findOrCreateTreeDir(treeUri, parent, segment)
        }
        val doc = DocumentsContract.createDocument(resolver, parent, mime, name)
            ?: throw IOException("createDocument returned null")
        try {
            val out = resolver.openOutputStream(doc, "w") ?: throw IOException("openOutputStream returned null")
            out.use { o -> file.inputStream().use { it.copyTo(o, 256 * 1024) } }
        } catch (e: Exception) {
            runCatching { DocumentsContract.deleteDocument(resolver, doc) }
            throw e
        }
        return doc.toString()
    }

    /** Existing child directory named [name] under [parent], or a newly created one. */
    private fun findOrCreateTreeDir(treeUri: Uri, parent: Uri, name: String): Uri {
        val parentId = DocumentsContract.getDocumentId(parent)
        val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, parentId)
        try {
            resolver.query(
                childrenUri,
                arrayOf(
                    DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                    DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                    DocumentsContract.Document.COLUMN_MIME_TYPE
                ),
                null, null, null
            )?.use { c ->
                while (c.moveToNext()) {
                    if (c.getString(1) == name &&
                        c.getString(2) == DocumentsContract.Document.MIME_TYPE_DIR
                    ) {
                        return DocumentsContract.buildDocumentUriUsingTree(treeUri, c.getString(0))
                    }
                }
            }
        } catch (e: Exception) {
            // Fall through and try creating it.
        }
        return DocumentsContract.createDocument(
            resolver, parent, DocumentsContract.Document.MIME_TYPE_DIR, name
        ) ?: throw IOException("Could not create folder $name")
    }

    private fun saveToPublicDownloads(file: File, name: String, mime: String, subPath: List<String> = emptyList()): String {
        val relativeDir = (listOf(Environment.DIRECTORY_DOWNLOADS, "Nabbo") + subPath)
            .joinToString("/")
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, name)
                put(MediaStore.MediaColumns.MIME_TYPE, mime)
                // Default folder is Download/Nabbo (+ optional metadata subfolder).
                put(MediaStore.MediaColumns.RELATIVE_PATH, relativeDir)
                put(MediaStore.MediaColumns.IS_PENDING, 1)
            }
            val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                ?: throw IOException("MediaStore insert failed")
            try {
                val out = resolver.openOutputStream(uri, "w") ?: throw IOException("openOutputStream returned null")
                out.use { o -> file.inputStream().use { it.copyTo(o, 256 * 1024) } }
                val done = ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }
                resolver.update(uri, done, null, null)
            } catch (e: Exception) {
                runCatching { resolver.delete(uri, null, null) }
                throw e
            }
            return uri.toString()
        }
        @Suppress("DEPRECATION")
        var dir = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), "Nabbo")
        subPath.forEach { dir = File(dir, it) }
        dir.mkdirs()
        if (!dir.isDirectory || !dir.canWrite()) throw IOException("Downloads/Nabbo is not writable")
        val dest = uniqueFile(dir, name)
        try {
            file.copyTo(dest, overwrite = false)
        } catch (e: Exception) {
            dest.delete()
            throw e
        }
        MediaScannerConnection.scanFile(ctx, arrayOf(dest.absolutePath), null, null)
        return dest.absolutePath
    }

    private fun saveToAppFolder(file: File, name: String, subPath: List<String> = emptyList()): String {
        // App-private external files Download/Nabbo (files/Download/Nabbo).
        val base = ctx.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS) ?: File(ctx.filesDir, "downloads")
        var dir = File(base, "Nabbo")
        subPath.forEach { dir = File(dir, it) }
        dir.mkdirs()
        val dest = uniqueFile(dir, name)
        try {
            file.copyTo(dest, overwrite = false)
        } catch (e: Exception) {
            dest.delete()
            throw e
        }
        return dest.absolutePath
    }

    private fun uniqueFile(dir: File, name: String): File {
        var f = File(dir, name)
        if (!f.exists()) return f
        val stem = name.substringBeforeLast('.', name)
        val ext = name.substringAfterLast('.', "")
        var n = 1
        while (f.exists()) {
            f = File(dir, if (ext.isEmpty()) "$stem ($n)" else "$stem ($n).$ext")
            n++
        }
        return f
    }

    // ---- export / delete of already delivered locations

    fun copyLocationToTree(src: DeliveredFile, tree: String): DeliveredFile {
        val name = FileNameSanitizer.sanitizeFileName(displayNameOf(src))
        val mime = mimeFor(name)
        val treeUri = Uri.parse(tree)
        val parent = DocumentsContract.buildDocumentUriUsingTree(treeUri, DocumentsContract.getTreeDocumentId(treeUri))
        val doc = DocumentsContract.createDocument(resolver, parent, mime, name)
            ?: throw EngineException(ErrorKind.STORAGE, "createDocument returned null")
        try {
            val input = if (src.location.startsWith("content://")) resolver.openInputStream(Uri.parse(src.location))
            else File(src.location).inputStream()
            val out = resolver.openOutputStream(doc, "w") ?: throw IOException("openOutputStream returned null")
            (input ?: throw IOException("source not readable")).use { i -> out.use { o -> i.copyTo(o, 256 * 1024) } }
        } catch (e: Exception) {
            runCatching { DocumentsContract.deleteDocument(resolver, doc) }
            throw EngineException(ErrorKind.STORAGE, e.message, cause = e)
        }
        return src.copy(location = doc.toString(), displayName = name, mimeType = mime)
    }

    private fun displayNameOf(src: DeliveredFile): String {
        if (src.location.startsWith("content://")) {
            try {
                resolver.query(Uri.parse(src.location), arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)
                    ?.use { c -> if (c.moveToFirst()) c.getString(0)?.let { if (it.isNotBlank()) return it } }
            } catch (e: Exception) {
                // fall through to the stored name
            }
        } else {
            File(src.location).name.takeIf { it.isNotBlank() }?.let { return it }
        }
        return src.displayName
    }

    fun deleteLocation(location: String) {
        runCatching {
            if (location.startsWith("content://")) {
                val uri = Uri.parse(location)
                val ok = try { DocumentsContract.deleteDocument(resolver, uri) } catch (e: Exception) { false }
                if (!ok) resolver.delete(uri, null, null)
            } else {
                File(location).delete()
            }
        }
    }

    private fun mimeFor(name: String): String {
        val ext = name.substringAfterLast('.', "").lowercase()
        return when (ext) {
            "mkv" -> "video/x-matroska"
            "webm" -> "video/webm"
            "mp4", "m4v" -> "video/mp4"
            "m4a" -> "audio/mp4"
            "opus", "ogg" -> "audio/ogg"
            "mp3" -> "audio/mpeg"
            "flac" -> "audio/flac"
            "wav" -> "audio/x-wav"
            "srt" -> "application/x-subrip"
            "vtt" -> "text/vtt"
            "lrc", "ass" -> "text/plain"
            "jpg", "jpeg" -> "image/jpeg"
            "png" -> "image/png"
            "webp" -> "image/webp"
            "json" -> "application/json"
            else -> MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext) ?: "application/octet-stream"
        }
    }
}
