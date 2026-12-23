package com.sahalikhon.yoink.ui.settings

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.annotation.StringRes
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.sahalikhon.yoink.BuildConfig
import com.sahalikhon.yoink.R
import com.sahalikhon.yoink.data.model.AppSettings
import com.sahalikhon.yoink.ui.settings.components.SettingsClickItem
import com.sahalikhon.yoink.ui.settings.components.SettingsNote
import com.sahalikhon.yoink.ui.settings.components.SettingsPage
import com.sahalikhon.yoink.ui.settings.components.SettingsSectionHeader
import com.sahalikhon.yoink.ui.settings.components.SettingsSwitchItem
import com.sahalikhon.yoink.ui.components.YoinkLogo

private data class Credit(
    @StringRes val title: Int,
    @StringRes val license: Int,
    val url: String
)

/**
 * Everything Nabbo ships, links against, or downloads on demand (aria2c pack).
 * Licences: yt-dlp is The Unlicense; youtubedl-android is GPL-3.0; FFmpeg depends on the bundled build
 * (LGPL-2.1+, or GPL-2.0+ when built with GPL components); AndroidX, Compose, Material Icons, Coil and
 * Kotlin libraries are Apache-2.0.
 */
private val CREDITS = listOf(
    Credit(R.string.about_credit_ytdlp, R.string.p5_license_ytdlp, "https://github.com/yt-dlp/yt-dlp"),
    Credit(R.string.about_credit_youtubedl_android, R.string.p5_license_youtubedl_android, "https://github.com/yausername/youtubedl-android"),
    Credit(R.string.about_credit_ffmpeg, R.string.p5_license_ffmpeg, "https://ffmpeg.org/legal.html"),
    Credit(R.string.p6_credit_quickjs, R.string.p6_license_mit, "https://bellard.org/quickjs/"),
    Credit(R.string.about_credit_aria2, R.string.p5_license_gpl2, "https://aria2.github.io/"),
    Credit(R.string.about_credit_compose, R.string.p5_license_apache, "https://developer.android.com/jetpack/compose"),
    Credit(R.string.about_credit_androidx, R.string.p5_license_apache, "https://developer.android.com/jetpack/androidx"),
    Credit(R.string.about_credit_coil, R.string.p5_license_apache, "https://github.com/coil-kt/coil"),
    Credit(R.string.p5_credit_material_icons, R.string.p5_license_apache, "https://fonts.google.com/icons"),
    Credit(R.string.p5_credit_kotlin, R.string.p5_license_apache, "https://github.com/Kotlin/kotlinx.coroutines")
)

private data class LicenseText(val name: String, val url: String)

private val LICENSE_TEXTS = listOf(
    LicenseText("The Unlicense", "https://unlicense.org/"),
    LicenseText("GNU GPL v3.0", "https://www.gnu.org/licenses/gpl-3.0.html"),
    LicenseText("GNU GPL v2.0", "https://www.gnu.org/licenses/old-licenses/gpl-2.0.html"),
    LicenseText("GNU LGPL v2.1", "https://www.gnu.org/licenses/old-licenses/lgpl-2.1.html"),
    LicenseText("Apache License 2.0", "https://www.apache.org/licenses/LICENSE-2.0"),
    LicenseText("MIT License", "https://opensource.org/license/mit")
)

// Nabbo rename: repo + support site still live under the old Yoink name;
// update these two URLs when the GitHub repo / website are renamed.
private const val REPO_URL = "https://github.com/saha-likhon/Nabbo"
private const val SUPPORT_URL = "https://getnabbo.asf.run/support"
private const val SUPPORTED_SITES_URL = "https://github.com/yt-dlp/yt-dlp/blob/master/supportedsites.md"

private fun openLink(context: Context, url: String) {
    val ok = runCatching {
        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }.isSuccess
    if (!ok) Toast.makeText(context, context.getString(R.string.p5_open_link_failed), Toast.LENGTH_SHORT).show()
}

