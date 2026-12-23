package com.sahalikhon.yoink.service

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.text.format.Formatter
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import com.sahalikhon.yoink.R
import com.sahalikhon.yoink.engine.LivePhase
import com.sahalikhon.yoink.engine.LiveProgress
import com.sahalikhon.yoink.engine.ManagerEvent
import com.sahalikhon.yoink.engine.ManagerState
import java.io.File

/**
 * All Yoink download notifications.
 *  - one foreground summary notification (owned by DownloadService)
 *  - one ongoing progress notification per running job (pause / cancel)
 *  - completion (open / share) and failure (retry) notifications on a separate channel
 */
class DownloadNotifications(private val context: Context) {

    companion object {
        const val CHANNEL_PROGRESS = "yoink_progress"
        const val CHANNEL_RESULT = "yoink_result"
        const val ID_FOREGROUND = 4001
        private const val GROUP_PROGRESS = "yoink_group_progress"

        /** Status-bar icon from Part 1 (monochrome crow). */
        private val SMALL_ICON = R.drawable.ic_notification

        fun progressId(jobId: Long): Int = 10_000 + (jobId % 900_000L).toInt()
        fun resultId(jobId: Long): Int = 1_000_000 + (jobId % 900_000L).toInt()

        /** FileProvider authority declared in the Part 1 manifest. */
        fun authority(context: Context) = "${context.packageName}.fileprovider"
    }

    private val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

