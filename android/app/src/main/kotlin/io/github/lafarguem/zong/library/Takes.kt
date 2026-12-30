package io.github.lafarguem.zong.library

import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import org.json.JSONArray
import org.json.JSONObject
import uniffi.zong_core.Guess
import uniffi.zong_core.Listened
import uniffi.zong_core.mend
import java.io.File
import java.util.UUID
import android.util.Log
import io.github.lafarguem.zong.sound.RATE
import uniffi.zong_core.Failed
import uniffi.zong_core.Outcome
import uniffi.zong_core.Recorded
import uniffi.zong_core.recorded
import java.io.IOException

/** One of a take's recordings: what a microphone heard of it. A take has one; two microphones at once would make two. */
data class Track(val file: String, val microphone: String)

/** Where a take recorded here is: `Recording`, `Short` (it's asked whether to keep it), `Kept` (to be sorted), then as whoever sorts it says: the Mac, or this phone. */
enum class State { Recording, Short, Kept, Waiting, Filing, Question, Failed, Filed }

/** How a line went, in a take: `off` says how far from the melody it was. */
data class Line(val time: String, val text: String, val off: String)

/** How a take rated, out of 10, and the lines that stand out. */
data class Rated(val overall: Double?, val pitch: Double?, val timing: Double?, val furthest: List<Line>, val closest: List<Line>) {
    fun json(): JSONObject = JSONObject().put("overall", overall).put("pitch", pitch).put("timing", timing).put("furthest", json(furthest)).put("closest", json(closest))
    private fun json(lines: List<Line>) = JSONArray(lines.map { JSONObject().put("time", it.time).put("text", it.text).put("off", it.off) })

    companion object {
        fun from(json: JSONObject) = Rated(json.number("overall"), json.number("pitch"), json.number("timing"), lines(json, "furthest"), lines(json, "closest"))
        private fun lines(json: JSONObject, name: String) = json.optJSONArray(name)?.objects().orEmpty().map { Line(it.getString("time"), it.getString("text"), it.getString("off")) }
    }
}

/** A take recorded on this phone, until it's in the Mac's library (for good, without a Mac). */
data class Take(
    val id: String, val started: Long, val seconds: Double, val song: String?, val sungAlong: Boolean, val tracks: List<Track>, val state: State,
    val options: List<String> = emptyList(),  // which song it could be, when that's asked
    val macId: String? = null,  // what the Mac calls it, once it has it
    val guess: Guess? = null,  // the first of `options`, when it's from Genius
    val rated: Rated? = null,  // once it's filed
    val why: String? = null) {  // it couldn't be
    /** Whether it isn't in the library yet. */
    val pending get() = state != State.Recording && (state != State.Filed || song == null)
}

private const val HEADER = 44  // bytes, before a recording's samples

/** The takes this phone holds, the latest first, each in a folder of its own. Used from the main thread. */
class Takes(private val folder: File, private val hides: (Held) -> Boolean = { false }) {
    var all by mutableStateOf(emptyList<Take>()); private set
    /** But for one that was just deleted, which can be brought back. */
    val shown by derivedStateOf { all.filter { !hides(Held.Here(it.id)) } }
    private val shares = mutableStateMapOf<String, Float>()

    /** How much of sorting it is done, from 0 to 1, by the Mac or here. Null when that's not known, or it isn't being sorted. */
    fun progress(take: Take): Float? = shares[take.id]?.takeIf { take.state == State.Filing }
    fun progress(id: String, share: Float?) { if (share != null && get(id)?.state == State.Filing) shares[id] = share else shares.remove(id) }

    init {
        folder.mkdirs()
        all = folder.listFiles().orEmpty().mapNotNull(::read).sortedByDescending(Take::started)
        for (take in all) when {  // the app was cut short
            take.state == State.Recording -> end(take, worth(take))
            take.state == State.Filing && take.macId == null -> put(take.copy(state = State.Kept))
        }
    }

    fun file(take: Take, track: Int = 0) = folder.resolve(take.id).resolve(take.tracks[track].file)
    operator fun get(id: String) = all.find { it.id == id }

    fun begin(song: String?, microphone: String): Take {
        val take = Take(UUID.randomUUID().toString(), System.currentTimeMillis(), 0.0, song, song != null, listOf(Track("1.wav", microphone)), State.Recording)
        folder.resolve(take.id).mkdirs()
        write(take)
        all = listOf(take) + all
        return take
    }

