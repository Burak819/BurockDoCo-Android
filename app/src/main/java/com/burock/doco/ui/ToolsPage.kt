package com.burock.doco.ui

import android.app.Application
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.OpenMultipleDocuments
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.burock.doco.R
import com.burock.doco.engine.ChosenFile
import com.burock.doco.engine.Downloads
import com.burock.doco.engine.Repair
import com.burock.doco.engine.RepairMode
import com.burock.doco.engine.formatSize
import com.burock.doco.engine.repairPlace
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class ToolsModel(app: Application) : AndroidViewModel(app) {
    private val resolver = app.contentResolver
    private val filesState = MutableStateFlow(emptyList<ChosenFile>())
    private val modeState = MutableStateFlow(RepairMode.WHATSAPP)
    private val openEvents = Channel<Unit>(Channel.CONFLATED)
    val files: StateFlow<List<ChosenFile>> = filesState
    val mode: StateFlow<RepairMode> = modeState

    /** Videos were shared to the app: show the tools. */
    val open = openEvents.receiveAsFlow()

    fun choose(mode: RepairMode) {
        modeState.value = mode
    }

    /** From Android's file picker, which lends the files for as long as the app likes: the queue may take a while. */
    fun add(uris: List<Uri>) {
        uris.forEach { runCatching { resolver.takePersistableUriPermission(it, Intent.FLAG_GRANT_READ_URI_PERMISSION) } }
        viewModelScope.launch { filesState.value = (filesState.value + read(uris)).distinctBy { it.uri } }
    }

    /** From another app's share menu: these and no others. */
    fun share(uris: List<Uri>) {
        viewModelScope.launch {
            filesState.value = read(uris)
            openEvents.trySend(Unit)
        }
    }

    fun remove(file: ChosenFile) {
        filesState.value -= file
    }

    fun start() {
        Downloads.repair(filesState.value.map { Repair(it.uri, it.name, modeState.value) })
        filesState.value = emptyList()
    }

    private suspend fun read(uris: List<Uri>) = withContext(Dispatchers.IO) { uris.map { ChosenFile.of(resolver, it) } }
}

@Composable
fun ToolsPage(model: ToolsModel, layout: Layout, onHelp: () -> Unit) = BoxWithConstraints {
    val c = LocalDocoColors.current
    val files by model.files.collectAsState()
    val mode by model.mode.collectAsState()
    val jobs by Downloads.queue.jobs.collectAsState()
    val beside = layout != Layout.NARROW && maxWidth >= 520.dp * fontScale()
    Column(verticalArrangement = Arrangement.spacedBy(layout.pick(14, 10, 16).dp)) {
        PageTitle(stringResource(R.string.tools_title), layout.pick(22, 20, 30))
        DocoText(stringResource(R.string.tools_intro), color = c.muted, size = layout.pick(12, 12, 13), lineHeight = 19.sp)
        Picker(layout, model::add)
        files.forEach { FileRow(it) { model.remove(it) } }
        SectionTitle(stringResource(R.string.tools_what))
        val modes = listOf(
            Triple(RepairMode.WHATSAPP, R.string.tools_whatsapp, R.string.tools_whatsapp_note),
            Triple(RepairMode.REMUX, R.string.tools_remux, R.string.tools_remux_note),
        )
        if (beside) Row(Modifier.height(IntrinsicSize.Min).selectableGroup(), Arrangement.spacedBy(12.dp)) {
            modes.forEach { (value, name, note) ->
                ModeBox(stringResource(name), stringResource(note), mode == value, Modifier.weight(1f).fillMaxHeight()) { model.choose(value) }
            }
        } else Column(Modifier.selectableGroup(), Arrangement.spacedBy(8.dp)) {
            modes.forEach { (value, name, note) ->
                ModeBox(stringResource(name), stringResource(note), mode == value, Modifier.fillMaxWidth()) { model.choose(value) }
            }
        }
        val start = @Composable { modifier: Modifier ->
            DocoButton("[ ${stringResource(R.string.tools_start)} ]", modifier, primary = true, enabled = files.isNotEmpty(), onClick = model::start)
        }
        if (beside) Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
            Box(Modifier.weight(1f)) { PlaceNote(files) }
            start(Modifier.width(layout.pick(220, 220, 240).dp))
        } else {
            PlaceNote(files)
            start(Modifier.fillMaxWidth())
        }
        val repairs = jobs.filter { it.work is Repair }
        if (repairs.isNotEmpty()) {
            SectionTitle(stringResource(R.string.tools_results))
            QueueList(repairs, onHelp)
        }
    }
}

@Composable
private fun Picker(layout: Layout, onChosen: (List<Uri>) -> Unit) {
    val c = LocalDocoColors.current
    val picker = rememberLauncherForActivityResult(OpenMultipleDocuments()) { if (it.isNotEmpty()) onChosen(it) }
    Column(
        Modifier.fillMaxWidth().dashed(c.accentText).clickable(role = Role.Button) { picker.launch(arrayOf("video/*", "audio/*")) }
            .padding(14.dp, layout.pick(26, 18, 48).dp),
        Arrangement.spacedBy(6.dp), Alignment.CenterHorizontally,
    ) {
        DocoText("[ ${stringResource(R.string.tools_choose)} ]", color = c.accentText, size = 14, weight = FontWeight.Bold, align = TextAlign.Center)
        DocoText(stringResource(R.string.tools_types), color = c.dim, size = 11, align = TextAlign.Center, lineHeight = 17.sp)
    }
}

@Composable
private fun FileRow(file: ChosenFile, onRemove: () -> Unit) {
    val c = LocalDocoColors.current
    val context = LocalContext.current
    val remove = stringResource(R.string.tools_remove, file.name)
    Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
        DocoText(">", Modifier.clearAndSetSemantics {}, c.accentText)
        BasicText(file.name, Modifier.weight(1f), docoStyle(c.text, 13), maxLines = 1, overflow = TextOverflow.MiddleEllipsis)
        file.size?.let { DocoText(formatSize(context, it.toDouble()), color = c.muted, size = 11) }
        Box(Modifier.width(TOUCH).heightIn(min = TOUCH).semantics { contentDescription = remove }.clickable(role = Role.Button, onClick = onRemove), Alignment.Center) {
            DocoText("×", Modifier.clearAndSetSemantics {}, c.accentText, 16)
        }
    }
}

@Composable
private fun ModeBox(name: String, note: String, on: Boolean, modifier: Modifier, onSelect: () -> Unit) {
    val c = LocalDocoColors.current
    Column(
        modifier.border(1.dp, if (on) c.accentText else c.border2).selectable(on, role = Role.RadioButton, onClick = onSelect).padding(14.dp, 12.dp),
        Arrangement.spacedBy(4.dp),
    ) {
        DocoText(
            "${if (on) "(•)" else "( )"} $name", Modifier.clearAndSetSemantics { contentDescription = name },
            if (on) c.accentText else c.text, weight = FontWeight.Bold,
        )
        DocoText(note, color = c.muted, size = 11, lineHeight = 17.sp)
    }
}

/** Where the results go. Android does not let apps save beside every file, the gallery's for example. */
@Composable
private fun PlaceNote(files: List<ChosenFile>) = Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
    val texts = files.map { repairPlace(it.uri, it.isAudio) }.distinct()
        .map { (folder, same) -> stringResource(if (same) R.string.tools_place_same else R.string.tools_place_other, folder) }
        .ifEmpty { listOf(stringResource(R.string.tools_place)) }
    texts.forEach { DocoText(it, color = LocalDocoColors.current.dim, size = 11, lineHeight = 17.sp) }
}
