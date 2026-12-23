package com.sahalikhon.yoink.data.settings

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.sahalikhon.yoink.data.model.AppLanguage
import com.sahalikhon.yoink.data.model.AppSettings
import com.sahalikhon.yoink.data.model.AudioFormat
import com.sahalikhon.yoink.data.model.ColorPalette
import com.sahalikhon.yoink.data.model.CommandSettings
import com.sahalikhon.yoink.data.model.CommandTemplate
import com.sahalikhon.yoink.data.model.DirectorySettings
import com.sahalikhon.yoink.data.model.DownloadMode
import com.sahalikhon.yoink.data.model.FormatSettings
import com.sahalikhon.yoink.data.model.GeneralSettings
import com.sahalikhon.yoink.data.model.InterfaceSettings
import com.sahalikhon.yoink.data.model.LookAndFeelSettings
import com.sahalikhon.yoink.data.model.NetworkSettings
import com.sahalikhon.yoink.data.model.QualityBehaviour
import com.sahalikhon.yoink.data.model.QualitySelection
import com.sahalikhon.yoink.data.model.SponsorBlockMode
import com.sahalikhon.yoink.data.model.SubdirectoryMode
import com.sahalikhon.yoink.data.model.ThemeMode
import com.sahalikhon.yoink.data.model.VideoContainer
import com.sahalikhon.yoink.data.model.YtDlpChannel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException

internal val Context.yoinkSettingsDataStore: DataStore<Preferences> by preferencesDataStore(name = "yoink_settings")

/** Typed, always-sanitised view over DataStore Preferences. */
class SettingsRepository(private val dataStore: DataStore<Preferences>) {

    val settings: Flow<AppSettings> = dataStore.data
        .catch { e -> if (e is IOException) emit(emptyPreferences()) else throw e }
        .map { it.toSettings() }
        .distinctUntilChanged()

    suspend fun current(): AppSettings = settings.first()

    fun <T> observe(selector: (AppSettings) -> T): Flow<T> = settings.map(selector).distinctUntilChanged()

    /** Atomic read-modify-write of the whole settings object. */
    suspend fun update(transform: (AppSettings) -> AppSettings) {
        dataStore.edit { prefs -> prefs.write(transform(prefs.toSettings()).sanitized()) }
    }

    suspend fun updateGeneral(transform: (GeneralSettings) -> GeneralSettings) =
        update { it.copy(general = transform(it.general)) }

    suspend fun updateDirectory(transform: (DirectorySettings) -> DirectorySettings) =
        update { it.copy(directory = transform(it.directory)) }

    suspend fun updateFormat(transform: (FormatSettings) -> FormatSettings) =
        update { it.copy(format = transform(it.format)) }

    suspend fun updateNetwork(transform: (NetworkSettings) -> NetworkSettings) =
        update { it.copy(network = transform(it.network)) }

    suspend fun updateLookAndFeel(transform: (LookAndFeelSettings) -> LookAndFeelSettings) =
        update { it.copy(lookAndFeel = transform(it.lookAndFeel)) }

    suspend fun updateInterface(transform: (InterfaceSettings) -> InterfaceSettings) =
        update { it.copy(interfaceSettings = transform(it.interfaceSettings)) }

    suspend fun updateCommand(transform: (CommandSettings) -> CommandSettings) =
        update { it.copy(command = transform(it.command)) }

    // ---- Convenience setters ----

    suspend fun setDirectoryUri(uri: String?) = updateDirectory { it.copy(directoryUri = uri) }

    suspend fun setLanguage(language: AppLanguage) = updateLookAndFeel { it.copy(language = language) }

    suspend fun setThemeMode(mode: ThemeMode) = updateLookAndFeel { it.copy(themeMode = mode) }

    suspend fun markYtDlpUpdateChecked(nowMillis: Long) =
        updateGeneral { it.copy(lastYtDlpUpdateCheckMillis = nowMillis) }

    // ---- Reset ----

    /** Restores every default. The chosen download folder is kept unless [keepDirectory] is false. */
    suspend fun resetAll(keepDirectory: Boolean = true) {
        dataStore.edit { prefs ->
            val dirs = listOf(
                Keys.DIRECTORY_URI, Keys.VIDEO_DIRECTORY_URI,
                Keys.AUDIO_DIRECTORY_URI, Keys.COMMAND_DIRECTORY_URI
            ).map { it to prefs[it] }
            prefs.clear()
            if (keepDirectory) {
                dirs.forEach { (key, value) -> if (value != null) prefs[key] = value }
            }
        }
    }

