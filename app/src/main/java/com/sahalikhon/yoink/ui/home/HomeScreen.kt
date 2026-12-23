package com.sahalikhon.yoink.ui.home

import androidx.compose.foundation.Image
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.outlined.ContentPaste
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.sahalikhon.yoink.R
import com.sahalikhon.yoink.data.local.DownloadEntity
import com.sahalikhon.yoink.data.model.DownloadStatus
import com.sahalikhon.yoink.data.model.DownloadMode
import com.sahalikhon.yoink.di.AppContainer
import com.sahalikhon.yoink.ui.components.readClipboardText
import com.sahalikhon.yoink.ui.components.rememberAppLocale
import com.sahalikhon.yoink.ui.components.rememberNotificationGate
import com.sahalikhon.yoink.ui.download.DownloadSheet
import com.sahalikhon.yoink.util.FormatUtils
import com.sahalikhon.yoink.ui.components.YoinkLogo
import com.sahalikhon.yoink.ui.components.isYoinkDarkTheme

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(
    container: AppContainer,
    viewModel: HomeViewModel,
    onOpenQueue: () -> Unit,
    onOpenCookiesSettings: () -> Unit = {}
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val activeCount by viewModel.activeCount.collectAsStateWithLifecycle()
    val activeItems by viewModel.activeItems.collectAsStateWithLifecycle()

    val context = LocalContext.current
    val focusManager = LocalFocusManager.current
    val haptic = LocalHapticFeedback.current
    val snackbarHost = remember { SnackbarHostState() }
    val gate = rememberNotificationGate()
    var gating by remember { mutableStateOf(false) }
    val currentSettings by rememberUpdatedState(settings)
    val currentOnOpenQueue by rememberUpdatedState(onOpenQueue)

    // Clipboard: offered (never auto-filled) on resume and when the window gains focus
    // (Android 10+ only lets the focused app read the clipboard).
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { viewModel.onClipboardText(context.readClipboardText()) }
    val windowFocused = LocalWindowInfo.current.isWindowFocused
    LaunchedEffect(windowFocused) {
        if (windowFocused) viewModel.onClipboardText(context.readClipboardText())
    }

    LaunchedEffect(viewModel) {
        viewModel.messages.collect { message ->
            val text = when (message) {
                is HomeMessage.Added -> {
                    if (currentSettings.interfaceSettings.hapticFeedback) {
                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                    }
                    val base = if (message.count > 1 || message.expanded) {
                        context.getString(R.string.p4_common_added_many, message.count)
                    } else {
                        context.getString(R.string.toast_added_to_queue)
                    }
                    if (message.notificationsDenied) base + " " + context.getString(R.string.p4_common_notifications_denied) else base
                }
                is HomeMessage.Error -> context.getString(message.messageRes)
                HomeMessage.ClipboardEmpty -> context.getString(R.string.toast_clipboard_empty)
            }
            val action = if (message is HomeMessage.Added) context.getString(R.string.p4_home_view_queue) else null
            val result = snackbarHost.showSnackbar(message = text, actionLabel = action, duration = SnackbarDuration.Long)
            if (result == SnackbarResult.ActionPerformed) currentOnOpenQueue()
        }
    }

    val submit: () -> Unit = {
        if (!gating && !state.adding) {
            val url = viewModel.validate()
            if (url != null) {
                focusManager.clearFocus()
                // Configure-before-download off also skips the sheet, except for
                // Command defaults, which go through the sheet so the selected
                // template is applied (the sheet then starts on its own).
                val commandWithoutTemplate =
                    currentSettings.format.defaultMode == DownloadMode.COMMAND &&
                        currentSettings.command.selectedTemplate == null
                val skipSheet = !commandWithoutTemplate &&
                    (currentSettings.interfaceSettings.quickDownload ||
                        (!currentSettings.general.configureBeforeDownload &&
                            currentSettings.format.defaultMode != DownloadMode.COMMAND))
                if (skipSheet) {
                    if (currentSettings.general.notificationsEnabled) {
                        gating = true
                        gate { granted ->
                            gating = false
                            viewModel.quickDownload(url, granted)
                        }
                    } else {
                        viewModel.quickDownload(url, true)
                    }
                } else {
                    viewModel.openSheet(url)
                }
            }
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (!isYoinkDarkTheme()) {
                            YoinkLogo(size = 32.dp)
                            Spacer(Modifier.width(8.dp))
                        }
                        Text(stringResource(R.string.app_name), style = MaterialTheme.typography.titleLarge)
                    }
                },
                actions = {
                    val queueCd = if (activeCount > 0) {
                        stringResource(R.string.p4_nav_queue_active_cd, activeCount)
                    } else {
                        stringResource(R.string.nav_queue)
                    }
                    IconButton(onClick = onOpenQueue, modifier = Modifier.size(48.dp)) {
                        BadgedBox(badge = { if (activeCount > 0) Badge { Text(activeCount.toString()) } }) {
                            Icon(Icons.Outlined.Download, contentDescription = queueCd)
                        }
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background)
            )
        },
        snackbarHost = { SnackbarHost(snackbarHost) }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 12.dp)
        ) {
            Text(
                stringResource(R.string.home_headline),
                style = MaterialTheme.typography.headlineMedium
            )
            Spacer(Modifier.height(4.dp))
            Text(
                stringResource(R.string.home_subtitle),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(20.dp))

            OutlinedTextField(
                value = state.input,
                onValueChange = viewModel::onInputChange,
                modifier = Modifier.fillMaxWidth(),
                placeholder = { Text(stringResource(R.string.home_hint_url)) },
                singleLine = true,
                shape = RoundedCornerShape(16.dp),
                isError = state.showError,
                supportingText = if (state.showError) {
                    { Text(stringResource(R.string.home_error_invalid_url)) }
                } else null,
                trailingIcon = if (state.input.isNotEmpty()) {
                    {
                        IconButton(onClick = viewModel::clear, modifier = Modifier.size(48.dp)) {
                            Icon(Icons.Filled.Clear, contentDescription = stringResource(R.string.cd_clear_link))
                        }
                    }
                } else null,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Go),
                keyboardActions = KeyboardActions(onGo = { submit() })
            )
            Spacer(Modifier.height(8.dp))

            ClipboardOffer(
                url = state.clipboardOffer,
                onUse = viewModel::useClipboardOffer,
                onDismiss = viewModel::dismissClipboardOffer
            )

            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedButton(
                    onClick = { viewModel.paste(context.readClipboardText()) },
                    modifier = Modifier.heightIn(min = 52.dp)
                ) {
                    Icon(Icons.Outlined.ContentPaste, contentDescription = stringResource(R.string.cd_paste_link))
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(R.string.home_paste))
                }
                Button(
                    onClick = submit,
                    enabled = !gating && !state.adding,
                    modifier = Modifier.weight(1f).heightIn(min = 52.dp)
                ) {
                    if (state.adding || gating) {
                        CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp, color = MaterialTheme.colorScheme.onPrimary)
                    } else {
                        Text(stringResource(R.string.home_download))
                    }
                }
            }

            Spacer(Modifier.height(24.dp))
            val items = activeItems
            when {
                items == null -> Column(
                    modifier = Modifier.fillMaxWidth().padding(vertical = 32.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    CircularProgressIndicator()
                }
                items.isEmpty() -> EmptyState()
                else -> ActiveSection(
                    count = activeCount,
                    items = items,
                    showThumbnails = settings.interfaceSettings.showThumbnails &&
                        !settings.general.disablePreview,
                    onViewAll = onOpenQueue
                )
            }
        }
    }

    state.sheetUrl?.let { url ->
        DownloadSheet(
            container = container,
            url = url,
            onDismiss = viewModel::closeSheet,
            onAdded = viewModel::onSheetAdded,
            onOpenCookiesSettings = {
                viewModel.closeSheet()
                onOpenCookiesSettings()
            }
        )
    }
}

