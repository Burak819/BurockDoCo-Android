package com.burock.doco.ui

import android.database.ContentObserver
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties
import com.burock.doco.R
import kotlinx.coroutines.delay

/** Smallest size of anything that can be touched. */
val TOUCH = 48.dp

// ------------------------------------------------------------------ text

fun docoStyle(color: Color, size: Int, weight: FontWeight = FontWeight.Normal, lineHeight: TextUnit = TextUnit.Unspecified) =
    TextStyle(color = color, fontSize = size.sp, fontWeight = weight, fontFamily = JetBrainsMono, lineHeight = lineHeight)

@Composable
fun DocoText(
    text: String, modifier: Modifier = Modifier, color: Color = LocalDocoColors.current.text, size: Int = 13,
    weight: FontWeight = FontWeight.Normal, align: TextAlign = TextAlign.Start, lineHeight: TextUnit = TextUnit.Unspecified,
) = BasicText(text, modifier, docoStyle(color, size, weight, lineHeight).copy(textAlign = align))

/** One line that gives up some of its size before it would be cut off (narrow screen, very large font setting). */
@Composable
fun FittingText(text: String, modifier: Modifier, color: Color, size: Int, weight: FontWeight, align: TextAlign = TextAlign.Center) =
    BasicText(
        text, modifier, docoStyle(color, size, weight).copy(textAlign = align), maxLines = 1, softWrap = false,
        autoSize = fitting(size),
    )

private fun fitting(size: Int) = TextAutoSize.StepBased(minFontSize = 8.sp, maxFontSize = size.sp, stepSize = 0.5.sp)

@Composable
fun PageTitle(text: String, size: Int) = FittingText(
    text, Modifier.fillMaxWidth().semantics { heading() }, LocalDocoColors.current.text, size, FontWeight.ExtraBold, TextAlign.Start,
)

/** "-- görünüm --" */
@Composable
fun SectionTitle(text: String) =
    DocoText(stringResource(R.string.section, text), Modifier.semantics { heading() }, LocalDocoColors.current.dim, 12)

@Composable
fun Label(text: String) = DocoText(text, Modifier.padding(top = 6.dp), LocalDocoColors.current.dim, 12)

@Composable
fun Rule() = Box(Modifier.fillMaxWidth().height(1.dp).background(LocalDocoColors.current.border))

// ------------------------------------------------------------------ blinking cursor

/** False when animations are turned off on the phone; follows the setting while the app is open. */
@Composable
private fun animationsEnabled(): Boolean {
    val resolver = LocalContext.current.contentResolver
    fun read() = Settings.Global.getFloat(resolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) != 0f
    var enabled by remember { mutableStateOf(read()) }
    DisposableEffect(resolver) {
        val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
            override fun onChange(selfChange: Boolean) {
                enabled = read()
            }
        }
        resolver.registerContentObserver(Settings.Global.getUriFor(Settings.Global.ANIMATOR_DURATION_SCALE), false, observer)
        onDispose { resolver.unregisterContentObserver(observer) }
    }
    return enabled
}

/** BUROCK_DOCO█ and DOCO█: the cursor blinks hard, 1.06 s per round, in the accent color. */
@Composable
fun CursorTitle(
    text: String, size: Int, modifier: Modifier = Modifier,
    color: Color = LocalDocoColors.current.text, cursor: Color = LocalDocoColors.current.accent,
) {
    val blink = animationsEnabled()
    var visible by remember { mutableStateOf(true) }
    LaunchedEffect(blink) {
        visible = true
        while (blink) {
            delay(530)
            visible = !visible
        }
    }
    BasicText(
        buildAnnotatedString {
            append(text)
            // Always there, so nothing moves when it goes out.
            withStyle(SpanStyle(if (visible) cursor else Color.Transparent)) { append("█") }
        },
        modifier.clearAndSetSemantics {
            contentDescription = text.replace('_', ' ')
            heading()
        },
        docoStyle(color, size, FontWeight.ExtraBold), maxLines = 1, softWrap = false, autoSize = fitting(size),
    )
}

// ------------------------------------------------------------------ controls

@Composable
fun DocoButton(text: String, modifier: Modifier = Modifier, primary: Boolean = false, onClick: () -> Unit) {
    val c = LocalDocoColors.current
    Box(
        modifier.heightIn(min = 52.dp)
            .then(if (primary) Modifier.background(c.accent) else Modifier.border(1.dp, c.border2))
            .clickable(role = Role.Button, onClick = onClick).padding(horizontal = 8.dp, vertical = 6.dp),
        Alignment.Center,
    ) {
        if (primary) DocoText(text, color = c.onAccent, size = 15, weight = FontWeight.ExtraBold, align = TextAlign.Center)
        else DocoText(text, align = TextAlign.Center)
    }
}

/** Text that acts as a link: "‹ ayarlar", "[kapat]". */
@Composable
fun LinkText(text: String, size: Int = 13, onClick: () -> Unit) = Box(
    Modifier.heightIn(min = TOUCH).widthIn(min = TOUCH).clickable(role = Role.Button, onClick = onClick),
    Alignment.CenterStart,
) { BasicText(text, style = docoStyle(LocalDocoColors.current.accentText, size).copy(textDecoration = TextDecoration.Underline)) }

/** 40 dp box as in the design, inside a 48 dp touch area. */
@Composable
fun ThemeChip(text: String, selected: Boolean, onClick: () -> Unit) {
    val c = LocalDocoColors.current
    Box(
        Modifier.heightIn(min = TOUCH).widthIn(min = TOUCH).selectable(selected, role = Role.RadioButton, onClick = onClick)
            .padding(vertical = 4.dp),
        Alignment.Center,
    ) {
        Box(
            Modifier.heightIn(min = 40.dp).widthIn(min = TOUCH).border(1.dp, if (selected) c.accentText else c.border2)
                .padding(horizontal = 10.dp, vertical = 4.dp),
            Alignment.Center,
        ) {
            DocoText(text, color = if (selected) c.accentText else c.text, size = 12, weight = if (selected) FontWeight.Bold else FontWeight.Normal)
        }
    }
}

