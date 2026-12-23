package com.sahalikhon.yoink.ui.home

import androidx.annotation.StringRes
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.sahalikhon.yoink.R
import com.sahalikhon.yoink.data.local.DownloadEntity
import com.sahalikhon.yoink.data.model.AppSettings
import com.sahalikhon.yoink.data.model.DownloadMode
import com.sahalikhon.yoink.data.model.DownloadRequest
import com.sahalikhon.yoink.di.AppContainer
import com.sahalikhon.yoink.engine.EngineException
import com.sahalikhon.yoink.util.UrlExtractor
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** One-shot feedback shown as a snackbar by [HomeScreen]. */
sealed interface HomeMessage {
    /** [count] > 1 means a playlist was expanded. [notificationsDenied] adds a short non-blocking note. */
    data class Added(val count: Int, val expanded: Boolean, val notificationsDenied: Boolean) : HomeMessage
    data class Error(@StringRes val messageRes: Int) : HomeMessage
    object ClipboardEmpty : HomeMessage
}

data class HomeUiState(
    val input: String = "",
    val showError: Boolean = false,
    /** A link found in the clipboard that differs from the field. Offered, never auto-filled. */
    val clipboardOffer: String? = null,
    /** Non-null = the download sheet is open for this link. */
    val sheetUrl: String? = null,
    /** Quick download is running (guards double taps). */
    val adding: Boolean = false
)

class HomeViewModel(private val container: AppContainer) : ViewModel() {

    private val _state = MutableStateFlow(HomeUiState())
    val state: StateFlow<HomeUiState> = _state.asStateFlow()

    val settings: StateFlow<AppSettings> = container.settingsRepository.settings
        .stateIn(viewModelScope, SharingStarted.Eagerly, AppSettings.DEFAULT)

    val activeCount: StateFlow<Int> = container.downloadRepository.observeActiveCount()
        .stateIn(viewModelScope, SharingStarted.Eagerly, 0)

    /**
     * The few most recent active rows for the minimal Home list.
     * Null until Room's first emission, so Home shows loading instead of
     * flashing the empty state on every cold start.
     */
    val activeItems: StateFlow<List<DownloadEntity>?> = container.downloadRepository.observeActive()
        .map { it.take(MAX_ACTIVE_SHOWN) as List<DownloadEntity>? }
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    private val _messages = Channel<HomeMessage>(Channel.BUFFERED)
    val messages: Flow<HomeMessage> = _messages.receiveAsFlow()

    private var dismissedClip: String? = null

    fun onInputChange(value: String) = _state.update { it.copy(input = value, showError = false) }

    fun clear() = _state.update { it.copy(input = "", showError = false) }

    /** Paste button: always available, independent of the clipboard-detection setting. */
    fun paste(text: String?) {
        if (text.isNullOrBlank()) {
            _messages.trySend(HomeMessage.ClipboardEmpty)
            return
        }
        val url = UrlExtractor.extractFirst(text) ?: text.trim()
        _state.update { it.copy(input = url, showError = UrlExtractor.normalize(url) == null, clipboardOffer = null) }
    }

    /** Called on resume / window focus with the current clipboard text. Idempotent. */
    fun onClipboardText(text: String?) {
        if (!settings.value.interfaceSettings.clipboardDetection) {
            _state.update { it.copy(clipboardOffer = null) }
            return
        }
        val url = UrlExtractor.extractFirst(text)
        _state.update { s ->
            val offer = url?.takeIf { it != linkIn(s.input) && it != dismissedClip }
            if (offer == s.clipboardOffer) s else s.copy(clipboardOffer = offer)
        }
    }

    fun useClipboardOffer() = _state.update { s ->
        val offer = s.clipboardOffer ?: return@update s
        s.copy(input = offer, showError = false, clipboardOffer = null)
    }

    fun dismissClipboardOffer() = _state.update { s ->
        dismissedClip = s.clipboardOffer
        s.copy(clipboardOffer = null)
    }

    /** Returns the normalised link, or null after switching on the inline error. */
    fun validate(): String? {
        val url = linkIn(_state.value.input)
        if (url == null) _state.update { it.copy(showError = true) }
        return url
    }

    fun openSheet(url: String) = _state.update { it.copy(sheetUrl = url, clipboardOffer = null) }

    fun closeSheet() = _state.update { it.copy(sheetUrl = null) }

    /** From MainActivity's ACTION_SEND: prefill the field and open the sheet. */
    fun onSharedLink(url: String) =
        _state.update { it.copy(input = url, showError = false, sheetUrl = url, clipboardOffer = null) }

    fun onSheetAdded(count: Int, expanded: Boolean, notificationsDenied: Boolean) {
        _state.update { it.copy(sheetUrl = null, input = "", showError = false) }
        _messages.trySend(HomeMessage.Added(count, expanded, notificationsDenied))
    }

    /** Quick download: enqueue straight away with the saved defaults. */
    fun quickDownload(url: String, notificationsGranted: Boolean) {
        if (_state.value.adding) return
        _state.update { it.copy(adding = true) }
        viewModelScope.launch {
            try {
                val s = container.settingsRepository.current()
                // A COMMAND default runs the selected template; with none
                // selected, say so instead of silently downloading VIDEO.
                if (s.format.defaultMode == DownloadMode.COMMAND &&
                    s.command.selectedTemplate == null
                ) {
                    _messages.trySend(HomeMessage.Error(R.string.fixb_no_command_template))
                    return@launch
                }
                val result = container.downloadManager.enqueue(
                    DownloadRequest.fromSettings(url, s, s.format.defaultMode)
                )
                _state.update { it.copy(input = "", showError = false) }
                _messages.trySend(
                    HomeMessage.Added(
                        count = result.ids.size,
                        expanded = result.expandedFromPlaylist,
                        notificationsDenied = !notificationsGranted && s.general.notificationsEnabled
                    )
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: EngineException) {
                _messages.trySend(HomeMessage.Error(e.kind.messageRes))
            } catch (e: Exception) {
                _messages.trySend(HomeMessage.Error(R.string.error_generic))
            } finally {
                _state.update { it.copy(adding = false) }
            }
        }
    }

    private fun linkIn(text: String): String? =
        UrlExtractor.normalize(text) ?: UrlExtractor.extractFirst(text)

    private companion object {
        const val MAX_ACTIVE_SHOWN = 3
    }
}
