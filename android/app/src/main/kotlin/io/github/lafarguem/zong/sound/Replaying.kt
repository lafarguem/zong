package io.github.lafarguem.zong.sound

import android.app.Application
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import io.github.lafarguem.zong.Zong
import io.github.lafarguem.zong.library.Filed
import io.github.lafarguem.zong.library.Mac
import io.github.lafarguem.zong.library.Replayed
import io.github.lafarguem.zong.library.Songs
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONException
import uniffi.zong_core.Failed
import uniffi.zong_core.Playing
import uniffi.zong_core.Sung
import java.io.File
import java.io.IOException
import kotlin.math.abs
import kotlin.math.roundToInt

private const val SITS = 0.15f  // semitones your voice sits from the melody, all through, from which it can be moved there
private const val JUDGED = 100  // moments sung with the melody, at least, to say how many were on it

/** A take open to be replayed over its song's melody. `trace` is all you sang in it, with the melody where it's sung and, `there`, where your voice sits. */
class Replay(private val replayed: Replayed, val player: Player) {
    val tune get() = replayed.tune
    val lean = replayed.lean.takeIf { abs(it) >= SITS } ?: 0f
    private val usual = judged(0f)
    private val there = if (lean == 0f) usual else judged(lean)
    /** Whether the melody is moved to your voice. */
    var moved by mutableStateOf(false)
    val by get() = if (moved) lean else 0f
    val trace get() = (if (moved) there else usual).first
    /** How much of it was on the note. */
    val said get() = (if (moved) there else usual).second

    private fun judged(by: Float): Pair<List<Moment>, String> {
        val trace = replayed.sung.mapIndexedNotNull { i, pitch -> pitch?.let { val at = i * tune.hop; Moment(at, it, tune.melody.off(Sung(at, it - by)), true) } }
        val offs = trace.mapNotNull { it.off?.let(::abs) }
        fun share(within: Float) = (100f * offs.count { it < within } / offs.size).roundToInt()
        return trace to if (offs.size < JUDGED) "Not enough singing to compare with the melody" else "${share(0.5f)}% on the note, ${share(1.5f)}% within a semitone"
    }
}

/** Replays takes: the Mac lays the melody along them, or this phone when it isn't there, which takes some seconds for each minute. */
class Replaying(private val app: Application, private val songs: Songs, private val models: Models, private val listener: Listener, private val background: Background, private val mac: () -> Mac?) : Played {
    var take by mutableStateOf<Filed?>(null); private set  // the one picked
    var replay by mutableStateOf<Replay?>(null); private set  // …once it's ready
    var failed by mutableStateOf(false); private set
    override var playing by mutableStateOf(false); private set
    /** How far this phone is in reading your pitch in it, when it's what does. */
    var share by mutableStateOf<Float?>(null); private set
    private val scope: CoroutineScope get() = (app as Zong).scope
    private var opening: Job? = null
    private var ending: Job? = null
    override val name get() = take?.song.orEmpty()
    override val under get() = "Take ${take?.number}"
    override val now get() = replay?.player?.at() ?: 0.0
    override val length get() = replay?.player?.seconds ?: 0.0

    fun open(take: Filed) {
        close()
        this.take = take
        opening = scope.launch {
            try { replay = withContext(Dispatchers.IO) { prepared(take) } } catch (error: Exception) {
                if (error !is IOException && error !is JSONException && error !is Failed) throw error
                Log.w("zong", "a take can't be replayed", error)
                failed = true
            } finally { share = null }
        }
    }

    private suspend fun prepared(take: Filed): Replay {
        val mac = mac()
        val file = songs.audio(take, mac)
        val listened = songs.listened(take)
        val whole = if (take.here != null) opened(file) else decoded(file, app.cacheDir.resolve("songs"))
        val part = listened?.playing ?: Playing(0.0, whole.seconds)  // what was heard in it counts from there
        val replayed = songs.replayed(take, mac, app.cacheDir.resolve("replays")) ?: here(take, whole.wav, part)
        return Replay(replayed, Player(listOf(whole.part(part.start, part.end)), listOf(1f)))
    }

    private suspend fun here(take: Filed, wav: File, part: Playing): Replayed {
        val original = songs.original(take.song)?.takeIf { it.heard != null } ?: throw IOException("it has no original")
        if (models.pitch.got < 1f) throw IOException("pitch tracking isn't there")
        val sung = listener.pitch(wav, part) { done -> scope.launch { if (this@Replaying.take == take && replay == null) share = done } }
        return withContext(Dispatchers.Default) { original.replayed(sung, songs.listened(take)?.heard) }
    }

    override fun close() {
        pause()
        background.closed(this)
        opening?.cancel()
        take = null
        replay = null
        failed = false
        share = null
    }

    override fun play() = play(null)

    private fun play(from: Double?) {
        val player = replay?.player?.takeIf { !background.busy() } ?: return
        player.play(from ?: player.at().takeIf { it < player.seconds - 0.2 } ?: 0.0)
        playing = true
        background.changed(this)
        if (ending?.isActive != true) ending = scope.launch {
            while (player.at() < player.seconds - 0.05) delay(100)
            pause()
        }
    }

    override fun pause() {
        ending?.cancel()
        if (!playing) return
        replay?.player?.pause()
        playing = false
        background.changed(this)
    }

    /** Goes there, playing on if it was. */
    override fun go(to: Double) {
        if (playing) play(to) else replay?.player?.seek(to)
        background.tell(this)
    }

    fun skip(seconds: Double) { replay?.player?.let { go((it.at() + seconds).coerceIn(0.0, it.seconds)) } }
}
