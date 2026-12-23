package com.sahalikhon.yoink.ui.settings

import androidx.activity.compose.BackHandler
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.material.icons.outlined.Terminal
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.outlined.VideoSettings
import androidx.compose.material.icons.outlined.Wifi
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.sahalikhon.yoink.R
import com.sahalikhon.yoink.di.AppContainer
import com.sahalikhon.yoink.feature.PrivacySettingsScreen
import com.sahalikhon.yoink.feature.VaultScreen
import com.sahalikhon.yoink.ui.settings.components.SettingsClickItem
import com.sahalikhon.yoink.ui.settings.components.SettingsConfirmDialog
import com.sahalikhon.yoink.ui.settings.components.SettingsPage

private enum class SettingsPageId { ROOT, GENERAL, DIRECTORY, FORMAT, NETWORK, COMMAND, LOOK, INTERFACE, PRIVACY, VAULT, ABOUT }

/**
 * Settings entry point called by Part 4 navigation.
 * Sub-pages are switched inside this composable, so the host needs just one route.
 */
@Composable
fun SettingsScreen(
    container: AppContainer,
    onBack: () -> Unit,
    openNetwork: Boolean = false,
    onNetworkOpened: () -> Unit = {}
) {
    val viewModel: SettingsViewModel = viewModel(factory = SettingsViewModel.factory(container))
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    var page by rememberSaveable { mutableStateOf(SettingsPageId.ROOT) }
    val toRoot = { page = SettingsPageId.ROOT }
    LaunchedEffect(openNetwork) {
        if (openNetwork) {
            page = SettingsPageId.NETWORK
            onNetworkOpened()
        }
    }

    BackHandler(enabled = page != SettingsPageId.ROOT) { page = SettingsPageId.ROOT }

    when (page) {
        SettingsPageId.ROOT -> SettingsRoot(
            onBack = onBack,
            onOpen = { page = it },
            onResetAll = { viewModel.resetAll() }
        )
        SettingsPageId.GENERAL -> GeneralSettingsScreen(settings, viewModel, toRoot)
        SettingsPageId.DIRECTORY -> DirectorySettingsScreen(settings, viewModel, toRoot)
        SettingsPageId.FORMAT -> FormatSettingsScreen(settings, viewModel, toRoot)
        SettingsPageId.NETWORK -> NetworkSettingsScreen(settings, viewModel, toRoot)
        SettingsPageId.LOOK -> LookAndFeelSettingsScreen(settings, viewModel, toRoot)
        SettingsPageId.INTERFACE -> InterfaceSettingsScreen(settings, viewModel, toRoot)
        SettingsPageId.COMMAND -> CommandSettingsScreen(settings, viewModel, toRoot)
        SettingsPageId.PRIVACY -> PrivacySettingsScreen(
            onBack = toRoot,
            onOpenVault = { page = SettingsPageId.VAULT }
        )
        SettingsPageId.VAULT -> VaultScreen(onBack = { page = SettingsPageId.PRIVACY })
        SettingsPageId.ABOUT -> AboutScreen(settings, viewModel, toRoot)
    }
}

@Composable
private fun SettingsRoot(
    onBack: () -> Unit,
    onOpen: (SettingsPageId) -> Unit,
    onResetAll: () -> Unit
) {
    var confirmReset by rememberSaveable { mutableStateOf(false) }

    SettingsPage(title = stringResource(R.string.settings_title), onBack = onBack) {
        SettingsClickItem(
            title = stringResource(R.string.settings_section_general),
            summary = stringResource(R.string.settings_section_general_summary),
            icon = Icons.Outlined.Notifications,
            onClick = { onOpen(SettingsPageId.GENERAL) },
            trailing = { Chevron() }
        )
        SettingsClickItem(
            title = stringResource(R.string.settings_section_directory),
            summary = stringResource(R.string.settings_section_directory_summary),
            icon = Icons.Outlined.Folder,
            onClick = { onOpen(SettingsPageId.DIRECTORY) },
            trailing = { Chevron() }
        )
        SettingsClickItem(
            title = stringResource(R.string.settings_section_format),
            summary = stringResource(R.string.settings_section_format_summary),
            icon = Icons.Outlined.VideoSettings,
            onClick = { onOpen(SettingsPageId.FORMAT) },
            trailing = { Chevron() }
        )
        SettingsClickItem(
            title = stringResource(R.string.settings_section_network),
            summary = stringResource(R.string.settings_section_network_summary),
            icon = Icons.Outlined.Wifi,
            onClick = { onOpen(SettingsPageId.NETWORK) },
            trailing = { Chevron() }
        )
        SettingsClickItem(
            title = stringResource(R.string.p6_section_command),
            summary = stringResource(R.string.p6_section_command_summary),
            icon = Icons.Outlined.Terminal,
            onClick = { onOpen(SettingsPageId.COMMAND) },
            trailing = { Chevron() }
        )
        SettingsClickItem(
            title = stringResource(R.string.settings_section_look),
            summary = stringResource(R.string.settings_section_look_summary),
            icon = Icons.Outlined.Palette,
            onClick = { onOpen(SettingsPageId.LOOK) },
            trailing = { Chevron() }
        )
        SettingsClickItem(
            title = stringResource(R.string.settings_section_interface),
            summary = stringResource(R.string.settings_section_interface_summary),
            icon = Icons.Outlined.Tune,
            onClick = { onOpen(SettingsPageId.INTERFACE) },
            trailing = { Chevron() }
        )
        SettingsClickItem(
            title = stringResource(R.string.b11_privacy_title),
            summary = stringResource(R.string.b11_privacy_summary),
            icon = Icons.Outlined.Lock,
            onClick = { onOpen(SettingsPageId.PRIVACY) },
            trailing = { Chevron() }
        )
        SettingsClickItem(
            title = stringResource(R.string.settings_section_about),
            summary = stringResource(R.string.settings_section_about_summary),
            icon = Icons.Outlined.Info,
            onClick = { onOpen(SettingsPageId.ABOUT) },
            trailing = { Chevron() }
        )
        SettingsClickItem(
            title = stringResource(R.string.p5_reset_all),
            summary = stringResource(R.string.p5_reset_all_summary),
            onClick = { confirmReset = true }
        )
    }

    if (confirmReset) {
        SettingsConfirmDialog(
            title = stringResource(R.string.p5_reset_all_title),
            body = stringResource(R.string.p5_reset_all_body),
            confirmLabel = stringResource(R.string.common_reset),
            onConfirm = onResetAll,
            onDismiss = { confirmReset = false }
        )
    }
}

@Composable
private fun Chevron() {
    Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null)
}
