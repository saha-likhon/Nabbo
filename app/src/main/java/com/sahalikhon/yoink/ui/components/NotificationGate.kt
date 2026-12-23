package com.sahalikhon.yoink.ui.components

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import com.sahalikhon.yoink.ui.permissions.missingRuntimePermissions

/** True when posting notifications is allowed (always true below API 33, where no runtime permission exists). */
fun Context.hasNotificationPermission(): Boolean =
    Build.VERSION.SDK_INT < 33 ||
        ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

/**
 * Returns a function `ask(onDone)`. It runs `onDone(granted)` straight away when no permission is needed or it is
 * already granted, otherwise it shows the system prompt first. The caller enqueues in `onDone` whatever the answer,
 * because Part 3 requires the permission to be *requested* before the first enqueue, not to be *granted*.
 * The system limits repeat prompts after two denials, so calling this on every download is safe.
 */
@Composable
fun rememberNotificationGate(): (onDone: (granted: Boolean) -> Unit) -> Unit {
    val context = LocalContext.current
    var pending by remember { mutableStateOf<((Boolean) -> Unit)?>(null) }
    val launcher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { results ->
        val callback = pending
        pending = null
        callback?.invoke(results.values.all { it })
    }
    return remember(context, launcher) {
        { onDone: (Boolean) -> Unit ->
            // Point-of-need re-ask: notifications on Android 13+, storage on
            // Android 8-9 (public Download/Yoink). Nothing on Android 10-12.
            val missing = missingRuntimePermissions(context)
            if (missing.isEmpty()) {
                onDone(true)
            } else {
                pending = onDone
                launcher.launch(missing.toTypedArray())
            }
        }
    }
}
