package com.sahalikhon.yoink.feature

import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Fingerprint
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.PictureInPictureAlt
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.sahalikhon.yoink.R
import com.sahalikhon.yoink.ui.settings.components.SettingsClickItem
import com.sahalikhon.yoink.ui.settings.components.SettingsNote
import com.sahalikhon.yoink.ui.settings.components.SettingsPage
import com.sahalikhon.yoink.ui.settings.components.SettingsSectionHeader
import com.sahalikhon.yoink.ui.settings.components.SettingsSwitchItem

/**
 * Privacy page (beta.11): fingerprint/PIN app lock, floating download
 * button, and the private vault entry. All off by default.
 */
@Composable
fun PrivacySettingsScreen(onBack: () -> Unit, onOpenVault: () -> Unit) {
    val context = LocalContext.current
    var hasPin by remember { mutableStateOf(PrivacyStore.hasPin(context)) }
    var lockOn by remember { mutableStateOf(PrivacyStore.appLockEnabled(context)) }
    var floatingOn by remember { mutableStateOf(PrivacyStore.floatingEnabled(context)) }
    var overlayGranted by remember { mutableStateOf(Settings.canDrawOverlays(context)) }
    var settingPin by remember { mutableStateOf(false) }
    var pendingLockOn by remember { mutableStateOf(false) }
    var changingPin by remember { mutableStateOf(false) }
    var creatingNewPin by remember { mutableStateOf(false) }
    var verifyingLockOff by remember { mutableStateOf(false) }

    LifecycleResumeEffect(Unit) {
        hasPin = PrivacyStore.hasPin(context)
        lockOn = PrivacyStore.appLockEnabled(context)
        overlayGranted = Settings.canDrawOverlays(context)
        floatingOn = PrivacyStore.floatingEnabled(context)
        if (floatingOn && overlayGranted) FloatingButtonService.startIfEnabled(context)
        onPauseOrDispose { }
    }

    if (verifyingLockOff) {
        // Turning the app lock OFF needs the current PIN/fingerprint, so
        // someone holding the unlocked phone cannot just switch it off.
        PinGate(
            title = stringResource(R.string.b11_pin_title),
            onUnlocked = {
                verifyingLockOff = false
                PrivacyStore.setAppLockEnabled(context, false)
                lockOn = false
            }
        )
        return
    }
    if (settingPin) {
        // Verify-current mode, then create mode. The old PIN is only
        // replaced when the new one is actually set (setPin overwrites),
        // so backing out mid-change never leaves the vault unprotected.
        PinGate(
            title = stringResource(R.string.b11_pin_title),
            forceCreate = creatingNewPin,
            onUnlocked = {
                when {
                    changingPin -> {
                        changingPin = false
                        creatingNewPin = true
                    }
                    else -> {
                        settingPin = false
                        creatingNewPin = false
                        hasPin = true
                        if (pendingLockOn) {
                            pendingLockOn = false
                            PrivacyStore.setAppLockEnabled(context, true)
                            lockOn = true
                        }
                    }
                }
            }
        )
        return
    }

    SettingsPage(title = stringResource(R.string.b11_privacy_title), onBack = onBack) {
        SettingsSectionHeader(stringResource(R.string.b11_lock_section))
        SettingsSwitchItem(
            title = stringResource(R.string.b11_app_lock),
            summary = stringResource(R.string.b11_app_lock_summary),
            icon = Icons.Outlined.Fingerprint,
            checked = lockOn,
            onCheckedChange = { on ->
                if (on && !PrivacyStore.hasPin(context)) {
                    // Enable the lock only once a PIN actually exists;
                    // backing out of PIN creation must not arm it later.
                    settingPin = true
                    pendingLockOn = true
                } else if (!on && PrivacyStore.hasPin(context)) {
                    verifyingLockOff = true
                } else {
                    PrivacyStore.setAppLockEnabled(context, on)
                    lockOn = on
                }
            }
        )
        SettingsClickItem(
            title = stringResource(
                if (hasPin) R.string.b11_pin_change else R.string.b11_pin_set
            ),
            summary = stringResource(R.string.b11_pin_summary),
            icon = Icons.Outlined.Lock,
            onClick = {
                if (hasPin) {
                    changingPin = true
                    settingPin = true
                } else {
                    settingPin = true
                }
            }
        )
        if (!biometricAvailable(context)) {
            SettingsNote(stringResource(R.string.b11_biometric_unavailable))
        }

        Spacer(Modifier.height(8.dp))
        SettingsSectionHeader(stringResource(R.string.b11_vault_section))
        SettingsClickItem(
            title = stringResource(R.string.b11_vault_title),
            summary = stringResource(R.string.b11_vault_summary),
            icon = Icons.Outlined.Lock,
            onClick = onOpenVault
        )

        Spacer(Modifier.height(8.dp))
        SettingsSectionHeader(stringResource(R.string.b11_floating_section))
        SettingsSwitchItem(
            title = stringResource(R.string.b11_floating_title),
            summary = stringResource(R.string.b11_floating_summary),
            icon = Icons.Outlined.PictureInPictureAlt,
            checked = floatingOn,
            onCheckedChange = { on ->
                floatingOn = on
                PrivacyStore.setFloatingEnabled(context, on)
                if (on) {
                    if (Settings.canDrawOverlays(context)) {
                        FloatingButtonService.startIfEnabled(context)
                    } else {
                        runCatching {
                            context.startActivity(
                                Intent(
                                    Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                                    Uri.parse("package:" + context.packageName)
                                )
                            )
                        }
                    }
                } else {
                    FloatingButtonService.stop(context)
                }
            }
        )
        if (floatingOn && !overlayGranted) {
            SettingsNote(stringResource(R.string.b11_floating_permission_note))
        }
    }
}
