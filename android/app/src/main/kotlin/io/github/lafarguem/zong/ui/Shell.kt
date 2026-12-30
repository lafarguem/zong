package io.github.lafarguem.zong.ui

import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.withFrameNanos
import io.github.lafarguem.zong.sound.Recording
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.ui.geometry.Rect
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.State
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import io.github.lafarguem.zong.Zong
import io.github.lafarguem.zong.library.Filed
import io.github.lafarguem.zong.library.Kind
import io.github.lafarguem.zong.library.State as Stage
import io.github.lafarguem.zong.sound.Hearing
import io.github.lafarguem.zong.sound.Replaying
import kotlinx.coroutines.launch
import android.Manifest

enum class Tab(val icon: Drawing) { Record(Icons.Record), Library(Icons.Library), Tune(Icons.Tune), Settings(Icons.Settings) }

/** A take, shown in a drawer over any page: one of the Mac's library, or one still on this phone. */
sealed interface Shown {
    data class Filed(val song: String, val file: String) : Shown
    data class Here(val id: String) : Shown
}

/** The original of a song being set or changed, in a drawer: of a new song if it has no `title`. */
data class Adding(val title: String?)

/** What's opened from Settings: the Mac's code to scan, or the licenses. */
enum class Within { Code, Licenses }

/** Where you are. */
@Stable class Places {
    var tab by mutableStateOf(Tab.Record)
    var song by mutableStateOf<String?>(null)  // the one open in the Library
    var kind by mutableStateOf(Kind.All)  // …and its takes on the graph
    var singing by mutableStateOf(false)  // …along to it: see SingPage
    var replaying by mutableStateOf<Filed?>(null)  // the take replayed, over any page of the Library
    var sound by mutableStateOf(false)  // how singing along to it sounds, in a drawer
    var within by mutableStateOf<Within?>(null)  // in Settings
    var adjusting by mutableStateOf<Adjusting?>(null)  // …one of them, in a drawer
    var unpairing by mutableStateOf(false)  // it's asked whether to
    var take by mutableStateOf<Shown?>(null)
    var original by mutableStateOf<Adding?>(null)
    var editing by mutableStateOf<String?>(null)  // the song whose name is, in a drawer

    var dot = Rect.Zero  // where the red one of the Record page is, on the screen

    private val first = mutableMapOf<Shown, Shown>()

    /** No drawer is open any more. */
    fun shut() {
        take = null
        original = null
        editing = null
        sound = false
        adjusting = null
        unpairing = false
    }

    /** Filed, a take is another one to show, but it's still the same: so is its drawer. */
    fun became(one: Shown, now: Shown) { first[now] = same(one) }
    fun same(one: Shown) = first[one] ?: one

    /** A song is called `name` from now on: what's open of it stays. */
    fun renamed(title: String, name: String) {
        if (song == title) song = name
        if (replaying?.song == title) replaying = null
        (take as? Shown.Filed)?.let { if (it.song == title) take = Shown.Filed(name, it.file) }
        if (original?.title == title) original = Adding(name)
    }
}

val ICONS = 64.dp  // how tall the row of icons is
val STRIP = 68.dp  // …and the bar over it: the take being recorded, or the one played

/** Quick, without bouncing. */
fun <T> quick() = spring<T>(Spring.DampingRatioNoBouncy, 700f)

