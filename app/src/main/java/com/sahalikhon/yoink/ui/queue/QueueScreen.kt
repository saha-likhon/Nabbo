package com.sahalikhon.yoink.ui.queue

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.outlined.Audiotrack
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Pause
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Terminal
import androidx.compose.material.icons.outlined.Videocam
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.sahalikhon.yoink.R
import com.sahalikhon.yoink.data.model.DownloadMode
import com.sahalikhon.yoink.data.model.DownloadStatus
import com.sahalikhon.yoink.di.AppContainer
import com.sahalikhon.yoink.engine.LivePhase
import com.sahalikhon.yoink.ui.components.rememberAppLocale
import com.sahalikhon.yoink.ui.rememberYoinkViewModelFactory
import com.sahalikhon.yoink.util.FormatUtils

/**
 * Queue screen (Part 4B): active downloads from Room, overlaid with the manager's live
 * progress. Signature kept exactly as Part 4A's stub so navigation compiles unchanged.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun QueueScreen(container: AppContainer, onBack: () -> Unit) {
    val viewModel: QueueViewModel = viewModel(factory = rememberYoinkViewModelFactory(container))
    val state by viewModel.state.collectAsStateWithLifecycle()
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val snackbarHost = remember { SnackbarHostState() }

    var cancelTarget by remember { mutableStateOf<QueueItem?>(null) }
    var confirmCancelAll by remember { mutableStateOf(false) }

    LaunchedEffect(viewModel) {
        viewModel.messages.collect { message ->
            val text = when (message) {
                is QueueMessage.Completed -> message.title?.let {
                    context.getString(R.string.p4_queue_completed_msg, it)
                } ?: context.getString(R.string.p4_queue_completed_no_title)
                is QueueMessage.Failed -> message.title?.let {
                    context.getString(R.string.p4_queue_failed_msg, it, context.getString(message.reasonRes))
                } ?: context.getString(R.string.p4_queue_failed_no_title, context.getString(message.reasonRes))
            }
            snackbarHost.showSnackbar(text)
        }
    }

    val requestCancel: (QueueItem) -> Unit = { item ->
        if (settings.interfaceSettings.confirmBeforeDelete) cancelTarget = item
        else viewModel.cancel(item.entity.id)
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.queue_title), style = MaterialTheme.typography.titleLarge) },
                navigationIcon = {
                    IconButton(onClick = onBack, modifier = Modifier.size(48.dp)) {
                        Icon(
                            Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(R.string.common_back)
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background)
            )
        },
        snackbarHost = { SnackbarHost(snackbarHost) }
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding)) {
            when {
                state.loading -> LoadingState()
                state.error && state.items.isEmpty() -> ErrorState(onRetry = viewModel::reload)
                state.items.isEmpty() -> EmptyState()
                else -> QueueList(
                    items = state.items,
                    showThumbnails = settings.interfaceSettings.showThumbnails &&
                        !settings.general.disablePreview,
                    detailedOutput = settings.general.detailedOutput,
                    onPause = viewModel::pause,
                    onResume = viewModel::resume,
                    onCancel = requestCancel,
                    onPauseAll = viewModel::pauseAll,
                    onResumeAll = viewModel::resumeAll,
                    // Confirm-before-delete governs cancel-all too.
                    onCancelAll = {
                        if (settings.interfaceSettings.confirmBeforeDelete) {
                            confirmCancelAll = true
                        } else {
                            viewModel.cancelAll()
                        }
                    }
                )
            }
        }
    }

    cancelTarget?.let { item ->
        AlertDialog(
            onDismissRequest = { cancelTarget = null },
            title = { Text(stringResource(R.string.queue_cancel_confirm_title)) },
            text = { Text(stringResource(R.string.queue_cancel_confirm_body)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        viewModel.cancel(item.entity.id)
                        cancelTarget = null
                    },
                    modifier = Modifier.heightIn(min = 48.dp)
                ) { Text(stringResource(R.string.queue_cancel)) }
            },
            dismissButton = {
                TextButton(onClick = { cancelTarget = null }, modifier = Modifier.heightIn(min = 48.dp)) {
                    Text(stringResource(R.string.common_cancel))
                }
            }
        )
    }

    if (confirmCancelAll) {
        AlertDialog(
            onDismissRequest = { confirmCancelAll = false },
            title = { Text(stringResource(R.string.queue_cancel_all_confirm_title)) },
            text = { Text(stringResource(R.string.p4_queue_cancel_all_body)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        viewModel.cancelAll()
                        confirmCancelAll = false
                    },
                    modifier = Modifier.heightIn(min = 48.dp)
                ) { Text(stringResource(R.string.queue_cancel_all)) }
            },
            dismissButton = {
                TextButton(onClick = { confirmCancelAll = false }, modifier = Modifier.heightIn(min = 48.dp)) {
                    Text(stringResource(R.string.common_cancel))
                }
            }
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun QueueList(
    items: List<QueueItem>,
    showThumbnails: Boolean,
    detailedOutput: Boolean,
    onPause: (Long) -> Unit,
    onResume: (Long) -> Unit,
    onCancel: (QueueItem) -> Unit,
    onPauseAll: () -> Unit,
    onResumeAll: () -> Unit,
    onCancelAll: () -> Unit
) {
    val running = items.count { it.entity.status.isRunning }
    val waiting = items.count { it.entity.status == DownloadStatus.QUEUED }
    val paused = items.count { it.entity.status == DownloadStatus.PAUSED }

    LazyColumn(
        modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item(key = "header") {
            Column(Modifier.padding(top = 8.dp)) {
                Text(
                    stringResource(R.string.p4_queue_summary, running, waiting, paused),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(8.dp))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    OutlinedButton(
                        onClick = onPauseAll,
                        enabled = running + waiting > 0,
                        modifier = Modifier.heightIn(min = 48.dp)
                    ) { Text(stringResource(R.string.p3_action_pause_all)) }
                    OutlinedButton(
                        onClick = onResumeAll,
                        enabled = paused > 0,
                        modifier = Modifier.heightIn(min = 48.dp)
                    ) { Text(stringResource(R.string.p4_queue_resume_all)) }
                    OutlinedButton(
                        onClick = onCancelAll,
                        modifier = Modifier.heightIn(min = 48.dp)
                    ) { Text(stringResource(R.string.queue_cancel_all)) }
                }
            }
        }
        items(items, key = { it.entity.id }) { item ->
            QueueRow(item, showThumbnails, detailedOutput, onPause, onResume, onCancel)
        }
        item(key = "footer") { Spacer(Modifier.height(16.dp)) }
    }
}

@Composable
private fun QueueRow(
    item: QueueItem,
    showThumbnails: Boolean,
    detailedOutput: Boolean,
    onPause: (Long) -> Unit,
    onResume: (Long) -> Unit,
    onCancel: (QueueItem) -> Unit
) {
    val entity = item.entity
    val live = item.live
    // LiveProgress.percent is 0..100; DownloadEntity.progress is 0f..1f. Convert, never mix.
    val fraction = (live?.let { it.percent / 100f } ?: entity.progress)
        .let { if (it.isNaN()) 0f else it.coerceIn(0f, 1f) }
    val determinate = entity.status == DownloadStatus.DOWNLOADING ||
        entity.status == DownloadStatus.PAUSED || fraction > 0f
    val showProgress = entity.status.isRunning || entity.status == DownloadStatus.PAUSED

    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(Modifier.padding(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (showThumbnails) {
                    QueueThumbnail(entity.thumbnailUrl, entity.mode)
                    Spacer(Modifier.width(12.dp))
                }
                Column(Modifier.weight(1f)) {
                    Text(
                        entity.displayTitle,
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    val subtitle = listOfNotNull(
                        entity.uploader?.takeIf { it.isNotBlank() },
                        modeLabel(entity.mode),
                        entity.durationSeconds?.takeIf { it > 0 }?.let { FormatUtils.formatDuration(it, rememberAppLocale()) }
                    ).joinToString(" · ")
                    if (subtitle.isNotEmpty()) {
                        Text(
                            subtitle,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                // Pause is offered for QUEUED rows too: DownloadManager.pause moves them to PAUSED.
                // A future-scheduled QUEUED row gets Play instead: start now.
                val scheduledAt = remember(entity.requestJson) {
                    entity.toRequest().scheduledAtMillis
                }
                if (entity.status == DownloadStatus.QUEUED &&
                    scheduledAt != null && scheduledAt > System.currentTimeMillis()
                ) {
                    IconButton(onClick = { onResume(entity.id) }, modifier = Modifier.size(48.dp)) {
                        Icon(
                            Icons.Outlined.PlayArrow,
                            contentDescription = stringResource(R.string.nabbo_start_now)
                        )
                    }
                } else if (entity.status == DownloadStatus.PAUSED) {
                    IconButton(onClick = { onResume(entity.id) }, modifier = Modifier.size(48.dp)) {
                        Icon(
                            Icons.Outlined.PlayArrow,
                            contentDescription = stringResource(R.string.p3_action_resume)
                        )
                    }
                } else {
                    IconButton(onClick = { onPause(entity.id) }, modifier = Modifier.size(48.dp)) {
                        Icon(
                            Icons.Outlined.Pause,
                            contentDescription = stringResource(R.string.p3_action_pause)
                        )
                    }
                }
                IconButton(onClick = { onCancel(item) }, modifier = Modifier.size(48.dp)) {
                    Icon(
                        Icons.Outlined.Close,
                        contentDescription = stringResource(R.string.cd_cancel_download)
                    )
                }
            }

            Spacer(Modifier.height(8.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                StatusChip(statusLabel(item))
                val scheduledLabel = remember(entity.requestJson) {
                    entity.toRequest().scheduledAtMillis
                        ?.takeIf { it > System.currentTimeMillis() }
                        ?.let {
                            java.text.DateFormat.getDateTimeInstance(
                                java.text.DateFormat.MEDIUM, java.text.DateFormat.SHORT
                            ).format(java.util.Date(it))
                        }
                }
                scheduledLabel?.let { label ->
                    Spacer(Modifier.width(8.dp))
                    Text(
                        stringResource(R.string.nabbo_queue_scheduled, label),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                item.queuePosition?.let { position ->
                    Spacer(Modifier.width(8.dp))
                    Text(
                        stringResource(R.string.p4_queue_position, position),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            if (showProgress) {
                Spacer(Modifier.height(10.dp))
                val percentText = stringResource(R.string.p4_queue_progress_cd, (fraction * 100f).toInt())
                if (determinate) {
                    LinearProgressIndicator(
                        progress = { fraction },
                        modifier = Modifier.fillMaxWidth().semantics {
                            contentDescription = percentText
                            progressBarRangeInfo = ProgressBarRangeInfo(fraction, 0f..1f)
                        }
                    )
                } else {
                    LinearProgressIndicator(
                        modifier = Modifier.fillMaxWidth().semantics { contentDescription = percentText }
                    )
                }
                Spacer(Modifier.height(6.dp))
                Text(
                    progressStats(item, fraction),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            if (detailedOutput) {
                DetailedLog(logTail = live?.logTail.orEmpty())
            }
        }
    }
}

/** Expandable tail of the yt-dlp log, shown when detailed output is on. */
@Composable
private fun DetailedLog(logTail: List<String>) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    Spacer(Modifier.height(6.dp))
    TextButton(onClick = { expanded = !expanded }, modifier = Modifier.heightIn(min = 40.dp)) {
        Text(stringResource(if (expanded) R.string.p6_queue_log_hide else R.string.p6_queue_log_show))
    }
    if (expanded) {
        Surface(
            shape = RoundedCornerShape(8.dp),
            color = MaterialTheme.colorScheme.surfaceVariant,
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(
                text = if (logTail.isEmpty()) {
                    stringResource(R.string.p6_queue_log_empty)
                } else {
                    logTail.takeLast(40).joinToString("\n")
                },
                style = MaterialTheme.typography.bodySmall,
                fontFamily = FontFamily.Monospace,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier
                    .heightIn(max = 220.dp)
                    .verticalScroll(rememberScrollState())
                    .horizontalScroll(rememberScrollState())
                    .padding(10.dp)
            )
        }
    }
}

