package com.sahalikhon.yoink.ui.queue

import androidx.annotation.StringRes
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.sahalikhon.yoink.data.local.DownloadEntity
import com.sahalikhon.yoink.data.model.AppSettings
import com.sahalikhon.yoink.data.model.DownloadStatus
import com.sahalikhon.yoink.di.AppContainer
import com.sahalikhon.yoink.engine.LiveProgress
import com.sahalikhon.yoink.engine.ManagerEvent
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** One queue row: the persisted entity plus the manager's live overlay, when it is running. */
data class QueueItem(
    val entity: DownloadEntity,
    /** Null unless the download is running right now. [LiveProgress.percent] is 0..100. */
    val live: LiveProgress?,
    /** 1-based place among QUEUED rows, or null when this row is not waiting. */
    val queuePosition: Int?
)

data class QueueUiState(
    val loading: Boolean = true,
    val items: List<QueueItem> = emptyList(),
    val error: Boolean = false
)

/** One-shot feedback shown as a snackbar by [QueueScreen]. */
sealed interface QueueMessage {
    data class Completed(val title: String?) : QueueMessage
    data class Failed(val title: String?, @StringRes val reasonRes: Int) : QueueMessage
}

class QueueViewModel(private val container: AppContainer) : ViewModel() {

    private val _state = MutableStateFlow(QueueUiState())
    val state: StateFlow<QueueUiState> = _state.asStateFlow()

    val settings: StateFlow<AppSettings> = container.settingsRepository.settings
        .catch { emit(AppSettings.DEFAULT) }
        .stateIn(viewModelScope, SharingStarted.Eagerly, AppSettings.DEFAULT)

    private val _messages = Channel<QueueMessage>(Channel.BUFFERED)
    val messages: Flow<QueueMessage> = _messages.receiveAsFlow()

    private var loadJob: Job? = null

    /** Last action per row (name to time), so a rapid double-tap cannot fire twice. */
    private val lastAction = mutableMapOf<Long, Pair<String, Long>>()
    private var lastBulkAction: Pair<String, Long>? = null

    init {
        load()
        viewModelScope.launch {
            container.downloadManager.events.collect { event ->
                when (event) {
                    is ManagerEvent.Completed ->
                        _messages.trySend(QueueMessage.Completed(event.title?.takeIf { it.isNotBlank() }))
                    is ManagerEvent.Failed ->
                        _messages.trySend(
                            QueueMessage.Failed(event.title?.takeIf { it.isNotBlank() }, event.kind.messageRes)
                        )
                    else -> Unit
                }
            }
        }
    }

    /** Re-collects the queue flows; also the error state's retry. */
    fun reload() = load()

    private fun load() {
        loadJob?.cancel()
        _state.update { it.copy(loading = it.items.isEmpty(), error = false) }
        loadJob = viewModelScope.launch {
            try {
                combine(
                    container.downloadRepository.observeActive(),
                    container.downloadManager.state
                ) { entities, manager ->
                    var waiting = 0
                    entities.map { entity ->
                        val position = if (entity.status == DownloadStatus.QUEUED) ++waiting else null
                        QueueItem(entity, manager.live[entity.id], position)
                    }
                }.collect { items ->
                    _state.value = QueueUiState(loading = false, items = items, error = false)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update { it.copy(loading = false, error = true) }
            }
        }
    }

    // Manager calls are fire-and-forget; the Room + live flows above reflect the result.
    // Pause also works for QUEUED rows (verified in DownloadManager.pause), so the UI offers it there.

    fun pause(id: Long) = act(id, "pause") { container.downloadManager.pause(id) }

    fun resume(id: Long) = act(id, "resume") { container.downloadManager.resume(id) }

    fun cancel(id: Long) = act(id, "cancel") { container.downloadManager.cancel(id) }

    fun pauseAll() = bulk("pauseAll") { container.downloadManager.pauseAll() }

    fun resumeAll() = bulk("resumeAll") { container.downloadManager.resumeAll() }

    fun cancelAll() = bulk("cancelAll") { container.downloadManager.cancelAll() }

    private fun act(id: Long, name: String, block: () -> Unit) {
        val now = System.currentTimeMillis()
        val last = lastAction[id]
        if (last != null && last.first == name && now - last.second < ACTION_GUARD_MS) return
        lastAction[id] = name to now
        block()
    }

    private fun bulk(name: String, block: () -> Unit) {
        val now = System.currentTimeMillis()
        val last = lastBulkAction
        if (last != null && last.first == name && now - last.second < ACTION_GUARD_MS) return
        lastBulkAction = name to now
        block()
    }

    private companion object {
        const val ACTION_GUARD_MS = 1_000L
    }
}