    fun ensureChannels() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val progress = NotificationChannel(
            CHANNEL_PROGRESS,
            context.getString(R.string.p3_channel_progress_name),
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = context.getString(R.string.p3_channel_progress_desc)
            setShowBadge(false)
            lockscreenVisibility = android.app.Notification.VISIBILITY_PRIVATE
        }
        val result = NotificationChannel(
            CHANNEL_RESULT,
            context.getString(R.string.p3_channel_result_name),
            NotificationManager.IMPORTANCE_DEFAULT
        ).apply {
            description = context.getString(R.string.p3_channel_result_desc)
            lockscreenVisibility = android.app.Notification.VISIBILITY_PRIVATE
            // Fresh installs vibrate on the result channel. Existing channels
            // keep the user's setting, so DownloadService also vibrates
            // directly on completion (haptic setting permitting).
            enableVibration(true)
            vibrationPattern = longArrayOf(0L, 180L, 90L, 180L)
        }
        manager.createNotificationChannel(progress)
        manager.createNotificationChannel(result)
    }

    // ------------------------------------------------------------------ foreground summary

    fun buildForeground(state: ManagerState?): Notification {
        val running = state?.runningCount ?: 0
        val queued = state?.queuedCount ?: 0
        val b = NotificationCompat.Builder(context, CHANNEL_PROGRESS)
            .setSmallIcon(SMALL_ICON)
            .setContentTitle(context.getString(R.string.p3_summary_title))
            .setContentIntent(openAppIntent())
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setCategory(NotificationCompat.CATEGORY_PROGRESS)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setGroup(GROUP_PROGRESS)
            .setGroupSummary(true)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)

        if (state == null || (running == 0 && queued == 0)) {
            b.setContentText(context.getString(R.string.p3_notif_preparing))
            b.setProgress(0, 0, true)
        } else {
            b.setContentText(context.getString(R.string.p3_summary_text, running, queued))
            if (running > 0) {
                val avg = state.live.values.map { it.percent }.average().toInt().coerceIn(0, 100)
                b.setProgress(100, avg, false)
            }
            b.addAction(0, context.getString(R.string.p3_action_pause_all), serviceIntent(DownloadService.ACTION_PAUSE_ALL, -1L))
            b.addAction(0, context.getString(R.string.p3_action_cancel_all), serviceIntent(DownloadService.ACTION_CANCEL_ALL, -1L))
        }
        return b.build()
    }

    // ------------------------------------------------------------------ per-job progress

    fun showProgress(p: LiveProgress) {
        val title = p.title?.takeIf { it.isNotBlank() } ?: context.getString(R.string.p3_untitled)
        val busy = p.phase == LivePhase.PROCESSING || p.phase == LivePhase.MOVING
        val b = NotificationCompat.Builder(context, CHANNEL_PROGRESS)
            .setSmallIcon(SMALL_ICON)
            .setContentTitle(title)
            .setContentIntent(openAppIntent())
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setCategory(NotificationCompat.CATEGORY_PROGRESS)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setGroup(GROUP_PROGRESS)
            .addAction(0, context.getString(R.string.p3_action_pause), serviceIntent(DownloadService.ACTION_PAUSE, p.id))
            .addAction(0, context.getString(R.string.p3_action_cancel), serviceIntent(DownloadService.ACTION_CANCEL, p.id))

        when {
            p.phase == LivePhase.STARTING -> {
                b.setContentText(context.getString(R.string.p3_progress_waiting))
                b.setProgress(0, 0, true)
            }
            busy -> {
                b.setContentText(context.getString(R.string.p3_progress_processing))
                b.setProgress(0, 0, true)
            }
            else -> {
                val pct = p.percent.toInt().coerceIn(0, 100)
                b.setContentText(detailText(p, pct))
                b.setProgress(100, pct, false)
            }
        }
        notifySafely(progressId(p.id), b.build())
    }

    fun cancelProgress(jobId: Long) = manager.cancel(progressId(jobId))

    private fun detailText(p: LiveProgress, pct: Int): String {
        val speed = if (p.speedBps > 0) Formatter.formatShortFileSize(context, p.speedBps) else null
        val eta = if (p.etaSec >= 0) formatEta(p.etaSec) else null
        return when {
            speed != null && eta != null -> context.getString(R.string.p3_progress_detail, pct, speed, eta)
            speed != null -> context.getString(R.string.p3_progress_detail_no_eta, pct, speed)
            else -> "$pct%"
        }
    }

    // ------------------------------------------------------------------ results

    fun showCompleted(e: ManagerEvent.Completed) {
        cancelProgress(e.id)
        val title = e.title?.takeIf { it.isNotBlank() } ?: context.getString(R.string.p3_untitled)
        val uri = uriFor(e.location)
        val b = NotificationCompat.Builder(context, CHANNEL_RESULT)
            .setSmallIcon(SMALL_ICON)
            .setContentTitle(context.getString(R.string.p3_done_title))
            .setContentText(title)
            .setAutoCancel(true)
            .setCategory(NotificationCompat.CATEGORY_STATUS)
        if (e.usedFallback) {
            b.setStyle(
                NotificationCompat.BigTextStyle()
                    .bigText(title + "\n" + context.getString(R.string.p3_fallback_saved_note))
            )
        }
        if (uri != null) {
            val open = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, e.mimeType)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            val share = Intent.createChooser(
                Intent(Intent.ACTION_SEND).apply {
                    type = e.mimeType
                    putExtra(Intent.EXTRA_STREAM, uri)
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                },
                context.getString(R.string.p3_share_chooser)
            ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            val openPi = activity(resultId(e.id) , open)
            b.setContentIntent(openPi)
            b.addAction(0, context.getString(R.string.p3_action_open), openPi)
            b.addAction(0, context.getString(R.string.p3_action_share), activity(resultId(e.id) + 1, share))
        } else {
            b.setContentIntent(openAppIntent())
        }
        notifySafely(resultId(e.id), b.build())
    }

    fun showFailed(e: ManagerEvent.Failed) {
        cancelProgress(e.id)
        val title = e.title?.takeIf { it.isNotBlank() } ?: context.getString(R.string.p3_untitled)
        val reason = context.getString(e.kind.messageRes)
        val b = NotificationCompat.Builder(context, CHANNEL_RESULT)
            .setSmallIcon(SMALL_ICON)
            .setContentTitle(context.getString(R.string.p3_failed_title))
            .setContentText("$title — $reason")
            .setStyle(NotificationCompat.BigTextStyle().bigText("$title\n$reason"))
            .setContentIntent(openAppIntent())
            .setAutoCancel(true)
            .setCategory(NotificationCompat.CATEGORY_ERROR)
            .addAction(0, context.getString(R.string.p3_action_retry), serviceIntent(DownloadService.ACTION_RETRY, e.id))
        notifySafely(resultId(e.id), b.build())
    }

    // ------------------------------------------------------------------ helpers

    private fun notifySafely(id: Int, n: Notification) {
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) return
        try {
            NotificationManagerCompat.from(context).notify(id, n)
        } catch (e: SecurityException) {
            // permission revoked between check and call
        }
    }

    private fun uriFor(location: String): Uri? = try {
        if (location.startsWith("content://")) Uri.parse(location)
        else FileProvider.getUriForFile(context, authority(context), File(location))
    } catch (e: Exception) {
        null
    }

    private fun openAppIntent(): PendingIntent {
        val launch = context.packageManager.getLaunchIntentForPackage(context.packageName)
            ?: Intent(context, Class.forName("${context.packageName}.MainActivity"))
        launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        return PendingIntent.getActivity(context, 0, launch, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
    }

    private fun activity(requestCode: Int, intent: Intent): PendingIntent =
        PendingIntent.getActivity(context, requestCode, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)

    private fun serviceIntent(action: String, jobId: Long): PendingIntent {
        val i = DownloadService.intentFor(context, action, jobId)
        val code = action.hashCode() * 31 + jobId.toInt()
        val flags = PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            PendingIntent.getForegroundService(context, code, i, flags)
        } else {
            PendingIntent.getService(context, code, i, flags)
        }
    }

    private fun formatEta(sec: Long): String {
        val h = sec / 3600
        val m = (sec % 3600) / 60
        val s = sec % 60
        return if (h > 0) String.format("%d:%02d:%02d", h, m, s) else String.format("%d:%02d", m, s)
    }
}
