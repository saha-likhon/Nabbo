package com.sahalikhon.yoink.ui.settings

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.sahalikhon.yoink.R
import com.sahalikhon.yoink.data.model.AppSettings
import com.sahalikhon.yoink.data.model.CommandTemplate
import com.sahalikhon.yoink.ui.settings.components.SettingsClickItem
import com.sahalikhon.yoink.ui.settings.components.SettingsConfirmDialog
import com.sahalikhon.yoink.ui.settings.components.SettingsNote
import com.sahalikhon.yoink.ui.settings.components.SettingsPage
import com.sahalikhon.yoink.ui.settings.components.SettingsResetItem
import com.sahalikhon.yoink.ui.settings.components.SettingsSectionHeader
import com.sahalikhon.yoink.ui.settings.components.SettingsTextDialog
import com.sahalikhon.yoink.ui.settings.components.FieldError
import java.util.UUID

/**
 * Options Yoink blocks for safety (mirrors the engine's blocked list, plus
 * external-downloader): rejected at template/shortcut save time with a clear
 * message instead of failing later at download time.
 */
private val BLOCKED_COMMAND_OPTIONS = setOf(
    "--exec", "--exec-before-download", "--external-downloader",
    "--external-downloader-args", "--config-location", "--config-locations",
    "--plugin-dirs", "--cache-dir", "--ffmpeg-location", "--paths",
    "--batch-file", "--load-info-json", "--netrc-cmd", "--netrc-location",
    "--cookies", "--cookies-from-browser", "--download-archive",
    "--print-to-file", "--update", "--update-to"
)

/** First blocked option in [command], or null when the command may be saved. */
internal fun blockedCommandOption(command: String): String? {
    for (raw in command.split(Regex("\\s+"))) {
        val token = raw.trim().trim('\'', '"')
        if (token.isEmpty()) continue
        if (token.startsWith("--")) {
            val name = token.substringBefore('=')
            if (name in BLOCKED_COMMAND_OPTIONS) return name
        } else if (token.length >= 2 && token[0] == '-' && token[1].isLetter()) {
            val cluster = token.drop(1).takeWhile { it.isLetter() }
            // -a (batch file), -P (paths), -U (self-update), incl. clusters.
            if (cluster.any { it == 'a' || it == 'P' || it == 'U' }) return token
        }
    }
    return null
}

/**
 * Custom command settings: reusable yt-dlp argument templates (one selected for
 * Command downloads) plus short shortcut snippets offered in the download sheet.
 */
