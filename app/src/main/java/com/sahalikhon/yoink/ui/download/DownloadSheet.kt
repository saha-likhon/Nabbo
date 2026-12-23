package com.sahalikhon.yoink.ui.download

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.sahalikhon.yoink.R
import com.sahalikhon.yoink.data.model.AudioFormat
import com.sahalikhon.yoink.data.model.DownloadMode
import com.sahalikhon.yoink.data.model.VideoContainer
import com.sahalikhon.yoink.data.model.VideoInfo
import com.sahalikhon.yoink.di.AppContainer
import com.sahalikhon.yoink.ui.components.ChoiceDropdown
import com.sahalikhon.yoink.ui.components.SectionLabel
import com.sahalikhon.yoink.ui.components.SwitchRow
import com.sahalikhon.yoink.ui.components.findActivity
import com.sahalikhon.yoink.ui.components.rememberAppLocale
import com.sahalikhon.yoink.ui.components.rememberNotificationGate
import com.sahalikhon.yoink.ui.rememberYoinkViewModelFactory
import com.sahalikhon.yoink.util.FormatUtils
import java.text.DateFormat
import java.util.Calendar
import java.util.Date

/**
 * Modal bottom sheet for one link: fetches info, lets the user pick Audio / Video / Command and the options,
 * then enqueues. [onAdded] fires once after a successful enqueue; the host then removes the sheet.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DownloadSheet(
    container: AppContainer,
    url: String,
    onDismiss: () -> Unit,
    onAdded: (count: Int, expanded: Boolean, notificationsDenied: Boolean) -> Unit,
    onOpenCookiesSettings: () -> Unit = {}
) {
    val vm: DownloadSheetViewModel = viewModel(key = "download_sheet", factory = rememberYoinkViewModelFactory(container))
    val state by vm.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val gate = rememberNotificationGate()
    var gating by remember { mutableStateOf(false) }
    val currentOnAdded by rememberUpdatedState(onAdded)

    LaunchedEffect(url) { vm.open(url) }
    LaunchedEffect(vm) {
        vm.events.collect { event ->
            when (event) {
                is SheetEvent.Added -> currentOnAdded(event.count, event.expanded, event.notificationsDenied)
            }
        }
    }
    // Leaving the sheet by any path cancels a running fetch. A rotation keeps the session alive.
    DisposableEffect(vm) {
        onDispose {
            if (context.findActivity()?.isChangingConfigurations != true) vm.close()
        }
    }

    val confirm: () -> Unit = {
        // Validate first so a bad input never triggers the system permission dialog.
        if (!gating && !state.submitting && vm.canSubmit()) {
            gating = true
            gate { granted ->
                gating = false
                vm.confirm(granted)
            }
        }
    }

    if (state.duplicateWarning) {
        androidx.compose.material3.AlertDialog(
            onDismissRequest = vm::dismissDuplicateWarning,
            title = { Text(stringResource(R.string.b11_duplicate_title)) },
            text = { Text(stringResource(R.string.b11_duplicate_body)) },
            confirmButton = {
                androidx.compose.material3.TextButton(onClick = {
                    vm.dismissDuplicateWarning()
                    gating = true
                    gate { granted ->
                        gating = false
                        vm.confirm(granted, ignoreDuplicate = true)
                    }
                }) { Text(stringResource(R.string.b11_duplicate_again)) }
            },
            dismissButton = {
                androidx.compose.material3.TextButton(onClick = vm::dismissDuplicateWarning) {
                    Text(stringResource(R.string.common_cancel))
                }
            }
        )
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .imePadding()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp)
                .padding(bottom = 16.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    stringResource(
                        when (state.fetch) {
                            SheetFetch.Idle -> R.string.sheet_configure_title
                            SheetFetch.Loading -> R.string.sheet_fetching_info
                            is SheetFetch.Failed -> R.string.sheet_title
                            is SheetFetch.Ready -> R.string.sheet_format_page_title
                        }
                    ),
                    style = MaterialTheme.typography.titleLarge,
                    modifier = Modifier.weight(1f)
                )
                IconButton(onClick = onDismiss, modifier = Modifier.size(48.dp)) {
                    Icon(Icons.Default.Close, contentDescription = stringResource(R.string.p4_sheet_close_cd))
                }
            }
            Spacer(Modifier.height(8.dp))

            when (val fetch = state.fetch) {
                SheetFetch.Idle -> ConfigureBlock(
                    state = state,
                    vm = vm,
                    busy = gating || state.submitting,
                    onCancel = onDismiss,
                    onDownload = {
                        if (state.mode == DownloadMode.COMMAND) confirm() else vm.beginFetch()
                    }
                )
                SheetFetch.Loading -> LoadingBlock(onBack = vm::backToConfigure, onCancel = onDismiss)
                is SheetFetch.Failed -> ErrorBlock(
                    messageRes = fetch.messageRes,
                    detail = fetch.detail,
                    onRetry = vm::retry,
                    onBack = vm::backToConfigure,
                    onOpenCookiesSettings = onOpenCookiesSettings
                )
                is SheetFetch.Ready -> ReadyBlock(
                    state = state,
                    info = fetch.info,
                    vm = vm,
                    busy = gating || state.submitting,
                    onBack = vm::backToConfigure,
                    onConfirm = { confirm() }
                )
            }
        }
    }
}

@Composable
private fun LoadingBlock(onBack: () -> Unit, onCancel: () -> Unit) {
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        Spacer(Modifier.height(16.dp))
        CircularProgressIndicator()
        Spacer(Modifier.height(12.dp))
        Text(stringResource(R.string.sheet_fetching_stage), style = MaterialTheme.typography.bodyLarge)
        Spacer(Modifier.height(16.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            OutlinedButton(onClick = onBack, modifier = Modifier.heightIn(min = 48.dp)) {
                Text(stringResource(R.string.sheet_back_to_options))
            }
            OutlinedButton(onClick = onCancel, modifier = Modifier.heightIn(min = 48.dp)) {
                Text(stringResource(R.string.common_cancel))
            }
        }
        Spacer(Modifier.height(8.dp))
    }
}

@Composable
private fun ErrorBlock(messageRes: Int, detail: String?, onRetry: () -> Unit, onBack: () -> Unit, onOpenCookiesSettings: () -> Unit = {}) {
    Column(Modifier.fillMaxWidth()) {
        Text(
            stringResource(R.string.sheet_fetch_failed),
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.error
        )
        Spacer(Modifier.height(4.dp))
        // Localised message only; the technical detail stays out of the primary text.
        Text(stringResource(messageRes), style = MaterialTheme.typography.bodyMedium)
        // Real engine reason, small — so a failure is diagnosable, not hidden.
        detail?.takeIf { it.isNotBlank() }?.let {
            Spacer(Modifier.height(6.dp))
            Text(it.take(300), style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (messageRes == R.string.p2_err_login_required ||
            messageRes == R.string.p2_err_age_restricted
        ) {
            Spacer(Modifier.height(12.dp))
            Button(
                onClick = onOpenCookiesSettings,
                modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)
            ) { Text(stringResource(R.string.fix_cookies_settings_button)) }
        }
        Spacer(Modifier.height(16.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            OutlinedButton(onClick = onBack, modifier = Modifier.heightIn(min = 48.dp)) {
                Text(stringResource(R.string.sheet_back_to_options))
            }
            Button(onClick = onRetry, modifier = Modifier.heightIn(min = 48.dp)) {
                Text(stringResource(R.string.common_retry))
            }
        }
        Spacer(Modifier.height(8.dp))
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ReadyBlock(
    state: SheetUiState,
    info: VideoInfo,
    vm: DownloadSheetViewModel,
    busy: Boolean,
    onBack: () -> Unit,
    onConfirm: () -> Unit
) {
    InfoHeader(info = info, showThumbnail = state.showThumbnails)
    Spacer(Modifier.height(12.dp))

    // Playlist download-all (22 Dec 2026): one tap queues every item with
    // the quality/options currently chosen below; no item picking needed.
    if (state.mode != DownloadMode.COMMAND && state.playlistPossible) {
        val count = info.playlistCount?.takeIf { it > 0 }
            ?: info.entries.size.takeIf { it > 0 }
        Button(
            onClick = {
                vm.edit { it.copy(downloadPlaylist = true, playlistItems = "") }
                onConfirm()
            },
            enabled = !busy,
            modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)
        ) {
            Text(
                if (count != null) {
                    stringResource(R.string.nabbo_download_all_playlist, count)
                } else {
                    stringResource(R.string.nabbo_download_all_playlist_no_count)
                }
            )
        }
        Spacer(Modifier.height(12.dp))
    }

    if (state.mode == DownloadMode.COMMAND) {
        CommandBlock(state, vm)
    } else {
        FormatSelectionBlock(state, vm, info)
        Spacer(Modifier.height(8.dp))
        when (state.mode) {
            DownloadMode.AUDIO -> AudioFormatDropdown(state, vm)
            DownloadMode.VIDEO -> VideoContainerDropdown(state, vm)
            DownloadMode.COMMAND -> Unit
        }
    }

    if (state.mode != DownloadMode.COMMAND) {
        HorizontalDivider(Modifier.padding(vertical = 12.dp))
        OptionsBlock(state, info, vm)
    }

    state.submitErrorRes?.let {
        Spacer(Modifier.height(8.dp))
        Text(stringResource(it), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
    }

    Spacer(Modifier.height(16.dp))
    val playlistOn = state.mode != DownloadMode.COMMAND && state.downloadPlaylist && state.playlistPossible
    OutlinedButton(
        onClick = onBack,
        enabled = !busy,
        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
    ) { Text(stringResource(R.string.sheet_back_to_options)) }
    Spacer(Modifier.height(10.dp))
    Button(
        onClick = onConfirm,
        enabled = !busy,
        modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)
    ) {
        if (state.submitting) {
            CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp, color = MaterialTheme.colorScheme.onPrimary)
            Spacer(Modifier.width(10.dp))
            Text(stringResource(R.string.p4_sheet_adding))
        } else {
            Text(stringResource(if (playlistOn) R.string.sheet_add_to_queue else R.string.sheet_start))
        }
    }
}


@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ConfigureBlock(
    state: SheetUiState,
    vm: DownloadSheetViewModel,
    busy: Boolean,
    onCancel: () -> Unit,
    onDownload: () -> Unit
) {
    Text(
        stringResource(R.string.sheet_configure_subtitle),
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant
    )
    SectionLabel(stringResource(R.string.sheet_download_type))
    val modes = listOf(DownloadMode.AUDIO, DownloadMode.VIDEO, DownloadMode.COMMAND)
    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
        modes.forEachIndexed { index, mode ->
            SegmentedButton(
                selected = state.mode == mode,
                onClick = { vm.edit { it.copy(mode = mode) } },
                shape = SegmentedButtonDefaults.itemShape(index, modes.size)
            ) {
                Text(
                    stringResource(
                        when (mode) {
                            DownloadMode.AUDIO -> R.string.sheet_mode_audio
                            DownloadMode.VIDEO -> R.string.sheet_mode_video
                            DownloadMode.COMMAND -> R.string.sheet_mode_command
                        }
                    )
                )
            }
        }
    }
    Spacer(Modifier.height(8.dp))

    when (state.mode) {
        DownloadMode.AUDIO -> {
            ConfigureQualityPreference(state, vm)
            AudioFormatDropdown(state, vm)
        }
        DownloadMode.VIDEO -> {
            ConfigureQualityPreference(state, vm)
            VideoContainerDropdown(state, vm)
        }
        DownloadMode.COMMAND -> CommandBlock(state, vm)
    }

    if (state.mode != DownloadMode.COMMAND) {
        HorizontalDivider(Modifier.padding(vertical = 12.dp))
        SectionLabel(stringResource(R.string.sheet_additional_options))
        OptionsBlock(state, null, vm)
    }

    state.submitErrorRes?.let {
        Spacer(Modifier.height(8.dp))
        Text(stringResource(it), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
    }

    Spacer(Modifier.height(16.dp))
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.fillMaxWidth()) {
        OutlinedButton(
            onClick = onCancel,
            enabled = !busy,
            modifier = Modifier.weight(1f).heightIn(min = 52.dp)
        ) { Text(stringResource(R.string.common_cancel)) }
        Button(
            onClick = onDownload,
            enabled = !busy,
            modifier = Modifier.weight(1f).heightIn(min = 52.dp)
        ) {
            if (state.submitting) {
                CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp, color = MaterialTheme.colorScheme.onPrimary)
                Spacer(Modifier.width(10.dp))
                Text(stringResource(R.string.p4_sheet_adding))
            } else {
                Text(stringResource(R.string.sheet_start))
            }
        }
    }
}

@Composable
private fun AudioFormatDropdown(state: SheetUiState, vm: DownloadSheetViewModel) {
    ChoiceDropdown(
        label = stringResource(R.string.sheet_audio_format),
        options = AudioFormat.values().toList(),
        selected = if (state.convertToMp3) AudioFormat.MP3 else state.audioFormat,
        optionLabel = { f -> f.ext?.uppercase() ?: stringResource(R.string.p5_audio_best) },
        onSelected = { f -> vm.edit { it.copy(audioFormat = f) } },
        modifier = Modifier.padding(top = 8.dp),
        enabled = !state.convertToMp3
    )
    if (state.convertToMp3) {
        Text(
            stringResource(R.string.fixb_mp3_overrides_format),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 4.dp)
        )
    }
}

@Composable
private fun VideoContainerDropdown(state: SheetUiState, vm: DownloadSheetViewModel) {
    ChoiceDropdown(
        label = stringResource(R.string.sheet_video_container),
        options = VideoContainer.values().toList(),
        selected = if (state.remuxMkv) VideoContainer.MKV else state.videoContainer,
        optionLabel = { c -> c.ext?.uppercase() ?: stringResource(R.string.p5_container_auto) },
        onSelected = { c -> vm.edit { it.copy(videoContainer = c) } },
        modifier = Modifier.padding(top = 8.dp),
        enabled = !state.remuxMkv
    )
    if (state.remuxMkv) {
        Text(
            stringResource(R.string.fixb_mkv_overrides_container),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 4.dp)
        )
    }
}

@Composable
private fun InfoHeader(info: VideoInfo, showThumbnail: Boolean) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        if (showThumbnail && !info.thumbnailUrl.isNullOrBlank()) {
            AsyncImage(
                model = ImageRequest.Builder(LocalContext.current)
                .data(info.thumbnailUrl).size(336, 189).crossfade(150).build(),
                contentDescription = stringResource(R.string.cd_thumbnail),
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .size(width = 112.dp, height = 63.dp)
                    .clip(RoundedCornerShape(10.dp))
            )
            Spacer(Modifier.width(12.dp))
        }
        Column(Modifier.weight(1f)) {
            Text(info.title, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
            info.uploader?.let {
                Text(
                    stringResource(R.string.sheet_uploader, it),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            if (info.isLive) {
                Text(
                    stringResource(R.string.sheet_live_warning),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error
                )
            }
            info.durationSeconds?.let {
                Text(
                    stringResource(R.string.sheet_duration, FormatUtils.formatDuration(it, rememberAppLocale())),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3Api::class)
@Composable
private fun CommandBlock(state: SheetUiState, vm: DownloadSheetViewModel) {
    SectionLabel(stringResource(R.string.sheet_command_label))
    OutlinedTextField(
        value = state.command,
        onValueChange = { text -> vm.edit { it.copy(command = text, commandError = false) } },
        placeholder = { Text(stringResource(R.string.sheet_command_hint)) },
        isError = state.commandError,
        supportingText = {
            Text(
                stringResource(if (state.commandError) R.string.error_command_empty else R.string.p4_sheet_command_note)
            )
        },
        minLines = 3,
        modifier = Modifier.fillMaxWidth()
    )
    if (state.commandShortcuts.isNotEmpty()) {
        Spacer(Modifier.height(8.dp))
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            state.commandShortcuts.forEach { shortcut ->
                AssistChip(
                    onClick = {
                        vm.edit {
                            val joined = listOf(it.command.trim(), shortcut)
                                .filter { part -> part.isNotEmpty() }
                                .joinToString(" ")
                            it.copy(command = joined, commandError = false)
                        }
                    },
                    label = { Text(shortcut, maxLines = 1) }
                )
            }
        }
    }
}

@Composable
private fun OptionsBlock(state: SheetUiState, info: VideoInfo?, vm: DownloadSheetViewModel) {
    if (state.playlistPossible) {
        SwitchRow(
            label = stringResource(R.string.sheet_option_playlist),
            summary = info?.playlistCount?.takeIf { it > 0 }
                ?.let { stringResource(R.string.sheet_option_playlist_summary, it) }
                ?: stringResource(R.string.p4_sheet_playlist_possible),
            checked = state.downloadPlaylist,
            onCheckedChange = { on -> vm.edit { it.copy(downloadPlaylist = on, playlistItemsError = false) } }
        )
        if (state.downloadPlaylist && info != null) {
            PlaylistPicker(
                info = info,
                items = state.playlistItems,
                itemsError = state.playlistItemsError,
                onItemsChange = { text -> vm.edit { it.copy(playlistItems = text, playlistItemsError = false) } }
            )
        }
    }

    SwitchRow(
        label = stringResource(R.string.sheet_option_subtitles),
        checked = state.downloadSubtitles,
        onCheckedChange = { on -> vm.edit { it.copy(downloadSubtitles = on) } }
    )
    OutlinedTextField(
        value = state.subtitleLanguages,
        onValueChange = { text -> vm.edit { it.copy(subtitleLanguages = text) } },
        label = { Text(stringResource(R.string.sheet_option_subtitle_languages)) },
        enabled = state.downloadSubtitles,
        singleLine = true,
        modifier = Modifier.fillMaxWidth()
    )
    SwitchRow(
        label = stringResource(R.string.settings_format_subtitle_embed),
        checked = state.embedSubtitles && state.downloadSubtitles,
        enabled = state.downloadSubtitles,
        onCheckedChange = { on -> vm.edit { it.copy(embedSubtitles = on) } }
    )
    SwitchRow(
        label = stringResource(R.string.sheet_option_thumbnail),
        checked = state.writeThumbnail,
        onCheckedChange = { on -> vm.edit { it.copy(writeThumbnail = on) } }
    )
    SwitchRow(
        label = stringResource(R.string.sheet_option_embed_thumbnail),
        checked = state.embedThumbnail,
        onCheckedChange = { on -> vm.edit { it.copy(embedThumbnail = on) } }
    )
    SwitchRow(
        label = stringResource(R.string.sheet_option_embed_metadata),
        checked = state.embedMetadata,
        onCheckedChange = { on -> vm.edit { it.copy(embedMetadata = on) } }
    )
    ScheduleBlock(state, vm)
}

/** Next 2:00 AM local time (tonight if it is still ahead, else tomorrow night). */
private fun tonightTwoAmMillis(): Long {
    val cal = Calendar.getInstance().apply {
        set(Calendar.HOUR_OF_DAY, 2)
        set(Calendar.MINUTE, 0)
        set(Calendar.SECOND, 0)
        set(Calendar.MILLISECOND, 0)
    }
    if (cal.timeInMillis <= System.currentTimeMillis()) {
        cal.add(Calendar.DAY_OF_YEAR, 1)
    }
    return cal.timeInMillis
}

