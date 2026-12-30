package io.github.lafarguem.zong.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.layout.LastBaseline
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.lafarguem.zong.Zong
import io.github.lafarguem.zong.library.Filed
import io.github.lafarguem.zong.library.Line
import io.github.lafarguem.zong.library.Rated
import io.github.lafarguem.zong.library.State
import io.github.lafarguem.zong.library.Take
import io.github.lafarguem.zong.library.stamp
import io.github.lafarguem.zong.sound.Hearing
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import uniffi.zong_core.outline
import java.io.File

/** A take, in a drawer. While it's the one played, all of it that's left when it's closed is its strip, over the icons, until that's closed too: they're one
 * thing. Another take's drawer rests on it, as on the one being recorded. */
@Composable fun TakeDrawer(app: Zong, places: Places, shown: Shown, below: Dp) {
    val filed = (shown as? Shown.Filed)?.let { (song, file) -> app.songs[song]?.takes?.find { it.file == file } }
    val here = (shown as? Shown.Here)?.let { app.takes.shown.find { take -> take.id == it.id } }
    var was by remember { mutableStateOf(filed to here) }  // it stays in the drawer as that closes, once it's deleted
    if (filed != null || here != null) was = filed to here
    val (one, other) = was
    val under = if (one != null) "Take ${one.number}" else other?.let { time(it.started) }.orEmpty()
    val listening = remember(shown) {  // the one playing already, if it's this take
        (app.background.played as? Hearing)?.takeIf { it.key == shown } ?: Hearing(app.background, app.scope, shown, one?.song ?: other?.song ?: "Unsorted", under, other?.started) {
            if (one != null) app.songs.audio(one, app.sync.mac) else app.takes.file(other!!)
        }
    }
    val moved = (shown as? Shown.Here)?.takeIf { here == null }?.let { (id) ->  // to the library, from here
        app.songs.all.firstNotNullOfOrNull { song -> song.takes.find { it.here?.id == id || it.recorded == listening.started?.let(::stamp) } }
    }
    val played = app.background.played === listening
    LaunchedEffect(moved) {
        if (moved == null) return@LaunchedEffect
        val now = Shown.Filed(moved.song, moved.file)
        places.became(shown, now)
        if (played) listening.became(now, moved.song, "Take ${moved.number}")
        if (places.take == shown) places.take = now
    }
    val there = filed != null || here != null || moved != null
    val open = {
        if (there) {
            places.shut()  // whatever was over its strip
            places.take = shown
        } else listening.close()  // it's been deleted
    }
    Drawer(below, there && places.take == shown, { if (places.take == shown) places.take = null }, strip = if (played) { { MiniPlayer(listening, onOpen = open) } } else null, onOpened = open, foot = {
        key(shown) {
            Listening(app, listening, (shown as? Shown.Here)?.let { app.takes[it.id] }?.let(app.takes::file), Modifier.fillMaxWidth().padding(horizontal = EDGE, vertical = 14.dp))
        }
    }) { if (one != null) FiledTake(app, places, one, listening) else if (other != null) HereTake(app, other, listening) }
}

/** Which take or original it is, and `delete` at the end of the line, after what else can be done with it. */
@Composable fun Heading(name: String, under: String, delete: @Composable () -> Unit) = Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(12.dp)) {
    Column(Modifier.weight(1f)) {
        Text(name, Type.title, lines = 2)
        Text(under, Type.small, colors.dim)
    }
    Box(Modifier.offset(x = 11.dp, y = (-8).dp)) { delete() }  // its icon is in line with the edge, and the name
}

/** Shares a take, and deletes it, at the top of its drawer. */
@Composable private fun Acts(app: Zong, share: () -> Unit, delete: () -> Unit) = Row {
    IconButton(Icons.Share, "Share", Modifier.size(46.dp, 56.dp), if (app.sharer.busy) colors.dim else colors.fg, onClick = share)
    Delete(delete)
}

