package com.burock.doco.ui

import androidx.annotation.StringRes
import com.burock.doco.R
import com.burock.doco.data.ThemeId
import kotlin.math.floor
import kotlin.math.pow

// Kotlin twin of the desktop app's src/js/theme.js: four ready-made themes and a custom theme derived
// from a background and an accent color. ThemeTest compares both; change them together.

// ------------------------------------------------------------------ color math

fun normalizeHex(input: String?): String? {
    var s = input.orEmpty().trim().removePrefix("#")
    if (s.length == 3) s = s.map { "$it$it" }.joinToString("")
    return if (Regex("[0-9a-fA-F]{6}").matches(s)) "#${s.uppercase()}" else null
}

private fun rgb(hex: String) = listOf(1, 3, 5).map { hex.substring(it, it + 2).toInt(16).toDouble() }

/** a → b by t (0..1) */
fun mix(a: String, b: String, t: Double): String = rgb(a).zip(rgb(b)) { x, y ->
    floor((x + (y - x) * t).coerceIn(0.0, 255.0) + 0.5).toInt().toString(16).padStart(2, '0')
}.joinToString("", "#").uppercase()

fun luminance(hex: String): Double {
    val (r, g, b) = rgb(hex).map {
        val c = it / 255
        if (c <= 0.03928) c / 12.92 else ((c + 0.055) / 1.055).pow(2.4)
    }
    return 0.2126 * r + 0.7152 * g + 0.0722 * b
}

fun contrast(a: String, b: String): Double {
    val (l1, l2) = luminance(a) to luminance(b)
    return (maxOf(l1, l2) + 0.05) / (minOf(l1, l2) + 0.05)
}

private const val READABLE = 4.5
private const val ON_DARK = "#0B0A08"
private const val ON_LIGHT = "#FFFFFF"

/** The color that reads better on [color]. */
fun inkOn(color: String) = if (contrast(ON_DARK, color) >= contrast(ON_LIGHT, color)) ON_DARK else ON_LIGHT

/** The color itself if it is readable on every given background, otherwise its nearest readable shade. */
private fun readable(color: String, backgrounds: List<String>, dark: Boolean): String {
    var c = color
    for (i in 1..20) {
        if (backgrounds.all { contrast(c, it) >= READABLE }) break
        c = mix(color, if (dark) "#FFFFFF" else "#000000", i / 20.0)
    }
    return c
}

// ------------------------------------------------------------------ themes

data class ThemeBase(
    val dark: Boolean, val bg: String, val panel: String, val text: String, val muted: String, val dim: String,
    val border: String, val border2: String, val accent: String, val onAccent: String,
)

/** The tones of a theme from its background and accent, with the same relationships as Amber / Teleks. */
private fun derive(dark: Boolean, bg: String, accent: String, onAccent: String): ThemeBase {
    val text = if (dark) mix("#F2F2F2", accent, 0.1) else mix("#141414", accent, 0.06)
    fun tinted(t: Double) = mix(text, accent, if (dark) t else 0.0)
    val panel = if (dark) mix(bg, text, 0.045) else mix(bg, "#FFFFFF", 0.4)
    val on = listOf(bg, panel)
    return ThemeBase(
        dark, bg, panel, text,
        muted = readable(mix(tinted(0.1), bg, if (dark) 0.28 else 0.24), on, dark),
        dim = readable(mix(tinted(0.14), bg, if (dark) 0.45 else 0.35), on, dark),
        border = mix(bg, tinted(0.2), if (dark) 0.14 else 0.16),
        border2 = mix(bg, tinted(0.2), if (dark) 0.34 else 0.41),
        accent, onAccent,
    )
}

