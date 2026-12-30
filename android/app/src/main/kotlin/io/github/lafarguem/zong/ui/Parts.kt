package io.github.lafarguem.zong.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.FirstBaseline
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.dismiss
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.lerp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties
import io.github.lafarguem.zong.Zong
import io.github.lafarguem.zong.library.Undo
import io.github.lafarguem.zong.library.songsNamed
import io.github.lafarguem.zong.sound.Microphone
import io.github.lafarguem.zong.sound.Use
import java.io.IOException
import kotlin.math.abs
import kotlin.math.sign
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONException
import uniffi.zong_core.Named

val EDGE = 24.dp  // from the sides of the screen to what's on it
val CLEAR = 64.dp  // the top of the screen, where a finger may not be felt: what's on a page starts under it

/** Goes back, from the top left of a page that's within another. */
@Composable fun Back(modifier: Modifier = Modifier, onClick: () -> Unit) =
    Box(modifier.width(30.dp).wrapContentWidth(Alignment.Start, unbounded = true).offset(x = (-14).dp).size(44.dp).tap(onClick = onClick).semantics { contentDescription = "Back" }, Alignment.Center) { Icon(Icons.Back, colors.fg, 22.dp) }

/** Something to know, and what can be done about it, in a drawer. Whatever it's closed with, it goes back down. */
@Composable fun Notice(title: String, text: String, below: Dp, action: String? = null, act: () -> Unit = {}, asks: Boolean = false, onClosed: () -> Unit) {
    var open by remember { mutableStateOf(true) }
    Drawer(below, open, onClosed, {}) {
        Column(Modifier.fillMaxWidth().padding(horizontal = EDGE).padding(bottom = 28.dp), Arrangement.spacedBy(16.dp)) {
            Text(title, Type.title)
            Text(text, Type.body, colors.dim)
            if (action != null) Slab(action, Modifier.fillMaxWidth(), if (asks) colors.far else colors.fg) { if (open) { open = false; act() } }
            if (asks) Slab("Cancel", Modifier.fillMaxWidth(), colors.front) { open = false }
        }
    }
}

/** For who can't see it: how far along it is, and moves it. */
fun Modifier.adjustable(name: String, at: Float, to: (Float) -> Unit) = semantics {
    contentDescription = name
    progressBarRangeInfo = ProgressBarRangeInfo(at.coerceIn(0f, 1f), 0f..1f)
    setProgress { to(it.coerceIn(0f, 1f)); true }
}

/** A few words to pick one from. A line is under it, and slides there from the one before, as the bar over the icons does. */
@Composable fun <T> Segments(options: List<T>, picked: T, name: (T) -> String, modifier: Modifier = Modifier, onPick: (T) -> Unit) {
    val spans = remember(options) { mutableStateListOf(*Array(options.size) { 0f to 0f }) }  // where each starts, and how wide it is
    val marks = echoing(options.indexOf(picked))
    Row(modifier.fillMaxWidth().drawBehind {
        for ((at, color) in marks) {
            val from = at.value.toInt().coerceIn(options.indices)
            val (a, b) = spans[from] to spans[minOf(from + 1, options.lastIndex)]
            val share = at.value - from
            drawRect(color, Offset(lerp(a.first, b.first, share), center.y + 14.dp.toPx()), Size(lerp(a.second, b.second, share), 2.dp.toPx()))
        }
    }, Arrangement.spacedBy(20.dp, Alignment.End)) {
        for ((i, one) in options.withIndex()) Box(Modifier.alignBy(FirstBaseline).onPlaced { spans[i] = it.positionInParent().x to it.size.width.toFloat() }
            .heightIn(min = 44.dp).tap { onPick(one) }.semantics { selected = one == picked }, Alignment.Center) {
            Text(name(one), Type.small.copy(fontWeight = FontWeight(600)), lerp(colors.dim, colors.fg, (1 - abs(marks.last().first.value - i)).coerceIn(0f, 1f)))
        }
    }
}

