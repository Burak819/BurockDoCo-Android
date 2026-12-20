package com.burock.doco.ui

import com.burock.doco.data.ThemeId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** The expected values come from the desktop app's theme.js, see scripts/theme-golden.mjs. */
class ThemeTest {
    private class Row(val id: String, val background: String, val accent: String, val problem: String, val vars: Map<String, String>)

    private val rows = javaClass.getResource("/theme-golden.csv")!!.readText().trim().lines().map { it.trim().split(';') }.let { lines ->
        lines.drop(1).map { Row(it[0], it[1], it[2], it[3], lines[0].drop(4).zip(it.drop(4)).toMap()) }
    }

    private fun base(row: Row) =
        if (row.id == "custom") customBase(row.background, row.accent) else READY_THEMES.getValue(ThemeId.valueOf(row.id.uppercase()))

    @Test
    fun everyColorMatchesTheDesktop() {
        assertEquals(345, rows.size)
        rows.forEach { row ->
            val v = themeVars(base(row))
            val actual = mapOf(
                "--bg" to v.bg, "--panel" to v.panel, "--text" to v.text, "--muted" to v.muted, "--dim" to v.dim,
                "--border" to v.border, "--border-2" to v.border2, "--accent" to v.accent, "--accent-text" to v.accentText,
                "--accent-text-hover" to v.accentTextHover, "--accent-hover" to v.accentHover, "--on-accent" to v.onAccent,
                "--success" to v.success, "--danger" to v.danger, "color-scheme" to if (v.dark) "dark" else "light",
            )
            assertEquals("${row.id} ${row.background} ${row.accent}", row.vars, actual)
        }
    }

    @Test
    fun readabilityMatchesTheDesktop() = rows.forEach { row ->
        val actual = when (readabilityProblem(base(row))) {
            null -> ""
            Problem.TEXT -> "text"
            Problem.ON_ACCENT -> "onAccent"
            Problem.ACCENT -> "accent"
        }
        assertEquals("${row.id} ${row.background} ${row.accent}", row.problem, actual)
    }

    /** A few values written out, so a broken golden file cannot hide a broken theme. */
    @Test
    fun knownColors() {
        val amber = themeVars(READY_THEMES.getValue(ThemeId.AMBER))
        assertEquals(listOf("#0B0A08", "#FFB000", "#39FF88"), listOf(amber.bg, amber.accentText, amber.success))
        val purple = themeVars(customBase("#17122B", "#F9A8D4"))
        assertEquals(listOf("#211C34", "#B6A9B6", "#362F46"), listOf(purple.panel, purple.muted, purple.border))
        // A pale accent on a light background keeps its color, but text gets a readable shade of it.
        val pale = themeVars(customBase("#F4F4F8", "#C4B5FD"))
        assertEquals(listOf("#C4B5FD", "#6C648B"), listOf(pale.accent, pale.accentText))
        assertEquals(Problem.TEXT, readabilityProblem(customBase("#777777", "#7DD3FC")))
    }

    @Test
    fun normalizesHex() {
        assertEquals("#17122B", normalizeHex(" 17122b "))
        assertEquals("#AABBCC", normalizeHex("#abc"))
        listOf("", "#12", "#12345", "#GGGGGG", "##112233", null).forEach { assertNull(it, normalizeHex(it)) }
    }

    @Test
    fun swatchesMatchTheDesktop() {
        assertEquals(listOf("#0B0A08", "#07110A", "#0A0F14", "#17122B", "#F1ECDF", "#F4F4F8"), BG_SWATCHES.map { it.hex })
        assertEquals(listOf("#FFB000", "#39FF88", "#7DD3FC", "#FDBA74", "#F9A8D4", "#C4B5FD"), ACCENT_SWATCHES.map { it.hex })
    }
}