val READY_THEMES = mapOf(
    ThemeId.AMBER to ThemeBase(
        dark = true, bg = "#0B0A08", panel = "#15130E", text = "#F3E9D2", muted = "#B8A88A", dim = "#8C7E63",
        border = "#2A2419", border2 = "#5A4E36", accent = "#FFB000", onAccent = "#0B0A08",
    ),
    ThemeId.FOSFOR to derive(true, "#07110A", "#39FF88", "#07110A"),
    ThemeId.BUZ to derive(true, "#0A0F14", "#7DD3FC", "#0A0F14"),
    ThemeId.TELEKS to ThemeBase(
        dark = false, bg = "#F1ECDF", panel = "#F7F4EC", text = "#1C1A16", muted = "#4F483C", dim = "#655C4C",
        border = "#CFC6B2", border2 = "#9C917A", accent = "#B43C12", onAccent = "#FFFFFF",
    ),
)

/** Custom theme: light or dark from the background's luminance, the rest derived by small steps. */
fun customBase(background: String, accent: String): ThemeBase {
    val bg = normalizeHex(background) ?: "#0B0A08"
    val ac = normalizeHex(accent) ?: "#FFB000"
    return derive(contrast(bg, "#FFFFFF") >= contrast(bg, "#000000"), bg, ac, inkOn(ac))
}

enum class Problem(@StringRes val message: Int) {
    TEXT(R.string.problem_text), ON_ACCENT(R.string.problem_on_accent), ACCENT(R.string.problem_accent)
}

/**
 * "Yazılar okunaklı" check. Text on the background and text on the accent need 4.5:1;
 * the accent itself needs 3:1 against the background. Returns the first problem, null when readable.
 */
fun readabilityProblem(base: ThemeBase): Problem? = when {
    contrast(base.text, base.bg) < READABLE -> Problem.TEXT
    contrast(base.onAccent, base.accent) < READABLE -> Problem.ON_ACCENT
    contrast(base.accent, base.bg) < 3 -> Problem.ACCENT
    else -> null
}

/** Every color the screens may use. */
data class ThemeVars(
    val dark: Boolean, val bg: String, val panel: String, val text: String, val muted: String, val dim: String,
    val border: String, val border2: String, val accent: String, val accentText: String, val accentTextHover: String,
    val accentHover: String, val onAccent: String, val success: String, val danger: String,
)

fun themeVars(base: ThemeBase): ThemeVars {
    val dark = base.dark
    val on = listOf(base.bg, base.panel)
    // Much of the text is in the accent color: a custom accent too close to the background gets a readable shade there.
    val accentText = readable(base.accent, on, dark)
    val lightInk = base.onAccent == ON_LIGHT
    return ThemeVars(
        dark, base.bg, base.panel, base.text, base.muted, base.dim, base.border, base.border2, base.accent, accentText,
        accentTextHover = mix(accentText, if (dark) "#FFFFFF" else "#000000", if (dark) 0.35 else 0.24),
        accentHover = mix(base.accent, if (lightInk) "#000000" else "#FFFFFF", if (lightInk) 0.2 else 0.35),
        onAccent = base.onAccent,
        success = readable(if (dark) "#39FF88" else "#2F6B4F", on, dark),
        danger = readable(if (dark) "#FF7A5C" else "#B42318", on, dark),
    )
}

// ------------------------------------------------------------------ swatches

class Swatch(val hex: String, @StringRes val label: Int)

val BG_SWATCHES = listOf(
    Swatch("#0B0A08", R.string.swatch_black), Swatch("#07110A", R.string.swatch_dark_green),
    Swatch("#0A0F14", R.string.swatch_night_blue), Swatch("#17122B", R.string.swatch_dark_purple),
    Swatch("#F1ECDF", R.string.swatch_paper), Swatch("#F4F4F8", R.string.swatch_light_grey),
)
val ACCENT_SWATCHES = listOf(
    Swatch("#FFB000", R.string.swatch_amber), Swatch("#39FF88", R.string.swatch_phosphor_green),
    Swatch("#7DD3FC", R.string.swatch_ice_blue), Swatch("#FDBA74", R.string.swatch_peach),
    Swatch("#F9A8D4", R.string.swatch_pink), Swatch("#C4B5FD", R.string.swatch_lilac),
)
