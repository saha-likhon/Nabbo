package com.sahalikhon.yoink.data.model

import com.sahalikhon.yoink.util.OutputTemplate
import org.json.JSONObject

/** Everything needed to (re)run one download. Serialised into [com.sahalikhon.yoink.data.local.DownloadEntity.requestJson]. */
data class DownloadRequest(
    val url: String,
    val mode: DownloadMode = DownloadMode.VIDEO,
    val quality: QualitySelection = QualitySelection.Auto,
    val audioFormat: AudioFormat = AudioFormat.M4A,
    val videoContainer: VideoContainer = VideoContainer.MP4,
    val downloadPlaylist: Boolean = false,
    /** yt-dlp `--playlist-items` spec such as "1-3,7". Null = all items. */
    val playlistItems: String? = null,
    val downloadSubtitles: Boolean = false,
    val embedSubtitles: Boolean = false,
    val subtitleLanguages: String = "en",
    val writeThumbnail: Boolean = false,
    val embedThumbnail: Boolean = false,
    val embedMetadata: Boolean = false,
    /** Raw extra yt-dlp arguments, used by [DownloadMode.COMMAND]. */
    val customCommand: String? = null,
    val filenameTemplate: String = OutputTemplate.DEFAULT,
    /** SAF tree URI string. Null means the engine falls back to the app default folder. */
    val directoryUri: String? = null,
    val sponsorBlockMode: SponsorBlockMode = SponsorBlockMode.OFF,
    val sponsorBlockCategories: String = "sponsor,intro,outro,selfpromo",
    val downloadArchive: Boolean = false,
    val restrictFilenames: Boolean = false,
    val subdirectoryMode: SubdirectoryMode = SubdirectoryMode.NONE,
    val convertToMp3: Boolean = false,
    val cropArtwork: Boolean = false,
    val remuxMkv: Boolean = false,
    val formatSorting: String = "",
    val clipStart: String = "",
    val clipEnd: String = "",
    val mergeMultipleAudio: Boolean = false,
    val detailedOutput: Boolean = false,
    val incognito: Boolean = false,
    val usePrivateDirectory: Boolean = false,
    /** Epoch millis before which the queue must not start this job. Null = start now. */
    val scheduledAtMillis: Long? = null
) {
    val formatSelector: String get() = quality.formatSelector(mode)

    fun toJson(): String = JSONObject().apply {
        put("url", url)
        put("mode", mode.name)
        put("quality", quality.encode())
        put("audioFormat", audioFormat.name)
        put("videoContainer", videoContainer.name)
        put("downloadPlaylist", downloadPlaylist)
        put("playlistItems", playlistItems ?: JSONObject.NULL)
        put("downloadSubtitles", downloadSubtitles)
        put("embedSubtitles", embedSubtitles)
        put("subtitleLanguages", subtitleLanguages)
        put("writeThumbnail", writeThumbnail)
        put("embedThumbnail", embedThumbnail)
        put("embedMetadata", embedMetadata)
        put("customCommand", customCommand ?: JSONObject.NULL)
        put("filenameTemplate", filenameTemplate)
        put("directoryUri", directoryUri ?: JSONObject.NULL)
        put("sponsorBlockMode", sponsorBlockMode.name)
        put("sponsorBlockCategories", sponsorBlockCategories)
        put("downloadArchive", downloadArchive)
        put("restrictFilenames", restrictFilenames)
        put("subdirectoryMode", subdirectoryMode.name)
        put("convertToMp3", convertToMp3)
        put("cropArtwork", cropArtwork)
        put("remuxMkv", remuxMkv)
        put("formatSorting", formatSorting)
        put("clipStart", clipStart)
        put("clipEnd", clipEnd)
        put("mergeMultipleAudio", mergeMultipleAudio)
        put("detailedOutput", detailedOutput)
        put("incognito", incognito)
        put("usePrivateDirectory", usePrivateDirectory)
        put("scheduledAtMillis", scheduledAtMillis ?: JSONObject.NULL)
    }.toString()

    companion object {
        fun fromJson(json: String?): DownloadRequest? {
            if (json.isNullOrBlank()) return null
            return try {
                val o = JSONObject(json)
                val url = o.stringOrNull("url") ?: return null
                DownloadRequest(
                    url = url,
                    mode = DownloadMode.fromName(o.stringOrNull("mode")),
                    quality = QualitySelection.decode(o.stringOrNull("quality")),
                    audioFormat = AudioFormat.fromName(o.stringOrNull("audioFormat")),
                    videoContainer = VideoContainer.fromName(o.stringOrNull("videoContainer")),
                    downloadPlaylist = o.boolOr("downloadPlaylist", false),
                    playlistItems = o.stringOrNull("playlistItems"),
                    downloadSubtitles = o.boolOr("downloadSubtitles", false),
                    embedSubtitles = o.boolOr("embedSubtitles", false),
                    subtitleLanguages = o.stringOrNull("subtitleLanguages") ?: "en",
                    writeThumbnail = o.boolOr("writeThumbnail", false),
                    embedThumbnail = o.boolOr("embedThumbnail", false),
                    embedMetadata = o.boolOr("embedMetadata", false),
                    customCommand = o.stringOrNull("customCommand"),
                    filenameTemplate = OutputTemplate.normalize(o.stringOrNull("filenameTemplate")),
                    directoryUri = o.stringOrNull("directoryUri"),
                    sponsorBlockMode = SponsorBlockMode.fromName(o.stringOrNull("sponsorBlockMode")),
                    sponsorBlockCategories = o.stringOrNull("sponsorBlockCategories")
                        ?: "sponsor,intro,outro,selfpromo",
                    downloadArchive = o.boolOr("downloadArchive", false),
                    restrictFilenames = o.boolOr("restrictFilenames", false),
                    subdirectoryMode = SubdirectoryMode.fromName(o.stringOrNull("subdirectoryMode")),
                    convertToMp3 = o.boolOr("convertToMp3", false),
                    cropArtwork = o.boolOr("cropArtwork", false),
                    remuxMkv = o.boolOr("remuxMkv", false),
                    formatSorting = o.stringOrNull("formatSorting") ?: "",
                    clipStart = o.stringOrNull("clipStart") ?: "",
                    clipEnd = o.stringOrNull("clipEnd") ?: "",
                    mergeMultipleAudio = o.boolOr("mergeMultipleAudio", false),
                    detailedOutput = o.boolOr("detailedOutput", false),
                    incognito = o.boolOr("incognito", false),
                    usePrivateDirectory = o.boolOr("usePrivateDirectory", false),
                    scheduledAtMillis = o.longOrNull("scheduledAtMillis")?.takeIf { it > 0L }
                )
            } catch (e: Exception) {
                null
            }
        }

        /** Builds a request from the user's saved defaults. */
        fun fromSettings(
            url: String,
            settings: AppSettings,
            mode: DownloadMode = settings.format.defaultMode
        ): DownloadRequest {
            val f = settings.format
            val g = settings.general
            val d = settings.directory
            return DownloadRequest(
                url = url,
                mode = mode,
                quality = when (mode) {
                    DownloadMode.AUDIO -> f.audioQuality
                    DownloadMode.VIDEO -> f.videoQuality
                    DownloadMode.COMMAND -> QualitySelection.Auto
                },
                audioFormat = if (f.convertToMp3) AudioFormat.MP3 else f.audioFormat,
                videoContainer = f.videoContainer,
                downloadPlaylist = f.downloadPlaylist,
                downloadSubtitles = f.downloadSubtitles,
                embedSubtitles = f.embedSubtitles,
                subtitleLanguages = f.subtitleLanguages,
                writeThumbnail = f.writeThumbnail,
                embedThumbnail = f.embedThumbnail,
                embedMetadata = f.embedMetadata,
                // A command download with no command of its own runs the
                // selected saved template.
                customCommand = if (mode == DownloadMode.COMMAND) {
                    settings.command.selectedTemplate?.command
                } else {
                    null
                },
                filenameTemplate = OutputTemplate.normalize(d.filenameTemplate),
                directoryUri = when (mode) {
                    DownloadMode.VIDEO -> d.videoDirectoryUri
                    DownloadMode.AUDIO -> d.audioDirectoryUri
                    DownloadMode.COMMAND -> d.commandDirectoryUri
                } ?: d.directoryUri,
                sponsorBlockMode = g.sponsorBlockMode,
                sponsorBlockCategories = g.sponsorBlockCategories,
                downloadArchive = g.downloadArchive,
                restrictFilenames = d.restrictFilenames,
                subdirectoryMode = d.effectiveSubdirectoryMode,
                convertToMp3 = f.convertToMp3,
                cropArtwork = f.cropArtwork,
                remuxMkv = f.remuxMkv,
                formatSorting = f.formatSorting,
                clipStart = f.clipStart,
                clipEnd = f.clipEnd,
                mergeMultipleAudio = f.mergeMultipleAudio,
                detailedOutput = g.detailedOutput,
                incognito = g.incognito,
                usePrivateDirectory = d.usePrivateDirectory
            )
        }
    }
}