@Composable
private fun progressStats(item: QueueItem, fraction: Float): String {
    val entity = item.entity
    val live = item.live
    val downloaded = live?.downloadedBytes?.takeIf { it > 0 } ?: entity.downloadedBytes
    val total = live?.totalBytes?.takeIf { it > 0 } ?: entity.totalBytes
    val locale = rememberAppLocale()
    val parts = mutableListOf(FormatUtils.formatPercent(fraction, locale))
    if (total > 0) {
        parts += stringResource(
            R.string.p4_queue_size_of,
            FormatUtils.formatBytes(downloaded, locale),
            FormatUtils.formatBytes(total, locale)
        )
    } else if (downloaded > 0) {
        parts += FormatUtils.formatBytes(downloaded, locale)
    }
    if (entity.status.isRunning) {
        val speed = live?.speedBps?.takeIf { it > 0 } ?: entity.speedBytesPerSec
        if (speed > 0) parts += FormatUtils.formatSpeed(speed, locale)
        val eta = live?.etaSec?.takeIf { it > 0 } ?: entity.etaSeconds?.takeIf { it > 0 }
        if (eta != null) parts += stringResource(R.string.queue_eta, FormatUtils.formatEta(eta, locale))
    }
    return parts.joinToString(" · ")
}

@Composable
private fun statusLabel(item: QueueItem): String {
    val live = item.live
    if (live != null && item.entity.status.isRunning) {
        return when (live.phase) {
            LivePhase.STARTING -> stringResource(R.string.p4_queue_phase_starting)
            LivePhase.DOWNLOADING -> stringResource(R.string.queue_status_downloading)
            LivePhase.PROCESSING -> stringResource(R.string.queue_status_processing)
            LivePhase.MOVING -> stringResource(R.string.p4_queue_phase_saving)
        }
    }
    return when (item.entity.status) {
        DownloadStatus.QUEUED -> stringResource(R.string.queue_status_queued)
        DownloadStatus.FETCHING_INFO -> stringResource(R.string.queue_status_preparing)
        DownloadStatus.DOWNLOADING -> stringResource(R.string.queue_status_downloading)
        DownloadStatus.PROCESSING -> stringResource(R.string.queue_status_processing)
        DownloadStatus.PAUSED -> stringResource(R.string.p4_home_status_paused)
        DownloadStatus.COMPLETED -> stringResource(R.string.queue_status_completed)
        DownloadStatus.FAILED -> stringResource(R.string.queue_status_failed)
        DownloadStatus.CANCELED -> stringResource(R.string.queue_status_canceled)
    }
}

