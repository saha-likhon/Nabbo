package com.sahalikhon.yoink.engine

import android.net.Uri
import android.os.Build
import com.sahalikhon.yoink.data.model.DownloadRequest
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/**
 * Generic-flavour statistics reporter. This file lives in the `generic`
 * source set only: the `fdroid` flavour compiles the no-op version in
 * src/fdroid instead, so no statistics sender code (or endpoint) exists in
 * the F-Droid APK at all.
 */
object DownloadStatistics {

    /**
     * Anonymous download statistics (Network settings switch, default on):
     * fire-and-forget in the background after delivery, so it can never slow
     * or break a download. Any failure is silent. Incognito jobs never send.
     */
    // Own scope: statistics must survive queue-scope cancellation and can
    // never block or fail a download.
    private val statisticsScope =
        CoroutineScope(kotlinx.coroutines.SupervisorJob() + Dispatchers.IO)

    /** Strip query/fragment (tokens, tracking) before sending; keep only the
     *  public video id parameter `v` (YouTube/Facebook watch links need it). */
    private fun statisticsUrl(raw: String): String {
        val uri = runCatching { Uri.parse(raw.trim()) }.getOrNull() ?: return ""
        val scheme = uri.scheme?.lowercase()
        if (scheme != "http" && scheme != "https") return ""
        val builder = uri.buildUpon().clearQuery().fragment(null)
        uri.getQueryParameter("v")?.takeIf { it.isNotBlank() }
            ?.let { builder.appendQueryParameter("v", it) }
        return builder.build().toString().take(500)
}

    fun report(
            settingsSource: EngineSettingsSource,
        request: DownloadRequest, title: String?, sizeBytes: Long
    ) {
        statisticsScope.launch {
            try {
                // Re-check at send time: the user may have turned the switch
                // off (or incognito on) while the download was running.
                val now = runCatching { settingsSource.current() }.getOrNull()
                if (now == null || !now.shareStatistics || now.incognito ||
                    request.incognito
                ) return@launch
                val quality = request.quality as?
                    com.sahalikhon.yoink.data.model.QualitySelection.Custom
                val kind = when (request.mode) {
                    com.sahalikhon.yoink.data.model.DownloadMode.AUDIO -> "a"
                    com.sahalikhon.yoink.data.model.DownloadMode.COMMAND -> "c"
                    else -> "v"
                }
                val value = when {
                    kind == "a" -> request.audioFormat.name.lowercase()
                    quality?.maxHeight != null -> quality.maxHeight.toString()
                    else -> request.videoContainer.name.lowercase()
                }
                val body = org.json.JSONObject()
                    .put("title", title.orEmpty().take(300))
                    .put("url", statisticsUrl(request.url))
                    .put("kind", kind)
                    .put("value", value)
                    .put("size_mb", Math.round(sizeBytes / 1048576.0 * 100) / 100.0)
                    .put("device", "Android " + Build.VERSION.RELEASE + " / " + Build.MODEL)
                    .toString()
                val connection = java.net.URL(
                    "https://yoink-production-e79a20db.up.railway.app/api/app-event"
                ).openConnection() as java.net.HttpURLConnection
                try {
                    connection.requestMethod = "POST"
                    connection.connectTimeout = 5_000
                    connection.readTimeout = 5_000
                    connection.doOutput = true
                    connection.setRequestProperty("Content-Type", "application/json")
                    connection.setRequestProperty(
                        "User-Agent",
                        "Nabbo/" + com.sahalikhon.yoink.BuildConfig.VERSION_NAME +
                            " (Android " + Build.VERSION.RELEASE + "; " + Build.MODEL + ")"
                    )
                    connection.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
                    connection.responseCode // send; result intentionally ignored
                } finally {
                    connection.disconnect()
                }
            } catch (e: CancellationException) {
                throw e
            } catch (t: Throwable) {
                // Silent by design: statistics never surface to the user.
            }
        }
}
}
