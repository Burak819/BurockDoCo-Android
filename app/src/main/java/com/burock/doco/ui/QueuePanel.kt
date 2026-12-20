package com.burock.doco.ui

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.net.toUri
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.burock.doco.R
import com.burock.doco.engine.AppLog
import com.burock.doco.engine.DownloadJob
import com.burock.doco.engine.Downloads
import com.burock.doco.engine.ErrorCode
import com.burock.doco.engine.Interruption
import com.burock.doco.engine.JobState
import com.burock.doco.engine.Platform
import com.burock.doco.engine.PowerSettings
import com.burock.doco.engine.Repair
import com.burock.doco.engine.RepairMode
import com.burock.doco.engine.Request
import com.burock.doco.engine.SavedFile
import com.burock.doco.engine.formatLeft
import com.burock.doco.engine.formatPercent
import com.burock.doco.engine.formatSpeed
import com.burock.doco.engine.label
import kotlinx.coroutines.delay

// ------------------------------------------------------------------ what the queue says

/** Running ones on top, then waiting, then those the user has to decide about, then finished ones, newest first. */
fun queueOrder(jobs: List<DownloadJob>): List<DownloadJob> {
    val (done, open) = jobs.partition { it.state == JobState.DONE }
    return open.sortedBy { if (it.state.isRunning) 0 else if (it.state.isOpen) 1 else 2 } + done.sortedByDescending { it.finishedAt }
}

/** Whether the strip has anything to say: open downloads, or ones that finished since the queue was last on screen. */
fun hasNews(jobs: List<DownloadJob>, seenAt: Long) = jobs.any { it.state != JobState.DONE || it.finishedAt > seenAt }

/** "YouTube · video · 1080p", "YouTube · MP3 320", "onarım · WhatsApp" */
private fun describe(context: Context, job: DownloadJob) = when (val work = job.work) {
    is Request -> listOfNotNull(
        work.platform.displayName, context.getString(R.string.kind_video).takeIf { !work.audio && work.quality > 0 }, qualityLabel(context, work),
    )
    is Repair -> listOf(
        context.getString(R.string.repair_label),
        context.getString(if (work.mode == RepairMode.WHATSAPP) R.string.repair_whatsapp else R.string.repair_remux),
    )
}.joinToString(" · ")

/** [cells] blocks, filled up to [percent]. */
fun bar(percent: Double, cells: Int): String {
    val full = (percent / 100 * cells).toInt().coerceIn(0, cells)
    return "█".repeat(full) + "░".repeat(cells - full)
}

/** A turning sign in front of work whose length is unknown. */
@Composable
fun spinner(): String {
    var step by remember { mutableIntStateOf(0) }
    if (animationsEnabled()) LaunchedEffect(Unit) {
        while (true) {
            delay(100)
            step = (step + 1) % 10
        }
    }
    return "⠋⠙⠹⠸⠼⠴⠦⠧⠇⠏"[step].toString()
}

// ------------------------------------------------------------------ strip above the tabs

