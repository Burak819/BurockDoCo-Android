package com.burock.doco.data

enum class ThemeId { AMBER, FOSFOR, BUZ, TELEKS, CUSTOM }

enum class Mode { SYSTEM, DARK, LIGHT }

enum class Orientation { PORTRAIT, LANDSCAPE, AUTO }

data class CustomTheme(val background: String = "#0B0A08", val accent: String = "#FFB000")

/** Same fields and defaults as the desktop's appearance settings, plus the screen orientation. */
data class Appearance(
    val mode: Mode = Mode.SYSTEM,
    val darkTheme: ThemeId = ThemeId.AMBER,
    val lightTheme: ThemeId = ThemeId.TELEKS,
    val custom: CustomTheme = CustomTheme(),
    val orientation: Orientation = Orientation.PORTRAIT,
) {
    private fun isDark(systemDark: Boolean) = when (mode) {
        Mode.SYSTEM -> systemDark
        Mode.DARK -> true
        Mode.LIGHT -> false
    }

    fun activeTheme(systemDark: Boolean) = if (isDark(systemDark)) darkTheme else lightTheme

    /** Puts [id] in the slot (dark or light) that is on screen now. */
    fun withTheme(id: ThemeId, systemDark: Boolean) =
        if (isDark(systemDark)) copy(darkTheme = id) else copy(lightTheme = id)
}
