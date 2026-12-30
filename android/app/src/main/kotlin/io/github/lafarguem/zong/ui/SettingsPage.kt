package io.github.lafarguem.zong.ui

import io.github.lafarguem.zong.library.Held
import android.text.format.DateUtils
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.lafarguem.zong.Zong
import androidx.compose.ui.platform.LocalUriHandler
import io.github.lafarguem.zong.library.News
import io.github.lafarguem.zong.library.Sync
import io.github.lafarguem.zong.library.works
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import uniffi.zong_core.Marks
import uniffi.zong_core.makeSense
import uniffi.zong_core.usualMarks
import java.io.IOException
import kotlin.math.roundToInt
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateListOf

@Composable fun SettingsPages(app: Zong, may: May, places: Places) {
    BackHandler(places.within != null) { places.within = null }
    when (places.within) {
        null -> SettingsPage(app, may, places)
        Within.Code -> ScanPage(app) { places.within = null }
        Within.Licenses -> LicensesPage { places.within = null }
    }
}

enum class Adjusting(val title: String) { Ratings("Ratings"), Token("Genius token") }

@Composable private fun SettingsPage(app: Zong, may: May, places: Places) = Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = EDGE)) {
    val sync = app.sync
    val token = app.shared.token?.takeUnless { app.undo.hides(Held.Token) }
    Text("Settings", Type.page, modifier = Modifier.padding(top = 9.dp, bottom = 16.dp))  // as high as the Library's
    Setting("Your Mac", when {
        sync.link == null -> "Not paired"
        sync.refused -> "It doesn't know this phone anymore"
        sync.asked == Sync.Asked.Going -> "Syncing…"
        sync.asked == Sync.Asked.Done -> "Synced"
        sync.asked == Sync.Asked.Away -> "Your Mac can't be reached"
        sync.there -> "Connected"
        sync.synced > 0 -> "Synced ${DateUtils.getRelativeTimeSpanString(sync.synced, System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS)}"
        else -> "Out of reach"
    }) { if (sync.link == null || sync.refused) Link("Pair") { may.seeing { places.within = Within.Code } } else Row(horizontalArrangement = Arrangement.spacedBy(20.dp)) {
        Link("Sync", enabled = sync.asked != Sync.Asked.Going, onClick = sync::now)
        Destroy("Unpair") { places.unpairing = true }
    } }
    val weight = app.shared.marks.pitchWeightPercent
    Setting("Ratings", if (app.shared.refused) "Your Mac couldn't use what you changed, and kept its own" else "Pitch ${figure(weight)}%, timing ${figure(100 - weight)}%") { Link("Adjust") { places.adjusting = Adjusting.Ratings } }
    Setting("Genius token", if (token == null) "Not set" else "Saved") {
        Row(horizontalArrangement = Arrangement.spacedBy(20.dp)) {
            Link(if (token == null) "Add" else "Replace") { places.adjusting = Adjusting.Token }
            if (token != null) Destroy("Remove", app::removeToken)
        }
    }
    if (!may.tells) Setting("Notifications", "Off: how far downloads and sorting are is only seen in Zong") { Link("Allow", onClick = may::notifications) }
    val bytes by produceState(0L, app.songs.all, app.models.got) { value = withContext(Dispatchers.IO) { app.songs.bytes + app.models.bytes } }
    Setting("Storage", if (bytes >= 1_000_000_000) "%.1f GB".format(bytes / 1e9) else "${bytes / 1_000_000} MB")
    val out = app.news.out
    val links = LocalUriHandler.current
    LaunchedEffect(out) { app.news.see() }
    Setting("Version", if (out == null) app.news.version else "${app.news.version}, and $out is out") { if (out != null) Link("Download") { links.openUri(News.PAGE) } }
    Setting("Licenses", "Zong and what it's made with") { Link("Read") { places.within = Within.Licenses } }
}

/** The licenses of what the app includes (packaging/licenses.py). */
@Composable private fun LicensesPage(onBack: () -> Unit) {
    val assets = LocalContext.current.assets
    val parts by produceState(emptyList<String>()) { value = withContext(Dispatchers.IO) { assets.open("licenses.txt").reader().readText().split(Regex("\\n\\s*\\n")) } }
    LazyColumn(Modifier.fillMaxSize().padding(horizontal = EDGE)) {
        item { Back(onClick = onBack) }
        item { Text("Licenses", Type.page, modifier = Modifier.padding(bottom = 16.dp)) }
        items(parts) { part ->
            val name = part.trim().removePrefix("== ")
            if (part.trim().startsWith("== ")) Text(name, Type.strong, modifier = Modifier.padding(top = 28.dp, bottom = 8.dp))
            else Text(part.trimEnd(), Type.small, colors.dim, Modifier.padding(bottom = 10.dp))
        }
    }
}

