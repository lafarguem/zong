package io.github.lafarguem.zong.library

import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import org.json.JSONArray
import org.json.JSONObject
import uniffi.zong_core.Heard
import uniffi.zong_core.Melody
import uniffi.zong_core.Note
import uniffi.zong_core.Sheet
import uniffi.zong_core.SungLine
import uniffi.zong_core.SungWord
import uniffi.zong_core.Syllable
import uniffi.zong_core.TabSyllable
import uniffi.zong_core.TabWord
import uniffi.zong_core.asWritten
import uniffi.zong_core.bestSheet
import uniffi.zong_core.edited
import uniffi.zong_core.follow
import uniffi.zong_core.heardLines
import uniffi.zong_core.octaves
import uniffi.zong_core.tabLines
import uniffi.zong_core.writtenLines

private const val HOP = 0.02  // seconds from one pitch to the next, in what's kept of a singer's
private const val SURE = 0.5f  // how sure the tracker is of a voice, for it to be drawn plainly, not faintly

class Word(val text: String, val start: Double, val end: Double, val letters: List<Pair<Int, Double>>)  // how many are sung by when
class Lyric(val text: String, val start: Double, val end: Double, val words: List<Word>)

/** A melody and its words, as they're drawn. */
open class Tune(val lyrics: List<Lyric>, val octaves: Int, val notes: List<Note>, val contour: List<Float?>) {
    val hop = HOP
    val sure = SURE
    val melody = Melody(notes, hop, contour)
}

/** What it takes to sing along to a song. */
class Score(val title: String, lyrics: List<Lyric>, octaves: Int, notes: List<Note>, contour: List<Float?>, val band: File, val voice: File) : Tune(lyrics, octaves, notes, contour)

/** What it takes to replay a take over its song's melody (replay.py), laid along the take: `sung` is your pitch all through, `lean` how far from that melody
 * your voice sits, in semitones. */
class Replayed(val tune: Tune, val sung: List<Float?>, val lean: Float) {
    companion object {
        /** As the Mac says it. */
        fun of(json: JSONObject) = Replayed(Tune(lyrics(json.getJSONArray("lines")), 0, notes(json.optJSONArray("notes")), pitches(json.getJSONObject("contour").getJSONArray("pitch"))),
            pitches(json.getJSONObject("sung").getJSONArray("pitch")), json.getDouble("lean").toFloat())
    }
}

private fun notes(json: JSONArray?) = json?.arrays().orEmpty().map { Note(it.getDouble(0), it.getDouble(1), it.getDouble(2).toFloat()) }
private fun pitches(json: JSONArray?): List<Float?> = json?.let { all -> List(all.length()) { if (all.isNull(it)) null else all.getDouble(it).toFloat() } }.orEmpty()
private fun pitches(bytes: ByteArray): List<Float?> = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).asFloatBuffer().let { all -> List(all.remaining()) { i -> all.get(i).takeUnless(Float::isNaN) } }

/** The tab whose notes are followed: the `track` of those it has. */
data class Tab(val name: String, val source: String, val track: String, val tracks: List<String>)

/** What's shown of a song's original without reading it whole. */
data class About(val title: String, val name: String, val canSing: Boolean, val tab: Tab?) {
    fun json(): JSONObject = JSONObject().put("title", title).put("name", name).put("sung", canSing)
        .put("tab", tab?.let { JSONObject().put("name", it.name).put("source", it.source).put("track", it.track).put("tracks", JSONArray(it.tracks)) })

    companion object {
        fun of(folder: File): About? = runCatching {
            val json = JSONObject(folder.resolve("about.json").readText())
            About(json.getString("title"), json.getString("name"), json.getBoolean("sung"),
                json.optJSONObject("tab")?.let { Tab(it.getString("name"), it.getString("source"), it.getString("track"), it.getJSONArray("tracks").strings()) })
        }.getOrNull()
    }
}

/** A song's original, the recording its takes are rated against: its melody, its lyrics and its tab, timed in it, as the Mac writes them
 * (library.py), and its singer and its band apart, to sing along to. All in a `folder` of its own. Its functions wait. */
