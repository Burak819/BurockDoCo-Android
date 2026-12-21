package com.burock.doco.ui

import android.content.Context
import android.content.Intent
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.OpenDocument
import androidx.activity.result.contract.ActivityResultContracts.StartActivityForResult
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.net.toUri
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.burock.doco.R
import com.burock.doco.data.DownloadSettings
import com.burock.doco.engine.Account
import com.burock.doco.engine.Downloads
import com.burock.doco.engine.EngineError
import com.burock.doco.engine.LoginActivity
import com.burock.doco.engine.MediaKind
import com.burock.doco.engine.Platform
import com.burock.doco.engine.PowerSettings
import com.burock.doco.engine.SAVE_FOLDER
import com.burock.doco.engine.UpdatePhase
import com.burock.doco.engine.formatPercent
import com.burock.doco.engine.formatSize
import com.burock.doco.engine.tierLabel
import kotlinx.coroutines.launch

/** [label] on the left, [trailing] at the right end, or below where the font leaves no room for both. */
@Composable
private fun SettingRow(label: String, hint: String? = null, trailing: @Composable () -> Unit) = Column {
    val c = LocalDocoColors.current
    FlowRow(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, itemVerticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.padding(vertical = 6.dp).padding(end = 12.dp), Arrangement.spacedBy(2.dp)) {
            DocoText(label, color = c.muted)
            if (hint != null) Hint(hint)
        }
        Box(Modifier.heightIn(min = TOUCH), Alignment.CenterEnd) { trailing() }
    }
    Rule()
}

@Composable
private fun Hint(text: String) = DocoText(text, color = LocalDocoColors.current.dim, size = 11, lineHeight = 17.sp)

@Composable
private fun Section(title: Int, content: @Composable () -> Unit) = Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(4.dp)) {
    SectionTitle(stringResource(title))
    content()
}

// ------------------------------------------------------------------ downloads

private val QUALITIES = listOf(4320, 2160, 1440, 1080, 720, 480, 360, 240, 144)

@Composable
fun DownloadSection(s: DownloadSettings, change: (DownloadSettings.() -> DownloadSettings) -> Unit, clearHistory: () -> Unit) = Section(R.string.set_download) {
    Label(stringResource(R.string.dl_format))
    Choices(listOf(false to stringResource(R.string.dl_compatible), true to stringResource(R.string.dl_best)), s.best) { change { copy(best = it) } }
    DropdownRow(stringResource(R.string.dl_quality), QUALITIES.map { it to tierLabel(it) }, s.quality) { change { copy(quality = it) } }
    SettingRow(stringResource(R.string.dl_place)) { DocoText("${MediaKind.VIDEO.folder}/$SAVE_FOLDER") }
    DropdownRow(
        stringResource(R.string.dl_clipboard),
        listOf(true to stringResource(R.string.dl_clipboard_on), false to stringResource(R.string.dl_clipboard_off)), s.clipboard,
    ) { change { copy(clipboard = it) } }
    DropdownRow(
        stringResource(R.string.dl_language),
        listOf(false to stringResource(R.string.dl_language_original), true to stringResource(R.string.dl_language_turkish)), s.turkishAudio,
    ) { change { copy(turkishAudio = it) } }
    Hint(stringResource(R.string.dl_language_hint))
    CheckBox(stringResource(R.string.dl_tiktok), s.originalSound) { change { copy(originalSound = it) } }
    Hint(stringResource(R.string.dl_tiktok_hint))
    CheckBox(stringResource(R.string.dl_gif), s.realGifs) { change { copy(realGifs = it) } }
    Hint(stringResource(R.string.dl_gif_hint))
    CheckBox(stringResource(R.string.dl_history), s.keepHistory) { change { copy(keepHistory = it) } }
    SettingRow(stringResource(R.string.dl_clear), stringResource(R.string.dl_clear_hint)) {
        LinkText(stringResource(R.string.dl_clear_do), 12, onClick = clearHistory)
    }
}

// ------------------------------------------------------------------ accounts

