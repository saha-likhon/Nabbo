package com.sahalikhon.yoink.ui.settings

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.sahalikhon.yoink.BuildConfig
import com.sahalikhon.yoink.R
import com.sahalikhon.yoink.data.model.AppSettings
import com.sahalikhon.yoink.data.model.SettingsLimits
import com.sahalikhon.yoink.ui.settings.components.FieldError
import com.sahalikhon.yoink.ui.settings.components.SettingsClickItem
import com.sahalikhon.yoink.ui.settings.components.SettingsPage
import com.sahalikhon.yoink.ui.settings.components.SettingsResetItem
import com.sahalikhon.yoink.ui.settings.components.SettingsSliderItem
import com.sahalikhon.yoink.ui.settings.components.SettingsSwitchItem
import com.sahalikhon.yoink.ui.settings.components.SettingsTextDialog

private enum class NetworkDialog { RATE_LIMIT, PROXY }

private val PROXY_PATTERN = Regex("""^[A-Za-z][A-Za-z0-9+.-]*://\S+$""")

/** Hides "user:password@" so credentials never show in the summary line. */
private fun maskProxy(proxy: String): String = proxy.replace(Regex("""(://)[^/@\s]+@"""), "$1•••@")

@Composable
fun NetworkSettingsScreen(
    settings: AppSettings,
    viewModel: SettingsViewModel,
    onBack: () -> Unit
) {
    val n = settings.network
    val context = LocalContext.current
    var dialog by rememberSaveable { mutableStateOf<NetworkDialog?>(null) }
    var aria2Consent by rememberSaveable { mutableStateOf(false) }
    val close = { dialog = null }
    val cookiesLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) viewModel.importCookies(uri)
    }
    val cookiesMessage by viewModel.cookiesMessage.collectAsStateWithLifecycle()

    SettingsPage(title = stringResource(R.string.settings_section_network), onBack = onBack) {
        SettingsSwitchItem(
            title = stringResource(R.string.p6_network_cellular_title),
            summary = stringResource(R.string.p6_network_cellular_summary),
            checked = !n.wifiOnly,
            onCheckedChange = { on -> viewModel.updateNetwork { it.copy(wifiOnly = !on) } }
        )
        SettingsSwitchItem(
            title = stringResource(R.string.p6_network_aria2_title),
            summary = stringResource(R.string.p6_network_aria2_summary),
            checked = n.useAria2,
            onCheckedChange = { on ->
                // F-Droid build: the aria2 pack is an executable download, so
                // turning it on first asks for explicit consent.
                if (on && BuildConfig.FDROID) aria2Consent = true
                else viewModel.updateNetwork { it.copy(useAria2 = on) }
            }
        )
        SettingsSwitchItem(
            title = stringResource(R.string.settings_network_force_ipv4),
            summary = stringResource(R.string.settings_network_force_ipv4_summary),
            checked = n.forceIpv4,
            onCheckedChange = { on -> viewModel.updateNetwork { it.copy(forceIpv4 = on) } }
        )

        // F-Droid build has no statistics sender compiled in, so no switch.
        if (!BuildConfig.FDROID) {
            SettingsSwitchItem(
                title = stringResource(R.string.settings_network_share_statistics),
                checked = n.shareStatistics,
                onCheckedChange = { on -> viewModel.updateNetwork { it.copy(shareStatistics = on) } }
            )
        }

        SettingsClickItem(
            title = stringResource(R.string.settings_network_rate_limit),
            summary = if (n.rateLimitKbps == 0) stringResource(R.string.settings_network_rate_limit_none)
            else stringResource(R.string.p5_network_rate_limit_value, n.rateLimitKbps),
            onClick = { dialog = NetworkDialog.RATE_LIMIT }
        )
        SettingsClickItem(
            title = stringResource(R.string.settings_network_proxy),
            summary = if (n.proxy.isBlank()) stringResource(R.string.p5_network_proxy_none) else maskProxy(n.proxy),
            onClick = { dialog = NetworkDialog.PROXY }
        )

        SettingsSliderItem(
            title = stringResource(R.string.settings_network_fragments),
            value = n.concurrentFragments,
            range = SettingsLimits.CONCURRENT_FRAGMENTS,
            valueLabel = { it.toString() },
            onCommit = { v -> viewModel.updateNetwork { it.copy(concurrentFragments = v) } }
        )
        SettingsSliderItem(
            title = stringResource(R.string.settings_network_retries),
            value = n.retries,
            range = SettingsLimits.RETRIES,
            valueLabel = { it.toString() },
            onCommit = { v -> viewModel.updateNetwork { it.copy(retries = v) } }
        )
        SettingsSliderItem(
            title = stringResource(R.string.p5_network_timeout),
            value = n.socketTimeoutSeconds,
            range = SettingsLimits.SOCKET_TIMEOUT_SECONDS,
            valueLabel = { v -> context.getString(R.string.p5_network_seconds, v) },
            onCommit = { v -> viewModel.updateNetwork { it.copy(socketTimeoutSeconds = v) } }
        )

        SettingsClickItem(
            title = stringResource(R.string.settings_network_cookies),
            summary = n.cookiesFileName ?: stringResource(R.string.settings_network_cookies_summary),
            onClick = { cookiesLauncher.launch(arrayOf("text/plain", "*/*")) }
        )
        if (n.cookiesFilePath != null) {
            SettingsClickItem(
                title = stringResource(R.string.settings_network_cookies_remove),
                summary = n.cookiesFileName,
                onClick = { viewModel.removeCookies() }
            )
        }

        SettingsResetItem(onReset = { viewModel.resetSection(SettingsSection.NETWORK) })
    }

    when (dialog) {
        NetworkDialog.RATE_LIMIT -> SettingsTextDialog(
            title = stringResource(R.string.settings_network_rate_limit),
            initial = n.rateLimitKbps.toString(),
            hint = stringResource(R.string.p5_network_rate_limit_dialog_hint),
            keyboardType = KeyboardType.Number,
            validate = { text ->
                val v = text.trim().toIntOrNull()
                if (v == null || v < 0 || v > SettingsLimits.MAX_RATE_LIMIT_KBPS) {
                    FieldError(R.string.p5_network_rate_limit_error, listOf(SettingsLimits.MAX_RATE_LIMIT_KBPS))
                } else null
            },
            onConfirm = { text ->
                val v = text.trim().toIntOrNull() ?: 0
                viewModel.updateNetwork { it.copy(rateLimitKbps = v) }
            },
            onDismiss = close
        )
        NetworkDialog.PROXY -> SettingsTextDialog(
            title = stringResource(R.string.settings_network_proxy_url),
            initial = n.proxy,
            label = stringResource(R.string.settings_network_proxy),
            hint = stringResource(R.string.p5_network_proxy_dialog_hint),
            keyboardType = KeyboardType.Uri,
            validate = { text ->
                val t = text.trim()
                if (t.isNotEmpty() && !PROXY_PATTERN.matches(t)) FieldError(R.string.p5_network_proxy_error) else null
            },
            onConfirm = { text -> viewModel.updateNetwork { it.copy(proxy = text.trim()) } },
            onDismiss = close
        )
        null -> Unit
    }

    if (aria2Consent) {
        AlertDialog(
            onDismissRequest = { aria2Consent = false },
            title = { Text(stringResource(R.string.fdroid_consent_aria2_title)) },
            text = { Text(stringResource(R.string.fdroid_consent_aria2_body)) },
            confirmButton = {
                TextButton(onClick = {
                    aria2Consent = false
                    viewModel.updateNetwork { it.copy(useAria2 = true) }
                }) { Text(stringResource(R.string.fdroid_consent_agree)) }
            },
            dismissButton = {
                TextButton(onClick = { aria2Consent = false }) {
                    Text(stringResource(R.string.fdroid_consent_cancel))
                }
            }
        )
    }

    cookiesMessage?.let { messageRes ->
        AlertDialog(
            onDismissRequest = { viewModel.clearCookiesMessage() },
            text = { Text(stringResource(messageRes)) },
            confirmButton = {
                TextButton(onClick = { viewModel.clearCookiesMessage() }) {
                    Text(stringResource(R.string.common_close))
                }
            }
        )
    }
}
