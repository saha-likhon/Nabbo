package com.sahalikhon.yoink.util

import java.net.URL
import java.util.Locale

/** Finds and validates links in shared text, clipboard content and the input field. */
object UrlExtractor {

    private val URL_REGEX = Regex("""(?i)\b(?:https?://|www\.)[^\s<>"'`]+""")
    private const val MAX_URL_LENGTH = 8192
    private const val TRAILING = ".,;:!?)]}>'\""

    /** All distinct links in [text], in order of appearance. */
    fun extractAll(text: CharSequence?): List<String> {
        if (text.isNullOrBlank()) return emptyList()
        val seen = LinkedHashSet<String>()
        for (m in URL_REGEX.findAll(text)) {
            val url = normalize(m.value) ?: continue
            seen.add(url)
        }
        return seen.toList()
    }

    fun extractFirst(text: CharSequence?): String? = extractAll(text).firstOrNull()

    /** Trims trailing punctuation, adds https:// to bare www. links, and rejects invalid ones. */
    fun normalize(raw: String?): String? {
        var s = raw?.trim().orEmpty()
        if (s.isEmpty()) return null
        s = trimTrailing(s)
        if (s.startsWith("www.", ignoreCase = true)) s = "https://$s"
        return s.takeIf { isValidUrl(it) }
    }

    fun isValidUrl(candidate: String?): Boolean {
        val s = candidate?.trim() ?: return false
        if (s.isEmpty() || s.length > MAX_URL_LENGTH) return false
        val lower = s.lowercase(Locale.ROOT)
        if (!lower.startsWith("http://") && !lower.startsWith("https://")) return false
        val host = runCatching { URL(s).host }.getOrNull()?.takeIf { it.isNotBlank() } ?: return false
        return host.contains('.') || host.equals("localhost", ignoreCase = true)
    }

    fun hostOf(url: String?): String? =
        runCatching { URL(url).host }.getOrNull()?.removePrefix("www.")?.takeIf { it.isNotBlank() }

    /** Cheap hint only. The real answer comes from yt-dlp's `_type == playlist`. */
    fun looksLikePlaylist(url: String): Boolean {
        val u = url.lowercase(Locale.ROOT)
        return "list=" in u || "/playlist" in u || "/sets/" in u || "/album/" in u || "/channel/" in u
    }

    private fun trimTrailing(input: String): String {
        var s = input
        while (s.isNotEmpty() && s.last() in TRAILING) {
            val c = s.last()
            // Keep a closing bracket when the URL itself contains its opener, e.g. wikipedia links.
            if (c == ')' && s.count { it == '(' } >= s.count { it == ')' }) break
            if (c == ']' && s.count { it == '[' } >= s.count { it == ']' }) break
            if (c == '}' && s.count { it == '{' } >= s.count { it == '}' }) break
            s = s.dropLast(1)
        }
        return s
    }
}