    /** One recorded elsewhere, `at` that time: `wav` is moved here. */
    fun add(wav: File, at: Long, seconds: Double): Take {
        val taken = all.map(Take::started).toSet()
        val started = generateSequence(at) { it + 1 }.first { it !in taken }  // the Mac tells those it's sent apart by it
        val take = Take(UUID.randomUUID().toString(), started, seconds, null, false, listOf(Track("1.wav", "")), State.Kept)
        val own = folder.resolve(take.id).apply(File::mkdirs)
        try {
            if (!wav.renameTo(file(take))) throw IOException("it can't be moved")
            write(take)
        } catch (error: IOException) { own.deleteRecursively(); throw error }
        all = (listOf(take) + all).sortedByDescending(Take::started)
        return take
    }

    /** What one just recorded is worth, as the Mac tells too (core/src/take.rs). It's mended first, if it was cut short: one that can't be is kept. It takes a moment,
     * off the main thread. */
    fun worth(take: Take): Recorded {
        val file = file(take)
        return try { mend(file.path); recorded(file.path) } catch (error: Failed) {
            Log.w("zong", "a recording can't be mended", error)
            Recorded(Outcome.TAKE, (file.length() - HEADER).coerceAtLeast(0) / (2.0 * RATE))
        }
    }

    /** Its recording is over. Null if it isn't kept. */
    fun end(take: Take, worth: Recorded): Take? {
        val state = when (worth.outcome) {
            Outcome.SLIP, Outcome.SILENT -> { delete(take.id); return null }
            Outcome.SHORT -> State.Short
            Outcome.TAKE -> State.Kept
        }
        return take.copy(seconds = worth.seconds, state = state).also(::put)
    }

    /** What was heard in it, for the Mac, and to be filed once its song is known. */
    fun keep(take: Take, listened: Listened, song: Guess? = null, artist: String? = song?.artist) {
        val json = listened.json().put("artist", artist)
        if (song != null) json.put("genius_id", song.id)
        folder.resolve(take.id).takeIf(File::exists)?.resolve("listened.json")?.replace(json.toString())
    }
    fun listened(take: Take): Listened? = runCatching { listened(JSONObject(folder.resolve(take.id).resolve("listened.json").readText())) }.getOrNull()

    /** Who sings the song of a take sorted here, if that was found with it. */
    fun artist(take: Take): String? = runCatching { JSONObject(folder.resolve(take.id).resolve("listened.json").readText()).text("artist") }.getOrNull()

    fun setArtist(take: Take, artist: String) {
        folder.resolve(take.id).resolve("listened.json").takeIf(File::exists)?.let { it.replace(JSONObject(it.readText()).put("artist", artist).toString()) }
    }

    /** A song is called `name` from now on. */
    fun renamed(title: String, name: String) {
        for (take in all) put(take.copy(song = if (take.song == title) name else take.song, options = take.options.map { if (it == title) name else it }))
    }

    /** What was heard in it, as it's sent: empty if it hasn't been sorted here. */
    fun heard(take: Take): ByteArray = if (take.state != State.Filed) ByteArray(0) else runCatching { folder.resolve(take.id).resolve("listened.json").readBytes() }.getOrDefault(ByteArray(0))

    fun put(take: Take) {
        if (all.none { it.id == take.id } || get(take.id) == take) return  // deleted meanwhile, or the same
        try { write(take) } catch (error: IOException) { Log.w("zong", "a take can't be written down", error) }  // the storage is full: it's as it was the next time
        if (take.state != State.Filing) shares.remove(take.id)
        all = all.map { if (it.id == take.id) take else it }
    }

    fun delete(id: String) {
        folder.resolve(id).deleteRecursively()
        shares.remove(id)
        all = all.filter { it.id != id }
    }

    private fun write(take: Take) = folder.resolve(take.id).resolve("take.json").replace(JSONObject()
        .put("started", take.started).put("seconds", take.seconds).put("song", take.song).put("sungAlong", take.sungAlong).put("state", take.state.name)
        .put("tracks", JSONArray(take.tracks.map { JSONObject().put("file", it.file).put("microphone", it.microphone) }))
        .put("options", JSONArray(take.options)).put("macId", take.macId).put("guess", take.guess?.json()).put("rated", take.rated?.json()).put("why", take.why).toString())

    private fun read(folder: File): Take? = runCatching {
        val json = JSONObject(folder.resolve("take.json").readText())
        Take(folder.name, json.getLong("started"), json.getDouble("seconds"), json.text("song"), json.optBoolean("sungAlong"),
            json.getJSONArray("tracks").objects().map { Track(it.getString("file"), it.getString("microphone")) }, State.valueOf(json.getString("state")),
            json.getJSONArray("options").strings(), json.text("macId"), json.optJSONObject("guess")?.let(::guess), json.optJSONObject("rated")?.let(Rated::from), json.text("why"))
    }.onFailure { Log.w("zong", "a take can't be read", it) }.getOrNull()
}
