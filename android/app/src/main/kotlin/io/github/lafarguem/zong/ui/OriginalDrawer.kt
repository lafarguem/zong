package io.github.lafarguem.zong.ui

import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.lafarguem.zong.Zong
import io.github.lafarguem.zong.library.About
import io.github.lafarguem.zong.library.Coming
import io.github.lafarguem.zong.library.Preparer.Part
import io.github.lafarguem.zong.library.Song
import io.github.lafarguem.zong.library.Stage
import io.github.lafarguem.zong.library.Video
import io.github.lafarguem.zong.library.lyricsFor
import io.github.lafarguem.zong.library.lyricsNear
import io.github.lafarguem.zong.library.lyricsOf
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONException
import uniffi.zong_core.Sheet

/** How setting an original goes, in a few words. */
fun Coming.said() = when (stage) {
    Stage.Waiting -> "Waiting"
    Stage.Getting -> if (link == null) "Copying the file…" else "Downloading…"
    Stage.Listening -> "Listening…"
    Stage.Unlike -> if (likeliest != null) "Sounds like $likeliest" else "Doesn't sound like your takes"
    Stage.Failed -> why ?: "It can't be used"
}

/** How much of setting it is done, while it's being set. */
fun Zong.settingShare(coming: Coming?) = coming?.takeIf { it.stage == Stage.Getting || it.stage == Stage.Listening }?.let(originals::progress)

/** A song's original, on its page: which it is, or how setting it goes. */
@Composable fun OriginalRow(app: Zong, places: Places, song: Song, modifier: Modifier) {
    val coming = app.coming(song.title)
    if (coming == null && song.original == null) return Slab("Add the original", modifier.fillMaxWidth(), colors.soft) { places.original = Adding(song.title) }
    val wrong = coming?.stage == Stage.Unlike || coming?.stage == Stage.Failed
    Column(modifier.fillMaxWidth().tap { places.original = Adding(song.title) }.padding(vertical = 14.dp)) {
        Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(16.dp), Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Original", Type.small, colors.dim)
                Text(coming?.said() ?: song.original!!.name, Type.strong, if (wrong) colors.far else colors.fg)
            }
            Icon(Icons.Next, colors.dim, 16.dp)
        }
        app.settingShare(coming)?.let { Progress(it, Modifier.padding(top = 12.dp)) }
    }
}

/** A song's original, in a drawer: to be found for a song (a new one if it has no title), then changed. */
@Composable fun OriginalDrawer(app: Zong, places: Places, adding: Adding, below: Dp) {
    var open by remember(adding) { mutableStateOf(true) }
    var replacing by remember(adding) { mutableStateOf(false) }
    var there by remember(adding) { mutableStateOf<Pair<Coming?, About?>>(null to null) }
    if (open) there = adding.title?.let(app::coming) to adding.title?.let { app.songs[it]?.original }  // it stays as it was while it closes
    val (coming, about) = there
    var lyrics by remember(adding) { mutableStateOf<Lyrics?>(null) }  // being changed
    Drawer(below, open, { places.original = null }, {
        (lyrics as? Lyrics.Edited)?.let { edited ->
            Slab("Save", Modifier.fillMaxWidth().padding(horizontal = EDGE, vertical = 12.dp)) { if (edited.text != edited.before) app.preparer.editLyrics(adding.title!!, edited.text); lyrics = null }
        }
    }) {
        BackHandler(open && lyrics != null) { lyrics = null }  // in the drawer, whose own would close it
        Column(Modifier.fillMaxWidth().padding(horizontal = EDGE).padding(bottom = 32.dp), Arrangement.spacedBy(24.dp)) {
            if (adding.title != null && coming != null && !replacing) OnItsWay(app, coming, { replacing = true }) { open = false }
            else if (adding.title != null && about != null && !replacing) when (val changing = lyrics) {
                null -> Set(app, adding.title, about, { lyrics = it }, { replacing = true }) { open = false }
                Lyrics.Picked -> LyricsFinder(app, adding.title) { app.preparer.setLyrics(adding.title, it); lyrics = null }
                is Lyrics.Edited -> {
                    Heading("Lyrics", "A line each. They're timed again once saved.") {}
                    Writing(changing.text, "Lyrics of ${adding.title}") { lyrics = Lyrics.Edited(changing.before, it) }
                }
            }
            else Finder(app, adding.title) { title ->
                replacing = false
                places.song = title
                open = false
            }
        }
    }
}

