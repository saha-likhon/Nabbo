package com.sahalikhon.yoink.util

import java.util.Locale

/** Number/size/time formatting for cards and notifications. Pass [Locale] explicitly in tests. */
object FormatUtils {

    const val PLACEHOLDER = "–"
    private val UNITS = arrayOf("B", "KB", "MB", "GB", "TB")

    fun formatBytes(bytes: Long?, locale: Locale = Locale.getDefault()): String {
        if (bytes == null || bytes < 0L) return PLACEHOLDER
        if (bytes < 1024L) return String.format(locale, "%d B", bytes)
        var value = bytes.toDouble()
        var idx = 0
        while (value >= 1024.0 && idx < UNITS.lastIndex) {
            value /= 1024.0
            idx++
        }
        val decimals = if (value >= 100.0) 0 else 1
        return String.format(locale, "%.${decimals}f %s", value, UNITS[idx])
    }

    fun formatSpeed(bytesPerSec: Long?, locale: Locale = Locale.getDefault()): String =
        if (bytesPerSec == null || bytesPerSec <= 0L) PLACEHOLDER else formatBytes(bytesPerSec, locale) + "/s"

    /** "3:07" or "1:02:03". */
    fun formatDuration(seconds: Long?, locale: Locale = Locale.getDefault()): String {
        if (seconds == null || seconds < 0L) return PLACEHOLDER
        val h = seconds / 3600
        val m = (seconds % 3600) / 60
        val s = seconds % 60
        return if (h > 0) String.format(locale, "%d:%02d:%02d", h, m, s) else String.format(locale, "%d:%02d", m, s)
    }

    fun formatEta(seconds: Long?, locale: Locale = Locale.getDefault()): String {
        if (seconds == null || seconds < 0L) return PLACEHOLDER
        if (seconds >= 100L * 3600L) return ">99h"
        return formatDuration(seconds, locale)
    }

    fun formatPercent(fraction: Float, locale: Locale = Locale.getDefault()): String {
        val f = if (fraction.isNaN()) 0f else fraction.coerceIn(0f, 1f)
        return String.format(locale, "%d%%", (f * 100f).toInt())
    }

    fun progressFraction(downloaded: Long, total: Long): Float? =
        if (total > 0L) (downloaded.toDouble() / total.toDouble()).toFloat().coerceIn(0f, 1f) else null

    fun formatBitrate(kbps: Int?, locale: Locale = Locale.getDefault()): String =
        if (kbps == null || kbps <= 0) PLACEHOLDER else String.format(locale, "%d kbps", kbps)

    fun formatResolution(width: Int?, height: Int?, fps: Int? = null): String {
        if (height == null || height <= 0) return PLACEHOLDER
        val base = if (width != null && width > 0) "${width}×$height" else "${height}p"
        return if (fps != null && fps > 30) "$base · ${fps}fps" else base
    }

    fun formatRateLimit(kbps: Int, unlimitedLabel: String, locale: Locale = Locale.getDefault()): String =
        if (kbps <= 0) unlimitedLabel else formatBytes(kbps * 1024L, locale) + "/s"

    /** Value for yt-dlp `--limit-rate` ("500K", "2M"), or null when unlimited. */
    fun toYtDlpRateLimit(kbps: Int): String? = when {
        kbps <= 0 -> null
        kbps % 1024 == 0 -> "${kbps / 1024}M"
        else -> "${kbps}K"
    }
}
