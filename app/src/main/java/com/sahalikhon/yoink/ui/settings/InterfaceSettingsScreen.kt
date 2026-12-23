package com.sahalikhon.yoink.ui.settings

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.stringResource
import com.sahalikhon.yoink.R
import com.sahalikhon.yoink.data.model.AppSettings
import com.sahalikhon.yoink.data.model.DownloadMode
import com.sahalikhon.yoink.data.model.QualityBehaviour
import com.sahalikhon.yoink.ui.settings.components.SettingsChoiceDialog
import com.sahalikhon.yoink.ui.settings.components.SettingsClickItem
import com.sahalikhon.yoink.ui.settings.components.SettingsNote
import com.sahalikhon.yoink.ui.settings.components.SettingsPage
import com.sahalikhon.yoink.ui.settings.components.SettingsResetItem
import com.sahalikhon.yoink.ui.settings.components.SettingsSwitchItem
import com.sahalikhon.yoink.ui.settings.components.downloadModeLabel
import com.sahalikhon.yoink.ui.settings.components.qualityBehaviourLabel
import com.sahalikhon.yoink.ui.settings.components.qualityBehaviourSummary

@Composable
fun InterfaceSettingsScreen(
    settings: AppSettings,
    viewModel: SettingsViewModel,
    onBack: () -> Unit
) {
    val i = settings.interfaceSettings
    var typeDialog by rememberSaveable { mutableStateOf(false) }
    var qualityDialog by rememberSaveable { mutableStateOf(false) }
    SettingsPage(title = stringResource(R.string.settings_section_interface), onBack = onBack) {
        SettingsClickItem(
            title = stringResource(R.string.p6_interface_default_type),
            summary = downloadModeLabel(settings.format.defaultMode),
            onClick = { typeDialog = true }
        )
        SettingsClickItem(
            title = stringResource(R.string.p6_quality_behaviour_title),
            summary = qualityBehaviourLabel(i.defaultQualityBehaviour) +
                " — " + qualityBehaviourSummary(i.defaultQualityBehaviour),
            onClick = { qualityDialog = true }
        )
        SettingsSwitchItem(
            title = stringResource(R.string.settings_general_clipboard),
            summary = stringResource(R.string.settings_general_clipboard_summary),
            checked = i.clipboardDetection,
            onCheckedChange = { on -> viewModel.updateInterface { it.copy(clipboardDetection = on) } }
        )
        SettingsSwitchItem(
            title = stringResource(R.string.settings_ui_quick_download),
            summary = stringResource(R.string.settings_ui_quick_download_summary),
            checked = i.quickDownload,
            onCheckedChange = { on -> viewModel.updateInterface { it.copy(quickDownload = on) } }
        )
        if (i.quickDownload) SettingsNote(stringResource(R.string.p5_ui_quick_download_note))
        SettingsSwitchItem(
            title = stringResource(R.string.settings_ui_show_thumbnails),
            checked = i.showThumbnails,
            onCheckedChange = { on -> viewModel.updateInterface { it.copy(showThumbnails = on) } }
        )
        SettingsSwitchItem(
            title = stringResource(R.string.settings_ui_haptics),
            checked = i.hapticFeedback,
            onCheckedChange = { on -> viewModel.updateInterface { it.copy(hapticFeedback = on) } }
        )
        SettingsSwitchItem(
            title = stringResource(R.string.p5_ui_confirm_delete),
            summary = stringResource(R.string.p5_ui_confirm_delete_summary),
            checked = i.confirmBeforeDelete,
            onCheckedChange = { on -> viewModel.updateInterface { it.copy(confirmBeforeDelete = on) } }
        )
        SettingsResetItem(onReset = { viewModel.resetSection(SettingsSection.INTERFACE) })
    }
    if (typeDialog) {
        SettingsChoiceDialog(
            title = stringResource(R.string.p6_interface_default_type),
            options = DownloadMode.values().toList(),
            selected = settings.format.defaultMode,
            label = { downloadModeLabel(it) },
            onSelect = { m -> viewModel.updateFormat { it.copy(defaultMode = m) } },
            onDismiss = { typeDialog = false }
        )
    }
    if (qualityDialog) {
        SettingsChoiceDialog(
            title = stringResource(R.string.p6_quality_behaviour_title),
            options = QualityBehaviour.values().toList(),
            selected = i.defaultQualityBehaviour,
            label = { qualityBehaviourLabel(it) },
            onSelect = { q -> viewModel.updateInterface { it.copy(defaultQualityBehaviour = q) } },
            onDismiss = { qualityDialog = false }
        )
    }
}
