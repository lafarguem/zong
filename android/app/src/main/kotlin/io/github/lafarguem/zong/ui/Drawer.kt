package io.github.lafarguem.zong.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.animate
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/** How far a drawer is open, in pixels: closed, at `rest`, or `full`, or anywhere between as it's dragged. */
@Stable private class Opening(private val scope: CoroutineScope) : NestedScrollConnection {
    var shown by mutableFloatStateOf(0f); private set
    var full by mutableFloatStateOf(0f)
    var rest by mutableFloatStateOf(0f)  // 0, or as tall as its strip
    var onOpened = {}  // it's on its way
    var onClosed = {}  // it's there
    private var moving: Job? = null
    private var target = 0f

    /** From 0, closed, to 1. */
    val share get() = if (full > rest) ((shown - rest) / (full - rest)).coerceIn(0f, 1f) else 0f

    fun to(where: Float, speed: Float = 0f) {
        if (where == target && moving?.isActive == true) return
        moving?.cancel()
        target = where
        moving = scope.launch {
            animate(shown, where, speed, quick()) { value, _ -> shown = value.coerceAtLeast(0f) }
            if (where == rest) onClosed()
        }
    }

    fun close() = to(rest)

    /** Follows the finger, as far as it can: how much of `down` it took. */
    fun drag(down: Float): Float {
        moving?.cancel()
        val before = shown
        shown = (shown - down).coerceIn(minOf(rest, shown), maxOf(full, shown))
        return before - shown
    }

    /** Goes where it was thrown. */
    fun leave(speed: Float) {
        val towards = shown - speed * 0.15f
        if (towards < (rest + full) / 2) return to(rest, -speed)
        to(full, -speed)
        onOpened()
    }

    // What's in it scrolls once it's all open, and it only closes once that's back at its start.
    override fun onPreScroll(available: Offset, source: NestedScrollSource) =
        if (available.y < 0 && shown < full && source == NestedScrollSource.UserInput) Offset(0f, drag(available.y)) else Offset.Zero

    override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource) =
        if (available.y > 0 && source == NestedScrollSource.UserInput) Offset(0f, drag(available.y)) else Offset.Zero

    override suspend fun onPreFling(available: Velocity): Velocity {
        if (shown == full && moving?.isActive != true) return Velocity.Zero
        leave(available.y)
        return available
    }
}

/** Comes up from the bottom, as far as what's in it takes, over the page, which is dimmed: `below` is what's under it, the icons. `foot` stays at its bottom
 * however far it's open. A swipe down, a tap on the page or going back closes it, and so does `open` turning false. With a `strip`, STRIP tall, that's what's
 * left of it once it's closed: dragged up, it opens again. */
@Composable fun Drawer(below: Dp, open: Boolean, onClosed: () -> Unit, foot: @Composable () -> Unit, strip: (@Composable () -> Unit)? = null, onOpened: () -> Unit = {},
                       content: @Composable () -> Unit) {
    val scope = rememberCoroutineScope()
    val opening = remember { Opening(scope) }
    opening.onOpened = onOpened
    opening.onClosed = onClosed
    val rest = if (strip == null) 0f else with(LocalDensity.current) { STRIP.toPx() }
    val closed by remember { derivedStateOf { opening.share == 0f } }
    val stripped by remember { derivedStateOf { opening.share < FADED } }
    val keyboard = WindowInsets.ime.asPaddingValues().calculateBottomPadding()
    val scroll = rememberScrollState()
    var long by remember { mutableIntStateOf(0) }  // what's in it, whole…
    var fixed by remember { mutableIntStateOf(0) }  // …with its handle, and its foot
    if (open) BackHandler(onBack = opening::close)  // made as it opens, it's before the page's under it
    if (open || !closed) Box(Modifier.fillMaxSize().drawBehind { drawRect(Color.Black, alpha = 0.6f * opening.share) }
        .clickable(null, null, onClickLabel = "Close", onClick = opening::close))
    BoxWithConstraints(Modifier.fillMaxSize().padding(top = CLEAR + 8.dp, bottom = if (open) maxOf(below, keyboard) else below).clipToBounds(), Alignment.BottomCenter) {
        val room = with(LocalDensity.current) { maxHeight.toPx() }
        val whole = if (long == 0 || fixed == 0) 0f else (long + fixed).toFloat()  // none until it's been laid out
        LaunchedEffect(open, whole, room, rest) {
            opening.rest = rest
            if (whole > 0) opening.full = minOf(room, whole)
            if (!open) opening.close() else if (whole > 0) opening.to(opening.full)
        }
        Box(Modifier.layout { panel, room ->
            // As tall as it's open; closing, it goes down as it is.
            val high = maxOf(opening.shown, opening.full).roundToInt().coerceIn(1, room.maxHeight)
            val placed = panel.measure(room.copy(minHeight = high, maxHeight = high))
            layout(placed.width, high) { placed.place(0, (opening.full - opening.shown).coerceAtLeast(0f).roundToInt()) }
        }.fillMaxWidth().clip(RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp)).background(colors.soft)
            .clickable(null, null) {}  // not what's under it
            .draggable(rememberDraggableState { opening.drag(it) }, Orientation.Vertical, onDragStopped = { opening.leave(it) }), propagateMinConstraints = true) {
            Column(Modifier.graphicsLayer { alpha = if (opening.rest == 0f) 1f else (opening.share / FADED).coerceAtMost(1f) }.then(if (strip != null && closed) Modifier.clearAndSetSemantics {} else Modifier)) {
                Box(Modifier.fillMaxWidth().height(HANDLE), Alignment.Center) { Box(Modifier.size(40.dp, 4.dp).clip(RoundedCornerShape(2.dp)).background(colors.dim)) }
                Box(Modifier.weight(1f).nestedScroll(opening).verticalScroll(scroll)) { Box(Modifier.onSizeChanged { long = it.height }) { content() } }
                val handle = with(LocalDensity.current) { HANDLE.roundToPx() }
                Box(Modifier.fillMaxWidth().onSizeChanged { fixed = it.height + handle }) { foot() }
            }
            if (strip != null && stripped) Box(Modifier.wrapContentHeight(Alignment.Top).graphicsLayer { alpha = 1 - opening.share / FADED }) { strip() }
        }
    }
}

private val HANDLE = 28.dp
private const val FADED = 0.3f  // how far open it is once its strip has become it