class Original private constructor(private val title: String, private val folder: File, val json: JSONObject) {
    /** What's heard in it. Null if that's from another version. */
    val heard: Heard? by lazy { heard(json.getJSONObject("melody")) }
    /** The same, under its lyrics as written when it has them: what takes are compared with, for the lines shown to be those. */
    val written: Heard? by lazy { heard?.let { heard -> json.optJSONObject("lyrics")?.takeIf { it.has("text") }?.let { asWritten(it.getJSONArray("text").strings(), since(it), heard) } ?: heard } }
    private val pitch: List<Float?> by lazy { pitches(json.optJSONArray("contour")) }

    /** Its singer's pitch all through, as the core takes it. */
    val contour: ByteArray get() = ByteBuffer.allocate(pitch.size * Float.SIZE_BYTES).order(ByteOrder.LITTLE_ENDIAN).apply { for (one in pitch) putFloat(one ?: Float.NaN) }.array()

    private fun part(name: String) = part(folder, name)

    /** `takes`: yours, the oldest first, to have the melody where your voice is. */
    fun score(takes: List<Heard>, otherwise: Int): Score = Score(title, lyrics(lines()), if (takes.isEmpty()) otherwise else octaves(contour, takes),
        written(), pitch, part("band")!!, part("voice")!!)

    /** The notes its tab writes. */
    private fun written() = notes(json.optJSONObject("tab")?.getJSONArray("notes"))

    /** Laid along a take, whose pitch all through is `sung`: `take` is what was heard in it, if that's known. */
    fun replayed(sung: ByteArray, take: Heard?): Replayed {
        val laid = follow(sung, take, contour, heard!!, written().ifEmpty { null }, sungLines(lines()))
        return Replayed(Tune(lyrics(laid.lines.json()), 0, laid.notes.orEmpty(), pitches(laid.contour)), pitches(sung), laid.lean.toFloat())
    }

    /** The lines shown: its lyrics as written; else the words its tab writes under its notes; else the words heard. */
    private fun lines(): JSONArray = json.optJSONObject("lyrics")?.optJSONArray("lines")?.takeIf { it.length() > 0 }
        ?: (tabLines(tabWords()).ifEmpty { heardLines(heard!!) }).json()

    private fun tabWords(): List<TabWord> = json.optJSONObject("tab")?.optJSONArray("words")?.arrays().orEmpty().map { word ->
        TabWord(word.getString(0), word.getDouble(1), word.getDouble(2), word.getJSONArray(3).arrays().map { TabSyllable(it.getString(0), it.getDouble(1)) })
    }

    /** Follows a tab's notes, or its singer (null). Its lyrics are timed by the words written under them. */
    fun follow(tab: Laid?) {
        if (tab == null) json.remove("tab") else json.put("tab", JSONObject().put("file", tab.source).put("name", tab.name).put("track", tab.placed.track)
            .put("notes", JSONArray(tab.placed.notes.map { JSONArray(listOf(it.start, it.end, it.pitch.toDouble())) }))
            .put("share", Math.round(tab.placed.share * 1000) / 1000.0).put("key", tab.placed.key).put("tracks", JSONArray(tab.placed.tracks))
            .put("words", JSONArray(tab.placed.words.orEmpty().map { word -> JSONArray(listOf(word.text, word.start, word.end, JSONArray(word.syllables.map { JSONArray(listOf(it.text, it.start)) }))) })))
        json.optJSONObject("lyrics")?.takeIf { it.has("text") }?.let(::time)
    }

    // Its lyrics, as the Mac keeps them (library.py)

    /** The likeliest to be this recording's. Null if none are. */
    fun likeliest(sheets: List<Sheet>, artist: String?): Sheet? = bestSheet(sheets, title, artist, heard!!, pitch.size * HOP)?.let { sheets[it.toInt()] }

    /** Has its lyrics be those (null: there are none), or those kept from before: they're only shown if they're what's sung. Whether they are. */
    fun write(sheet: Sheet?) = time(
        if (sheet == null) JSONObject().put("from", "https://lrclib.net").put("text", JSONArray())
        else JSONObject().put("from", sheet.link).put("title", sheet.title).put("artist", sheet.artist).put("text", JSONArray(sheet.text)).put("since", times(sheet.since)))

    fun time(lyrics: JSONObject): Boolean {
        val lines = writtenLines(lyrics.getJSONArray("text").strings(), since(lyrics), heard!!, tabWords()).orEmpty()
        json.put("lyrics", lyrics.put("lines", lines.json()))
        return lines.isNotEmpty()
    }