/** How it rated, on the line of the others' names, and what that's made of: those there are. */
@Composable private fun Scores(rated: Rated) {
    val (rating, pitch, timing) = rated
    if (rating == null && pitch == null && timing == null) return
    Row(horizontalArrangement = Arrangement.spacedBy(32.dp)) {
        if (rating != null) Text(outOfTen(rating), Type.page.copy(fontSize = 59.sp, lineHeight = 59.sp), modifier = Modifier.alignBy(LastBaseline))  // from their top to under their names
        for ((name, score) in listOf("Pitch" to pitch, "Timing" to timing)) if (score != null) Column(Modifier.alignBy(LastBaseline)) {
            Text(outOfTen(score), Type.title)
            Text(name, Type.small, colors.dim)
        }
    }
}

@Composable private fun FiledTake(app: Zong, places: Places, take: Filed, listening: Hearing) = Column(Modifier.padding(horizontal = EDGE).padding(bottom = 16.dp), Arrangement.spacedBy(20.dp)) {
    Heading(take.song, "Take ${take.number} · ${day(take.recorded)}${if (take.sungAlong) " · sung along" else ""}") {
        Acts(app, { app.sharer.share(take) }) { listening.close(); app.delete(take) }
    }
    Scores(take.rated)
    Lines("Furthest from the melody", take.rated.furthest, app.recorder.now == null, listening::playFrom)
    Lines("Closest to the melody", take.rated.closest, app.recorder.now == null, listening::playFrom)
    if (app.songs[take.song]?.canSing == true) Slab("Replay over the melody", Modifier.fillMaxWidth(), colors.front, app.recorder.now == null) {
        listening.close()
        places.take = null
        places.tab = Tab.Library
        places.replaying = take
    }
}

/** What sorts takes is being downloaded, or it's asked whether it may be, over mobile data. */
@Composable fun Models(app: Zong) {
    val all = app.models.all.sumOf { it.bytes } / 1e9
    if (app.sorter.asks) Slab("Download %.1f GB of models".format(all * (1 - app.models.got)), Modifier.fillMaxWidth()) { app.sorter.get() }
    else if (app.models.all.any { it.failed }) Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
        Text("The models couldn't be downloaded", Type.small, colors.dim, Modifier.weight(1f))
        Link("Try again") { app.sorter.get() }
    } else if (app.models.got > 0) Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
            Text("Downloading the models", Type.small, colors.dim)
            Text("%.1f of %.1f GB".format(all * app.models.got, all), Type.small, colors.dim)
        }
        Progress(app.models.got.toFloat())
    }
}

/** A take that's still here: waiting to be sorted, being sorted, or asking which song it is. */
@Composable private fun HereTake(app: Zong, take: Take, listening: Hearing) {
    var name by remember { mutableStateOf("") }
    Column(Modifier.padding(horizontal = EDGE).padding(bottom = 16.dp), Arrangement.spacedBy(16.dp)) {
        Heading(when (take.state) {
            State.Short -> KEEP
            State.Question -> "Which song is this?"
            State.Filed -> take.song ?: "Unsorted"
            State.Failed -> couldnt(take)
            State.Filing -> if (take.song == null) "Sorting…" else "Rating…"
            else -> take.song ?: "Waiting"
        }, "${time(take.started)}${if (take.state == State.Short) " · ${clock(take.seconds.toInt())}" else ""}${if (take.sungAlong) " · sung along" else ""}") {
            Acts(app, { app.sharer.share(take) }) { listening.close(); app.delete(take) }
        }
        take.rated?.let { Scores(it) }
        if (take.macId == null && take.state in setOf(State.Kept, State.Filing) && !app.models.ready) Models(app)
        else if (take.state == State.Filing) Progress(app.takes.progress(take) ?: 0f)
        if (take.state == State.Short) Slab("Keep", Modifier.fillMaxWidth()) { app.sync.keep(take) }
        if (take.state == State.Failed) {
            take.why?.let { Text(it, Type.body, colors.dim) }
            Slab("Try again", Modifier.fillMaxWidth()) { app.sync.again(take) }
        }
        if (take.state == State.Question) {
            for ((i, option) in take.options.withIndex()) Box(Modifier.fillMaxWidth().tap { app.sync.answer(take, option = i) }.padding(vertical = 6.dp)) { Text(option, Type.name) }
            Field(name, "Another song", { if (name.isNotBlank()) app.sync.answer(take, name = name.trim()) }) { name = it }
            Suggested(app, name, yours = true) { app.sync.answer(take, name = it.title, artist = it.artist.ifEmpty { null }) }
            if (name.isNotBlank()) Slab("Save", Modifier.fillMaxWidth()) { app.sync.answer(take, name = name.trim()) }
            else Link("Leave unsorted") { app.sync.answer(take) }
        }
    }
}

