package com.burock.doco.ui

import android.Manifest
import android.app.Activity
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.RequestPermission
import androidx.activity.result.contract.ActivityResultContracts.StartActivityForResult
import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.burock.doco.R
import com.burock.doco.engine.AUDIO_BITRATES
import com.burock.doco.engine.AudioFormat
import com.burock.doco.engine.Downloads
import com.burock.doco.engine.LoginActivity
import com.burock.doco.engine.MediaInfo
import com.burock.doco.engine.MediaKind
import com.burock.doco.engine.Platform
import com.burock.doco.engine.PostItem
import com.burock.doco.engine.SAVE_FOLDER
import com.burock.doco.engine.SubtitleChoice
import com.burock.doco.engine.UpdatePhase
import com.burock.doco.engine.formatLanguage
import com.burock.doco.engine.formatSize
import com.burock.doco.engine.formatTime
import com.burock.doco.engine.tierBadge

// ------------------------------------------------------------------ the page

/** Everything above the pinned footer. */
@Composable
fun DownloadPage(model: DownloadModel, layout: Layout) {
    val link by model.link.collectAsState()
    val reading by model.reading.collectAsState()
    val options by model.options.collectAsState()
    val offer by model.offer.collectAsState()
    val settings by model.settings.collectAsState()
    val online by Downloads.online.collectAsState()
    // An update that was started must be seen everywhere.
    if (!compact(layout, link) || Downloads.appUpdate.status.collectAsState().value.phase > UpdatePhase.CHECKING) UpdateBand()
    if (!online) DocoText("> " + stringResource(R.string.offline), color = LocalDocoColors.current.danger, size = 12, lineHeight = 18.sp)
    // A phone on its side has no room for the title next to the choices.
    if (!compact(layout, link)) CursorTitle("BUROCK_DOCO", layout.pick(26, 24, 30))
    LinkRow(model, link, layout)
    // Another link was copied while one is on screen.
    if (link.isNotEmpty()) offer?.let { OfferCard(it, model) }
    when (val now = reading) {
        is Reading.Nothing -> if (link.isEmpty()) EmptyState(model, offer, layout)
        is Reading.Busy -> BusyCard(now.platform)
        is Reading.Offline -> OfflineCard(now.link.platform, options, model::choose)
        is Reading.Failed -> FailedCard(now, model)
        is Reading.Ready -> LinkState(now.info, options, layout, settings.turkishAudio, model::choose)
    }
}

/** On a phone on its side the link takes the place of the prompt and the title. */
fun compact(layout: Layout, link: String) = layout == Layout.MEDIUM && link.isNotEmpty()

/** What stays at the bottom while the rest scrolls; null when there is nothing. */
@Composable
fun downloadFooter(model: DownloadModel, layout: Layout): (@Composable () -> Unit)? {
    val reading by model.reading.collectAsState()
    val options by model.options.collectAsState()
    val link by model.link.collectAsState()
    val ready = reading as? Reading.Ready
    return when {
        ready != null -> ({ DownloadFooter(ready.info, options, layout, model) })
        reading is Reading.Offline -> ({ LaterFooter(options, layout, model) })
        // Wide screens have it under the queue.
        link.isEmpty() && layout != Layout.WIDE && lastDownload() != null -> ({ LastDownload(11) })
        else -> null
    }
}

@Composable
private fun lastDownload() = Downloads.history.entries.collectAsState().value?.firstOrNull()

/** "son: Does that make the Sky less… ✓" */
@Composable
fun LastDownload(size: Int) {
    val context = LocalContext.current
    val last = lastDownload() ?: return
    Row(
        Modifier.fillMaxWidth().heightIn(min = TOUCH).clickable(onClickLabel = stringResource(R.string.queue_show), role = Role.Button) {
            last.files.firstOrNull()?.let { openFile(context, it) }
        },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val style = docoStyle(LocalDocoColors.current.dim, size)
        BasicText(
            stringResource(R.string.last_download, last.title), Modifier.weight(1f, fill = false), style,
            maxLines = 1, overflow = TextOverflow.Ellipsis,
        )
        BasicText(" ✓", style = style)
    }
}

