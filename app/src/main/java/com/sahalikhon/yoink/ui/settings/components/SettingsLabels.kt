package com.sahalikhon.yoink.ui.settings.components

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.sahalikhon.yoink.R
import com.sahalikhon.yoink.data.model.AppLanguage
import com.sahalikhon.yoink.data.model.ColorPalette
import com.sahalikhon.yoink.data.model.QualityBehaviour
import com.sahalikhon.yoink.data.model.SponsorBlockMode
import com.sahalikhon.yoink.data.model.SubdirectoryMode
import com.sahalikhon.yoink.data.model.AudioFormat
import com.sahalikhon.yoink.data.model.DownloadMode
import com.sahalikhon.yoink.data.model.QualitySelection
import com.sahalikhon.yoink.data.model.ThemeMode
import com.sahalikhon.yoink.data.model.VideoContainer
import com.sahalikhon.yoink.data.model.YtDlpChannel

/** Display names for Part 2 enums. Every string comes from Part 1 / Part 5 resources. */

@Composable
fun audioFormatLabel(f: AudioFormat): String = when (f) {
    AudioFormat.BEST -> stringResource(R.string.p5_audio_best)
    else -> f.name
}

@Composable
fun videoContainerLabel(c: VideoContainer): String = when (c) {
    VideoContainer.AUTO -> stringResource(R.string.p5_container_auto)
    else -> c.name
}

@Composable
fun themeModeLabel(m: ThemeMode): String = when (m) {
    ThemeMode.SYSTEM -> stringResource(R.string.settings_look_theme_system)
    ThemeMode.LIGHT -> stringResource(R.string.settings_look_theme_light)
    ThemeMode.DARK -> stringResource(R.string.settings_look_theme_dark)
}

@Composable
fun languageLabel(l: AppLanguage): String = when (l) {
    AppLanguage.ENGLISH -> stringResource(R.string.settings_look_language_en)
    AppLanguage.BENGALI -> stringResource(R.string.settings_look_language_bn)
    AppLanguage.SYSTEM -> stringResource(R.string.p6_language_system)
}

@Composable
fun sponsorBlockLabel(m: SponsorBlockMode): String = when (m) {
    SponsorBlockMode.OFF -> stringResource(R.string.p6_sponsorblock_off)
    SponsorBlockMode.REMOVE -> stringResource(R.string.p6_sponsorblock_remove)
    SponsorBlockMode.MARK -> stringResource(R.string.p6_sponsorblock_mark)
}

@Composable
fun subdirectoryLabel(m: SubdirectoryMode): String = when (m) {
    SubdirectoryMode.NONE -> stringResource(R.string.p6_dir_subdir_none)
    SubdirectoryMode.UPLOADER -> stringResource(R.string.p6_dir_subdir_uploader)
    SubdirectoryMode.PLAYLIST -> stringResource(R.string.p6_dir_subdir_playlist)
    SubdirectoryMode.SITE -> stringResource(R.string.p6_dir_subdir_site)
}

@Composable
fun paletteLabel(p: ColorPalette): String = when (p) {
    ColorPalette.GOLD -> stringResource(R.string.p6_palette_gold)
    ColorPalette.TEAL -> stringResource(R.string.p6_palette_teal)
    ColorPalette.VIOLET -> stringResource(R.string.p6_palette_violet)
    ColorPalette.CORAL -> stringResource(R.string.p6_palette_coral)
    ColorPalette.BLUE -> stringResource(R.string.p6_palette_blue)
}

@Composable
fun qualityBehaviourLabel(q: QualityBehaviour): String = when (q) {
    QualityBehaviour.AUTO -> stringResource(R.string.p6_quality_auto)
    QualityBehaviour.ASK_EACH_TIME -> stringResource(R.string.p6_quality_ask)
    QualityBehaviour.SAVED_CUSTOM -> stringResource(R.string.p6_quality_saved)
}

@Composable
fun qualityBehaviourSummary(q: QualityBehaviour): String = when (q) {
    QualityBehaviour.AUTO -> stringResource(R.string.p6_quality_auto_summary)
    QualityBehaviour.ASK_EACH_TIME -> stringResource(R.string.p6_quality_ask_summary)
    QualityBehaviour.SAVED_CUSTOM -> stringResource(R.string.p6_quality_saved_summary)
}

@Composable
fun channelLabel(c: YtDlpChannel): String = when (c) {
    YtDlpChannel.STABLE -> stringResource(R.string.settings_general_ytdlp_channel_stable)
    YtDlpChannel.NIGHTLY -> stringResource(R.string.settings_general_ytdlp_channel_nightly)
    YtDlpChannel.MASTER -> stringResource(R.string.p5_general_ytdlp_channel_master)
}

@Composable
fun downloadModeLabel(m: DownloadMode): String = when (m) {
    DownloadMode.AUDIO -> stringResource(R.string.sheet_mode_audio)
    DownloadMode.VIDEO -> stringResource(R.string.sheet_mode_video)
    DownloadMode.COMMAND -> stringResource(R.string.sheet_mode_command)
}

@Composable
fun qualityLabel(q: QualitySelection): String {
    val custom = q as? QualitySelection.Custom
    return when {
        q.isAuto || custom == null -> stringResource(R.string.sheet_quality_auto)
        !custom.formatId.isNullOrBlank() -> stringResource(R.string.p5_quality_custom_format)
        custom.maxHeight != null -> stringResource(R.string.p5_quality_up_to_height, custom.maxHeight)
        custom.audioBitrateKbps != null -> stringResource(R.string.p5_quality_up_to_bitrate, custom.audioBitrateKbps)
        else -> stringResource(R.string.sheet_quality_auto)
    }
}