    suspend fun resetGeneral() = updateGeneral { AppSettings.DEFAULT.general }

    /** Resets directory options but keeps the chosen folders, like [resetAll]. */
    suspend fun resetDirectory() = updateDirectory {
        AppSettings.DEFAULT.directory.copy(
            directoryUri = it.directoryUri,
            videoDirectoryUri = it.videoDirectoryUri,
            audioDirectoryUri = it.audioDirectoryUri,
            commandDirectoryUri = it.commandDirectoryUri
        )
    }

    suspend fun resetFormat() = updateFormat { AppSettings.DEFAULT.format }

    suspend fun resetNetwork() = updateNetwork { AppSettings.DEFAULT.network }

    suspend fun resetLookAndFeel() = updateLookAndFeel { AppSettings.DEFAULT.lookAndFeel }

    suspend fun resetInterface() = updateInterface { AppSettings.DEFAULT.interfaceSettings }

    suspend fun resetCommand() = updateCommand { AppSettings.DEFAULT.command }

    // ---- Storage keys (stable: never rename) ----

    private object Keys {
        val YTDLP_AUTO_UPDATE = booleanPreferencesKey("general.ytdlp_auto_update")
        val YTDLP_CHANNEL = stringPreferencesKey("general.ytdlp_channel")
        val YTDLP_CHANNEL_MIGRATED = booleanPreferencesKey("general.ytdlp_channel_nightly_default_v1")
        val YTDLP_LAST_CHECK = longPreferencesKey("general.ytdlp_last_check")
        val NOTIFICATIONS = booleanPreferencesKey("general.notifications")
        val MAX_CONCURRENT = intPreferencesKey("general.max_concurrent_downloads")
        val CONFIGURE_BEFORE_DOWNLOAD = booleanPreferencesKey("general.configure_before_download")
        val DETAILED_OUTPUT = booleanPreferencesKey("general.detailed_output")
        val INCOGNITO = booleanPreferencesKey("general.incognito")
        val DISABLE_PREVIEW = booleanPreferencesKey("general.disable_preview")
        val DOWNLOAD_ARCHIVE = booleanPreferencesKey("general.download_archive")
        val SPONSORBLOCK_MODE = stringPreferencesKey("general.sponsorblock_mode")
        val SPONSORBLOCK_CATEGORIES = stringPreferencesKey("general.sponsorblock_categories")
        val APP_AUTO_UPDATE_CHECK = booleanPreferencesKey("general.app_auto_update_check")

        val DIRECTORY_URI = stringPreferencesKey("directory.uri")
        val FILENAME_TEMPLATE = stringPreferencesKey("directory.filename_template")
        val SUBFOLDER_PER_SITE = booleanPreferencesKey("directory.subfolder_per_site")
        val VIDEO_DIRECTORY_URI = stringPreferencesKey("directory.video_uri")
        val AUDIO_DIRECTORY_URI = stringPreferencesKey("directory.audio_uri")
        val COMMAND_DIRECTORY_URI = stringPreferencesKey("directory.command_uri")
        val USE_PRIVATE_DIRECTORY = booleanPreferencesKey("directory.use_private")
        val SUBDIRECTORY_MODE = stringPreferencesKey("directory.subdirectory_mode")
        val RESTRICT_FILENAMES = booleanPreferencesKey("directory.restrict_filenames")

        val DEFAULT_MODE = stringPreferencesKey("format.default_mode")
        val AUDIO_FORMAT = stringPreferencesKey("format.audio_format")
        val AUDIO_QUALITY = stringPreferencesKey("format.audio_quality")
        val VIDEO_CONTAINER = stringPreferencesKey("format.video_container")
        val VIDEO_QUALITY = stringPreferencesKey("format.video_quality")
        val PLAYLIST = booleanPreferencesKey("format.download_playlist")
        val SUBTITLES = booleanPreferencesKey("format.download_subtitles")
        val EMBED_SUBTITLES = booleanPreferencesKey("format.embed_subtitles")
        val SUBTITLE_LANGS = stringPreferencesKey("format.subtitle_languages")
        val WRITE_THUMBNAIL = booleanPreferencesKey("format.write_thumbnail")
        val EMBED_THUMBNAIL = booleanPreferencesKey("format.embed_thumbnail")
        val EMBED_METADATA = booleanPreferencesKey("format.embed_metadata")
        val EMBED_DEFAULTS_OFF_MIGRATED =
            booleanPreferencesKey("format.embed_defaults_off_migrated")
        val CONVERT_TO_MP3 = booleanPreferencesKey("format.convert_to_mp3")
        val CROP_ARTWORK = booleanPreferencesKey("format.crop_artwork")
        val REMUX_MKV = booleanPreferencesKey("format.remux_mkv")
        val FORMAT_SORTING = stringPreferencesKey("format.format_sorting")
        val CLIP_START = stringPreferencesKey("format.clip_start")
        val CLIP_END = stringPreferencesKey("format.clip_end")
        val MERGE_MULTIPLE_AUDIO = booleanPreferencesKey("format.merge_multiple_audio")

