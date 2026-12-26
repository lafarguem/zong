package io.github.lafarguem.zong.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import io.github.lafarguem.zong.Zong
import io.github.lafarguem.zong.library.Filed
import io.github.lafarguem.zong.sound.Moment
import io.github.lafarguem.zong.sound.Replay
import kotlin.math.abs

/** Replaying a take: the melody of its song scrolls by as the take goes, with all you sang there. */
@Composable fun ReplayPage(app: Zong, places: Places, take: Filed) {
    val replaying = app.replaying
    val replay = replaying.replay
    val roll = remember(replay) { replay?.let { Roll(it.tune, it.trace.map(Moment::pitch)) } }
    var now by remember(replay) { mutableDoubleStateOf(replay?.player?.at() ?: 0.0) }
    fun leave() { places.replaying = null; places.take = Shown.Filed(take.song, take.file) }  // where it was opened from
    BackHandler(onBack = ::leave)
    DisposableEffect(take) { replaying.open(take); onDispose(replaying::close) }
    val waiting = if (replaying.playing) null else replay?.player?.at()  // where
    if (replay != null) LaunchedEffect(replay, waiting) {
        do { withFrameNanos { now = replay.player.at() } } while (replaying.playing)
        now = replay.player.at()
    }

    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = EDGE).padding(bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Back(onClick = ::leave)
            Column {
                Text(take.song, Type.name, lines = 1)
                Text("Take ${take.number}${if (replay == null) "" else " · ${clock(now.toInt())} / ${clock(replay.player.seconds.toInt())}"}", Type.small, colors.dim)
            }
        }
        if (replaying.failed) {
            if (app.models.pitch.got < 1f) GettingTracker(app)
            Column(Modifier.weight(1f).fillMaxWidth().padding(EDGE), Arrangement.spacedBy(8.dp, Alignment.CenterVertically)) {
                Text("Couldn't open the take.", Type.title, colors.dim)
                if (app.models.pitch.got < 1f) Text("Your Mac prepares it when it's there. Without it, this phone needs pitch tracking.", Type.body, colors.dim)
            }
            Slab("Try again", Modifier.fillMaxWidth().padding(horizontal = EDGE, vertical = 12.dp)) { replaying.open(take) }
            return@Column
        }
        if (replay != null && roll != null) RollPicture(roll, replay.trace, { now }, Modifier.weight(1f).fillMaxWidth(), replay.by) else RollComing(Modifier.weight(1f).fillMaxWidth())
        Column(Modifier.padding(horizontal = EDGE).padding(top = 12.dp)) {
            if (replay != null) Strip(replay, now, replaying::go) else Loading(Modifier.fillMaxWidth().height(36.dp))
            Text(replay?.said ?: if (replaying.share != null) "Reading your pitch…" else "Getting the take ready…", Type.small, colors.dim, Modifier.padding(top = 6.dp))
            replaying.share?.let { Progress(it, Modifier.padding(top = 8.dp)) }
        }
        Box(Modifier.fillMaxWidth().height(122.dp).padding(horizontal = EDGE).padding(top = 12.dp)) { if (replay != null) Lyrics(replay.tune.lyrics, now, Modifier.fillMaxSize()) }
        Row(Modifier.fillMaxWidth().height(48.dp).padding(horizontal = EDGE), Arrangement.SpaceBetween, Alignment.CenterVertically) {
            Box { if (replay != null) Voice(replay.trace, now) }
            if (replay != null && replay.lean != 0f) Link(if (replay.moved) "Shift the melody back" else "Shift it to your voice") { replay.moved = !replay.moved }
        }
        if (replay != null) Transport(replaying.playing, Modifier.padding(horizontal = EDGE), { replaying.go(0.0) }, replaying::skip) { if (replaying.playing) replaying.pause() else replaying.play() }
        else Box(Modifier.height(84.dp).width(1.dp))
    }
}

/** The whole take: each moment you sang in the colour it's drawn in above, and where you are in it. Tapped or dragged, it goes there. */
@Composable private fun Strip(replay: Replay, now: Double, onSeek: (Double) -> Unit) {
    val colors = colors
    val (seconds, trace) = replay.player.seconds to replay.trace
    val columns = remember(replay, trace) {  // the middle moment of those sung in each
        trace.groupBy { (it.at / seconds * COLUMNS).toInt().coerceIn(0, COLUMNS - 1) }.mapValues { (_, sung) -> sung.mapNotNull { it.off?.let(::abs) }.sorted().let { it.getOrNull(it.size / 2) } }
    }
    fun seek(x: Float, width: Int) = onSeek((x / width).coerceIn(0f, 1f) * seconds)
    Canvas(Modifier.fillMaxWidth().height(36.dp).adjustable("Where it is", (now / seconds).toFloat()) { onSeek(it * seconds) }
        .pointerInput(replay) { detectTapGestures { seek(it.x, size.width) } }
        .pointerInput(replay) { detectHorizontalDragGestures { event, _ -> event.consume(); seek(event.position.x, size.width) } }) {
        drawRect(colors.key)
        val each = size.width / COLUMNS
        for ((column, off) in columns) drawRect(colors.near(off).copy(alpha = if (off == null) 0.25f else 0.85f), Offset(column * each, 0f), Size(each + 0.5f, size.height))
        drawRect(colors.fg, Offset((now / seconds).toFloat() * size.width - 1.dp.toPx(), 0f), Size(2.dp.toPx(), size.height))
    }
}

private const val COLUMNS = 180
