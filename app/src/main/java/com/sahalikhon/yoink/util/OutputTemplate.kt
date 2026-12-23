package com.sahalikhon.yoink.util

import com.sahalikhon.yoink.data.model.VideoInfo
import java.util.Locale

/**
 * yt-dlp style output templates ("%(title).200B.%(ext)s"). The engine passes the template to yt-dlp
 * as-is; [render] mirrors it locally for the settings preview and for file name guesses.
 */
object OutputTemplate {

    const val DEFAULT = "%(title).200B.%(ext)s"
    private const val MAX_TEMPLATE_LENGTH = 200

    val PRESETS: List<String> = listOf(
        DEFAULT,
        "%(title).150B [%(id)s].%(ext)s",
        "%(uploader).60B - %(title).140B.%(ext)s",
        "%(upload_date)s - %(title).160B.%(ext)s",
        "%(playlist_index)02d - %(title).160B.%(ext)s"
    )

    enum class Validation { OK, EMPTY, PATH_SEPARATOR, MISSING_EXTENSION, TOO_LONG }

    private val TOKEN = Regex("""%%|%\(([A-Za-z0-9_]+)\)([-0#+ ]*\d*)(?:\.(\d+))?([A-Za-z])""")

    private val SAMPLE: Map<String, Any?> = mapOf(
        "title" to "Sample Video Title",
        "id" to "dQw4w9WgXcQ",
        "uploader" to "Sample Channel",
        "channel" to "Sample Channel",
        "upload_date" to "20260115",
        "playlist_index" to 3,
        "extractor" to "Youtube",
        "duration" to 213,
        "ext" to "mp4"
    )

    fun validate(template: String?): Validation {
        val t = template?.trim().orEmpty()
        return when {
            t.isEmpty() -> Validation.EMPTY
            t.length > MAX_TEMPLATE_LENGTH -> Validation.TOO_LONG
            '/' in t || '\\' in t -> Validation.PATH_SEPARATOR
            "%(ext)s" !in t -> Validation.MISSING_EXTENSION
            else -> Validation.OK
        }
    }

    /** The trimmed template when valid, otherwise [DEFAULT]. */
    fun normalize(template: String?): String {
        val t = template?.trim().orEmpty()
        return if (validate(t) == Validation.OK) t else DEFAULT
    }

    fun preview(template: String): String = render(template, SAMPLE)

    fun fieldsFor(info: VideoInfo, ext: String, playlistIndex: Int? = null): Map<String, Any?> = mapOf(
        "title" to info.title,
        "id" to info.id,
        "uploader" to info.uploader,
        "channel" to info.uploader,
        "upload_date" to info.uploadDate,
        "playlist_index" to playlistIndex,
        "extractor" to info.extractor,
        "duration" to info.durationSeconds,
        "ext" to ext
    )

    /** Missing fields render as "NA" like yt-dlp. The result is a safe single file name. */
    fun render(template: String, fields: Map<String, Any?>): String {
        val out = TOKEN.replace(template) { m ->
            if (m.value == "%%") return@replace "%"
            val name = m.groupValues[1]
            val flags = m.groupValues[2]
            val precision = m.groups[3]?.value?.toIntOrNull()
            val type = m.groupValues[4]
            val raw = fields[name]
            val text = when {
                raw == null -> "NA"
                type == "d" -> formatInteger(raw, flags)
                else -> {
                    val s = raw.toString()
                    when {
                        precision == null -> s
                        type == "B" -> FileNameSanitizer.truncateUtf8(s, precision)
                        else -> truncateChars(s, precision)
                    }
                }
            }
            FileNameSanitizer.sanitizePart(text)
        }
        return FileNameSanitizer.sanitizeFileName(out)
    }

    private fun formatInteger(raw: Any, flags: String): String {
        val n = (raw as? Number)?.toLong() ?: raw.toString().toLongOrNull() ?: return raw.toString()
        return try {
            String.format(Locale.ROOT, "%$flags" + "d", n)
        } catch (e: Exception) {
            n.toString()
        }
    }

    private fun truncateChars(s: String, max: Int): String {
        if (max <= 0) return ""
        if (s.codePointCount(0, s.length) <= max) return s
        return s.substring(0, s.offsetByCodePoints(0, max))
    }
}