@Composable fun Shell(app: Zong, may: May) {
    val places = remember { Places() }
    SideEffect { app.following = places::renamed }
    val open = remember { Animatable(0f) }  // the red screen: from 0, a strip, to 1, all of the screen
    val grown = remember { Animatable(0f) }  // …and out of the Record page's dot: from 0 to 1
    var last by remember { mutableStateOf<Recording?>(null) }  // the one it shows, until it's back in there
    val scope = rememberCoroutineScope()
    val under = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val recording = app.recorder.now
    val full = recording != null && !app.singing.recording  // a take sung along to stays a strip: the melody is its screen

    LaunchedEffect(recording) {
        if (full) {
            places.shut()
            last = recording
            open.snapTo(1f)
            repeat(3) { withFrameNanos {} }  // the screen is made and the microphone opened meanwhile: it would stutter
            unhurried { grown.animateTo(1f, tween(450, easing = LinearEasing)) }
        } else {
            if (recording == null && open.value > 0.5f && places.tab == Tab.Record) unhurried { grown.animateTo(0f, tween(350, easing = LinearEasing)) }
            last = null
            grown.snapTo(0f)
            open.snapTo(0f)
        }
    }
    val short = app.takes.shown.firstOrNull { it.state == Stage.Short }?.id
    val over = recording == null && last == null  // and the red screen is gone
    LaunchedEffect(short, over) { if (short != null && over) places.take = Shown.Here(short) }  // just stopped, it's asked whether to keep it
    fun shrink() {
        if (places.tab == Tab.Record) places.tab = Tab.Library
        scope.launch { open.animateTo(0f, quick()) }
    }

    fun showRecording() {
        places.shut()
        if (full) scope.launch { open.animateTo(1f, quick()) } else {
            places.tab = Tab.Library
            places.replaying = null
            places.song = app.singing.title
            places.singing = true
        }
    }

    val singing = places.singing && places.tab == Tab.Library
    LaunchedEffect(singing, app.singing.recording) {
        if (!singing && !app.singing.recording) {
            places.singing = false
            app.singing.close()
        }
    }

    fun go(tab: Tab) {
        places.shut()
        places.within = null
        when {
            tab == Tab.Record && full -> scope.launch { open.animateTo(1f, quick()) }
            tab == places.tab && tab == Tab.Library -> if (places.replaying != null) places.replaying = null else if (places.singing) places.singing = false else places.song = null
            else -> { places.tab = tab; places.replaying = null }
        }
    }

    val played = app.background.played
    val aside = places.aside(played)
    val covered by remember(full) { derivedStateOf { full && open.value >= 0.5f } }  // by the red screen
    LaunchedEffect(covered) { if (covered) places.shut() }  // it may have been dragged up under a drawer
    val mini by animateDpAsState(if (aside) STRIP else 0.dp, quick(), label = "mini")

    Box(Modifier.fillMaxSize().background(colors.bg)) {
        Box(Modifier.fillMaxSize().padding(
            top = maxOf(CLEAR, WindowInsets.statusBars.asPaddingValues().calculateTopPadding()), bottom = under + ICONS + if (recording != null && !(full && places.tab == Tab.Record)) STRIP else mini)) {
            when (places.tab) {
                Tab.Record -> RecordPage(app, may, places)
                Tab.Library -> LibraryPages(app, may, places)
                Tab.Tune -> TunePage(app, may)
                Tab.Settings -> SettingsPages(app, may, places)
            }
        }
        BackHandler(places.tab != Tab.Record && !(places.tab == Tab.Library && (places.song != null || places.replaying != null)) && !(places.tab == Tab.Settings && places.within != null)) {
            if (recording != null && places.tab == Tab.Library) showRecording() else places.tab = Tab.Record
        }
        // What goes on is right over the icons, whatever's open: a drawer rests on it, and dims the page behind it, not it.
        val below = under + ICONS
        val bar = if (recording != null) !covered else aside
        val lifted by animateDpAsState(if (bar) STRIP else 0.dp, quick(), label = "lifted")
        val above = below + lifted
        places.original?.let { OriginalDrawer(app, places, it, above) }
        places.editing?.let { EditDrawer(app, places, it, above) }
        if (places.sound) SoundDrawer(app, places, above)
        places.adjusting?.let { AdjustingDrawer(app, places, it, above) }
        val aloud = (played as? Hearing)?.key as? Shown
        for (take in listOfNotNull(aloud, places.take).distinctBy(places::same).sortedBy { it == aloud }) key(places.same(take)) {  // the one played is a bar under the other
            val lift by animateDpAsState(if (take != aloud && bar) STRIP else 0.dp, quick(), label = "lift")
            TakeDrawer(app, places, take, below + lift)
        }
        if (aside && played is Replaying) MiniPlayer(played, Modifier.align(Alignment.BottomCenter).padding(bottom = below).offset { IntOffset(0, (STRIP - mini).roundToPx()) }
            .draggable(rememberDraggableState {}, Orientation.Vertical, onDragStopped = { speed -> if (speed < 0) places.open(played) })) { places.open(played) }
        (recording ?: last)?.let { Red(it, open, { if (app.singing.recording) 1f else grown.value }, { places.dot }, full, below, app.microphone, onOpen = ::showRecording, onShrink = ::shrink, onShrinking = { if (places.tab == Tab.Record) places.tab = Tab.Library }, onStop = app.singing::finish) }
        if (places.unpairing) Notice("Unpair your Mac?", "Its songs and recordings go from this phone. They stay on your Mac, and the takes it hasn't sorted yet stay here.", above, "Unpair", app::unpair, asks = true) { places.unpairing = false }
        app.recorder.failed?.let { Notice("The take couldn't be recorded", it, above) { app.recorder.failed = null } }
        app.adder.said?.let { (what, why) -> Notice(what, why, above) { app.adder.said = null } }
        app.sharer.failed?.let { Notice("The take couldn't be shared", it, above) { app.sharer.failed = null } }
        may.refused?.let {
            val (title, why) = if (it == Manifest.permission.CAMERA) "Zong can't use the camera" to "It needs it to scan the code on your Mac." else "Zong can't hear you" to "It needs the microphone to record you, to tune and to follow you as you sing."
            Notice(title, "$why You can allow it in Android's settings.", above, "Open settings", may::settings) { may.refused = null }
        }
        if (!covered) Undoing(app.undo, Modifier.align(Alignment.BottomCenter).padding(bottom = above + 12.dp))
        Row(Modifier.align(Alignment.BottomCenter).offset { IntOffset(0, ((under + ICONS).toPx() * (open.value * grown.value * 5).coerceAtMost(1f)).toInt()) }
            .fillMaxWidth().height(under + ICONS).shadeAbove(colors.shade).background(colors.front).mark(places.tab, recording != null).padding(bottom = under), Arrangement.SpaceEvenly) {
            for (tab in Tab.entries) {
                val on = tab == places.tab
                Box(Modifier.weight(1f).fillMaxHeight().tap { go(tab) }.semantics { contentDescription = tab.name }, Alignment.Center) {
                    Icon(tab.icon, if (on) colors.fg else colors.dim, 30.dp)
                    if (tab == Tab.Settings && app.news.unseen) Box(Modifier.offset(18.dp, (-13).dp).size(8.dp).background(colors.hot, CircleShape))
                }
            }
        }
    }
}

