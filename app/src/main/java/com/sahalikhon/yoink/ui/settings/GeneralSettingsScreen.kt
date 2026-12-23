package com.sahalikhon.yoink.ui.settings

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.net.Uri
import android.os.PowerManager
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.TextButton
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.layout.size
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.sahalikhon.yoink.BuildConfig
import com.sahalikhon.yoink.R
import com.sahalikhon.yoink.data.model.AppSettings
import com.sahalikhon.yoink.data.model.SettingsLimits
import com.sahalikhon.yoink.data.model.SponsorBlockMode
import com.sahalikhon.yoink.data.model.YtDlpChannel
import com.sahalikhon.yoink.ui.settings.components.SettingsChoiceDialog
import com.sahalikhon.yoink.ui.settings.components.SettingsClickItem
import com.sahalikhon.yoink.ui.settings.components.SettingsPage
import com.sahalikhon.yoink.ui.settings.components.SettingsResetItem
import com.sahalikhon.yoink.ui.settings.components.SettingsSectionHeader
import com.sahalikhon.yoink.ui.settings.components.SettingsSliderItem
import com.sahalikhon.yoink.ui.settings.components.SettingsSwitchItem
import com.sahalikhon.yoink.ui.settings.components.FieldError
import com.sahalikhon.yoink.ui.settings.components.SettingsTextDialog
import com.sahalikhon.yoink.ui.components.rememberAppLocale
import com.sahalikhon.yoink.ui.settings.components.channelLabel
import com.sahalikhon.yoink.ui.settings.components.sponsorBlockLabel
import java.text.DateFormat
import java.util.Date

private fun hasNotificationPermission(context: Context): Boolean =
    Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
        ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) ==
        PackageManager.PERMISSION_GRANTED

