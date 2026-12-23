package com.sahalikhon.yoink.data.model

/** Target audio format. [BEST] keeps the original stream without re-encoding. */
enum class AudioFormat(val ext: String?, val codecArg: String) {
    BEST(null, "best"),
    MP3("mp3", "mp3"),
    M4A("m4a", "m4a"),
    AAC("aac", "aac"),
    OPUS("opus", "opus"),
    FLAC("flac", "flac"),
    WAV("wav", "wav");

    val needsConversion: Boolean get() = this != BEST

    companion object {
        fun fromName(name: String?, default: AudioFormat = M4A): AudioFormat =
            values().firstOrNull { it.name == name } ?: default
    }
}

/** Target video container. [AUTO] lets yt-dlp pick whatever the streams merge into. */
enum class VideoContainer(val ext: String?) {
    AUTO(null),
    MP4("mp4"),
    MKV("mkv"),
    WEBM("webm");

    companion object {
        fun fromName(name: String?, default: VideoContainer = MP4): VideoContainer =
            values().firstOrNull { it.name == name } ?: default
    }
}

object QualityPresets {
    val VIDEO_HEIGHTS: List<Int> = listOf(144, 240, 360, 480, 720, 1080, 1440, 2160, 4320)
    val AUDIO_BITRATES_KBPS: List<Int> = listOf(64, 96, 128, 160, 192, 256, 320)
}

/**
 * Auto = best available. Custom = any combination of a height cap, an audio bitrate cap
 * or an explicit yt-dlp format id/selector (for example "137+bestaudio").
 * Persisted as a short string via [encode]/[decode].
 */
sealed interface QualitySelection {

    object Auto : QualitySelection {
        override fun toString(): String = "Auto"
    }

    data class Custom(
        val maxHeight: Int? = null,
        val audioBitrateKbps: Int? = null,
        val formatId: String? = null
    ) : QualitySelection {
        val isEmpty: Boolean
            get() = maxHeight == null && audioBitrateKbps == null && formatId.isNullOrBlank()
    }

    val isAuto: Boolean get() = this is Auto || (this is Custom && isEmpty)

    fun encode(): String = when (this) {
        is Auto -> AUTO_KEY
        is Custom -> if (isEmpty) {
            AUTO_KEY
        } else {
            buildString {
                append("custom")
                if (maxHeight != null) append(";h=").append(maxHeight)
                if (audioBitrateKbps != null) append(";abr=").append(audioBitrateKbps)
                if (!formatId.isNullOrBlank()) append(";f=").append(formatId.replace(";", ""))
            }
        }
    }

    /** yt-dlp `-f` selector for this quality in the given mode. Empty for [DownloadMode.COMMAND]. */
    fun formatSelector(mode: DownloadMode): String {
        if (mode == DownloadMode.COMMAND) return ""
        val c = this as? Custom
        if (c == null || c.isEmpty) {
            return if (mode == DownloadMode.AUDIO) "bestaudio/best" else "bv*+ba/b"
        }
        val id = c.formatId
        if (!id.isNullOrBlank()) return id
        return if (mode == DownloadMode.AUDIO) {
            val abr = c.audioBitrateKbps
            if (abr == null) "bestaudio/best" else "bestaudio[abr<=$abr]/bestaudio/best"
        } else {
            val h = c.maxHeight
            if (h == null) "bv*+ba/b" else "bv*[height<=$h]+ba/b[height<=$h]/bv*+ba/b"
        }
    }

    companion object {
        const val AUTO_KEY = "auto"

        fun custom(maxHeight: Int? = null, audioBitrateKbps: Int? = null, formatId: String? = null): QualitySelection {
            val c = Custom(
                maxHeight = maxHeight?.takeIf { it > 0 },
                audioBitrateKbps = audioBitrateKbps?.takeIf { it > 0 },
                formatId = formatId?.trim()?.takeIf { it.isNotEmpty() }
            )
            return if (c.isEmpty) Auto else c
        }

        fun decode(raw: String?): QualitySelection {
            if (raw.isNullOrBlank() || !raw.startsWith("custom")) return Auto
            var h: Int? = null
            var abr: Int? = null
            var f: String? = null
            for (part in raw.split(';').drop(1)) {
                val i = part.indexOf('=')
                if (i <= 0) continue
                val value = part.substring(i + 1)
                when (part.substring(0, i)) {
                    "h" -> h = value.toIntOrNull()
                    "abr" -> abr = value.toIntOrNull()
                    "f" -> f = value
                }
            }
            return custom(h, abr, f)
        }
    }
}