/** "yt-dlp ✓"; [withVersion] where there is room. */
@Composable
fun YtDlpMark(size: Int, withVersion: Boolean) {
    val c = LocalDocoColors.current
    val status by Downloads.ytDlp.collectAsState()
    val online by Downloads.online.collectAsState()
    val name = listOfNotNull("yt-dlp", status.version.takeIf { withVersion }).joinToString(" ")
    // Without internet there is no update either, and the page says so already.
    if (status.current == false && !online) return DocoText(name, color = c.dim, size = size)
    val (sign, meaning) = when (status.current) {
        null -> "…" to R.string.ytdlp_checking
        true -> "✓" to R.string.ytdlp_current
        false -> "!" to R.string.ytdlp_old
    }
    val spoken = stringResource(meaning)
    DocoText("$name $sign", Modifier.clearAndSetSemantics { contentDescription = spoken }, if (status.current == false) c.danger else c.dim, size)
}

// ------------------------------------------------------------------ link box

@Composable
private fun LinkRow(model: DownloadModel, link: String, layout: Layout) {
    val context = LocalContext.current
    val focus = LocalFocusManager.current
    val paste = {
        focus.clearFocus()
        if (!model.paste()) Toast.makeText(context, R.string.clipboard_empty, Toast.LENGTH_SHORT).show()
    }
    val box = @Composable { modifier: Modifier ->
        LinkBox(link, modifier, if (compact(layout, link)) 48 else layout.pick(52, 52, 56)) { model.setLink(it, typed = true) }
    }
    val text = stringResource(R.string.paste)
    if (layout == Layout.NARROW) {
        box(Modifier.fillMaxWidth())
        if (link.isEmpty()) DocoButton("[ $text ]", Modifier.fillMaxWidth(), accent = true, onClick = paste)
    } else Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
        box(Modifier.weight(1f))
        if (link.isEmpty()) DocoButton("[$text]", Modifier.widthIn(min = layout.pick(0, 150, 160).dp), accent = true, onClick = paste)
    }
}

@Composable
private fun LinkBox(link: String, modifier: Modifier, height: Int, onChange: (String) -> Unit) {
    val c = LocalDocoColors.current
    val focus = LocalFocusManager.current
    val label = stringResource(R.string.link_label)
    val clear = stringResource(R.string.link_clear)
    // The field keeps its own cursor; text set from outside (paste, share) has it at the start, so the site is in sight.
    var field by remember { mutableStateOf(TextFieldValue(link)) }
    if (field.text != link) field = TextFieldValue(link, TextRange.Zero)
    BasicTextField(
        field,
        {
            field = it
            if (it.text != link) onChange(it.text)
        },
        modifier.semantics { contentDescription = label },
        textStyle = docoStyle(c.text, 14), singleLine = true, cursorBrush = SolidColor(c.accentText),
        keyboardOptions = KeyboardOptions(KeyboardCapitalization.None, autoCorrectEnabled = false, KeyboardType.Uri, ImeAction.Done),
        keyboardActions = KeyboardActions { focus.clearFocus() },
    ) { inner ->
        Row(
            Modifier.height(IntrinsicSize.Min).heightIn(min = height.dp).border(1.dp, c.accentText).padding(start = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            DocoText(">", Modifier.padding(end = 10.dp).clearAndSetSemantics {}, c.accentText, 14, FontWeight.ExtraBold)
            Box(Modifier.weight(1f).padding(end = 8.dp), Alignment.CenterStart) {
                if (field.text.isEmpty()) DocoText(stringResource(R.string.preview_hint), color = c.dim, size = 14)
                inner()
            }
            if (field.text.isNotEmpty()) {
                Box(Modifier.width(1.dp).fillMaxHeight().background(c.accentText))
                Box(
                    Modifier.width(TOUCH).heightIn(min = TOUCH).semantics { contentDescription = clear }.clickable(role = Role.Button) {
                        focus.clearFocus()
                        onChange("")
                    },
                    Alignment.Center,
                ) { DocoText("×", Modifier.clearAndSetSemantics {}, c.accentText, 16) }
            }
        }
    }
}

// ------------------------------------------------------------------ nothing entered

@Composable
private fun EmptyState(model: DownloadModel, offer: String?, layout: Layout) {
    val c = LocalDocoColors.current
    val context = LocalContext.current
    val added by model.added.collectAsState()
    val title by model.addedTitle.collectAsState()
    val status by Downloads.ytDlp.collectAsState()
    val online by Downloads.online.collectAsState()
    val hint = @Composable { DocoText(stringResource(R.string.share_hint), color = c.muted, size = 12, lineHeight = 22.sp) }
    added?.let { AddedCard(title, qualityLabel(context, it)) }
    if (offer == null) hint() else BoxWithConstraints(Modifier.fillMaxWidth()) {
        val beside = layout == Layout.MEDIUM && maxWidth >= 520.dp * fontScale()
        TwoColumns(beside, 16.dp, 1f, left = { OfferCard(offer, model) }) { hint() }
    }
    if (status.current == false && online)
        DocoText("> " + stringResource(R.string.ytdlp_note, status.version ?: "?"), color = c.muted, size = 12, lineHeight = 20.sp)
}

/** Room that texts need grows with the font setting. */
@Composable
fun fontScale() = LocalDensity.current.fontScale.coerceAtLeast(1f)

@Composable
private fun AddedCard(title: String, quality: String?) {
    val c = LocalDocoColors.current
    val online by Downloads.online.collectAsState()
    val text = buildAnnotatedString {
        append("> ${stringResource(R.string.added)}\n")
        withStyle(SpanStyle(c.text)) { append(listOfNotNull(shortTitle(title), quality).joinToString(" · ")) }
        append("\n> " + stringResource(if (online) R.string.added_note else R.string.added_waiting))
    }
    BasicText(text, Modifier.fillMaxWidth().border(1.dp, c.border2).padding(14.dp, 12.dp), docoStyle(c.muted, 12, lineHeight = 20.sp))
}

/** "panoda bir link var" */
@Composable
private fun OfferCard(link: String, model: DownloadModel) {
    val c = LocalDocoColors.current
    Column(Modifier.fillMaxWidth().dashed(c.accentText).padding(14.dp, 12.dp), Arrangement.spacedBy(8.dp)) {
        DocoText(stringResource(R.string.clipboard_link), color = c.muted, size = 12)
        BasicText(link.substringAfter("://").removePrefix("www."), style = docoStyle(c.text, 13), maxLines = 1, overflow = TextOverflow.Ellipsis)
        Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(16.dp), Alignment.CenterVertically) {
            DocoButton(stringResource(R.string.clipboard_use), Modifier.widthIn(min = 100.dp), accent = true) { model.answerOffer(true) }
            LinkText(stringResource(R.string.picker_close), 12) { model.answerOffer(false) }
        }
    }
}

