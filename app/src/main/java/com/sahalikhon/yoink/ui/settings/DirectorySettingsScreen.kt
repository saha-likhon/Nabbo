package com.sahalikhon.yoink.ui.settings

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material3.AssistChip
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.documentfile.provider.DocumentFile
import com.sahalikhon.yoink.R
import com.sahalikhon.yoink.data.model.AppSettings
import com.sahalikhon.yoink.data.model.SubdirectoryMode
import com.sahalikhon.yoink.ui.settings.components.FieldError
import com.sahalikhon.yoink.ui.settings.components.SettingsChoiceDialog
import com.sahalikhon.yoink.ui.settings.components.SettingsSectionHeader
import com.sahalikhon.yoink.ui.settings.components.subdirectoryLabel
import com.sahalikhon.yoink.ui.settings.components.SettingsClickItem
import com.sahalikhon.yoink.ui.settings.components.SettingsNote
import com.sahalikhon.yoink.ui.settings.components.SettingsPage
import com.sahalikhon.yoink.ui.settings.components.SettingsResetItem
import com.sahalikhon.yoink.ui.settings.components.SettingsSwitchItem
import com.sahalikhon.yoink.ui.settings.components.SettingsTextDialog
import com.sahalikhon.yoink.ui.components.rememberAppLocale
import com.sahalikhon.yoink.util.FormatUtils
import com.sahalikhon.yoink.util.OutputTemplate
import com.sahalikhon.yoink.util.TempFiles
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private data class FolderInfo(val name: String?, val writable: Boolean)

