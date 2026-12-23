package com.sahalikhon.yoink.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

/**
 * Status literals in the SQL mirror [com.sahalikhon.yoink.data.model.DownloadStatus] names.
 * ACTIVE  = QUEUED, FETCHING_INFO, DOWNLOADING, PROCESSING, PAUSED
 * RUNNING = FETCHING_INFO, DOWNLOADING, PROCESSING
 * HISTORY = COMPLETED, FAILED, CANCELED
 */
@Dao
interface DownloadDao {

    // ---- CRUD ----

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insert(entity: DownloadEntity): Long

    @Update
    suspend fun update(entity: DownloadEntity): Int

    @Query("SELECT * FROM downloads WHERE id = :id")
    suspend fun getById(id: Long): DownloadEntity?

    @Query("SELECT * FROM downloads WHERE id = :id")
    fun observeById(id: Long): Flow<DownloadEntity?>

    @Query("DELETE FROM downloads WHERE id = :id")
    suspend fun deleteById(id: Long): Int

    @Query("DELETE FROM downloads WHERE id IN (:ids)")
    suspend fun deleteByIds(ids: List<Long>): Int

    // ---- Queue ----

    @Query(
        "SELECT * FROM downloads WHERE status IN ('QUEUED','FETCHING_INFO','DOWNLOADING','PROCESSING','PAUSED') " +
            "ORDER BY createdAt ASC, id ASC"
    )
    fun observeActive(): Flow<List<DownloadEntity>>

    @Query("SELECT COUNT(*) FROM downloads WHERE status IN ('QUEUED','FETCHING_INFO','DOWNLOADING','PROCESSING','PAUSED')")
    fun observeActiveCount(): Flow<Int>

    @Query("SELECT * FROM downloads WHERE status = 'QUEUED' ORDER BY createdAt ASC, id ASC LIMIT 1")
    suspend fun getNextQueued(): DownloadEntity?

    @Query("SELECT * FROM downloads WHERE status = 'QUEUED' ORDER BY createdAt ASC, id ASC LIMIT :limit")
    suspend fun getQueued(limit: Int): List<DownloadEntity>

    @Query("SELECT COUNT(*) FROM downloads WHERE status IN ('FETCHING_INFO','DOWNLOADING','PROCESSING')")
    suspend fun countRunning(): Int

    @Query("SELECT COUNT(*) FROM downloads WHERE status = 'QUEUED'")
    suspend fun countQueued(): Int

    /** All queued ids, oldest first (scheduler pump / pause-all / cancel-all). */
    @Query("SELECT id FROM downloads WHERE status = 'QUEUED' ORDER BY createdAt ASC, id ASC")
    suspend fun getQueuedIds(): List<Long>

    /** All active rows (duplicate detection in DownloadManager.enqueue). */
    @Query(
        "SELECT * FROM downloads WHERE status IN ('QUEUED','FETCHING_INFO','DOWNLOADING','PROCESSING','PAUSED') " +
            "ORDER BY createdAt ASC, id ASC"
    )
    suspend fun getActive(): List<DownloadEntity>

    /** All failed ids, oldest first (retry-all). Canceled rows are left alone: the user stopped those. */
    @Query("SELECT id FROM downloads WHERE status = 'FAILED' ORDER BY createdAt ASC, id ASC")
    suspend fun getFailedIds(): List<Long>

    /** Rewrites the serialised request (used to clear a scheduled start). */
    @Query("UPDATE downloads SET requestJson = :requestJson, updatedAt = :now WHERE id = :id")
    suspend fun updateRequestJson(id: Long, requestJson: String, now: Long): Int

    /** All paused ids, oldest first (resume-all / cancel-all). */
    @Query("SELECT id FROM downloads WHERE status = 'PAUSED' ORDER BY createdAt ASC, id ASC")
    suspend fun getPausedIds(): List<Long>

    @Query(
        "SELECT * FROM downloads WHERE url = :url AND " +
            "status IN ('QUEUED','FETCHING_INFO','DOWNLOADING','PROCESSING','PAUSED') ORDER BY id DESC LIMIT 1"
    )
    suspend fun findActiveByUrl(url: String): DownloadEntity?

    // ---- History ----

    @Query(
        "SELECT * FROM downloads WHERE status IN ('COMPLETED','FAILED','CANCELED') " +
            "ORDER BY COALESCE(completedAt, updatedAt) DESC, id DESC"
    )
    fun observeHistory(): Flow<List<DownloadEntity>>

    /**
     * [query] is an already-escaped LIKE fragment (escape char '\') or null.
     * [mode] / [status] are enum names or null for "any".
     */
    @Query(
        "SELECT * FROM downloads WHERE status IN ('COMPLETED','FAILED','CANCELED') " +
            "AND (:mode IS NULL OR mode = :mode) " +
            "AND (:status IS NULL OR status = :status) " +
            "AND (:query IS NULL OR title LIKE '%' || :query || '%' ESCAPE '\\' " +
            "OR uploader LIKE '%' || :query || '%' ESCAPE '\\' " +
            "OR url LIKE '%' || :query || '%' ESCAPE '\\') " +
            "ORDER BY COALESCE(completedAt, updatedAt) DESC, id DESC"
    )
    fun observeHistoryFiltered(query: String?, mode: String?, status: String?): Flow<List<DownloadEntity>>