fun Modifier.dashed(color: Color) = drawBehind {
    val dash = 4.dp.toPx()
    val line = 1.dp.toPx()
    drawRect(
        color, Offset(line / 2, line / 2), Size(size.width - line, size.height - line),
        style = Stroke(line, pathEffect = PathEffect.dashPathEffect(floatArrayOf(dash, dash))),
    )
}

// ------------------------------------------------------------------ reading and errors

@Composable
private fun BusyCard(platform: Platform) {
    val c = LocalDocoColors.current
    Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(12.dp)) {
        PreviewBox(null, Modifier.size(120.dp, 68.dp), 10)
        Column(Modifier.weight(1f), Arrangement.spacedBy(4.dp)) {
            DocoText("${spinner()} ${stringResource(R.string.state_preparing)}", color = c.accentText, weight = FontWeight.Bold)
            DocoText(platform.displayName, color = c.muted, size = 11)
            if (platform == Platform.YOUTUBE) DocoText(stringResource(R.string.youtube_waits), color = c.dim, size = 11, lineHeight = 17.sp)
        }
    }
}

/** The link can wait in the queue for the internet; its choices are not known yet, only video or sound. */
@Composable
private fun OfflineCard(platform: Platform, options: Options, choose: Change) {
    val c = LocalDocoColors.current
    Column(Modifier.fillMaxWidth().border(1.dp, c.border2).padding(14.dp, 12.dp), Arrangement.spacedBy(8.dp)) {
        DocoText(platform.displayName, weight = FontWeight.Bold)
        DocoText(stringResource(R.string.offline_card), color = c.muted, size = 12, lineHeight = 20.sp)
        Choices(listOf(false to stringResource(R.string.kind_video), true to stringResource(R.string.kind_audio)), options.audio) {
            choose { copy(audio = it) }
        }
    }
}

