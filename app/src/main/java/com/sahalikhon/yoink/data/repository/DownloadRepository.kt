package com.sahalikhon.yoink.data.repository

import com.sahalikhon.yoink.data.local.DownloadDao
import com.sahalikhon.yoink.data.local.DownloadEntity
import com.sahalikhon.yoink.data.model.DownloadRequest
import com.sahalikhon.yoink.data.model.DownloadStatus
import com.sahalikhon.yoink.data.model.VideoInfo
import com.sahalikhon.yoink.util.AppError
import kotlinx.coroutines.flow.Flow

/**
 * Persistence for the download queue. It only stores state; the engine, scheduler and
 * foreground service (Part 3) drive the transitions through the methods below.
 */
class DownloadRepository(
    private val dao: DownloadDao,
    private val clock: () -> Long = { System.currentTimeMillis() }
) {
    // ---- Observe ----

    fun observeActive(): Flow<List<DownloadEntity>> = dao.observeActive()

    fun observeActiveCount(): Flow<Int> = dao.observeActiveCount()

    fun observe(id: Long): Flow<DownloadEntity?> = dao.observeById(id)

    suspend fun get(id: Long): DownloadEntity? = dao.getById(id)

    suspend fun requestOf(id: Long): DownloadRequest? = dao.getById(id)?.toRequest()

    // ---- Enqueue ----

    /** Returns the new row id. Pass [info] when metadata is already known so the card has a title immediately. */
    suspend fun enqueue(request: DownloadRequest, info: VideoInfo? = null): Long {
        val now = clock()
        return dao.insert(
            DownloadEntity(
                url = request.url,
                title = info?.title,
                uploader = info?.uploader,
                thumbnailUrl = info?.thumbnailUrl,
                durationSeconds = info?.durationSeconds,
                extractor = info?.extractor,
                mode = request.mode,
                requestJson = request.toJson(),
                createdAt = now,
                updatedAt = now
            )
        )
    }

    /** An already queued/running row for the same URL, if any (UI can warn before adding a duplicate). */
    suspend fun findActiveDuplicate(url: String): DownloadEntity? = dao.findActiveByUrl(url)

    // ---- Scheduler helpers ----

    suspend fun nextQueued(): DownloadEntity? = dao.getNextQueued()

    suspend fun queued(limit: Int): List<DownloadEntity> = dao.getQueued(limit.coerceAtLeast(0))

    suspend fun runningCount(): Int = dao.countRunning()

    suspend fun queuedCount(): Int = dao.countQueued()

    /** Call once at app start. Returns how many rows were put back in the queue. */
    suspend fun recoverInterrupted(): Int = dao.resetInterrupted(clock())

    // ---- Engine-driven transitions ----

    suspend fun markFetchingInfo(id: Long) {
        dao.updateStatus(id, DownloadStatus.FETCHING_INFO.name, clock())
    }

    suspend fun markStarted(id: Long) {
        dao.markStarted(id, clock())
    }

    suspend fun markProcessing(id: Long) {
        dao.updateStatus(id, DownloadStatus.PROCESSING.name, clock())
    }

    suspend fun markPaused(id: Long) {
        dao.updateStatus(id, DownloadStatus.PAUSED.name, clock())
    }

    suspend fun updateInfo(id: Long, info: VideoInfo) {
        dao.updateInfo(
            id = id,
            title = info.title,
            uploader = info.uploader,
            thumbnailUrl = info.thumbnailUrl,
            duration = info.durationSeconds,
            extractor = info.extractor,
            now = clock()
        )
    }

    /** [fraction] is 0f..1f (convert yt-dlp's 0..100 before calling). */
    suspend fun updateProgress(
        id: Long,
        fraction: Float,
        downloadedBytes: Long = 0L,
        totalBytes: Long = 0L,
        speedBytesPerSec: Long = 0L,
        etaSeconds: Long? = null,
        status: DownloadStatus = DownloadStatus.DOWNLOADING
    ) {
        dao.updateProgress(
            id = id,
            status = status.name,
            progress = if (fraction.isNaN()) 0f else fraction.coerceIn(0f, 1f),
            downloaded = downloadedBytes.coerceAtLeast(0L),
            total = totalBytes.coerceAtLeast(0L),
            speed = speedBytesPerSec.coerceAtLeast(0L),
            eta = etaSeconds?.takeIf { it >= 0L },
            now = clock()
        )
    }

    suspend fun setProcessId(id: Long, processId: String?) {
        dao.setProcessId(id, processId, clock())
    }

    suspend fun markCompleted(id: Long, outputUri: String?, outputName: String?, sizeBytes: Long?) {
        dao.markCompleted(id, outputUri, outputName, sizeBytes, clock())
    }

    suspend fun markFailed(id: Long, error: AppError) {
        dao.markFailed(id, error.type.code, (error.detail ?: error.message)?.take(MAX_DETAIL), clock())
    }

    suspend fun markCanceled(id: Long) {
        dao.markCanceled(id, clock())
    }

    // ---- User actions ----

    /** Re-queues a FAILED / CANCELED / PAUSED item. Returns false if the row is in another state. */
    suspend fun retry(id: Long): Boolean = dao.requeue(id, clock()) > 0

    /** Removes the row entirely (queue "remove" or history "delete"). */
    suspend fun remove(id: Long) {
        dao.deleteById(id)
    }

    private companion object {
        const val MAX_DETAIL = 4000
    }
}
