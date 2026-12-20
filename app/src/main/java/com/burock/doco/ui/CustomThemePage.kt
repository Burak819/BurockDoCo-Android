package com.burock.doco.ui

import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.constrainWidth
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.offset
import androidx.compose.ui.unit.sp
import com.burock.doco.R
import com.burock.doco.data.CustomTheme

/** The two colors a custom theme is made of. */
enum class ColorRole(@StringRes val title: Int, @StringRes val hexLabel: Int, val swatches: List<Swatch>) {
    BACKGROUND(R.string.custom_background, R.string.hex_background, BG_SWATCHES),
    ACCENT(R.string.custom_accent, R.string.hex_accent, ACCENT_SWATCHES);

    fun of(theme: CustomTheme) = if (this == BACKGROUND) theme.background else theme.accent
    fun with(theme: CustomTheme, hex: String) = if (this == BACKGROUND) theme.copy(background = hex) else theme.copy(accent = hex)
}

@Composable
fun CustomThemePage(
    custom: CustomTheme, layout: Layout, back: () -> Unit, pick: (ColorRole) -> Unit, onChange: (CustomTheme) -> Unit,
) {
    val base = remember(custom) { customBase(custom.background, custom.accent) }
    val heading = @Composable {
        LinkText(stringResource(R.string.back_to_settings), onClick = back)
        PageTitle(stringResource(R.string.custom_title), 22)
    }
    if (layout == Layout.WIDE) heading()
    BoxWithConstraints {
        val two = layout != Layout.NARROW && maxWidth / LocalDensity.current.fontScale >= 440.dp
        TwoColumns(
            two, layout.pick(24, 24, 36).dp, layout.pick(1f, 0.85f, 1f),
            left = {
                if (layout != Layout.WIDE) heading()
                Preview(base, if (layout == Layout.WIDE) 1.35f else 1f)
                Readability(base)
                if (two) Note()
            },
        ) {
            ColorRole.entries.forEach { role ->
                ColorSection(role, role.of(custom), { pick(role) }) { onChange(role.with(custom, it)) }
            }
            if (!two) Note()
        }
    }
}

@Composable
private fun Note() =
    DocoText(stringResource(R.string.custom_note), color = LocalDocoColors.current.muted, size = 11, lineHeight = 18.sp)

/** "✓ yazılar okunaklı" or what is wrong; read aloud when it changes. */
@Composable
fun Readability(base: ThemeBase) {
    val c = LocalDocoColors.current
    val problem = remember(base) { readabilityProblem(base) }
    DocoText(
        if (problem == null) "✓ ${stringResource(R.string.readable)}" else "✗ ${stringResource(problem.message)}",
        Modifier.semantics { liveRegion = LiveRegionMode.Polite }, if (problem == null) c.success else c.danger, 12,
    )
}

/** A small İndir page in the custom colors. */
@Composable
private fun Preview(base: ThemeBase, scale: Float) {
    val c = remember(base) { DocoColors(themeVars(base)) }
    val label = stringResource(R.string.preview)
    fun Int.scaled() = (this * scale).toInt()
    Column(
        Modifier.fillMaxWidth().background(c.bg).border(1.dp, c.border2).padding((14 * scale).dp)
            .clearAndSetSemantics { contentDescription = label },
        Arrangement.spacedBy((10 * scale).dp),
    ) {
        DocoText("burock@doco:~/${stringResource(R.string.path_download)}$", color = c.muted, size = 10.scaled())
        CursorTitle("BUROCK_DOCO", 18.scaled(), color = c.text, cursor = c.accent)
        Box(Modifier.fillMaxWidth().border(1.dp, c.accent).padding((10 * scale).dp, (8 * scale).dp)) {
            Colored(">" to c.accentText, " ${stringResource(R.string.preview_hint)}" to c.muted, size = 11.scaled())
        }
        Colored("(•) 1080p FHD" to c.accentText, " ( ) 720p" to c.muted, size = 11.scaled())
        DocoText(
            stringResource(R.string.preview_button), Modifier.fillMaxWidth().background(c.accent).padding((8 * scale).dp),
            c.onAccent, 12.scaled(), FontWeight.ExtraBold, TextAlign.Center,
        )
    }
}

@Composable
private fun Colored(vararg parts: Pair<String, Color>, size: Int) = BasicText(
    buildAnnotatedString { parts.forEach { (text, color) -> withStyle(SpanStyle(color, fontWeight = if (text == ">") FontWeight.ExtraBold else null)) { append(text) } } },
    style = docoStyle(parts[0].second, size),
)

/** Six ready-made colors, [+] for the color picker and the HEX box. */
@Composable
private fun ColorSection(role: ColorRole, value: String, pick: () -> Unit, onChange: (String) -> Unit) =
    Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(6.dp)) {
        val c = LocalDocoColors.current
        SectionTitle(stringResource(role.title))
        BoxWithConstraints {
            // Each box has a touch area 8 dp larger than itself. The row sticks out by half of that on both
            // sides, so the boxes line up with the text and all seven fit on a 360 dp phone.
            val box = if (maxWidth >= 384.dp) 48.dp else 40.dp
            FlowRow(Modifier.outset(4.dp)) {
                role.swatches.forEach { swatch ->
                    val on = swatch.hex == value
                    val name = stringResource(swatch.label)
                    Box(
                        Modifier.size(box + 8.dp).selectable(on, role = Role.RadioButton) { onChange(swatch.hex) }
                            .semantics { contentDescription = name }.padding(4.dp).background(colorOf(swatch.hex))
                            .border(if (on) 3.dp else 1.dp, if (on) c.text else c.border2),
                    )
                }
                PlusBox(box, value.takeIf { v -> role.swatches.none { it.hex == v } }, pick)
            }
        }
        HexField(value, stringResource(role.hexLabel), onChange = onChange)
    }

/** [+]; shows [own] when the color in use is not one of the ready-made ones. */
@Composable
private fun PlusBox(box: Dp, own: String?, onClick: () -> Unit) {
    val c = LocalDocoColors.current
    val label = stringResource(R.string.pick)
    Box(
        Modifier.size(box + 8.dp).clickable(role = Role.Button, onClick = onClick).semantics { contentDescription = label }.padding(4.dp)
            .then(if (own == null) Modifier.dashedBorder(c.accentText) else Modifier.background(colorOf(own)).border(3.dp, c.text)),
        Alignment.Center,
    ) {
        Box(
            Modifier.size(12.dp).drawBehind {
                val ink = if (own == null) c.accentText else colorOf(inkOn(own))
                val line = 2.dp.toPx()
                drawRect(ink, Offset(0f, (size.height - line) / 2), Size(size.width, line))
                drawRect(ink, Offset((size.width - line) / 2, 0f), Size(line, size.height))
            },
        )
    }
}

private fun Modifier.dashedBorder(color: Color) = drawBehind {
    val line = 1.dp.toPx()
    val dash = PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 3.dp.toPx()))
    drawRect(color, Offset(line / 2, line / 2), Size(size.width - line, size.height - line), style = Stroke(line, pathEffect = dash))
}

/** Lets the content be [side] wider than its place on the left and on the right. */
private fun Modifier.outset(side: Dp) = layout { measurable, constraints ->
    val px = side.roundToPx()
    val placeable = measurable.measure(constraints.offset(horizontal = 2 * px))
    layout(constraints.constrainWidth(placeable.width - 2 * px), placeable.height) { placeable.place(-px, 0) }
}