@Composable
fun QueueStrip(jobs: List<DownloadJob>, seenAt: Long, modifier: Modifier = Modifier, onOpen: () -> Unit) {
    val c = LocalDocoColors.current
    val context = LocalContext.current
    val open = jobs.filter { it.state.isOpen }
    val stuck = jobs.filter { it.state.isStopped || it.state == JobState.FAILED }
    val job = open.find { it.percent != null && it.state.isRunning } ?: open.firstOrNull() ?: stuck.firstOrNull()
    val percent = job?.percent?.takeIf { job.state.isRunning }
    val left = if (job == null) {
        val (repairs, downloads) = jobs.filter { it.finishedAt > seenAt }.partition { it.work is Repair }
        val files = downloads.sumOf { it.files.size }
        "✓ " + if (files > 0) pluralStringResource(R.plurals.files_downloaded, files, files)
        else pluralStringResource(R.plurals.files_repaired, repairs.size, repairs.size)
    } else {
        val count = if (open.isEmpty()) stuck.size else open.size
        val what = job.request?.let { listOfNotNull(it.platform.displayName, qualityLabel(context, it)).joinToString(" ") }
            ?: stringResource(R.string.repair_label)
        (if (open.isEmpty()) "‖ " else "↓ ") + pluralStringResource(R.plurals.jobs, count, count) + " · " + what
    }
    val right = when {
        job == null -> stringResource(R.string.queue_open)
        percent != null -> bar(percent, if (fontScale() > 1.3f) 5 else 10) + " " + formatPercent(context, percent)
        else -> stringResource(job.state.label)
    }
    Column(
        modifier.fillMaxWidth().background(c.panel)
            .clickable(onClickLabel = stringResource(R.string.queue), role = Role.Button, onClick = onOpen),
    ) {
        Box(Modifier.fillMaxWidth().height(1.dp).background(c.accentText))
        val status = @Composable {
            DocoText(
                right, if (percent == null) Modifier else Modifier.clearAndSetSemantics { contentDescription = formatPercent(context, percent) },
                if (job != null && open.isEmpty()) c.danger else c.accentText, 12,
            )
        }
        // With very large text both halves do not fit on one line.
        if (fontScale() > 1.3f) Column(Modifier.fillMaxWidth().heightIn(min = TOUCH).padding(16.dp, 4.dp), Arrangement.Center) {
            BasicText(left, Modifier.fillMaxWidth(), docoStyle(c.text, 12), maxLines = 1, overflow = TextOverflow.Ellipsis)
            status()
        } else Row(
            Modifier.fillMaxWidth().heightIn(min = TOUCH).padding(16.dp, 4.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically,
        ) {
            BasicText(left, Modifier.weight(1f), docoStyle(c.text, 12), maxLines = 1, overflow = TextOverflow.Ellipsis)
            status()
        }
    }
}

// ------------------------------------------------------------------ the list

@Composable
fun queueTitle(jobs: List<DownloadJob>) =
    stringResource(R.string.section, stringResource(R.string.queue) + if (jobs.isEmpty()) "" else " (${jobs.size})")

/** Rows of the queue; [onHelp] explains how to keep the phone from stopping downloads. */
@Composable
fun QueueList(jobs: List<DownloadJob>, onHelp: () -> Unit) {
    Column(Modifier.fillMaxWidth()) {
        queueOrder(jobs).forEach { job ->
            key(job.id) {
                if (job.state == JobState.DONE) DoneRow(job) else JobRow(job, onHelp)
                Rule()
            }
        }
        if (jobs.any { it.state == JobState.DONE }) LinkText(stringResource(R.string.queue_clear), 12) {
            jobs.filter { it.state == JobState.DONE }.forEach { Downloads.remove(it.id) }
        }
    }
}

@Composable
private fun JobRow(job: DownloadJob, onHelp: () -> Unit) {
    val c = LocalDocoColors.current
    val context = LocalContext.current
    Column(Modifier.fillMaxWidth().padding(vertical = 10.dp), Arrangement.spacedBy(4.dp)) {
        DocoText(describe(context, job), weight = FontWeight.Bold)
        Title(job.title)
        val state = stringResource(job.state.label)
        val percent = job.percent?.let { formatPercent(context, it) }
        when (job.state) {
            JobState.PREPARING -> {
                Working(state)
                if (job.request?.platform == Platform.YOUTUBE) DocoText(stringResource(R.string.youtube_waits), color = c.dim, size = 11)
            }
            JobState.DOWNLOADING -> if (percent == null) Working(state) else Bar(job.percent, percent)
            JobState.CONVERTING, JobState.REPAIRING -> if (percent == null) Working(state) else Bar(job.percent, "$percent $state")
            JobState.SAVING -> Working(state)
            JobState.QUEUED -> Bar(job.percent ?: 0.0, state, c.dim)
            JobState.WAITING -> {
                DocoText(listOfNotNull(state, percent).joinToString(" · "), color = c.accentText, size = 12, lineHeight = 18.sp)
                if (job.waitedOut) DocoText(stringResource(R.string.waited_out), color = c.dim, size = 11, lineHeight = 17.sp)
            }
            JobState.FAILED ->
                DocoText((job.error ?: ErrorCode.INTERNAL).message(context, job.request?.platform), color = c.danger, size = 12, lineHeight = 18.sp)
            else -> DocoText(
                listOfNotNull(state, percent, job.interruption?.let { stringResource(it.label) }).joinToString(" · "),
                color = if (job.state == JobState.INTERRUPTED) c.danger else c.muted, size = 12, lineHeight = 18.sp,
            )
        }
        val numbers = listOfNotNull(job.speed?.let { formatSpeed(context, it) }, job.eta?.let { formatLeft(context, it) }).joinToString(" · ")
        // The numbers and the buttons share a line where both fit.
        FlowRow(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, itemVerticalAlignment = Alignment.CenterVertically) {
            if (numbers.isNotEmpty() && job.state.isRunning) DocoText(numbers, color = c.dim, size = 11)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                val repair = job.work is Repair
                // A repair starts over each time, so there is nothing to pause.
                if (job.state.isOpen && !repair) SmallButton(stringResource(R.string.queue_pause)) { Downloads.pause(job.id) }
                if (job.state.isStopped) SmallButton(stringResource(if (repair) R.string.try_again else R.string.queue_resume), accent = true) {
                    Downloads.resume(job.id)
                }
                if (job.state == JobState.FAILED) SmallButton(stringResource(R.string.try_again), accent = true) { Downloads.resume(job.id) }
                if (needsHelp(context, job)) SmallButton(stringResource(R.string.queue_help), onClick = onHelp)
                SmallButton(stringResource(R.string.queue_cancel)) { Downloads.remove(job.id) }
            }
        }
    }
}