@Composable
fun AccountSection() = Section(R.string.set_accounts) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val accounts by Downloads.accounts.collectAsState()
    LaunchedEffect(Unit) { Downloads.checkAccounts() }
    AccountRow("IG", Platform.INSTAGRAM, accounts[Platform.INSTAGRAM], stringResource(R.string.ac_instagram_for))
    AccountRow("FB", Platform.FACEBOOK, accounts[Platform.FACEBOOK], stringResource(R.string.ac_facebook_for))
    val picker = rememberLauncherForActivityResult(OpenDocument()) { file ->
        if (file != null) scope.launch {
            val text = try {
                context.getString(R.string.ac_imported, Downloads.importCookies(file.toString()).joinToString { it.displayName })
            } catch (e: EngineError) {
                e.code.message(context, null)
            }
            Toast.makeText(context, text, Toast.LENGTH_LONG).show()
        }
    }
    SettingRow(stringResource(R.string.ac_cookies), stringResource(R.string.ac_advanced)) {
        // Not every app that hands out files knows that this one is text.
        LinkText(stringResource(R.string.ac_choose), 12) { picker.launch(arrayOf("*/*")) }
    }
    Hint(stringResource(R.string.ac_note))
}

@Composable
private fun AccountRow(short: String, platform: Platform, account: Account?, neededFor: String) {
    val c = LocalDocoColors.current
    val context = LocalContext.current
    val login = rememberLauncherForActivityResult(StartActivityForResult()) {}
    Column {
        FlowRow(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, itemVerticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.padding(vertical = 8.dp), Arrangement.spacedBy(4.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                    DocoText(short, color = c.accentText, weight = FontWeight.ExtraBold)
                    DocoText(platform.displayName.lowercase(java.util.Locale.ROOT), weight = FontWeight.Bold)
                }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), itemVerticalAlignment = Alignment.CenterVertically) {
                    when {
                        account == null -> Box(Modifier.size(8.dp).border(1.dp, c.dim, CircleShape))
                        else -> Box(Modifier.size(9.dp).background(if (account.expired) c.danger else c.success, CircleShape))
                    }
                    val state = when {
                        account == null -> stringResource(R.string.ac_not_connected)
                        account.expired -> stringResource(R.string.ac_expired)
                        else -> listOfNotNull(
                            stringResource(R.string.ac_connected), account.username?.let { "@$it" } ?: "cookies.txt".takeIf { account.imported },
                        ).joinToString(" · ")
                    }
                    DocoText(state, color = if (account?.expired == true) c.danger else c.muted, size = 12)
                    if (account?.expired == true) {
                        DocoText("·", Modifier.clearAndSetSemantics {}, c.muted, 12)
                        LinkText(stringResource(R.string.ac_again), 12) { login.launch(LoginActivity.intent(context, platform)) }
                    }
                }
                if (account == null) Hint(neededFor)
            }
            // On one line with "reconnect", which is taller than the plain text of the other states.
            Row(if (account?.expired == true) Modifier.align(Alignment.Bottom).padding(bottom = 8.dp) else Modifier) {
                if (account == null) LinkText(stringResource(R.string.ac_connect), 12) { login.launch(LoginActivity.intent(context, platform)) }
                if (account != null) LinkText(stringResource(R.string.ac_remove), 12, muted = account.expired) {
                    Downloads.disconnect(platform)
                    Toast.makeText(context, context.getString(R.string.ac_removed, platform.displayName), Toast.LENGTH_SHORT).show()
                }
            }
        }
        Rule()
    }
}

// ------------------------------------------------------------------ background

/** What the phone allows the app; [autoStart] is null where it cannot be asked. */
class PhoneState(val notifications: Boolean, val battery: Boolean, val autoStart: Boolean?)

/** Read again each time the app comes back to the screen, from Android's settings for example. */
@Composable
fun phoneState(): PhoneState {
    val context = LocalContext.current
    fun read() = PhoneState(
        PowerSettings.showsNotifications(context), PowerSettings.isUnrestricted(context), if (PowerSettings.isXiaomi) PowerSettings.autoStarts(context) else null,
    )
    var state by remember { mutableStateOf(read()) }
    LifecycleResumeEffect(Unit) {
        state = read()
        onPauseOrDispose {}
    }
    return state
}

@Composable
fun BackgroundSection() = Section(R.string.set_background) {
    val context = LocalContext.current
    val state = phoneState()
    StateRow(stringResource(R.string.bg_battery), state.battery, R.string.bg_battery_off, R.string.bg_restricted) { PowerSettings.openBattery(context) }
    if (PowerSettings.isXiaomi)
        StateRow(stringResource(R.string.bg_autostart), state.autoStart, R.string.bg_on, R.string.bg_off) { PowerSettings.openAutoStart(context) }
    StateRow(stringResource(R.string.bg_notifications), state.notifications, R.string.bg_on, R.string.bg_off) { PowerSettings.openNotifications(context) }
}

