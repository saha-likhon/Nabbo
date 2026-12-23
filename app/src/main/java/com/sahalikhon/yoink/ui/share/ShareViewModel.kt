package com.sahalikhon.yoink.ui.share

import android.content.Context
import android.content.Intent
import androidx.core.content.ContextCompat
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.sahalikhon.yoink.data.model.DownloadMode
import com.sahalikhon.yoink.data.model.DownloadRequest
import com.sahalikhon.yoink.di.AppContainer
import com.sahalikhon.yoink.service.DownloadService
import com.sahalikhon.yoink.util.UrlExtractor
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class SharePhase { LOADING, INPUT, ADDING, ADDED }

enum class ShareError { NO_LINK, INVALID_URL, FAILED, NO_TEMPLATE }

data class ShareUiState(
    val phase: SharePhase = SharePhase.LOADING,
    val url: String = "",
    val error: ShareError? = null,
    /** The link is already queued; a second tap on Audio/Video adds it anyway. */
    val duplicateWarning: Boolean = false
)

/**
 * Belt-and-braces queue starter. DownloadManager.enqueue already ensures the
 * service; this keeps the share path working even if that ever changes.
 */
fun interface QueueStarter {
    fun start()
}

class ServiceQueueStarter(private val context: Context) : QueueStarter {
    override fun start() {
        runCatching {
            ContextCompat.startForegroundService(
                context, Intent(context, DownloadService::class.java)
            )
        }
    }
}

class ShareViewModel(
    private val container: AppContainer,
    private val queueStarter: QueueStarter
) : ViewModel() {

    private val _state = MutableStateFlow(ShareUiState())
    val state: StateFlow<ShareUiState> = _state.asStateFlow()

    /**
     * Reads a SEND intent. The link is queued immediately (no mode choice)
     * when "Quick download" is on OR "Configure before download" is off.
     * A COMMAND default runs the selected template; with no template the
     * sheet stays open with an explanation instead of silently becoming VIDEO.
     */
    fun handleIntent(intent: Intent?) {
        if (_state.value.phase == SharePhase.ADDING) return
        val text: String? = when (intent?.action) {
            Intent.ACTION_SEND -> listOfNotNull(
                intent?.getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString(),
                intent?.getCharSequenceExtra(Intent.EXTRA_SUBJECT)?.toString()
            ).joinToString(" ")
            Intent.ACTION_VIEW -> intent?.dataString
            else -> null
        }
        val url = UrlExtractor.extractFirst(text)
        _state.value = ShareUiState(phase = SharePhase.LOADING)
        viewModelScope.launch {
            val settings = container.settingsRepository.current()
            val skipChoice = settings.interfaceSettings.quickDownload ||
                !settings.general.configureBeforeDownload
            when {
                url == null -> _state.value = ShareUiState(
                    phase = SharePhase.INPUT,
                    error = if (intent?.action == Intent.ACTION_SEND || intent?.action == Intent.ACTION_VIEW) ShareError.NO_LINK else null
                )
                skipChoice && settings.format.defaultMode == DownloadMode.COMMAND &&
                    settings.command.selectedTemplate == null -> _state.value = ShareUiState(
                    phase = SharePhase.INPUT, url = url, error = ShareError.NO_TEMPLATE
                )
                skipChoice -> enqueue(url, settings.format.defaultMode, force = true)
                else -> _state.value = ShareUiState(phase = SharePhase.INPUT, url = url)
            }
        }
    }

    fun onUrlChange(text: String) {
        _state.update { it.copy(url = text, error = null, duplicateWarning = false) }
    }

    /** Takes a link out of pasted text; keeps the raw text when it has none so the user can fix it. */
    fun onPaste(text: CharSequence?) {
        val raw = text?.toString()?.trim().orEmpty()
        if (raw.isEmpty()) return
        val url = UrlExtractor.extractFirst(raw)
        _state.update {
            it.copy(url = url ?: raw, error = if (url == null) ShareError.NO_LINK else null, duplicateWarning = false)
        }
    }

    fun submit(mode: DownloadMode) {
        val s = _state.value
        if (s.phase != SharePhase.INPUT) return
        val url = UrlExtractor.normalize(s.url) ?: UrlExtractor.extractFirst(s.url)
        if (url == null) {
            _state.update { it.copy(error = ShareError.INVALID_URL) }
            return
        }
        // Synchronous guard: leave INPUT before launching, so a double tap
        // in the same frame cannot enqueue twice.
        _state.update { it.copy(phase = SharePhase.ADDING, url = url, error = null) }
        viewModelScope.launch { enqueue(url, mode, force = s.duplicateWarning) }
    }

    private var enqueueInFlight = false

    private suspend fun enqueue(url: String, mode: DownloadMode, force: Boolean) {
        if (enqueueInFlight) return
        enqueueInFlight = true
        _state.update { it.copy(phase = SharePhase.ADDING, url = url, error = null) }
        try {
            if (!force && container.downloadRepository.findActiveDuplicate(url) != null) {
                _state.update { it.copy(phase = SharePhase.INPUT, duplicateWarning = true) }
                return
            }
            val settings = container.settingsRepository.current()
            if (mode == DownloadMode.COMMAND && settings.command.selectedTemplate == null) {
                _state.update { it.copy(phase = SharePhase.INPUT, error = ShareError.NO_TEMPLATE) }
                return
            }
            // Through DownloadManager (not the repository) so playlist
            // expansion, the queue pump and the foreground service all run.
            container.downloadManager.enqueue(DownloadRequest.fromSettings(url, settings, mode))
            queueStarter.start()
            _state.update { it.copy(phase = SharePhase.ADDED, duplicateWarning = false) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            _state.update { it.copy(phase = SharePhase.INPUT, error = ShareError.FAILED) }
        } finally {
            enqueueInFlight = false
        }
    }

    companion object {
        fun factory(container: AppContainer, starter: QueueStarter? = null): ViewModelProvider.Factory =
            object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T =
                    ShareViewModel(container, starter ?: ServiceQueueStarter(container.appContext)) as T
            }
    }
}
