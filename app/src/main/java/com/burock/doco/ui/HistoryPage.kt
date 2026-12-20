package com.burock.doco.ui

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.text.format.DateFormat
import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.net.toUri
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.burock.doco.R
import com.burock.doco.engine.Downloads
import com.burock.doco.engine.HistoryEntry
import com.burock.doco.engine.MediaKind
import com.burock.doco.engine.SavedFile
import com.burock.doco.engine.formatSize
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Date

/** Finished downloads. [onDelete] asks what to delete. */
@Composable
fun HistoryPage(layout: Layout, onDelete: (HistoryEntry) -> Unit) {
    val entries by Downloads.history.entries.collectAsState()
    var search by rememberSaveable { mutableStateOf("") }
    var kind by rememberSaveable { mutableStateOf<MediaKind?>(null) }
    val missing = missingFiles(entries.orEmpty())
    val found = remember(entries, search, kind) { entries?.filter { (kind == null || it.has(kind!!)) && it.matches(search) } }
    BoxWithConstraints {
        val columns = if (layout == Layout.MEDIUM && maxWidth >= 480.dp * fontScale()) 2 else 1
        ListFrame(Page.HISTORY, layout) {
            item { HistoryHead(layout, search, { search = it }, kind) { kind = it } }
            if (found != null && found.isEmpty()) item {
                DocoText(stringResource(if (entries!!.isEmpty()) R.string.hist_none else R.string.hist_no_match), color = LocalDocoColors.current.muted)
            }
            items(found.orEmpty().chunked(columns), key = { row -> row.first().id }) { row ->
                Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(24.dp)) {
                    row.forEach { entry ->
                        val gone = entry.files.all { it.uri in missing }
                        Column(Modifier.weight(1f)) {
                            EntryRow(entry, entry.files.filter { it.uri !in missing }, gone) { onDelete(entry) }
                            Rule()
                        }
                    }
                    repeat(columns - row.size) { Box(Modifier.weight(1f)) }
                }
            }
        }
    }
}

/** The files that are no longer where they were saved; looked up again each time the app comes back to the screen. */
@Composable
private fun missingFiles(entries: List<HistoryEntry>): Set<String> {
    var visits by remember { mutableIntStateOf(0) }
    var missing by remember { mutableStateOf(emptySet<String>()) }
    LifecycleResumeEffect(Unit) {
        visits++
        onPauseOrDispose {}
    }
    LaunchedEffect(entries, visits) {
        val there = Downloads.existingFiles()
        missing = entries.flatMap { it.files }.map { it.uri }.filter { it !in there }.toSet()
    }
    return missing
}

@Composable
private fun HistoryHead(layout: Layout, search: String, onSearch: (String) -> Unit, kind: MediaKind?, onKind: (MediaKind?) -> Unit) {
    val title = @Composable { PageTitle(stringResource(R.string.nav_history), layout.pick(22, 20, 30)) }
    val field = @Composable { modifier: Modifier ->
        SearchField(search, stringResource(R.string.hist_search), stringResource(R.string.hist_search_hint), modifier, onSearch)
    }
    val filters = @Composable {
        FlowRow(Modifier.selectableGroup(), Arrangement.spacedBy(8.dp)) {
            listOf(null to R.string.hist_all, MediaKind.VIDEO to R.string.kind_video, MediaKind.AUDIO to R.string.kind_audio, MediaKind.PHOTO to R.string.photo)
                .forEach { (value, name) -> ThemeChip(stringResource(name), kind == value) { onKind(value) } }
        }
    }
    Column(Modifier.fillMaxWidth().padding(bottom = 8.dp), Arrangement.spacedBy(layout.pick(12, 8, 20).dp)) {
        BoxWithConstraints {
            val roomy = layout != Layout.NARROW && maxWidth >= 560.dp * fontScale()
            if (roomy && layout == Layout.MEDIUM) Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
                Box(Modifier.widthIn(max = 120.dp * fontScale())) { title() }
                field(Modifier.weight(1f))
                filters()
            } else Column(verticalArrangement = Arrangement.spacedBy(layout.pick(12, 8, 20).dp)) {
                title()
                if (roomy) Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
                    field(Modifier.weight(1f))
                    filters()
                } else {
                    field(Modifier.fillMaxWidth())
                    filters()
                }
            }
        }
    }
}