/** Scheduled start choices (22 Dec 2026): now, in 1 hour, in 3 hours, tonight 2 AM. */
@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3Api::class)
@Composable
private fun ScheduleBlock(state: SheetUiState, vm: DownloadSheetViewModel) {
    SectionLabel(stringResource(R.string.nabbo_schedule_label))
    val now = System.currentTimeMillis()
    val scheduled = state.scheduledAtMillis?.takeIf { it > now }
    val choices: List<Pair<Int, Long?>> = listOf(
        R.string.nabbo_schedule_now to null,
        R.string.nabbo_schedule_1h to now + 60L * 60L * 1000L,
        R.string.nabbo_schedule_3h to now + 3L * 60L * 60L * 1000L,
        R.string.nabbo_schedule_tonight to tonightTwoAmMillis()
    )
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        choices.forEach { (labelRes, at) ->
            val selected = if (at == null) {
                scheduled == null
            } else {
                scheduled != null && kotlin.math.abs(scheduled - at) < 30L * 60L * 1000L
            }
            FilterChip(
                selected = selected,
                onClick = { vm.edit { it.copy(scheduledAtMillis = at) } },
                label = { Text(stringResource(labelRes)) },
                modifier = Modifier.heightIn(min = 48.dp)
            )
        }
    }
    scheduled?.let { at ->
        val formatted = DateFormat.getDateTimeInstance(
            DateFormat.MEDIUM, DateFormat.SHORT
        ).format(Date(at))
        Text(
            stringResource(R.string.nabbo_scheduled_for, formatted),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 6.dp)
        )
    }
}
