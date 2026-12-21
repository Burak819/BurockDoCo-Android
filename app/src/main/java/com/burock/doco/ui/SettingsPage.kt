package com.burock.doco.ui

import androidx.appcompat.app.AppCompatDelegate
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.os.LocaleListCompat
import com.burock.doco.R
import com.burock.doco.data.Appearance
import com.burock.doco.data.DownloadSettings
import com.burock.doco.data.Mode
import com.burock.doco.data.Orientation
import com.burock.doco.data.ThemeId

private val THEME_NAMES = listOf(
    ThemeId.AMBER to R.string.theme_amber, ThemeId.FOSFOR to R.string.theme_fosfor, ThemeId.BUZ to R.string.theme_buz,
    ThemeId.TELEKS to R.string.theme_teleks, ThemeId.CUSTOM to R.string.theme_custom,
)

@Composable
fun SettingsPage(
    appearance: Appearance, systemDark: Boolean, layout: Layout,
    update: (Appearance.() -> Appearance) -> Unit, openCustomTheme: () -> Unit,
    downloads: DownloadSettings, change: (DownloadSettings.() -> DownloadSettings) -> Unit, openLicenses: () -> Unit,
    ask: (Question) -> Unit, startUpdate: () -> Unit,
) {
    PageTitle(stringResource(R.string.nav_settings), layout.pick(22, 20, 30))
    BoxWithConstraints {
        // Counted in text widths: with a very large font two columns would be too narrow.
        val two = layout != Layout.NARROW && maxWidth / LocalDensity.current.fontScale >= 440.dp
        val gap = layout.pick(28, 28, 36).dp
        Column(verticalArrangement = Arrangement.spacedBy(layout.pick(16, 18, 22).dp)) {
            TwoColumns(two, gap, 1f, left = { AppearanceSection(appearance, systemDark, update, openCustomTheme) }) {
                DownloadSection(downloads, change) { ask(Question.CLEAR_HISTORY) }
            }
            TwoColumns(two, gap, 1f, left = { AccountSection() }) { BackgroundSection() }
            TwoColumns(two, gap, 1f, left = { UpdateSection(startUpdate) }) {
                LinkText(stringResource(R.string.reset_open)) { ask(Question.RESET) }
                AboutSection(openLicenses)
            }
        }
    }
}

@Composable
private fun AppearanceSection(
    a: Appearance, systemDark: Boolean, update: (Appearance.() -> Appearance) -> Unit, openCustomTheme: () -> Unit,
) = Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(4.dp)) {
    val active = a.activeTheme(systemDark)
    SectionTitle(stringResource(R.string.set_appearance))
    FlowRow(Modifier.padding(vertical = 2.dp).selectableGroup(), Arrangement.spacedBy(6.dp)) {
        THEME_NAMES.filter { it.first != ThemeId.CUSTOM }.forEach { (id, name) ->
            ThemeChip(stringResource(name), active == id) { update { withTheme(id, systemDark) } }
        }
        ThemeChip(stringResource(R.string.theme_custom_open), active == ThemeId.CUSTOM) {
            update { withTheme(ThemeId.CUSTOM, systemDark) }
            openCustomTheme()
        }
    }

    Label(stringResource(R.string.mode))
    Choices(
        listOf(
            Mode.SYSTEM to stringResource(R.string.mode_system), Mode.DARK to stringResource(R.string.mode_dark),
            Mode.LIGHT to stringResource(R.string.mode_light),
        ),
        a.mode,
    ) { update { copy(mode = it) } }
    if (a.mode == Mode.SYSTEM) {
        val names = THEME_NAMES.map { (id, name) -> id to stringResource(name) }
        DropdownRow(stringResource(R.string.when_dark), names, a.darkTheme) { update { copy(darkTheme = it) } }
        DropdownRow(stringResource(R.string.when_light), names, a.lightTheme) { update { copy(lightTheme = it) } }
    }

    Label(stringResource(R.string.orientation))
    Choices(
        listOf(
            Orientation.PORTRAIT to stringResource(R.string.orientation_portrait),
            Orientation.LANDSCAPE to stringResource(R.string.orientation_landscape),
            Orientation.AUTO to stringResource(R.string.orientation_auto),
        ),
        a.orientation,
    ) { update { copy(orientation = it) } }
    DocoText(stringResource(R.string.orientation_tablet), color = LocalDocoColors.current.dim, size = 11)

    // Turkish when the texts on screen are Turkish; any other phone language falls back to English.
    val language = if (LocalConfiguration.current.locales[0].language == "tr") "tr" else "en"
    DropdownRow(stringResource(R.string.language), listOf("tr" to "Türkçe", "en" to "English"), language) {
        AppCompatDelegate.setApplicationLocales(LocaleListCompat.forLanguageTags(it))
    }
}
