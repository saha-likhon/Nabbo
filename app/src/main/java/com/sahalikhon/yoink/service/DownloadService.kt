package com.sahalikhon.yoink.service

import android.app.Notification
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.util.Log
import androidx.core.content.ContextCompat
import com.sahalikhon.yoink.YoinkApp
import com.sahalikhon.yoink.engine.DownloadManager
import com.sahalikhon.yoink.engine.ManagerEvent
import com.sahalikhon.yoink.engine.ManagerState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.launch

/**
 * Foreground service (foregroundServiceType="dataSync", declared in the Part 1 manifest).
 *
 * It owns no download logic: DownloadManager (app scope) does the work, this service keeps the process
 * foregrounded, renders notifications from manager.state / manager.events, executes notification actions,
 * and stops itself ~3 s after the queue becomes idle.
 */
class DownloadService : Service() {

    companion object {
        private const val TAG = "DownloadService"
        const val ACTION_ENSURE = "com.sahalikhon.yoink.action.ENSURE"
        const val ACTION_PAUSE = "com.sahalikhon.yoink.action.PAUSE"
        const val ACTION_RESUME = "com.sahalikhon.yoink.action.RESUME"
        const val ACTION_CANCEL = "com.sahalikhon.yoink.action.CANCEL"
        const val ACTION_RETRY = "com.sahalikhon.yoink.action.RETRY"
        const val ACTION_PAUSE_ALL = "com.sahalikhon.yoink.action.PAUSE_ALL"
        const val ACTION_RESUME_ALL = "com.sahalikhon.yoink.action.RESUME_ALL"
        const val ACTION_CANCEL_ALL = "com.sahalikhon.yoink.action.CANCEL_ALL"
        const val EXTRA_JOB_ID = "job_id"
        private const val IDLE_GRACE_MS = 3_000L
        private const val RENDER_INTERVAL_MS = 500L

        fun intentFor(context: Context, action: String, jobId: Long = -1L): Intent =
            Intent(context, DownloadService::class.java).setAction(action).putExtra(EXTRA_JOB_ID, jobId)

        /** Starts (or keeps alive) the foreground service. Never throws; the queue still runs while the process lives. */
        fun ensureRunning(context: Context) {
            try {
                ContextCompat.startForegroundService(context, intentFor(context, ACTION_ENSURE))
            } catch (t: Throwable) {
                Log.w(TAG, "Could not start foreground service (app in background?)", t)
            }
        }
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private lateinit var manager: DownloadManager
    private lateinit var notifications: DownloadNotifications
    private var observer: Job? = null
    private var idleJob: Job? = null
    private var shownProgress: Set<Long> = emptySet()
    private var foregroundStarted = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        manager = (application as YoinkApp).container.downloadManager
        notifications = DownloadNotifications(this)
        notifications.ensureChannels()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // Must be promoted within seconds of startForegroundService().
        // A promotion failure must not crash the app at download start;
        // the queue still runs while the process lives.
        try {
            promote(notifications.buildForeground(manager.state.value))
        } catch (t: Throwable) {
            Log.w(TAG, "Foreground promotion failed", t)
            com.sahalikhon.yoink.util.CrashLog.record(this, "download-service-promote", t)
        }
        startObserving()
        manager.start()

        val id = intent?.getLongExtra(EXTRA_JOB_ID, -1L) ?: -1L
        when (intent?.action) {
            ACTION_PAUSE -> if (id >= 0) manager.pause(id)
            ACTION_RESUME -> if (id >= 0) manager.resume(id)
            ACTION_CANCEL -> if (id >= 0) manager.cancel(id)
            ACTION_RETRY -> if (id >= 0) manager.retry(id)
            ACTION_PAUSE_ALL -> manager.pauseAll()
            ACTION_RESUME_ALL -> manager.resumeAll()
            ACTION_CANCEL_ALL -> manager.cancelAll()
            else -> manager.pump()
        }
        return START_STICKY
    }

    override fun onDestroy() {
        observer?.cancel()
        idleJob?.cancel()
        scope.cancel()
        super.onDestroy()
    }

    // ------------------------------------------------------------------ observing

