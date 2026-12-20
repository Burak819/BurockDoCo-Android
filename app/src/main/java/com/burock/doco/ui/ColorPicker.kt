package com.burock.doco.ui

import android.graphics.Color.HSVToColor
import android.graphics.Color.colorToHSV
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.burock.doco.R
import com.burock.doco.data.CustomTheme

private fun hexOf(hue: Float, saturation: Float, value: Float) =
    "#%06X".format(HSVToColor(floatArrayOf(hue, saturation, value)) and 0xFFFFFF)

private fun hsvOf(hex: String) = FloatArray(3).also { colorToHSV(0xFF000000.toInt() or hex.drop(1).toInt(16), it) }

/**
 * The panel behind [+]: from the bottom on phones, in the middle on tablets. Every move is shown by the
 * whole app through [onPreview]; only [onSelect] keeps it.
 */
@Composable
fun ColorPicker(
    role: ColorRole, custom: CustomTheme, centered: Boolean,
    onPreview: (CustomTheme) -> Unit, onCancel: () -> Unit, onSelect: () -> Unit,
) {
    val c = LocalDocoColors.current
    val hex = role.of(custom)
    val start = remember { hsvOf(hex) }
    // Kept apart from the color itself: black and grey have no hue, and the hue bar must not jump there.
    var hue by rememberSaveable { mutableFloatStateOf(start[0]) }
    var saturation by rememberSaveable { mutableFloatStateOf(start[1]) }
    var value by rememberSaveable { mutableFloatStateOf(start[2]) }
    fun show() = onPreview(role.with(custom, hexOf(hue, saturation, value)))

    BoxWithConstraints(
        Modifier.fillMaxSize().background(c.bg.copy(alpha = 0.65f)).clickable(null, null, onClick = onCancel),
        if (centered) Alignment.Center else Alignment.BottomCenter,
    ) {
        val two = maxWidth >= 560.dp && !centered
        val fieldHeight = if (two || maxHeight < 620.dp) 150.dp else 200.dp
        Column(
            Modifier.then(if (centered) Modifier.widthIn(max = 480.dp) else Modifier).fillMaxWidth()
                // Touches on the panel must not reach the cancel area behind it.
                .pointerInput(Unit) { detectTapGestures {} }
                .background(c.panel).then(if (centered) Modifier.border(1.dp, c.accentText) else Modifier)
                .verticalScroll(rememberScrollState()),
        ) {
            if (!centered) Box(Modifier.fillMaxWidth().height(1.dp).background(c.accentText))
            Column(Modifier.padding(16.dp, 6.dp, 16.dp, 16.dp), Arrangement.spacedBy(10.dp)) {
                Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
                    DocoText(
                        stringResource(R.string.picker_title, stringResource(role.title)), Modifier.weight(1f).semantics { heading() },
                        weight = FontWeight.ExtraBold,
                    )
                    LinkText(stringResource(R.string.picker_close), 12, onCancel)
                }
                TwoColumns(two, 24.dp, 1f, left = {
                    ColorField(hue, saturation, value, Modifier.height(fieldHeight)) { s, v ->
                        saturation = s
                        value = v
                        show()
                    }
                    HueBar(hue) {
                        hue = it
                        show()
                    }
                }) {
                    Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
                        Box(Modifier.size(56.dp, TOUCH).background(colorOf(hex)).border(1.dp, c.border2))
                        HexField(hex, stringResource(role.hexLabel), Modifier.weight(1f)) { typed ->
                            val hsv = hsvOf(typed)
                            hue = hsv[0]
                            saturation = hsv[1]
                            value = hsv[2]
                            onPreview(role.with(custom, typed))
                        }
                    }
                    Readability(remember(custom) { customBase(custom.background, custom.accent) })
                    DocoText(stringResource(R.string.picker_note), color = c.muted, size = 11, lineHeight = 18.sp)
                    Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(10.dp)) {
                        DocoButton(stringResource(R.string.picker_cancel), Modifier.weight(1f), onClick = onCancel)
                        DocoButton(stringResource(R.string.picker_select), Modifier.weight(1f), primary = true, onClick = onSelect)
                    }
                }
            }
        }
    }
}

/** Saturation from left to right, brightness from bottom to top. */
@Composable
private fun ColorField(hue: Float, saturation: Float, value: Float, modifier: Modifier, onChange: (Float, Float) -> Unit) {
    val label = stringResource(R.string.picker_field)
    val pure = colorOf(hexOf(hue, 1f, 1f))
    Canvas(
        modifier.fillMaxWidth().semantics { contentDescription = label }.border(1.dp, LocalDocoColors.current.border2)
            .slide { x, y -> onChange(x, 1 - y) },
    ) {
        drawRect(Brush.horizontalGradient(listOf(Color.White, pure)))
        drawRect(Brush.verticalGradient(listOf(Color.Transparent, Color.Black)))
        val at = Offset(saturation * size.width, (1 - value) * size.height)
        drawCircle(Color.Black, 10.dp.toPx(), at, style = Stroke(1.dp.toPx()))
        drawCircle(Color.White, 8.5.dp.toPx(), at, style = Stroke(2.dp.toPx()))
    }
}

/** 28 dp bar inside a 48 dp touch area. */
@Composable
private fun HueBar(hue: Float, onChange: (Float) -> Unit) {
    val label = stringResource(R.string.picker_hue)
    val border = LocalDocoColors.current.border2
    Canvas(Modifier.fillMaxWidth().height(TOUCH).semantics { contentDescription = label }.slide { x, _ -> onChange(x * 360) }) {
        val top = Offset(0f, 10.dp.toPx())
        val bar = Size(size.width, 28.dp.toPx())
        drawRect(Brush.horizontalGradient((0..6).map { colorOf(hexOf(it * 60f, 1f, 1f)) }), top, bar)
        drawRect(border, top, bar, style = Stroke(1.dp.toPx()))
        val mark = Size(8.dp.toPx(), 36.dp.toPx())
        val at = Offset(hue / 360 * size.width - mark.width / 2, 6.dp.toPx())
        drawRect(Color.Black, at, mark, style = Stroke(4.dp.toPx()))
        drawRect(Color.White, at, mark, style = Stroke(2.dp.toPx()))
    }
}

/** Reports the finger's place (0..1 on both axes) from the first touch on, before any scrolling can take over. */
@Composable
private fun Modifier.slide(onMove: (Float, Float) -> Unit): Modifier {
    val move by rememberUpdatedState(onMove)
    return pointerInput(Unit) {
        fun report(at: Offset) = move((at.x / size.width).coerceIn(0f, 1f), (at.y / size.height).coerceIn(0f, 1f))
        awaitEachGesture {
            val down = awaitFirstDown()
            down.consume()
            report(down.position)
            while (true) {
                val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id }
                if (change == null || !change.pressed) break
                change.consume()
                report(change.position)
            }
        }
    }
}
