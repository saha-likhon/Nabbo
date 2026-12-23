package com.sahalikhon.yoink.ui.settings

import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.stringResource
import com.sahalikhon.yoink.R
import com.sahalikhon.yoink.data.model.AppSettings
import com.sahalikhon.yoink.data.model.AudioFormat
import com.sahalikhon.yoink.data.model.DownloadMode
import com.sahalikhon.yoink.data.model.QualityPresets
import com.sahalikhon.yoink.data.model.QualityBehaviour
import com.sahalikhon.yoink.data.model.QualitySelection
import com.sahalikhon.yoink.data.model.VideoContainer
import com.sahalikhon.yoink.ui.settings.components.FieldError
import com.sahalikhon.yoink.ui.settings.components.SettingsChoiceDialog
import com.sahalikhon.yoink.ui.settings.components.SettingsClickItem
import com.sahalikhon.yoink.ui.settings.components.SettingsPage
import com.sahalikhon.yoink.ui.settings.components.SettingsResetItem
import com.sahalikhon.yoink.ui.settings.components.SettingsNote
import com.sahalikhon.yoink.ui.settings.components.SettingsSectionHeader
import com.sahalikhon.yoink.ui.settings.components.SettingsSwitchItem
import com.sahalikhon.yoink.ui.settings.components.SettingsTextDialog
import com.sahalikhon.yoink.ui.settings.components.audioFormatLabel
import com.sahalikhon.yoink.ui.settings.components.downloadModeLabel
import com.sahalikhon.yoink.ui.settings.components.qualityBehaviourLabel
import com.sahalikhon.yoink.ui.settings.components.qualityBehaviourSummary
import com.sahalikhon.yoink.ui.settings.components.qualityLabel
import com.sahalikhon.yoink.ui.settings.components.videoContainerLabel

private enum class FormatDialog { MODE, AUDIO_FORMAT, AUDIO_QUALITY, VIDEO_CONTAINER, VIDEO_QUALITY, SUBTITLE_LANGS, SORTING, CLIP_START, CLIP_END, QUALITY_BEHAVIOUR }

private val CLIP_TIME = Regex("""^(\d+:)?[0-5]?\d:[0-5]\d$""")

/** "01:30" / "00:01:30" -> seconds, or null when not a clip time. */
private fun clipSeconds(text: String): Long? {
    val t = text.trim()
    if (!CLIP_TIME.matches(t)) return null
    return t.split(':').fold(0L) { acc, part -> acc * 60L + (part.toLongOrNull() ?: return null) }
}

