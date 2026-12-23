package com.sahalikhon.yoink.util

import java.text.Normalizer

/** Makes names safe for Android storage, FAT/exFAT cards and desktop file managers. */
object FileNameSanitizer {

    const val MAX_NAME_BYTES = 200
    private const val FS_LIMIT_BYTES = 255

    private val ILLEGAL = Regex("""[\\/:*?"<>|\u0000-\u001F\u007F\u202A-\u202E\u2066-\u2069\u200E\u200F]""")
    private val WHITESPACE = Regex("""\s+""")
    private val RESERVED = setOf(
        "CON", "PRN", "AUX", "NUL",
        "COM1", "COM2", "COM3", "COM4", "COM5", "COM6", "COM7", "COM8", "COM9",
        "LPT1", "LPT2", "LPT3", "LPT4", "LPT5", "LPT6", "LPT7", "LPT8", "LPT9"
    )

    /** Sanitises plain text (no extension handling). */
    fun sanitize(name: String?, fallback: String = "download", maxBytes: Int = MAX_NAME_BYTES): String {
        var s = Normalizer.normalize(name.orEmpty(), Normalizer.Form.NFC)
        s = ILLEGAL.replace(s, "_")
        s = WHITESPACE.replace(s, " ").trim().trim('.', ' ')
        if (s.uppercase() in RESERVED) s = "_$s"
        s = truncateUtf8(s, maxBytes).trim().trim('.', ' ')
        return s.ifEmpty { fallback }
    }

    /** Like [sanitize] but keeps a short trailing ".ext" intact when truncating. */
    fun sanitizeFileName(name: String?, fallback: String = "download", maxBytes: Int = FS_LIMIT_BYTES): String {
        val (base, ext) = splitExtension(name.orEmpty())
        val extPart = ext?.let { "." + sanitize(it, "", 16).replace(" ", "") }.orEmpty()
        val room = (maxBytes - extPart.toByteArray(Charsets.UTF_8).size).coerceAtLeast(8)
        return sanitize(base, fallback, room) + extPart
    }

    /** One substituted template value: illegal characters replaced, whitespace collapsed, nothing else trimmed away. */
    fun sanitizePart(value: String): String =
        WHITESPACE.replace(ILLEGAL.replace(Normalizer.normalize(value, Normalizer.Form.NFC), "_"), " ").trim()

    fun splitExtension(name: String): Pair<String, String?> {
        val dot = name.lastIndexOf('.')
        if (dot <= 0 || dot == name.lastIndex) return name to null
        val ext = name.substring(dot + 1)
        if (ext.length > 10 || ext.any { it.isWhitespace() }) return name to null
        return name.substring(0, dot) to ext
    }

    fun withExtension(base: String, ext: String?): String =
        if (ext.isNullOrBlank()) base else "$base.${ext.trimStart('.')}"

    /** "name.ext", then "name (1).ext", "name (2).ext", ... until [exists] says the name is free. */
    fun uniqueName(base: String, ext: String?, exists: (String) -> Boolean): String {
        val first = withExtension(base, ext)
        if (!exists(first)) return first
        var i = 1
        while (i < 10_000) {
            val candidate = withExtension("$base ($i)", ext)
            if (!exists(candidate)) return candidate
            i++
        }
        return withExtension("$base (${System.currentTimeMillis()})", ext)
    }

    /** Cuts to at most [maxBytes] UTF-8 bytes without splitting a code point. */
    fun truncateUtf8(s: String, maxBytes: Int): String {
        if (maxBytes <= 0) return ""
        var bytes = 0
        var i = 0
        while (i < s.length) {
            val cp = s.codePointAt(i)
            val size = when {
                cp < 0x80 -> 1
                cp < 0x800 -> 2
                cp < 0x10000 -> 3
                else -> 4
            }
            if (bytes + size > maxBytes) return s.substring(0, i)
            bytes += size
            i += Character.charCount(cp)
        }
        return s
    }
}
