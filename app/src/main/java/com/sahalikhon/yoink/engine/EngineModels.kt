package com.sahalikhon.yoink.engine

import androidx.annotation.StringRes
import com.sahalikhon.yoink.R
import com.sahalikhon.yoink.data.model.DownloadRequest
import kotlinx.coroutines.flow.Flow
import java.io.File

/** Engine-level download mode (mapped from Part 2 DownloadMode in Part2Bridge). */
enum class EngineMode { AUDIO, VIDEO, COMMAND }

/** Engine-level SponsorBlock handling (mapped from SponsorBlockMode in Part2Bridge). */
enum class EngineSponsorBlock { OFF, REMOVE, MARK }

/** Engine-level output subdirectory (mapped from SubdirectoryMode in Part2Bridge). */
enum class EngineSubdirectory { NONE, UPLOADER, PLAYLIST, SITE }

/** Everything YtDlpEngine needs to build one yt-dlp invocation. Plain data, no Part 2 types. */
data class EngineRequest(
    val url: String,
    val mode: EngineMode,
    val autoQuality: Boolean = true,
    val videoFormatId: String? = null,
    val audioFormatId: String? = null,
    val maxHeight: Int? = null,
    val videoContainer: String? = null,
    val audioFormat: String? = null,
    val audioBitrateKbps: Int? = null,
    val writeSubtitles: Boolean = false,
    val embedSubtitles: Boolean = false,
    val subtitleLanguages: List<String> = emptyList(),
    val autoSubtitles: Boolean = false,
    val writeThumbnail: Boolean = false,
    val embedThumbnail: Boolean = false,
    val embedMetadata: Boolean = false,
    val outputTemplate: String? = null,
    val customCommand: String? = null,
    val sponsorBlockMode: EngineSponsorBlock = EngineSponsorBlock.OFF,
    val sponsorBlockCategories: String = "sponsor,intro,outro,selfpromo",
    val downloadArchive: Boolean = false,
    val restrictFilenames: Boolean = false,
    val subdirectoryMode: EngineSubdirectory = EngineSubdirectory.NONE,
    val convertToMp3: Boolean = false,
    val cropArtwork: Boolean = false,
    val remuxMkv: Boolean = false,
    val formatSorting: String = "",
    val clipStart: String = "",
    val clipEnd: String = "",
    val mergeMultipleAudio: Boolean = false,
    val detailedOutput: Boolean = false,
    val incognito: Boolean = false,
    val usePrivateDirectory: Boolean = false,
    /** Per-request SAF tree URI (already resolved per mode); null = settings tree / default folder. */
    val outputTreeUri: String? = null
)

/** Engine-level yt-dlp update channel (mapped from Part 2 YtDlpChannel). */
enum class EngineUpdateChannel { STABLE, NIGHTLY, MASTER }

/** Live settings snapshot (read fresh for every job so changes apply to the next job). */
data class EngineSettings(
    val proxy: String? = null,
    val rateLimitBytesPerSec: Long = 0L,
    val concurrentFragments: Int = 1,
    val retries: Int = 10,
    val fragmentRetries: Int = 10,
    val socketTimeoutSec: Int = 30,
    val forceIpv4: Boolean = false,
    val geoBypassCountry: String? = null,
    val cookiesFilePath: String? = null,
    val maxConcurrentDownloads: Int = 2,
    val outputTreeUri: String? = null,
    val updateChannel: EngineUpdateChannel = EngineUpdateChannel.NIGHTLY,
    val autoUpdateEngine: Boolean = true,
    /** Jobs do not start while the device is on cellular data only. */
    val wifiOnly: Boolean = false,
    /** Download-finished notifications on/off (foreground progress always shows). */
    val notificationsEnabled: Boolean = true,
    /**
     * App-private download-archive file for --download-archive. Null lets the
     * engine place it under its own no-backup files dir (the bridge has no Context).
     */
    val downloadArchivePath: String? = null,
    /** aria2c external downloader; honoured only once the downloaded pack is ready. */
    val useAria2: Boolean = true,
    /** Per-mode SAF tree URIs; delivery prefers these over the generic tree. */
    val videoDirectoryUri: String? = null,
    val audioDirectoryUri: String? = null,
    val commandDirectoryUri: String? = null,
    /** Settings-level fallbacks for jobs whose request snapshot predates these options. */
    val usePrivateDirectory: Boolean = false,
    val incognito: Boolean = false,
    val subdirectoryMode: EngineSubdirectory = EngineSubdirectory.NONE,
    val restrictFilenames: Boolean = false,
    /** Share anonymous download statistics after a download finishes. */
    val shareStatistics: Boolean = true
) {
    val updateNightly: Boolean get() = updateChannel != EngineUpdateChannel.STABLE
}

