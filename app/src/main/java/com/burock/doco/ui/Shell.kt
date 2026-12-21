package com.burock.doco.ui

import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.annotation.StringRes
import androidx.appcompat.app.AppCompatDelegate
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.os.LocaleListCompat
import androidx.window.core.layout.WindowSizeClass
import androidx.window.core.layout.WindowSizeClass.Companion.HEIGHT_DP_MEDIUM_LOWER_BOUND
import androidx.window.core.layout.WindowSizeClass.Companion.WIDTH_DP_EXPANDED_LOWER_BOUND
import androidx.window.core.layout.WindowSizeClass.Companion.WIDTH_DP_MEDIUM_LOWER_BOUND
import androidx.window.core.layout.computeWindowSizeClass
import com.burock.doco.R
import com.burock.doco.engine.DownloadJob
import com.burock.doco.engine.Downloads
import com.burock.doco.engine.HistoryEntry
import com.burock.doco.engine.JobState
import kotlinx.coroutines.launch

// ------------------------------------------------------------------ the three layouts

enum class Layout {
    /** Tabs at the bottom. */
    NARROW,

    /** Tabs in a rail on the left. */
    MEDIUM,

    /** Prompt and tabs on top, centered content. */
    WIDE,
}

/**
 * From Android's window size classes. A phone on its side is often wider than 840 dp but very low;
 * it keeps the rail, which is the design for it (design-reference/landscape).
 */
fun layoutFor(width: Float, height: Float): Layout {
    val size = WindowSizeClass.BREAKPOINTS_V1.computeWindowSizeClass(width, height)
    return when {
        !size.isWidthAtLeastBreakpoint(WIDTH_DP_MEDIUM_LOWER_BOUND) -> Layout.NARROW
        size.isWidthAtLeastBreakpoint(WIDTH_DP_EXPANDED_LOWER_BOUND) &&
            size.isHeightAtLeastBreakpoint(HEIGHT_DP_MEDIUM_LOWER_BOUND) -> Layout.WIDE
        else -> Layout.MEDIUM
    }
}

fun <T> Layout.pick(narrow: T, medium: T, wide: T) = when (this) {
    Layout.NARROW -> narrow
    Layout.MEDIUM -> medium
    Layout.WIDE -> wide
}

// ------------------------------------------------------------------ pages

enum class Page(@StringRes val path: Int) {
    DOWNLOAD(R.string.path_download),
    HISTORY(R.string.path_history),
    TOOLS(R.string.path_tools),
    SETTINGS(R.string.path_settings),
    CUSTOM_THEME(R.string.path_custom_theme),
    LICENSES(R.string.path_licenses);

    /** Opened from the settings; "back" leads there. */
    val belowSettings get() = this == CUSTOM_THEME || this == LICENSES
}

enum class Tab(@StringRes val label: Int, val page: Page) {
    DOWNLOAD(R.string.nav_download, Page.DOWNLOAD),
    HISTORY(R.string.nav_history, Page.HISTORY),
    TOOLS(R.string.nav_tools, Page.TOOLS),
    SETTINGS(R.string.nav_settings, Page.SETTINGS),
}

private val Page.tab get() = if (belowSettings) Tab.SETTINGS else Tab.entries.first { it.page == this }

// ------------------------------------------------------------------ the app

