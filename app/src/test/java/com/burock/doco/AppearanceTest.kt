package com.burock.doco

import com.burock.doco.data.Appearance
import com.burock.doco.data.Mode
import com.burock.doco.data.ThemeId
import org.junit.Assert.assertEquals
import org.junit.Test

class AppearanceTest {
    @Test
    fun systemModeFollowsThePhone() {
        val a = Appearance()
        assertEquals(ThemeId.AMBER, a.activeTheme(systemDark = true))
        assertEquals(ThemeId.TELEKS, a.activeTheme(systemDark = false))
        assertEquals(ThemeId.AMBER, a.copy(mode = Mode.DARK).activeTheme(systemDark = false))
        assertEquals(ThemeId.TELEKS, a.copy(mode = Mode.LIGHT).activeTheme(systemDark = true))
    }

    @Test
    fun choosingAThemeChangesOnlyTheSlotInUse() {
        val a = Appearance().withTheme(ThemeId.BUZ, systemDark = true)
        assertEquals(ThemeId.BUZ to ThemeId.TELEKS, a.darkTheme to a.lightTheme)
        val b = a.copy(mode = Mode.LIGHT).withTheme(ThemeId.CUSTOM, systemDark = true)
        assertEquals(ThemeId.BUZ to ThemeId.CUSTOM, b.darkTheme to b.lightTheme)
    }
}