enum class EnginePhase { STARTING, DOWNLOADING, PROCESSING }

data class ProgressUpdate(
    val phase: EnginePhase,
    val percent: Float,
    val speedBps: Long,
    val etaSec: Long,
    val downloadedBytes: Long,
    val totalBytes: Long,
    val line: String?,
    val logTail: List<String>
)

data class DownloadOutcome(
    val files: List<File>,
    /** Null only when [skippedAlreadyDownloaded] (archive hit, nothing written). */
    val mainFile: File?,
    val log: List<String>,
    /** yt-dlp skipped the item because it is already in the download archive. */
    val skippedAlreadyDownloaded: Boolean = false,
    val note: String? = null
)

enum class ErrorKind(@StringRes val messageRes: Int) {
    NETWORK(R.string.p3_err_network),
    RATE_LIMITED(R.string.p3_err_rate_limited),
    LOGIN_REQUIRED(R.string.p3_err_login),
    PRIVATE_MEDIA(R.string.p2_err_private_media),
    AGE_RESTRICTED(R.string.p2_err_age_restricted),
    HTTP_FORBIDDEN(R.string.p2_err_extraction_failed),
    INVALID_REQUEST(R.string.p3_err_invalid_command),
    UNAVAILABLE(R.string.p3_err_unavailable),
    UNSUPPORTED_URL(R.string.p3_err_unsupported),
    GEO_BLOCKED(R.string.p3_err_geo),
    FORMAT_UNAVAILABLE(R.string.p3_err_format),
    POSTPROCESS(R.string.p3_err_postprocess),
    STORAGE_FULL(R.string.p3_err_storage_full),
    STORAGE(R.string.p3_err_storage),
    INVALID_COMMAND(R.string.p3_err_invalid_command),
    BLOCKED_OPTION(R.string.p3_err_blocked_option),
    NO_OUTPUT(R.string.p3_err_no_output),
    PARSE(R.string.p3_err_parse),
    NOT_INITIALIZED(R.string.p3_err_not_initialized),
    ENGINE_API(R.string.p3_err_engine_api),
    BUSY(R.string.p3_err_busy),
    CANCELED(R.string.p3_err_canceled),
    UNKNOWN(R.string.p3_err_unknown)
}

class EngineException(
    val kind: ErrorKind,
    val detail: String? = null,
    val log: List<String> = emptyList(),
    cause: Throwable? = null
) : Exception(detail ?: kind.name, cause)

// ---------------------------------------------------------------- probe (yt-dlp JSON) models

data class ProbeFormat(
    val formatId: String,
    val ext: String?,
    val vcodec: String?,
    val acodec: String?,
    val width: Int?,
    val height: Int?,
    val fps: Double?,
    val tbrKbps: Double?,
    val abrKbps: Double?,
    val vbrKbps: Double?,
    val filesizeBytes: Long?,
    val filesizeIsApprox: Boolean,
    val formatNote: String?,
    val protocol: String?,
    val language: String?,
    val languagePreference: Double? = null,
    val dynamicRange: String?,
    val hasVideo: Boolean,
    val hasAudio: Boolean
)

data class ProbeEntry(
    val index: Int,
    val id: String?,
    val url: String,
    val title: String?,
    val uploader: String?,
    val durationSec: Long?,
    val thumbnail: String?
)

data class ProbeInfo(
    val id: String?,
    val url: String?,
    val title: String?,
    val uploader: String?,
    val durationSec: Long?,
    val thumbnail: String?,
    val description: String?,
    val viewCount: Long?,
    val uploadDate: String?,
    val isLive: Boolean,
    val extractor: String?,
    val formats: List<ProbeFormat>,
    val subtitleLanguages: List<String>,
    val autoCaptionLanguages: List<String>,
    val isPlaylist: Boolean,
    val playlistCount: Int?,
    val entries: List<ProbeEntry>,
    /** Raw --dump-single-json line; reused via --load-info-json so download skips re-extraction. */
    val rawJson: String? = null
)

// ---------------------------------------------------------------- queue contracts