@Composable
private fun ClipboardOffer(url: String?, onUse: () -> Unit, onDismiss: () -> Unit) {
    if (url == null) return
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.secondaryContainer,
        modifier = Modifier.fillMaxWidth().padding(bottom = 12.dp)
    ) {
        Column(Modifier.padding(start = 16.dp, end = 8.dp, top = 12.dp, bottom = 4.dp)) {
            Text(
                stringResource(R.string.home_clipboard_detected),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSecondaryContainer
            )
            Text(
                url,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSecondaryContainer,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                TextButton(onClick = onDismiss, modifier = Modifier.heightIn(min = 48.dp)) {
                    Text(stringResource(R.string.home_clipboard_dismiss))
                }
                TextButton(onClick = onUse, modifier = Modifier.heightIn(min = 48.dp)) {
                    Text(stringResource(R.string.home_clipboard_use))
                }
            }
        }
    }
}

@Composable
private fun EmptyState() {
    Column(
        modifier = Modifier.fillMaxWidth().padding(vertical = 32.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(stringResource(R.string.home_empty_title), style = MaterialTheme.typography.titleMedium)
        Spacer(Modifier.height(4.dp))
        Text(
            stringResource(R.string.home_empty_body),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center
        )
    }
}

@Composable
private fun ActiveSection(
    count: Int,
    items: List<DownloadEntity>,
    showThumbnails: Boolean,
    onViewAll: () -> Unit
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            stringResource(R.string.home_active_banner, count),
            style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.weight(1f)
        )
        TextButton(onClick = onViewAll, modifier = Modifier.heightIn(min = 48.dp)) {
            Text(stringResource(R.string.home_view_all))
        }
    }
    items.forEach { item -> ActiveRow(item, showThumbnails) }
}

@Composable
private fun ActiveRow(item: DownloadEntity, showThumbnails: Boolean) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (showThumbnails && !item.thumbnailUrl.isNullOrBlank()) {
            AsyncImage(
                model = ImageRequest.Builder(LocalContext.current)
                .data(item.thumbnailUrl).size(240, 135).crossfade(150).build(),
                contentDescription = stringResource(R.string.cd_thumbnail),
                contentScale = ContentScale.Crop,
                modifier = Modifier.size(width = 80.dp, height = 45.dp).clip(RoundedCornerShape(8.dp))
            )
            Spacer(Modifier.width(12.dp))
        }
        Column(Modifier.weight(1f)) {
            Text(item.displayTitle, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Spacer(Modifier.height(4.dp))
            if (item.status == DownloadStatus.DOWNLOADING) {
                LinearProgressIndicator(progress = { item.progress.coerceIn(0f, 1f) }, modifier = Modifier.fillMaxWidth())
            } else if (item.status.isRunning) {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            }
            Text(
                text = statusText(item),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun statusText(item: DownloadEntity): String = when (item.status) {
    DownloadStatus.FETCHING_INFO -> stringResource(R.string.queue_status_preparing)
    DownloadStatus.DOWNLOADING ->
        stringResource(R.string.queue_status_downloading) + " · " +
            FormatUtils.formatPercent(item.progress, rememberAppLocale())
    DownloadStatus.PROCESSING -> stringResource(R.string.queue_status_processing)
    DownloadStatus.PAUSED -> stringResource(R.string.p4_home_status_paused)
    else -> stringResource(R.string.queue_status_queued)
}