@Composable
fun GeneralSettingsScreen(
    settings: AppSettings,
    viewModel: SettingsViewModel,
    onBack: () -> Unit
) {
    val g = settings.general
    val context = LocalContext.current
    val locale = rememberAppLocale()
    val version by viewModel.ytDlpVersion.collectAsStateWithLifecycle()
    val versionLoaded by viewModel.ytDlpVersionLoaded.collectAsStateWithLifecycle()
    val updateState by viewModel.ytDlpUpdate.collectAsStateWithLifecycle()
    var channelDialog by rememberSaveable { mutableStateOf(false) }
    var ytDlpConsent by rememberSaveable { mutableStateOf(false) }
    var sponsorDialog by rememberSaveable { mutableStateOf(false) }
    var sponsorCategoriesDialog by rememberSaveable { mutableStateOf(false) }
    var batteryExempt by remember { mutableStateOf(isBatteryExempt(context)) }

    LaunchedEffect(Unit) { viewModel.refreshYtDlpVersion() }

    // Notification permission (Android 13+)
    var granted by remember { mutableStateOf(hasNotificationPermission(context)) }
    var askedOnce by rememberSaveable { mutableStateOf(false) }
    LifecycleResumeEffect(Unit) {
        granted = hasNotificationPermission(context)
        batteryExempt = isBatteryExempt(context)
        onPauseOrDispose { }
    }
    val permissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        granted = ok
    }
    // Storage permission (Android 8-9 only): public Download/Yoink needs it.
    var storageGranted by remember {
        mutableStateOf(
            Build.VERSION.SDK_INT > Build.VERSION_CODES.P ||
                ContextCompat.checkSelfPermission(
                    context, Manifest.permission.WRITE_EXTERNAL_STORAGE
                ) == PackageManager.PERMISSION_GRANTED
        )
    }
    val storageLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        storageGranted = ok
    }

    SettingsPage(title = stringResource(R.string.settings_section_general), onBack = onBack) {
        SettingsSwitchItem(
            title = stringResource(R.string.settings_general_notifications),
            summary = stringResource(R.string.settings_general_notifications_summary),
            icon = Icons.Outlined.Notifications,
            checked = g.notificationsEnabled,
            onCheckedChange = { on -> viewModel.updateGeneral { it.copy(notificationsEnabled = on) } }
        )
        if (!granted) {
            SettingsClickItem(
                title = stringResource(R.string.settings_general_notification_permission),
                summary = stringResource(R.string.p5_general_notification_permission_denied),
                onClick = {
                    if (askedOnce) {
                        context.startActivity(
                            Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                                .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
                                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        )
                    } else {
                        askedOnce = true
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                            permissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                        }
                    }
                }
            )
        }

        if (Build.VERSION.SDK_INT <= Build.VERSION_CODES.P && !storageGranted) {
            SettingsClickItem(
                title = stringResource(R.string.settings_general_storage_permission),
                summary = stringResource(R.string.settings_general_storage_permission_summary),
                onClick = { storageLauncher.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE) }
            )
        }

        if (!batteryExempt) {
            Surface(
                color = MaterialTheme.colorScheme.primaryContainer,
                shape = MaterialTheme.shapes.medium,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)
            ) {
                Column(Modifier.padding(16.dp)) {
                    Text(
                        stringResource(R.string.p6_battery_title),
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onPrimaryContainer
                    )
                    Text(
                        stringResource(R.string.p6_battery_summary),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.padding(top = 4.dp, bottom = 12.dp)
                    )
                    Button(onClick = { requestBatteryExemption(context) }) {
                        Text(stringResource(R.string.p6_battery_button))
                    }
                }
            }
        }

        SettingsSectionHeader(stringResource(R.string.p5_general_section_downloads))
        SettingsSwitchItem(
            title = stringResource(R.string.p6_configure_title),
            summary = stringResource(R.string.p6_configure_summary),
            checked = g.configureBeforeDownload,
            onCheckedChange = { on -> viewModel.updateGeneral { it.copy(configureBeforeDownload = on) } }
        )
        SettingsSwitchItem(
            title = stringResource(R.string.p6_save_thumbnail_title),
            summary = stringResource(R.string.p6_save_thumbnail_summary),
            checked = settings.format.writeThumbnail,
            onCheckedChange = { on -> viewModel.updateFormat { it.copy(writeThumbnail = on) } }
        )
        SettingsSwitchItem(
            title = stringResource(R.string.p6_download_playlist_title),
            summary = stringResource(R.string.p6_download_playlist_summary),
            checked = settings.format.downloadPlaylist,
            onCheckedChange = { on -> viewModel.updateFormat { it.copy(downloadPlaylist = on) } }
        )
        SettingsSwitchItem(
            title = stringResource(R.string.p6_detailed_title),
            summary = stringResource(R.string.p6_detailed_summary),
            checked = g.detailedOutput,
            onCheckedChange = { on -> viewModel.updateGeneral { it.copy(detailedOutput = on) } }
        )
        SettingsSwitchItem(
            title = stringResource(R.string.p6_incognito_title),
            summary = stringResource(R.string.p6_incognito_summary),
            checked = g.incognito,
            onCheckedChange = { on -> viewModel.updateGeneral { it.copy(incognito = on) } }
        )
        SettingsSwitchItem(
            title = stringResource(R.string.p6_disable_preview_title),
            summary = stringResource(R.string.p6_disable_preview_summary),
            checked = g.disablePreview,
            onCheckedChange = { on -> viewModel.updateGeneral { it.copy(disablePreview = on) } }
        )
        SettingsSwitchItem(
            title = stringResource(R.string.p6_archive_title),
            summary = stringResource(R.string.p6_archive_summary),
            checked = g.downloadArchive,
            onCheckedChange = { on -> viewModel.updateGeneral { it.copy(downloadArchive = on) } }
        )
        SettingsClickItem(
            title = stringResource(R.string.p6_sponsorblock_title),
            summary = sponsorBlockLabel(g.sponsorBlockMode) + " — " + stringResource(R.string.p6_sponsorblock_summary),
            onClick = { sponsorDialog = true }
        )
        SettingsClickItem(
            title = stringResource(R.string.p6_sponsorblock_categories),
            summary = g.sponsorBlockCategories,
            enabled = g.sponsorBlockMode != SponsorBlockMode.OFF,
            onClick = { sponsorCategoriesDialog = true }
        )
        SettingsSliderItem(
            title = stringResource(R.string.settings_general_max_concurrent),
            value = g.maxConcurrentDownloads,
            range = SettingsLimits.CONCURRENT_DOWNLOADS,
            valueLabel = { it.toString() },
            onCommit = { n -> viewModel.updateGeneral { it.copy(maxConcurrentDownloads = n) } }
        )

        SettingsSectionHeader(stringResource(R.string.settings_general_ytdlp_title))
        SettingsClickItem(
            title = stringResource(R.string.settings_general_ytdlp_title),
            summary = when {
                version != null -> stringResource(R.string.settings_general_ytdlp_version, version.orEmpty())
                versionLoaded -> stringResource(R.string.p5_general_ytdlp_version_unknown)
                else -> stringResource(R.string.p5_general_ytdlp_checking_version)
            },
            onClick = { }
        )
        SettingsClickItem(
            title = stringResource(R.string.settings_general_ytdlp_channel),
            summary = channelLabel(g.ytDlpChannel),
            onClick = { channelDialog = true }
        )
        SettingsSwitchItem(
            title = stringResource(R.string.settings_general_ytdlp_auto_update),
            summary = stringResource(R.string.settings_general_ytdlp_auto_update_summary),
            checked = g.ytDlpAutoUpdate,
            onCheckedChange = { on ->
                // F-Droid build: yt-dlp updates are executable downloads, so
                // turning auto-update on first asks for explicit consent.
                if (on && BuildConfig.FDROID) ytDlpConsent = true
                else viewModel.updateGeneral { it.copy(ytDlpAutoUpdate = on) }
            }
        )

        val lastCheck = if (g.lastYtDlpUpdateCheckMillis > 0L) {
            stringResource(
                R.string.p5_general_ytdlp_last_check,
                DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT, locale)
                    .format(Date(g.lastYtDlpUpdateCheckMillis))
            )
        } else {
            stringResource(R.string.p5_general_ytdlp_never_checked)
        }
        val checking = updateState is YtDlpUpdateState.Checking
        val spinner: (@Composable () -> Unit)? = if (checking) {
            { CircularProgressIndicator(modifier = Modifier.size(24.dp), strokeWidth = 2.dp) }
        } else {
            null
        }
        SettingsClickItem(
            title = if (checking) stringResource(R.string.settings_general_ytdlp_updating)
            else stringResource(R.string.settings_general_ytdlp_update_now),
            summary = when (val s = updateState) {
                YtDlpUpdateState.Idle, YtDlpUpdateState.Checking -> lastCheck
                is YtDlpUpdateState.Updated ->
                    stringResource(R.string.settings_general_ytdlp_updated, s.version ?: stringResource(R.string.common_done))
                YtDlpUpdateState.UpToDate -> stringResource(R.string.settings_general_ytdlp_up_to_date)
                is YtDlpUpdateState.Failed -> stringResource(R.string.settings_general_ytdlp_update_failed)
            },
            icon = Icons.Outlined.Refresh,
            enabled = !checking,
            onClick = { viewModel.updateYtDlpNow() },
            trailing = spinner
        )

        SettingsResetItem(onReset = { viewModel.resetSection(SettingsSection.GENERAL) })
    }

    if (channelDialog) {
        SettingsChoiceDialog(
            title = stringResource(R.string.settings_general_ytdlp_channel),
            options = YtDlpChannel.values().toList(),
            selected = g.ytDlpChannel,
            label = { channelLabel(it) },
            onSelect = { c -> viewModel.updateGeneral { it.copy(ytDlpChannel = c) } },
            onDismiss = { channelDialog = false }
        )
    }

    if (ytDlpConsent) {
        AlertDialog(
            onDismissRequest = { ytDlpConsent = false },
            title = { Text(stringResource(R.string.fdroid_consent_ytdlp_title)) },
            text = { Text(stringResource(R.string.fdroid_consent_ytdlp_body)) },
            confirmButton = {
                TextButton(onClick = {
                    ytDlpConsent = false
                    viewModel.updateGeneral { it.copy(ytDlpAutoUpdate = true) }
                }) { Text(stringResource(R.string.fdroid_consent_agree)) }
            },
            dismissButton = {
                TextButton(onClick = { ytDlpConsent = false }) {
                    Text(stringResource(R.string.fdroid_consent_cancel))
                }
            }
        )
    }

    if (sponsorDialog) {
        SettingsChoiceDialog(
            title = stringResource(R.string.p6_sponsorblock_title),
            options = SponsorBlockMode.values().toList(),
            selected = g.sponsorBlockMode,
            label = { sponsorBlockLabel(it) },
            onSelect = { m -> viewModel.updateGeneral { it.copy(sponsorBlockMode = m) } },
            onDismiss = { sponsorDialog = false }
        )
    }

    if (sponsorCategoriesDialog) {
        SettingsTextDialog(
            title = stringResource(R.string.p6_sponsorblock_categories),
            initial = g.sponsorBlockCategories,
            hint = stringResource(R.string.p6_sponsorblock_categories_hint),
            validate = { text ->
                if (text.split(',').none { it.trim().isNotEmpty() }) {
                    FieldError(R.string.p6_sponsorblock_categories_error)
                } else null
            },
            onConfirm = { text ->
                val cleaned = text.split(',').map { it.trim() }.filter { it.isNotEmpty() }.joinToString(",")
                viewModel.updateGeneral { it.copy(sponsorBlockCategories = cleaned) }
            },
            onDismiss = { sponsorCategoriesDialog = false }
        )
    }
}

private fun isBatteryExempt(context: Context): Boolean =
    runCatching {
        val pm = context.getSystemService(Context.POWER_SERVICE) as PowerManager
        pm.isIgnoringBatteryOptimizations(context.packageName)
    }.getOrDefault(true)

private fun requestBatteryExemption(context: Context) {
    val direct = Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS)
        .setData(Uri.parse("package:" + context.packageName))
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    val opened = runCatching { context.startActivity(direct) }.isSuccess
    if (!opened) {
        runCatching {
            context.startActivity(
                Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS)
                    .setData(Uri.parse("package:" + context.packageName))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        }
    }
}
