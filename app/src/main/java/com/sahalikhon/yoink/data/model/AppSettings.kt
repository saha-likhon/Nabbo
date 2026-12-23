package com.sahalikhon.yoink.data.model

import com.sahalikhon.yoink.BuildConfig

import com.sahalikhon.yoink.util.OutputTemplate

enum class AppLanguage(val tag: String) {
    /** Follow the device language: applying it clears the per-app locale override. */
    SYSTEM("system"),
    ENGLISH("en"),
    BENGALI("bn");

    companion object {
        fun fromTag(tag: String?, default: AppLanguage = ENGLISH): AppLanguage =
            values().firstOrNull { it.tag.equals(tag, ignoreCase = true) || it.name == tag } ?: default
    }
}

enum class ThemeMode { SYSTEM, LIGHT, DARK }

enum class YtDlpChannel { STABLE, NIGHTLY, MASTER }

/** SponsorBlock handling for segments yt-dlp can look up. */
enum class SponsorBlockMode {
    OFF, REMOVE, MARK;

    companion object {
        fun fromName(name: String?, default: SponsorBlockMode = OFF): SponsorBlockMode =
            values().firstOrNull { it.name == name } ?: default
    }
}

/** Extra folder level created inside the download folder, named from video metadata. */
enum class SubdirectoryMode {
    NONE, UPLOADER, PLAYLIST, SITE;

    companion object {
        fun fromName(name: String?, default: SubdirectoryMode = NONE): SubdirectoryMode =
            values().firstOrNull { it.name == name } ?: default
    }
}

/** Accent palette for the app theme. GOLD is the original Yoink identity. */
enum class ColorPalette {
    GOLD, TEAL, VIOLET, CORAL, BLUE;

    companion object {
        fun fromName(name: String?, default: ColorPalette = GOLD): ColorPalette =
            values().firstOrNull { it.name == name } ?: default
    }
}

/** What tapping download does about quality choice. */
enum class QualityBehaviour {
    AUTO, ASK_EACH_TIME, SAVED_CUSTOM;

    companion object {
        fun fromName(name: String?, default: QualityBehaviour = AUTO): QualityBehaviour =
            values().firstOrNull { it.name == name } ?: default
    }
}

/** Valid ranges, shared by the settings UI sliders and [AppSettings.sanitized]. */
object SettingsLimits {
    val CONCURRENT_DOWNLOADS = 1..5
    val CONCURRENT_FRAGMENTS = 1..16
    val RETRIES = 0..50
    val SOCKET_TIMEOUT_SECONDS = 5..300
    const val MAX_RATE_LIMIT_KBPS = 1_000_000
}

data class GeneralSettings(
    // F-Droid build: executable downloads need explicit user consent, so
    // auto-update defaults OFF there (the switch asks first). Generic: ON.
    val ytDlpAutoUpdate: Boolean = !BuildConfig.FDROID,
    // Nightly is the default: YouTube extractor fixes land there first and
    // stable can lag behind a breaking YouTube change.
    val ytDlpChannel: YtDlpChannel = YtDlpChannel.NIGHTLY,
    val lastYtDlpUpdateCheckMillis: Long = 0L,
    val notificationsEnabled: Boolean = true,
    val maxConcurrentDownloads: Int = 2,
    /** Show the configure sheet before a download starts instead of starting at once. */
    val configureBeforeDownload: Boolean = true,
    /** Verbose yt-dlp output (-v) with the log tail kept for the queue. */
    val detailedOutput: Boolean = false,
    /** Completed downloads are not kept in history. */
    val incognito: Boolean = false,
    /** Do not fetch/show link previews before downloading. */
    val disablePreview: Boolean = false,
    /** Keep a yt-dlp download archive so already-downloaded items are skipped. */
    val downloadArchive: Boolean = false,
    val sponsorBlockMode: SponsorBlockMode = SponsorBlockMode.OFF,
    val sponsorBlockCategories: String = "sponsor,intro,outro,selfpromo",
    /** Check for a newer Yoink release on start. */
    // F-Droid build: updates come from F-Droid, no GitHub release check.
    val appAutoUpdateCheck: Boolean = !BuildConfig.FDROID
)

