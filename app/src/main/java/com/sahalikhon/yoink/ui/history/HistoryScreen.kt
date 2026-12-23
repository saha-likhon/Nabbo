package com.sahalikhon.yoink.ui.history

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.webkit.MimeTypeMap
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.outlined.Audiotrack
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.Terminal
import androidx.compose.material.icons.outlined.Videocam
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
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
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.sahalikhon.yoink.R
import com.sahalikhon.yoink.data.local.DownloadEntity
import com.sahalikhon.yoink.data.model.DownloadMode
import com.sahalikhon.yoink.data.model.DownloadStatus
import com.sahalikhon.yoink.di.AppContainer
import com.sahalikhon.yoink.feature.PlayerActivity
import com.sahalikhon.yoink.feature.PrivacyStore
import com.sahalikhon.yoink.feature.VaultStore
import com.sahalikhon.yoink.ui.components.ChipChoiceRow
import com.sahalikhon.yoink.ui.components.SectionLabel
import com.sahalikhon.yoink.ui.components.rememberAppLocale
import com.sahalikhon.yoink.ui.components.rememberNotificationGate
import com.sahalikhon.yoink.ui.rememberYoinkViewModelFactory
import com.sahalikhon.yoink.util.AppError
import com.sahalikhon.yoink.util.DateUtils
import com.sahalikhon.yoink.util.FormatUtils
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * History screen (Part 4B): terminal downloads from Room with search, mode/status
 * filters and date sections. Signature kept exactly as Part 4A's stub.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HistoryScreen(container: AppContainer, onBack: () -> Unit) {
    val viewModel: HistoryViewModel = viewModel(factory = rememberYoinkViewModelFactory(container))
    val state by viewModel.state.collectAsStateWithLifecycle()
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbarHost = remember { SnackbarHostState() }
    val notificationGate = rememberNotificationGate()

    var menuExpanded by remember { mutableStateOf(false) }
    var clearTarget by remember { mutableStateOf<HistoryClearKind?>(null) }
    var deleteTarget by remember { mutableStateOf<DownloadEntity?>(null) }
    var detailsTarget by remember { mutableStateOf<DownloadEntity?>(null) }

    fun showMessage(text: String) {
        scope.launch { snackbarHost.showSnackbar(text) }
    }

    LaunchedEffect(viewModel) {
        viewModel.messages.collect { message ->
            val text = when (message) {
                HistoryMessage.Deleted -> context.getString(R.string.history_entry_removed)
                HistoryMessage.DeletedButFileKept -> context.getString(R.string.p4_history_file_delete_failed)
                is HistoryMessage.Cleared -> context.getString(R.string.p4_history_cleared, message.count)
                HistoryMessage.RetryQueued -> context.getString(R.string.p4_history_retry_queued)
                is HistoryMessage.RetryAllQueued ->
                    context.getString(R.string.nabbo_retry_all_queued, message.count)
                HistoryMessage.Failed -> context.getString(R.string.error_generic)
            }
            snackbarHost.showSnackbar(text)
        }
    }

    fun openItem(item: DownloadEntity) {
        scope.launch {
            val resolved = withContext(Dispatchers.IO) { resolveFile(context, item) }
            val result = if (resolved == null) FileActionResult.MISSING else openFile(context, resolved)
            when (result) {
                FileActionResult.OK -> Unit
                FileActionResult.MISSING -> showMessage(context.getString(R.string.history_file_missing))
                FileActionResult.NO_APP -> showMessage(context.getString(R.string.p4_history_open_failed))
            }
        }
    }

    fun playItem(item: DownloadEntity) {
        scope.launch {
            val resolved = withContext(Dispatchers.IO) { resolveFile(context, item) }
            if (resolved == null) {
                showMessage(context.getString(R.string.history_file_missing))
            } else {
                context.startActivity(
                    Intent(context, PlayerActivity::class.java)
                        .putExtra(PlayerActivity.EXTRA_URI, resolved.first.toString())
                        .putExtra(PlayerActivity.EXTRA_TITLE, item.displayTitle)
                        .putExtra(PlayerActivity.EXTRA_MIME, resolved.second)
                )
            }
        }
    }

    fun vaultItem(item: DownloadEntity) {
        // Without a PIN anyone could open the vault and create one, so
        // files only move in after the owner has set the PIN.
        if (!PrivacyStore.hasPin(context)) {
            showMessage(context.getString(R.string.b11_vault_set_pin_first))
            return
        }
        scope.launch {
            val resolved = withContext(Dispatchers.IO) { resolveFile(context, item) }
            if (resolved == null) {
                showMessage(context.getString(R.string.history_file_missing))
                return@launch
            }
            val stored = withContext(Dispatchers.IO) {
                VaultStore.moveIn(
                    context,
                    resolved.first,
                    item.outputName ?: item.displayTitle,
                    resolved.second
                )
            }
            if (stored == null) {
                showMessage(context.getString(R.string.error_generic))
            } else {
                // Original leaves Downloads/gallery and History: only the
                // vault copy remains, behind the PIN.
                viewModel.delete(item, alsoDeleteFile = true)
                showMessage(context.getString(R.string.b11_vault_moved_in))
            }
        }
    }

    fun shareItem(item: DownloadEntity) {
        scope.launch {
            val resolved = withContext(Dispatchers.IO) { resolveFile(context, item) }
            val result = if (resolved == null) FileActionResult.MISSING else shareFile(context, resolved)
            when (result) {
                FileActionResult.OK -> Unit
                FileActionResult.MISSING -> showMessage(context.getString(R.string.history_file_missing))
                FileActionResult.NO_APP -> showMessage(context.getString(R.string.p4_history_share_failed))
            }
        }
    }

    fun retryItem(item: DownloadEntity) {
        // Mirror 4A's first-enqueue behaviour: ask for POST_NOTIFICATIONS before re-queueing.
        if (settings.general.notificationsEnabled) {
            notificationGate { viewModel.retry(item.id) }
        } else {
            viewModel.retry(item.id)
        }
    }

    fun requestDelete(item: DownloadEntity) {
        if (settings.interfaceSettings.confirmBeforeDelete) deleteTarget = item
        else viewModel.delete(item, alsoDeleteFile = false)
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.history_title), style = MaterialTheme.typography.titleLarge) },
                navigationIcon = {
                    IconButton(onClick = onBack, modifier = Modifier.size(48.dp)) {
                        Icon(
                            Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(R.string.common_back)
                        )
                    }
                },
                actions = {
                    Box {
                        IconButton(
                            onClick = { menuExpanded = true },
                            enabled = state.totalCount > 0,
                            modifier = Modifier.size(48.dp)
                        ) {
                            Icon(
                                Icons.Outlined.MoreVert,
                                contentDescription = stringResource(R.string.common_more_options)
                            )
                        }
                        DropdownMenu(expanded = menuExpanded, onDismissRequest = { menuExpanded = false }) {
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.nabbo_retry_all_failed)) },
                                onClick = {
                                    menuExpanded = false
                                    if (settings.general.notificationsEnabled) {
                                        notificationGate { viewModel.retryAllFailed() }
                                    } else {
                                        viewModel.retryAllFailed()
                                    }
                                },
                                modifier = Modifier.heightIn(min = 48.dp)
                            )
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.history_clear_all)) },
                                onClick = {
                                    menuExpanded = false
                                    // Confirm-before-delete governs clear-all too.
                                    if (settings.interfaceSettings.confirmBeforeDelete) {
                                        clearTarget = HistoryClearKind.ALL
                                    } else {
                                        viewModel.clear(HistoryClearKind.ALL)
                                    }
                                },
                                modifier = Modifier.heightIn(min = 48.dp)
                            )
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.p4_history_clear_failed)) },
                                onClick = {
                                    menuExpanded = false
                                    if (settings.interfaceSettings.confirmBeforeDelete) {
                                        clearTarget = HistoryClearKind.FAILED
                                    } else {
                                        viewModel.clear(HistoryClearKind.FAILED)
                                    }
                                },
                                modifier = Modifier.heightIn(min = 48.dp)
                            )
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.p4_history_clear_canceled)) },
                                onClick = {
                                    menuExpanded = false
                                    if (settings.interfaceSettings.confirmBeforeDelete) {
                                        clearTarget = HistoryClearKind.CANCELED
                                    } else {
                                        viewModel.clear(HistoryClearKind.CANCELED)
                                    }
                                },
                                modifier = Modifier.heightIn(min = 48.dp)
                            )
                        }
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background)
            )
        },
        snackbarHost = { SnackbarHost(snackbarHost) }
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            SearchAndFilters(
                query = state.query,
                mode = state.mode,
                status = state.status,
                onQueryChange = viewModel::onQueryChange,
                onClearQuery = viewModel::clearQuery,
                onModeChange = viewModel::onModeChange,
                onStatusChange = viewModel::onStatusChange
            )
            Box(Modifier.fillMaxSize()) {
                when {
                    state.loading -> LoadingState()
                    state.error && state.items.isEmpty() -> ErrorState(onRetry = viewModel::reload)
                    state.items.isEmpty() && state.totalCount == 0 && !state.hasSearchOrFilter -> EmptyState()
                    state.items.isEmpty() -> NoResultsState()
                    else -> HistoryList(
                        items = state.items,
                        showThumbnails = settings.interfaceSettings.showThumbnails &&
                            !settings.general.disablePreview,
                        onOpen = ::openItem,
                        onPlay = ::playItem,
                        onVault = ::vaultItem,
                        onShare = ::shareItem,
                        onRetry = ::retryItem,
                        onDelete = ::requestDelete,
                        onDetails = { detailsTarget = it }
                    )
                }
            }
        }
    }

    clearTarget?.let { kind ->
        val titleRes = when (kind) {
            HistoryClearKind.ALL -> R.string.history_clear_confirm_title
            HistoryClearKind.FAILED -> R.string.p4_history_clear_failed_title
            HistoryClearKind.CANCELED -> R.string.p4_history_clear_canceled_title
        }
        AlertDialog(
            onDismissRequest = { clearTarget = null },
            title = { Text(stringResource(titleRes)) },
            // Rows only — the copy says downloaded files stay on the device.
            text = { Text(stringResource(R.string.history_clear_confirm_body)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        viewModel.clear(kind)
                        clearTarget = null
                    },
                    modifier = Modifier.heightIn(min = 48.dp)
                ) { Text(stringResource(R.string.common_clear)) }
            },
            dismissButton = {
                TextButton(onClick = { clearTarget = null }, modifier = Modifier.heightIn(min = 48.dp)) {
                    Text(stringResource(R.string.common_cancel))
                }
            }
        )
    }

    deleteTarget?.let { item ->
        DeleteDialog(
            item = item,
            onConfirm = { alsoDeleteFile ->
                viewModel.delete(item, alsoDeleteFile)
                deleteTarget = null
            },
            onDismiss = { deleteTarget = null }
        )
    }

    detailsTarget?.let { item ->
        AlertDialog(
            onDismissRequest = { detailsTarget = null },
            title = { Text(stringResource(R.string.p4_history_error_details)) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    Text(AppError.userMessage(context, item.errorCode))
                    item.errorMessage?.takeIf { it.isNotBlank() }?.let { detail ->
                        Spacer(Modifier.height(12.dp))
                        Text(
                            detail,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { detailsTarget = null }, modifier = Modifier.heightIn(min = 48.dp)) {
                    Text(stringResource(R.string.common_close))
                }
            }
        )
    }
}