        val PROXY = stringPreferencesKey("network.proxy")
        val RATE_LIMIT = intPreferencesKey("network.rate_limit_kbps")
        val FRAGMENTS = intPreferencesKey("network.concurrent_fragments")
        val RETRIES = intPreferencesKey("network.retries")
        val SOCKET_TIMEOUT = intPreferencesKey("network.socket_timeout_s")
        val WIFI_ONLY = booleanPreferencesKey("network.wifi_only")
        val FORCE_IPV4 = booleanPreferencesKey("network.force_ipv4")
        val COOKIES_FILE_PATH = stringPreferencesKey("network.cookies_file_path")
        val COOKIES_FILE_NAME = stringPreferencesKey("network.cookies_file_name")
        val USE_ARIA2 = booleanPreferencesKey("network.use_aria2_v2")
        val SHARE_STATISTICS = booleanPreferencesKey("network.share_statistics")

        val LANGUAGE = stringPreferencesKey("look.language")
        val THEME = stringPreferencesKey("look.theme")
        val DYNAMIC_COLOR = booleanPreferencesKey("look.dynamic_color")
        val PURE_BLACK = booleanPreferencesKey("look.pure_black")
        val COLOR_PALETTE = stringPreferencesKey("look.color_palette")

        val CLIPBOARD = booleanPreferencesKey("ui.clipboard_detection")
        val QUICK_DOWNLOAD = booleanPreferencesKey("ui.quick_download")
        val SHOW_THUMBNAILS = booleanPreferencesKey("ui.show_thumbnails")
        val HAPTICS = booleanPreferencesKey("ui.haptics")
        val CONFIRM_DELETE = booleanPreferencesKey("ui.confirm_delete")
        val QUALITY_BEHAVIOUR = stringPreferencesKey("ui.default_quality_behaviour")
        val SAVED_AUDIO_QUALITY = stringPreferencesKey("ui.saved_sheet_audio_quality")
        val SAVED_VIDEO_QUALITY = stringPreferencesKey("ui.saved_sheet_video_quality")
        val SAVED_AUDIO_FORMAT = stringPreferencesKey("ui.saved_sheet_audio_format")
        val SAVED_VIDEO_CONTAINER = stringPreferencesKey("ui.saved_sheet_video_container")

        val COMMAND_TEMPLATES = stringPreferencesKey("command.templates_json")
        val COMMAND_SELECTED = stringPreferencesKey("command.selected_template_id")
        val COMMAND_SHORTCUTS = stringPreferencesKey("command.shortcuts_json")
    }

