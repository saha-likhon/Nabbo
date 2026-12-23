package com.sahalikhon.yoink.ui.settings

import android.net.Uri
import android.provider.OpenableColumns
import android.system.Os
import com.sahalikhon.yoink.R
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.sahalikhon.yoink.data.model.AppLanguage
import com.sahalikhon.yoink.data.model.AppSettings
import com.sahalikhon.yoink.data.model.CommandSettings
import com.sahalikhon.yoink.data.model.DirectorySettings
import com.sahalikhon.yoink.data.model.FormatSettings
import com.sahalikhon.yoink.data.model.GeneralSettings
import com.sahalikhon.yoink.data.model.InterfaceSettings
import com.sahalikhon.yoink.data.model.LookAndFeelSettings
import com.sahalikhon.yoink.data.model.NetworkSettings
import com.sahalikhon.yoink.data.model.ThemeMode
import com.sahalikhon.yoink.data.model.YtDlpChannel
import com.sahalikhon.yoink.di.AppContainer
import com.sahalikhon.yoink.util.LocaleManager
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/** Which settings page a reset applies to. */
enum class SettingsSection { GENERAL, DIRECTORY, FORMAT, NETWORK, COMMAND, LOOK, INTERFACE }

class SettingsViewModel(
    container: AppContainer,
    private val updater: YtDlpUpdateBridge = DefaultYtDlpUpdateBridge(container)
) : ViewModel() {

    private val repo = container.settingsRepository
    private val appContext = container.appContext

    val settings: StateFlow<AppSettings> = repo.settings
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), AppSettings.DEFAULT)

    private val _ytDlpVersion = MutableStateFlow<String?>(null)
    /** Null until read; [ytDlpVersionLoaded] tells "still reading" from "unavailable". */
    val ytDlpVersion: StateFlow<String?> = _ytDlpVersion.asStateFlow()

    private val _ytDlpVersionLoaded = MutableStateFlow(false)
    val ytDlpVersionLoaded: StateFlow<Boolean> = _ytDlpVersionLoaded.asStateFlow()

    private val _ytDlpUpdate = MutableStateFlow<YtDlpUpdateState>(YtDlpUpdateState.Idle)
    val ytDlpUpdate: StateFlow<YtDlpUpdateState> = _ytDlpUpdate.asStateFlow()

    // ---- Generic section updates ----

    fun updateGeneral(t: (GeneralSettings) -> GeneralSettings) = viewModelScope.launch { repo.updateGeneral(t) }

    fun updateDirectory(t: (DirectorySettings) -> DirectorySettings) = viewModelScope.launch { repo.updateDirectory(t) }

    fun updateFormat(t: (FormatSettings) -> FormatSettings) = viewModelScope.launch { repo.updateFormat(t) }

    fun updateNetwork(t: (NetworkSettings) -> NetworkSettings) = viewModelScope.launch { repo.updateNetwork(t) }

    fun updateInterface(t: (InterfaceSettings) -> InterfaceSettings) = viewModelScope.launch { repo.updateInterface(t) }

    fun updateLookAndFeel(t: (LookAndFeelSettings) -> LookAndFeelSettings) = viewModelScope.launch { repo.updateLookAndFeel(t) }

    fun updateCommand(t: (CommandSettings) -> CommandSettings) = viewModelScope.launch { repo.updateCommand(t) }

    // ---- Specific ----

    fun setDirectoryUri(uri: String?) = viewModelScope.launch { repo.setDirectoryUri(uri) }

    fun setThemeMode(mode: ThemeMode) = viewModelScope.launch { repo.setThemeMode(mode) }

    fun setLanguage(language: AppLanguage) {
        viewModelScope.launch {
            repo.setLanguage(language)
            LocaleManager.apply(language) // Main dispatcher; recreates the AppCompat activity
        }
    }

    private val _cookiesMessage = MutableStateFlow<Int?>(null)
    /** One-shot cookies import result (string res) for the Network screen dialog. */
    val cookiesMessage: StateFlow<Int?> = _cookiesMessage.asStateFlow()

    fun clearCookiesMessage() {
        _cookiesMessage.value = null
    }

    // ---- Cookies (Network) ----

    /**
     * Copies the picked Netscape cookies.txt into app-private storage so the
     * engine can pass it with --cookies on fetch and download. The original
     * file/URI permission is not needed after the copy.
     */
    fun importCookies(uri: Uri) {
        viewModelScope.launch {
            val imported = withContext(Dispatchers.IO) {
                runCatching {
                    val name = queryDisplayName(uri) ?: "cookies.txt"
                    val dir = File(appContext.filesDir, "cookies").apply { mkdirs() }
                    val dest = File(dir, "cookies.txt")
                    val temp = File(dir, "cookies.txt.tmp")
                    try {
                        val input = appContext.contentResolver.openInputStream(uri)
                            ?: error("Could not open cookies file")
                        input.use { ins ->
                            temp.outputStream().use { out -> ins.copyTo(out) }
                        }
                        // Validate before touching the live file: a bad pick
                        // must never destroy a working cookies file.
                        require(temp.length() in 1..MAX_COOKIES_BYTES) { "Cookies file size" }
                        require(isNetscapeCookiesFile(temp)) { "Not a Netscape cookies file" }
                        // Atomic replace on the same filesystem.
                        try {
                            Os.rename(temp.absolutePath, dest.absolutePath)
                        } catch (e: Exception) {
                            if (dest.exists()) dest.delete()
                            check(temp.renameTo(dest)) { "Could not store cookies file" }
                        }
                    } finally {
                        if (temp.exists()) temp.delete()
                    }
                    dest.absolutePath to name
                }.getOrNull()
            }
            if (imported != null) {
                repo.updateNetwork {
                    it.copy(cookiesFilePath = imported.first, cookiesFileName = imported.second)
                }
                _cookiesMessage.value = R.string.fixb_cookies_imported
            } else {
                _cookiesMessage.value = R.string.fixb_cookies_import_failed
            }
        }
    }

    /**
     * Rough Netscape cookies.txt check: a Netscape/HTTP-cookie header, or at
     * least one data line with the 7 tab-separated fields
     * (domain, flag, path, secure, expiry, name, value). `#HttpOnly_` lines
     * count as data lines.
     */
    private fun isNetscapeCookiesFile(file: File): Boolean {
        var sawHeader = false
        var sawCookie = false
        file.bufferedReader().useLines { lines ->
            for (raw in lines) {
                val line = raw.trim()
                if (line.isEmpty()) continue
                val lower = line.lowercase()
                if (lower.startsWith("# netscape http cookie file") ||
                    lower.startsWith("# http cookie file")
                ) {
                    sawHeader = true
                    continue
                }
                val data = if (line.startsWith("#HttpOnly_")) {
                    line.removePrefix("#HttpOnly_")
                } else if (line.startsWith("#")) {
                    continue
                } else {
                    line
                }
                val fields = data.split('\t')
                if (fields.size >= 7 && fields[0].isNotBlank() &&
                    fields[4].trim().toLongOrNull() != null && fields[5].isNotBlank()
                ) {
                    sawCookie = true
                    break
                }
            }
        }
        return sawCookie || sawHeader
    }

    fun removeCookies() {
        viewModelScope.launch {
            deleteCookiesFile()
            repo.updateNetwork { it.copy(cookiesFilePath = null, cookiesFileName = null) }
        }
    }

    /** Deletes the stored cookies file (recorded path and the default location). */
    private suspend fun deleteCookiesFile() {
        val path = runCatching { repo.current().network.cookiesFilePath }.getOrNull()
        withContext(Dispatchers.IO) {
            if (path != null) runCatching { File(path).delete() }
            runCatching { File(File(appContext.filesDir, "cookies"), "cookies.txt").delete() }
            runCatching { File(File(appContext.filesDir, "cookies"), "cookies.txt.tmp").delete() }
        }
    }

    private fun queryDisplayName(uri: Uri): String? =
        runCatching {
            appContext.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                ?.use { c -> if (c.moveToFirst()) c.getString(0) else null }
        }.getOrNull()?.takeIf { it.isNotBlank() }

    // ---- yt-dlp ----

    fun refreshYtDlpVersion() {
        viewModelScope.launch {
            _ytDlpVersion.value = runCatching { updater.currentVersion() }.getOrNull()
            _ytDlpVersionLoaded.value = true
        }
    }

    fun updateYtDlpNow() {
        if (_ytDlpUpdate.value is YtDlpUpdateState.Checking) return
        _ytDlpUpdate.value = YtDlpUpdateState.Checking
        viewModelScope.launch {
            val channel: YtDlpChannel = repo.current().general.ytDlpChannel
            val result = try {
                updater.update(channel)
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Throwable) {
                YtDlpUpdateResult.Failed(e.message)
            }
            when (result) {
                is YtDlpUpdateResult.Updated -> {
                    repo.markYtDlpUpdateChecked(System.currentTimeMillis())
                    result.version?.let { _ytDlpVersion.value = it }
                    _ytDlpUpdate.value = YtDlpUpdateState.Updated(result.version)
                }
                YtDlpUpdateResult.UpToDate -> {
                    repo.markYtDlpUpdateChecked(System.currentTimeMillis())
                    _ytDlpUpdate.value = YtDlpUpdateState.UpToDate
                }
                is YtDlpUpdateResult.Failed -> _ytDlpUpdate.value = YtDlpUpdateState.Failed(result.message)
            }
        }
    }

    // ---- Reset ----

    fun resetSection(section: SettingsSection) {
        viewModelScope.launch {
            val d = AppSettings.DEFAULT
            when (section) {
                // General page also shows save-thumbnail + download-playlist
                // (format fields), so its reset covers those too.
                SettingsSection.GENERAL -> repo.update {
                    it.copy(
                        general = d.general,
                        format = it.format.copy(
                            writeThumbnail = d.format.writeThumbnail,
                            downloadPlaylist = d.format.downloadPlaylist
                        )
                    )
                }
                // Keeps the chosen folders, like reset-all.
                SettingsSection.DIRECTORY -> repo.resetDirectory()
                // Format page also shows the quality-behaviour choice.
                SettingsSection.FORMAT -> repo.update {
                    it.copy(
                        format = d.format,
                        interfaceSettings = it.interfaceSettings.copy(
                            defaultQualityBehaviour = d.interfaceSettings.defaultQualityBehaviour
                        )
                    )
                }
                SettingsSection.NETWORK -> {
                    deleteCookiesFile()
                    repo.resetNetwork()
                }
                SettingsSection.LOOK -> {
                    repo.resetLookAndFeel()
                    LocaleManager.apply(d.lookAndFeel.language)
                }
                // Interface page also shows the default download type.
                SettingsSection.INTERFACE -> repo.update {
                    it.copy(
                        interfaceSettings = d.interfaceSettings,
                        format = it.format.copy(defaultMode = d.format.defaultMode)
                    )
                }
                SettingsSection.COMMAND -> repo.resetCommand()
            }
        }
    }

    fun resetAll() {
        viewModelScope.launch {
            deleteCookiesFile()
            repo.resetAll(keepDirectory = true)
            LocaleManager.apply(AppSettings.DEFAULT.lookAndFeel.language)
        }
    }

    companion object {
        private const val MAX_COOKIES_BYTES = 5L * 1024L * 1024L

        fun factory(container: AppContainer, updater: YtDlpUpdateBridge? = null): ViewModelProvider.Factory =
            object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T =
                    SettingsViewModel(container, updater ?: DefaultYtDlpUpdateBridge(container)) as T
            }
    }
}
