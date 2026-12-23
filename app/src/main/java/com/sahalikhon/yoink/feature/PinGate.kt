package com.sahalikhon.yoink.feature

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.hardware.biometrics.BiometricManager
import android.hardware.biometrics.BiometricPrompt
import android.os.Build
import android.os.CancellationSignal
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Fingerprint
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.sahalikhon.yoink.R

/** True when the device has usable fingerprint/face unlock (platform API, API 28+). */
fun biometricAvailable(context: Context): Boolean {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) return false
    val manager = context.getSystemService(BiometricManager::class.java) ?: return false
    return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
        manager.canAuthenticate(BiometricManager.Authenticators.BIOMETRIC_WEAK) ==
            BiometricManager.BIOMETRIC_SUCCESS
    } else {
        @Suppress("DEPRECATION")
        manager.canAuthenticate() == BiometricManager.BIOMETRIC_SUCCESS
    }
}

private fun Context.findActivity(): Activity? {
    var ctx: Context? = this
    while (ctx is ContextWrapper) {
        if (ctx is Activity) return ctx
        ctx = ctx.baseContext
    }
    return null
}

/** Shows the system fingerprint/face prompt. PIN stays available as fallback. */
fun promptBiometric(context: Context, onSuccess: () -> Unit) {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) return
    val activity = context.findActivity() ?: return
    val prompt = BiometricPrompt.Builder(activity)
        .setTitle(context.getString(R.string.b11_unlock_title))
        .setSubtitle(context.getString(R.string.b11_unlock_subtitle))
        .apply {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                setAllowedAuthenticators(
                    BiometricManager.Authenticators.BIOMETRIC_WEAK or
                        BiometricManager.Authenticators.DEVICE_CREDENTIAL
                )
            } else {
                setNegativeButton(
                    context.getString(R.string.common_cancel),
                    activity.mainExecutor
                ) { _, _ -> }
            }
        }
        .build()
    prompt.authenticate(
        CancellationSignal(),
        activity.mainExecutor,
        object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult?) {
                onSuccess()
            }
        }
    )
}

/**
 * Full-screen PIN entry used by the app lock and the vault. When no PIN exists
 * yet it becomes a "create PIN" form (enter twice). Fingerprint is offered
 * automatically when available and a PIN already exists.
 */
@Composable
fun PinGate(
    title: String,
    onUnlocked: () -> Unit,
    modifier: Modifier = Modifier,
    forceCreate: Boolean = false
) {
    val context = LocalContext.current
    val creating = forceCreate || !PrivacyStore.hasPin(context)
    var pin by remember { mutableStateOf("") }
    var confirmPin by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    val wrongPin = stringResource(R.string.b11_pin_wrong)
    val pinShort = stringResource(R.string.b11_pin_short)
    val pinMismatch = stringResource(R.string.b11_pin_mismatch)

    LaunchedEffect(Unit) {
        if (!creating && biometricAvailable(context)) {
            promptBiometric(context, onUnlocked)
        }
    }

    Column(
        modifier = modifier.fillMaxSize().padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Icon(
            Icons.Outlined.Lock,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary
        )
        Spacer(Modifier.height(12.dp))
        Text(title, style = MaterialTheme.typography.headlineSmall, textAlign = TextAlign.Center)
        Spacer(Modifier.height(8.dp))
        Text(
            stringResource(if (creating) R.string.b11_pin_create_body else R.string.b11_pin_enter_body),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center
        )
        Spacer(Modifier.height(20.dp))
        Column(Modifier.widthIn(max = 320.dp).fillMaxWidth()) {
            OutlinedTextField(
                value = pin,
                onValueChange = { pin = it.filter { c -> c.isDigit() }.take(8); error = null },
                label = { Text(stringResource(R.string.b11_pin_label)) },
                singleLine = true,
                visualTransformation = PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                isError = error != null,
                modifier = Modifier.fillMaxWidth()
            )
            if (creating) {
                Spacer(Modifier.height(12.dp))
                OutlinedTextField(
                    value = confirmPin,
                    onValueChange = { confirmPin = it.filter { c -> c.isDigit() }.take(8); error = null },
                    label = { Text(stringResource(R.string.b11_pin_confirm_label)) },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                    isError = error != null,
                    modifier = Modifier.fillMaxWidth()
                )
            }
            error?.let {
                Spacer(Modifier.height(8.dp))
                Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
            }
            Spacer(Modifier.height(16.dp))
            Button(
                onClick = {
                    when {
                        pin.length < 4 -> error = pinShort
                        creating && pin != confirmPin -> error = pinMismatch
                        creating -> {
                            PrivacyStore.setPin(context, pin)
                            onUnlocked()
                        }
                        PrivacyStore.checkPin(context, pin) -> onUnlocked()
                        else -> {
                            val left = PrivacyStore.pinLockSecondsLeft(context)
                            error = if (left > 0) {
                                context.getString(R.string.b11_pin_locked, left)
                            } else wrongPin
                            pin = ""
                        }
                    }
                },
                modifier = Modifier.fillMaxWidth().height(52.dp)
            ) {
                Text(stringResource(if (creating) R.string.b11_pin_create else R.string.b11_unlock))
            }
            if (!creating && biometricAvailable(context)) {
                Spacer(Modifier.height(12.dp))
                OutlinedButton(
                    onClick = { promptBiometric(context, onUnlocked) },
                    modifier = Modifier.fillMaxWidth().height(52.dp)
                ) {
                    Icon(Icons.Outlined.Fingerprint, contentDescription = null)
                    Spacer(Modifier.widthIn(min = 8.dp))
                    Text(stringResource(R.string.b11_use_fingerprint))
                }
            }
        }
    }
}
