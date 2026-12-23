package com.sahalikhon.yoink.engine

import android.net.Uri
import android.webkit.MimeTypeMap
import com.sahalikhon.yoink.data.local.DownloadDao
import com.sahalikhon.yoink.data.model.AppSettings
import com.sahalikhon.yoink.data.model.DownloadMode
import com.sahalikhon.yoink.data.model.DownloadRequest
import com.sahalikhon.yoink.data.model.DownloadStatus
import com.sahalikhon.yoink.data.model.MediaFormat
import com.sahalikhon.yoink.data.model.PlaylistEntry
import com.sahalikhon.yoink.data.model.QualitySelection
import com.sahalikhon.yoink.data.model.SponsorBlockMode
import com.sahalikhon.yoink.data.model.SubdirectoryMode
import com.sahalikhon.yoink.data.model.VideoInfo
import com.sahalikhon.yoink.data.model.YtDlpChannel
import com.sahalikhon.yoink.data.repository.DownloadRepository
import com.sahalikhon.yoink.data.settings.SettingsRepository
import com.sahalikhon.yoink.util.AppError
import com.sahalikhon.yoink.util.AppErrorType
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlin.math.roundToInt

/**
 * THE ONLY FILE THAT MAPS BETWEEN PART 2 AND PART 3 TYPES.
 *
 * Part 2 (data/settings): [DownloadRequest], [AppSettings], [MediaFormat], [VideoInfo],
 * [DownloadRepository], [DownloadDao], [SettingsRepository].
 * Part 3 (engine/service): [EngineRequest], [EngineSettings], [QueueStore],
 * [EngineSettingsSource] and the probe models in EngineModels.kt.
 *
 * Mapping notes (real Part 2 shapes, verified against source):
 *  - Quality is a [QualitySelection]; an explicit format id lives on
 *    [QualitySelection.Custom.formatId] and goes to the video slot for VIDEO
 *    (a video-only pick is already stored as "<id>+bestaudio") and to the
 *    audio slot for AUDIO. COMMAND mode carries neither; customCommand governs.
 *  - [DownloadRequest.directoryUri] (already resolved per mode by
 *    `DownloadRequest.fromSettings`) rides on [EngineRequest.outputTreeUri];
 *    delivery prefers the per-mode settings tree, then the request tree, then
 *    the generic settings tree, then Downloads/Yoink.
 *  - There is no auto-subtitle / geo-bypass setting in Part 2, so those
 *    engine fields are fixed off/null rather than invented. Cookies come
 *    from the Network settings import.
 *  - [YtDlpChannel] maps one-to-one to the engine update channel; the
 *    0.18.1 library updater supports stable, nightly and master.
 *  - Side files and mime type have no Room column: [RepositoryQueueStore.finished]
 *    rebuilds only the main file from outputUri/outputName/fileSizeBytes and
 *    derives the mime type from the file name; side files are not persisted.
 */
object Part2Bridge {

    // ------------------------------------------------------------------ request mapping

