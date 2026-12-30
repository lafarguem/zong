package io.github.lafarguem.zong.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import io.github.lafarguem.zong.sound.Hearing
import io.github.lafarguem.zong.sound.Played
import io.github.lafarguem.zong.sound.Replaying
import kotlinx.coroutines.delay

/** Whether what's played is on the screen: its drawer, or its page. */
fun Places.shows(played: Played) = when (played) {
    is Hearing -> take == played.key
    is Replaying -> tab == Tab.Library && replaying != null && replaying == played.take
    else -> false
}

/** Whether what's played is in the bar at the bottom: it's there, playing or not, whenever it isn't on the screen, until it's closed. */
fun Places.aside(played: Played?) = played != null && !shows(played)

/** Opens the take replayed again. */
fun Places.open(played: Replaying) {
    shut()
    val one = played.take ?: return played.close()
    take = null
    singing = false
    tab = Tab.Library
    song = one.song
    replaying = one
}

/** A take that goes on playing while you're elsewhere in the app, over the icons: the strip of its drawer, or of the page it's replayed on. Tapped, it opens again. */
@Composable fun MiniPlayer(played: Played, modifier: Modifier = Modifier, onOpen: () -> Unit) {
    var now by remember(played) { mutableDoubleStateOf(played.now) }
    LaunchedEffect(played, played.playing) { do { withFrameNanos {}; now = played.now; delay(200) } while (played.playing) }
    val (line, hot) = colors.line to colors.hot
    Row(modifier.fillMaxWidth().height(STRIP).clip(RoundedCornerShape(topStart = 16.dp, topEnd = 16.dp)).background(colors.soft).tap(onClick = onOpen).padding(start = 16.dp, end = 10.dp),
        Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
        Box(Modifier.size(48.dp).tap { if (played.playing) played.pause() else played.play() }.drawBehind {  // around it, how far it is
            val thick = 3.dp.toPx()
            val (from, size) = Offset(thick, thick) to Size(size.width - 2 * thick, size.height - 2 * thick)
            drawArc(line, 0f, 360f, false, from, size, style = Stroke(thick))
            if (played.length > 0) drawArc(hot, -90f, (360 * now / played.length).toFloat(), false, from, size, style = Stroke(thick, cap = StrokeCap.Round))
        }.semantics { contentDescription = if (played.playing) "Pause" else "Play" }, Alignment.Center) { Icon(if (played.playing) Icons.Pause else Icons.Play, colors.fg, 18.dp) }
        Column(Modifier.weight(1f)) {
            Text(played.name, Type.strong, lines = 1)
            Text(played.under, Type.small, colors.dim, lines = 1)
        }
        IconButton(Icons.Close, "Stop playing", color = colors.dim, size = 20.dp, onClick = played::close)
    }
}