    private companion object {
        inline fun <reified E : Enum<E>> String?.toEnum(default: E): E =
            enumValues<E>().firstOrNull { it.name == this } ?: default

        fun Preferences.toSettings(): AppSettings {
            val d = AppSettings.DEFAULT
            return AppSettings(
                general = GeneralSettings(
                    ytDlpAutoUpdate = this[Keys.YTDLP_AUTO_UPDATE] ?: d.general.ytDlpAutoUpdate,
                    // One-time migration: older builds defaulted to STABLE and
                    // wrote that value even when the user never chose it, so a
                    // pre-migration STABLE becomes NIGHTLY. A channel chosen
                    // after this migration is stored with the flag and respected.
                    ytDlpChannel = run {
                        val stored = this[Keys.YTDLP_CHANNEL].toEnum(d.general.ytDlpChannel)
                        if (this[Keys.YTDLP_CHANNEL_MIGRATED] == true) stored
                        else if (stored == YtDlpChannel.STABLE) YtDlpChannel.NIGHTLY
                        else stored
                    },
                    lastYtDlpUpdateCheckMillis = this[Keys.YTDLP_LAST_CHECK] ?: d.general.lastYtDlpUpdateCheckMillis,
                    notificationsEnabled = this[Keys.NOTIFICATIONS] ?: d.general.notificationsEnabled,
                    maxConcurrentDownloads = this[Keys.MAX_CONCURRENT] ?: d.general.maxConcurrentDownloads,
                    configureBeforeDownload = this[Keys.CONFIGURE_BEFORE_DOWNLOAD]
                        ?: d.general.configureBeforeDownload,
                    detailedOutput = this[Keys.DETAILED_OUTPUT] ?: d.general.detailedOutput,
                    incognito = this[Keys.INCOGNITO] ?: d.general.incognito,
                    disablePreview = this[Keys.DISABLE_PREVIEW] ?: d.general.disablePreview,
                    downloadArchive = this[Keys.DOWNLOAD_ARCHIVE] ?: d.general.downloadArchive,
                    sponsorBlockMode = SponsorBlockMode.fromName(
                        this[Keys.SPONSORBLOCK_MODE], d.general.sponsorBlockMode
                    ),
                    sponsorBlockCategories = this[Keys.SPONSORBLOCK_CATEGORIES]
                        ?: d.general.sponsorBlockCategories,
                    appAutoUpdateCheck = this[Keys.APP_AUTO_UPDATE_CHECK]
                        ?: d.general.appAutoUpdateCheck
                ),
                directory = DirectorySettings(
                    directoryUri = this[Keys.DIRECTORY_URI],
                    filenameTemplate = this[Keys.FILENAME_TEMPLATE] ?: d.directory.filenameTemplate,
                    subfolderPerSite = this[Keys.SUBFOLDER_PER_SITE] ?: d.directory.subfolderPerSite,
                    videoDirectoryUri = this[Keys.VIDEO_DIRECTORY_URI],
                    audioDirectoryUri = this[Keys.AUDIO_DIRECTORY_URI],
                    commandDirectoryUri = this[Keys.COMMAND_DIRECTORY_URI],
                    usePrivateDirectory = this[Keys.USE_PRIVATE_DIRECTORY]
                        ?: d.directory.usePrivateDirectory,
                    subdirectoryMode = SubdirectoryMode.fromName(
                        this[Keys.SUBDIRECTORY_MODE], d.directory.subdirectoryMode
                    ),
                    restrictFilenames = this[Keys.RESTRICT_FILENAMES]
                        ?: d.directory.restrictFilenames
                ),
                format = FormatSettings(
                    defaultMode = DownloadMode.fromName(this[Keys.DEFAULT_MODE], d.format.defaultMode),
                    audioFormat = AudioFormat.fromName(this[Keys.AUDIO_FORMAT], d.format.audioFormat),
                    audioQuality = QualitySelection.decode(this[Keys.AUDIO_QUALITY]),
                    videoContainer = VideoContainer.fromName(this[Keys.VIDEO_CONTAINER], d.format.videoContainer),
                    videoQuality = QualitySelection.decode(this[Keys.VIDEO_QUALITY]),
                    downloadPlaylist = this[Keys.PLAYLIST] ?: d.format.downloadPlaylist,
                    downloadSubtitles = this[Keys.SUBTITLES] ?: d.format.downloadSubtitles,
                    embedSubtitles = this[Keys.EMBED_SUBTITLES] ?: d.format.embedSubtitles,
                    subtitleLanguages = this[Keys.SUBTITLE_LANGS] ?: d.format.subtitleLanguages,
                    writeThumbnail = this[Keys.WRITE_THUMBNAIL] ?: d.format.writeThumbnail,
                    // One-time migration (22 Dec 2026 order): thumbnail and
                    // metadata embedding default OFF. Older builds wrote
                    // true even when never chosen, so pre-migration values
                    // become false once; turning them on afterwards is
                    // stored with the flag and respected.
                    embedThumbnail = if (this[Keys.EMBED_DEFAULTS_OFF_MIGRATED] == true) {
                        this[Keys.EMBED_THUMBNAIL] ?: d.format.embedThumbnail
                    } else false,
                    embedMetadata = if (this[Keys.EMBED_DEFAULTS_OFF_MIGRATED] == true) {
                        this[Keys.EMBED_METADATA] ?: d.format.embedMetadata
                    } else false,
                    convertToMp3 = this[Keys.CONVERT_TO_MP3] ?: d.format.convertToMp3,
                    cropArtwork = this[Keys.CROP_ARTWORK] ?: d.format.cropArtwork,
                    remuxMkv = this[Keys.REMUX_MKV] ?: d.format.remuxMkv,
                    formatSorting = this[Keys.FORMAT_SORTING] ?: d.format.formatSorting,
                    clipStart = this[Keys.CLIP_START] ?: d.format.clipStart,
                    clipEnd = this[Keys.CLIP_END] ?: d.format.clipEnd,
                    mergeMultipleAudio = this[Keys.MERGE_MULTIPLE_AUDIO]
                        ?: d.format.mergeMultipleAudio
                ),
                network = NetworkSettings(
                    proxy = this[Keys.PROXY] ?: d.network.proxy,
                    rateLimitKbps = this[Keys.RATE_LIMIT] ?: d.network.rateLimitKbps,
                    concurrentFragments = this[Keys.FRAGMENTS] ?: d.network.concurrentFragments,
                    retries = this[Keys.RETRIES] ?: d.network.retries,
                    socketTimeoutSeconds = this[Keys.SOCKET_TIMEOUT] ?: d.network.socketTimeoutSeconds,
                    wifiOnly = this[Keys.WIFI_ONLY] ?: d.network.wifiOnly,
                    forceIpv4 = this[Keys.FORCE_IPV4] ?: d.network.forceIpv4,
                    cookiesFilePath = this[Keys.COOKIES_FILE_PATH],
                    cookiesFileName = this[Keys.COOKIES_FILE_NAME],
                    useAria2 = this[Keys.USE_ARIA2] ?: d.network.useAria2,
                    shareStatistics = this[Keys.SHARE_STATISTICS] ?: d.network.shareStatistics
                ),
                lookAndFeel = LookAndFeelSettings(
                    language = AppLanguage.fromTag(this[Keys.LANGUAGE], d.lookAndFeel.language),
                    themeMode = this[Keys.THEME].toEnum(d.lookAndFeel.themeMode),
                    dynamicColor = this[Keys.DYNAMIC_COLOR] ?: d.lookAndFeel.dynamicColor,
                    pureBlackDark = this[Keys.PURE_BLACK] ?: d.lookAndFeel.pureBlackDark,
                    colorPalette = ColorPalette.fromName(
                        this[Keys.COLOR_PALETTE], d.lookAndFeel.colorPalette
                    )
                ),
                interfaceSettings = InterfaceSettings(
                    clipboardDetection = this[Keys.CLIPBOARD] ?: d.interfaceSettings.clipboardDetection,
                    quickDownload = this[Keys.QUICK_DOWNLOAD] ?: d.interfaceSettings.quickDownload,
                    showThumbnails = this[Keys.SHOW_THUMBNAILS] ?: d.interfaceSettings.showThumbnails,
                    hapticFeedback = this[Keys.HAPTICS] ?: d.interfaceSettings.hapticFeedback,
                    confirmBeforeDelete = this[Keys.CONFIRM_DELETE] ?: d.interfaceSettings.confirmBeforeDelete,
                    defaultQualityBehaviour = QualityBehaviour.fromName(
                        this[Keys.QUALITY_BEHAVIOUR], d.interfaceSettings.defaultQualityBehaviour
                    ),
                    savedSheetAudioQuality = QualitySelection.decode(this[Keys.SAVED_AUDIO_QUALITY]),
                    savedSheetVideoQuality = QualitySelection.decode(this[Keys.SAVED_VIDEO_QUALITY]),
                    savedSheetAudioFormat = this[Keys.SAVED_AUDIO_FORMAT]
                        ?.let { name -> AudioFormat.values().firstOrNull { it.name == name } },
                    savedSheetVideoContainer = this[Keys.SAVED_VIDEO_CONTAINER]
                        ?.let { name -> VideoContainer.values().firstOrNull { it.name == name } }
                ),
                command = CommandSettings(
                    templates = decodeTemplates(this[Keys.COMMAND_TEMPLATES]),
                    selectedTemplateId = this[Keys.COMMAND_SELECTED],
                    shortcuts = decodeShortcuts(this[Keys.COMMAND_SHORTCUTS])
                        ?: d.command.shortcuts
                )
            ).sanitized()
        }

        fun MutablePreferences.write(s: AppSettings) {
            this[Keys.YTDLP_AUTO_UPDATE] = s.general.ytDlpAutoUpdate
            this[Keys.YTDLP_CHANNEL] = s.general.ytDlpChannel.name
            this[Keys.YTDLP_CHANNEL_MIGRATED] = true
            this[Keys.YTDLP_LAST_CHECK] = s.general.lastYtDlpUpdateCheckMillis
            this[Keys.NOTIFICATIONS] = s.general.notificationsEnabled
            this[Keys.MAX_CONCURRENT] = s.general.maxConcurrentDownloads
            this[Keys.CONFIGURE_BEFORE_DOWNLOAD] = s.general.configureBeforeDownload
            this[Keys.DETAILED_OUTPUT] = s.general.detailedOutput
            this[Keys.INCOGNITO] = s.general.incognito
            this[Keys.DISABLE_PREVIEW] = s.general.disablePreview
            this[Keys.DOWNLOAD_ARCHIVE] = s.general.downloadArchive
            this[Keys.SPONSORBLOCK_MODE] = s.general.sponsorBlockMode.name
            this[Keys.SPONSORBLOCK_CATEGORIES] = s.general.sponsorBlockCategories
            this[Keys.APP_AUTO_UPDATE_CHECK] = s.general.appAutoUpdateCheck

            val dir = s.directory.directoryUri
            if (dir != null) this[Keys.DIRECTORY_URI] = dir else remove(Keys.DIRECTORY_URI)
            this[Keys.FILENAME_TEMPLATE] = s.directory.filenameTemplate
            this[Keys.SUBFOLDER_PER_SITE] = s.directory.subfolderPerSite
            val videoDir = s.directory.videoDirectoryUri
            if (videoDir != null) this[Keys.VIDEO_DIRECTORY_URI] = videoDir
            else remove(Keys.VIDEO_DIRECTORY_URI)
            val audioDir = s.directory.audioDirectoryUri
            if (audioDir != null) this[Keys.AUDIO_DIRECTORY_URI] = audioDir
            else remove(Keys.AUDIO_DIRECTORY_URI)
            val commandDir = s.directory.commandDirectoryUri
            if (commandDir != null) this[Keys.COMMAND_DIRECTORY_URI] = commandDir
            else remove(Keys.COMMAND_DIRECTORY_URI)
            this[Keys.USE_PRIVATE_DIRECTORY] = s.directory.usePrivateDirectory
            this[Keys.SUBDIRECTORY_MODE] = s.directory.subdirectoryMode.name
            this[Keys.RESTRICT_FILENAMES] = s.directory.restrictFilenames

            this[Keys.DEFAULT_MODE] = s.format.defaultMode.name
            this[Keys.AUDIO_FORMAT] = s.format.audioFormat.name
            this[Keys.AUDIO_QUALITY] = s.format.audioQuality.encode()
            this[Keys.VIDEO_CONTAINER] = s.format.videoContainer.name
            this[Keys.VIDEO_QUALITY] = s.format.videoQuality.encode()
            this[Keys.PLAYLIST] = s.format.downloadPlaylist
            this[Keys.SUBTITLES] = s.format.downloadSubtitles
            this[Keys.EMBED_SUBTITLES] = s.format.embedSubtitles
            this[Keys.SUBTITLE_LANGS] = s.format.subtitleLanguages
            this[Keys.WRITE_THUMBNAIL] = s.format.writeThumbnail
            this[Keys.EMBED_THUMBNAIL] = s.format.embedThumbnail
            this[Keys.EMBED_METADATA] = s.format.embedMetadata
            this[Keys.EMBED_DEFAULTS_OFF_MIGRATED] = true
            this[Keys.CONVERT_TO_MP3] = s.format.convertToMp3
            this[Keys.CROP_ARTWORK] = s.format.cropArtwork
            this[Keys.REMUX_MKV] = s.format.remuxMkv
            this[Keys.FORMAT_SORTING] = s.format.formatSorting
            this[Keys.CLIP_START] = s.format.clipStart
            this[Keys.CLIP_END] = s.format.clipEnd
            this[Keys.MERGE_MULTIPLE_AUDIO] = s.format.mergeMultipleAudio

            this[Keys.PROXY] = s.network.proxy
            this[Keys.RATE_LIMIT] = s.network.rateLimitKbps
            this[Keys.FRAGMENTS] = s.network.concurrentFragments
            this[Keys.RETRIES] = s.network.retries
            this[Keys.SOCKET_TIMEOUT] = s.network.socketTimeoutSeconds
            this[Keys.WIFI_ONLY] = s.network.wifiOnly
            this[Keys.FORCE_IPV4] = s.network.forceIpv4
            val cookiesPath = s.network.cookiesFilePath
            if (cookiesPath != null) this[Keys.COOKIES_FILE_PATH] = cookiesPath else remove(Keys.COOKIES_FILE_PATH)
            val cookiesName = s.network.cookiesFileName
            if (cookiesName != null) this[Keys.COOKIES_FILE_NAME] = cookiesName else remove(Keys.COOKIES_FILE_NAME)
            this[Keys.USE_ARIA2] = s.network.useAria2
            this[Keys.SHARE_STATISTICS] = s.network.shareStatistics

            this[Keys.LANGUAGE] = s.lookAndFeel.language.tag
            this[Keys.THEME] = s.lookAndFeel.themeMode.name
            this[Keys.DYNAMIC_COLOR] = s.lookAndFeel.dynamicColor
            this[Keys.PURE_BLACK] = s.lookAndFeel.pureBlackDark
            this[Keys.COLOR_PALETTE] = s.lookAndFeel.colorPalette.name

            this[Keys.CLIPBOARD] = s.interfaceSettings.clipboardDetection
            this[Keys.QUICK_DOWNLOAD] = s.interfaceSettings.quickDownload
            this[Keys.SHOW_THUMBNAILS] = s.interfaceSettings.showThumbnails
            this[Keys.HAPTICS] = s.interfaceSettings.hapticFeedback
            this[Keys.CONFIRM_DELETE] = s.interfaceSettings.confirmBeforeDelete
            this[Keys.QUALITY_BEHAVIOUR] = s.interfaceSettings.defaultQualityBehaviour.name
            this[Keys.SAVED_AUDIO_QUALITY] = s.interfaceSettings.savedSheetAudioQuality.encode()
            this[Keys.SAVED_VIDEO_QUALITY] = s.interfaceSettings.savedSheetVideoQuality.encode()
            val savedAudioFormat = s.interfaceSettings.savedSheetAudioFormat
            if (savedAudioFormat != null) this[Keys.SAVED_AUDIO_FORMAT] = savedAudioFormat.name
            else remove(Keys.SAVED_AUDIO_FORMAT)
            val savedVideoContainer = s.interfaceSettings.savedSheetVideoContainer
            if (savedVideoContainer != null) this[Keys.SAVED_VIDEO_CONTAINER] = savedVideoContainer.name
            else remove(Keys.SAVED_VIDEO_CONTAINER)

            this[Keys.COMMAND_TEMPLATES] = encodeTemplates(s.command.templates)
            val selected = s.command.selectedTemplateId
            if (selected != null) this[Keys.COMMAND_SELECTED] = selected
            else remove(Keys.COMMAND_SELECTED)
            this[Keys.COMMAND_SHORTCUTS] = JSONArray(s.command.shortcuts).toString()
        }

        // ---- Command templates / shortcuts as JSON ----

        private fun encodeTemplates(templates: List<CommandTemplate>): String {
            val arr = JSONArray()
            templates.forEach { t ->
                arr.put(
                    JSONObject()
                        .put("id", t.id)
                        .put("name", t.name)
                        .put("command", t.command)
                )
            }
            return arr.toString()
        }

        private fun decodeTemplates(json: String?): List<CommandTemplate> {
            if (json.isNullOrBlank()) return emptyList()
            return try {
                val arr = JSONArray(json)
                (0 until arr.length()).mapNotNull { i ->
                    val o = arr.optJSONObject(i) ?: return@mapNotNull null
                    val id = o.optString("id").trim()
                    val command = o.optString("command").trim()
                    if (id.isEmpty() || command.isEmpty()) null
                    else CommandTemplate(id, o.optString("name").trim(), command)
                }
            } catch (e: Exception) {
                emptyList()
            }
        }

        /** Null when nothing was ever stored, so the default shortcuts apply. */
        private fun decodeShortcuts(json: String?): List<String>? {
            if (json.isNullOrBlank()) return null
            return try {
                val arr = JSONArray(json)
                (0 until arr.length()).mapNotNull { i ->
                    arr.optString(i).trim().takeIf { it.isNotEmpty() }
                }
            } catch (e: Exception) {
                null
            }
        }
    }
}