data class DirectorySettings(
    /** SAF tree URI string chosen by the user. Null = not chosen yet. */
    val directoryUri: String? = null,
    val filenameTemplate: String = OutputTemplate.DEFAULT,
    val subfolderPerSite: Boolean = false,
    /** Per-mode SAF tree URIs; null falls back to [directoryUri]. */
    val videoDirectoryUri: String? = null,
    val audioDirectoryUri: String? = null,
    val commandDirectoryUri: String? = null,
    /** Save into the app-private external files Download/Yoink folder, no MediaStore publish. */
    val usePrivateDirectory: Boolean = false,
    val subdirectoryMode: SubdirectoryMode = SubdirectoryMode.NONE,
    /** yt-dlp --restrict-filenames: ASCII-only file names. */
    val restrictFilenames: Boolean = false
) {
    /** Effective subdirectory mode; the legacy per-site toggle still means SITE. */
    val effectiveSubdirectoryMode: SubdirectoryMode
        get() = if (subdirectoryMode == SubdirectoryMode.NONE && subfolderPerSite) {
            SubdirectoryMode.SITE
        } else {
            subdirectoryMode
        }
}

data class FormatSettings(
    val defaultMode: DownloadMode = DownloadMode.VIDEO,
    val audioFormat: AudioFormat = AudioFormat.M4A,
    val audioQuality: QualitySelection = QualitySelection.Auto,
    val videoContainer: VideoContainer = VideoContainer.MP4,
    val videoQuality: QualitySelection = QualitySelection.Auto,
    val downloadPlaylist: Boolean = false,
    val downloadSubtitles: Boolean = false,
    val embedSubtitles: Boolean = false,
    val subtitleLanguages: String = "en",
    val writeThumbnail: Boolean = false,
    val embedThumbnail: Boolean = false,
    val embedMetadata: Boolean = false,
    /** Audio downloads are converted to MP3 regardless of [audioFormat]. */
    val convertToMp3: Boolean = false,
    /** Centre-crop embedded artwork to a square (audio + embed thumbnail only). */
    val cropArtwork: Boolean = false,
    /** Remux finished video files into an MKV container. */
    val remuxMkv: Boolean = false,
    /** yt-dlp format sort spec (-S). Empty = yt-dlp default ordering. */
    val formatSorting: String = "",
    /** Clip range for --download-sections, e.g. "0:30" to "1:45". Both must be set. */
    val clipStart: String = "",
    val clipEnd: String = "",
    /** Merge every available audio language into the video file. */
    val mergeMultipleAudio: Boolean = false
)

data class NetworkSettings(
    /** Empty = no proxy. Example: socks5://127.0.0.1:1080 */
    val proxy: String = "",
    /** 0 = unlimited. */
    val rateLimitKbps: Int = 0,
    val concurrentFragments: Int = 16,
    val retries: Int = 10,
    val socketTimeoutSeconds: Int = 30,
    val wifiOnly: Boolean = false,
    val forceIpv4: Boolean = false,
    /** App-private copy of the user-imported Netscape cookies.txt, if any. */
    val cookiesFilePath: String? = null,
    val cookiesFileName: String? = null,
    /**
     * Use aria2c as yt-dlp's external downloader for faster downloads. The
     * APK carries only a tiny launcher; the ~5 MB aria2c pack downloads once
     * in the background from Nabbo's GitHub release (checksum-verified,
     * disclosed in Network settings). Until it is ready, or if it fails,
     * downloads use yt-dlp's built-in downloader.
     */
    // F-Droid build: default OFF; turning it on asks for explicit consent
    // before the pack is downloaded. Generic build: ON as before.
    val useAria2: Boolean = !BuildConfig.FDROID,
    /** Share anonymous download statistics (Network settings switch, default on). */
    // F-Droid build has no statistics sender compiled in; default OFF and
    // the switch is hidden. Generic build: ON as before.
    val shareStatistics: Boolean = !BuildConfig.FDROID
)

data class LookAndFeelSettings(
    val language: AppLanguage = AppLanguage.ENGLISH,
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    /** Off by default so the white/gold identity is kept. */
    val dynamicColor: Boolean = false,
    val pureBlackDark: Boolean = false,
    val colorPalette: ColorPalette = ColorPalette.GOLD
)

data class InterfaceSettings(
    val clipboardDetection: Boolean = true,
    val quickDownload: Boolean = false,
    val showThumbnails: Boolean = true,
    val hapticFeedback: Boolean = true,
    val confirmBeforeDelete: Boolean = true,
    val defaultQualityBehaviour: QualityBehaviour = QualityBehaviour.AUTO,
    /** Last custom quality/format picked in the download sheet (SAVED_CUSTOM preselects these). */
    val savedSheetAudioQuality: QualitySelection = QualitySelection.Auto,
    val savedSheetVideoQuality: QualitySelection = QualitySelection.Auto,
    val savedSheetAudioFormat: AudioFormat? = null,
    val savedSheetVideoContainer: VideoContainer? = null
)