    fun engineRequest(r: DownloadRequest): EngineRequest {
        val custom = r.quality as? QualitySelection.Custom
        val formatId = custom?.formatId?.trim()?.takeIf { it.isNotEmpty() }
        return EngineRequest(
            url = r.url,
            mode = when (r.mode) {
                DownloadMode.AUDIO -> EngineMode.AUDIO
                DownloadMode.VIDEO -> EngineMode.VIDEO
                DownloadMode.COMMAND -> EngineMode.COMMAND
            },
            autoQuality = r.quality.isAuto,
            videoFormatId = if (r.mode == DownloadMode.VIDEO) formatId else null,
            audioFormatId = if (r.mode == DownloadMode.AUDIO) formatId else null,
            maxHeight = custom?.maxHeight,
            videoContainer = r.videoContainer.ext,
            audioFormat = r.audioFormat.ext,
            audioBitrateKbps = custom?.audioBitrateKbps,
            writeSubtitles = r.downloadSubtitles,
            embedSubtitles = r.embedSubtitles,
            subtitleLanguages = r.subtitleLanguages
                .split(',')
                .map { it.trim() }
                .filter { it.isNotEmpty() },
            // No separate auto-caption setting: subtitles on = manual + auto.
            autoSubtitles = r.downloadSubtitles || r.embedSubtitles,
            writeThumbnail = r.writeThumbnail,
            embedThumbnail = r.embedThumbnail,
            embedMetadata = r.embedMetadata,
            outputTemplate = r.filenameTemplate,
            customCommand = r.customCommand,
            sponsorBlockMode = when (r.sponsorBlockMode) {
                SponsorBlockMode.OFF -> EngineSponsorBlock.OFF
                SponsorBlockMode.REMOVE -> EngineSponsorBlock.REMOVE
                SponsorBlockMode.MARK -> EngineSponsorBlock.MARK
            },
            sponsorBlockCategories = r.sponsorBlockCategories,
            downloadArchive = r.downloadArchive,
            restrictFilenames = r.restrictFilenames,
            subdirectoryMode = r.subdirectoryMode.toEngine(),
            convertToMp3 = r.convertToMp3,
            cropArtwork = r.cropArtwork,
            remuxMkv = r.remuxMkv,
            formatSorting = r.formatSorting,
            clipStart = r.clipStart,
            clipEnd = r.clipEnd,
            mergeMultipleAudio = r.mergeMultipleAudio,
            detailedOutput = r.detailedOutput,
            incognito = r.incognito,
            usePrivateDirectory = r.usePrivateDirectory,
            outputTreeUri = r.directoryUri?.ifBlank { null }
        )
    }

    fun isPlaylist(r: DownloadRequest): Boolean = r.downloadPlaylist

    fun playlistItems(r: DownloadRequest): String? = r.playlistItems

    /**
     * One playlist entry -> its own single-video request (playlist flags cleared).
     * Title/thumbnail/uploader/duration are not request fields; they live on the
     * Room row and are filled in via DownloadRepository.updateInfo.
     */
    fun childRequest(base: DownloadRequest, e: ProbeEntry): DownloadRequest = base.copy(
        url = e.url,
        downloadPlaylist = false,
        playlistItems = null
    )

    // ------------------------------------------------------------------ settings mapping

    fun engineSettings(s: AppSettings): EngineSettings = EngineSettings(
        proxy = s.network.proxy.ifBlank { null },
        rateLimitBytesPerSec = s.network.rateLimitKbps.toLong().coerceAtLeast(0L) * 1024L,
        concurrentFragments = s.network.concurrentFragments,
        retries = s.network.retries,
        fragmentRetries = s.network.retries,
        socketTimeoutSec = s.network.socketTimeoutSeconds,
        forceIpv4 = s.network.forceIpv4,
        geoBypassCountry = null,
        cookiesFilePath = s.network.cookiesFilePath,
        maxConcurrentDownloads = s.general.maxConcurrentDownloads,
        outputTreeUri = s.directory.directoryUri?.ifBlank { null },
        wifiOnly = s.network.wifiOnly,
        notificationsEnabled = s.general.notificationsEnabled,
        // No Context here: the engine resolves the archive path itself.
        downloadArchivePath = null,
        useAria2 = s.network.useAria2,
        shareStatistics = s.network.shareStatistics,
        videoDirectoryUri = s.directory.videoDirectoryUri?.ifBlank { null },
        audioDirectoryUri = s.directory.audioDirectoryUri?.ifBlank { null },
        commandDirectoryUri = s.directory.commandDirectoryUri?.ifBlank { null },
        usePrivateDirectory = s.directory.usePrivateDirectory,
        incognito = s.general.incognito,
        subdirectoryMode = s.directory.effectiveSubdirectoryMode.toEngine(),
        restrictFilenames = s.directory.restrictFilenames,
        updateChannel = when (s.general.ytDlpChannel) {
            YtDlpChannel.STABLE -> EngineUpdateChannel.STABLE
            YtDlpChannel.NIGHTLY -> EngineUpdateChannel.NIGHTLY
            YtDlpChannel.MASTER -> EngineUpdateChannel.MASTER
        },
        autoUpdateEngine = s.general.ytDlpAutoUpdate
    )

    // ------------------------------------------------------------------ probe -> Part 2 models

