package com.sahalikhon.yoink.util

import android.content.Context
import androidx.annotation.StringRes
import com.sahalikhon.yoink.R
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.util.Locale
import java.util.concurrent.CancellationException

/**
 * Every failure the UI can show. [code] is persisted in Room; do not rename.
 * String resources live in values/strings_part2.xml and values-bn/strings_part2.xml (p2_err_*).
 */
enum class AppErrorType(val code: String, @StringRes val messageRes: Int, val retryable: Boolean) {
    NO_URL("no_url", R.string.p2_err_no_url, false),
    INVALID_URL("invalid_url", R.string.p2_err_invalid_url, false),
    UNSUPPORTED_URL("unsupported_url", R.string.p2_err_unsupported_url, false),
    NETWORK("network", R.string.p2_err_network, true),
    TIMEOUT("timeout", R.string.p2_err_timeout, true),
    RATE_LIMITED("rate_limited", R.string.p2_err_rate_limited, true),
    LOGIN_REQUIRED("login_required", R.string.p2_err_login_required, false),
    PRIVATE_MEDIA("private_media", R.string.p2_err_private_media, false),
    AGE_RESTRICTED("age_restricted", R.string.p2_err_age_restricted, false),
    GEO_BLOCKED("geo_blocked", R.string.p2_err_geo_blocked, false),
    UNAVAILABLE("unavailable", R.string.p2_err_unavailable, false),
    FORMAT_UNAVAILABLE("format_unavailable", R.string.p2_err_format_unavailable, false),
    EXTRACTION_FAILED("extraction_failed", R.string.p2_err_extraction_failed, true),
    FFMPEG_FAILED("ffmpeg_failed", R.string.p2_err_ffmpeg_failed, false),
    ENGINE_NOT_READY("engine_not_ready", R.string.p2_err_engine_not_ready, true),
    STORAGE_FULL("storage_full", R.string.p2_err_storage_full, true),
    PERMISSION_DENIED("permission_denied", R.string.p2_err_permission_denied, false),
    DIRECTORY_NOT_SET("directory_not_set", R.string.p2_err_directory_not_set, false),
    CANCELED("canceled", R.string.p2_err_canceled, true),
    UNKNOWN("unknown", R.string.p2_err_unknown, true);

    companion object {
        fun fromCode(code: String?): AppErrorType = values().firstOrNull { it.code == code } ?: UNKNOWN
    }
}

/** Exception carrying a typed reason plus the raw technical [detail] (yt-dlp stderr, exception text). */
class AppError(
    val type: AppErrorType,
    val detail: String? = null,
    cause: Throwable? = null
) : Exception(detail ?: type.code, cause) {

    val code: String get() = type.code
    val isRetryable: Boolean get() = type.retryable

    /** Localised, user-facing sentence. The technical [detail] is deliberately not included. */
    fun userMessage(context: Context): String = context.getString(type.messageRes)

    companion object {

        fun userMessage(context: Context, code: String?): String =
            context.getString(AppErrorType.fromCode(code).messageRes)

        fun from(throwable: Throwable?): AppError {
            if (throwable == null) return AppError(AppErrorType.UNKNOWN)
            if (throwable is AppError) return throwable
            if (throwable is CancellationException ||
                throwable is InterruptedException ||
                throwable.javaClass.simpleName == "CanceledException"
            ) {
                return AppError(AppErrorType.CANCELED, throwable.message, throwable)
            }
            if (throwable is SocketTimeoutException) return AppError(AppErrorType.TIMEOUT, throwable.message, throwable)
            if (throwable is UnknownHostException || throwable is ConnectException) {
                return AppError(AppErrorType.NETWORK, throwable.message, throwable)
            }
            val combined = generateSequence(throwable) { it.cause }
                .take(6)
                .mapNotNull { it.message }
                .joinToString(" | ")
            return fromMessage(combined, throwable)
        }

        /** Classifies yt-dlp / ffmpeg / system error text. Order matters: most specific first. */
        fun fromMessage(message: String?, cause: Throwable? = null): AppError {
            val m = message.orEmpty().lowercase(Locale.ROOT)
            val type = when {
                m.isBlank() -> AppErrorType.UNKNOWN
                has(m, "unsupported url") -> AppErrorType.UNSUPPORTED_URL
                has(m, "no space left", "enospc") -> AppErrorType.STORAGE_FULL
                has(m, "permission denied", "eacces", "read-only file system") -> AppErrorType.PERMISSION_DENIED
                has(m, "private video", "is private", "this video is private") -> AppErrorType.PRIVATE_MEDIA
                has(m, "confirm your age", "age-restricted", "age restricted", "inappropriate for some users") ->
                    AppErrorType.AGE_RESTRICTED
                has(m, "sign in", "log in", "login required", "members-only", "members only", "use --cookies",
                    "http error 401", "401: unauthorized",
                    // Instagram audience/age-gated reels (Likhon, 20 Dec 2026):
                    // only a logged-in account that may see it can fetch it.
                    "isn't available to everyone", "is not available to everyone",
                    "can't be seen by certain audiences", "certain audiences",
                    "login required to access", "requires login",
                    "empty media response", "checkpoint required",
                    "challenge_required", "feedback_required",
                    "confirm you're not a bot") ->
                    AppErrorType.LOGIN_REQUIRED
                has(m, "not available in your country", "geo restricted", "geo-restricted", "blocked it in your country",
                    "not made this video available") -> AppErrorType.GEO_BLOCKED
                has(m, "http error 429", "too many requests", "rate-limit reached",
                    "rate limit reached", "please wait a few minutes") -> AppErrorType.RATE_LIMITED
                has(m, "video unavailable", "has been removed", "no longer available", "does not exist",
                    "http error 404", "this video is not available",
                    "requested content is not available", "this content is not available",
                    "content isn't available", "video not available") -> AppErrorType.UNAVAILABLE
                has(m, "requested format is not available", "requested format not available",
                    "no video formats found") -> AppErrorType.FORMAT_UNAVAILABLE
                has(m, "timed out", "timeout") -> AppErrorType.TIMEOUT
                has(m, "unable to resolve host", "unknownhost", "network is unreachable", "connection reset",
                    "connection refused", "failed to connect", "no address associated", "urlopen error",
                    "getaddrinfo", "temporary failure in name resolution") -> AppErrorType.NETWORK
                has(m, "ffmpeg", "ffprobe", "postprocessing", "conversion failed") -> AppErrorType.FFMPEG_FAILED
                has(m, "unable to extract", "nsig", "extractor error", "http error 403", "please report this issue",
                    "update yt-dlp", "unable to download") -> AppErrorType.EXTRACTION_FAILED
                else -> AppErrorType.UNKNOWN
            }
            return AppError(type, message?.takeIf { it.isNotBlank() }, cause)
        }

        private fun has(haystack: String, vararg needles: String): Boolean = needles.any { haystack.contains(it) }
    }
}