@Composable
private fun LaterFooter(options: Options, layout: Layout, model: DownloadModel) {
    val reading by model.reading.collectAsState()
    val link = (reading as? Reading.Offline)?.link ?: return
    val quality = qualityLabel(LocalContext.current, options.toRequest(link))
    val ask = askingForNotifications(model)
    Row(Modifier.fillMaxWidth(), Arrangement.End) {
        DocoButton(
            "[ ${listOfNotNull(stringResource(R.string.offline_add), quality).joinToString(" · ")} ]",
            if (layout == Layout.NARROW) Modifier.fillMaxWidth() else Modifier.widthIn(min = 260.dp), primary = true,
        ) {
            model.downloadLater()
            ask()
        }
    }
}

/** For the first download: without the permission there is no progress in the notifications. */
@Composable
private fun askingForNotifications(model: DownloadModel): () -> Unit {
    val permission = rememberLauncherForActivityResult(RequestPermission()) {}
    return {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && model.askForNotifications())
            permission.launch(Manifest.permission.POST_NOTIFICATIONS)
    }
}

@Composable
private fun FailedCard(failed: Reading.Failed, model: DownloadModel) {
    val c = LocalDocoColors.current
    val context = LocalContext.current
    val login = rememberLauncherForActivityResult(StartActivityForResult()) { if (it.resultCode == Activity.RESULT_OK) model.readAgain() }
    Column(Modifier.fillMaxWidth().border(1.dp, c.danger).padding(14.dp, 12.dp), Arrangement.spacedBy(10.dp)) {
        DocoText(failed.code.message(context, failed.platform), lineHeight = 20.sp)
        // Trying again does not turn other text into a link.
        if (failed.platform != null) FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (failed.code.asksForLogin(failed.platform)) SmallButton(
                stringResource(if (failed.platform == Platform.FACEBOOK) R.string.connect_facebook else R.string.connect_instagram), accent = true,
            ) { login.launch(LoginActivity.intent(context, failed.platform)) }
            SmallButton(stringResource(R.string.try_again), onClick = model::readAgain)
        }
    }
}

// ------------------------------------------------------------------ the link's choices

private typealias Change = (Options.() -> Options) -> Unit

@Composable
private fun LinkState(info: MediaInfo, options: Options, layout: Layout, turkish: Boolean, choose: Change) = BoxWithConstraints(Modifier.fillMaxWidth()) {
    val left = layout.pick(0, 250, 300).dp
    // Beside the preview the choices need about 280 dp, more with a larger font.
    if (layout != Layout.NARROW && maxWidth >= left + 28.dp + 280.dp * fontScale()) {
        Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(layout.pick(0, 18, 28).dp)) {
            Column(Modifier.width(left), Arrangement.spacedBy(10.dp)) {
                if (layout == Layout.WIDE) BigPreview(info, turkish) else {
                    SmallPreview(info, turkish)
                    KindGroup(info, options, true, choose)
                    ExtraGroup(info, options, true, choose)
                }
            }
            Column(Modifier.weight(1f), Arrangement.spacedBy(8.dp)) {
                if (layout == Layout.WIDE) KindGroup(info, options, true, choose)
                MoreGroups(info, options, if (layout == Layout.WIDE) FormatNames.LONG else FormatNames.MIDDLE, choose)
                if (layout == Layout.WIDE) ExtraGroup(info, options, true, choose)
            }
        }
    } else Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(4.dp)) {
        SmallPreview(info, turkish)
        Box(Modifier.height(6.dp))
        KindGroup(info, options, false, choose)
        MoreGroups(info, options, FormatNames.SHORT, choose)
        ExtraGroup(info, options, false, choose)
    }
}

@Composable
private fun PreviewBox(url: String?, modifier: Modifier, size: Int) =
    Box(modifier.dashed(LocalDocoColors.current.border2), Alignment.Center) {
        Thumbnail(url, Modifier.fillMaxSize()) {
            DocoText("[${stringResource(R.string.preview)}]", color = LocalDocoColors.current.dim, size = size)
        }
    }

@Composable
private fun SmallPreview(info: MediaInfo, turkish: Boolean) = Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(12.dp)) {
    val c = LocalDocoColors.current
    PreviewBox(info.thumbnail, Modifier.size(120.dp, 68.dp), 10)
    Column(Modifier.weight(1f), Arrangement.spacedBy(4.dp)) {
        BasicText(info.title, style = docoStyle(c.text, 13, FontWeight.Bold, 18.sp), maxLines = 2, overflow = TextOverflow.Ellipsis)
        val facts = listOfNotNull(info.platform.displayName, info.duration?.let(::formatTime), info.channel.takeIf { info.isPost })
        DocoText(facts.joinToString(" · "), color = c.muted, size = 11, lineHeight = 16.sp)
        val more = if (info.items.isEmpty()) listOfNotNull(
            languagesOf(info, turkish)?.let { stringResource(R.string.audio_is, it) },
            subtitlesOf(info)?.let { stringResource(R.string.subtitles_are, it) },
        ).joinToString(" · ") else contentOf(info)
        if (more.isNotEmpty()) DocoText(more, color = c.muted, size = 11, lineHeight = 16.sp)
    }
}