@Composable
private fun SearchAndFilters(
    query: String,
    mode: DownloadMode?,
    status: DownloadStatus?,
    onQueryChange: (String) -> Unit,
    onClearQuery: () -> Unit,
    onModeChange: (DownloadMode?) -> Unit,
    onStatusChange: (DownloadStatus?) -> Unit
) {
    val focusManager = LocalFocusManager.current
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
        OutlinedTextField(
            value = query,
            onValueChange = onQueryChange,
            modifier = Modifier.fillMaxWidth(),
            placeholder = { Text(stringResource(R.string.history_search_hint)) },
            label = { Text(stringResource(R.string.common_search)) },
            singleLine = true,
            shape = RoundedCornerShape(16.dp),
            leadingIcon = {
                Icon(Icons.Outlined.Search, contentDescription = stringResource(R.string.cd_search_history))
            },
            trailingIcon = if (query.isNotEmpty()) {
                {
                    IconButton(onClick = onClearQuery, modifier = Modifier.size(48.dp)) {
                        Icon(
                            Icons.Filled.Clear,
                            contentDescription = stringResource(R.string.p4_history_clear_search_cd)
                        )
                    }
                }
            } else null,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { focusManager.clearFocus() })
        )
        SectionLabel(stringResource(R.string.p4_history_type_filter))
        ChipChoiceRow<DownloadMode?>(
            options = listOf(null, DownloadMode.VIDEO, DownloadMode.AUDIO, DownloadMode.COMMAND),
            selected = mode,
            optionLabel = { option ->
                when (option) {
                    null -> stringResource(R.string.history_filter_all)
                    DownloadMode.VIDEO -> stringResource(R.string.sheet_mode_video)
                    DownloadMode.AUDIO -> stringResource(R.string.sheet_mode_audio)
                    DownloadMode.COMMAND -> stringResource(R.string.sheet_mode_command)
                }
            },
            onSelected = onModeChange
        )
        SectionLabel(stringResource(R.string.p4_history_status_filter))
        ChipChoiceRow<DownloadStatus?>(
            options = listOf(null, DownloadStatus.COMPLETED, DownloadStatus.FAILED, DownloadStatus.CANCELED),
            selected = status,
            optionLabel = { option ->
                when (option) {
                    null -> stringResource(R.string.history_filter_all)
                    DownloadStatus.COMPLETED -> stringResource(R.string.queue_status_completed)
                    DownloadStatus.FAILED -> stringResource(R.string.queue_status_failed)
                    DownloadStatus.CANCELED -> stringResource(R.string.queue_status_canceled)
                    else -> stringResource(R.string.history_filter_all)
                }
            },
            onSelected = onStatusChange
        )
    }
}