/** One saved custom-command preset for [DownloadMode.COMMAND]. */
data class CommandTemplate(
    val id: String,
    val name: String,
    val command: String
)

data class CommandSettings(
    val templates: List<CommandTemplate> = emptyList(),
    val selectedTemplateId: String? = null,
    /** Quick-insert argument chips offered by the command editor. */
    val shortcuts: List<String> = listOf("--extract-audio", "--write-subs", "--embed-thumbnail")
) {
    val selectedTemplate: CommandTemplate?
        get() = templates.firstOrNull { it.id == selectedTemplateId }
}

data class AppSettings(
    val general: GeneralSettings = GeneralSettings(),
    val directory: DirectorySettings = DirectorySettings(),
    val format: FormatSettings = FormatSettings(),
    val network: NetworkSettings = NetworkSettings(),
    val lookAndFeel: LookAndFeelSettings = LookAndFeelSettings(),
    val interfaceSettings: InterfaceSettings = InterfaceSettings(),
    val command: CommandSettings = CommandSettings()
) {
    /** Clamps every numeric value and normalises text so stored garbage can never reach the engine. */
    fun sanitized(): AppSettings = copy(
        general = general.copy(
            maxConcurrentDownloads = general.maxConcurrentDownloads.coerceIn(SettingsLimits.CONCURRENT_DOWNLOADS),
            lastYtDlpUpdateCheckMillis = general.lastYtDlpUpdateCheckMillis.coerceAtLeast(0L),
            sponsorBlockCategories = general.sponsorBlockCategories
                .lowercase()
                .filter { it in 'a'..'z' || it == '_' || it == ',' }
                .replace(Regex(",+"), ",")
                .trim(',')
                .take(200)
        ),
        directory = directory.copy(
            directoryUri = directory.directoryUri?.trim()?.takeIf { it.isNotEmpty() },
            filenameTemplate = OutputTemplate.normalize(directory.filenameTemplate),
            videoDirectoryUri = directory.videoDirectoryUri?.trim()?.takeIf { it.isNotEmpty() },
            audioDirectoryUri = directory.audioDirectoryUri?.trim()?.takeIf { it.isNotEmpty() },
            commandDirectoryUri = directory.commandDirectoryUri?.trim()?.takeIf { it.isNotEmpty() }
        ),
        format = format.copy(
            subtitleLanguages = format.subtitleLanguages.trim().ifEmpty { "en" },
            formatSorting = format.formatSorting
                .filter { !it.isISOControl() }
                .trim()
                .take(200),
            clipStart = format.clipStart.filter { it.isDigit() || it in ":.-" }.take(20),
            clipEnd = format.clipEnd.filter { it.isDigit() || it in ":.-" }.take(20)
        ),
        network = network.copy(
            proxy = network.proxy.trim(),
            rateLimitKbps = network.rateLimitKbps.coerceIn(0, SettingsLimits.MAX_RATE_LIMIT_KBPS),
            concurrentFragments = network.concurrentFragments.coerceIn(SettingsLimits.CONCURRENT_FRAGMENTS),
            retries = network.retries.coerceIn(SettingsLimits.RETRIES),
            socketTimeoutSeconds = network.socketTimeoutSeconds.coerceIn(SettingsLimits.SOCKET_TIMEOUT_SECONDS),
            cookiesFilePath = network.cookiesFilePath?.trim()?.takeIf { it.isNotEmpty() },
            cookiesFileName = network.cookiesFileName?.trim()?.takeIf { it.isNotEmpty() }
        ),
        command = command.copy(
            templates = command.templates
                .map {
                    it.copy(
                        id = it.id.trim().take(100),
                        name = it.name.trim().take(100),
                        command = it.command.trim().take(2000)
                    )
                }
                .filter { it.id.isNotEmpty() && it.command.isNotEmpty() }
                .distinctBy { it.id }
                .take(50),
            selectedTemplateId = command.selectedTemplateId?.trim()?.takeIf { id ->
                id.isNotEmpty() && command.templates.any { it.id.trim() == id }
            },
            shortcuts = command.shortcuts
                .map { it.trim().take(200) }
                .filter { it.isNotEmpty() }
                .distinct()
                .take(50)
        )
    )

    companion object {
        val DEFAULT = AppSettings()
    }
}