/** "Türkçe · 25 dil": the one that will be downloaded and how many there are. */
@Composable
private fun languagesOf(info: MediaInfo, turkish: Boolean): String? {
    val count = info.audioLanguages.size
    if (count < 2) return null
    val chosen = info.soundLanguage(turkish)?.let { formatLanguage(LocalContext.current, it) }
    return listOfNotNull(chosen, pluralStringResource(R.plurals.languages, count, count)).joinToString(" · ")
}

/** "TR, EN": the ones the app can add. */
private fun subtitlesOf(info: MediaInfo) =
    subtitleChoices(info).mapNotNull { it.languages.singleOrNull()?.uppercase() }.joinToString().ifEmpty { null }

/** "5 foto · 2 video" */
@Composable
private fun contentOf(info: MediaInfo): String {
    val videos = info.items.count { it.isVideo }
    val photos = info.items.size - videos
    return listOfNotNull(
        pluralStringResource(R.plurals.photos, photos, photos).takeIf { photos > 0 },
        pluralStringResource(R.plurals.videos, videos, videos).takeIf { videos > 0 },
    ).joinToString(" · ")
}

@Composable
private fun BigPreview(info: MediaInfo, turkish: Boolean) {
    val c = LocalDocoColors.current
    PreviewBox(info.thumbnail, Modifier.fillMaxWidth().aspectRatio(16 / 9f), 12)
    BasicText(info.title, style = docoStyle(c.text, 16, FontWeight.Bold, 22.sp), maxLines = 3, overflow = TextOverflow.Ellipsis)
    val sound = listOfNotNull(languagesOf(info, turkish), subtitlesOf(info)?.let { "${stringResource(R.string.subtitles)} $it" }).joinToString(" · ")
    val facts = listOfNotNull(
        stringResource(R.string.fact_site) to info.platform.displayName,
        info.duration?.let { stringResource(R.string.fact_length) to formatTime(it) },
        (stringResource(R.string.kind_audio) to sound).takeIf { info.items.isEmpty() && sound.isNotEmpty() },
        if (info.items.isEmpty()) null else stringResource(R.string.fact_content) to contentOf(info),
    )
    val width = facts.maxOf { it.first.length } + 5
    Column {
        facts.forEach { (name, value) ->
            Row {
                DocoText("$name ".padEnd(width, '.') + " ", color = c.muted, size = 12, lineHeight = 20.sp)
                DocoText(value, color = c.muted, size = 12, lineHeight = 20.sp)
            }
        }
    }
}

/** "-- kalite --" above its choices when [titled], otherwise "kalite" in front of them. */
@Composable
private fun Group(name: String, titled: Boolean, content: @Composable () -> Unit) {
    if (titled) Column {
        SectionTitle(name)
        content()
    } else Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(12.dp)) {
        Box(Modifier.width(textWidth(6, 12)).heightIn(min = TOUCH), Alignment.CenterStart) {
            DocoText(name, color = LocalDocoColors.current.dim, size = 12)
        }
        Box(Modifier.weight(1f)) { content() }
    }
}

/** Not there where only one of the two is possible. */
@Composable
private fun KindGroup(info: MediaInfo, options: Options, titled: Boolean, choose: Change) {
    if (!info.hasVideo || !info.hasAudio) return
    Group(stringResource(R.string.kind), titled) {
        Choices(listOf(false to stringResource(R.string.kind_video), true to stringResource(R.string.kind_audio)), options.audio) {
            choose { copy(audio = it) }
        }
    }
}

/** As much as there is room for: in front of the choices, on one line under a title, or on a line each. */
private enum class FormatNames(@StringRes val compatible: Int, @StringRes val best: Int) {
    SHORT(R.string.compatible, R.string.best),
    MIDDLE(R.string.compatible_middle, R.string.best_middle),
    LONG(R.string.compatible_long, R.string.best_long),
}