/** How a song's lyrics are being changed: picked on LRCLIB, or corrected. */
private sealed interface Lyrics {
    data object Picked : Lyrics
    data class Edited(val before: String, val text: String) : Lyrics
}

/** What there is of a song's lyrics to show: whose they are, if they're written, and all of them. */
private class Written(val whose: String?, val sung: Boolean, val text: String)

@Composable private fun OnItsWay(app: Zong, coming: Coming, onReplace: () -> Unit, onClose: () -> Unit) {
    Heading(coming.name ?: coming.title, coming.said()) { Delete { app.drop(coming); onClose() } }
    when (coming.stage) {
        Stage.Waiting -> if (!app.models.ready) Models(app)
        Stage.Getting, Stage.Listening -> Progress(app.originals.progress(coming))
        Stage.Unlike -> {
            Slab("Use it anyway", Modifier.fillMaxWidth()) { app.preparer.useAnyway(coming); onClose() }
            Link("Pick another", onClick = onReplace)
        }
        Stage.Failed -> {
            if (coming.link != null) Slab("Try again", Modifier.fillMaxWidth()) { app.preparer.again(coming); app.sorter.soon() }
            Link("Pick another", onClick = onReplace)
        }
    }
}

@Composable private fun Set(app: Zong, title: String, about: About, onLyrics: (Lyrics) -> Unit, onReplace: () -> Unit, onClose: () -> Unit) {
    val said = app.preparer.said[title to Part.Tab]
    val timing = app.preparer.said[title to Part.Lyrics]
    val written by produceState<Written?>(null, title, about, timing) { value = withContext(Dispatchers.IO) { app.songs.original(title)?.run { Written(whose, sung, text) } } }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { if (it != null) app.preparer.readTab(title, it) }
    val idle = said?.busy != true && timing?.busy != true
    val tab = about.tab
    Heading(title, "Original") { Delete { app.removeOriginal(title); onClose() } }
    Column {
        Setting("Recording", about.name) { Link("Replace", onClick = onReplace) }
        Setting("Tab", said?.what ?: tab?.name ?: "None", wrong = said?.busy == false) { Row(horizontalArrangement = Arrangement.spacedBy(20.dp)) {
            Actions(if (tab == null) "Add" else "Change", idle, "Find on Songsterr" to { app.preparer.findTab(title) }, "Guitar Pro file" to { pick.launch(arrayOf("*/*")) })
            if (tab != null && idle) Destroy("Remove") { app.removeTab(title) }
        } }
        if (tab != null && tab.tracks.size > 1) Setting("Melody", tab.track) {
            Actions("Change", idle, *tab.tracks.map { it to { app.preparer.pickTrack(title, tab, it) } }.toTypedArray())
        }
        val whose = written?.whose
        Setting("Lyrics", timing?.what ?: when { written == null -> ""; whose == null -> "As heard in the recording"; written?.sung == false -> "$whose (not what's sung here)"; else -> whose.orEmpty() }, wrong = timing?.busy == false) {
            Row(horizontalArrangement = Arrangement.spacedBy(20.dp)) {
                Actions(if (whose == null) "Add" else "Change", idle, "Best match on LRCLIB" to { app.preparer.findLyrics(title) }, "Choose on LRCLIB" to { onLyrics(Lyrics.Picked) })
                Link("Edit", enabled = idle && written != null) { written?.let { onLyrics(Lyrics.Edited(it.text, it.text)) } }
            }
        }
    }
}