    private fun startObserving() {
        if (observer?.isActive == true) return
        observer = scope.launch {
            launch {
                manager.events.collect { handleEvent(it) }
            }
            launch {
                manager.state.collect { state ->
                    render(state)
                    delay(RENDER_INTERVAL_MS)
                }
            }
        }
    }

    private fun handleEvent(e: ManagerEvent) {
        when (e) {
            // Download-finished notifications honour the settings toggle;
            // the foreground/progress notifications always show (the service
            // cannot run without them).
            is ManagerEvent.Completed -> {
                showResultIfEnabled { notifications.showCompleted(e) }
                vibrateOnFinish()
            }
            is ManagerEvent.Failed -> showResultIfEnabled { notifications.showFailed(e) }
            is ManagerEvent.Canceled -> notifications.cancelProgress(e.id)
            is ManagerEvent.Paused -> notifications.cancelProgress(e.id)
            is ManagerEvent.Started -> Unit
        }
    }

    /**
     * Short double vibration when a download finishes (22 Dec 2026), unless
     * the user turned haptic feedback off in Interface settings. Works even
     * when result notifications are off or the old channel has no vibration.
     */
    private fun vibrateOnFinish() {
        scope.launch {
            val haptics = runCatching {
                (application as YoinkApp).container.settingsRepository
                    .current().interfaceSettings.hapticFeedback
            }.getOrDefault(true)
            if (!haptics) return@launch
            runCatching {
                val effect = android.os.VibrationEffect.createWaveform(
                    longArrayOf(0L, 180L, 90L, 180L), -1
                )
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    val manager = getSystemService(android.os.VibratorManager::class.java)
                    manager?.defaultVibrator?.vibrate(effect)
                } else {
                    @Suppress("DEPRECATION")
                    (getSystemService(Context.VIBRATOR_SERVICE) as? android.os.Vibrator)
                        ?.vibrate(effect)
                }
            }
        }
    }

    private fun showResultIfEnabled(show: () -> Unit) {
        scope.launch {
            val enabled = runCatching {
                (application as YoinkApp).container.settingsRepository
                    .current().general.notificationsEnabled
            }.getOrDefault(true)
            if (enabled) show()
        }
    }

    private fun render(state: ManagerState) {
        try {
            promote(notifications.buildForeground(state))
        } catch (t: Throwable) {
            Log.w(TAG, "Foreground render failed", t)
        }

        val nowShown = state.live.keys
        (shownProgress - nowShown).forEach { notifications.cancelProgress(it) }
        state.live.values.forEach { notifications.showProgress(it) }
        shownProgress = nowShown.toSet()

        // Live-empty means nothing is downloading: queued rows here are
        // waiting (Wi-Fi-only / concurrency), and holding a dataSync FGS
        // for them burns the Android 15 6h/24h budget. Stop; the manager
        // re-starts the service when a job actually starts.
        if (state.live.isEmpty()) {
            if (idleJob?.isActive != true) {
                idleJob = scope.launch {
                    delay(IDLE_GRACE_MS)
                    if (manager.state.value.live.isEmpty()) stopCleanly()
                }
            }
        } else {
            idleJob?.cancel()
            idleJob = null
        }
    }

    /** Android 15 dataSync FGS time limit: pause jobs, then stop cleanly. */
    override fun onTimeout(startId: Int, fgsType: Int) {
        Log.w(TAG, "Foreground service timeout (type=$fgsType); pausing downloads")
        runCatching { manager.pauseAll() }
        stopCleanly()
    }

    private fun stopCleanly() {
        shownProgress.forEach { notifications.cancelProgress(it) }
        shownProgress = emptySet()
        stopForeground(STOP_FOREGROUND_REMOVE)
        foregroundStarted = false
        stopSelf()
    }

    private fun promote(notification: Notification) {
        if (!foregroundStarted) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                startForeground(
                    DownloadNotifications.ID_FOREGROUND,
                    notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
                )
            } else {
                startForeground(DownloadNotifications.ID_FOREGROUND, notification)
            }
            foregroundStarted = true
        } else {
            (getSystemService(NOTIFICATION_SERVICE) as android.app.NotificationManager)
                .notify(DownloadNotifications.ID_FOREGROUND, notification)
        }
    }
}