    @Query("SELECT COUNT(*) FROM downloads WHERE status IN ('COMPLETED','FAILED','CANCELED')")
    fun observeHistoryCount(): Flow<Int>

    /** Completed rows for the duplicate-download warning (beta.11). */
    @Query("SELECT * FROM downloads WHERE status = 'COMPLETED' ORDER BY id DESC LIMIT 500")
    suspend fun getCompleted(): List<DownloadEntity>

    @Query("DELETE FROM downloads WHERE status IN ('COMPLETED','FAILED','CANCELED')")
    suspend fun clearHistory(): Int

    @Query("DELETE FROM downloads WHERE status = :status")
    suspend fun deleteByStatus(status: String): Int

    // ---- State transitions (all stamp updatedAt) ----

    @Query("UPDATE downloads SET status = :status, updatedAt = :now WHERE id = :id")
    suspend fun updateStatus(id: Long, status: String, now: Long): Int

    @Query(
        "UPDATE downloads SET status = 'DOWNLOADING', startedAt = COALESCE(startedAt, :now), " +
            "errorCode = NULL, errorMessage = NULL, updatedAt = :now WHERE id = :id"
    )
    suspend fun markStarted(id: Long, now: Long): Int

    @Query(
        "UPDATE downloads SET status = :status, progress = :progress, downloadedBytes = :downloaded, " +
            "totalBytes = :total, speedBytesPerSec = :speed, etaSeconds = :eta, updatedAt = :now WHERE id = :id"
    )
    suspend fun updateProgress(
        id: Long,
        status: String,
        progress: Float,
        downloaded: Long,
        total: Long,
        speed: Long,
        eta: Long?,
        now: Long
    ): Int

    @Query(
        "UPDATE downloads SET title = COALESCE(:title, title), uploader = COALESCE(:uploader, uploader), " +
            "thumbnailUrl = COALESCE(:thumbnailUrl, thumbnailUrl), durationSeconds = COALESCE(:duration, durationSeconds), " +
            "extractor = COALESCE(:extractor, extractor), updatedAt = :now WHERE id = :id"
    )
    suspend fun updateInfo(
        id: Long,
        title: String?,
        uploader: String?,
        thumbnailUrl: String?,
        duration: Long?,
        extractor: String?,
        now: Long
    ): Int

    @Query("UPDATE downloads SET processId = :processId, updatedAt = :now WHERE id = :id")
    suspend fun setProcessId(id: Long, processId: String?, now: Long): Int

    @Query(
        "UPDATE downloads SET status = 'COMPLETED', progress = 1.0, speedBytesPerSec = 0, etaSeconds = NULL, " +
            "outputUri = :outputUri, outputName = :outputName, fileSizeBytes = :size, processId = NULL, " +
            "errorCode = NULL, errorMessage = NULL, completedAt = :now, updatedAt = :now WHERE id = :id"
    )
    suspend fun markCompleted(id: Long, outputUri: String?, outputName: String?, size: Long?, now: Long): Int

    @Query(
        "UPDATE downloads SET status = 'FAILED', speedBytesPerSec = 0, etaSeconds = NULL, processId = NULL, " +
            "errorCode = :code, errorMessage = :message, completedAt = :now, updatedAt = :now WHERE id = :id"
    )
    suspend fun markFailed(id: Long, code: String, message: String?, now: Long): Int

    @Query(
        "UPDATE downloads SET status = 'CANCELED', speedBytesPerSec = 0, etaSeconds = NULL, processId = NULL, " +
            "completedAt = :now, updatedAt = :now WHERE id = :id"
    )
    suspend fun markCanceled(id: Long, now: Long): Int

    /** Puts FAILED / CANCELED / PAUSED rows back in the queue. Keeps progress so --continue can resume. */
    @Query(
        "UPDATE downloads SET status = 'QUEUED', speedBytesPerSec = 0, etaSeconds = NULL, processId = NULL, " +
            "errorCode = NULL, errorMessage = NULL, completedAt = NULL, retryCount = retryCount + 1, " +
            "updatedAt = :now WHERE id = :id AND status IN ('FAILED','CANCELED','PAUSED')"
    )
    suspend fun requeue(id: Long, now: Long): Int

    /** After a crash or process death: anything that claimed to be running goes back to QUEUED. */
    @Query(
        "UPDATE downloads SET status = 'QUEUED', speedBytesPerSec = 0, etaSeconds = NULL, processId = NULL, " +
            "updatedAt = :now WHERE status IN ('FETCHING_INFO','DOWNLOADING','PROCESSING')"
    )
    suspend fun resetInterrupted(now: Long): Int
}