    fun toMediaFormat(f: ProbeFormat): MediaFormat = MediaFormat(
        formatId = f.formatId,
        ext = f.ext,
        formatNote = f.formatNote,
        resolution = f.height?.let { h -> if (f.width != null) "${f.width}x$h" else "${h}p" },
        width = f.width,
        height = f.height,
        fps = f.fps?.roundToInt(),
        vcodec = f.vcodec.takeIf { f.hasVideo },
        acodec = f.acodec.takeIf { f.hasAudio },
        hasVideo = f.hasVideo,
        hasAudio = f.hasAudio,
        abrKbps = f.abrKbps?.roundToInt(),
        vbrKbps = f.vbrKbps?.roundToInt(),
        tbrKbps = f.tbrKbps?.roundToInt(),
        // ProbeFormat.filesizeBytes already merges exact/approx (see ProbeParser);
        // keep the value in the column matching its accuracy.
        fileSizeBytes = if (f.filesizeIsApprox) null else f.filesizeBytes,
        fileSizeApproxBytes = if (f.filesizeIsApprox) f.filesizeBytes else null,
        protocol = f.protocol,
        language = f.language,
        languagePreference = f.languagePreference
    )

    fun toVideoInfo(p: ProbeInfo): VideoInfo = VideoInfo(
        id = p.id.orEmpty(),
        title = p.title.orEmpty(),
        uploader = p.uploader,
        durationSeconds = p.durationSec,
        thumbnailUrl = p.thumbnail,
        webpageUrl = p.url.orEmpty(),
        extractor = p.extractor,
        uploadDate = p.uploadDate,
        isPlaylist = p.isPlaylist,
        playlistCount = p.playlistCount,
        formats = p.formats.map(::toMediaFormat),
        subtitleLanguages = p.subtitleLanguages,
        autoCaptionLanguages = p.autoCaptionLanguages,
        isLive = p.isLive,
        entries = p.entries.map { e ->
            PlaylistEntry(
                // Real playlist_index from yt-dlp, not the list position.
                index = e.index,
                id = e.id,
                title = e.title,
                url = e.url,
                durationSeconds = e.durationSec,
                thumbnailUrl = e.thumbnail
            )
        }
    )

    private fun SubdirectoryMode.toEngine(): EngineSubdirectory = when (this) {
        SubdirectoryMode.NONE -> EngineSubdirectory.NONE
        SubdirectoryMode.UPLOADER -> EngineSubdirectory.UPLOADER
        SubdirectoryMode.PLAYLIST -> EngineSubdirectory.PLAYLIST
        SubdirectoryMode.SITE -> EngineSubdirectory.SITE
    }
}

/** Settings flow (Part 2 DataStore) -> engine settings snapshot. */
class SettingsRepositoryEngineSource(private val repo: SettingsRepository) : EngineSettingsSource {
    override suspend fun current(): EngineSettings = Part2Bridge.engineSettings(repo.settings.first())

    override fun observe(): Flow<EngineSettings> =
        repo.settings.map { Part2Bridge.engineSettings(it) }

    override suspend fun recordUpdateCheck(nowMillis: Long) =
        repo.markYtDlpUpdateChecked(nowMillis)
}

/**
 * QueueStore over the Part 2 [DownloadRepository] (one Room row per download for
 * its whole life). The [DownloadDao] is also taken because queued/paused id
 * lookups and a plain status write have no repository method; everything else
 * goes through the repository so its invariants (progress clamping, detail
 * truncation, retry rules) are kept.
 */