@Composable
private fun HistoryList(
    items: List<DownloadEntity>,
    showThumbnails: Boolean,
    onOpen: (DownloadEntity) -> Unit,
    onPlay: (DownloadEntity) -> Unit,
    onVault: (DownloadEntity) -> Unit,
    onShare: (DownloadEntity) -> Unit,
    onRetry: (DownloadEntity) -> Unit,
    onDelete: (DownloadEntity) -> Unit,
    onDetails: (DownloadEntity) -> Unit
) {
    // Repository already orders newest first; grouping preserves that order.
    val sections = items.groupBy { DateUtils.bucketOf(it.completedAt ?: it.updatedAt) }
    LazyColumn(
        modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        sections.forEach { (bucket, sectionItems) ->
            item(key = "bucket_${bucket.name}") {
                Text(
                    stringResource(bucket.labelRes),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(top = 8.dp)
                )
            }
            items(sectionItems, key = { it.id }) { item ->
                HistoryRow(item, showThumbnails, onOpen, onPlay, onVault, onShare, onRetry, onDelete, onDetails)
            }
        }
        item(key = "footer") { Spacer(Modifier.height(16.dp)) }
    }
}

@Composable
private fun HistoryRow(
    item: DownloadEntity,
    showThumbnails: Boolean,
    onOpen: (DownloadEntity) -> Unit,
    onPlay: (DownloadEntity) -> Unit,
    onVault: (DownloadEntity) -> Unit,
    onShare: (DownloadEntity) -> Unit,
    onRetry: (DownloadEntity) -> Unit,
    onDelete: (DownloadEntity) -> Unit,
    onDetails: (DownloadEntity) -> Unit
) {
    val context = LocalContext.current
    val locale = rememberAppLocale()
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = Modifier.fillMaxWidth().clickable(
            enabled = item.status == DownloadStatus.COMPLETED &&
                !item.outputUri.isNullOrBlank()
        ) { onPlay(item) }
    ) {
        Column(Modifier.padding(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (showThumbnails) {
                    HistoryThumbnail(item.thumbnailUrl, item.mode)
                    Spacer(Modifier.width(12.dp))
                }
                Column(Modifier.weight(1f)) {
                    Text(
                        item.displayTitle,
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    val subtitle = listOfNotNull(
                        item.uploader?.takeIf { it.isNotBlank() },
                        DateUtils.formatDateTime(item.completedAt ?: item.updatedAt, locale),
                        item.fileSizeBytes?.takeIf { item.status == DownloadStatus.COMPLETED && it > 0 }
                            ?.let { FormatUtils.formatBytes(it, locale) }
                    ).joinToString(" · ")
                    Text(
                        subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            Spacer(Modifier.height(8.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                StatusChip(modeLabel(item.mode), failed = false)
                Spacer(Modifier.width(8.dp))
                StatusChip(statusLabel(item.status), failed = item.status == DownloadStatus.FAILED)
            }

            if (item.status == DownloadStatus.FAILED) {
                Spacer(Modifier.height(8.dp))
                Text(
                    AppError.userMessage(context, item.errorCode),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error
                )
            }

            Spacer(Modifier.height(4.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (item.status == DownloadStatus.COMPLETED && !item.outputUri.isNullOrBlank()) {
                    IconButton(onClick = { onPlay(item) }, modifier = Modifier.size(48.dp)) {
                        Icon(
                            Icons.Outlined.PlayArrow,
                            contentDescription = stringResource(R.string.b11_play)
                        )
                    }
                    IconButton(onClick = { onOpen(item) }, modifier = Modifier.size(48.dp)) {
                        Icon(
                            Icons.AutoMirrored.Outlined.OpenInNew,
                            contentDescription = stringResource(R.string.b11_open_with)
                        )
                    }
                    IconButton(onClick = { onVault(item) }, modifier = Modifier.size(48.dp)) {
                        Icon(
                            Icons.Outlined.Lock,
                            contentDescription = stringResource(R.string.b11_vault_move_in)
                        )
                    }
                    IconButton(onClick = { onShare(item) }, modifier = Modifier.size(48.dp)) {
                        Icon(
                            Icons.Outlined.Share,
                            contentDescription = stringResource(R.string.history_share_file)
                        )
                    }
                }
                if (item.status.isRetryable) {
                    IconButton(onClick = { onRetry(item) }, modifier = Modifier.size(48.dp)) {
                        Icon(
                            Icons.Outlined.Refresh,
                            contentDescription = stringResource(R.string.common_retry)
                        )
                    }
                }
                if (item.status == DownloadStatus.FAILED && !item.errorMessage.isNullOrBlank()) {
                    TextButton(onClick = { onDetails(item) }, modifier = Modifier.heightIn(min = 48.dp)) {
                        Text(stringResource(R.string.p4_history_error_details))
                    }
                }
                IconButton(onClick = { onDelete(item) }, modifier = Modifier.size(48.dp)) {
                    Icon(
                        Icons.Outlined.Delete,
                        contentDescription = stringResource(R.string.history_remove_entry)
                    )
                }
            }
        }
    }
}

@Composable
private fun DeleteDialog(
    item: DownloadEntity,
    onConfirm: (alsoDeleteFile: Boolean) -> Unit,
    onDismiss: () -> Unit
) {
    var alsoDeleteFile by remember(item.id) { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.p4_history_delete_title)) },
        text = {
            Column {
                Text(item.displayTitle, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Spacer(Modifier.height(8.dp))
                Text(stringResource(R.string.p4_history_delete_body))
                if (!item.outputUri.isNullOrBlank()) {
                    Spacer(Modifier.height(8.dp))
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .toggleable(
                                value = alsoDeleteFile,
                                role = Role.Checkbox,
                                onValueChange = { alsoDeleteFile = it }
                            )
                            .padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Checkbox(checked = alsoDeleteFile, onCheckedChange = null)
                        Spacer(Modifier.width(8.dp))
                        Text(stringResource(R.string.history_delete_file))
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(alsoDeleteFile) }, modifier = Modifier.heightIn(min = 48.dp)) {
                Text(stringResource(R.string.common_delete))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, modifier = Modifier.heightIn(min = 48.dp)) {
                Text(stringResource(R.string.common_cancel))
            }
        }
    )
}

@Composable
private fun modeLabel(mode: DownloadMode): String = when (mode) {
    DownloadMode.AUDIO -> stringResource(R.string.sheet_mode_audio)
    DownloadMode.VIDEO -> stringResource(R.string.sheet_mode_video)
    DownloadMode.COMMAND -> stringResource(R.string.sheet_mode_command)
}

@Composable
private fun statusLabel(status: DownloadStatus): String = when (status) {
    DownloadStatus.COMPLETED -> stringResource(R.string.queue_status_completed)
    DownloadStatus.FAILED -> stringResource(R.string.queue_status_failed)
    DownloadStatus.CANCELED -> stringResource(R.string.queue_status_canceled)
    DownloadStatus.PAUSED -> stringResource(R.string.p4_home_status_paused)
    DownloadStatus.QUEUED -> stringResource(R.string.queue_status_queued)
    DownloadStatus.FETCHING_INFO -> stringResource(R.string.queue_status_preparing)
    DownloadStatus.DOWNLOADING -> stringResource(R.string.queue_status_downloading)
    DownloadStatus.PROCESSING -> stringResource(R.string.queue_status_processing)
}

private fun modeIcon(mode: DownloadMode): ImageVector = when (mode) {
    DownloadMode.AUDIO -> Icons.Outlined.Audiotrack
    DownloadMode.VIDEO -> Icons.Outlined.Videocam
    DownloadMode.COMMAND -> Icons.Outlined.Terminal
}

@Composable
private fun HistoryThumbnail(thumbnailUrl: String?, mode: DownloadMode) {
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
private fun StatusChip(text: String, failed: Boolean) {
    Surface(
        shape = RoundedCornerShape(50),
        color = if (failed) MaterialTheme.colorScheme.errorContainer
        else MaterialTheme.colorScheme.secondaryContainer
    ) {
        Text(
            text,
            style = MaterialTheme.typography.labelMedium,
            color = if (failed) MaterialTheme.colorScheme.onErrorContainer
            else MaterialTheme.colorScheme.onSecondaryContainer,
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
            stringResource(R.string.p4_history_load_error),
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
        Text(stringResource(R.string.history_empty_title), style = MaterialTheme.typography.titleMedium)
        Spacer(Modifier.height(4.dp))
        Text(
            stringResource(R.string.history_empty_body),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center
        )
    }
}

@Composable
private fun NoResultsState() {
    Column(
        Modifier.fillMaxSize().padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Text(stringResource(R.string.p4_history_no_results_title), style = MaterialTheme.typography.titleMedium)
        Spacer(Modifier.height(4.dp))
        Text(
            stringResource(R.string.p4_history_no_results_body),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center
        )
    }
}

// ------------------------------------------------------------------ open / share

private enum class FileActionResult { OK, MISSING, NO_APP }

/** Resolves [DownloadEntity.outputUri] (content:// URI or plain file path) to a shareable URI + MIME. */
private fun resolveFile(context: Context, item: DownloadEntity): Pair<Uri, String>? {
    val location = item.outputUri?.takeIf { it.isNotBlank() } ?: return null
    val uri: Uri
    if (location.startsWith("content://")) {
        uri = Uri.parse(location)
        // Existence check: a moved/deleted SAF file throws or returns null here.
        val exists = try {
            context.contentResolver.openInputStream(uri)?.use { true } ?: false
        } catch (e: Exception) {
            false
        }
        if (!exists) return null
    } else {
        val file = File(location.removePrefix("file://"))
        if (!file.exists()) return null
        uri = try {
            FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        } catch (e: IllegalArgumentException) {
            return null
        }
    }
    val mime = context.contentResolver.getType(uri)
        ?: mimeFromName(item.outputName ?: location)
        ?: when (item.mode) {
            DownloadMode.AUDIO -> "audio/*"
            DownloadMode.VIDEO -> "video/*"
            DownloadMode.COMMAND -> "*/*"
        }
    return uri to mime
}

private fun mimeFromName(name: String): String? {
    val ext = name.substringAfterLast('.', "").lowercase()
    if (ext.isEmpty() || ext.length > 5) return null
    return MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext)
}

private fun openFile(context: Context, resolved: Pair<Uri, String>): FileActionResult {
    val (uri, mime) = resolved
    val intent = Intent(Intent.ACTION_VIEW).apply {
        setDataAndType(uri, mime)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    return try {
        context.startActivity(intent)
        FileActionResult.OK
    } catch (e: ActivityNotFoundException) {
        FileActionResult.NO_APP
    } catch (e: SecurityException) {
        FileActionResult.MISSING
    }
}

private fun shareFile(context: Context, resolved: Pair<Uri, String>): FileActionResult {
    val (uri, mime) = resolved
    val send = Intent(Intent.ACTION_SEND).apply {
        type = mime
        putExtra(Intent.EXTRA_STREAM, uri)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    val chooser = Intent.createChooser(send, context.getString(R.string.p3_share_chooser)).apply {
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    return try {
        context.startActivity(chooser)
        FileActionResult.OK
    } catch (e: ActivityNotFoundException) {
        FileActionResult.NO_APP
    } catch (e: SecurityException) {
        FileActionResult.MISSING
    }
}
