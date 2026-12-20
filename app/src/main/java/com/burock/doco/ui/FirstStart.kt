package com.burock.doco.ui

import android.Manifest
import android.app.Activity
import android.content.Context
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.RequestPermission
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.edit
import com.burock.doco.R
import com.burock.doco.engine.Downloads
import com.burock.doco.engine.PowerSettings
import com.burock.doco.engine.SetupStep
import com.burock.doco.engine.formatPercent
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.io.File

/** Whether the two pages of the first start are still to come. */
object FirstStart {
    private const val DONE = "first_start_done"
    private val state = MutableStateFlow(false)
    val needed: StateFlow<Boolean> = state

    fun init(context: Context) {
        val prefs = prefs(context)
        // An update of a version without these pages: its programs are there already.
        if (!prefs.contains(DONE)) prefs.edit { putBoolean(DONE, File(context.noBackupFilesDir, "tools").exists()) }
        state.value = !prefs.getBoolean(DONE, false)
    }

    fun finish(context: Context) {
        prefs(context).edit { putBoolean(DONE, true) }
        state.value = false
    }

    private fun prefs(context: Context) = context.getSharedPreferences("ui", Context.MODE_PRIVATE)
}

@Composable
fun FirstStartPages(layout: Layout, download: DownloadModel) {
    val context = LocalContext.current
    var permissions by rememberSaveable { mutableStateOf(false) }
    BackHandler(permissions) { permissions = false }
    if (permissions) PermissionPage(layout, download) { FirstStart.finish(context) } else SetupPage(layout) { permissions = true }
}

/** The text on the left or on top, [side] beside or below it, and [bottom] at the lower end. [side] gets its width. */
@Composable
private fun FirstFrame(
    layout: Layout, leftWidth: Int?, gap: Int, line: Boolean,
    text: @Composable ColumnScope.() -> Unit, side: @Composable ColumnScope.(Dp) -> Unit, bottom: @Composable ColumnScope.() -> Unit,
) = BoxWithConstraints(Modifier.fillMaxSize().background(LocalDocoColors.current.bg).windowInsetsPadding(WindowInsets.safeDrawing), Alignment.Center) {
    val height = maxHeight
    val width = maxWidth
    val two = layout != Layout.NARROW && maxWidth >= 600.dp * fontScale()
    Box(Modifier.fillMaxSize().verticalScroll(rememberScrollState()), if (layout == Layout.WIDE) Alignment.Center else Alignment.TopCenter) {
        if (two) {
            val padding = layout.pick(16, 24, 40).dp
            val free = minOf(width - padding * 2, 820.dp) - gap.dp * (if (line) 2 else 1)
            val left = if (leftWidth == null) free / 2 else leftWidth.dp * fontScale()
            Row(
                Modifier.padding(padding, layout.pick(20, 22, 40).dp).widthIn(max = 820.dp)
                    .heightIn(min = if (layout == Layout.WIDE) 0.dp else height - 44.dp).height(IntrinsicSize.Min),
                Arrangement.spacedBy(gap.dp),
            ) {
                Column(Modifier.width(left).fillMaxHeight(), Arrangement.spacedBy(14.dp)) {
                    text()
                    Box(Modifier.weight(1f))
                    bottom()
                }
                if (line) Box(Modifier.width(1.dp).fillMaxHeight().background(LocalDocoColors.current.border))
                Column(Modifier.weight(1f)) { side(free - left) }
            }
        } else Column(Modifier.padding(16.dp, 28.dp, 16.dp, 20.dp).heightIn(min = height - 48.dp).height(IntrinsicSize.Min), Arrangement.spacedBy(18.dp)) {
            text()
            Column(Modifier.fillMaxWidth()) { side(width - 32.dp) }
            Box(Modifier.weight(1f))
            bottom()
        }
    }
}

// ------------------------------------------------------------------ 1/2 · setup

