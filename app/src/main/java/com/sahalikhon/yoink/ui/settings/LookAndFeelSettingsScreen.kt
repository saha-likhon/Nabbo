package com.sahalikhon.yoink.ui.settings

import android.os.Build
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.sahalikhon.yoink.R
import com.sahalikhon.yoink.data.model.AppLanguage
import com.sahalikhon.yoink.data.model.AppSettings
import com.sahalikhon.yoink.data.model.ColorPalette
import com.sahalikhon.yoink.data.model.ThemeMode
import com.sahalikhon.yoink.ui.settings.components.SettingsChoiceDialog
import com.sahalikhon.yoink.ui.settings.components.SettingsClickItem
import com.sahalikhon.yoink.ui.settings.components.SettingsPage
import com.sahalikhon.yoink.ui.settings.components.SettingsResetItem
import com.sahalikhon.yoink.ui.settings.components.SettingsSectionHeader
import com.sahalikhon.yoink.ui.settings.components.SettingsSwitchItem
import com.sahalikhon.yoink.ui.settings.components.languageLabel
import com.sahalikhon.yoink.ui.settings.components.paletteLabel
import com.sahalikhon.yoink.ui.settings.components.themeModeLabel
import com.sahalikhon.yoink.ui.theme.yoinkPaletteSwatch

private enum class LookDialog { LANGUAGE, THEME }

@Composable
fun LookAndFeelSettingsScreen(
    settings: AppSettings,
    viewModel: SettingsViewModel,
    onBack: () -> Unit
) {
    val l = settings.lookAndFeel
    var dialog by rememberSaveable { mutableStateOf<LookDialog?>(null) }
    val close = { dialog = null }

    SettingsPage(title = stringResource(R.string.settings_section_look), onBack = onBack) {
        SettingsSectionHeader(stringResource(R.string.p6_look_preview_title))
        ThemePreviewCard()

        SettingsClickItem(
            title = stringResource(R.string.settings_look_language),
            summary = languageLabel(l.language),
            onClick = { dialog = LookDialog.LANGUAGE }
        )
        SettingsClickItem(
            title = stringResource(R.string.settings_look_theme),
            summary = themeModeLabel(l.themeMode),
            onClick = { dialog = LookDialog.THEME }
        )
        SettingsSwitchItem(
            title = stringResource(R.string.settings_look_dynamic_color),
            summary = stringResource(R.string.settings_look_dynamic_color_summary),
            checked = l.dynamicColor,
            enabled = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S,
            onCheckedChange = { on -> viewModel.updateLookAndFeel { it.copy(dynamicColor = on) } }
        )
        SettingsSwitchItem(
            title = stringResource(R.string.settings_look_amoled),
            summary = stringResource(R.string.settings_look_amoled_summary),
            checked = l.pureBlackDark,
            onCheckedChange = { on -> viewModel.updateLookAndFeel { it.copy(pureBlackDark = on) } }
        )

        SettingsSectionHeader(stringResource(R.string.p6_look_palette_title))
        Text(
            stringResource(R.string.p6_look_palette_summary),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 16.dp)
        )
        Row(
            horizontalArrangement = Arrangement.spacedBy(16.dp),
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp)
        ) {
            ColorPalette.values().forEach { palette ->
                PaletteSwatch(
                    palette = palette,
                    selected = l.colorPalette == palette,
                    onClick = { viewModel.updateLookAndFeel { it.copy(colorPalette = palette) } }
                )
            }
        }
        Text(
            paletteLabel(l.colorPalette),
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.padding(horizontal = 16.dp)
        )

        SettingsResetItem(onReset = { viewModel.resetSection(SettingsSection.LOOK) })
    }

    when (dialog) {
        LookDialog.LANGUAGE -> SettingsChoiceDialog(
            title = stringResource(R.string.settings_look_language),
            options = AppLanguage.values().toList(),
            selected = l.language,
            label = { languageLabel(it) },
            onSelect = { lang -> viewModel.setLanguage(lang) },
            onDismiss = close
        )
        LookDialog.THEME -> SettingsChoiceDialog(
            title = stringResource(R.string.settings_look_theme),
            options = ThemeMode.values().toList(),
            selected = l.themeMode,
            label = { themeModeLabel(it) },
            onSelect = { m -> viewModel.setThemeMode(m) },
            onDismiss = close
        )
        null -> Unit
    }
}

/** Mini mock of a download card, drawn with the live colour scheme so palette/theme changes show at once. */
@Composable
private fun ThemePreviewCard() {
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        shape = RoundedCornerShape(16.dp),
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)
    ) {
        Column(Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier
                        .size(width = 80.dp, height = 45.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(MaterialTheme.colorScheme.primaryContainer)
                )
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        stringResource(R.string.p6_look_preview_sample_title),
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 1
                    )
                    Text(
                        stringResource(R.string.p6_look_preview_sample_subtitle),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            Spacer(Modifier.height(12.dp))
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(6.dp)
                    .clip(RoundedCornerShape(3.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant)
            ) {
                Box(
                    Modifier
                        .fillMaxWidth(0.65f)
                        .height(6.dp)
                        .clip(RoundedCornerShape(3.dp))
                        .background(MaterialTheme.colorScheme.primary)
                )
            }
            Spacer(Modifier.height(12.dp))
            Button(onClick = {}, modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.p6_look_preview_button))
            }
        }
    }
}

@Composable
private fun PaletteSwatch(palette: ColorPalette, selected: Boolean, onClick: () -> Unit) {
    val label = paletteLabel(palette)
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .size(48.dp)
            .clip(CircleShape)
            .background(yoinkPaletteSwatch(palette))
            .then(
                if (selected) {
                    Modifier.border(3.dp, MaterialTheme.colorScheme.onSurface, CircleShape)
                } else {
                    Modifier
                }
            )
            .clickable(onClick = onClick)
            .semantics {
                contentDescription = label
                role = Role.RadioButton
                this.selected = selected
            }
    ) {
        if (selected) {
            Icon(Icons.Filled.Check, contentDescription = null, tint = Color.White)
        }
    }
}
