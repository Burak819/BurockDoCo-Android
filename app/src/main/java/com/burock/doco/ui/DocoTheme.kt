package com.burock.doco.ui

import android.graphics.drawable.ColorDrawable
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.LocalActivity
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.IndicationNodeFactory
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.interaction.FocusInteraction
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.foundation.text.selection.LocalTextSelectionColors
import androidx.compose.foundation.text.selection.TextSelectionColors
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.node.DelegatableNode
import androidx.compose.ui.node.DrawModifierNode
import androidx.compose.ui.node.invalidateDraw
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import com.burock.doco.R
import com.burock.doco.data.CustomTheme
import com.burock.doco.data.ThemeId
import kotlinx.coroutines.launch

fun colorOf(hex: String) = Color(0xFF000000 or hex.drop(1).toLong(16))

/** [ThemeVars] as Compose colors. Screens take every color from here. */
class DocoColors(vars: ThemeVars) {
    val dark = vars.dark
    val bg = colorOf(vars.bg)
    val panel = colorOf(vars.panel)
    val text = colorOf(vars.text)
    val muted = colorOf(vars.muted)
    val dim = colorOf(vars.dim)
    val border = colorOf(vars.border)
    val border2 = colorOf(vars.border2)
    val accent = colorOf(vars.accent)
    val accentText = colorOf(vars.accentText)
    val onAccent = colorOf(vars.onAccent)
    val success = colorOf(vars.success)
    val danger = colorOf(vars.danger)
}

val LocalDocoColors = staticCompositionLocalOf<DocoColors> { error("DocoTheme is missing") }

val JetBrainsMono = FontFamily(
    Font(R.font.jetbrains_mono_regular, FontWeight.Normal),
    Font(R.font.jetbrains_mono_bold, FontWeight.Bold),
    Font(R.font.jetbrains_mono_extrabold, FontWeight.ExtraBold),
)

fun themeBase(id: ThemeId, custom: CustomTheme) = READY_THEMES[id] ?: customBase(custom.background, custom.accent)

@Composable
fun DocoTheme(base: ThemeBase, content: @Composable () -> Unit) {
    val colors = remember(base) { DocoColors(themeVars(base)) }
    val activity = LocalActivity.current as? ComponentActivity
    LaunchedEffect(activity, colors) {
        val clear = Color.Transparent.toArgb()
        val bars = if (colors.dark) SystemBarStyle.dark(clear) else SystemBarStyle.light(clear, clear)
        activity?.enableEdgeToEdge(bars, bars)
        // Seen for a moment while the window turns or the keyboard opens.
        activity?.window?.setBackgroundDrawable(ColorDrawable(colors.bg.toArgb()))
    }
    CompositionLocalProvider(
        LocalDocoColors provides colors,
        LocalIndication provides Highlight(colors.text.copy(alpha = 0.14f)),
        LocalTextSelectionColors provides TextSelectionColors(colors.accentText, colors.accentText.copy(alpha = 0.35f)),
        content = content,
    )
}

/** Lights up the pressed (or keyboard-focused) control; flat like the rest of the design. */
private data class Highlight(val color: Color) : IndicationNodeFactory {
    override fun create(interactionSource: InteractionSource): DelegatableNode = HighlightNode(interactionSource, color)
}

private class HighlightNode(private val source: InteractionSource, private val color: Color) : Modifier.Node(), DrawModifierNode {
    private var pressed = false
    private var focused = false

    override fun onAttach() {
        coroutineScope.launch {
            source.interactions.collect {
                when (it) {
                    is PressInteraction.Press -> pressed = true
                    is PressInteraction.Release, is PressInteraction.Cancel -> pressed = false
                    is FocusInteraction.Focus -> focused = true
                    is FocusInteraction.Unfocus -> focused = false
                }
                invalidateDraw()
            }
        }
    }

    override fun ContentDrawScope.draw() {
        drawContent()
        if (pressed || focused) drawRect(color)
    }
}
