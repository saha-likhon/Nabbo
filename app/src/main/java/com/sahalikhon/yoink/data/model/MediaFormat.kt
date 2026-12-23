package com.sahalikhon.yoink.data.model

import org.json.JSONObject

/** One entry of yt-dlp's `formats` array, normalised for the format picker. */
data class MediaFormat(
    val formatId: String,
    val ext: String?,
    val formatNote: String?,
    val resolution: String?,
    val width: Int?,
    val height: Int?,
    val fps: Int?,
    val vcodec: String?,
    val acodec: String?,
    val hasVideo: Boolean,
    val hasAudio: Boolean,
    val abrKbps: Int?,
    val vbrKbps: Int?,
    val tbrKbps: Int?,
    val fileSizeBytes: Long?,
    val fileSizeApproxBytes: Long?,
    val protocol: String?,
    val language: String?,
    val languagePreference: Double? = null
) {
    /**
     * Original-language rank for audio tracks: 2 = the video's original
     * language, 1 = YouTube's default track, 0 = a dubbed/other track.
     * yt-dlp marks the original with format_note "(original)" and
     * language_preference 10 (default track: "(default)" / 5). Suggested
     * audio must rank this first, or a Bengali video can preselect its
     * English dub (same codec/bitrate, list order wins).
     */
    val originalAudioRank: Int
        get() = when {
            formatNote?.contains("(original)", ignoreCase = true) == true ||
                (languagePreference ?: -1.0) >= 10.0 -> 2
            formatNote?.contains("(default)", ignoreCase = true) == true ||
                (languagePreference ?: -1.0) >= 5.0 -> 1
            else -> 0
        }

    val sizeBytes: Long? get() = fileSizeBytes ?: fileSizeApproxBytes
    val isStoryboard: Boolean get() = ext == "mhtml" || protocol == "mhtml" || (!hasVideo && !hasAudio)
    val isAudioOnly: Boolean get() = hasAudio && !hasVideo
    val isVideoOnly: Boolean get() = hasVideo && !hasAudio

    /** Short, non-localised label such as "1080p60" or "128 kbps". */
    val qualityLabel: String
        get() = when {
            hasVideo -> {
                val h = height
                val base = if (h != null && h > 0) "${h}p" else resolution ?: formatNote ?: formatId
                val f = fps
                if (f != null && f > 30) "$base$f" else base
            }
            hasAudio -> (abrKbps ?: tbrKbps)?.let { "$it kbps" } ?: formatNote ?: formatId
            else -> formatId
        }

    companion object {
        fun fromJson(o: JSONObject): MediaFormat? {
            val id = o.stringOrNull("format_id") ?: return null
            val rawV = o.stringOrNull("vcodec")
            val rawA = o.stringOrNull("acodec")
            val height = o.intOrNull("height")
            val abr = o.intOrNull("abr")
            val hasVideo = rawV?.let { !it.equals("none", true) } ?: ((height ?: 0) > 0)
            val hasAudio = rawA?.let { !it.equals("none", true) } ?: (abr != null || hasVideo)
            return MediaFormat(
                formatId = id,
                ext = o.stringOrNull("ext"),
                formatNote = o.stringOrNull("format_note"),
                resolution = o.stringOrNull("resolution"),
                width = o.intOrNull("width"),
                height = height,
                fps = o.intOrNull("fps"),
                vcodec = rawV?.takeUnless { it.equals("none", true) },
                acodec = rawA?.takeUnless { it.equals("none", true) },
                hasVideo = hasVideo,
                hasAudio = hasAudio,
                abrKbps = abr,
                vbrKbps = o.intOrNull("vbr"),
                tbrKbps = o.intOrNull("tbr"),
                fileSizeBytes = o.longOrNull("filesize"),
                fileSizeApproxBytes = o.longOrNull("filesize_approx"),
                protocol = o.stringOrNull("protocol"),
                language = o.stringOrNull("language"),
                languagePreference = o.doubleOrNull("language_preference")
            )
        }
    }
}
