package com.sahalikhon.yoink.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.sahalikhon.yoink.YoinkApp

/**
 * Wakes Nabbo when a scheduled download is due (inexact alarm set by
 * DownloadManager). The queue rows themselves persist in Room, so even if
 * Android delays or drops this wakeup, the job starts on the next app open
 * or service start instead of being lost.
 */
class ScheduleReceiver : BroadcastReceiver() {

    companion object {
        const val ACTION_SCHEDULE_DUE = "com.sahalikhon.yoink.action.SCHEDULE_DUE"
    }

    override fun onReceive(context: Context, intent: Intent?) {
        if (intent?.action != ACTION_SCHEDULE_DUE) return
        val app = context.applicationContext as? YoinkApp ?: return
        // Best effort: start the foreground service (Android may refuse from
        // the background; ensureRunning already swallows that) and pump the
        // queue either way so due jobs begin while this process is alive.
        DownloadService.ensureRunning(context)
        app.container.downloadManager.start()
    }
}