@Composable
fun AboutScreen(settings: AppSettings, viewModel: SettingsViewModel, onBack: () -> Unit) {
    val context = LocalContext.current
    var licensesDialog by rememberSaveable { mutableStateOf(false) }
    var crashLogDialog by rememberSaveable { mutableStateOf(false) }
    val ytDlpVersion by viewModel.ytDlpVersion.collectAsStateWithLifecycle()
    val ytDlpLoaded by viewModel.ytDlpVersionLoaded.collectAsStateWithLifecycle()
    LaunchedEffect(Unit) { viewModel.refreshYtDlpVersion() }

    SettingsPage(title = stringResource(R.string.about_title), onBack = onBack) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp, vertical = 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            YoinkLogo(size = 72.dp)
            Text(stringResource(R.string.app_name), style = MaterialTheme.typography.headlineSmall)
            Text(
                stringResource(R.string.app_tagline),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary
            )
            Text(
                stringResource(R.string.about_version, BuildConfig.VERSION_NAME) + " · " +
                    stringResource(R.string.about_build, BuildConfig.VERSION_CODE),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                stringResource(R.string.about_description),
                style = MaterialTheme.typography.bodyMedium,
                textAlign = TextAlign.Center
            )
            Text(
                stringResource(R.string.p5_about_developer),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary
            )
            Text(
                when {
                    ytDlpVersion != null -> stringResource(R.string.p6_about_ytdlp_version, ytDlpVersion.orEmpty())
                    ytDlpLoaded -> stringResource(R.string.p6_about_ytdlp_unknown)
                    else -> stringResource(R.string.p5_general_ytdlp_checking_version)
                },
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        // F-Droid build: updates come from F-Droid, no GitHub release check.
        if (!BuildConfig.FDROID) {
            SettingsSwitchItem(
                title = stringResource(R.string.p6_about_auto_update_title),
                summary = stringResource(R.string.p6_about_auto_update_summary),
                checked = settings.general.appAutoUpdateCheck,
                onCheckedChange = { on -> viewModel.updateGeneral { it.copy(appAutoUpdateCheck = on) } }
            )
        }
        SettingsSectionHeader(stringResource(R.string.support_title))
        SettingsNote(stringResource(R.string.support_summary))
        SettingsClickItem(
            title = stringResource(R.string.support_open),
            summary = SUPPORT_URL,
            onClick = { openLink(context, SUPPORT_URL) },
            trailing = {
                Icon(Icons.AutoMirrored.Outlined.OpenInNew, contentDescription = null, modifier = Modifier.size(18.dp))
            }
        )

        SettingsClickItem(
            title = stringResource(R.string.p6_about_readme),
            summary = stringResource(R.string.p6_about_readme_summary),
            onClick = { openLink(context, REPO_URL) },
            trailing = {
                Icon(Icons.AutoMirrored.Outlined.OpenInNew, contentDescription = null, modifier = Modifier.size(18.dp))
            }
        )
        SettingsClickItem(
            title = stringResource(R.string.p6_about_latest_release),
            summary = stringResource(R.string.p6_about_latest_release_summary),
            onClick = { openLink(context, REPO_URL + "/releases/latest") },
            trailing = {
                Icon(Icons.AutoMirrored.Outlined.OpenInNew, contentDescription = null, modifier = Modifier.size(18.dp))
            }
        )
        SettingsClickItem(
            title = stringResource(R.string.p6_about_issues),
            summary = stringResource(R.string.p6_about_issues_summary),
            onClick = { openLink(context, REPO_URL + "/issues") },
            trailing = {
                Icon(Icons.AutoMirrored.Outlined.OpenInNew, contentDescription = null, modifier = Modifier.size(18.dp))
            }
        )

        SettingsSectionHeader(stringResource(R.string.about_credits))
        SettingsNote(stringResource(R.string.about_credits_summary))
        CREDITS.forEach { credit ->
            SettingsClickItem(
                title = stringResource(credit.title),
                summary = stringResource(R.string.p5_license_label, stringResource(credit.license)),
                onClick = { openLink(context, credit.url) },
                trailing = {
                    Icon(Icons.AutoMirrored.Outlined.OpenInNew, contentDescription = null, modifier = Modifier.size(18.dp))
                }
            )
        }

        SettingsClickItem(
            title = stringResource(R.string.about_licenses),
            onClick = { licensesDialog = true }
        )
        SettingsClickItem(
            title = stringResource(R.string.about_supported_sites),
            summary = stringResource(R.string.about_supported_sites_summary),
            onClick = { openLink(context, SUPPORTED_SITES_URL) }
        )

        SettingsClickItem(
            title = "Crash / error log",
            summary = "View or share the last recorded crash or download error",
            onClick = { crashLogDialog = true }
        )

        SettingsNote(stringResource(R.string.about_disclaimer))
        SettingsNote(stringResource(R.string.about_independent))
    }

    if (crashLogDialog) {
        val logText = rememberSaveable {
            com.sahalikhon.yoink.util.CrashLog.read(context)
        }
        AlertDialog(
            onDismissRequest = { crashLogDialog = false },
            title = { Text("Crash / error log") },
            text = {
                Text(
                    logText.ifBlank { "No crash or error recorded yet." },
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.heightIn(max = 420.dp)
                        .verticalScroll(rememberScrollState())
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    val send = Intent(Intent.ACTION_SEND).apply {
                        type = "text/plain"
                        putExtra(Intent.EXTRA_SUBJECT, "Nabbo crash log")
                        putExtra(Intent.EXTRA_TEXT, logText)
                    }
                    runCatching {
                        context.startActivity(
                            Intent.createChooser(send, "Share crash log")
                                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        )
                    }
                }) { Text("Share") }
            },
            dismissButton = {
                TextButton(onClick = { crashLogDialog = false }) {
                    Text(stringResource(R.string.common_close))
                }
            }
        )
    }

    if (licensesDialog) {
        AlertDialog(
            onDismissRequest = { licensesDialog = false },
            title = { Text(stringResource(R.string.about_licenses)) },
            text = {
                Column {
                    Text(
                        stringResource(R.string.p5_licenses_dialog_body),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    LICENSE_TEXTS.forEach { lic ->
                        TextButton(onClick = { openLink(context, lic.url) }) { Text(lic.name) }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { licensesDialog = false }) { Text(stringResource(R.string.common_close)) }
            }
        )
    }
}