class RepositoryQueueStore(
    private val repo: DownloadRepository,
    private val dao: DownloadDao
) : QueueStore {

    private fun DownloadStatus.toJob(): JobStatus = when (this) {
        DownloadStatus.QUEUED -> JobStatus.QUEUED
        // FETCHING_INFO has no JobStatus equivalent; it is a running job.
        DownloadStatus.FETCHING_INFO -> JobStatus.RUNNING
        DownloadStatus.DOWNLOADING -> JobStatus.RUNNING
        DownloadStatus.PROCESSING -> JobStatus.PROCESSING
        DownloadStatus.PAUSED -> JobStatus.PAUSED
        DownloadStatus.COMPLETED -> JobStatus.COMPLETED
        DownloadStatus.FAILED -> JobStatus.FAILED
        DownloadStatus.CANCELED -> JobStatus.CANCELED
    }

    override suspend fun insertQueued(
        requests: List<DownloadRequest>,
        infos: List<com.sahalikhon.yoink.data.model.VideoInfo?>
    ): List<Long> = requests.mapIndexed { i, r -> repo.enqueue(r, infos.getOrNull(i)) }

    override suspend fun updateInfo(id: Long, info: com.sahalikhon.yoink.data.model.VideoInfo) =
        repo.updateInfo(id, info)

    override suspend fun load(id: Long): QueuedJob? =
        repo.get(id)?.let { QueuedJob(it.id, it.toRequest(), it.title, it.status.toJob()) }

    override suspend fun queuedIds(): List<Long> = dao.getQueuedIds()

    override suspend fun pausedIds(): List<Long> = dao.getPausedIds()

    override suspend fun failedIds(): List<Long> = dao.getFailedIds()

    override suspend fun clearSchedule(id: Long) {
        val row = dao.getById(id) ?: return
        val request = row.toRequest()
        if (request.scheduledAtMillis != null) {
            dao.updateRequestJson(
                id,
                request.copy(scheduledAtMillis = null).toJson(),
                System.currentTimeMillis()
            )
        }
    }

    override suspend fun activeJobs(): List<QueuedJob> =
        dao.getActive().map { QueuedJob(it.id, it.toRequest(), it.title, it.status.toJob()) }

    override suspend fun markSkipped(id: Long, note: String?) {
        // Completed with no delivered file; the note rides in outputName so
        // history shows why there is no file to open.
        dao.markCompleted(id, null, note, 0L, System.currentTimeMillis())
    }

    override suspend fun resetInterrupted(): Int = repo.recoverInterrupted()

    override suspend fun setStatus(id: Long, status: JobStatus) {
        when (status) {
            JobStatus.QUEUED -> {
                // Resume/retry of a PAUSED/FAILED/CANCELED row goes through the
                // repository requeue (clears error/completedAt, bumps retryCount).
                // A job re-queued after coroutine cancellation is still
                // DOWNLOADING/PROCESSING, which requeue does not accept, so fall
                // back to a plain status write for that case.
                if (!repo.retry(id) && repo.get(id)?.status != DownloadStatus.QUEUED) {
                    dao.updateStatus(id, DownloadStatus.QUEUED.name, System.currentTimeMillis())
                }
            }
            JobStatus.RUNNING -> repo.markStarted(id)
            JobStatus.PROCESSING -> repo.markProcessing(id)
            JobStatus.PAUSED -> repo.markPaused(id)
            JobStatus.CANCELED -> repo.markCanceled(id)
            // DownloadManager never calls setStatus with these (it uses
            // setFailed/markCompleted); write the status honestly if it ever does.
            JobStatus.COMPLETED ->
                dao.updateStatus(id, DownloadStatus.COMPLETED.name, System.currentTimeMillis())
            JobStatus.FAILED ->
                dao.updateStatus(id, DownloadStatus.FAILED.name, System.currentTimeMillis())
        }
    }

    override suspend fun setProgress(
        id: Long, percent: Float, speedBps: Long, etaSec: Long, downloadedBytes: Long, totalBytes: Long
    ) {
        // Engine percent is 0..100; the persisted progress is a 0f..1f fraction.
        // Keep PROCESSING if the row already reached it, so a late progress
        // write cannot flip it back to DOWNLOADING.
        val current = dao.getById(id)?.status
        repo.updateProgress(
            id = id,
            fraction = (percent / 100f).coerceIn(0f, 1f),
            downloadedBytes = downloadedBytes,
            totalBytes = totalBytes,
            speedBytesPerSec = speedBps,
            etaSeconds = etaSec.takeIf { it >= 0L },
            status = if (current == DownloadStatus.PROCESSING) {
                DownloadStatus.PROCESSING
            } else {
                DownloadStatus.DOWNLOADING
            }
        )
    }

    override suspend fun setFailed(id: Long, kind: ErrorKind, detail: String?, log: String?) {
        val combined = listOfNotNull(
            detail?.takeIf { it.isNotBlank() },
            log?.takeIf { it.isNotBlank() }
        ).joinToString("\n").takeIf { it.isNotBlank() }
        repo.markFailed(id, AppError(kind.toAppErrorType(), combined))
    }

    override suspend fun markCompleted(id: Long, files: CompletedFiles) {
        // Side files and mime type have no Room column; only the main file is persisted.
        repo.markCompleted(
            id = id,
            outputUri = files.main.location,
            outputName = files.main.displayName,
            sizeBytes = files.main.sizeBytes
        )
    }

    override suspend fun deleteRecord(id: Long) {
        repo.remove(id)
    }

    override suspend fun finished(id: Long): CompletedFiles? {
        val e = repo.get(id) ?: return null
        val location = e.outputUri ?: return null
        val name = e.outputName?.takeIf { it.isNotBlank() } ?: nameOf(location)
        return CompletedFiles(
            main = DeliveredFile(
                location = location,
                displayName = name,
                mimeType = mimeFor(name),
                sizeBytes = e.fileSizeBytes ?: 0L,
                isMain = true
            ),
            // Side files were never persisted, and whether delivery used the
            // app-folder fallback is not stored either.
            side = emptyList(),
            usedFallback = false
        )
    }

    override suspend fun updateFinishedLocations(id: Long, files: CompletedFiles) {
        repo.markCompleted(
            id = id,
            outputUri = files.main.location,
            outputName = files.main.displayName,
            sizeBytes = files.main.sizeBytes
        )
    }

    private fun ErrorKind.toAppErrorType(): AppErrorType = when (this) {
        ErrorKind.NETWORK -> AppErrorType.NETWORK
        ErrorKind.RATE_LIMITED -> AppErrorType.RATE_LIMITED
        ErrorKind.LOGIN_REQUIRED -> AppErrorType.LOGIN_REQUIRED
        ErrorKind.PRIVATE_MEDIA -> AppErrorType.PRIVATE_MEDIA
        ErrorKind.AGE_RESTRICTED -> AppErrorType.AGE_RESTRICTED
        ErrorKind.HTTP_FORBIDDEN -> AppErrorType.EXTRACTION_FAILED
        ErrorKind.INVALID_REQUEST -> AppErrorType.UNKNOWN
        ErrorKind.UNAVAILABLE -> AppErrorType.UNAVAILABLE
        ErrorKind.UNSUPPORTED_URL -> AppErrorType.UNSUPPORTED_URL
        ErrorKind.GEO_BLOCKED -> AppErrorType.GEO_BLOCKED
        ErrorKind.FORMAT_UNAVAILABLE -> AppErrorType.FORMAT_UNAVAILABLE
        ErrorKind.POSTPROCESS -> AppErrorType.FFMPEG_FAILED
        ErrorKind.STORAGE_FULL -> AppErrorType.STORAGE_FULL
        // No generic storage / invalid-command type exists in Part 2; the
        // technical detail is preserved on the row either way.
        ErrorKind.STORAGE -> AppErrorType.UNKNOWN
        ErrorKind.INVALID_COMMAND -> AppErrorType.UNKNOWN
        ErrorKind.BLOCKED_OPTION -> AppErrorType.UNKNOWN
        ErrorKind.NO_OUTPUT -> AppErrorType.EXTRACTION_FAILED
        ErrorKind.PARSE -> AppErrorType.EXTRACTION_FAILED
        ErrorKind.NOT_INITIALIZED -> AppErrorType.ENGINE_NOT_READY
        ErrorKind.ENGINE_API -> AppErrorType.ENGINE_NOT_READY
        ErrorKind.BUSY -> AppErrorType.UNKNOWN
        ErrorKind.CANCELED -> AppErrorType.CANCELED
        ErrorKind.UNKNOWN -> AppErrorType.UNKNOWN
    }

    private fun nameOf(location: String): String =
        Uri.decode(location).substringAfterLast('/').substringAfterLast(':')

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
            "jpg", "jpeg" -> "image/jpeg"
            "png" -> "image/png"
            "webp" -> "image/webp"
            else -> MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext)
                ?: "application/octet-stream"
        }
    }
}