/** (•) sistem ( ) koyu ( ) açık */
@Composable
fun <T> Choices(options: List<Pair<T, String>>, value: T, onSelect: (T) -> Unit) {
    val c = LocalDocoColors.current
    FlowRow(Modifier.selectableGroup(), Arrangement.spacedBy(18.dp)) {
        options.forEach { (option, text) ->
            val on = option == value
            Box(
                Modifier.heightIn(min = TOUCH).selectable(on, role = Role.RadioButton) { if (!on) onSelect(option) },
                Alignment.CenterStart,
            ) {
                DocoText(
                    "${if (on) "(•)" else "( )"} $text", Modifier.clearAndSetSemantics { contentDescription = text },
                    if (on) c.accentText else c.muted, weight = if (on) FontWeight.Bold else FontWeight.Normal,
                )
            }
        }
    }
}

/** "dil                Türkçe ▾": the whole row opens the list. */
@Composable
fun <T> DropdownRow(label: String, options: List<Pair<T, String>>, value: T, onSelect: (T) -> Unit) {
    val c = LocalDocoColors.current
    var open by remember { mutableStateOf(false) }
    Column {
        Box {
            Row(
                Modifier.fillMaxWidth().heightIn(min = TOUCH).clickable(role = Role.DropdownList) { open = true }.padding(vertical = 4.dp),
                Arrangement.spacedBy(12.dp), Alignment.CenterVertically,
            ) {
                DocoText(label, Modifier.weight(1f), c.muted)
                DocoText("${options.first { it.first == value }.second} ▾", align = TextAlign.End)
            }
            if (open) Popup(BelowRight, { open = false }, PopupProperties(focusable = true)) {
                Column(
                    Modifier.width(IntrinsicSize.Max).background(c.panel).border(1.dp, c.border2)
                        .verticalScroll(rememberScrollState()).selectableGroup(),
                ) {
                    options.forEach { (option, text) ->
                        val on = option == value
                        Box(
                            Modifier.fillMaxWidth().heightIn(min = TOUCH).selectable(on, role = Role.RadioButton) {
                                open = false
                                if (!on) onSelect(option)
                            }.padding(horizontal = 16.dp),
                            Alignment.CenterStart,
                        ) {
                            DocoText(text, color = if (on) c.accentText else c.text, weight = if (on) FontWeight.Bold else FontWeight.Normal)
                        }
                    }
                }
            }
        }
        Rule()
    }
}

/** Under the row and aligned to its right edge; above it when there is no room below. */
private object BelowRight : PopupPositionProvider {
    override fun calculatePosition(anchorBounds: IntRect, windowSize: IntSize, layoutDirection: LayoutDirection, popupContentSize: IntSize): IntOffset {
        val below = anchorBounds.bottom + popupContentSize.height <= windowSize.height
        val y = if (below) anchorBounds.bottom else anchorBounds.top - popupContentSize.height
        return IntOffset((anchorBounds.right - popupContentSize.width).coerceAtLeast(0), y.coerceAtLeast(0))
    }
}

/**
 * HEX box with the desktop's rules: six valid digits apply at once, three digits when the box is left,
 * and anything unfinished goes back to [value].
 */
@Composable
fun HexField(value: String, label: String, modifier: Modifier = Modifier, onChange: (String) -> Unit) {
    val c = LocalDocoColors.current
    val focus = LocalFocusManager.current
    var text by remember(value) { mutableStateOf(value) }
    var focused by remember { mutableStateOf(false) }
    val invalid = focused && text.trim().length >= 4 && normalizeHex(text) == null
    BasicTextField(
        text,
        { input ->
            text = input.trim().take(7)
            val hex = normalizeHex(text)
            if (hex != null && hex != value && text.removePrefix("#").length == 6) onChange(hex)
        },
        modifier.fillMaxWidth().semantics { contentDescription = label }.onFocusChanged {
            if (focused && !it.isFocused) {
                val hex = normalizeHex(text)
                if (hex != null && hex != value) onChange(hex) else text = value
            }
            focused = it.isFocused
        },
        textStyle = docoStyle(c.text, 13),
        singleLine = true,
        cursorBrush = SolidColor(c.accentText),
        keyboardOptions = KeyboardOptions(KeyboardCapitalization.Characters, autoCorrectEnabled = false, imeAction = ImeAction.Done),
        keyboardActions = KeyboardActions { focus.clearFocus() },
    ) { field ->
        Row(
            Modifier.heightIn(min = TOUCH).border(1.dp, if (invalid) c.danger else if (focused) c.accentText else c.border2)
                .padding(horizontal = 12.dp),
            Arrangement.spacedBy(10.dp), Alignment.CenterVertically,
        ) {
            DocoText("HEX", color = c.dim)
            Box(Modifier.weight(1f)) { field() }
        }
    }
}

/** Next to each other when [two], otherwise one under the other. */
@Composable
fun TwoColumns(
    two: Boolean, gap: Dp, leftWeight: Float,
    left: @Composable ColumnScope.() -> Unit, right: @Composable ColumnScope.() -> Unit,
) {
    val spacing = Arrangement.spacedBy(16.dp)
    if (two) Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(gap)) {
        Column(Modifier.weight(leftWeight), spacing, content = left)
        Column(Modifier.weight(1f), spacing, content = right)
    } else Column(Modifier.fillMaxWidth(), spacing) {
        left()
        right()
    }
}
