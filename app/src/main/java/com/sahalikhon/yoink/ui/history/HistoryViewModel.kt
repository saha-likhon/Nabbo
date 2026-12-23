package com.sahalikhon.yoink.ui.history

import android.content.ContentResolver
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.sahalikhon.yoink.data.local.DownloadEntity
import com.sahalikhon.yoink.data.model.AppSettings
import com.sahalikhon.yoink.data.model.DownloadMode
import com.sahalikhon.yoink.data.model.DownloadStatus
import com.sahalikhon.yoink.data.repository.HistoryFilter
import com.sahalikhon.yoink.di.AppContainer
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

enum class HistoryClearKind { ALL, FAILED, CANCELED }

data class HistoryUiState(
    val loading: Boolean = true,
    val items: List<DownloadEntity> = emptyList(),
    /** Total history rows ignoring search/filters; tells "no history" apart from "no matches". */
    val totalCount: Int = 0,
    val query: String = "",
    val mode: DownloadMode? = null,
    val status: DownloadStatus? = null,
    val error: Boolean = false
) {
    val hasSearchOrFilter: Boolean get() = query.isNotBlank() || mode != null || status != null
}

/** One-shot feedback shown as a snackbar by [HistoryScreen]. */
sealed interface HistoryMessage {
    object Deleted : HistoryMessage
    object DeletedButFileKept : HistoryMessage
    data class Cleared(val count: Int) : HistoryMessage
    object RetryQueued : HistoryMessage
    data class RetryAllQueued(val count: Int) : HistoryMessage
    object Failed : HistoryMessage
}

class HistoryViewModel(private val container: AppContainer) : ViewModel() {

    private val _state = MutableStateFlow(HistoryUiState())
    val state: StateFlow<HistoryUiState> = _state.asStateFlow()

    val settings: StateFlow<AppSettings> = container.settingsRepository.settings
        .catch { emit(AppSettings.DEFAULT) }
        .stateIn(viewModelScope, SharingStarted.Eagerly, AppSettings.DEFAULT)

    private val _messages = Channel<HistoryMessage>(Channel.BUFFERED)
    val messages: Flow<HistoryMessage> = _messages.receiveAsFlow()

    private var loadJob: Job? = null
    private var searchJob: Job? = null

    /** Guards delete/clear/retry against rapid double-taps while one is in flight. */
    private var busy = false

    init {
        load()
        viewModelScope.launch {
            container.historyRepository.observeCount()
                .catch { emit(0) }
                .collect { count -> _state.update { it.copy(totalCount = count) } }
        }
    }

    fun onQueryChange(value: String) {
        _state.update { it.copy(query = value) }
        // Debounce typing, then re-query Room (never filter a stale local list).
        searchJob?.cancel()
        searchJob = viewModelScope.launch {
            delay(SEARCH_DEBOUNCE_MS)
            load()
        }
    }

    fun clearQuery() {
        if (_state.value.query.isEmpty()) return
        searchJob?.cancel()
        _state.update { it.copy(query = "") }
        load()
    }

    fun onModeChange(mode: DownloadMode?) {
        if (_state.value.mode == mode) return
        _state.update { it.copy(mode = mode) }
        load()
    }

    fun onStatusChange(status: DownloadStatus?) {
        if (_state.value.status == status) return
        _state.update { it.copy(status = status) }
        load()
    }

    /** Re-collects with the current search/filters; also the error state's retry. */
    fun reload() = load()

    private fun load() {
        loadJob?.cancel()
        val s = _state.value
        _state.update { it.copy(loading = it.items.isEmpty(), error = false) }
        loadJob = viewModelScope.launch {
            try {
                container.historyRepository.observe(
                    HistoryFilter(query = s.query, mode = s.mode, status = s.status)
                ).collect { items ->
                    _state.update { it.copy(loading = false, items = items, error = false) }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update { it.copy(loading = false, error = true) }
            }
        }
    }

    /** Re-queues a failed/canceled row through the manager; it leaves history via the Room flow. */
    fun retry(id: Long) {
        if (busy) return
        busy = true
        container.downloadManager.retry(id)
        _messages.trySend(HistoryMessage.RetryQueued)
        viewModelScope.launch {
            delay(ACTION_GUARD_MS)
            busy = false
        }
    }

    /** Retry-all (22 Dec 2026): every FAILED row back to the queue, real count reported. */
    fun retryAllFailed() {
        if (busy) return
        busy = true
        viewModelScope.launch {
            try {
                val count = container.downloadManager.retryAllFailed()
                _messages.trySend(HistoryMessage.RetryAllQueued(count))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _messages.trySend(HistoryMessage.Failed)
            } finally {
                busy = false
            }
        }
    }

    /**
     * Removes the history row. The file is deleted only when [alsoDeleteFile] is true —
     * an explicit extra step, best-effort, reported honestly if it fails.
     */
    fun delete(item: DownloadEntity, alsoDeleteFile: Boolean) {
        if (busy) return
        busy = true
        viewModelScope.launch {
            try {
                var fileDeleted = true
                if (alsoDeleteFile && !item.outputUri.isNullOrBlank()) {
                    fileDeleted = withContext(Dispatchers.IO) { deleteFile(item.outputUri) }
                }
                container.historyRepository.delete(item.id)
                _messages.trySend(
                    if (alsoDeleteFile && !fileDeleted) HistoryMessage.DeletedButFileKept
                    else HistoryMessage.Deleted
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _messages.trySend(HistoryMessage.Failed)
            } finally {
                busy = false
            }
        }
    }

    /** Clears history rows only; downloaded files are never touched. */
    fun clear(kind: HistoryClearKind) {
        if (busy) return
        busy = true
        viewModelScope.launch {
            try {
                val count = when (kind) {
                    HistoryClearKind.ALL -> container.historyRepository.clearAll()
                    HistoryClearKind.FAILED -> container.historyRepository.clearFailed()
                    HistoryClearKind.CANCELED -> container.historyRepository.clearCanceled()
                }
                _messages.trySend(HistoryMessage.Cleared(count))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _messages.trySend(HistoryMessage.Failed)
            } finally {
                busy = false
            }
        }
    }

    private fun deleteFile(outputUri: String): Boolean = try {
        if (outputUri.startsWith("content://")) {
            val resolver: ContentResolver = container.appContext.contentResolver
            resolver.delete(Uri.parse(outputUri), null, null) > 0
        } else {
            val file = File(outputUri.removePrefix("file://"))
            !file.exists() || file.delete()
        }
    } catch (e: Exception) {
        false
    }

    private companion object {
        const val SEARCH_DEBOUNCE_MS = 300L
        const val ACTION_GUARD_MS = 1_000L
    }
}
