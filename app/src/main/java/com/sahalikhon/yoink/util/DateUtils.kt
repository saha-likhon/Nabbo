package com.sahalikhon.yoink.util

import androidx.annotation.StringRes
import com.sahalikhon.yoink.R
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.time.temporal.ChronoUnit
import java.util.Locale

object DateUtils {

    /** History list section headers. */
    enum class Bucket(@StringRes val labelRes: Int) {
        TODAY(R.string.p2_date_today),
        YESTERDAY(R.string.p2_date_yesterday),
        THIS_WEEK(R.string.p2_date_this_week),
        EARLIER(R.string.p2_date_earlier)
    }

    fun bucketOf(
        timestampMillis: Long,
        nowMillis: Long = System.currentTimeMillis(),
        zone: ZoneId = ZoneId.systemDefault()
    ): Bucket {
        val day = Instant.ofEpochMilli(timestampMillis).atZone(zone).toLocalDate()
        val today = Instant.ofEpochMilli(nowMillis).atZone(zone).toLocalDate()
        val diff = ChronoUnit.DAYS.between(day, today)
        return when {
            diff <= 0L -> Bucket.TODAY
            diff == 1L -> Bucket.YESTERDAY
            diff < 7L -> Bucket.THIS_WEEK
            else -> Bucket.EARLIER
        }
    }

    fun formatDateTime(
        timestampMillis: Long,
        locale: Locale = Locale.getDefault(),
        zone: ZoneId = ZoneId.systemDefault()
    ): String = DateTimeFormatter.ofLocalizedDateTime(FormatStyle.MEDIUM, FormatStyle.SHORT)
        .withLocale(locale)
        .format(Instant.ofEpochMilli(timestampMillis).atZone(zone))

    fun formatDate(
        timestampMillis: Long,
        locale: Locale = Locale.getDefault(),
        zone: ZoneId = ZoneId.systemDefault()
    ): String = DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM)
        .withLocale(locale)
        .format(Instant.ofEpochMilli(timestampMillis).atZone(zone))

    fun formatTime(
        timestampMillis: Long,
        locale: Locale = Locale.getDefault(),
        zone: ZoneId = ZoneId.systemDefault()
    ): String = DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT)
        .withLocale(locale)
        .format(Instant.ofEpochMilli(timestampMillis).atZone(zone))

    /** yt-dlp "YYYYMMDD" to a localised date, or null if malformed. */
    fun formatUploadDate(yyyymmdd: String?, locale: Locale = Locale.getDefault()): String? {
        val s = yyyymmdd?.trim() ?: return null
        if (s.length != 8 || !s.all { it.isDigit() }) return null
        return try {
            val date = java.time.LocalDate.of(s.substring(0, 4).toInt(), s.substring(4, 6).toInt(), s.substring(6, 8).toInt())
            DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).withLocale(locale).format(date)
        } catch (e: Exception) {
            null
        }
    }
}