    private fun written(name: String) = json.optJSONObject("lyrics")?.optJSONArray(name)?.takeIf { it.length() > 0 }

    /** Its lyrics, to be corrected: as written, or else the lines shown. */
    val text: String get() = (written("text")?.strings() ?: lines().objects().map { it.getString("text") }).joinToString("\n")

    /** Has them be what `text` was corrected to. Whether they're what's sung. */
    fun edit(now: String): Boolean {
        val lyrics = written("text")?.let { json.getJSONObject("lyrics") }
        val shown = lines().objects()  // those heard, with when they were
        val before = lyrics?.getJSONArray("text")?.strings() ?: shown.map { it.getString("text") }
        val edited = edited(before, lyrics?.let(::since) ?: shown.map { it.getDouble("start") }, now)
        if (edited.text == before) return shown.isNotEmpty()
        return time((lyrics ?: JSONObject().put("from", YOU)).put("text", JSONArray(edited.text)).put("since", times(edited.since)).put("edited", true))
    }

    /** Whose they are, in a few words. Null if it has none. */
    val whose: String? get() {
        val lyrics = written("text")?.let { json.getJSONObject("lyrics") } ?: return null
        val from = lyrics.getString("from")
        val name = when { from == YOU -> return "Yours"; lyrics.has("title") -> "${lyrics.getString("title")} by ${lyrics.getString("artist")}, on LRCLIB"; "genius.com" in from -> "Genius"; else -> from }
        return if (corrected) "$name, corrected" else name
    }
    val corrected: Boolean get() = json.optJSONObject("lyrics")?.optBoolean("edited") == true
    /** Whether they're what's sung in it. */
    val sung: Boolean get() = written("lines") != null

    fun save(): About {
        val tab = json.optJSONObject("tab")?.let {
            val source = it.getString("file")
            Tab(it.text("name") ?: if (tabId(source) != null) "Songsterr" else source.substringAfterLast('/'), source, it.getString("track"), it.optJSONArray("tracks")?.strings().orEmpty())
        }
        val about = About(title, json.text("title") ?: json.getString("file").substringAfterLast('/'), pitch.isNotEmpty() && part("band") != null && part("voice") != null, tab)
        folder.resolve("original.json").replace(json.toString())
        folder.resolve("about.json").replace(about.json().toString())
        return about
    }

    companion object {
        private const val YOU = "you"
        fun part(folder: File, name: String) = folder.listFiles()?.find { it.nameWithoutExtension == name && it.extension != "part" }
        fun of(title: String, folder: File, json: JSONObject) = Original(title, folder, json)
        /** Null if there's none in it, or it can't be read. */
        fun of(title: String, folder: File): Original? = runCatching { Original(title, folder, JSONObject(folder.resolve("original.json").readText())) }.getOrNull()
    }
}

/** When each line of lyrics starts in the recording they were written for. Empty if that isn't known. */
private fun since(lyrics: JSONObject): List<Double?> = lyrics.optJSONArray("since")?.let { all -> List(all.length()) { if (all.isNull(it)) null else all.getDouble(it) } }.orEmpty()
private fun times(since: List<Double?>) = JSONArray(since.map { it ?: JSONObject.NULL })

private fun List<SungLine>.json() = JSONArray(map { line ->
    JSONObject().put("text", line.text).put("start", line.start).put("end", line.end).put("words", JSONArray(line.words.map { word ->
        JSONArray(listOf(word.text, word.start, word.end) + if (word.syllables.isEmpty()) emptyList() else listOf(JSONArray(word.syllables.map { JSONArray(listOf(it.letters.toInt(), it.since)) })))
    }))
})

private fun sungLines(lines: JSONArray) = lyrics(lines).map { line ->
    SungLine(line.text, line.start, line.end, line.words.map { word -> SungWord(word.text, word.start, word.end, word.letters.map { (letters, since) -> Syllable(letters.toUInt(), since) }) })
}

private fun lyrics(lines: JSONArray) = lines.objects().map { line ->
    Lyric(line.getString("text"), line.getDouble("start"), line.getDouble("end"), line.getJSONArray("words").arrays().map { word ->
        Word(word.getString(0), word.getDouble(1), word.getDouble(2), word.optJSONArray(3)?.arrays().orEmpty().map { it.getInt(0) to it.getDouble(1) })
    })
}
