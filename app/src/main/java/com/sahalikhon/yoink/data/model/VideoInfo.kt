package com.sahalikhon.yoink.data.model

import org.json.JSONObject

data class PlaylistEntry(
    val index: Int,
    val id: String?,
    val title: String?,
    val url: String?,
    val durationSeconds: Long?,
    val thumbnailUrl: String?
)

/** Parsed result of `yt-dlp -J` (single item or playlist). */
data class VideoInfo(
    val id: String,
    val title: String,
    val uploader: String?,
    val durationSeconds: Long?,
    val thumbnailUrl: String?,
    val webpageUrl: String,
    val extractor: String?,
    /** yt-dlp format: YYYYMMDD. */
    val uploadDate: String?,
    val isPlaylist: Boolean,
    val playlistCount: Int?,
    val formats: List<MediaFormat>,
    val entries: List<PlaylistEntry>,
    val subtitleLanguages: List<String> = emptyList(),
    val autoCaptionLanguages: List<String> = emptyList(),
    val isLive: Boolean = false
) {
    private val usable: List<MediaFormat> get() = formats.filterNot { it.isStoryboard }
    val videoFormats: List<MediaFormat> get() = usable.filter { it.hasVideo }
    val audioFormats: List<MediaFormat> get() = usable.filter { it.isAudioOnly }

    /** Distinct video heights, highest first. */
    val availableHeights: List<Int>
        get() = videoFormats.mapNotNull { it.height?.takeIf { h -> h > 0 } }.distinct().sortedDescending()

    companion object {
        fun fromJson(json: String, fallbackUrl: String): VideoInfo? =
            try {
                fromJson(JSONObject(json), fallbackUrl)
            } catch (e: Exception) {
                null
            }

        fun fromJson(o: JSONObject, fallbackUrl: String): VideoInfo? {
            val entriesArray = o.optJSONArray("entries")
            val isPlaylist = o.stringOrNull("_type") == "playlist" || entriesArray != null
            val entries = ArrayList<PlaylistEntry>()
            if (entriesArray != null) {
                for (i in 0 until entriesArray.length()) {
                    val e = entriesArray.optJSONObject(i) ?: continue
                    entries.add(
                        PlaylistEntry(
                            index = i + 1,
                            id = e.stringOrNull("id"),
                            title = e.stringOrNull("title"),
                            url = e.stringOrNull("url") ?: e.stringOrNull("webpage_url"),
                            durationSeconds = e.longOrNull("duration"),
                            thumbnailUrl = e.stringOrNull("thumbnail") ?: lastThumbnail(e)
                        )
                    )
                }
            }
            val id = o.stringOrNull("id") ?: if (isPlaylist) "playlist" else return null
            val title = o.stringOrNull("title") ?: o.stringOrNull("fulltitle") ?: id
            return VideoInfo(
                id = id,
                title = title,
                uploader = o.stringOrNull("uploader") ?: o.stringOrNull("channel") ?: o.stringOrNull("uploader_id"),
                durationSeconds = o.longOrNull("duration"),
                thumbnailUrl = o.stringOrNull("thumbnail") ?: lastThumbnail(o) ?: entries.firstNotNullOfOrNull { it.thumbnailUrl },
                webpageUrl = o.stringOrNull("webpage_url") ?: o.stringOrNull("original_url") ?: fallbackUrl,
                extractor = o.stringOrNull("extractor_key") ?: o.stringOrNull("extractor"),
                uploadDate = o.stringOrNull("upload_date"),
                isPlaylist = isPlaylist,
                playlistCount = o.intOrNull("playlist_count") ?: if (isPlaylist) entries.size else null,
                formats = o.optJSONArray("formats").mapObjects { MediaFormat.fromJson(it) },
                entries = entries,
                subtitleLanguages = o.optJSONObject("subtitles")?.keys()?.asSequence()?.toList().orEmpty(),
                autoCaptionLanguages = o.optJSONObject("automatic_captions")?.keys()?.asSequence()?.toList().orEmpty()
            )
        }

        private fun lastThumbnail(o: JSONObject): String? {
            val arr = o.optJSONArray("thumbnails") ?: return null
            for (i in arr.length() - 1 downTo 0) {
                val url = arr.optJSONObject(i)?.stringOrNull("url")
                if (url != null) return url
            }
            return null
        }
    }
}