/** One of the settings that take more than a tap, in a drawer. */
@Composable fun AdjustingDrawer(app: Zong, places: Places, what: Adjusting, below: Dp) {
    var open by remember(what) { mutableStateOf(true) }
    Drawer(below, open, { places.adjusting = null }, {}) {
        Column(Modifier.fillMaxWidth().padding(horizontal = EDGE).padding(bottom = 28.dp), Arrangement.spacedBy(16.dp)) {
            Text(what.title, Type.title)
            when (what) {
                Adjusting.Ratings -> Ratings(app)
                Adjusting.Token -> Token(app) { open = false }
            }
        }
    }
}

/** What scores 10, what scores 0, and how much each part counts. They're saved as they're typed, once they make sense together. */
@Composable private fun Ratings(app: Zong) {
    val typed = remember { mutableStateListOf(*written(app.shared.marks)) }
    val marks = marks(typed)
    LaunchedEffect(marks) {
        if (marks == null || marks == app.shared.marks) return@LaunchedEffect
        app.shared.change(marks)
        app.sorter.rate()
        app.sync.soon()
    }
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(12.dp)) {
            Text("", modifier = Modifier.weight(1f))
            for (head in listOf("10/10 at", "0/10 at")) Text(head, Type.small.copy(textAlign = TextAlign.End), colors.dim, Modifier.width(76.dp))
        }
        Line("Pitch, on the scale", "cents off", typed, 0..1)
        Line("Pitch, on the melody", "cents off", typed, 2..3)
        Line("Timing", "% tempo drift", typed, 4..5)
        Line("Weight of pitch", "%, the rest is timing", typed, 6..6)
        if (marks == null) Text("Not saved: what scores 10 has to be less than what scores 0, and the weight from 0 to 100.", Type.small, colors.far, Modifier.padding(top = 8.dp))
        Link("Restore defaults") { written(usualMarks()).forEachIndexed(typed::set) }
    }
}

/** In the order they're shown. */
private fun written(marks: Marks) = marks.run {
    listOf(pitchBestCents, pitchWorstCents, melodyBestCents, melodyWorstCents, timingBestPercent, timingWorstPercent, pitchWeightPercent).map(::figure).toTypedArray()
}

/** What's `typed`, or null if it isn't all numbers, or they make no sense together. */
private fun marks(typed: List<String>): Marks? {
    val numbers = typed.map { it.replace(',', '.').toDoubleOrNull() ?: return null }
    return Marks(pitchBestCents = numbers[0], pitchWorstCents = numbers[1], melodyBestCents = numbers[2], melodyWorstCents = numbers[3],
        timingBestPercent = numbers[4], timingWorstPercent = numbers[5], pitchWeightPercent = numbers[6]).takeIf(::makeSense)
}

@Composable private fun Line(name: String, unit: String, typed: MutableList<String>, which: IntRange) =
    Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) { Text(name); Text(unit, Type.small, colors.dim) }
        for (i in which) Number(typed[i], if (which.count() == 1) name else "$name, ${if (i == which.first) "10" else "0"}/10 at") { typed[i] = it }
    }

@Composable private fun Number(text: String, name: String, change: (String) -> Unit) {
    val line = colors.line
    BasicTextField(text, change,
        Modifier.width(76.dp).drawBehind { drawRect(line, Offset(0f, size.height - 1.5.dp.toPx()), Size(size.width, 1.5.dp.toPx())) }.padding(vertical = 14.dp)
            .semantics { contentDescription = name },
        textStyle = Type.strong.copy(color = colors.fg, textAlign = TextAlign.End), singleLine = true, cursorBrush = SolidColor(colors.hot),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal))
}

private fun figure(value: Double) = (value * 100).roundToInt().let { if (it % 100 == 0) "${it / 100}" else "${it / 100.0}" }

@Composable private fun Token(app: Zong, done: () -> Unit) {
    var typed by remember { mutableStateOf("") }
    var said by remember { mutableStateOf("") }
    val scope = rememberCoroutineScope()
    fun save() {
        val token = typed.trim().ifEmpty { return }
        said = "Checking…"
        scope.launch {
            val right = try { withContext(Dispatchers.IO) { works(token) } } catch (_: IOException) { null }
            if (right == false) { said = "Genius doesn't know that token."; return@launch }
            if (right == null) { said = "Genius couldn't be reached."; return@launch }
            app.undo.settle()
            app.shared.change(token)
            app.sync.soon()
            done()
        }
    }
    val links = LocalUriHandler.current
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("With a token, Zong recognizes songs you haven't recorded yet.", Type.body, colors.dim)
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("1.", Type.body, colors.dim, Modifier.alignByBaseline())
            Link("Open Genius", Modifier.alignByBaseline()) { links.openUri("https://genius.com/api-clients") }
            Text("and sign in. It's free.", Type.body, modifier = Modifier.alignByBaseline())
        }
        for ((i, step) in listOf("Create an API client. Any name and website will do.", "Tap “Generate Access Token”, then paste it here.").withIndex()) Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("${i + 2}.", Type.body, colors.dim)
            Text(step, Type.body)
        }
        Field(typed, "Paste your token", ::save) { typed = it }
        if (said.isNotEmpty()) Text(said, Type.small, colors.dim)
        if (typed.isNotBlank()) Slab("Save", Modifier.fillMaxWidth(), onClick = ::save)
    }
}