@Composable
private fun MoreGroups(info: MediaInfo, options: Options, names: FormatNames, choose: Change) {
    if (info.isPost && !options.takesPostSound(info)) ItemGrid(info, options, choose)
    if (options.audio) AudioGroups(options, choose) else if (info.compatible.isNotEmpty()) VideoGroups(info, options, names, choose)
}

@Composable
private fun AudioGroups(options: Options, choose: Change) {
    val context = LocalContext.current
    Group(stringResource(R.string.format), true) {
        ChoiceGrid(AudioFormat.entries.map { it to formatLabel(context, it) }, options.audioFormat) { choose { copy(audioFormat = it) } }
    }
    if (options.audioFormat.hasBitrate) Group(stringResource(R.string.bitrate), true) {
        ChoiceGrid(AUDIO_BITRATES.map { it to "$it" }, options.bitrate) { choose { copy(bitrate = it) } }
    }
}

@Composable
private fun VideoGroups(info: MediaInfo, options: Options, names: FormatNames, choose: Change) {
    val titled = names != FormatNames.SHORT
    Group(stringResource(R.string.quality), true) {
        val tiers = info.compatible.map { it.tier to listOfNotNull("${it.tier}p", tierBadge(it.tier).takeIf { titled }).joinToString(" ") }
        ChoiceGrid(tiers, options.tier) { choose { copy(tier = it) } }
    }
    val onlyBest = options.mustBeBest(info)
    Group(stringResource(R.string.format), titled) {
        val formats = listOf(false to stringResource(names.compatible), true to stringResource(names.best))
        Column {
            Choices(formats, options.best || onlyBest, enabled = { it || !onlyBest }) { choose { copy(best = it) } }
            if (onlyBest) Note(stringResource(R.string.only_best))
        }
    }
}

/** For single videos only, like on the desktop. */
@Composable
private fun ExtraGroup(info: MediaInfo, options: Options, titled: Boolean, choose: Change) {
    if (options.audio || info.isPost || info.compatible.isEmpty()) return
    val subtitles = subtitleChoices(info)
    if (info.hasAudio || subtitles.isNotEmpty()) Group(stringResource(R.string.extra), titled) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            if (info.hasAudio) CheckBox(stringResource(R.string.remove_audio), options.removeAudio) { choose { copy(removeAudio = it) } }
            if (subtitles.isNotEmpty()) SubtitleMenu(subtitles, options.subtitles, titled) { choose { copy(subtitles = it) } }
        }
    }
}

@Composable
private fun Note(text: String) = DocoText(text, color = LocalDocoColors.current.dim, size = 11, lineHeight = 17.sp)

@Composable
private fun SubtitleMenu(choices: List<SubtitleChoice>, value: SubtitleChoice, long: Boolean, onSelect: (SubtitleChoice) -> Unit) {
    val c = LocalDocoColors.current
    val off = value == SubtitleChoice.OFF
    val name = stringResource(R.string.subtitles)
    val texts = choices.map {
        val text = when (it) {
            SubtitleChoice.OFF -> R.string.subtitles_off
            SubtitleChoice.TR -> R.string.subtitle_turkish
            SubtitleChoice.EN -> R.string.subtitle_english
            SubtitleChoice.TR_ELSE_EN -> R.string.subtitles_tr_en
        }
        it to stringResource(text)
    }
    Dropdown(texts, value, onSelect) { open ->
        Box(Modifier.heightIn(min = TOUCH).clickable(role = Role.DropdownList, onClick = open), Alignment.CenterStart) {
            val shown = if (off && !long) name else "$name: ${texts.first { it.first == value }.second}"
            DocoText("$shown ▾", color = if (off) c.muted else c.accentText, weight = if (off) FontWeight.Normal else FontWeight.Bold)
        }
    }
}

// ------------------------------------------------------------------ the items of a post

@Composable
private fun ItemGrid(info: MediaInfo, options: Options, choose: Change) {
    val possible = info.items.filter(options::canTake).map { it.index }
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        FlowRow(Modifier.fillMaxWidth(), Arrangement.spacedBy(16.dp), itemVerticalAlignment = Alignment.CenterVertically) {
            SectionTitle("${stringResource(R.string.items)} (${options.chosenItems(info).orEmpty().size}/${info.items.size})")
            LinkText(stringResource(R.string.items_all), 12) { choose { copy(skipped = skipped - possible.toSet()) } }
            LinkText(stringResource(R.string.items_none), 12) { choose { copy(skipped = skipped + possible) } }
        }
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val columns = ((maxWidth + 8.dp) / 100.dp).toInt().coerceAtLeast(2)
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                info.items.chunked(columns).forEach { row ->
                    Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp)) {
                        row.forEach { item ->
                            val can = options.canTake(item)
                            ItemTile(item, can && item.index !in options.skipped, can, Modifier.weight(1f)) { on ->
                                choose { copy(skipped = if (on) skipped - item.index else skipped + item.index) }
                            }
                        }
                        repeat(columns - row.size) { Box(Modifier.weight(1f)) }
                    }
                }
            }
        }
    }
}

