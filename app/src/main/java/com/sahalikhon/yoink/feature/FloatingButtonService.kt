package com.sahalikhon.yoink.feature

import android.app.Service
import android.content.Context
import android.content.Intent
import android.graphics.PixelFormat
import android.os.Build
import android.os.IBinder
import android.provider.Settings
import android.view.Gravity
import android.view.MotionEvent
import android.view.WindowManager
import android.widget.ImageView
import com.sahalikhon.yoink.MainActivity
import com.sahalikhon.yoink.R
import kotlin.math.abs

/**
 * Floating download button (beta.11): a small Yoink bubble over other apps.
 * Tap opens Yoink with the clipboard link (if any) in the download sheet.
 * Drag to move, long-press to hide until next enable. Off by default; only
 * runs after the user grants "display over other apps" in Settings.
 */
class FloatingButtonService : Service() {

    private var windowManager: WindowManager? = null
    private var bubble: ImageView? = null
    private var params: WindowManager.LayoutParams? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        if (!Settings.canDrawOverlays(this)) {
            stopSelf()
            return
        }
        val wm = getSystemService(WindowManager::class.java) ?: run {
            stopSelf()
            return
        }
        windowManager = wm
        val size = (56 * resources.displayMetrics.density).toInt()
        val layoutParams = WindowManager.LayoutParams(
            size,
            size,
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
            } else {
                @Suppress("DEPRECATION")
                WindowManager.LayoutParams.TYPE_PHONE
            },
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = resources.displayMetrics.widthPixels - size - 24
            y = resources.displayMetrics.heightPixels / 3
        }
        params = layoutParams

        val view = ImageView(this).apply {
            setImageResource(R.mipmap.ic_launcher)
            contentDescription = getString(R.string.b11_floating_title)
            alpha = 0.95f
        }
        bubble = view

        var downX = 0f
        var downY = 0f
        var startX = 0
        var startY = 0
        var moved = false
        var downAt = 0L
        // Long-press is timed by hand: a touch listener that consumes
        // ACTION_DOWN prevents View.onLongClick from ever firing.
        view.setOnTouchListener { _, event ->
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    downX = event.rawX
                    downY = event.rawY
                    startX = layoutParams.x
                    startY = layoutParams.y
                    moved = false
                    downAt = event.eventTime
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = (event.rawX - downX).toInt()
                    val dy = (event.rawY - downY).toInt()
                    if (abs(dx) > 12 || abs(dy) > 12) moved = true
                    if (moved) {
                        // Keep the bubble reachable on screen.
                        val maxX = resources.displayMetrics.widthPixels - size
                        val maxY = resources.displayMetrics.heightPixels - size
                        layoutParams.x = (startX + dx).coerceIn(0, maxOf(maxX, 0))
                        layoutParams.y = (startY + dy).coerceIn(0, maxOf(maxY, 0))
                        runCatching { wm.updateViewLayout(view, layoutParams) }
                    }
                    true
                }
                MotionEvent.ACTION_UP -> {
                    if (!moved) {
                        if (event.eventTime - downAt >= 600) {
                            PrivacyStore.setFloatingEnabled(this, false)
                            stopSelf()
                        } else {
                            openYoink()
                        }
                    }
                    true
                }
                else -> false
            }
        }
        runCatching { wm.addView(view, layoutParams) }
            .onFailure { stopSelf() }
    }

    private fun openYoink() {
        // Android 10+ blocks clipboard reads from the background, so just
        // open Yoink and let MainActivity read the clipboard once focused.
        val intent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or
                Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            action = ACTION_FROM_FLOATING
        }
        runCatching { startActivity(intent) }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int =
        START_STICKY

    override fun onDestroy() {
        bubble?.let { view -> runCatching { windowManager?.removeView(view) } }
        bubble = null
        super.onDestroy()
    }

    companion object {
        const val ACTION_FROM_FLOATING = "com.sahalikhon.yoink.action.FROM_FLOATING"

        fun startIfEnabled(context: Context) {
            if (PrivacyStore.floatingEnabled(context) && Settings.canDrawOverlays(context)) {
                runCatching {
                    context.startService(Intent(context, FloatingButtonService::class.java))
                }
            }
        }

        fun stop(context: Context) {
            runCatching {
                context.stopService(Intent(context, FloatingButtonService::class.java))
            }
        }
    }
}