@Composable
private fun EntryRow(entry: HistoryEntry, files: List<SavedFile>, gone: Boolean, onDelete: () -> Unit) {
    val c = LocalDocoColors.current
    val context = LocalContext.current
    Column(Modifier.fillMaxWidth().padding(top = 10.dp, bottom = 2.dp), Arrangement.spacedBy(2.dp)) {
        BasicText(
            shortTitle(entry.title), style = docoStyle(if (gone) c.dim else c.text, 13, FontWeight.Bold), maxLines = 1, overflow = TextOverflow.Ellipsis,
        )
        val facts = listOfNotNull(
            entry.platform.displayName, contentOf(entry),
            if (gone) stringResource(R.string.hist_gone) else entry.size.takeIf { it > 0 }?.let { formatSize(context, it.toDouble()) },
            if (gone) null else formatDay(context, entry.time),
        )
        DocoText(facts.joinToString(" · "), color = if (gone) c.danger else c.muted, size = 11, lineHeight = 16.sp)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            if (gone) {
                val added = stringResource(R.string.added) + " " + shortTitle(entry.title)
                LinkText(stringResource(R.string.hist_again), 12) {
                    Downloads.enqueue(entry.request, entry.title, entry.thumbnail)
                    Toast.makeText(context, added, Toast.LENGTH_SHORT).show()
                }
            } else {
                LinkText(stringResource(R.string.hist_open), 12) { openFile(context, files.first()) }
                LinkText(stringResource(R.string.hist_share), 12) { shareFiles(context, files) }
            }
            LinkText(stringResource(if (gone) R.string.hist_forget else R.string.hist_delete), 12, muted = true, onClick = onDelete)
        }
    }
}

/** "1080p", "MP3 · 320", or "5 foto · 2 video" for a post. */
@Composable
private fun contentOf(entry: HistoryEntry): String? {
    if (entry.files.size == 1) return entry.files[0].label
    return entry.files.groupingBy { it.kind }.eachCount().toSortedMap().map { (kind, count) ->
        val text = when (kind!!) {
            MediaKind.VIDEO -> R.plurals.videos
            MediaKind.PHOTO -> R.plurals.photos
            MediaKind.AUDIO -> R.plurals.files
        }
        pluralStringResource(text, count, count)
    }.joinToString(" · ").ifEmpty { null }
}

/** "bugün 14:02", "dün", "18 Ara", "3 Mar 2025" */
fun formatDay(context: Context, time: Long, today: LocalDate = LocalDate.now()): String {
    val locale = context.resources.configuration.locales[0]
    val day = Instant.ofEpochMilli(time).atZone(ZoneId.systemDefault()).toLocalDate()
    return when (day) {
        today -> context.getString(R.string.hist_today, DateFormat.getTimeFormat(context).format(Date(time)))
        today.minusDays(1) -> context.getString(R.string.hist_yesterday)
        else -> day.format(DateTimeFormatter.ofPattern(if (day.year == today.year) "d MMM" else "d MMM yyyy", locale))
    }
}

/** Android's share menu with the files of one download. */
private fun shareFiles(context: Context, files: List<SavedFile>) {
    val uris = files.map { it.uri.toUri() }
    val type = files.map { it.kind }.distinct().singleOrNull()?.let {
        when (it) {
            MediaKind.VIDEO -> "video/*"
            MediaKind.AUDIO -> "audio/*"
            MediaKind.PHOTO -> "image/*"
        }
    } ?: "*/*"
    val intent = if (uris.size == 1) Intent(Intent.ACTION_SEND).putExtra(Intent.EXTRA_STREAM, uris[0])
    else Intent(Intent.ACTION_SEND_MULTIPLE).putParcelableArrayListExtra(Intent.EXTRA_STREAM, ArrayList<Uri>(uris))
    // The clip is what carries the permission to read the files to the app that is chosen.
    intent.setType(type).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION).clipData = ClipData.newUri(context.contentResolver, "", uris[0])
        .apply { uris.drop(1).forEach { addItem(ClipData.Item(it)) } }
    context.startActivity(Intent.createChooser(intent, null))
}

/** "Only the entry" or "entry and file". */
@Composable
fun DeletePanel(entry: HistoryEntry, centered: Boolean, onClose: () -> Unit, onDelete: (withFiles: Boolean) -> Unit) {
    val c = LocalDocoColors.current
    OverlayPanel(
        stringResource(R.string.section, stringResource(R.string.hist_delete_title)), if (centered) Place.CENTER else Place.BOTTOM, onClose,
    ) { _, _ ->
        BasicText(shortTitle(entry.title), style = docoStyle(c.text, 13, FontWeight.Bold, 20.sp), maxLines = 2, overflow = TextOverflow.Ellipsis)
        DocoText(stringResource(R.string.hist_delete_ask), color = c.muted, size = 12)
        DocoButton(stringResource(R.string.hist_only_entry), Modifier.fillMaxWidth()) { onDelete(false) }
        DocoButton(stringResource(R.string.hist_entry_and_file), Modifier.fillMaxWidth(), accent = true) { onDelete(true) }
    }
}
