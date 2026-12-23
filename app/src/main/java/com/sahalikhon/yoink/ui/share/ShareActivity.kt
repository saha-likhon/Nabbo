package com.sahalikhon.yoink.ui.share

import android.content.Intent
import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.outlined.Audiotrack
import androidx.compose.material.icons.outlined.ContentPaste
import androidx.compose.material.icons.outlined.Videocam
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.sahalikhon.yoink.MainActivity
import com.sahalikhon.yoink.R
import com.sahalikhon.yoink.data.model.AppSettings
import com.sahalikhon.yoink.data.model.DownloadMode
import com.sahalikhon.yoink.di.appContainer
import com.sahalikhon.yoink.feature.PinGate
import com.sahalikhon.yoink.feature.PrivacyStore
import com.sahalikhon.yoink.ui.theme.YoinkTheme
import com.sahalikhon.yoink.ui.components.YoinkLogo
import com.sahalikhon.yoink.ui.components.isYoinkDarkTheme
import kotlinx.coroutines.delay

/**
 * Quick-download sheet for ACTION_SEND (text/plain) intents.
 * Registered in the manifest with Theme.Yoink.Share (translucent), so only the card is drawn.
 * Uses the main YoinkTheme, so palette/dynamic colour/dark/pure-black all match the app.
 */
class ShareActivity : AppCompatActivity() {