@Composable
fun FormatSettingsScreen(
    settings: AppSettings,
    viewModel: SettingsViewModel,
    onBack: () -> Unit
) {
    val f = settings.format
    var dialog by rememberSaveable { mutableStateOf<FormatDialog?>(null) }
    val close = { dialog = null }

    SettingsPage(title = stringResource(R.string.settings_section_format), onBack = onBack) {
        SettingsClickItem(
            title = stringResource(R.string.p5_format_default_type),
            summary = downloadModeLabel(f.defaultMode),
            onClick = { dialog = FormatDialog.MODE }
        )

        SettingsSwitchItem(
            title = stringResource(R.string.p6_format_save_audio_title),
            summary = if (f.defaultMode == DownloadMode.COMMAND) {
                stringResource(R.string.fixb_save_audio_command_note)
            } else {
                stringResource(R.string.p6_format_save_audio_summary)
            },
            checked = f.defaultMode == DownloadMode.AUDIO,
            enabled = f.defaultMode != DownloadMode.COMMAND,
            onCheckedChange = { on ->
                viewModel.updateFormat {
                    // Only AUDIO<->VIDEO here; a COMMAND default is never
                    // destroyed by this switch (it is disabled then).
                    it.copy(
                        defaultMode = when {
                            on -> DownloadMode.AUDIO
                            it.defaultMode == DownloadMode.AUDIO -> DownloadMode.VIDEO
                            else -> it.defaultMode
                        }
                    )
                }
            }
        )
        SettingsClickItem(
            title = stringResource(R.string.p6_quality_behaviour_title),
            summary = qualityBehaviourLabel(settings.interfaceSettings.defaultQualityBehaviour) +
                " — " + qualityBehaviourSummary(settings.interfaceSettings.defaultQualityBehaviour),
            onClick = { dialog = FormatDialog.QUALITY_BEHAVIOUR }
        )

        SettingsSectionHeader(stringResource(R.string.p5_format_section_video))
        SettingsClickItem(
            title = stringResource(R.string.settings_format_video_container),
            summary = if (f.remuxMkv) {
                stringResource(R.string.fixb_mkv_overrides_container)
            } else {
                videoContainerLabel(f.videoContainer)
            },
            enabled = !f.remuxMkv,
            onClick = { dialog = FormatDialog.VIDEO_CONTAINER }
        )
        SettingsClickItem(
            title = stringResource(R.string.settings_format_video_resolution),
            summary = if (f.videoQuality.isAuto) stringResource(R.string.settings_format_video_resolution_best)
            else qualityLabel(f.videoQuality),
            onClick = { dialog = FormatDialog.VIDEO_QUALITY }
        )

        SettingsSwitchItem(
            title = stringResource(R.string.p6_format_remux_mkv_title),
            summary = stringResource(R.string.p6_format_remux_mkv_summary),
            checked = f.remuxMkv,
            onCheckedChange = { on -> viewModel.updateFormat { it.copy(remuxMkv = on) } }
        )
        SettingsSwitchItem(
            title = stringResource(R.string.p6_format_merge_audio_title),
            summary = stringResource(R.string.p6_format_merge_audio_summary),
            checked = f.mergeMultipleAudio,
            onCheckedChange = { on -> viewModel.updateFormat { it.copy(mergeMultipleAudio = on) } }
        )

        SettingsSectionHeader(stringResource(R.string.p5_format_section_audio))
        SettingsClickItem(
            title = stringResource(R.string.settings_format_audio_format),
            summary = if (f.convertToMp3) {
                stringResource(R.string.fixb_mp3_overrides_format)
            } else {
                audioFormatLabel(f.audioFormat)
            },
            enabled = !f.convertToMp3,
            onClick = { dialog = FormatDialog.AUDIO_FORMAT }
        )
        SettingsClickItem(
            title = stringResource(R.string.settings_format_audio_bitrate),
            summary = qualityLabel(f.audioQuality),
            onClick = { dialog = FormatDialog.AUDIO_QUALITY }
        )

        SettingsSwitchItem(
            title = stringResource(R.string.p6_format_convert_mp3_title),
            summary = stringResource(R.string.p6_format_convert_mp3_summary),
            checked = f.convertToMp3,
            onCheckedChange = { on -> viewModel.updateFormat { it.copy(convertToMp3 = on) } }
        )

        SettingsSectionHeader(stringResource(R.string.p5_format_section_playlist))
        SettingsSwitchItem(
            title = stringResource(R.string.settings_format_playlist_default),
            checked = f.downloadPlaylist,
            onCheckedChange = { on -> viewModel.updateFormat { it.copy(downloadPlaylist = on) } }
        )

        SettingsSectionHeader(stringResource(R.string.settings_format_subtitles))
        SettingsSwitchItem(
            title = stringResource(R.string.sheet_option_subtitles),
            checked = f.downloadSubtitles,
            onCheckedChange = { on ->
                viewModel.updateFormat { it.copy(downloadSubtitles = on, embedSubtitles = it.embedSubtitles && on) }
            }
        )
        SettingsClickItem(
            title = stringResource(R.string.settings_format_subtitle_languages),
            summary = f.subtitleLanguages,
            enabled = f.downloadSubtitles,
            onClick = { dialog = FormatDialog.SUBTITLE_LANGS }
        )
        SettingsSwitchItem(
            title = stringResource(R.string.settings_format_subtitle_embed),
            checked = f.embedSubtitles,
            enabled = f.downloadSubtitles,
            onCheckedChange = { on -> viewModel.updateFormat { it.copy(embedSubtitles = on) } }
        )

        SettingsSectionHeader(stringResource(R.string.settings_format_thumbnails))
        SettingsSwitchItem(
            title = stringResource(R.string.settings_format_thumbnail_embed),
            checked = f.embedThumbnail,
            onCheckedChange = { on ->
                viewModel.updateFormat {
                    it.copy(embedThumbnail = on, cropArtwork = it.cropArtwork && on)
                }
            }
        )
        SettingsSwitchItem(
            title = stringResource(R.string.p6_format_crop_artwork_title),
            summary = if (f.embedThumbnail) {
                stringResource(R.string.p6_format_crop_artwork_summary)
            } else {
                stringResource(R.string.fixb_crop_needs_embed)
            },
            checked = f.cropArtwork && f.embedThumbnail,
            enabled = f.embedThumbnail,
            onCheckedChange = { on -> viewModel.updateFormat { it.copy(cropArtwork = on) } }
        )
        SettingsSwitchItem(
            title = stringResource(R.string.settings_format_thumbnail_save),
            checked = f.writeThumbnail,
            onCheckedChange = { on -> viewModel.updateFormat { it.copy(writeThumbnail = on) } }
        )
        SettingsSwitchItem(
            title = stringResource(R.string.settings_format_metadata_embed),
            checked = f.embedMetadata,
            onCheckedChange = { on -> viewModel.updateFormat { it.copy(embedMetadata = on) } }
        )

        SettingsSectionHeader(stringResource(R.string.p6_format_sorting_title))
        SettingsClickItem(
            title = stringResource(R.string.p6_format_sorting_title),
            summary = f.formatSorting.ifBlank { stringResource(R.string.p6_format_sorting_summary_none) },
            onClick = { dialog = FormatDialog.SORTING }
        )
        SettingsSectionHeader(stringResource(R.string.p6_format_clip_title))
        SettingsClickItem(
            title = stringResource(R.string.p6_format_clip_start),
            summary = f.clipStart.ifBlank { stringResource(R.string.p6_format_clip_not_set) },
            onClick = { dialog = FormatDialog.CLIP_START }
        )
        SettingsClickItem(
            title = stringResource(R.string.p6_format_clip_end),
            summary = f.clipEnd.ifBlank { stringResource(R.string.p6_format_clip_not_set) },
            onClick = { dialog = FormatDialog.CLIP_END }
        )
        val clipStartSec = clipSeconds(f.clipStart)
        val clipEndSec = clipSeconds(f.clipEnd)
        when {
            (f.clipStart.isBlank()) != (f.clipEnd.isBlank()) ->
                SettingsNote(stringResource(R.string.fixb_clip_one_only))
            clipStartSec != null && clipEndSec != null && clipEndSec <= clipStartSec ->
                SettingsNote(stringResource(R.string.fixb_clip_range_error))
        }

        SettingsResetItem(onReset = { viewModel.resetSection(SettingsSection.FORMAT) })
    }

    when (dialog) {
        FormatDialog.MODE -> SettingsChoiceDialog(
            title = stringResource(R.string.p5_format_default_type),
            // All modes, so opening this dialog can never destroy a
            // COMMAND default chosen on the Interface page.
            options = DownloadMode.values().toList(),
            selected = f.defaultMode,
            label = { downloadModeLabel(it) },
            onSelect = { m -> viewModel.updateFormat { it.copy(defaultMode = m) } },
            onDismiss = close
        )
        FormatDialog.VIDEO_CONTAINER -> SettingsChoiceDialog(
            title = stringResource(R.string.settings_format_video_container),
            options = VideoContainer.values().toList(),
            selected = f.videoContainer,
            label = { videoContainerLabel(it) },
            onSelect = { c -> viewModel.updateFormat { it.copy(videoContainer = c) } },
            onDismiss = close
        )
        FormatDialog.VIDEO_QUALITY -> SettingsChoiceDialog(
            title = stringResource(R.string.settings_format_video_resolution),
            options = listOf<QualitySelection>(QualitySelection.Auto) +
                QualityPresets.VIDEO_HEIGHTS.filter { it <= 2160 }.map { QualitySelection.custom(maxHeight = it) },
            selected = if (f.videoQuality.isAuto) QualitySelection.Auto else f.videoQuality,
            label = { q ->
                if (q.isAuto) stringResource(R.string.settings_format_video_resolution_best) else qualityLabel(q)
            },
            onSelect = { q -> viewModel.updateFormat { it.copy(videoQuality = q) } },
            onDismiss = close
        )
        FormatDialog.AUDIO_FORMAT -> SettingsChoiceDialog(
            title = stringResource(R.string.settings_format_audio_format),
            options = AudioFormat.values().toList(),
            selected = f.audioFormat,
            label = { audioFormatLabel(it) },
            onSelect = { a -> viewModel.updateFormat { it.copy(audioFormat = a) } },
            onDismiss = close
        )
        FormatDialog.AUDIO_QUALITY -> SettingsChoiceDialog(
            title = stringResource(R.string.settings_format_audio_bitrate),
            options = listOf<QualitySelection>(QualitySelection.Auto) +
                QualityPresets.AUDIO_BITRATES_KBPS.map { QualitySelection.custom(audioBitrateKbps = it) },
            selected = if (f.audioQuality.isAuto) QualitySelection.Auto else f.audioQuality,
            label = { q -> qualityLabel(q) },
            onSelect = { q -> viewModel.updateFormat { it.copy(audioQuality = q) } },
            onDismiss = close
        )
        FormatDialog.SUBTITLE_LANGS -> SettingsTextDialog(
            title = stringResource(R.string.settings_format_subtitle_languages),
            initial = f.subtitleLanguages,
            hint = stringResource(R.string.p5_subtitle_languages_hint),
            validate = { text ->
                if (text.split(',').none { it.trim().isNotEmpty() }) FieldError(R.string.p5_subtitle_languages_error) else null
            },
            onConfirm = { text ->
                val cleaned = text.split(',').map { it.trim() }.filter { it.isNotEmpty() }.joinToString(",")
                viewModel.updateFormat { it.copy(subtitleLanguages = cleaned) }
            },
            onDismiss = close
        )
        FormatDialog.QUALITY_BEHAVIOUR -> SettingsChoiceDialog(
            title = stringResource(R.string.p6_quality_behaviour_title),
            options = QualityBehaviour.values().toList(),
            selected = settings.interfaceSettings.defaultQualityBehaviour,
            label = { qualityBehaviourLabel(it) },
            onSelect = { q -> viewModel.updateInterface { it.copy(defaultQualityBehaviour = q) } },
            onDismiss = close
        )
        FormatDialog.SORTING -> SettingsTextDialog(
            title = stringResource(R.string.p6_format_sorting_title),
            initial = f.formatSorting,
            hint = stringResource(R.string.p6_format_sorting_hint),
            validate = { text ->
                val t = text.trim()
                if (t.isNotEmpty() && !Regex("^[A-Za-z0-9:,+\\-_]+$").matches(t)) {
                    FieldError(R.string.p6_format_sorting_error)
                } else null
            },
            onConfirm = { text -> viewModel.updateFormat { it.copy(formatSorting = text.trim()) } },
            onDismiss = close
        )
        FormatDialog.CLIP_START -> SettingsTextDialog(
            title = stringResource(R.string.p6_format_clip_start),
            initial = f.clipStart,
            hint = stringResource(R.string.p6_format_clip_hint),
            validate = { text ->
                val t = text.trim()
                val start = clipSeconds(t)
                val end = clipSeconds(f.clipEnd)
                when {
                    t.isNotEmpty() && !CLIP_TIME.matches(t) ->
                        FieldError(R.string.p6_format_clip_error)
                    start != null && end != null && end <= start ->
                        FieldError(R.string.fixb_clip_range_error)
                    else -> null
                }
            },
            onConfirm = { text -> viewModel.updateFormat { it.copy(clipStart = text.trim()) } },
            onDismiss = close
        )
        FormatDialog.CLIP_END -> SettingsTextDialog(
            title = stringResource(R.string.p6_format_clip_end),
            initial = f.clipEnd,
            hint = stringResource(R.string.p6_format_clip_hint),
            validate = { text ->
                val t = text.trim()
                val end = clipSeconds(t)
                val start = clipSeconds(f.clipStart)
                when {
                    t.isNotEmpty() && !CLIP_TIME.matches(t) ->
                        FieldError(R.string.p6_format_clip_error)
                    start != null && end != null && end <= start ->
                        FieldError(R.string.fixb_clip_range_error)
                    else -> null
                }
            },
            onConfirm = { text -> viewModel.updateFormat { it.copy(clipEnd = text.trim()) } },
            onDismiss = close
        )
        null -> Unit
    }
}
