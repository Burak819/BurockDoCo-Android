package com.burock.doco.ui

import android.database.ContentObserver
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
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
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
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
fun animationsEnabled(): Boolean {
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

/** Filled when [primary], with an accent border when [accent]. */
@Composable
fun DocoButton(
    text: String, modifier: Modifier = Modifier, primary: Boolean = false, accent: Boolean = false, enabled: Boolean = true,
    onClick: () -> Unit,
) {
    val c = LocalDocoColors.current
    Box(
        modifier.heightIn(min = 52.dp)
            .then(if (primary && enabled) Modifier.background(c.accent) else Modifier.border(1.dp, if (accent) c.accentText else c.border2))
            .clickable(enabled, role = Role.Button, onClick = onClick).padding(horizontal = 8.dp, vertical = 6.dp),
        Alignment.Center,
    ) {
        if (primary) DocoText(text, color = if (enabled) c.onAccent else c.dim, size = 15, weight = FontWeight.ExtraBold, align = TextAlign.Center)
        else DocoText(text, color = if (accent) c.accentText else c.text, weight = if (accent) FontWeight.Bold else FontWeight.Normal, align = TextAlign.Center)
    }
}

/** 40 dp box as in the design, inside a 48 dp touch area. */
@Composable
fun SmallButton(text: String, accent: Boolean = false, onClick: () -> Unit) {
    val c = LocalDocoColors.current
    Box(Modifier.heightIn(min = TOUCH).widthIn(min = TOUCH).clickable(role = Role.Button, onClick = onClick).padding(vertical = 4.dp), Alignment.Center) {
        Box(
            Modifier.heightIn(min = 40.dp).border(1.dp, if (accent) c.accentText else c.border2).padding(horizontal = 10.dp, vertical = 4.dp),
            Alignment.Center,
        ) { DocoText(text, color = if (accent) c.accentText else c.text, size = 12, weight = if (accent) FontWeight.Bold else FontWeight.Normal) }
    }
}

/** Text that acts as a link: "‹ ayarlar", "[kapat]". */
@Composable
fun LinkText(text: String, size: Int = 13, muted: Boolean = false, onClick: () -> Unit) = Box(
    Modifier.heightIn(min = TOUCH).widthIn(min = TOUCH).clickable(role = Role.Button, onClick = onClick),
    Alignment.CenterStart,
) {
    val color = LocalDocoColors.current.let { if (muted) it.muted else it.accentText }
    BasicText(text, style = docoStyle(color, size).copy(textDecoration = TextDecoration.Underline))
}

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

/**
 * The room [letters] take: each is 0.6 of the font size wide. Android enlarges small text more than large text, so
 * only the size itself may be converted.
 */
@Composable
fun textWidth(letters: Int, size: Int) = with(LocalDensity.current) { size.sp.toDp() } * 0.61f * letters

/** (•) sistem ( ) koyu ( ) açık */
@Composable
fun <T> Choices(options: List<Pair<T, String>>, value: T, enabled: (T) -> Boolean = { true }, onSelect: (T) -> Unit) =
    FlowRow(Modifier.selectableGroup(), Arrangement.spacedBy(18.dp)) {
        options.forEach { (option, text) -> Choice(text, option == value, enabled(option)) { onSelect(option) } }
    }

/** The same in columns of equal width: fewer than three when the font is too large for them. */
@Composable
fun <T> ChoiceGrid(options: List<Pair<T, String>>, value: T, onSelect: (T) -> Unit) = BoxWithConstraints {
    // With "( ) " in front.
    val needed = textWidth((options.maxOfOrNull { it.second.length } ?: 0) + 4, 13) + 8.dp
    val columns = (maxWidth / needed).toInt().coerceIn(1, 3)
    Column(Modifier.selectableGroup()) {
        options.chunked(columns).forEach { row ->
            Row {
                row.forEach { (option, text) -> Choice(text, option == value, true, Modifier.weight(1f)) { onSelect(option) } }
                repeat(columns - row.size) { Box(Modifier.weight(1f)) }
            }
        }
    }
}

@Composable
private fun Choice(text: String, on: Boolean, enabled: Boolean, modifier: Modifier = Modifier, onSelect: () -> Unit) {
    val c = LocalDocoColors.current
    Box(
        modifier.heightIn(min = TOUCH).selectable(on, enabled, Role.RadioButton) { if (!on) onSelect() },
        Alignment.CenterStart,
    ) {
        DocoText(
            "${if (on) "(•)" else "( )"} $text", Modifier.clearAndSetSemantics { contentDescription = text },
            if (on) c.accentText else if (enabled) c.muted else c.border2, weight = if (on) FontWeight.Bold else FontWeight.Normal,
        )
    }
}

/** [x] sesi kaldır */
@Composable
fun CheckBox(text: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    val c = LocalDocoColors.current
    Box(Modifier.heightIn(min = TOUCH).toggleable(checked, role = Role.Checkbox, onValueChange = onChange), Alignment.CenterStart) {
        DocoText(
            "${if (checked) "[x]" else "[ ]"} $text", Modifier.clearAndSetSemantics { contentDescription = text },
            if (checked) c.accentText else c.muted, weight = if (checked) FontWeight.Bold else FontWeight.Normal,
        )
    }
}

/** Where an [OverlayPanel] stands. */
enum class Place { BOTTOM, RIGHT, CENTER }

/**
 * A panel over the screen; touching beside it closes it. [content] gets the size of the space around the panel.
 * With a [handle] it can also be pulled down to close it.
 */
@Composable
fun OverlayPanel(
    title: String, place: Place, onClose: () -> Unit, handle: Boolean = false, content: @Composable ColumnScope.(Dp, Dp) -> Unit,
) {
    val c = LocalDocoColors.current
    BoxWithConstraints(
        Modifier.fillMaxSize().background(c.bg.copy(alpha = 0.65f)).clickable(null, null, onClick = onClose),
        when (place) {
            Place.BOTTOM -> Alignment.BottomCenter
            Place.RIGHT -> Alignment.CenterEnd
            Place.CENTER -> Alignment.Center
        },
    ) {
        val width = maxWidth
        val height = maxHeight
        Column(
            when (place) {
                Place.BOTTOM -> Modifier.fillMaxWidth()
                Place.RIGHT -> Modifier.width(minOf(width, 320.dp * LocalDensity.current.fontScale.coerceAtLeast(1f))).fillMaxHeight()
                Place.CENTER -> Modifier.widthIn(max = 480.dp).fillMaxWidth()
            }
                // Touches on the panel must not reach the closing area behind it.
                .pointerInput(Unit) { detectTapGestures {} }
                .background(c.panel).then(if (place == Place.BOTTOM) Modifier else Modifier.border(1.dp, c.accentText)),
        ) {
            if (place == Place.BOTTOM) Box(Modifier.fillMaxWidth().height(1.dp).background(c.accentText))
            if (handle) Box(
                Modifier.fillMaxWidth().pointerInput(Unit) {
                    var down = 0f
                    detectVerticalDragGestures(onDragStart = { down = 0f }, onDragEnd = { if (down > 40.dp.toPx()) onClose() }) { _, by -> down += by }
                }.padding(top = 12.dp, bottom = 8.dp),
                Alignment.Center,
            ) { Box(Modifier.size(40.dp, 4.dp).background(c.border2)) }
            Row(Modifier.fillMaxWidth().padding(16.dp, 4.dp, 16.dp, 0.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
                DocoText(title, Modifier.weight(1f).semantics { heading() }, weight = FontWeight.ExtraBold)
                LinkText(stringResource(R.string.picker_close), 12, onClick = onClose)
            }
            Column(
                Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()).padding(16.dp, 8.dp, 16.dp, 16.dp),
                Arrangement.spacedBy(10.dp),
            ) { content(width, height) }
        }
    }
}

/** "dil                Türkçe ▾": the whole row opens the list. */
@Composable
fun <T> DropdownRow(label: String, options: List<Pair<T, String>>, value: T, onSelect: (T) -> Unit) = Column {
    Dropdown(options, value, onSelect) { open ->
        Row(
            Modifier.fillMaxWidth().heightIn(min = TOUCH).clickable(role = Role.DropdownList, onClick = open).padding(vertical = 4.dp),
            Arrangement.spacedBy(12.dp), Alignment.CenterVertically,
        ) {
            DocoText(label, Modifier.weight(1f), LocalDocoColors.current.muted)
            DocoText("${options.first { it.first == value }.second} ▾", align = TextAlign.End)
        }
    }
    Rule()
}

/** [anchor] opens the list of [options]. */
@Composable
fun <T> Dropdown(options: List<Pair<T, String>>, value: T, onSelect: (T) -> Unit, anchor: @Composable (open: () -> Unit) -> Unit) {
    val c = LocalDocoColors.current
    var open by remember { mutableStateOf(false) }
    Box {
        anchor { open = true }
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

/** "> ara": one line of text with a button that empties it. */
@Composable
fun SearchField(value: String, label: String, hint: String, modifier: Modifier = Modifier, onChange: (String) -> Unit) {
    val c = LocalDocoColors.current
    val focus = LocalFocusManager.current
    val clear = stringResource(R.string.search_clear)
    BasicTextField(
        value, onChange, modifier.semantics { contentDescription = label }, textStyle = docoStyle(c.text, 13), singleLine = true,
        cursorBrush = SolidColor(c.accentText), keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, imeAction = ImeAction.Search),
        keyboardActions = KeyboardActions { focus.clearFocus() },
    ) { field ->
        Row(Modifier.heightIn(min = TOUCH).border(1.dp, c.border2).padding(start = 14.dp), verticalAlignment = Alignment.CenterVertically) {
            DocoText(">", Modifier.padding(end = 10.dp).clearAndSetSemantics {}, c.accentText)
            Box(Modifier.weight(1f), Alignment.CenterStart) {
                if (value.isEmpty()) DocoText(hint, color = c.dim)
                field()
            }
            if (value.isNotEmpty()) Box(
                Modifier.size(TOUCH).semantics { contentDescription = clear }.clickable(role = Role.Button) { onChange("") }, Alignment.Center,
            ) { DocoText("×", Modifier.clearAndSetSemantics {}, c.accentText, 16) }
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