private fun readFolder(context: Context, uriString: String?): FolderInfo {
    if (uriString == null) return FolderInfo(null, true)
    return runCatching {
        val doc = DocumentFile.fromTreeUri(context, Uri.parse(uriString))
        FolderInfo(doc?.name ?: Uri.parse(uriString).lastPathSegment, doc?.canWrite() == true)
    }.getOrDefault(FolderInfo(Uri.parse(uriString).lastPathSegment, false))
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DirectorySettingsScreen(
    settings: AppSettings,
    viewModel: SettingsViewModel,
    onBack: () -> Unit
) {
    val d = settings.directory
    val context = LocalContext.current
    val locale = rememberAppLocale()
    val scope = rememberCoroutineScope()
    var templateDialog by rememberSaveable { mutableStateOf(false) }
    var subdirectoryDialog by rememberSaveable { mutableStateOf(false) }
    var tempCleared by rememberSaveable { mutableStateOf(false) }

    fun persist(uri: Uri, oldUri: String?): Boolean {
        val ok = runCatching {
            context.contentResolver.takePersistableUriPermission(
                uri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
            )
        }.isSuccess
        if (ok && !oldUri.isNullOrBlank() && oldUri != uri.toString()) {
            // Release the replaced grant; persisted grants are capped (128).
            runCatching {
                context.contentResolver.releasePersistableUriPermission(
                    Uri.parse(oldUri),
                    Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                )
            }
        }
        return ok
    }

    val mainLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) {
            if (persist(uri, d.directoryUri)) viewModel.setDirectoryUri(uri.toString())
        }
    }
    val videoLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) {
            if (persist(uri, d.videoDirectoryUri)) viewModel.updateDirectory { it.copy(videoDirectoryUri = uri.toString()) }
        }
    }
    val audioLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) {
            if (persist(uri, d.audioDirectoryUri)) viewModel.updateDirectory { it.copy(audioDirectoryUri = uri.toString()) }
        }
    }
    val commandLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) {
            if (persist(uri, d.commandDirectoryUri)) viewModel.updateDirectory { it.copy(commandDirectoryUri = uri.toString()) }
        }
    }

    val folder by produceState(FolderInfo(null, true), d.directoryUri) {
        value = withContext(Dispatchers.IO) { readFolder(context, d.directoryUri) }
    }
    val videoFolder by produceState(FolderInfo(null, true), d.videoDirectoryUri) {
        value = withContext(Dispatchers.IO) { readFolder(context, d.videoDirectoryUri) }
    }
    val audioFolder by produceState(FolderInfo(null, true), d.audioDirectoryUri) {
        value = withContext(Dispatchers.IO) { readFolder(context, d.audioDirectoryUri) }
    }
    val commandFolder by produceState(FolderInfo(null, true), d.commandDirectoryUri) {
        value = withContext(Dispatchers.IO) { readFolder(context, d.commandDirectoryUri) }
    }
    var tempBytes by rememberSaveable { mutableLongStateOf(-1L) }
    androidx.compose.runtime.LaunchedEffect(Unit) {
        tempBytes = withContext(Dispatchers.IO) {
            runCatching { TempFiles.sizeBytes(context) }.getOrDefault(0L)
        }
    }

    SettingsPage(title = stringResource(R.string.settings_section_directory), onBack = onBack) {
        SettingsClickItem(
            title = stringResource(R.string.p5_dir_download_folder),
            summary = folder.name ?: stringResource(R.string.settings_dir_default_location),
            icon = Icons.Outlined.Folder,
            onClick = { mainLauncher.launch(null) }
        )
        if (d.directoryUri != null && !folder.writable) {
            SettingsNote(stringResource(R.string.settings_dir_access_lost))
        } else {
            SettingsNote(stringResource(R.string.p6_dir_default_note))
        }
        if (d.directoryUri != null) {
            SettingsClickItem(
                title = stringResource(R.string.settings_dir_reset),
                onClick = { viewModel.setDirectoryUri(null) }
            )
        }

        FolderRow(
            title = stringResource(R.string.p6_dir_video_folder),
            uri = d.videoDirectoryUri,
            name = videoFolder.name,
            onPick = { videoLauncher.launch(null) },
            onReset = { viewModel.updateDirectory { it.copy(videoDirectoryUri = null) } }
        )
        FolderRow(
            title = stringResource(R.string.p6_dir_audio_folder),
            uri = d.audioDirectoryUri,
            name = audioFolder.name,
            onPick = { audioLauncher.launch(null) },
            onReset = { viewModel.updateDirectory { it.copy(audioDirectoryUri = null) } }
        )
        FolderRow(
            title = stringResource(R.string.p6_dir_command_folder),
            uri = d.commandDirectoryUri,
            name = commandFolder.name,
            onPick = { commandLauncher.launch(null) },
            onReset = { viewModel.updateDirectory { it.copy(commandDirectoryUri = null) } }
        )

        SettingsSwitchItem(
            title = stringResource(R.string.p6_dir_private_title),
            summary = stringResource(R.string.p6_dir_private_summary),
            checked = d.usePrivateDirectory,
            onCheckedChange = { on -> viewModel.updateDirectory { it.copy(usePrivateDirectory = on) } }
        )
        SettingsClickItem(
            title = stringResource(R.string.p6_dir_subdirectory_title),
            summary = subdirectoryLabel(d.effectiveSubdirectoryMode) + " — " +
                stringResource(R.string.p6_dir_subdirectory_summary),
            onClick = { subdirectoryDialog = true }
        )
        // The legacy "subfolder per site" toggle is gone: the picker above
        // (SITE) replaces it. Stored legacy values still read as SITE via
        // effectiveSubdirectoryMode, and picking here clears the legacy flag.
        SettingsSwitchItem(
            title = stringResource(R.string.p6_dir_restrict_title),
            summary = stringResource(R.string.p6_dir_restrict_summary),
            checked = d.restrictFilenames,
            onCheckedChange = { on -> viewModel.updateDirectory { it.copy(restrictFilenames = on) } }
        )
        SettingsClickItem(
            title = stringResource(R.string.settings_dir_filename_template),
            summary = d.filenameTemplate,
            onClick = { templateDialog = true }
        )

        SettingsSectionHeader(stringResource(R.string.p6_dir_temp_title))
        SettingsClickItem(
            title = stringResource(R.string.p6_dir_temp_clear),
            summary = if (tempCleared) {
                stringResource(
                    R.string.fixb_temp_cleared_remaining,
                    FormatUtils.formatBytes(tempBytes.coerceAtLeast(0L), locale)
                )
            } else {
                stringResource(
                    R.string.p6_dir_temp_summary,
                    FormatUtils.formatBytes(tempBytes.coerceAtLeast(0L), locale)
                )
            },
            onClick = {
                scope.launch {
                    tempBytes = withContext(Dispatchers.IO) {
                        runCatching { TempFiles.clear(context) }
                        runCatching { TempFiles.sizeBytes(context) }.getOrDefault(0L)
                    }
                    tempCleared = true
                }
            }
        )
        SettingsResetItem(onReset = { viewModel.resetSection(SettingsSection.DIRECTORY) })
    }

    if (subdirectoryDialog) {
        SettingsChoiceDialog(
            title = stringResource(R.string.p6_dir_subdirectory_title),
            options = SubdirectoryMode.values().toList(),
            selected = d.effectiveSubdirectoryMode,
            label = { subdirectoryLabel(it) },
            onSelect = { m ->
                viewModel.updateDirectory { it.copy(subdirectoryMode = m, subfolderPerSite = false) }
            },
            onDismiss = { subdirectoryDialog = false }
        )
    }

    if (templateDialog) {
        SettingsTextDialog(
            title = stringResource(R.string.settings_dir_filename_template),
            initial = d.filenameTemplate,
            hint = stringResource(R.string.settings_dir_filename_template_summary),
            validate = { text ->
                when (OutputTemplate.validate(text)) {
                    OutputTemplate.Validation.OK -> null
                    OutputTemplate.Validation.EMPTY -> FieldError(R.string.p5_template_error_empty)
                    OutputTemplate.Validation.PATH_SEPARATOR -> FieldError(R.string.p5_template_error_separator)
                    OutputTemplate.Validation.MISSING_EXTENSION ->
                        FieldError(R.string.p5_template_error_extension, listOf("%(ext)s"))
                    OutputTemplate.Validation.TOO_LONG -> FieldError(R.string.p5_template_error_too_long)
                }
            },
            onConfirm = { text -> viewModel.updateDirectory { it.copy(filenameTemplate = OutputTemplate.normalize(text)) } },
            onDismiss = { templateDialog = false }
        ) { text, setText ->
            if (OutputTemplate.validate(text) == OutputTemplate.Validation.OK) {
                Text(
                    stringResource(R.string.p5_template_preview, OutputTemplate.preview(text.trim())),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 4.dp)
                )
            }
            Text(
                stringResource(R.string.p5_template_presets),
                style = MaterialTheme.typography.labelMedium,
                modifier = Modifier.padding(top = 12.dp, bottom = 4.dp)
            )
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                OutputTemplate.PRESETS.forEach { preset ->
                    AssistChip(onClick = { setText(preset) }, label = { Text(preset, maxLines = 1) })
                }
            }
            Text(
                stringResource(R.string.p6_dir_template_tokens),
                style = MaterialTheme.typography.labelMedium,
                modifier = Modifier.padding(top = 12.dp, bottom = 4.dp)
            )
            TokenChips(onInsert = { token ->
                // Keep %(ext)s last: insert before it when present.
                val ext = "%(ext)s"
                val trimmed = text.trim()
                setText(
                    if (trimmed.endsWith(ext)) {
                        trimmed.removeSuffix(ext).trimEnd('.', ' ', '-') + " " + token + "." + ext
                    } else {
                        trimmed + token
                    }
                )
            })
        }
    }
}

@Composable
private fun FolderRow(
    title: String,
    uri: String?,
    name: String?,
    onPick: () -> Unit,
    onReset: () -> Unit
) {
    SettingsClickItem(
        title = title,
        summary = name ?: uri ?: stringResource(R.string.p6_dir_folder_not_set),
        icon = Icons.Outlined.Folder,
        onClick = onPick
    )
    if (uri != null) {
        SettingsClickItem(
            title = stringResource(R.string.p6_dir_folder_reset),
            summary = uri,
            onClick = onReset
        )
    }
}

@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3Api::class)
@Composable
private fun TokenChips(onInsert: (String) -> Unit) {
    val tokens = listOf(
        "%(title)s", "%(uploader)s", "%(id)s", "%(upload_date)s",
        "%(playlist_index)02d", "%(extractor)s", "%(duration)s"
    )
    FlowRow(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        tokens.forEach { token ->
            AssistChip(onClick = { onInsert(token) }, label = { Text(token, maxLines = 1) })
        }
    }
}
