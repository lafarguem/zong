package io.github.lafarguem.zong.sound

import android.media.AudioAttributes
import android.media.MediaPlayer
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException

/** Plays a recording: `get` gets its file, which may take a moment. `key`: which take it is, `started` when it was, to find it again once it's filed. */
@Stable class Hearing(private val background: Background, private val scope: CoroutineScope, key: Any, name: String, under: String, val started: Long?, private val get: () -> File) : Played {
    var key by mutableStateOf(key); private set
    override var name by mutableStateOf(name); private set
    override var under by mutableStateOf(under); private set
    override var playing by mutableStateOf(false); private set  // or it will be, once it's opened
    var failed by mutableStateOf<String?>(null); private set  // why
    var at by mutableFloatStateOf(0f); private set  // from 0 to 1
    var seconds by mutableFloatStateOf(0f); private set
    var file by mutableStateOf<File?>(null); private set
    private var player: MediaPlayer? = null
    private var opening: Job? = null
    private var moving = false  // to `at`: it isn't there yet
    private var start: Float? = null  // how many seconds in it's to start, once it's opened and that's known to be where
    override val length get() = seconds.toDouble()
    override val now: Double get() { look(); return at * length }

    override fun play() {
        if (playing || background.busy()) return
        playing = true
        failed = null
        background.changed(this)
        opening = scope.launch {
            val here = try { withContext(Dispatchers.IO) { get() } } catch (_: IOException) { return@launch fail("Not on this phone yet") }
            file = here
            val player = player ?: try { opened(here) } catch (_: IOException) { return@launch fail("It can't be played") }
            player.start()
            background.tell(this@Hearing)
        }
    }

    private suspend fun opened(from: File): MediaPlayer {
        val new = MediaPlayer()
        try {
            new.setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build())
            withContext(Dispatchers.IO) { new.setDataSource(from.path); new.prepare() }
        } catch (error: Exception) {  // or it's paused meanwhile
            new.release()
            throw error
        }
        new.setOnCompletionListener { at = 0f; new.seekTo(0); pause() }
        new.setOnSeekCompleteListener { moving = false }
        new.setOnErrorListener { _, _, _ -> fail("It can't be played"); true }
        player = new
        seconds = new.duration / 1000f
        start?.let { at = (it / maxOf(0.001f, seconds)).coerceIn(0f, 1f) }
        start = null
        if (at > 0) move(new)
        return new
    }

    /** `to`: from 0 to 1. It's played from there once it plays, if it doesn't. */
    fun seek(to: Float) {
        at = to.coerceIn(0f, 1f)
        start = null
        player?.let(::move)
        background.tell(this)
    }

    override fun go(to: Double) { if (seconds > 0) seek((to / seconds).toFloat()) }

    fun playFrom(seconds: Float) {
        if (player != null) go(seconds.toDouble()) else start = seconds
        play()
    }

    private fun move(player: MediaPlayer) {
        moving = true
        player.seekTo((at * player.duration).toLong(), MediaPlayer.SEEK_CLOSEST)
    }

    fun look() { player?.let { if (it.isPlaying && !moving) at = it.currentPosition.toFloat() / maxOf(1, it.duration) } }

    override fun pause() {
        if (!playing) return
        look()
        playing = false
        opening?.cancel()
        player?.takeIf { it.isPlaying }?.pause()
        background.changed(this)
    }

    private fun fail(why: String) { close(); failed = why }

    /** The take was filed: it's this one now. */
    fun became(key: Any, name: String, under: String) {
        this.key = key
        this.name = name
        this.under = under
        background.tell(this)
    }

    override fun close() {
        playing = false
        opening?.cancel()
        player?.release()
        player = null
        background.closed(this)
    }
}