/** Words to tap, underlined. */
@Composable fun Link(text: String, modifier: Modifier = Modifier, color: Color = colors.fg, enabled: Boolean = true, onClick: () -> Unit) {
    val line = colors.line
    Box(modifier.heightIn(min = 44.dp).tap(enabled, onClick), Alignment.CenterStart) {
        Text(text, Type.strong, if (enabled) color else colors.dim, Modifier.drawBehind {
            drawRect(line, Offset(0f, size.height + 3.dp.toPx()), Size(size.width, 1.5.dp.toPx()))
        })
    }
}

/** What deletes or removes something: every one of them is red, and does it at once, as it can be undone (Undo.kt). What can't be asks first (Notice). */
@Composable fun Destroy(name: String, act: () -> Unit) = Link(name, color = colors.far, onClick = act)

/** The same, for a take or an original, at the top of its drawer. */
@Composable fun Delete(delete: () -> Unit) = IconButton(Icons.Bin, "Delete", Modifier.size(46.dp, 56.dp), colors.far, onClick = delete)

/** Says what was just deleted, for as long as it can be brought back. Another comes in as the one before leaves. */
@Composable fun Undoing(undo: Undo, modifier: Modifier) {
    val said = remember { mutableStateListOf<Undo.Gone>() }  // the ones leaving, and the one that's there
    LaunchedEffect(undo.gone) { undo.gone?.let(said::add) }
    Box(modifier) {
        for (one in said) key(one) { Message(one.said, "Undo", undo.gone === one, undo::undo, onAway = { if (undo.gone === one) undo.settle() }, onLeft = { said -= one }) }
    }
}

/** Something said over the page for a while, and what can be done about it. It comes up from the bottom while it's `there`, then goes back, and it's swiped away to
 * either side. A tap beside `action` does nothing: it was probably meant for it. */
@Composable private fun Message(text: String, action: String, there: Boolean, act: () -> Unit, onAway: () -> Unit, onLeft: () -> Unit) {
    val scope = rememberCoroutineScope()
    val up = remember { Animatable(0f) }  // from 0, under the screen, to 1
    val aside = remember { Animatable(0f) }  // how far it's swiped: 1 is as wide as it is
    var wide by remember { mutableIntStateOf(1) }
    LaunchedEffect(there) {
        unhurried { up.animateTo(if (there) 1f else 0f, tween(if (there) 280 else 220)) }
        if (!there) onLeft()
    }
    Box(Modifier.fillMaxWidth().onSizeChanged { wide = it.width.coerceAtLeast(1) }.draggable(rememberDraggableState { moved -> scope.launch { aside.snapTo(aside.value + moved / wide) } },
        Orientation.Horizontal, there, onDragStopped = { speed ->
            val thrown = aside.value + speed / wide * 0.15f
            scope.launch {
                if (abs(thrown) < 0.35f) aside.animateTo(0f, quick(), speed / wide) else { aside.animateTo(sign(thrown), quick(), speed / wide); onAway() }
            }
        }).graphicsLayer {
            translationX = aside.value * size.width
            translationY = (1 - up.value) * size.height
            alpha = up.value * (1 - abs(aside.value)).coerceIn(0f, 1f)
        }.semantics { dismiss { onAway(); true } }) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp).clip(RoundedCornerShape(12.dp)).background(colors.fg).clickable(null, null) {}.padding(start = 18.dp, end = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(text, Type.strong, colors.bg, Modifier.weight(1f).semantics { liveRegion = LiveRegionMode.Polite }, lines = 1)
            Box(Modifier.heightIn(min = 52.dp).tap(there, onClick = act).padding(horizontal = 12.dp), Alignment.Center) { Text(action, Type.strong, colors.echo2) }
        }
    }
}

/** What crosses the screen, or comes to say something, takes its time even where Android's animations are set to go faster: in half of it there are so few frames
 * that it jumps from one to the next, or isn't seen coming. Where they're off, it's off too. */