/** Finds lyrics on LRCLIB: those of the song, or of what's typed. */
@Composable private fun LyricsFinder(app: Zong, song: String, onPicked: (Sheet) -> Unit) {
    var query by remember { mutableStateOf("") }
    var asked by remember { mutableStateOf("") }  // empty: the song itself
    var found by remember { mutableStateOf<List<Sheet>?>(null) }
    var failed by remember { mutableStateOf(false) }
    var again by remember { mutableIntStateOf(0) }
    val focus = LocalFocusManager.current
    LaunchedEffect(asked, again) {
        found = null
        failed = false
        try {
            found = withContext(Dispatchers.IO) {
                if (asked.isNotEmpty()) return@withContext lyricsFor(asked)
                val artist = app.songs.artist(song)
                lyricsOf(song, artist).ifEmpty { if (artist == null) emptyList() else lyricsNear(song, artist) }
            }
        } catch (_: IOException) { failed = true } catch (_: JSONException) { failed = true }
    }
    Heading("Lyrics", "Which are the original's?") {}
    Field(query, "Song and artist", { if (query.isNotBlank()) { focus.clearFocus(); asked = query.trim(); again++ } }) { query = it }
    val sheets = found
    if (failed) { Text("LRCLIB can't be reached", Type.small, colors.far); Link("Try again") { again++ } }
    else if (sheets == null) Waiting()
    else if (sheets.isEmpty()) Text("Nothing found", Type.body, colors.dim)
    else for (sheet in sheets) Column(Modifier.fillMaxWidth().tap { onPicked(sheet) }) {
        Text(sheet.title, Type.strong, lines = 1)
        Text(listOfNotNull(sheet.artist, sheet.album, sheet.seconds?.let { clock(it.toInt()) }, if (sheet.since.isNotEmpty()) "synced" else null).joinToString(" · "), Type.small, colors.dim, lines = 1)
        Text(sheet.text.take(2).joinToString(" / "), Type.small, colors.dim, lines = 1)
    }
}

@Composable private fun Waiting() = repeat(6) { Column(Modifier.height(44.dp), Arrangement.spacedBy(8.dp)) { Loading(Modifier.fillMaxWidth(0.8f).height(18.dp), colors.line); Loading(Modifier.fillMaxWidth(0.4f).height(14.dp), colors.line) } }

/** Finds a recording on YouTube, or picks one on this phone. */
@Composable private fun Finder(app: Zong, song: String?, onAdded: (String) -> Unit) {
    var name by remember { mutableStateOf("") }
    var picked by remember { mutableStateOf("") }  // of the names suggested
    var artist by remember { mutableStateOf("") }
    var query by remember { mutableStateOf("") }
    var asked by remember { mutableStateOf<String?>(null) }  // what's looked for, once it is
    var found by remember { mutableStateOf<List<Video>?>(null) }
    var failed by remember { mutableStateOf(false) }
    fun title() = song ?: name.trim().let { app.songs.named(it) }
    fun singer() = artist.trim().ifEmpty { null }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { file: Uri? ->
        if (file != null) title().let { app.preparer.add(it, singer(), file, app.sorter::soon); onAdded(it) }
    }
    LaunchedEffect(asked) {
        val looking = asked ?: return@LaunchedEffect
        found = null
        failed = false
        try { found = app.youtube.search(looking) } catch (_: IOException) { failed = true; asked = null }
    }
    val ready = song != null || name.isNotBlank()
    val focus = LocalFocusManager.current
    fun search() {
        if (!ready) return
        focus.clearFocus()  // the keyboard would cover what's found
        asked = query.trim().ifEmpty { listOf(title(), singer() ?: song?.let(app.songs::artist).orEmpty()).filter(String::isNotEmpty).joinToString(" ") + " official audio" }
    }

    Text(song ?: "Add a song", Type.title, lines = 2)
    if (song == null) Column {
        Field(name, "Song") { name = it; asked = null }
        if (asked == null && name != picked) Suggested(app, name) { name = it.title; picked = it.title; artist = it.artist }
        Field(artist, "Artist", ::search) { artist = it; asked = null }
    } else Field(query, "Search YouTube", ::search) { query = it; asked = null }
    if (asked == null) {
        if (failed) Text("YouTube can't be reached", Type.small, colors.far)
        Slab("Find it on YouTube", Modifier.fillMaxWidth(), enabled = ready, onClick = ::search)
        Link("Choose a file", enabled = ready) { pick.launch(arrayOf("audio/*", "video/*")) }
    } else {
        val videos = found
        if (videos == null) Waiting()
        else if (videos.isEmpty()) Text("Nothing found", Type.body, colors.dim)
        else for (video in videos) Column(Modifier.fillMaxWidth().height(44.dp).tap { title().let { app.preparer.add(it, singer(), video); app.sorter.soon(); onAdded(it) } }) {
            Text(video.title, Type.strong, lines = 1)
            Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
                Box(Modifier.weight(1f)) { Text(video.channel, Type.small, colors.dim, lines = 1) }
                video.seconds?.let { Text(clock(it.toInt()), Type.small, colors.dim) }
            }
        }
    }
}