/** Lifting the battery restriction helps against these two only. */
private fun needsHelp(context: Context, job: DownloadJob) = job.state == JobState.INTERRUPTED && when (job.interruption) {
    Interruption.BACKGROUND -> true
    Interruption.CLOSED -> !PowerSettings.isUnrestricted(context)
    else -> false
}

@Composable
private fun Title(text: String) =
    BasicText(text, style = docoStyle(LocalDocoColors.current.muted, 11), maxLines = 1, overflow = TextOverflow.Ellipsis)

@Composable
private fun Working(state: String) {
    val sign = spinner()
    DocoText("$sign $state", Modifier.clearAndSetSemantics { contentDescription = state }, LocalDocoColors.current.accentText, 12)
}

/** One line at any font size: the blocks give way, the text stays. */
@Composable
private fun Bar(percent: Double, text: String, color: Color = LocalDocoColors.current.accentText) =
    Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
        BasicText(
            bar(percent, 20), Modifier.weight(1f, fill = false).clearAndSetSemantics {}, docoStyle(color, 12),
            maxLines = 1, softWrap = false, overflow = TextOverflow.Clip,
        )
        DocoText(text, color = color, size = 12)
    }

@Composable
private fun DoneRow(job: DownloadJob) {
    val c = LocalDocoColors.current
    val context = LocalContext.current
    val files = job.files.size
    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
        Column(Modifier.weight(1f), Arrangement.spacedBy(2.dp)) {
            val what = if (files > 1) pluralStringResource(R.plurals.files, files, files) else job.files.firstOrNull()?.label
            val name = job.request?.platform?.displayName ?: stringResource(R.string.repair_label)
            DocoText(listOfNotNull(name, what, job.repaired?.let { stringResource(it.label) }).joinToString(" · ") + " ✓", color = c.muted, size = 12)
            Title(job.title)
            if (job.failedItems > 0)
                DocoText(pluralStringResource(R.plurals.items_failed, job.failedItems, job.failedItems), color = c.danger, size = 11)
        }
        LinkText(stringResource(R.string.queue_show), 12) { job.files.firstOrNull()?.let { openFile(context, it) } }
    }
}

/** Shows the file in the phone's gallery or player. */
fun openFile(context: Context, file: SavedFile) {
    val uri = file.uri.toUri()
    val there = runCatching { context.contentResolver.openFileDescriptor(uri, "r")!!.close() }.isSuccess
    val type = context.contentResolver.getType(uri) ?: "*/*"
    val problem = if (!there) R.string.file_gone else try {
        return context.startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(uri, type).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
    } catch (e: ActivityNotFoundException) {
        AppLog.add("No app opens $type: $e")
        R.string.file_no_app
    }
    Toast.makeText(context, problem, Toast.LENGTH_LONG).show()
}

// ------------------------------------------------------------------ "how do I fix it?"

/** Explains the battery setting and leads to it; on Xiaomi phones with a picture of the page that opens. */
@Composable
fun BatteryHelp(centered: Boolean, onClose: () -> Unit) {
    val c = LocalDocoColors.current
    val context = LocalContext.current
    var free by remember { mutableStateOf(PowerSettings.isUnrestricted(context)) }
    LifecycleResumeEffect(Unit) {
        free = PowerSettings.isUnrestricted(context)
        onPauseOrDispose {}
    }
    OverlayPanel(stringResource(R.string.battery_title), if (centered) Place.CENTER else Place.BOTTOM, onClose) { _, _ ->
        DocoText(stringResource(R.string.battery_why), color = c.muted, size = 12, lineHeight = 20.sp)
        if (free) DocoText(stringResource(R.string.battery_free), color = c.success, size = 12, lineHeight = 20.sp)
        if (PowerSettings.isXiaomi) BatteryPicture() else if (!free) DocoText(stringResource(R.string.battery_allow), size = 12, lineHeight = 20.sp)
        DocoButton(stringResource(R.string.battery_open), Modifier.fillMaxWidth(), primary = !free) { PowerSettings.openBattery(context) }
    }
}