suspend fun unhurried(animate: suspend () -> Unit) {
    val scale = currentCoroutineContext()[MotionDurationScale]?.scaleFactor ?: 1f
    if (scale == 0f || scale >= 1f) animate() else withContext(object : MotionDurationScale { override val scaleFactor = 1f }) { animate() }
}

/** A drawing to tap: `name` says what it does to who can't see it. */
@Composable fun IconButton(icon: Drawing, name: String, modifier: Modifier = Modifier, color: Color = colors.fg, size: Dp = 24.dp, onClick: () -> Unit) =
    Box(modifier.size(44.dp).tap(onClick = onClick).semantics { contentDescription = name }, Alignment.Center) { Icon(icon, color, size) }

/** On a page whose song or take couldn't be opened: `what` it is, `why` if that's known, and to try again. */
@Composable fun ColumnScope.CouldntOpen(what: String, why: String? = null, onAgain: () -> Unit) {
    Column(Modifier.weight(1f).fillMaxWidth().padding(EDGE), Arrangement.spacedBy(8.dp, Alignment.CenterVertically)) {
        Text("Couldn't open the $what.", Type.title, colors.dim)
        if (why != null) Text(why, Type.body, colors.dim)
    }
    Slab("Try again", Modifier.fillMaxWidth().padding(horizontal = EDGE, vertical = 12.dp), onClick = onAgain)
}

/** One of the things that are set, on a line: its name, what it is, and what can be done about it. `wrong`: it isn't as it should be. */
@Composable fun Setting(name: String, value: String, wrong: Boolean = false, action: @Composable () -> Unit = {}) {
    val line = colors.line
    Row(Modifier.fillMaxWidth().drawBehind { drawRect(line, Offset(0f, size.height - 1), Size(size.width, 1f)) }.heightIn(min = 72.dp).padding(vertical = 14.dp), Arrangement.spacedBy(20.dp), Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) { Text(name, Type.strong); Text(value, Type.small, if (wrong) colors.far else colors.dim, lines = 2) }
        action()
    }
}

/** A button. What makes sound is on `colors.hot`. */
@Composable fun Slab(text: String, modifier: Modifier = Modifier, back: Color = colors.fg, enabled: Boolean = true, icon: Drawing? = null, onClick: () -> Unit) {
    val color = (when (back) { colors.fg, colors.far -> colors.bg; colors.hot -> colors.ink; else -> colors.fg }).copy(alpha = if (enabled) 1f else 0.35f)
    Row(modifier.heightIn(min = 60.dp).tap(enabled, onClick).clip(RoundedCornerShape(12.dp)).background(back), Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally), Alignment.CenterVertically) {
        icon?.let { Icon(it, color, 20.dp) }
        Text(text, Type.strong, color)
    }
}

/** A name, and what's set at the end of its line. */
@Composable fun Choice(name: String, what: @Composable () -> Unit) = Row(Modifier.fillMaxWidth().heightIn(min = 56.dp), Arrangement.spacedBy(20.dp), Alignment.CenterVertically) {
    Text(name, Type.body, colors.dim)
    Box(Modifier.weight(1f), Alignment.CenterEnd) { what() }
}

/** The button that records, three steps of red behind it on the left: they're part of it, so they fade with it under the finger. */
@Composable fun RecordButton(step: Dp, radius: Dp, modifier: Modifier, enabled: Boolean = true, onClick: () -> Unit, content: @Composable () -> Unit) {
    val colors = colors
    Box(modifier.tap(enabled, onClick).semantics { contentDescription = "Record" }.drawBehind {
        val whole = Size(size.width - 3 * step.toPx(), size.height)
        for ((n, color) in listOf(colors.echo3, colors.echo2, colors.hot, colors.fg).withIndex())
            drawRoundRect(color, Offset(n * step.toPx(), 0f), whole, CornerRadius(radius.toPx()))
    }.padding(start = step * 3), Alignment.Center) { content() }
}

@Composable fun Loading(modifier: Modifier, color: Color = colors.soft) = Box(modifier.clip(RoundedCornerShape(10.dp)).background(color))