@Composable
private fun StateRow(label: String, on: Boolean?, yes: Int, no: Int, open: () -> Unit) =
    SettingRow(label, if (on == true) null else stringResource(if (on == null) R.string.bg_unknown else no)) {
        if (on == true) DocoText(stringResource(yes), color = LocalDocoColors.current.success) else LinkText(stringResource(R.string.bg_open), 12, onClick = open)
    }

// ------------------------------------------------------------------ update and about

@Composable
fun UpdateSection(startUpdate: () -> Unit) = Section(R.string.set_update) {
    val c = LocalDocoColors.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val online by Downloads.online.collectAsState()
    AppVersion(startUpdate)
    val status by Downloads.ytDlp.collectAsState()
    val state = when (status.current) {
        null -> null
        true -> stringResource(R.string.up_current)
        // Without internet the update could not even be tried.
        false -> stringResource(if (online) R.string.up_failed else R.string.up_offline)
    }
    SettingRow("yt-dlp ${status.version.orEmpty()}", listOfNotNull(stringResource(R.string.up_weekly), state).joinToString(" · ")) {
        if (status.current != null) LinkText(stringResource(R.string.up_do), 12, onClick = Downloads::updateYtDlp)
        else DocoText(spinner() + " " + (status.percent?.let { formatPercent(context, it.toDouble()) } ?: stringResource(R.string.up_checking)), color = c.accentText, size = 12)
    }
    var size by remember { mutableStateOf<Long?>(null) }
    LaunchedEffect(Unit) { size = Downloads.playerCacheSize() }
    SettingRow(stringResource(R.string.up_players), stringResource(R.string.up_players_hint)) {
        DocoText(size?.let { formatSize(context, it.toDouble()) }.orEmpty())
    }
    LinkText(stringResource(R.string.up_players_clear), 12) {
        scope.launch {
            Downloads.clearPlayerCache()
            size = Downloads.playerCacheSize()
            Toast.makeText(context, R.string.up_players_cleared, Toast.LENGTH_SHORT).show()
        }
    }
}

/** The version on the phone and whether there is a newer one. */
@Composable
private fun AppVersion(startUpdate: () -> Unit) {
    val c = LocalDocoColors.current
    val context = LocalContext.current
    val version = remember { context.packageManager.getPackageInfo(context.packageName, 0).versionName }
    val update by Downloads.appUpdate.status.collectAsState()
    val next = update.next
    val busy = update.phase == UpdatePhase.CHECKING || update.phase == UpdatePhase.DOWNLOADING
    val state = when {
        !Downloads.appUpdate.supported -> stringResource(R.string.up_own_build)
        next != null -> stringResource(R.string.update_new, next.version)
        update.checked == true -> stringResource(R.string.up_current)
        update.checked == false -> stringResource(R.string.up_not_checked)
        else -> null
    }
    SettingRow(stringResource(R.string.up_app), state) { DocoText("$version") }
    if (Downloads.appUpdate.supported) FlowRow(horizontalArrangement = Arrangement.spacedBy(16.dp), itemVerticalAlignment = Alignment.CenterVertically) {
        if (busy) Box(Modifier.heightIn(min = TOUCH), Alignment.CenterStart) {
            val percent = formatPercent(context, update.percent.toDouble())
            DocoText(spinner() + " " + if (next != null && update.phase == UpdatePhase.DOWNLOADING) percent else stringResource(R.string.up_checking), color = c.accentText, size = 12)
        } else {
            if (next != null) LinkText(stringResource(R.string.up_app_do), 12, onClick = startUpdate)
            LinkText(stringResource(R.string.up_check), 12, onClick = Downloads::checkForAppUpdate)
        }
    }
}

@Composable
fun AboutSection(openLicenses: () -> Unit) = Section(R.string.set_about) {
    SettingRow(stringResource(R.string.about_license)) { DocoText("GPL-3.0") }
    val context = LocalContext.current
    SettingRow(stringResource(R.string.about_source)) { LinkText("[GitHub]", 12) { openPage(context, SOURCE_CODE) } }
    LinkText(stringResource(R.string.about_licenses), 12, onClick = openLicenses)
}

/** The code of this app, under the GPL-3.0. */
private const val SOURCE_CODE = "https://github.com/Burak819/BurockDoCo-Android"

/** Opens an address in the phone's browser. */
fun openPage(context: Context, address: String) {
    runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, address.toUri())) }
        .onFailure { Toast.makeText(context, address, Toast.LENGTH_LONG).show() }
}