enum class JobStatus { QUEUED, RUNNING, PROCESSING, PAUSED, COMPLETED, FAILED, CANCELED }

data class QueuedJob(
    val id: Long,
    val request: DownloadRequest,
    val title: String?,
    val status: JobStatus
)

data class DeliveredFile(
    val location: String,      // "content://..." URI string or absolute file path
    val displayName: String,
    val mimeType: String,
    val sizeBytes: Long,
    val isMain: Boolean
)

data class CompletedFiles(
    val main: DeliveredFile,
    val side: List<DeliveredFile>,
    val usedFallback: Boolean
) {
    fun all(): List<DeliveredFile> = listOf(main) + side
}

/** Everything DownloadManager needs from persistence. Implemented over Part 2 repositories in Part2Bridge. */
interface QueueStore {
    suspend fun insertQueued(requests: List<DownloadRequest>, infos: List<com.sahalikhon.yoink.data.model.VideoInfo?> = emptyList()): List<Long>
    suspend fun updateInfo(id: Long, info: com.sahalikhon.yoink.data.model.VideoInfo)
    suspend fun load(id: Long): QueuedJob?
    suspend fun queuedIds(): List<Long>
    suspend fun pausedIds(): List<Long>
    suspend fun failedIds(): List<Long> = emptyList()
    /** Clears a future scheduled start so the job can run now. */
    suspend fun clearSchedule(id: Long) {}
    suspend fun resetInterrupted(): Int
    suspend fun setStatus(id: Long, status: JobStatus)
    suspend fun setProgress(
        id: Long, percent: Float, speedBps: Long, etaSec: Long, downloadedBytes: Long, totalBytes: Long
    )
    suspend fun setFailed(id: Long, kind: ErrorKind, detail: String?, log: String?)
    suspend fun markCompleted(id: Long, files: CompletedFiles)
    /** Removes the queue/history row entirely (incognito completion). The delivered file stays. */
    suspend fun deleteRecord(id: Long)
    /** Active (queued/running/paused) jobs, for duplicate detection. */
    suspend fun activeJobs(): List<QueuedJob> = emptyList()
    /** Completed without a delivered file (already in the download archive). */
    suspend fun markSkipped(id: Long, note: String?) = setStatus(id, JobStatus.COMPLETED)
    suspend fun finished(id: Long): CompletedFiles?
    suspend fun updateFinishedLocations(id: Long, files: CompletedFiles)
}

interface EngineSettingsSource {
    suspend fun current(): EngineSettings
    /** Live settings stream, if the source has one (wifi-only / concurrency changes re-pump). */
    fun observe(): Flow<EngineSettings>? = null
    /** Persists the last yt-dlp update-check time shown in Settings. */
    suspend fun recordUpdateCheck(nowMillis: Long) {}
}

// ---------------------------------------------------------------- live state for UI / service

enum class LivePhase { STARTING, DOWNLOADING, PROCESSING, MOVING }

data class LiveProgress(
    val id: Long,
    val title: String?,
    val phase: LivePhase,
    val percent: Float,
    val speedBps: Long,
    val etaSec: Long,
    val downloadedBytes: Long,
    val totalBytes: Long,
    val lastLine: String?,
    val logTail: List<String>
)

data class ManagerState(
    val live: Map<Long, LiveProgress> = emptyMap(),
    val queuedCount: Int = 0,
    val pausedCount: Int = 0
) {
    val runningCount: Int get() = live.size
    val isIdle: Boolean get() = live.isEmpty() && queuedCount == 0
}

sealed interface ManagerEvent {
    val id: Long

    data class Started(override val id: Long, val title: String?) : ManagerEvent
    data class Paused(override val id: Long) : ManagerEvent
    data class Canceled(override val id: Long) : ManagerEvent
    data class Completed(
        override val id: Long,
        val title: String?,
        val location: String,
        val mimeType: String,
        val sizeBytes: Long,
        val usedFallback: Boolean,
        /** Set for archive-skipped completions (no file was delivered). */
        val note: String? = null
    ) : ManagerEvent

    data class Failed(
        override val id: Long,
        val title: String?,
        val kind: ErrorKind,
        val detail: String?
    ) : ManagerEvent
}

data class EnqueueResult(
    val ids: List<Long>,
    val expandedFromPlaylist: Boolean,
    /** Requests not inserted because an active job for the same URL already exists. */
    val skippedDuplicates: Int = 0,
    val note: String? = null
)