@Composable fun Progress(share: Float, modifier: Modifier = Modifier) {
    val shown by animateFloatAsState(share, tween(600, easing = LinearEasing), label = "progress")
    val (track, fill) = colors.line to colors.hot
    Canvas(modifier.fillMaxWidth().height(3.dp)) { drawRect(track); drawRect(fill, size = Size(size.width * shown, size.height)) }
}

@Composable fun Field(value: String, hint: String, onDone: () -> Unit = {}, name: String = hint, onChange: (String) -> Unit) {
    val line = colors.line
    BasicTextField(value, onChange, Modifier.fillMaxWidth().semantics { contentDescription = name }, textStyle = Type.body.copy(color = colors.fg), singleLine = true,
        cursorBrush = SolidColor(colors.hot), keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done), keyboardActions = KeyboardActions { onDone() }) { field ->
        Box(Modifier.height(52.dp).drawBehind { drawRect(line, Offset(0f, size.height - 1.5.dp.toPx()), Size(size.width, 1.5.dp.toPx())) }, Alignment.CenterStart) {
            if (value.isEmpty()) Text(hint, color = colors.dim)
            field()
        }
    }
}

/** The same, for what takes many lines. */
@Composable fun Writing(value: String, name: String, onChange: (String) -> Unit) {
    val line = colors.line
    BasicTextField(value, onChange, Modifier.fillMaxWidth().semantics { contentDescription = name }, textStyle = Type.body.copy(color = colors.fg), cursorBrush = SolidColor(colors.hot),
        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences)) { field ->
        Box(Modifier.heightIn(min = 200.dp).border(1.5.dp, line, RoundedCornerShape(12.dp)).padding(14.dp)) { field() }
    }
}

/** Under a field for a song's name, the songs it may be as it's `typed`: those there are of that name, by LRCLIB. With `yours`, your own come first, without an artist. */
@Composable fun Suggested(app: Zong, typed: String, yours: Boolean = false, onPick: (Named) -> Unit) {
    var found by remember { mutableStateOf(emptyList<Named>()) }
    LaunchedEffect(typed) {
        if (typed.trim().length < 2) { found = emptyList(); return@LaunchedEffect }
        delay(PAUSE)
        try { found = withContext(Dispatchers.IO) { songsNamed(typed.trim()) } } catch (_: IOException) {} catch (_: JSONException) {}  // it's only a help
    }
    val mine = if (yours && typed.trim().length >= 2) app.songs.all.filter { it.title.contains(typed.trim(), ignoreCase = true) }.take(3).map { Named(it.title, "") } else emptyList()
    for (song in mine + found) Row(Modifier.fillMaxWidth().heightIn(min = 44.dp).tap { onPick(song) }, Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
        Text(song.title, Type.strong, modifier = Modifier.weight(1f, fill = false), lines = 1)
        Text(song.artist.ifEmpty { "yours" }, Type.small, colors.dim, Modifier.widthIn(max = 150.dp), lines = 1)
    }
}

private const val PAUSE = 250L  // how long after the last letter they're looked for, in ms

/** What's picked, to tap for the others. It opens `up`, or down. */
@Composable fun <T> Menu(options: List<T>, picked: T, name: (T) -> String, modifier: Modifier = Modifier, up: Boolean = false, enabled: Boolean = true, atEnd: Boolean = false, onPick: (T) -> Unit) {
    var open by remember { mutableStateOf(false) }
    val choice = enabled && options.size > 1
    Box(modifier) {
        Row(Modifier.fillMaxWidth().heightIn(min = 44.dp).tap(choice) { open = true }, Arrangement.spacedBy(8.dp, if (atEnd) Alignment.End else Alignment.Start), Alignment.CenterVertically) {
            Text(name(picked), Type.strong, if (enabled) colors.fg else colors.dim, Modifier.weight(1f, fill = false), lines = 1)
            if (choice) Icon(Icons.Chevron, colors.dim, 14.dp)
        }
        if (open) Options(up, atEnd, { open = false }, if (up) options.size - 1 - options.indexOf(picked) else options.indexOf(picked)) {
            for (option in if (up) options.reversed() else options) Option(name(option), option == picked) { open = false; onPick(option) }
        }
    }
}

