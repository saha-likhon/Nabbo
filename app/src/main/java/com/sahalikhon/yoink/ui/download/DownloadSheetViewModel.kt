package com.sahalikhon.yoink.ui.download

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.annotation.StringRes
import androidx.core.content.ContextCompat
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.sahalikhon.yoink.R
import com.sahalikhon.yoink.data.model.AppSettings
import com.sahalikhon.yoink.data.model.AudioFormat
import com.sahalikhon.yoink.data.model.DownloadMode
import com.sahalikhon.yoink.data.model.DownloadRequest
import com.sahalikhon.yoink.data.model.QualityBehaviour
import com.sahalikhon.yoink.data.model.QualitySelection
import com.sahalikhon.yoink.data.model.VideoContainer
import com.sahalikhon.yoink.data.model.VideoInfo
import com.sahalikhon.yoink.di.AppContainer
import com.sahalikhon.yoink.engine.EngineException
import com.sahalikhon.yoink.util.CrashLog
import com.sahalikhon.yoink.util.UrlExtractor
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

sealed interface SheetFetch {
    /** Configure stage: options are visible before any slow fetching starts. */
    object Idle : SheetFetch
    object Loading : SheetFetch
    data class Failed(@StringRes val messageRes: Int, val detail: String? = null) : SheetFetch
    data class Ready(val info: VideoInfo) : SheetFetch
}

sealed interface SheetEvent {
    data class Added(val count: Int, val expanded: Boolean, val notificationsDenied: Boolean) : SheetEvent
}

data class SheetUiState(
    val url: String = "",
    val showThumbnails: Boolean = true,
    val fetch: SheetFetch = SheetFetch.Idle,
    val mode: DownloadMode = DownloadMode.VIDEO,
    // audio
    val audioFormat: AudioFormat = AudioFormat.M4A,
    val audioCustom: Boolean = false,
    val audioBitrate: Int? = null,
    val audioFormatId: String? = null,
    // video
    val videoContainer: VideoContainer = VideoContainer.MP4,
    val videoCustom: Boolean = false,
    val videoMaxHeight: Int? = null,
    val videoFormatId: String? = null,
    // command
    val command: String = "",
    val commandError: Boolean = false,
    val commandShortcuts: List<String> = emptyList(),
    // playlist
    val downloadPlaylist: Boolean = false,
    val playlistItems: String = "",
    val playlistItemsError: Boolean = false,
    // subtitles / thumbnail / metadata
    val downloadSubtitles: Boolean = false,
    val embedSubtitles: Boolean = false,
    val subtitleLanguages: String = "en",
    val writeThumbnail: Boolean = false,
    val embedThumbnail: Boolean = false,
    val embedMetadata: Boolean = false,
    /** Scheduled start (epoch millis). Null = start now. */
    val scheduledAtMillis: Long? = null,
    /** ASK_EACH_TIME: open with the custom format list already expanded. */
    val expandFormatList: Boolean = false,
    /** Settings toggles that override the sheet's format/container pickers. */
    val convertToMp3: Boolean = false,
    val remuxMkv: Boolean = false,
    // submit
    val submitting: Boolean = false,
    /** Same link+format already completed: show the duplicate warning. */
    val duplicateWarning: Boolean = false,
    @StringRes val submitErrorRes: Int? = null
) {
    val info: VideoInfo? get() = (fetch as? SheetFetch.Ready)?.info

    /** The playlist switch is only meaningful for playlist-like links. */
    val playlistPossible: Boolean
        get() = info?.isPlaylist == true || UrlExtractor.looksLikePlaylist(url)
}

/** Validates a yt-dlp `--playlist-items` spec such as "1-3,7". Empty is valid (= all items). */
internal fun isValidPlaylistItems(spec: String): Boolean =
    spec.isBlank() || Regex("""^\s*\d+(\s*-\s*\d+)?(\s*,\s*\d+(\s*-\s*\d+)?)*\s*$""").matches(spec)

/**
 * ViewModel of the download sheet. One instance is reused: [open] resets it for a new link, [close] cancels any
 * running fetch. The info fetch runs in [viewModelScope], so it never outlives the sheet by more than [close].
 */
class DownloadSheetViewModel(private val container: AppContainer) : ViewModel() {

    private val _state = MutableStateFlow(SheetUiState())
    val state: StateFlow<SheetUiState> = _state.asStateFlow()