@Composable
private fun SetupPage(layout: Layout, onContinue: () -> Unit) {
    val c = LocalDocoColors.current
    val step by Downloads.setup.collectAsState()
    val size = layout.pick(12, 12, 15)
    FirstFrame(layout, null, layout.pick(0, 24, 40), true, text = {
        StepLabel(1, R.string.first_setup)
        CursorTitle("BUROCK_DOCO", layout.pick(26, 26, 32))
        DocoText(stringResource(R.string.first_intro), color = c.muted, size = layout.pick(13, 12, 14), lineHeight = 21.sp)
    }, side = { width ->
        LogLine(stringResource(R.string.first_programs), size, width, step > SetupStep.PROGRAMS && step != SetupStep.FAILED, step == SetupStep.PROGRAMS)
        if (step > SetupStep.PROGRAMS && step != SetupStep.FAILED) LogLine(stringResource(R.string.first_js), size, width, step > SetupStep.JS_ENGINE, step == SetupStep.JS_ENGINE)
        if (step == SetupStep.YT_DLP || step == SetupStep.DONE) YtDlpLines(size, width, step == SetupStep.DONE)
        if (step == SetupStep.FAILED) DocoText("> " + stringResource(R.string.first_failed), color = c.danger, size = size, lineHeight = (size * 1.7f).sp)
        else LogText(stringResource(R.string.first_once), size)
    }) {
        val label = "[ ${stringResource(R.string.first_continue)} ]"
        when (step) {
            SetupStep.DONE -> DocoButton(label, Modifier.fillMaxWidth(), primary = true, onClick = onContinue)
            SetupStep.FAILED -> DocoButton("[ ${stringResource(R.string.try_again)} ]", Modifier.fillMaxWidth(), primary = true, onClick = Downloads::setUp)
            else -> DocoButton("$label ${stringResource(R.string.state_preparing)}", Modifier.fillMaxWidth(), primary = true, enabled = false) {}
        }
    }
}

@Composable
private fun StepLabel(number: Int, name: Int) =
    DocoText(stringResource(R.string.first_step, number, stringResource(name)), color = LocalDocoColors.current.dim, size = 12)

/** "> Python ve ffmpeg açılıyor ........ ✓" */
@Composable
private fun LogLine(text: String, size: Int, width: Dp, done: Boolean, working: Boolean) {
    val c = LocalDocoColors.current
    val letters = (width / textWidth(1, size)).toInt()
    val sign = if (done) "✓" else if (working) spinner() else ""
    // The dots fill the line up to the sign, but not across a whole tablet.
    val start = "> $text "
    val filled = start.padEnd(minOf(letters - 2, 36), '.')
    BasicText(
        buildAnnotatedString {
            append(if (filled.length > start.length) "$filled " else start)
            withStyle(SpanStyle(c.accentText)) { append(sign) }
        },
        style = docoStyle(c.muted, size, lineHeight = (size * 2).sp),
    )
}

@Composable
private fun LogText(text: String, size: Int) = DocoText("> $text", color = LocalDocoColors.current.muted, size = size, lineHeight = (size * 2).sp)

@Composable
private fun YtDlpLines(size: Int, width: Dp, done: Boolean) {
    val c = LocalDocoColors.current
    val status by Downloads.ytDlp.collectAsState()
    val (from, to) = if (status.next != null) status.version to status.next else status.previous to status.version
    if (done && status.current == false) return LogText(stringResource(R.string.first_ytdlp_failed), size)
    if (done && from == null) return LogLine(stringResource(R.string.first_ytdlp_current, to.orEmpty()), size, width, done = true, working = false)
    LogLine(stringResource(R.string.first_ytdlp), size, width, done, !done)
    if (from != null && to != null) DocoText("$from → $to", Modifier.padding(start = 16.dp), c.muted, size, lineHeight = (size * 2).sp)
    status.percent?.let {
        DocoText(
            bar(it.toDouble(), if (fontScale() > 1.3f) 10 else 20) + " " + formatPercent(LocalContext.current, it.toDouble()),
            Modifier.padding(start = 16.dp), c.accentText, size, lineHeight = (size * 2).sp,
        )
    }
}

// ------------------------------------------------------------------ 2/2 · permissions