@Composable
fun CommandSettingsScreen(
    settings: AppSettings,
    viewModel: SettingsViewModel,
    onBack: () -> Unit
) {
    val c = settings.command
    // null = closed; "" = creating; otherwise the id being edited.
    var editingId by rememberSaveable { mutableStateOf<String?>(null) }
    var deleteTarget by rememberSaveable { mutableStateOf<String?>(null) }
    var addShortcut by rememberSaveable { mutableStateOf(false) }

    SettingsPage(title = stringResource(R.string.p6_section_command), onBack = onBack) {
        SettingsNote(stringResource(R.string.p6_command_note))

        SettingsSectionHeader(stringResource(R.string.p6_command_templates))
        if (c.templates.isEmpty()) {
            SettingsNote(stringResource(R.string.p6_command_no_templates))
        }
        c.templates.forEach { template ->
            val selected = template.id == c.selectedTemplateId
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .selectable(
                        selected = selected,
                        role = Role.RadioButton,
                        onClick = {
                            viewModel.updateCommand { it.copy(selectedTemplateId = template.id) }
                        }
                    )
                    .padding(start = 16.dp, end = 4.dp, top = 8.dp, bottom = 8.dp)
            ) {
                RadioButton(selected = selected, onClick = null)
                Column(Modifier.weight(1f).padding(start = 12.dp)) {
                    Text(template.name, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(
                        if (selected) stringResource(R.string.p6_command_selected) else template.command,
                        style = MaterialTheme.typography.bodySmall,
                        color = if (selected) MaterialTheme.colorScheme.primary
                        else MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (selected) {
                        Text(
                            template.command,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                IconButton(onClick = { editingId = template.id }) {
                    Icon(Icons.Outlined.Edit, contentDescription = stringResource(R.string.p6_command_edit_template))
                }
                IconButton(onClick = { deleteTarget = template.id }) {
                    Icon(Icons.Outlined.Delete, contentDescription = stringResource(R.string.p6_command_delete_template))
                }
            }
        }
        SettingsClickItem(
            title = stringResource(R.string.p6_command_add_template),
            icon = Icons.Outlined.Add,
            onClick = { editingId = "" }
        )

        SettingsSectionHeader(stringResource(R.string.p6_command_shortcuts))
        SettingsNote(stringResource(R.string.p6_command_shortcuts_note))
        if (c.shortcuts.isEmpty()) {
            SettingsNote(stringResource(R.string.p6_command_no_shortcuts))
        }
        c.shortcuts.forEach { shortcut ->
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp, top = 4.dp, bottom = 4.dp)
            ) {
                Text(
                    shortcut,
                    style = MaterialTheme.typography.bodyLarge,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                IconButton(onClick = {
                    viewModel.updateCommand { it.copy(shortcuts = it.shortcuts - shortcut) }
                }) {
                    Icon(Icons.Outlined.Delete, contentDescription = stringResource(R.string.p6_command_delete_shortcut))
                }
            }
        }
        SettingsClickItem(
            title = stringResource(R.string.p6_command_add_shortcut),
            icon = Icons.Outlined.Add,
            onClick = { addShortcut = true }
        )

        SettingsResetItem(onReset = { viewModel.resetSection(SettingsSection.COMMAND) })
    }

    editingId?.let { id ->
        val existing = c.templates.firstOrNull { it.id == id }
        TemplateDialog(
            existing = existing,
            onDismiss = { editingId = null },
            onSave = { name, command ->
                viewModel.updateCommand { cur ->
                    if (existing == null) {
                        val created = CommandTemplate(
                            id = UUID.randomUUID().toString(),
                            name = name,
                            command = command
                        )
                        cur.copy(
                            templates = cur.templates + created,
                            selectedTemplateId = cur.selectedTemplateId ?: created.id
                        )
                    } else {
                        cur.copy(
                            templates = cur.templates.map {
                                if (it.id == existing.id) it.copy(name = name, command = command) else it
                            }
                        )
                    }
                }
                editingId = null
            }
        )
    }

    deleteTarget?.let { id ->
        val target = c.templates.firstOrNull { it.id == id }
        if (target != null) {
            SettingsConfirmDialog(
                title = stringResource(R.string.p6_command_delete_template),
                body = stringResource(R.string.p6_command_delete_body, target.name),
                confirmLabel = stringResource(R.string.p6_command_delete_template),
                onConfirm = {
                    viewModel.updateCommand { cur ->
                        val remaining = cur.templates.filterNot { it.id == id }
                        cur.copy(
                            templates = remaining,
                            selectedTemplateId = if (cur.selectedTemplateId == id) {
                                remaining.firstOrNull()?.id
                            } else {
                                cur.selectedTemplateId
                            }
                        )
                    }
                    deleteTarget = null
                },
                onDismiss = { deleteTarget = null }
            )
        } else {
            deleteTarget = null
        }
    }

    if (addShortcut) {
        SettingsTextDialog(
            title = stringResource(R.string.p6_command_add_shortcut),
            initial = "",
            label = stringResource(R.string.p6_command_shortcut_label),
            validate = { text ->
                val blocked = blockedCommandOption(text)
                when {
                    text.isBlank() -> FieldError(R.string.p6_command_shortcut_error)
                    blocked != null -> FieldError(R.string.fixb_command_blocked, listOf(blocked))
                    else -> null
                }
            },
            onConfirm = { text ->
                val cleaned = text.trim()
                viewModel.updateCommand { cur ->
                    if (cleaned in cur.shortcuts) cur else cur.copy(shortcuts = cur.shortcuts + cleaned)
                }
            },
            onDismiss = { addShortcut = false }
        )
    }
}

@Composable
private fun TemplateDialog(
    existing: CommandTemplate?,
    onDismiss: () -> Unit,
    onSave: (name: String, command: String) -> Unit
) {
    var name by rememberSaveable(existing?.id) { mutableStateOf(existing?.name.orEmpty()) }
    var command by rememberSaveable(existing?.id) { mutableStateOf(existing?.command.orEmpty()) }
    val nameError = name.isBlank()
    val blockedOption = blockedCommandOption(command)
    val commandError = command.isBlank() || blockedOption != null
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                stringResource(
                    if (existing == null) R.string.p6_command_add_template
                    else R.string.p6_command_edit_template
                )
            )
        },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text(stringResource(R.string.p6_command_template_name)) },
                    singleLine = true,
                    isError = nameError,
                    supportingText = {
                        if (nameError) Text(stringResource(R.string.p6_command_template_name_error))
                    },
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = command,
                    onValueChange = { command = it },
                    label = { Text(stringResource(R.string.p6_command_template_command)) },
                    placeholder = { Text(stringResource(R.string.p6_command_template_hint)) },
                    minLines = 3,
                    isError = commandError,
                    supportingText = {
                        Text(
                            when {
                                blockedOption != null ->
                                    stringResource(R.string.fixb_command_blocked, blockedOption)
                                command.isBlank() ->
                                    stringResource(R.string.p6_command_template_command_error)
                                else -> stringResource(R.string.p6_command_template_hint)
                            }
                        )
                    },
                    modifier = Modifier.fillMaxWidth().padding(top = 8.dp)
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = { onSave(name.trim(), command.trim()) },
                enabled = !nameError && !commandError
            ) { Text(stringResource(R.string.common_save)) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.common_cancel)) }
        }
    )
}
