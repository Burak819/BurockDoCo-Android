package com.burock.doco.ui

import androidx.activity.compose.BackHandler
import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.IntrinsicSize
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.window.core.layout.WindowSizeClass
import androidx.window.core.layout.WindowSizeClass.Companion.HEIGHT_DP_MEDIUM_LOWER_BOUND
import androidx.window.core.layout.WindowSizeClass.Companion.WIDTH_DP_EXPANDED_LOWER_BOUND
import androidx.window.core.layout.WindowSizeClass.Companion.WIDTH_DP_MEDIUM_LOWER_BOUND
import androidx.window.core.layout.computeWindowSizeClass
import com.burock.doco.R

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
}

enum class Tab(@StringRes val label: Int, val page: Page) {
    DOWNLOAD(R.string.nav_download, Page.DOWNLOAD),
    HISTORY(R.string.nav_history, Page.HISTORY),
    TOOLS(R.string.nav_tools, Page.TOOLS),
    SETTINGS(R.string.nav_settings, Page.SETTINGS),
}

private val Page.tab get() = if (this == Page.CUSTOM_THEME) Tab.SETTINGS else Tab.entries.first { it.page == this }

// ------------------------------------------------------------------ the app

@Composable
fun DocoApp(model: AppViewModel) {
    val appearance by model.appearance.collectAsState()
    val systemDark = isSystemInDarkTheme()
    val active = appearance.activeTheme(systemDark)
    DocoTheme(remember(active, appearance.custom) { themeBase(active, appearance.custom) }) {
        val window = LocalWindowInfo.current.containerDpSize
        val layout = layoutFor(window.width.value, window.height.value)
        var page by rememberSaveable { mutableStateOf(Page.DOWNLOAD) }
        var picking by rememberSaveable { mutableStateOf<ColorRole?>(null) }
        val pages = rememberSaveableStateHolder()

        fun cancelPicking() {
            model.cancelPreview()
            picking = null
        }

        fun open(next: Page) {
            cancelPicking()
            // Settings come back where they were left; the custom theme page always opens at its top.
            if (page == Page.CUSTOM_THEME) pages.removeState(page)
            page = next
        }
        BackHandler(page != Page.DOWNLOAD) { open(if (page == Page.CUSTOM_THEME) Page.SETTINGS else Page.DOWNLOAD) }
        BackHandler(picking != null) { cancelPicking() }

        Frame(layout, page, ::open) {
            Box(if (picking == null) Modifier else Modifier.clearAndSetSemantics {}) {
                pages.SaveableStateProvider(page) {
                    PageFrame(page, layout) {
                        when (page) {
                            Page.DOWNLOAD -> CursorTitle("BUROCK_DOCO", layout.pick(26, 24, 30))
                            Page.HISTORY, Page.TOOLS -> PageTitle(stringResource(page.tab.label), layout.pick(22, 20, 30))
                            Page.SETTINGS -> SettingsPage(appearance, systemDark, layout, model::update) { open(Page.CUSTOM_THEME) }
                            Page.CUSTOM_THEME -> CustomThemePage(
                                appearance.custom, layout, back = { open(Page.SETTINGS) }, pick = { picking = it },
                            ) { custom -> model.update { copy(custom = custom) } }
                        }
                    }
                }
            }
            picking?.let { role ->
                ColorPicker(
                    role, appearance.custom, centered = minOf(window.width, window.height) >= 600.dp,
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
private fun Frame(layout: Layout, page: Page, open: (Page) -> Unit, content: @Composable () -> Unit) {
    val c = LocalDocoColors.current
    val safe = WindowInsets.safeDrawing
    val window = Modifier.fillMaxSize().background(c.bg)
    when (layout) {
        Layout.NARROW -> Column(window.imePadding()) {
            Box(Modifier.weight(1f).windowInsetsPadding(safe.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal))) { content() }
            // The keyboard takes their place.
            if (!WindowInsets.isImeVisible) {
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
            Box(Modifier.weight(1f).windowInsetsPadding(safe.only(WindowInsetsSides.End + WindowInsetsSides.Vertical))) { content() }
        }

        Layout.WIDE -> Column(window.windowInsetsPadding(safe)) {
            Box(Modifier.fillMaxWidth().heightIn(min = 40.dp).padding(horizontal = 20.dp), Alignment.CenterStart) { Prompt(page, 13) }
            Rule()
            Row(Modifier.height(IntrinsicSize.Min).tabGroup()) {
                Tab.entries.forEach {
                    TabItem(it, page, open, Modifier, horizontal = 24, size = 14, minHeight = 52)
                    Box(Modifier.width(1.dp).fillMaxHeight().background(c.border))
                }
            }
            Rule()
            Box(Modifier.weight(1f).fillMaxWidth()) { content() }
        }
    }
}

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

/** burock@doco:~/ayarlar$ */
@Composable
private fun Prompt(page: Page, size: Int) =
    DocoText("burock@doco:~/${stringResource(page.path)}$", color = LocalDocoColors.current.dim, size = size)

@Composable
private fun PageFrame(page: Page, layout: Layout, content: @Composable ColumnScope.() -> Unit) =
    Box(Modifier.fillMaxSize().verticalScroll(rememberScrollState()), Alignment.TopCenter) {
        Column(
            layout.pick(
                Modifier.padding(16.dp, 18.dp),
                Modifier.padding(18.dp, 14.dp),
                Modifier.padding(40.dp, 48.dp, 40.dp, 28.dp).widthIn(max = 820.dp),
            ).fillMaxWidth(),
            Arrangement.spacedBy(layout.pick(16, 12, 20).dp),
        ) {
            if (layout != Layout.WIDE) Prompt(page, 11)
            content()
        }
    }
