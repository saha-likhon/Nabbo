package com.sahalikhon.yoink.data.local

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import com.sahalikhon.yoink.data.model.DownloadMode
import com.sahalikhon.yoink.data.model.DownloadRequest
import com.sahalikhon.yoink.data.model.DownloadStatus

/**
 * One row for the whole life of a download: queued, running, then history.
 * Active rows (status.isActive) form the queue; terminal rows form the history.
 */
@Entity(
    tableName = "downloads",
    indices = [Index("status"), Index("createdAt")]
)
data class DownloadEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val url: String,
    val title: String? = null,
    val uploader: String? = null,
    val thumbnailUrl: String? = null,
    val durationSeconds: Long? = null,
    val extractor: String? = null,
    val mode: DownloadMode,
    val status: DownloadStatus = DownloadStatus.QUEUED,
    /** Fraction 0f..1f. */
    val progress: Float = 0f,
    val downloadedBytes: Long = 0L,
    /** 0 = unknown. */
    val totalBytes: Long = 0L,
    val speedBytesPerSec: Long = 0L,
    val etaSeconds: Long? = null,
    /** Serialised [DownloadRequest]. */
    val requestJson: String,
    /** content:// URI (or file path) of the finished file. */
    val outputUri: String? = null,
    val outputName: String? = null,
    val fileSizeBytes: Long? = null,
    /** yt-dlp process id, used by the engine to cancel a running download. */
    val processId: String? = null,
    /** [com.sahalikhon.yoink.util.AppErrorType.code]. */
    val errorCode: String? = null,
    /** Technical detail for the details dialog; never shown as the primary message. */
    val errorMessage: String? = null,
    val retryCount: Int = 0,
    val createdAt: Long,
    val startedAt: Long? = null,
    val completedAt: Long? = null,
    val updatedAt: Long
) {
    val displayTitle: String get() = title?.takeIf { it.isNotBlank() } ?: url

    fun toRequest(): DownloadRequest =
        DownloadRequest.fromJson(requestJson) ?: DownloadRequest(url = url, mode = mode)
}
