package io.github.lafarguem.zong.library

import android.app.Application
import android.net.Uri
import android.provider.OpenableColumns
import android.util.Log
import androidx.compose.runtime.mutableStateMapOf
import io.github.lafarguem.zong.sound.KEPT_RATE
import io.github.lafarguem.zong.sound.Listener
import io.github.lafarguem.zong.sound.decode
import io.github.lafarguem.zong.sound.encode
import java.io.File
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import uniffi.zong_core.Sheet
import uniffi.zong_core.Unusable
import uniffi.zong_core.guitarPro
import uniffi.zong_core.limits
import uniffi.zong_core.place
import uniffi.zong_core.sameTitle
import uniffi.zong_core.singsAnother

/** It can't be used, for a reason to show. */
private class Unfit(why: String) : IOException(why)

/** Sets songs' originals: gets them, listens to them, then looks for their lyrics and their tab. The Sorter says when: it takes what
 * takes do. */
class Preparer(private val app: Application, private val originals: Originals, private val songs: Songs, private val youtube: YouTube, private val listener: Listener,
               private val shared: Shared, private val scope: CoroutineScope) {
    var changed: () -> Unit = {}  // a song's original isn't the same any more
    var starting: () -> Unit = {}  // …or is about to be another
    var replaced: (String, () -> Unit) -> Unit = { _, _ -> }  // what was there, by hand, isn't any more: how to put it back
    private val turn = Mutex()  // one change at a time
    /** What's being done to a song's tab, or to its lyrics, or why it couldn't be. */
    val said = mutableStateMapOf<Pair<String, Part>, Said>()
    enum class Part(val there: String) { Tab("Songsterr"), Lyrics("LRCLIB") }
    data class Said(val what: String, val busy: Boolean)

    /** Whether something is being done to its original: it can't be another song's meanwhile. */
    fun busy(title: String) = originals.coming(title)?.stage.let { it == Stage.Getting || it == Stage.Listening } || Part.entries.any { said[title to it]?.busy == true }

    fun next() = originals.coming.find { it.stage == Stage.Waiting }

    /** Has a recording picked on this phone set as a song's original. */
    fun add(title: String, artist: String?, file: Uri, then: () -> Unit) {
        starting()
        originals.add(Coming(title, artist, null, name(file), Stage.Getting))
        scope.launch {
            val desk = originals.desk(title)
            val copied = withContext(Dispatchers.IO) { copy(file, desk.resolve("recording.audio")) }
            originals.coming(title)?.let { originals.put(if (copied) it.copy(stage = Stage.Waiting) else it.copy(stage = Stage.Failed, why = "That file can't be read")) }
            then()
        }
    }

    /** The same, of a video on YouTube. */
    fun add(title: String, artist: String?, video: Video) {
        starting()
        originals.add(Coming(title, artist, video.link, video.title))
    }

    private fun name(file: Uri) = app.contentResolver.query(file, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { if (it.moveToFirst()) it.getString(0) else null } ?: "A file"
    private fun copy(from: Uri, to: File) = try { app.contentResolver.openInputStream(from)!!.use { read -> to.outputStream().use(read::copyTo) }; true } catch (_: IOException) { false } catch (_: SecurityException) { false }

    suspend fun prepare(coming: Coming) {
        val (title, desk) = coming.title to originals.desk(coming.title)
        try {
            var now = coming
            if (recording(desk) == null) {
                originals.put(now.copy(stage = Stage.Getting))
                val (_, name) = youtube.download(now.link!!, desk) { scope.launch { originals.progress(title, it) } }
                now = now.copy(name = name)
            }
            originals.put(now.copy(stage = Stage.Listening))
            val original = listen(now, desk) { scope.launch { originals.progress(title, it) } }
            val unlike = withContext(Dispatchers.IO) { singsAnother(original.heard!!.lines, title, songs[title]?.takes.orEmpty().isNotEmpty(), songs.known()) }
            if (unlike != null) return originals.put(now.copy(stage = Stage.Unlike, likeliest = unlike.likeliest))
            finish(now)
        } catch (stopped: CancellationException) { throw stopped } catch (error: Exception) { fail(coming, error) }
    }

    private fun fail(coming: Coming, error: Exception) {
        Log.w("zong", "an original couldn't be set", error)
        val got = coming.link == null || recording(originals.desk(coming.title)) != null
        originals.put(coming.copy(stage = Stage.Failed, why = (error as? Unfit)?.message ?: if (got) "It can't be used" else "It couldn't be downloaded"))
    }

    /** It was cut short: it's for another time. */
    fun again(coming: Coming) { originals.coming(coming.title)?.let { originals.put(it.copy(stage = Stage.Waiting)) } }

    private fun recording(desk: File) = Original.part(desk, "recording")

    private suspend fun listen(coming: Coming, desk: File, progress: (Float) -> Unit): Original {
        val whole = desk.resolve("whole.wav")
        try {
            withContext(Dispatchers.IO) { decode(recording(desk)!!, whole) }
            val json = JSONObject().put("file", coming.link ?: coming.name).put("title", coming.name).put("added", SimpleDateFormat("yyyy-MM-dd'T'HH:mm", Locale.US).format(Date()))
            val listened = listener.listen(whole, { sound ->
                json.put("contour", numbers(sound.contour()))
                for ((name, voice) in listOf("band" to false, "voice" to true)) {
                    val wav = desk.resolve("$name.part").apply(File::delete)
                    sound.write(voice, wav.path, KEPT_RATE.toUInt())
                    encode(wav, desk.resolve("$name.ogg"))
                    wav.delete()
                }
            }, progress)
            val heard = listened?.heard?.words?.size ?: 0
            if (heard < limits().fewestWords.toInt()) throw Unfit("Too few words are heard in it")
            return Original.of(coming.title, desk, json.put("melody", listened!!.heard.json())).also { it.save() }
        } finally { whole.delete() }
    }

    private fun numbers(pitch: ByteArray): JSONArray {
        val from = ByteBuffer.wrap(pitch).order(ByteOrder.LITTLE_ENDIAN).asFloatBuffer()
        return JSONArray(List(from.remaining()) { i -> from.get(i).takeUnless(Float::isNaN)?.let { hundredths(it.toDouble()) } })
    }

    /** Uses one that doesn't sound like your takes. */
    fun useAnyway(coming: Coming) {
        originals.put(coming.copy(stage = Stage.Listening))
        originals.progress(coming.title, 1f)
        scope.launch { try { finish(coming) } catch (stopped: CancellationException) { throw stopped } catch (error: Exception) { fail(coming, error) } }
    }

    /** Gets its lyrics and its tab, if they can be, and it's the song's. */
    private suspend fun finish(coming: Coming) {
        val (title, desk) = coming.title to originals.desk(coming.title)
        withContext(Dispatchers.IO) {
            val original = Original.of(title, desk) ?: throw IOException("it can't be read")
            val artist = coming.artist ?: artist(title, original)
            val corrected = songs.original(title)?.takeIf(Original::corrected)?.json?.getJSONObject("lyrics")  // by you, for the recording it had
            if (corrected == null || !original.time(corrected)) quietly { original.write(lyrics(title, artist, original)) }
            quietly { findTab(title, artist, original.contour)?.let(original::follow) }
            original.save()
            recording(desk)?.delete()
            if (artist != null) desk.resolve("artist").writeText(artist)
        }
        originals.arrived(title)
        changed()
    }

    /** Who sings it: Genius may tell, by the words heard. */
    private fun artist(title: String, original: Original): String? = songs.artist(title) ?: shared.token?.let { token ->
        try { identify(original.heard!!.lines, token)?.takeIf { sameTitle(it.title, title) }?.artist } catch (_: IOException) { null } catch (_: JSONException) { null }
    }

    /** The likeliest of the lyrics LRCLIB has. Null if it has none of that recording. */
    private fun lyrics(title: String, artist: String?, original: Original): Sheet? =
        original.likeliest(lyricsOf(title, artist), artist) ?: artist?.let { original.likeliest(lyricsNear(title, it), it) }  // maybe written another way there, or called something else

    private inline fun quietly(what: () -> Unit) { try { what() } catch (_: IOException) {} catch (_: JSONException) {} catch (_: Unusable) {} }

    // The tab of an original that's set

    fun findTab(title: String) = tab(title, "Looking on Songsterr…", "No tab on Songsterr follows its melody") { findTab(title, songs.artist(title), it.contour) }

    fun readTab(title: String, file: Uri) = tab(title, "Reading the tab…", "No track of that tab follows its melody") { original ->
        val name = name(file)
        val bytes = try { app.contentResolver.openInputStream(file)?.use { it.readBytes() } } catch (_: IOException) { null } catch (_: SecurityException) { null }
        if (bytes == null) throw Unfit("That file can't be read")
        originals.place(title).resolve("tab.gp").writeBytes(bytes)  // to pick another of its tracks
        place(guitarPro(bytes), original.contour, null)?.let { Laid(name, name, it) }
    }

    fun pickTrack(title: String, tab: Tab, track: String) = tab(title, "Changing track…", "That track doesn't follow its melody") { original ->
        val id = tabId(tab.source)
        if (id != null) layTab(id, original.contour, track)
        else {
            val file = originals.place(title).resolve("tab.gp").takeIf(File::exists) ?: throw Unfit("Its file isn't on this phone: add it again to change its track")
            place(guitarPro(file.readBytes()), original.contour, track)?.let { Laid(tab.source, tab.name, it) }
        }
    }

    fun removeTab(title: String) = change(title) { it.follow(null) }

    private fun tab(title: String, doing: String, none: String, lay: (Original) -> Laid?) {
        begin(title, Part.Tab, doing) { original -> original.follow(lay(original) ?: throw Unfit(none)) }
    }

    // Its lyrics. They're kept even if they aren't what's sung, for you to correct them: the page says it.

    fun findLyrics(title: String) = begin(title, Part.Lyrics, "Looking on LRCLIB…") { original ->
        val sheet = lyrics(title, artist(title, original), original) ?: throw Unfit("LRCLIB has no lyrics that are this recording's")
        original.write(sheet)
    }

    fun setLyrics(title: String, sheet: Sheet) = begin(title, Part.Lyrics, "Timing them…") { it.write(sheet) }
    fun editLyrics(title: String, text: String) = begin(title, Part.Lyrics, "Timing them…") { it.edit(text) }

    private fun begin(title: String, part: Part, doing: String, what: (Original) -> Unit) {
        if (Part.entries.any { said[title to it]?.busy == true }) return
        starting()
        said[title to part] = Said(doing, true)
        change(title, part) { original ->
            val before = original.json.optJSONObject("lyrics")?.toString()?.takeIf { part == Part.Lyrics && original.corrected }
            what(original)
            val after = original.json.optJSONObject("lyrics")?.toString()
            if (before != null && after != before) scope.launch { replaced("Lyrics replaced") { putBack(title, before, after) } }
        }
    }

    /** The lyrics from before, unless they were changed since. */
    private fun putBack(title: String, before: String, after: String?) {
        said[title to Part.Lyrics] = Said("Putting them back…", true)
        change(title, Part.Lyrics) { original -> if (original.json.optJSONObject("lyrics")?.toString() == after) original.json.put("lyrics", JSONObject(before)) }
    }

    private fun change(title: String, part: Part = Part.Tab, what: (Original) -> Unit) {
        scope.launch {
            val why = turn.withLock { withContext(Dispatchers.IO) {
                try {
                    val original = songs.own(title) ?: throw IOException("it's gone")
                    what(original)
                    val about = original.save()
                    withContext(Dispatchers.Main) { originals.keep(about) }
                    null
                } catch (error: Unfit) { error.message } catch (_: IOException) { "${part.there} can't be reached" } catch (_: JSONException) { "What ${part.there} answered can't be read" } catch (_: Unusable) { "That tab can't be read" }
            } }
            if (why == null) { said.remove(title to part); changed() } else {
                if (title !in originals.kept) originals.forget(title)  // the Mac's stays as it is
                said[title to part] = Said(why, false)
            }
        }
    }
}
