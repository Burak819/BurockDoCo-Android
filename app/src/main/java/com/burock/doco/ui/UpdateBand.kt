package com.burock.doco.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.burock.doco.R
import com.burock.doco.engine.AppRelease
import com.burock.doco.engine.AppUpdate
import com.burock.doco.engine.AppUpdater
import com.burock.doco.engine.Downloads
import com.burock.doco.engine.UpdatePhase
import com.burock.doco.engine.UpdateProblem
import com.burock.doco.engine.formatPercent
import kotlinx.coroutines.launch

/** On top of the download page: a new version and its way onto the phone, or what the last update brought. */
@Composable
fun UpdateBand() {
    val updater = Downloads.appUpdate
    val update by updater.status.collectAsState()
    val news by updater.news.collectAsState()
    val next = update.next
    when {
        next != null && !update.hidden -> when (update.phase) {
            UpdatePhase.IDLE, UpdatePhase.CHECKING -> Available(next, update.phase == UpdatePhase.IDLE)
            UpdatePhase.DOWNLOADING -> Downloading(update, next)
            UpdatePhase.READY -> Ready()
            UpdatePhase.FAILED -> Failed(update.problem)
        }
        news != null -> News(news!!)
    }
}

@Composable
private fun Band(border: Color = LocalDocoColors.current.accentText, content: @Composable ColumnScope.() -> Unit) = Column(
    Modifier.fillMaxWidth().background(LocalDocoColors.current.panel).border(1.dp, border).padding(14.dp, 12.dp), Arrangement.spacedBy(8.dp), content = content,
)

@Composable
private fun Buttons(content: @Composable () -> Unit) =
    FlowRow(Modifier.fillMaxWidth(), Arrangement.spacedBy(16.dp), itemVerticalAlignment = Alignment.CenterVertically) { content() }

@Composable
private fun Detail(text: String) = DocoText(text, color = LocalDocoColors.current.muted, size = 12, lineHeight = 19.sp)

/** "neler yeni: …" in the language on screen. */
@Composable
private fun Notes(release: AppRelease) {
    val notes = release.notesIn(LocalConfiguration.current.locales[0].language)
    if (notes.isNotEmpty()) Detail(stringResource(R.string.update_notes, notes))
}

@Composable
private fun Available(next: AppRelease, ready: Boolean) = Band {
    DocoText(stringResource(R.string.update_new, next.version), color = LocalDocoColors.current.accentText, weight = FontWeight.Bold)
    Notes(next)
    Buttons {
        DocoButton(stringResource(R.string.update_now), accent = true, enabled = ready, onClick = Downloads::startAppUpdate)
        LinkText(stringResource(R.string.update_later), 12, muted = true, onClick = Downloads.appUpdate::later)
    }
}

@Composable
private fun Downloading(update: AppUpdate, next: AppRelease) = Band {
    val c = LocalDocoColors.current
    val percent = formatPercent(LocalContext.current, update.percent.toDouble())
    DocoText(stringResource(R.string.update_downloading, next.version))
    Buttons {
        DocoText("${bar(update.percent.toDouble(), 10)} $percent", color = c.accentText, size = 12)
        LinkText(stringResource(R.string.picker_cancel), 12, muted = true, onClick = Downloads.appUpdate::cancel)
    }
}

/** Android's installer opens by itself once; if the user leaves it, the button opens it again. */
@Composable
private fun Ready() = Band {
    val c = LocalDocoColors.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val updater = Downloads.appUpdate
    val jobs by Downloads.queue.jobs.collectAsState()
    val working = jobs.any { it.state.isRunning }
    var allowed by remember { mutableStateOf(updater.mayInstall()) }
    var opened by rememberSaveable { mutableStateOf(false) }
    LifecycleResumeEffect(Unit) {
        allowed = updater.mayInstall()
        onPauseOrDispose {}
    }
    LaunchedEffect(allowed) {
        if (!allowed || opened || working) return@LaunchedEffect
        opened = true
        updater.install(context)
    }
    DocoText("✓ " + stringResource(R.string.update_verified), color = c.success, weight = FontWeight.Bold)
    Detail(stringResource(if (!allowed) R.string.update_permission else if (working) R.string.update_working else R.string.update_ready))
    Buttons {
        if (allowed) DocoButton(stringResource(R.string.update_install), accent = true) {
            opened = true
            scope.launch { updater.install(context) }
        } else DocoButton(stringResource(R.string.bg_open), accent = true) { updater.openPermission(context) }
        LinkText(stringResource(R.string.update_later), 12, muted = true, onClick = updater::later)
    }
}

@Composable
private fun Failed(problem: UpdateProblem?) = Band(LocalDocoColors.current.danger) {
    val context = LocalContext.current
    DocoText("✗ " + stringResource(R.string.update_failed), color = LocalDocoColors.current.danger, weight = FontWeight.Bold)
    Detail(listOfNotNull(problem?.let { stringResource(it.text) }, stringResource(R.string.update_safe)).joinToString(" "))
    Buttons {
        SmallButton(stringResource(R.string.try_again), accent = true, onClick = Downloads::startAppUpdate)
        LinkText(stringResource(R.string.update_by_hand), 12) { openPage(context, AppUpdater.PAGE) }
        LinkText(stringResource(R.string.update_later), 12, muted = true, onClick = Downloads.appUpdate::later)
    }
}

/** Once after an update. */
@Composable
private fun News(release: AppRelease) = Band {
    DocoText("✓ " + stringResource(R.string.update_done, release.version), color = LocalDocoColors.current.success, weight = FontWeight.Bold)
    Notes(release)
    LinkText(stringResource(R.string.picker_close), 12, onClick = Downloads.appUpdate::newsSeen)
}