    private val _events = Channel<SheetEvent>(Channel.BUFFERED)
    val events: Flow<SheetEvent> = _events.receiveAsFlow()

    private var settings: AppSettings? = null
    private var currentUrl: String? = null
    private var fetchJob: Job? = null
    private var prefetchJob: Job? = null
    private var enqueueJob: Job? = null

    /** Configure-before-download is off: enqueue with the saved defaults as soon as info is ready. */
    private var autoStart = false

    /**
     * Starts (or keeps, after rotation) the sheet session for [url].
     * Configure options appear first; info fetching starts only after the
     * user confirms Download, unless configure-before-download is off.
     * Engine prewarm runs in the background and never fetches the link.
     */
    fun open(url: String) {
        if (currentUrl == url) return
        currentUrl = url
        fetchJob?.cancel()
        prefetchJob?.cancel()
        _state.value = SheetUiState(url = url)
        container.downloadManager.prewarmEngine()
        fetchJob = viewModelScope.launch {
            val s = container.settingsRepository.current()
            settings = s
            autoStart = !s.general.configureBeforeDownload
            _state.value = initialState(url, s)
            if (autoStart) {
                runFetch(url)
            } else {
                // Prefetch behind the configure sheet: the user picks type and
                // quality while info loads, so confirming Download usually
                // lands on a ready format page. The probe cache makes the
                // confirm fetch instant; a failed prefetch is silent and the
                // confirm fetch retries normally.
                // Command mode never fetches info; prefetching would only
                // burn network/CPU behind the sheet.
                if (_state.value.mode != DownloadMode.COMMAND) {
                    prefetchJob = viewModelScope.launch {
                        runCatching { container.downloadManager.fetchInfo(url) }
                    }
                }
            }
        }
    }

    /** Configure-stage Download tap: validate cheap inputs, then fetch info. */
    fun beginFetch() {
        val url = currentUrl ?: return
        val s = _state.value
        if (s.fetch is SheetFetch.Loading || s.submitting) return
        if (s.mode == DownloadMode.COMMAND) return
        if (s.downloadPlaylist && s.playlistPossible && !isValidPlaylistItems(s.playlistItems)) {
            _state.update { it.copy(playlistItemsError = true) }
            return
        }
        val previous = fetchJob
        if (settings != null) previous?.cancel()
        _state.update { it.copy(fetch = SheetFetch.Loading, submitErrorRes = null) }
        fetchJob = viewModelScope.launch {
            // A very fast Download tap must not cancel the settings load.
            if (settings == null) previous?.join()
            runFetch(url)
        }
    }

    /** Back from fetching/format stage to configure, keeping every choice. */
    fun backToConfigure() {
        fetchJob?.cancel()
        fetchJob = null
        _state.update { it.copy(fetch = SheetFetch.Idle, submitErrorRes = null) }
    }

    /** Sheet dismissed: cancels a running fetch and forgets the session. A running enqueue is left to finish. */
    fun close() {
        fetchJob?.cancel()
        fetchJob = null
        prefetchJob?.cancel()
        prefetchJob = null
        currentUrl = null
    }

    fun retry() = beginFetch()

    fun edit(transform: (SheetUiState) -> SheetUiState) = _state.update(transform)

    // Height and explicit format are mutually exclusive (a format id wins in QualitySelection.formatSelector).
    fun selectVideoHeight(height: Int?) = _state.update {
        it.copy(videoMaxHeight = height, videoFormatId = null, videoCustom = height != null || it.videoCustom)
    }
    fun selectVideoFormat(formatId: String?) = _state.update {
        it.copy(videoFormatId = formatId, videoMaxHeight = null, videoCustom = formatId != null || it.videoCustom)
    }
    fun selectAudioBitrate(kbps: Int?) = _state.update {
        it.copy(audioBitrate = kbps, audioFormatId = null, audioCustom = kbps != null || it.audioCustom)
    }
    fun selectAudioFormat(formatId: String?) = _state.update {
        it.copy(audioFormatId = formatId, audioBitrate = null, audioCustom = formatId != null || it.audioCustom)
    }

    /** Suggested merged pair from the format page. */
    fun selectSuggested(videoFormatId: String?, audioFormatId: String?) = _state.update {
        it.copy(
            videoFormatId = videoFormatId,
            audioFormatId = audioFormatId,
            videoMaxHeight = null,
            audioBitrate = null,
            videoCustom = videoFormatId != null || it.videoCustom,
            audioCustom = audioFormatId != null || it.audioCustom
        )
    }