/** Goes to `to`, red, with its echoes behind it: they set off together, and the red gets there first. */
@Composable fun echoing(to: Int): List<Pair<State<Float>, Color>> = listOf(220f to colors.echo3, 400f to colors.echo2, 900f to colors.hot).map { (stiffness, color) ->
    animateFloatAsState(to.toFloat(), spring(Spring.DampingRatioNoBouncy, stiffness), label = "mark") to color
}

/** The bar over the icon of the tab you're on: it slides there from the one before, its echoes behind it. */
@Composable private fun Modifier.mark(tab: Tab, recording: Boolean): Modifier {
    val colors = colors
    val marks = echoing(tab.ordinal)
    return drawBehind {
        val (each, long) = size.width / Tab.entries.size to 56.dp.toPx()
        for ((at, color) in marks) drawRect(if (recording) colors.fg else color, Offset((at.value + 0.5f) * each - long / 2, 0f), Size(long, 4.dp.toPx()))
    }
}

/** The shadow of what's in front, on what's just above it. */
private fun Modifier.shadeAbove(shade: Color) = drawBehind {
    val high = 18.dp.toPx()
    drawRect(Brush.verticalGradient(listOf(Color.Transparent, shade), -high, 0f), Offset(0f, -high), Size(size.width, high))
}
