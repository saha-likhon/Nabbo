package com.sahalikhon.yoink.ui.download

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AssistChip
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.sahalikhon.yoink.R
import com.sahalikhon.yoink.data.model.DownloadMode
import com.sahalikhon.yoink.data.model.MediaFormat
import com.sahalikhon.yoink.data.model.QualityPresets
import com.sahalikhon.yoink.data.model.VideoInfo
import com.sahalikhon.yoink.ui.components.ChipChoiceRow
import com.sahalikhon.yoink.ui.components.SectionLabel
import com.sahalikhon.yoink.ui.components.rememberAppLocale
import com.sahalikhon.yoink.util.FormatUtils
import java.util.Locale

private const val INITIAL_FORMAT_ROWS = 6

/** Configure-stage quality preference, shown before any fetching starts. */
@Composable
internal fun ConfigureQualityPreference(state: SheetUiState, vm: DownloadSheetViewModel) {
    SectionLabel(stringResource(R.string.sheet_format_selection))
    when (state.mode) {
        DownloadMode.VIDEO -> {
            AutoCustomToggle(custom = state.videoCustom) { custom ->
                vm.edit { it.copy(videoCustom = custom) }
            }
            SectionLabel(stringResource(R.string.sheet_format_preference))
            val heights = listOf<Int?>(null) + QualityPresets.VIDEO_HEIGHTS.sortedDescending()
            ChipChoiceRow(
                options = heights,
                selected = state.videoMaxHeight,
                optionLabel = { height ->
                    if (height == null) stringResource(R.string.sheet_best_quality)
                    else stringResource(R.string.p5_quality_up_to_height, height)
                },
                onSelected = { height -> vm.selectVideoHeight(height) }
            )
        }
        DownloadMode.AUDIO -> {
            AutoCustomToggle(custom = state.audioCustom) { custom ->
                vm.edit { it.copy(audioCustom = custom) }
            }
            SectionLabel(stringResource(R.string.sheet_format_preference))
            val bitrates = listOf<Int?>(null) + QualityPresets.AUDIO_BITRATES_KBPS.sortedDescending()
            ChipChoiceRow(
                options = bitrates,
                selected = state.audioBitrate,
                optionLabel = { kbps ->
                    if (kbps == null) stringResource(R.string.sheet_best_quality)
                    else stringResource(R.string.p5_quality_up_to_bitrate, kbps)
                },
                onSelected = { kbps -> vm.selectAudioBitrate(kbps) }
            )
        }
        DownloadMode.COMMAND -> Unit
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AutoCustomToggle(custom: Boolean, onChange: (Boolean) -> Unit) {
    val labels = listOf(
        stringResource(R.string.sheet_quality_auto),
        stringResource(R.string.sheet_quality_custom)
    )
    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
        labels.forEachIndexed { index, label ->
            val isCustom = index == 1
            SegmentedButton(
                selected = custom == isCustom,
                onClick = { onChange(isCustom) },
                shape = SegmentedButtonDefaults.itemShape(index, labels.size)
            ) { Text(label) }
        }
    }
}

/**
 * Format-selection stage after fetching. Video mode selects one video stream
 * and one audio stream to merge; audio mode selects one audio stream.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun FormatSelectionBlock(state: SheetUiState, vm: DownloadSheetViewModel, info: VideoInfo) {
    val locale = rememberAppLocale()
    val audioFormats = remember(info) {
        // Original-language track first, so the suggested pick (first row)
        // is never a dub when the original exists.
        info.audioFormats.sortedWith(
            compareByDescending<MediaFormat> { it.originalAudioRank }
                .thenByDescending { it.acodec?.startsWith("mp4a") == true }
                .thenByDescending { it.abrKbps ?: it.tbrKbps ?: 0 }
        )
    }
    val videoOnlyFormats = remember(info) {
        info.videoFormats.filter { it.isVideoOnly }
            .sortedWith(compareByDescending<MediaFormat> { it.height ?: 0 }.thenByDescending { it.tbrKbps ?: 0 })
    }
    val combinedFormats = remember(info) {
        info.videoFormats.filter { it.hasAudio }
            .sortedWith(compareByDescending<MediaFormat> { it.height ?: 0 }.thenByDescending { it.tbrKbps ?: 0 })
    }
    val suggestedVideo = remember(info, state.videoMaxHeight) {
        (videoOnlyFormats + combinedFormats)
            .filter { state.videoMaxHeight == null || (it.height ?: 0) <= state.videoMaxHeight }
            .sortedWith(compareByDescending<MediaFormat> { it.height ?: 0 }.thenByDescending { it.tbrKbps ?: 0 })
            .firstOrNull()
    }
    val suggestedAudio = remember(info, state.audioBitrate) {
        audioFormats
            .filter { state.audioBitrate == null || (it.abrKbps ?: it.tbrKbps ?: 0) <= state.audioBitrate }
            .firstOrNull() ?: audioFormats.firstOrNull()
    }

    val subtitleLanguages = (info.subtitleLanguages + info.autoCaptionLanguages).distinct()
    if (subtitleLanguages.isNotEmpty()) {
        SectionLabel(stringResource(R.string.sheet_subtitle_languages_available))
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            subtitleLanguages.take(24).forEach { language ->
                AssistChip(
                    onClick = {
                        vm.edit {
                            it.copy(downloadSubtitles = true, subtitleLanguages = language)
                        }
                    },
                    label = { Text(language) },
                    modifier = Modifier.heightIn(min = 48.dp)
                )
            }
        }
    }

    if (state.mode == DownloadMode.VIDEO && suggestedVideo != null) {
        SectionLabel(stringResource(R.string.sheet_suggested))
        val mergedAudio = if (suggestedVideo.isVideoOnly) suggestedAudio else null
        val selected = state.videoFormatId == suggestedVideo.formatId &&
            (mergedAudio == null || state.audioFormatId == mergedAudio.formatId)
        FormatCard(
            title = buildString {
                append(suggestedVideo.formatId)
                append(" · ")
                append(FormatUtils.formatResolution(suggestedVideo.width, suggestedVideo.height, suggestedVideo.fps))
                if (mergedAudio != null) append(" + ").append(mergedAudio.formatId)
            },
            detail = mergedDetail(suggestedVideo, mergedAudio, locale),
            selected = selected,
            highlighted = true,
            onClick = { vm.selectSuggested(suggestedVideo.formatId, mergedAudio?.formatId) }
        )
        if (mergedAudio != null) {
            Text(
                stringResource(R.string.sheet_merge_note),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 6.dp)
            )
        }
    } else if (state.mode == DownloadMode.AUDIO && suggestedAudio != null) {
        SectionLabel(stringResource(R.string.sheet_suggested))
        FormatCard(
            title = "${suggestedAudio.formatId} · ${suggestedAudio.qualityLabel}",
            detail = formatDetail(suggestedAudio, locale),
            selected = state.audioFormatId == suggestedAudio.formatId,
            highlighted = true,
            onClick = { vm.selectAudioFormat(suggestedAudio.formatId) }
        )
    }

    if (audioFormats.isNotEmpty()) {
        SectionLabel(stringResource(R.string.sheet_audio_formats))
        ExpandableFormatList(
            formats = audioFormats,
            selectedId = state.audioFormatId,
            locale = locale,
            onSelect = { format -> vm.selectAudioFormat(format.formatId) }
        )
    }

    if (state.mode == DownloadMode.VIDEO && videoOnlyFormats.isNotEmpty()) {
        SectionLabel(stringResource(R.string.sheet_video_no_audio))
        ExpandableFormatList(
            formats = videoOnlyFormats,
            selectedId = state.videoFormatId,
            locale = locale,
            onSelect = { format ->
                vm.selectVideoFormat(format.formatId)
                if (state.audioFormatId == null && suggestedAudio != null) {
                    vm.selectAudioFormat(suggestedAudio.formatId)
                }
            }
        )
    }

    if (state.mode == DownloadMode.VIDEO && combinedFormats.isNotEmpty()) {
        SectionLabel(stringResource(R.string.sheet_video_with_audio))
        ExpandableFormatList(
            formats = combinedFormats,
            selectedId = state.videoFormatId,
            locale = locale,
            onSelect = { format -> vm.selectVideoFormat(format.formatId) }
        )
    }

    if (info.formats.isEmpty() && !info.isPlaylist) {
        Spacer(Modifier.height(12.dp))
        Text(
            stringResource(R.string.sheet_format_none),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun ExpandableFormatList(
    formats: List<MediaFormat>,
    selectedId: String?,
    locale: Locale,
    onSelect: (MediaFormat) -> Unit
) {
    var expanded by remember(formats) { mutableStateOf(false) }
    val visible = if (expanded) formats else formats.take(INITIAL_FORMAT_ROWS)
    Column(Modifier.fillMaxWidth()) {
        visible.forEach { format ->
            FormatCard(
                title = "${format.formatId} · ${formatTitle(format)}",
                detail = formatDetail(format, locale),
                selected = format.formatId == selectedId,
                highlighted = false,
                onClick = { onSelect(format) }
            )
            Spacer(Modifier.height(8.dp))
        }
        if (formats.size > INITIAL_FORMAT_ROWS) {
            TextButton(onClick = { expanded = !expanded }, modifier = Modifier.heightIn(min = 48.dp)) {
                Text(
                    if (expanded) stringResource(R.string.sheet_show_fewer_formats)
                    else stringResource(R.string.sheet_show_all_formats, formats.size)
                )
            }
        }
    }
}

@Composable
private fun FormatCard(
    title: String,
    detail: String,
    selected: Boolean,
    highlighted: Boolean,
    onClick: () -> Unit
) {
    val colors = MaterialTheme.colorScheme
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = when {
            selected -> colors.secondaryContainer
            highlighted -> colors.primaryContainer.copy(alpha = 0.55f)
            else -> colors.surface
        },
        border = BorderStroke(
            width = if (selected) 2.dp else 1.dp,
            color = if (selected) colors.primary else colors.outlineVariant
        ),
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 64.dp)
            .clickable(role = Role.RadioButton, onClick = onClick)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)
        ) {
            Column(Modifier.weight(1f)) {
                Text(
                    title,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = if (highlighted) FontWeight.SemiBold else FontWeight.Normal,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(3.dp))
                Text(
                    detail,
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Spacer(Modifier.width(8.dp))
            RadioButton(selected = selected, onClick = null)
        }
    }
}

private fun formatTitle(format: MediaFormat): String = when {
    format.hasVideo -> FormatUtils.formatResolution(format.width, format.height, format.fps)
    format.hasAudio -> format.qualityLabel
    else -> format.qualityLabel
}

private fun mergedDetail(video: MediaFormat, audio: MediaFormat?, locale: Locale): String {
    val size = listOfNotNull(video.sizeBytes, audio?.sizeBytes).takeIf { it.isNotEmpty() }?.sum()
    val bitrate = listOfNotNull(video.tbrKbps, audio?.tbrKbps ?: audio?.abrKbps)
        .takeIf { it.isNotEmpty() }?.sum()
    return listOfNotNull(
        size?.let { FormatUtils.formatBytes(it, locale) },
        bitrate?.let { formatBitrate(it, locale) },
        containerAndCodecs(video, audio)
    ).joinToString(" · ")
}

private fun formatDetail(format: MediaFormat, locale: Locale): String = listOfNotNull(
    format.sizeBytes?.let { FormatUtils.formatBytes(it, locale) },
    (format.tbrKbps ?: format.abrKbps ?: format.vbrKbps)?.let { formatBitrate(it, locale) },
    containerAndCodecs(format, null),
    format.language?.takeIf { it.isNotBlank() },
    format.formatNote?.takeIf { it.isNotBlank() }
).joinToString(" · ")

private fun containerAndCodecs(video: MediaFormat, audio: MediaFormat?): String? {
    val codecs = listOfNotNull(
        video.vcodec?.substringBefore('.'),
        (audio?.acodec ?: video.acodec)?.substringBefore('.')
    ).distinct().joinToString(" + ")
    return listOfNotNull(
        video.ext?.uppercase(),
        codecs.ifEmpty { null }?.let { "($it)" }
    ).joinToString(" ").ifEmpty { null }
}

private fun formatBitrate(kbps: Int, locale: Locale): String =
    if (kbps >= 1000) String.format(locale, "%.2f Mbps", kbps / 1000.0)
    else String.format(locale, "%d kbps", kbps)
