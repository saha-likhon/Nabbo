package com.sahalikhon.yoink.ui.download

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.sahalikhon.yoink.R
import com.sahalikhon.yoink.data.model.VideoInfo
import com.sahalikhon.yoink.ui.components.rememberAppLocale
import com.sahalikhon.yoink.util.FormatUtils

private const val MAX_ENTRY_ROWS = 100
private const val MAX_RANGE = 10_000

/** Items spec ("1-3,7") -> set of 1-based indices. Tokens that do not parse are ignored. */
internal fun parseItemSpec(spec: String): Set<Int> {
    val out = LinkedHashSet<Int>()
    for (token in spec.split(',')) {
        val t = token.trim()
        if (t.isEmpty()) continue
        val parts = t.split('-').map { it.trim() }
        val a = parts.getOrNull(0)?.toIntOrNull() ?: continue
        val b = if (parts.size == 2) parts[1].toIntOrNull() ?: continue else a
        if (a < 1 || b < a || b - a > MAX_RANGE) continue
        for (i in a..b) out.add(i)
    }
    return out
}

/** Set of indices -> compact spec such as "1-3,7". */
internal fun formatItemSpec(items: Set<Int>): String {
    val sorted = items.sorted()
    if (sorted.isEmpty()) return ""
    val sb = StringBuilder()
    var start = sorted.first()
    var prev = start
    fun flush() {
        if (sb.isNotEmpty()) sb.append(',')
        if (start == prev) sb.append(start) else sb.append(start).append('-').append(prev)
    }
    for (i in sorted.drop(1)) {
        if (i == prev + 1) {
            prev = i
        } else {
            flush()
            start = i
            prev = i
        }
    }
    flush()
    return sb.toString()
}

/** Items field for `playlistItems` plus an optional checkbox list built from `info.entries`. */
@Composable
internal fun PlaylistPicker(
    info: VideoInfo,
    items: String,
    itemsError: Boolean,
    onItemsChange: (String) -> Unit
) {
    var showEntries by remember { mutableStateOf(false) }
    val locale = rememberAppLocale()
    OutlinedTextField(
        value = items,
        onValueChange = onItemsChange,
        label = { Text(stringResource(R.string.p4_sheet_playlist_items_label)) },
        placeholder = { Text(stringResource(R.string.p4_sheet_playlist_items_hint)) },
        isError = itemsError,
        supportingText = if (itemsError) {
            { Text(stringResource(R.string.p4_sheet_playlist_items_invalid)) }
        } else null,
        singleLine = true,
        modifier = Modifier.fillMaxWidth()
    )
    if (info.entries.isEmpty()) return

    TextButton(onClick = { showEntries = !showEntries }, modifier = Modifier.heightIn(min = 48.dp)) {
        Text(stringResource(R.string.sheet_option_playlist_select))
    }
    if (!showEntries) return

    val all = info.entries.map { it.index }
    val selected = if (items.isBlank()) all.toSet() else parseItemSpec(items)
    // One tap back to "everything" (empty spec = all items).
    if (items.isNotBlank()) {
        TextButton(onClick = { onItemsChange("") }, modifier = Modifier.heightIn(min = 48.dp)) {
            Text(stringResource(R.string.nabbo_playlist_select_all))
        }
    }
    Column(Modifier.fillMaxWidth()) {
        info.entries.take(MAX_ENTRY_ROWS).forEach { entry ->
            val checked = entry.index in selected
            Row(
                Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .clickable(role = Role.Checkbox) {
                        val next = if (checked) selected - entry.index else selected + entry.index
                        // Keep at least one item; all items selected is written as an empty spec (= everything).
                        if (next.isNotEmpty()) {
                            onItemsChange(if (next.containsAll(all)) "" else formatItemSpec(next))
                        }
                    },
                verticalAlignment = Alignment.CenterVertically
            ) {
                Checkbox(checked = checked, onCheckedChange = null)
                Spacer(Modifier.width(8.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        text = "${entry.index}. ${entry.title ?: entry.id ?: entry.url.orEmpty()}",
                        style = MaterialTheme.typography.bodyMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    entry.durationSeconds?.let {
                        Text(
                            FormatUtils.formatDuration(it, locale),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
        if (info.entries.size > MAX_ENTRY_ROWS) {
            Text(
                stringResource(R.string.p4_sheet_playlist_more, MAX_ENTRY_ROWS),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(vertical = 4.dp)
            )
        }
    }
}
