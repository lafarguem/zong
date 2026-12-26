package io.github.lafarguem.zong.sound

import android.app.Application
import android.content.Intent
import android.os.Handler
import android.os.Looper
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import io.github.lafarguem.zong.library.Take
import io.github.lafarguem.zong.library.Takes
import uniffi.zong_core.Wav
import java.util.concurrent.Executors
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.log10
import kotlin.math.pow
import android.util.Log
import uniffi.zong_core.Failed
import uniffi.zong_core.Outcome
import java.io.IOException

/** How loud a take has been, for the bars drawn as it's recorded: they stay where they are, the latest on the right, and their heights flow from one to the next.
 * The Mac does the same (bar.js). */
class Loudness {
    private val levels = FloatArray(1024)
    var count by mutableIntStateOf(0); private set

    fun add(level: Float) { levels[count % levels.size] = level; count++ }

    /** How many are shown, a moment (in seconds) after `shown` were. They come one by one, and not quite on time: this goes on evenly, a little behind them, a bit
     * faster or slower as they get ahead or late. */
    fun flow(shown: Float, moment: Float): Float {
        val behind = count - shown
        if (behind > 6 || behind < 0) return (count - BEHIND).coerceAtLeast(0f)  // the screen was off
        return (shown + moment * (EACH_SECOND + 3 * (behind - BEHIND))).coerceIn(shown, count.toFloat())
    }

    /** How high the bar that's `back` from the last is, from 0 to 1, once `shown` are: what's around its moment, the closest counting the most, so that a sound goes
     * from bar to bar without a jump. */
    fun height(back: Int, shown: Float): Float {
        val at = shown - 1 - back * EACH_BAR
        var sum = 0f
        for (one in ceil(at - EACH_BAR).toInt()..floor(at + EACH_BAR).toInt()) sum += level(one) * (1 - abs(one - at) / EACH_BAR)
        return (sum / EACH_BAR).coerceIn(0f, 1f).pow(1.5f)  // so that what's loud stands out
    }

    /** …and how much of it there is, from 0 to 1: none before the take. */
    fun begun(back: Int, shown: Float) = (shown / EACH_BAR - back).coerceIn(0f, 1f)

    private fun level(at: Int): Float = if (at < 0 || count == 0 || at < count - levels.size) 0f else levels[minOf(at, count - 1) % levels.size]

    companion object {
        const val EACH_SECOND = 20
        private const val EACH_BAR = 2  // so that they can be followed
        private const val BEHIND = 1.5f
    }
}

/** The take being recorded. */
class Recording(val take: Take) {
    val loudness = Loudness()
    var seconds by mutableIntStateOf(0)
}

/** Records takes, one at a time, whatever's on the screen: a RecordingService keeps the app going meanwhile. */
class Recorder(private val app: Application, private val microphone: Microphone, private val takes: Takes) {
    var now by mutableStateOf<Recording?>(null); private set
    var starting: () -> Unit = {}  // before anything's recorded
    var kept: (Take) -> Unit = {}  // told of each take recorded
    var end: () -> Unit = ::stop  // ends a take that can't go on
    var failed by mutableStateOf<String?>(null)  // why the last one couldn't, until it's been read
    private var stopping: () -> Unit = {}
    private val main = Handler(Looper.getMainLooper())

    /** `song`: the one it's sung along to. */
    fun start(song: String? = null) {
        if (now != null) return
        starting()
        val use = if (song == null) Use.Record else Use.Sing
        val take = try { takes.begin(song, microphone.input(use).name) } catch (error: IOException) { return fail("It couldn't start.", error) }
        val wav = try { Wav.create(takes.file(take).path, RATE.toUInt()) } catch (error: Failed) {
            takes.delete(take.id)
            return fail("It couldn't start.", error)
        }
        val recording = Recording(take)
        var broken = false  // for the thread that writes
        val writing = Executors.newSingleThreadExecutor()  // the file may take its time: the microphone doesn't wait
        var count = 0L
        var energy = 0.0
        var measured = 0
        val listening = microphone.listen(use) { samples, size, _ ->
            val copy = samples.copyOf(size)
            writing.execute {
                if (!broken) try { wav.write(copy.asList()) } catch (error: Failed) {
                    broken = true
                    main.post { fail("It ended there. What came before is kept.", error); end() }
                }
            }
            for (x in copy) {
                energy += x * x
                count++
                if (++measured < RATE / Loudness.EACH_SECOND) continue
                val level = ((10 * log10(energy / measured + 1e-12) + 55) / 50).coerceIn(0.0, 1.0).toFloat()
                val seconds = (count / RATE).toInt()
                energy = 0.0
                measured = 0
                main.post { recording.loudness.add(level); recording.seconds = seconds }
            }
        }
        stopping = {
            listening.close()
            writing.execute {
                try { wav.finish() } catch (error: Failed) { Log.w("zong", "a recording couldn't be finished", error) }  // takes.worth() mends it
                val worth = takes.worth(take)
                main.post {
                    takes.end(take, worth)?.let(kept)
                    if (worth.outcome == Outcome.SILENT) failed = "It was silent, so it wasn't kept. Another app may be using the microphone."
                }
            }
            writing.shutdown()
        }
        now = recording
        app.startForegroundService(Intent(app, RecordingService::class.java))
    }

    private fun fail(what: String, error: Exception) {
        Log.w("zong", "a take couldn't be recorded", error)
        failed = "$what This phone's storage may be full."
    }

    fun stop() {
        if (now == null) return
        now = null
        stopping()
        app.stopService(Intent(app, RecordingService::class.java))
    }
}
