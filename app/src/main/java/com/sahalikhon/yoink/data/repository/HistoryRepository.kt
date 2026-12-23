package com.sahalikhon.yoink.data.repository

import com.sahalikhon.yoink.data.local.DownloadDao
import com.sahalikhon.yoink.data.local.DownloadEntity
import com.sahalikhon.yoink.data.model.DownloadMode
import com.sahalikhon.yoink.data.model.DownloadStatus
import kotlinx.coroutines.flow.Flow

/** Search + filters for the history screen. A null field means "any". */
data class HistoryFilter(
    val query: String = "",
    val mode: DownloadMode? = null,
    /** One of COMPLETED, FAILED, CANCELED. */
    val status: DownloadStatus? = null
)

/**
 * Read/delete access to finished downloads. Deleting rows never touches files on disk;
 * the history UI (Part 5) decides whether to also delete the file via SAF.
 */
class HistoryRepository(private val dao: DownloadDao) {

    fun observe(filter: HistoryFilter = HistoryFilter()): Flow<List<DownloadEntity>> {
        val q = filter.query.trim()
        if (q.isEmpty() && filter.mode == null && filter.status == null) return dao.observeHistory()
        return dao.observeHistoryFiltered(
            query = q.takeIf { it.isNotEmpty() }?.let(::escapeLike),
            mode = filter.mode?.name,
            status = filter.status?.name
        )
    }

    fun observeCount(): Flow<Int> = dao.observeHistoryCount()

    suspend fun get(id: Long): DownloadEntity? = dao.getById(id)

    suspend fun delete(id: Long) {
        dao.deleteById(id)
    }

    suspend fun deleteMany(ids: Collection<Long>) {
        if (ids.isEmpty()) return
        // SQLite caps bound variables, so chunk large selections.
        ids.chunked(500).forEach { dao.deleteByIds(it) }
    }

    suspend fun clearAll(): Int = dao.clearHistory()

    suspend fun clearFailed(): Int = dao.deleteByStatus(DownloadStatus.FAILED.name)

    suspend fun clearCanceled(): Int = dao.deleteByStatus(DownloadStatus.CANCELED.name)

    private fun escapeLike(raw: String): String =
        raw.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_")
}