    /** True when the current choices form a valid request; flags the offending field otherwise. */
    fun canSubmit(): Boolean = buildRequest(_state.value) != null

    /** Builds the request and enqueues it. Ignored while a submit is already running (double-tap guard). */
    private var duplicateChecking = false

    fun confirm(notificationsGranted: Boolean, ignoreDuplicate: Boolean = false) {
        val s = _state.value
        if (s.submitting || duplicateChecking) return
        val request = buildRequest(s) ?: return
        if (!ignoreDuplicate && !s.downloadPlaylist) {
            // Duplicate warning (beta.11): same canonical link, mode and
            // quality already completed once -> ask before downloading again.
            duplicateChecking = true
            viewModelScope.launch {
                val duplicate = runCatching {
                    container.downloadDao.getCompleted().any { row ->
                        val old = row.toRequest()
                        canonicalForDuplicate(old.url) == canonicalForDuplicate(request.url) &&
                            old.mode == request.mode &&
                            old.quality == request.quality &&
                            old.audioFormat == request.audioFormat &&
                            old.videoContainer == request.videoContainer
                    }
                }.getOrDefault(false)
                duplicateChecking = false
                if (duplicate) {
                    _state.update { it.copy(duplicateWarning = true) }
                } else {
                    confirm(notificationsGranted, ignoreDuplicate = true)
                }
            }
            return
        }
        _state.update { it.copy(duplicateWarning = false) }
        autoStart = false
        _state.update { it.copy(submitting = true, submitErrorRes = null) }
        enqueueJob = viewModelScope.launch {
            try {
                // Remember this sheet choice so SAVED_CUSTOM can preselect it.
                runCatching {
                    container.settingsRepository.updateInterface { cur ->
                        cur.copy(
                            savedSheetAudioQuality =
                                if (s.audioCustom) {
                                    QualitySelection.custom(
                                        audioBitrateKbps = s.audioBitrate,
                                        formatId = s.audioFormatId
                                    )
                                } else QualitySelection.Auto,
                            savedSheetVideoQuality =
                                if (s.videoCustom) {
                                    QualitySelection.custom(
                                        maxHeight = s.videoMaxHeight,
                                        formatId = s.videoFormatId
                                    )
                                } else QualitySelection.Auto,
                            savedSheetAudioFormat = s.audioFormat,
                            savedSheetVideoContainer = s.videoContainer
                        )
                    }
                }.onFailure { if (it is CancellationException) throw it }
                val result = container.downloadManager.enqueue(request, s.info)
                val notificationsOn = container.settingsRepository.current().general.notificationsEnabled
                _events.send(
                    SheetEvent.Added(
                        count = result.ids.size,
                        expanded = result.expandedFromPlaylist,
                        notificationsDenied = !notificationsGranted && notificationsOn
                    )
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: EngineException) {
                CrashLog.record(container.appContext, "download-confirm", e)
                _state.update { it.copy(submitErrorRes = e.kind.messageRes) }
            } catch (t: Throwable) {
                // Download start must fail in-app, never crash the process.
                CrashLog.record(container.appContext, "download-confirm", t)
                _state.update { it.copy(submitErrorRes = R.string.error_generic) }
            } finally {
                _state.update { it.copy(submitting = false) }
            }
        }
    }

    fun dismissDuplicateWarning() = _state.update { it.copy(duplicateWarning = false) }

    private fun canonicalForDuplicate(raw: String): String {
        val uri = runCatching { android.net.Uri.parse(raw.trim()) }.getOrNull()
            ?: return raw.trim().lowercase()
        val host = uri.host?.lowercase()?.removePrefix("www.") ?: return raw.trim().lowercase()
        if (host in setOf("youtube.com", "m.youtube.com", "music.youtube.com", "youtu.be")) {
            val segments = uri.pathSegments.orEmpty()
            val id = uri.getQueryParameter("v")
                ?: segments.getOrNull(0)?.takeIf { host == "youtu.be" }
                ?: segments.getOrNull(1)?.takeIf {
                    segments.getOrNull(0) in setOf("shorts", "live", "embed", "v")
                }
            if (!id.isNullOrBlank()) return "yt:$id"
        }
        return host + (uri.path ?: "").trimEnd('/')
    }

    private suspend fun runFetch(url: String) {
        try {
            val info = container.downloadManager.fetchInfo(url)
            _state.update { state ->
                // Prefer H.264 (avc1) video and AAC (mp4a) audio at the same
                // height: VP9/AV1 + Opus merged into MP4 plays as a black
                // screen in the in-app player (and many gallery players) on
                // phones whose MediaPlayer cannot decode those codecs in an
                // MP4 container. Height still wins first, so quality is not
                // lowered — above 1080p, where only VP9/AV1 exist, those are
                // still suggested.
                val suggestedVideo = info.videoFormats
                    .filter { f -> state.videoMaxHeight == null || (f.height ?: 0) <= state.videoMaxHeight }
                    .sortedWith(compareByDescending<com.sahalikhon.yoink.data.model.MediaFormat> { it.height ?: 0 }
                        .thenByDescending { it.vcodec?.startsWith("avc1") == true }
                        .thenByDescending { it.tbrKbps ?: 0 })
                    .firstOrNull()
                // Original language first (rank 2), then AAC, then bitrate:
                // dubbed tracks share codec/bitrate with the original, so
                // without the rank the list order preselected e.g. the
                // English dub of a Bengali video.
                val suggestedAudio = info.audioFormats
                    .filter { f -> state.audioBitrate == null || (f.abrKbps ?: f.tbrKbps ?: 0) <= state.audioBitrate }
                    .sortedWith(compareByDescending<com.sahalikhon.yoink.data.model.MediaFormat> {
                            it.originalAudioRank
                        }
                        .thenByDescending { it.acodec?.startsWith("mp4a") == true }
                        .thenByDescending { it.abrKbps ?: it.tbrKbps ?: 0 })
                    .firstOrNull()
                state.copy(
                    fetch = SheetFetch.Ready(info),
                    // Preselect the suggested merged pair only when the user
                    // has not already chosen an explicit format. Auto stays
                    // Auto in settings; the exact ids get engine fallbacks.
                    videoFormatId = state.videoFormatId ?: suggestedVideo?.formatId,
                    audioFormatId = state.audioFormatId ?: suggestedAudio?.formatId
                )
            }
            if (autoStart && canSubmit()) {
                // No options sheet to wait on: start now with the saved defaults.
                // If the request is not submittable (e.g. Command with no template),
                // the sheet stays open so the user can fill it in.
                val granted = Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
                    ContextCompat.checkSelfPermission(
                        container.appContext, Manifest.permission.POST_NOTIFICATIONS
                    ) == PackageManager.PERMISSION_GRANTED
                confirm(granted)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: EngineException) {
            _state.update { it.copy(fetch = SheetFetch.Failed(e.kind.messageRes, e.detail)) }
        } catch (t: Throwable) {
            val e = t
            _state.update { it.copy(fetch = SheetFetch.Failed(R.string.error_generic, e.message)) }
        }
    }

    private fun initialState(url: String, s: AppSettings): SheetUiState {
        val f = s.format
        val i = s.interfaceSettings
        val selectedTemplate = s.command.templates
            .firstOrNull { it.id == s.command.selectedTemplateId }
        // Quality behaviour (Interface/Format settings):
        //  AUTO          -> sheet always starts on Auto quality
        //  ASK_EACH_TIME -> sheet opens the custom format picker
        //  SAVED_CUSTOM  -> preselect the last custom choice made in the sheet
        val audioQuality = when (i.defaultQualityBehaviour) {
            QualityBehaviour.AUTO -> QualitySelection.Auto
            QualityBehaviour.ASK_EACH_TIME -> f.audioQuality
            QualityBehaviour.SAVED_CUSTOM -> i.savedSheetAudioQuality
        }
        val videoQuality = when (i.defaultQualityBehaviour) {
            QualityBehaviour.AUTO -> QualitySelection.Auto
            QualityBehaviour.ASK_EACH_TIME -> f.videoQuality
            QualityBehaviour.SAVED_CUSTOM -> i.savedSheetVideoQuality
        }
        val aq = audioQuality as? QualitySelection.Custom
        val vq = videoQuality as? QualitySelection.Custom
        val ask = i.defaultQualityBehaviour == QualityBehaviour.ASK_EACH_TIME
        return SheetUiState(
            url = url,
            showThumbnails = i.showThumbnails && !s.general.disablePreview,
            mode = f.defaultMode,
            command = selectedTemplate?.command.orEmpty(),
            commandShortcuts = s.command.shortcuts,
            audioFormat = if (i.defaultQualityBehaviour == QualityBehaviour.SAVED_CUSTOM) {
                i.savedSheetAudioFormat ?: f.audioFormat
            } else f.audioFormat,
            audioCustom = ask || !audioQuality.isAuto,
            audioBitrate = aq?.audioBitrateKbps,
            audioFormatId = aq?.formatId,
            videoContainer = if (i.defaultQualityBehaviour == QualityBehaviour.SAVED_CUSTOM) {
                i.savedSheetVideoContainer ?: f.videoContainer
            } else f.videoContainer,
            videoCustom = ask || !videoQuality.isAuto,
            videoMaxHeight = vq?.maxHeight ?: 2160,
            videoFormatId = vq?.formatId,
            expandFormatList = ask,
            convertToMp3 = f.convertToMp3,
            remuxMkv = f.remuxMkv,
            downloadPlaylist = f.downloadPlaylist,
            downloadSubtitles = f.downloadSubtitles,
            embedSubtitles = f.embedSubtitles,
            subtitleLanguages = f.subtitleLanguages,
            writeThumbnail = f.writeThumbnail,
            embedThumbnail = f.embedThumbnail,
            embedMetadata = f.embedMetadata
        )
    }

    /** Returns null (after flagging the field) when the sheet is not ready or an input is invalid. */
    private fun buildRequest(s: SheetUiState): DownloadRequest? {
        val base = settings ?: return null
        if (s.mode != DownloadMode.COMMAND && s.fetch !is SheetFetch.Ready) return null
        if (s.mode == DownloadMode.COMMAND && s.command.isBlank()) {
            _state.update { it.copy(commandError = true) }
            return null
        }
        val playlist = s.downloadPlaylist && s.playlistPossible
        if (playlist && !isValidPlaylistItems(s.playlistItems)) {
            _state.update { it.copy(playlistItemsError = true) }
            return null
        }
        val quality = when (s.mode) {
            DownloadMode.AUDIO ->
                if (s.audioFormatId != null || s.audioBitrate != null || s.audioCustom)
                    QualitySelection.custom(audioBitrateKbps = s.audioBitrate, formatId = s.audioFormatId)
                else QualitySelection.Auto
            DownloadMode.VIDEO ->
                if (s.videoFormatId != null || s.videoMaxHeight != null || s.videoCustom)
                    QualitySelection.custom(maxHeight = s.videoMaxHeight, formatId = videoSelector(s))
                else QualitySelection.Auto
            DownloadMode.COMMAND -> QualitySelection.Auto
        }
        return DownloadRequest.fromSettings(s.url, base, s.mode).copy(
            quality = quality,
            // MP3 conversion / MKV remux settings override the sheet pickers.
            audioFormat = if (base.format.convertToMp3) AudioFormat.MP3 else s.audioFormat,
            videoContainer = if (base.format.remuxMkv) VideoContainer.MKV else s.videoContainer,
            downloadPlaylist = playlist,
            playlistItems = if (playlist) s.playlistItems.trim().ifEmpty { null } else null,
            downloadSubtitles = s.downloadSubtitles,
            embedSubtitles = s.downloadSubtitles && s.embedSubtitles,
            subtitleLanguages = s.subtitleLanguages.trim().ifEmpty { "en" },
            writeThumbnail = s.writeThumbnail,
            embedThumbnail = s.embedThumbnail,
            embedMetadata = s.embedMetadata,
            customCommand = if (s.mode == DownloadMode.COMMAND) s.command.trim() else null,
            scheduledAtMillis = s.scheduledAtMillis
                ?.takeIf { it > System.currentTimeMillis() }
        )
    }

    /** A video-only format needs an audio stream added, otherwise the file would be silent. */
    private fun videoSelector(s: SheetUiState): String? {
        val id = s.videoFormatId?.takeIf { it.isNotBlank() } ?: return null
        if (id.contains('+')) return id
        val format = s.info?.formats?.firstOrNull { it.formatId == id }
        if (format != null && !format.isVideoOnly) return id
        val audioId = s.audioFormatId?.takeIf { it.isNotBlank() }
        return if (audioId != null) "$id+$audioId" else "$id+bestaudio"
    }

    override fun onCleared() {
        fetchJob?.cancel()
        prefetchJob?.cancel()
        super.onCleared()
    }
}