@Composable
private fun PermissionPage(layout: Layout, download: DownloadModel, onDone: () -> Unit) {
    val c = LocalDocoColors.current
    val context = LocalContext.current
    val activity = LocalActivity.current
    val state = phoneState()
    val ask = rememberLauncherForActivityResult(RequestPermission()) { allowed ->
        // After two refusals Android does not ask any more; only its settings help then.
        if (!allowed && activity?.refusedForGood() == true) PowerSettings.openNotifications(context)
    }
    val count = if (PowerSettings.isXiaomi) 3 else 2
    FirstFrame(layout, layout.pick(0, 220, 260), layout.pick(0, 24, 40), false, text = {
        StepLabel(2, R.string.first_permissions)
        PageTitle(stringResource(R.string.perm_title), layout.pick(22, 22, 30))
        if (layout != Layout.NARROW) DocoText(pluralStringResource(R.plurals.perm_optional, count), color = c.muted, size = 12, lineHeight = 20.sp)
    }, side = {
        PermissionRow(1, R.string.perm_notifications, R.string.perm_notifications_why, state.notifications, R.string.perm_allow) {
            download.notificationsAsked()
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) ask.launch(Manifest.permission.POST_NOTIFICATIONS)
            else PowerSettings.openNotifications(context)
        }
        Rule()
        PermissionRow(
            2, R.string.perm_battery, R.string.perm_battery_why, state.battery, R.string.perm_open,
            picture = if (PowerSettings.isXiaomi) ({ BatteryPicture() }) else null,
        ) { PowerSettings.openBattery(context) }
        if (PowerSettings.isXiaomi) {
            Rule()
            PermissionRow(3, R.string.perm_autostart, R.string.perm_autostart_why, state.autoStart == true, R.string.perm_open, stringResource(R.string.perm_autostart_only)) {
                PowerSettings.openAutoStart(context)
            }
        }
    }) {
        Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp)) {
            DocoButton("[ ${stringResource(R.string.perm_start)} ]", Modifier.fillMaxWidth(), primary = true, onClick = onDone)
            DocoText(stringResource(R.string.perm_later), Modifier.fillMaxWidth(), c.dim, 11, align = TextAlign.Center, lineHeight = 17.sp)
        }
    }
}

private fun Activity.refusedForGood() =
    Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !shouldShowRequestPermissionRationale(Manifest.permission.POST_NOTIFICATIONS)

@Composable
private fun PermissionRow(
    number: Int, name: Int, why: Int, given: Boolean, action: Int, remark: String? = null, picture: (@Composable () -> Unit)? = null, onClick: () -> Unit,
) = Column(Modifier.fillMaxWidth().padding(vertical = 10.dp), Arrangement.spacedBy(6.dp)) {
    val c = LocalDocoColors.current
    BasicText(
        buildAnnotatedString {
            append("[$number] ${stringResource(name)}")
            if (given) withStyle(SpanStyle(c.success)) { append(" ✓") }
            if (remark != null) withStyle(SpanStyle(c.dim, fontWeight = FontWeight.Normal)) { append(" · $remark") }
        },
        style = docoStyle(c.text, 13, FontWeight.Bold, 20.sp),
    )
    DocoText(stringResource(why), color = c.muted, size = 12, lineHeight = 19.sp)
    if (!given) {
        picture?.invoke()
        SmallButton(stringResource(action), accent = true, onClick = onClick)
    }
}

/** The page Xiaomi opens, with the right choice marked. */
@Composable
fun BatteryPicture() {
    val c = LocalDocoColors.current
    Column(Modifier.fillMaxWidth().border(1.dp, c.border2).padding(10.dp), Arrangement.spacedBy(6.dp)) {
        DocoText(stringResource(R.string.battery_xiaomi), color = c.dim, size = 11)
        Column(Modifier.fillMaxWidth().border(1.dp, c.border)) {
            DocoText("(•) " + stringResource(R.string.battery_no_limit), Modifier.fillMaxWidth().background(c.accent).padding(8.dp, 6.dp), c.onAccent, 11, FontWeight.Bold)
            listOf(R.string.battery_saver, R.string.battery_close, R.string.battery_restrict).forEach {
                DocoText("( ) " + stringResource(it), Modifier.padding(8.dp, 6.dp), c.dim, 11)
            }
        }
    }
}
