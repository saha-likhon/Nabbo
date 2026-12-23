package com.sahalikhon.yoink.ui.permissions

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.BatteryChargingFull
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.sahalikhon.yoink.R
import com.sahalikhon.yoink.ui.components.YoinkLogo
import com.sahalikhon.yoink.ui.components.isYoinkDarkTheme

private const val PREFS = "yoink_permissions"
private const val KEY_INTRO_DONE = "permission_intro_done"

/**
 * Runtime permissions Yoink actually needs on this Android version.
 * Android 13+: notifications. Android 8–9: storage, so finished files can
 * land in the public Download/Yoink folder. Android 10–12: none —
 * MediaStore/SAF need no runtime permission. Nothing else is ever asked.
 */
fun neededRuntimePermissions(): List<String> = when {
    Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU ->
        listOf(Manifest.permission.POST_NOTIFICATIONS)
    Build.VERSION.SDK_INT <= Build.VERSION_CODES.P ->
        listOf(Manifest.permission.WRITE_EXTERNAL_STORAGE)
    else -> emptyList()
}

fun missingRuntimePermissions(context: Context): List<String> =
    neededRuntimePermissions().filter {
        ContextCompat.checkSelfPermission(context, it) != PackageManager.PERMISSION_GRANTED
    }

fun isBatteryExempt(context: Context): Boolean = runCatching {
    val pm = context.getSystemService(Context.POWER_SERVICE) as PowerManager
    pm.isIgnoringBatteryOptimizations(context.packageName)
}.getOrDefault(false)

/**
 * Show the first-open permission screen once: on a fresh install, and for
 * users updating from an older build while a needed permission (or the
 * optional background-download exemption) is still missing. After the user
 * decides, it never loops on later launches.
 */
fun shouldShowPermissionIntro(context: Context): Boolean {
    val done = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        .getBoolean(KEY_INTRO_DONE, false)
    if (done) return false
    return missingRuntimePermissions(context).isNotEmpty() || !isBatteryExempt(context)
}

fun markPermissionIntroDone(context: Context) {
    context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        .edit().putBoolean(KEY_INTRO_DONE, true).apply()
}

@Composable
fun PermissionIntroScreen(onDone: () -> Unit) {
    val context = LocalContext.current
    var missing by remember { mutableStateOf(missingRuntimePermissions(context)) }
    var batteryExempt by remember { mutableStateOf(isBatteryExempt(context)) }
    var asked by remember { mutableStateOf(false) }

    LifecycleResumeEffect(Unit) {
        missing = missingRuntimePermissions(context)
        batteryExempt = isBatteryExempt(context)
        onPauseOrDispose { }
    }

    val launcher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) {
        asked = true
        missing = missingRuntimePermissions(context)
    }

    fun finish() {
        markPermissionIntroDone(context)
        onDone()
    }

    Scaffold { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp, vertical = 32.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            if (!isYoinkDarkTheme()) YoinkLogo(size = 72.dp)
            Text(
                stringResource(R.string.perm_intro_title),
                style = MaterialTheme.typography.headlineSmall
            )
            Text(
                stringResource(R.string.perm_intro_body),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                PermissionRow(
                    icon = Icons.Outlined.Notifications,
                    title = stringResource(R.string.perm_notifications_title),
                    body = stringResource(R.string.perm_notifications_body),
                    granted = Manifest.permission.POST_NOTIFICATIONS !in missing
                )
            }
            if (Build.VERSION.SDK_INT <= Build.VERSION_CODES.P) {
                PermissionRow(
                    icon = Icons.Outlined.Folder,
                    title = stringResource(R.string.perm_storage_title),
                    body = stringResource(R.string.perm_storage_body),
                    granted = Manifest.permission.WRITE_EXTERNAL_STORAGE !in missing
                )
            } else {
                PermissionRow(
                    icon = Icons.Outlined.Folder,
                    title = stringResource(R.string.perm_folder_title),
                    body = stringResource(R.string.perm_folder_body),
                    granted = true
                )
            }
            PermissionRow(
                icon = Icons.Outlined.BatteryChargingFull,
                title = stringResource(R.string.perm_battery_title),
                body = stringResource(R.string.perm_battery_body),
                granted = batteryExempt
            )

            if (asked && missing.isNotEmpty()) {
                Text(
                    stringResource(R.string.perm_denied_body),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.error
                )
                OutlinedButton(
                    onClick = {
                        runCatching {
                            context.startActivity(
                                Intent(
                                    Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                    Uri.parse("package:" + context.packageName)
                                )
                            )
                        }
                    },
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
                ) {
                    Text(stringResource(R.string.perm_open_settings_button))
                }
            }

            Spacer(Modifier.height(8.dp))

            if (missing.isNotEmpty()) {
                Button(
                    onClick = { launcher.launch(missing.toTypedArray()) },
                    modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)
                ) {
                    Text(stringResource(R.string.perm_allow_button))
                }
            }
            if (!batteryExempt) {
                OutlinedButton(
                    onClick = { requestBatteryExemption(context) },
                    modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)
                ) {
                    Text(stringResource(R.string.perm_battery_button))
                }
            }
            Button(
                onClick = { finish() },
                modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)
            ) {
                Text(
                    stringResource(
                        if (missing.isEmpty()) R.string.perm_continue_button
                        else R.string.perm_skip_button
                    )
                )
            }
            if (missing.isNotEmpty()) {
                TextButton(
                    onClick = { finish() },
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
                ) {
                    Text(stringResource(R.string.perm_continue_button))
                }
            }
        }
    }
}

@Composable
private fun PermissionRow(icon: ImageVector, title: String, body: String, granted: Boolean) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        verticalAlignment = Alignment.Top
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(28.dp).padding(top = 2.dp)
        )
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(title, style = MaterialTheme.typography.titleMedium)
                if (granted) {
                    Icon(
                        imageVector = Icons.Outlined.CheckCircle,
                        contentDescription = stringResource(R.string.perm_granted_label),
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
            Text(
                body,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

private fun requestBatteryExemption(context: Context) {
    val direct = Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS)
        .setData(Uri.parse("package:" + context.packageName))
    runCatching { context.startActivity(direct) }
        .onFailure {
            runCatching {
                context.startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
            }
        }
}