@Composable
private fun ItemTile(item: PostItem, on: Boolean, possible: Boolean, modifier: Modifier, onChange: (Boolean) -> Unit) {
    val c = LocalDocoColors.current
    val kind = stringResource(if (item.isVideo) R.string.kind_video else R.string.photo)
    Column(
        modifier.toggleable(on, possible, role = Role.Checkbox, onValueChange = onChange).semantics { contentDescription = "$kind ${item.index}" }
            .border(1.dp, if (on) c.accentText else c.border).padding(6.dp),
        Arrangement.spacedBy(4.dp),
    ) {
        val number = item.index.toString().padStart(2, '0')
        DocoText("${if (on) "[x]" else "[ ]"} $number", Modifier.clearAndSetSemantics {}, if (on) c.accentText else c.dim, 11)
        Box(Modifier.fillMaxWidth().aspectRatio(1f).background(c.panel), Alignment.Center) {
            Thumbnail(item.thumbnail, Modifier.fillMaxSize()) { DocoText(if (item.isVideo) "▶" else "▦", color = c.dim, size = 16) }
        }
        DocoText(listOfNotNull(kind, item.duration?.let(::formatTime)).joinToString(" "), Modifier.clearAndSetSemantics {}, c.muted, 10)
    }
}

// ------------------------------------------------------------------ save place and button

@Composable
private fun DownloadFooter(info: MediaInfo, options: Options, layout: Layout, model: DownloadModel) {
    val context = LocalContext.current
    val ask = askingForNotifications(model)
    val items = options.chosenItems(info)
    val withQuality = options.audio || items == null || info.items.any { it.index in items && it.isVideo }
    val label = listOfNotNull(
        stringResource(R.string.nav_download), items?.let { pluralStringResource(R.plurals.items, it.size, it.size) },
        qualityLabel(context, options.toRequest(info)).takeIf { withQuality },
    ).joinToString(" · ")
    val button = @Composable { modifier: Modifier ->
        DocoButton("[ $label ]", modifier, primary = true, enabled = items == null || items.isNotEmpty()) {
            model.download()
            ask()
        }
    }
    val settings by model.settings.collectAsState()
    val place = saveNote(info, options, settings.realGifs)
    if (layout == Layout.NARROW) Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(10.dp)) {
        Note(place)
        button(Modifier.fillMaxWidth())
    } else Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
        Box(Modifier.weight(1f)) { Note(place) }
        button(Modifier.widthIn(min = layout.pick(0, 260, 300).dp))
    }
}

/** "→ Movies/Burock DoCo · biçim: uyumlu = H.264 · ~120 MB" */
@Composable
private fun saveNote(info: MediaInfo, options: Options, realGifs: Boolean): String {
    val context = LocalContext.current
    val best = options.best || options.mustBeBest(info)
    val quality = (if (best) info.best else info.compatible).find { it.tier == options.tier }?.takeIf { options.takesVideo(info) }
    val chosen = options.chosenItems(info)
    val kinds = if (options.audio) listOf(MediaKind.AUDIO)
    else info.items.filter { chosen == null || it.index in chosen }.map { if (it.isVideo && !(it.isGif && realGifs)) MediaKind.VIDEO else MediaKind.PHOTO }
        .distinct().ifEmpty { listOf(if (info.isGif && realGifs) MediaKind.PHOTO else MediaKind.VIDEO) }
    return listOfNotNull(
        "→ " + kinds.joinToString(" + ") { "${it.folder}/$SAVE_FOLDER" },
        stringResource(R.string.compatible_is).takeIf { quality != null && !best },
        quality?.size?.let { "~" + formatSize(context, it.toDouble()) },
        stringResource(R.string.will_convert).takeIf { quality?.needsConversion == true },
    ).joinToString(" · ")
}