@Composable
fun DocoApp(model: AppViewModel, download: DownloadModel, tools: ToolsModel) {
    val appearance by model.appearance.collectAsState()
    val systemDark = isSystemInDarkTheme()
    val active = appearance.activeTheme(systemDark)
    DocoTheme(remember(active, appearance.custom) { themeBase(active, appearance.custom) }) {
        val accent = LocalDocoColors.current.accent.toArgb()
        LaunchedEffect(accent) { Downloads.setNotificationColor(accent) }
        val window = LocalWindowInfo.current.containerDpSize
        val layout = layoutFor(window.width.value, window.height.value)
        val first by FirstStart.needed.collectAsState()
        if (first) return@DocoTheme FirstStartPages(layout, download)
        var page by rememberSaveable { mutableStateOf(Page.DOWNLOAD) }
        var deleting by rememberSaveable { mutableStateOf<Long?>(null) }
        var question by rememberSaveable { mutableStateOf<Question?>(null) }
        val context = LocalContext.current
        val scope = rememberCoroutineScope()
        var picking by rememberSaveable { mutableStateOf<ColorRole?>(null) }
        var queueOpen by rememberSaveable { mutableStateOf(false) }
        var helping by rememberSaveable { mutableStateOf(false) }
        val jobs by Downloads.queue.jobs.collectAsState()
        val seenAt by download.queueSeenAt.collectAsState()
        val link by download.link.collectAsState()
        val downloadSettings by download.settings.collectAsState()
        val pages = rememberSaveableStateHolder()

        fun cancelPicking() {
            model.cancelPreview()
            picking = null
        }

        fun open(next: Page) {
            cancelPicking()
            // Settings come back where they were left; the pages below them always open at their top.
            if (page.belowSettings) pages.removeState(page)
            page = next
            queueOpen = false
        }
        LaunchedEffect(Unit) {
            download.open.collect {
                helping = false
                open(Page.DOWNLOAD)
            }
        }
        LaunchedEffect(Unit) {
            tools.open.collect {
                helping = false
                open(Page.TOOLS)
            }
        }
        BackHandler(page != Page.DOWNLOAD) { open(if (page.belowSettings) Page.SETTINGS else Page.DOWNLOAD) }
        BackHandler(picking != null) { cancelPicking() }
        BackHandler(queueOpen) { queueOpen = false }
        BackHandler(helping) { helping = false }
        BackHandler(deleting != null) { deleting = null }
        BackHandler(question != null) { question = null }

        fun carryOut(answered: Question) {
            question = null
            when (answered) {
                Question.CLEAR_HISTORY -> scope.launch {
                    Downloads.history.clear()
                    Toast.makeText(context, R.string.dl_cleared, Toast.LENGTH_LONG).show()
                }
                Question.RESET -> {
                    model.reset()
                    download.reset()
                    Toast.makeText(context, R.string.reset_done, Toast.LENGTH_LONG).show()
                    // Last, because the screen is built anew if the language changes. Empty means the phone's own.
                    AppCompatDelegate.setApplicationLocales(LocaleListCompat.getEmptyLocaleList())
                }
            }
        }

        fun delete(entry: HistoryEntry, withFiles: Boolean) {
            deleting = null
            scope.launch {
                val done = Downloads.forget(entry, withFiles)
                val text = if (!done) R.string.hist_file_kept else if (withFiles) R.string.hist_file_deleted else R.string.hist_entry_deleted
                Toast.makeText(context, text, Toast.LENGTH_LONG).show()
            }
        }

        // Beside the page where there is room for both; next to the choices for a link there is none on a phone.
        val aside = page == Page.DOWNLOAD && when (layout) {
            Layout.NARROW -> false
            Layout.MEDIUM -> jobs.isNotEmpty() && link.isEmpty() && window.width >= (128 + 250).dp + 340.dp * fontScale()
            Layout.WIDE -> true
        }
        val queueVisible = aside || queueOpen
        val finished = jobs.count { it.state == JobState.DONE }
        LaunchedEffect(queueVisible, finished) { if (queueVisible) download.queueSeen() }
        val strip: (@Composable () -> Unit)? = if (queueVisible || picking != null || !hasNews(jobs, seenAt)) null else ({
            QueueStrip(jobs, seenAt) { if (layout == Layout.WIDE) open(Page.DOWNLOAD) else queueOpen = true }
        })

        Frame(
            layout, page, ::open, strip,
            aside = if (aside) ({ QueueAside(jobs, layout) { helping = true } }) else null,
        ) {
            Box(if (picking == null && !queueOpen && !helping && deleting == null && question == null) Modifier else Modifier.clearAndSetSemantics {}) {
                pages.SaveableStateProvider(page) {
                    when (page) {
                        Page.HISTORY -> HistoryPage(layout) { deleting = it.id }
                        Page.LICENSES -> LicensesPage(layout) { open(Page.SETTINGS) }
                        else -> PageFrame(
                            page, layout, withPrompt = page != Page.DOWNLOAD || !compact(layout, link),
                            footer = if (page == Page.DOWNLOAD) downloadFooter(download, layout) else null,
                        ) {
                            when (page) {
                                Page.TOOLS -> ToolsPage(tools, layout) { helping = true }
                                Page.SETTINGS -> SettingsPage(
                                    appearance, systemDark, layout, model::update, { open(Page.CUSTOM_THEME) },
                                    downloadSettings, download::change, { open(Page.LICENSES) }, { question = it },
                                ) {
                                    Downloads.startAppUpdate()
                                    open(Page.DOWNLOAD)
                                }
                                Page.CUSTOM_THEME -> CustomThemePage(
                                    appearance.custom, layout, back = { open(Page.SETTINGS) }, pick = { picking = it },
                                ) { custom -> model.update { copy(custom = custom) } }
                                else -> DownloadPage(download, layout)
                            }
                        }
                    }
                }
            }
            val centered = minOf(window.width, window.height) >= 600.dp
            if (queueOpen) OverlayPanel(
                queueTitle(jobs), if (layout == Layout.NARROW) Place.BOTTOM else Place.RIGHT, { queueOpen = false }, handle = layout == Layout.NARROW,
            ) { _, _ ->
                if (jobs.isEmpty()) QueueEmpty() else QueueList(jobs) { helping = true }
            }
            if (helping) BatteryHelp(centered) { helping = false }
            deleting?.let { id ->
                val entry = Downloads.history.entries.collectAsState().value?.find { it.id == id }
                if (entry != null) DeletePanel(entry, centered, { deleting = null }) { withFiles -> delete(entry, withFiles) }
            }
            question?.let { ConfirmPanel(it, centered, { question = null }) { carryOut(it) } }
            picking?.let { role ->
                ColorPicker(
                    role, appearance.custom, centered,
                    onPreview = model::preview, onCancel = ::cancelPicking,
                    onSelect = {
                        model.keepPreview()
                        picking = null
                    },
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Frame(
    layout: Layout, page: Page, open: (Page) -> Unit,
    strip: (@Composable () -> Unit)?, aside: (@Composable () -> Unit)?, content: @Composable () -> Unit,
) {
    val c = LocalDocoColors.current
    val safe = WindowInsets.safeDrawing
    val window = Modifier.fillMaxSize().background(c.bg)
    when (layout) {
        Layout.NARROW -> Column(window.imePadding()) {
            Box(Modifier.weight(1f).windowInsetsPadding(safe.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal))) { content() }
            // The keyboard takes their place.
            if (!WindowInsets.isImeVisible) {
                strip?.invoke()
                Rule()
                Row(Modifier.windowInsetsPadding(safe.only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal)).tabGroup()) {
                    Tab.entries.forEach { TabItem(it, page, open, Modifier.weight(1f), horizontal = 3, center = true) }
                }
            }
        }

        Layout.MEDIUM -> Row(window) {
            Column(
                Modifier.fillMaxHeight().windowInsetsPadding(safe.only(WindowInsetsSides.Start + WindowInsetsSides.Vertical))
                    .width(128.dp).verticalScroll(rememberScrollState()).tabGroup(),
            ) {
                CursorTitle("DOCO", 13, Modifier.padding(14.dp))
                Rule()
                Tab.entries.forEach {
                    TabItem(it, page, open, Modifier.fillMaxWidth(), horizontal = 14)
                    Rule()
                }
            }
            Box(Modifier.width(1.dp).fillMaxHeight().background(c.border))
            Row(Modifier.weight(1f).windowInsetsPadding(safe.only(WindowInsetsSides.End + WindowInsetsSides.Vertical))) {
                Column(Modifier.weight(1f)) {
                    Box(Modifier.weight(1f)) { content() }
                    if (!WindowInsets.isImeVisible) strip?.invoke()
                }
                aside?.invoke()
            }
        }

        Layout.WIDE -> Column(window.windowInsetsPadding(safe)) {
            Box(Modifier.fillMaxWidth().heightIn(min = 40.dp).padding(horizontal = 20.dp), Alignment.CenterStart) { Prompt(page, 13, true) }
            Rule()
            Row(Modifier.height(IntrinsicSize.Min).tabGroup()) {
                Tab.entries.forEach {
                    TabItem(it, page, open, Modifier, horizontal = 24, size = 14, minHeight = 52)
                    Box(Modifier.width(1.dp).fillMaxHeight().background(c.border))
                }
            }
            Rule()
            Row(Modifier.weight(1f).fillMaxWidth()) {
                Box(Modifier.weight(1f).fillMaxHeight()) { content() }
                aside?.invoke()
            }
            strip?.invoke()
        }
    }
}

/** The queue beside the page. */
@Composable
private fun QueueAside(jobs: List<DownloadJob>, layout: Layout, onHelp: () -> Unit) {
    val wide = layout == Layout.WIDE
    Box(Modifier.width(1.dp).fillMaxHeight().background(LocalDocoColors.current.border))
    Column(
        Modifier.width(if (wide) 320.dp else 250.dp).fillMaxHeight()
            .then(if (wide) Modifier.padding(22.dp, 48.dp, 22.dp, 20.dp) else Modifier.padding(14.dp, 10.dp)),
        Arrangement.spacedBy(if (wide) 14.dp else 4.dp),
    ) {
        DocoText(queueTitle(jobs), Modifier.semantics { heading() }, size = if (wide) 13 else 12, weight = FontWeight.ExtraBold)
        Box(Modifier.weight(1f).verticalScroll(rememberScrollState())) { if (jobs.isEmpty()) QueueEmpty() else QueueList(jobs, onHelp) }
        if (wide) LastDownload(12)
    }
}

@Composable
private fun QueueEmpty() = DocoText(stringResource(R.string.queue_empty), color = LocalDocoColors.current.muted, lineHeight = 21.sp)

@Composable
private fun Modifier.tabGroup(): Modifier {
    val label = stringResource(R.string.nav_main)
    return semantics { contentDescription = label }.selectableGroup()
}

@Composable
private fun TabItem(
    tab: Tab, page: Page, open: (Page) -> Unit, modifier: Modifier,
    horizontal: Int, center: Boolean = false, size: Int = 12, minHeight: Int = 56,
) {
    val c = LocalDocoColors.current
    val on = page.tab == tab
    Box(
        modifier.heightIn(min = minHeight.dp).background(if (on) c.accent else c.bg)
            .selectable(on, role = Role.Tab) { open(tab.page) }.padding(horizontal = horizontal.dp),
        if (center) Alignment.Center else Alignment.CenterStart,
    ) {
        FittingText(
            stringResource(tab.label), Modifier, if (on) c.onAccent else c.muted, size,
            if (on) FontWeight.ExtraBold else FontWeight.Bold,
        )
    }
}

/** burock@doco:~/ayarlar$, and on the download page "yt-dlp ✓" at the other end */
@Composable
private fun Prompt(page: Page, size: Int, withVersion: Boolean = false) = FlowRow(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
    DocoText("burock@doco:~/${stringResource(page.path)}$", color = LocalDocoColors.current.dim, size = size)
    if (page == Page.DOWNLOAD) YtDlpMark(size, withVersion)
}

/** A page of any length: only what is in sight is built. [content] starts with the page's title. */
@Composable
fun ListFrame(page: Page, layout: Layout, content: LazyListScope.() -> Unit) = Box(Modifier.fillMaxSize(), Alignment.TopCenter) {
    val sides = layout.pick(16, 18, 40).dp
    LazyColumn(
        Modifier.widthIn(max = if (layout == Layout.WIDE) 820.dp + sides * 2 else Dp.Infinity).fillMaxSize(), rememberLazyListState(),
        PaddingValues(sides, layout.pick(18, 14, 48).dp, sides, layout.pick(18, 14, 28).dp),
    ) {
        if (layout != Layout.WIDE) item { Box(Modifier.padding(bottom = layout.pick(16, 12, 20).dp)) { Prompt(page, 11) } }
        content()
    }
}

/** [footer] stays in sight below the scrolling [content]. */
@Composable
private fun PageFrame(
    page: Page, layout: Layout, withPrompt: Boolean, footer: (@Composable () -> Unit)?, content: @Composable ColumnScope.() -> Unit,
) = Column(Modifier.fillMaxSize()) {
    val sides = layout.pick(16, 18, 40).dp
    val width = Modifier.widthIn(max = 820.dp).fillMaxWidth()
    Box(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()), Alignment.TopCenter) {
        val bottom = if (footer == null) layout.pick(18, 14, 28) else 8
        Column(
            Modifier.padding(sides, layout.pick(18, 14, 48).dp, sides, bottom.dp).then(if (layout == Layout.WIDE) width else Modifier.fillMaxWidth()),
            Arrangement.spacedBy(layout.pick(16, 12, 20).dp),
        ) {
            if (layout != Layout.WIDE && withPrompt) Prompt(page, 11)
            content()
        }
    }
    if (footer != null) Box(Modifier.fillMaxWidth().padding(sides, 6.dp, sides, layout.pick(14, 10, 28).dp), Alignment.TopCenter) {
        Box(if (layout == Layout.WIDE) width else Modifier.fillMaxWidth()) { footer() }
    }
}