/** Words to tap for what can be done, each by its name. */
@Composable fun Actions(text: String, enabled: Boolean, vararg actions: Pair<String, () -> Unit>) {
    var open by remember { mutableStateOf(false) }
    Box {
        Link(text, enabled = enabled) { open = true }
        if (open) Options(up = true, atEnd = true, { open = false }) { for ((name, act) in actions) Option(name) { open = false; act() } }
    }
}

@Composable private fun Options(up: Boolean, atEnd: Boolean, onClose: () -> Unit, picked: Int = 0, options: @Composable () -> Unit) =
    Popup(remember(up, atEnd) { Beside(up, atEnd) }, onClose, PopupProperties(focusable = true)) {
        Column(Modifier.shadow(16.dp, RoundedCornerShape(12.dp)).background(colors.front).heightIn(max = OPTION * 6.5f)
            .verticalScroll(rememberScrollState(with(LocalDensity.current) { (OPTION * (picked - 2)).roundToPx() }.coerceAtLeast(0))).padding(vertical = 8.dp).widthIn(210.dp, 320.dp).width(IntrinsicSize.Max)) { options() }
    }

/** Over what's tapped (`up`) or under it, whichever way there's room. It's no larger than it looks: a tap beside it closes it. */
private class Beside(private val up: Boolean, private val atEnd: Boolean) : PopupPositionProvider {
    override fun calculatePosition(anchorBounds: IntRect, windowSize: IntSize, layoutDirection: LayoutDirection, popupContentSize: IntSize): IntOffset {
        val (over, under) = anchorBounds.top - popupContentSize.height to anchorBounds.bottom
        val y = if (up && over >= 0 || under + popupContentSize.height > windowSize.height) over else under
        val x = if (atEnd) anchorBounds.right - popupContentSize.width else anchorBounds.left
        return IntOffset(x.coerceIn(0, maxOf(0, windowSize.width - popupContentSize.width)), maxOf(0, y))
    }
}

/** `picked`: whether it's the one that is, where one of them is. */
@Composable private fun Option(name: String, picked: Boolean? = null, onClick: () -> Unit) =
    Row(Modifier.fillMaxWidth().height(OPTION).tap(onClick = onClick).padding(start = if (picked == null) 24.dp else 14.dp, end = 24.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
        if (picked != null) Box(Modifier.size(7.dp).background(if (picked) colors.hot else Color.Transparent, CircleShape))
        Text(name, Type.strong, lines = 1)
    }

private val OPTION = 48.dp  // how tall each is: some more than six are shown at once

@Composable fun Microphones(microphone: Microphone, use: Use, modifier: Modifier = Modifier, up: Boolean = false, enabled: Boolean = true, atEnd: Boolean = false) =
    Menu(microphone.inputs, microphone.input(use), { it.name }, modifier, up, enabled, atEnd) { microphone.choose(use, it) }

@Composable fun Slider(value: Float, name: String, modifier: Modifier = Modifier, onChange: (Float) -> Unit) {
    val (track, fill) = colors.line to colors.hot
    val change by rememberUpdatedState(onChange)
    Canvas(modifier.height(44.dp).adjustable(name, value, change)
        .pointerInput(Unit) { detectTapGestures { change((it.x / size.width).coerceIn(0f, 1f)) } }
        .pointerInput(Unit) { detectHorizontalDragGestures { event, _ -> event.consume(); change((event.position.x / size.width).coerceIn(0f, 1f)) } }) {
        val (thick, knob) = 4.dp.toPx() to 9.dp.toPx()
        val at = knob + (size.width - 2 * knob) * value
        fun bar(color: Color, to: Float) = drawRoundRect(color, Offset(0f, center.y - thick / 2), Size(to, thick), CornerRadius(thick))
        bar(track, size.width)
        bar(fill, at)
        drawCircle(fill, knob, Offset(at, center.y))
    }
}