    private val viewModel: ShareViewModel by viewModels {
        ShareViewModel.factory(applicationContext.appContainer)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        // A recreated activity (rotation, language change) keeps the ViewModel state; only parse fresh intents.
        if (savedInstanceState == null) viewModel.handleIntent(intent)

        val settingsFlow = applicationContext.appContainer.settingsRepository.settings
        setContent {
            // Draw nothing until the saved theme is known (no light flash for dark users).
            val settings by settingsFlow.collectAsStateWithLifecycle<AppSettings?>(initialValue = null)
            val state by viewModel.state.collectAsStateWithLifecycle()

            LaunchedEffect(state.phase) {
                if (state.phase == SharePhase.ADDED) {
                    delay(1_000)
                    finish()
                }
            }

            settings?.let { s ->
                YoinkTheme(look = s.lookAndFeel) {
                    // App lock must cover the share sheet too, otherwise
                    // anyone can enqueue downloads without the PIN.
                    var unlocked by remember {
                        mutableStateOf(!PrivacyStore.appLockEnabled(this@ShareActivity))
                    }
                    if (!unlocked) {
                        PinGate(
                            title = stringResource(R.string.b11_pin_title),
                            onUnlocked = { unlocked = true }
                        )
                    } else ShareSheet(
                        state = state,
                        defaultMode = s.format.defaultMode,
                        hasCommandTemplate = s.command.selectedTemplate != null,
                        onUrlChange = viewModel::onUrlChange,
                        onPaste = viewModel::onPaste,
                        onSubmit = viewModel::submit,
                        onMoreOptions = { openInApp(state.url) },
                        onDismiss = { finish() }
                    )
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        viewModel.handleIntent(intent)
    }

    /** Hands the link to the full download sheet in MainActivity (Part 4 reads ACTION_SEND / EXTRA_TEXT). */
    private fun openInApp(url: String) {
        val open = Intent(this, MainActivity::class.java)
            .setAction(Intent.ACTION_SEND)
            .setType("text/plain")
            .putExtra(Intent.EXTRA_TEXT, url)
        startActivity(open)
        finish()
    }
}

@Composable
private fun ShareSheet(
    state: ShareUiState,
    defaultMode: DownloadMode,
    hasCommandTemplate: Boolean,
    onUrlChange: (String) -> Unit,
    onPaste: (CharSequence?) -> Unit,
    onSubmit: (DownloadMode) -> Unit,
    onMoreOptions: () -> Unit,
    onDismiss: () -> Unit
) {
    val clipboard = LocalClipboardManager.current
    val noRipple = remember { MutableInteractionSource() }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.32f))
            .clickable(interactionSource = noRipple, indication = null, onClick = onDismiss),
        contentAlignment = Alignment.BottomCenter
    ) {
        Surface(
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 3.dp,
            shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
            modifier = Modifier
                .fillMaxWidth()
                .imePadding()
                // Swallow taps so touching the card does not dismiss the activity.
                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { }
        ) {
            Column(
                modifier = Modifier
                    .navigationBarsPadding()
                    .padding(horizontal = 20.dp, vertical = 20.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (!isYoinkDarkTheme()) YoinkLogo(size = 28.dp)
                    Text(stringResource(R.string.share_title), style = MaterialTheme.typography.titleMedium)
                }

                when (state.phase) {
                    SharePhase.LOADING -> CircularProgressIndicator(modifier = Modifier.size(28.dp), strokeWidth = 3.dp)

                    SharePhase.ADDING -> Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        CircularProgressIndicator(modifier = Modifier.size(24.dp), strokeWidth = 2.dp)
                        Text(stringResource(R.string.p5_share_adding))
                    }

                    SharePhase.ADDED -> Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Icon(Icons.Filled.CheckCircle, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                        Text(stringResource(R.string.share_added))
                    }

                    SharePhase.INPUT -> {
                        OutlinedTextField(
                            value = state.url,
                            onValueChange = onUrlChange,
                            label = { Text(stringResource(R.string.p5_share_link_label)) },
                            placeholder = { Text(stringResource(R.string.home_hint_url)) },
                            singleLine = true,
                            isError = state.error != null,
                            supportingText = {
                                val message = when {
                                    state.error == ShareError.NO_LINK -> stringResource(R.string.share_no_link)
                                    state.error == ShareError.INVALID_URL -> stringResource(R.string.home_error_invalid_url)
                                    state.error == ShareError.FAILED -> stringResource(R.string.error_generic)
                                    state.error == ShareError.NO_TEMPLATE -> stringResource(R.string.fixb_no_command_template)
                                    state.duplicateWarning -> stringResource(R.string.p5_share_duplicate)
                                    else -> null
                                }
                                if (message != null) Text(message)
                            },
                            trailingIcon = {
                                IconButton(onClick = { onPaste(clipboard.getText()?.text) }) {
                                    Icon(
                                        Icons.Outlined.ContentPaste,
                                        contentDescription = stringResource(R.string.cd_paste_link)
                                    )
                                }
                            },
                            modifier = Modifier.fillMaxWidth()
                        )

                        if (defaultMode == DownloadMode.COMMAND) {
                            // COMMAND default: run the selected template, or say
                            // plainly that none is selected. Never silently VIDEO.
                            if (!hasCommandTemplate) {
                                Text(
                                    stringResource(R.string.fixb_no_command_template),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.error
                                )
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.fillMaxWidth()) {
                                Button(
                                    onClick = { onSubmit(DownloadMode.COMMAND) },
                                    enabled = hasCommandTemplate,
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Text(stringResource(R.string.sheet_mode_command))
                                }
                                FilledTonalButton(
                                    onClick = { onSubmit(DownloadMode.VIDEO) },
                                    modifier = Modifier.weight(1f)
                                ) {
                                    ModeLabel(audio = false)
                                }
                                FilledTonalButton(
                                    onClick = { onSubmit(DownloadMode.AUDIO) },
                                    modifier = Modifier.weight(1f)
                                ) {
                                    ModeLabel(audio = true)
                                }
                            }
                        } else {
                            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.fillMaxWidth()) {
                                val videoModifier = Modifier.weight(1f)
                                val audioModifier = Modifier.weight(1f)
                                if (defaultMode == DownloadMode.AUDIO) {
                                    Button(onClick = { onSubmit(DownloadMode.AUDIO) }, modifier = audioModifier) {
                                        ModeLabel(audio = true)
                                    }
                                    FilledTonalButton(onClick = { onSubmit(DownloadMode.VIDEO) }, modifier = videoModifier) {
                                        ModeLabel(audio = false)
                                    }
                                } else {
                                    Button(onClick = { onSubmit(DownloadMode.VIDEO) }, modifier = videoModifier) {
                                        ModeLabel(audio = false)
                                    }
                                    FilledTonalButton(onClick = { onSubmit(DownloadMode.AUDIO) }, modifier = audioModifier) {
                                        ModeLabel(audio = true)
                                    }
                                }
                            }
                        }

                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            TextButton(onClick = onDismiss) { Text(stringResource(R.string.p5_share_dismiss)) }
                            TextButton(onClick = onMoreOptions, enabled = state.url.isNotBlank()) {
                                Text(stringResource(R.string.share_choose_options))
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ModeLabel(audio: Boolean) {
    Icon(
        if (audio) Icons.Outlined.Audiotrack else Icons.Outlined.Videocam,
        contentDescription = null,
        modifier = Modifier.size(18.dp)
    )
    Text(
        stringResource(if (audio) R.string.p5_share_audio else R.string.p5_share_video),
        modifier = Modifier.padding(start = 8.dp)
    )
}