@Composable
private fun modeLabel(mode: DownloadMode): String = when (mode) {
    DownloadMode.AUDIO -> stringResource(R.string.sheet_mode_audio)
    DownloadMode.VIDEO -> stringResource(R.string.sheet_mode_video)
    DownloadMode.COMMAND -> stringResource(R.string.sheet_mode_command)
}

private fun modeIcon(mode: DownloadMode): ImageVector = when (mode) {
    DownloadMode.AUDIO -> Icons.Outlined.Audiotrack
    DownloadMode.VIDEO -> Icons.Outlined.Videocam
    DownloadMode.COMMAND -> Icons.Outlined.Terminal
}

@Composable
private fun QueueThumbnail(thumbnailUrl: String?, mode: DownloadMode) {
    if (!thumbnailUrl.isNullOrBlank()) {
        AsyncImage(
            model = ImageRequest.Builder(LocalContext.current)
                .data(thumbnailUrl).size(240, 135).crossfade(150).build(),
            contentDescription = stringResource(R.string.cd_thumbnail),
            contentScale = ContentScale.Crop,
            modifier = Modifier.size(width = 80.dp, height = 45.dp).clip(RoundedCornerShape(8.dp))
        )
    } else {
        Surface(
            shape = RoundedCornerShape(8.dp),
            color = MaterialTheme.colorScheme.surfaceVariant,
            modifier = Modifier.size(width = 80.dp, height = 45.dp)
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    modeIcon(mode),
                    contentDescription = modeLabel(mode),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun StatusChip(text: String) {
    Surface(
        shape = RoundedCornerShape(50),
        color = MaterialTheme.colorScheme.secondaryContainer
    ) {
        Text(
            text,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSecondaryContainer,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
        )
    }
}

@Composable
private fun LoadingState() {
    Column(
        Modifier.fillMaxSize().padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        CircularProgressIndicator()
        Spacer(Modifier.height(12.dp))
        Text(stringResource(R.string.common_loading), style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
private fun ErrorState(onRetry: () -> Unit) {
    Column(
        Modifier.fillMaxSize().padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Text(
            stringResource(R.string.p4_queue_load_error),
            style = MaterialTheme.typography.titleMedium,
            textAlign = TextAlign.Center
        )
        Spacer(Modifier.height(16.dp))
        Button(onClick = onRetry, modifier = Modifier.heightIn(min = 48.dp)) {
            Text(stringResource(R.string.common_retry))
        }
    }
}

@Composable
private fun EmptyState() {
    Column(
        Modifier.fillMaxSize().padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Text(stringResource(R.string.queue_empty_title), style = MaterialTheme.typography.titleMedium)
        Spacer(Modifier.height(4.dp))
        Text(
            stringResource(R.string.queue_empty_body),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center
        )
    }
}