/** Lines that stand out, whole however long they are. Tapped, one is `played` from when it's sung, in seconds. */
@Composable private fun Lines(name: String, lines: List<Line>, playable: Boolean, played: (Float) -> Unit) {
    if (lines.isEmpty()) return
    Column {
        Text(name, Type.strong, modifier = Modifier.padding(bottom = 4.dp))
        for (line in lines) Row(Modifier.fillMaxWidth().tap(playable) { played(sungAt(line)) }.padding(vertical = 4.dp), Arrangement.spacedBy(12.dp)) {
            Text(line.time, Type.body, colors.dim, Modifier.alignByBaseline())
            Text(line.text, Type.body, modifier = Modifier.weight(1f).alignByBaseline())
            Text(line.off, Type.strong, modifier = Modifier.alignByBaseline())
        }
    }
}

/** A second before it, not to miss its start. */
private fun sungAt(line: Line): Float {
    val (minutes, seconds) = line.time.split(":").map(String::toInt)
    return maxOf(0f, minutes * 60f + seconds - 1)
}

/** Plays a recording. `here`: its file, if that's known before it's played. */
@Composable private fun Listening(app: Zong, listening: Hearing, here: File?, modifier: Modifier) {
    val busy = app.recorder.now != null  // it would be heard on the take
    val shape by produceState<List<Float>?>(null, listening.file) {
        val from = listening.file ?: here ?: return@produceState
        value = withContext(Dispatchers.IO) { if (from.extension == "wav") runCatching { outline(from.path, 46u) }.getOrNull() else null }
    }
    DisposableEffect(listening) { onDispose { if (app.background.played !== listening) listening.close() } }
    LaunchedEffect(listening.playing) { while (listening.playing) { withFrameNanos {}; listening.look(); delay(50) } }  // no frame comes while the app isn't seen
    val (dim, hot, line) = Triple(colors.dim, colors.hot, colors.line)
    Row(modifier, Arrangement.spacedBy(16.dp), Alignment.CenterVertically) {
        Box(Modifier.size(56.dp).tap(!busy) { if (listening.playing) listening.pause() else listening.play() }.background(if (busy) colors.line else hot, CircleShape)
            .semantics { contentDescription = if (listening.playing) "Pause" else "Play" }, Alignment.Center) {
            Icon(if (listening.playing) Icons.Pause else Icons.Play, if (busy) colors.dim else colors.ink, 22.dp)
        }
        Canvas(Modifier.weight(1f).height(56.dp).adjustable("Where it is", listening.at, listening::seek)
            .pointerInput(listening) { detectTapGestures { listening.seek(it.x / size.width) } }
            .pointerInput(listening) { detectHorizontalDragGestures { event, _ -> event.consume(); listening.seek(event.position.x / size.width) } }.padding(vertical = 8.dp)) {
            val loud = shape
            if (loud == null) {
                drawRoundRect(line, Offset(0f, center.y - 2.dp.toPx()), Size(size.width, 4.dp.toPx()), CornerRadius(4.dp.toPx()))
                drawRoundRect(hot, Offset(0f, center.y - 2.dp.toPx()), Size(size.width * listening.at, 4.dp.toPx()), CornerRadius(4.dp.toPx()))
            } else for ((i, level) in loud.withIndex()) {
                val high = 3.dp.toPx() + (size.height - 3.dp.toPx()) * level
                drawRoundRect(if (i < listening.at * loud.size) hot else dim, Offset(size.width * i / loud.size, center.y - high / 2), Size(3.dp.toPx(), high), CornerRadius(3.dp.toPx()))
            }
        }
        listening.failed?.let { Text(it, Type.small, colors.dim) }
        if (listening.failed == null && listening.seconds > 0) Text(clock((listening.seconds * (1 - listening.at)).toInt()), Type.small, colors.dim)
    }
}
