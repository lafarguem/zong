package io.github.lafarguem.zong.sound

import android.app.Application
import android.app.NotificationManager
import android.content.Intent
import android.graphics.Bitmap
import android.media.MediaMetadata
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.os.Bundle
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.graphics.applyCanvas
import androidx.core.graphics.createBitmap
import io.github.lafarguem.zong.R
import io.github.lafarguem.zong.opens

/** A take that's played. */
interface Played {
    val name: String
    val under: String  // which of its takes
    val playing: Boolean
    val now: Double  // where it is, in seconds
    val length: Double  // 0 until it's known
    fun play()
    fun pause()
    fun go(to: Double)
    fun close()
}

/** Goes on playing a take with the phone locked or in another app, as music does: a PlayingService keeps the app going meanwhile, and the phone shows
 * what's played, and takes the headphones' buttons, through its `session`. One is played at a time, and none while
 * you're `busy`, recording or singing: it would be heard on the take. */
class Background(private val app: Application, val busy: () -> Boolean) {
    var played by mutableStateOf<Played?>(null); private set  // until it's closed, playing or not
    private var told: Triple<String, String, Long>? = null  // what the phone shows of it
    private val cover by lazy { cover() }
    private val focus = Focus(app, ::pause, ::pause)
    private val notifications = app.getSystemService(NotificationManager::class.java)
    private val service = Intent(app, PlayingService::class.java)
    val session = MediaSession(app, "zong").apply {
        setSessionActivity(app.opens())
        setCallback(object : MediaSession.Callback() {
            override fun onPlay() { played?.play() }
            override fun onPause() { played?.pause() }
            override fun onStop() { played?.pause() }
            override fun onSeekTo(pos: Long) { played?.go(pos / 1000.0) }
            override fun onRewind() = skip(-SKIP)
            override fun onFastForward() = skip(SKIP)
            override fun onCustomAction(action: String, extras: Bundle?) = skip(if (action == BACK) -SKIP else SKIP)
        })
    }

    init { notifications.cancel(PlayingService.NOTIFICATION) }  // the app was killed while it was paused

    private fun skip(seconds: Double) { played?.let { it.go((it.now + seconds).coerceIn(0.0, maxOf(0.0, it.length))) } }

    fun pause() { played?.pause() }
    fun stop() { played?.close() }

    /** It's played from now on, or it's paused: it's shown until it's closed(). */
    fun changed(one: Played) {
        if (one !== played) {
            if (!one.playing) return
            val before = played
            played = one
            before?.close()
        }
        if (one.playing) focus.take() else focus.leave()
        tell(one)
        session.isActive = true
        // Not startForegroundService(): it may be closed before the service has started, which Android would crash the app for.
        try { app.startService(service) } catch (error: IllegalStateException) { Log.w("zong", "it can't be played in the background", error) }
    }

    /** Where it is, or how long, isn't what it was. */
    fun tell(one: Played) {
        if (one !== played) return
        val now = Triple(one.name, one.under, if (one.length > 0) (one.length * 1000).toLong() else -1)
        if (now != told) {  // not each time it's moved: the cover goes with it
            session.setMetadata(MediaMetadata.Builder().putString(MediaMetadata.METADATA_KEY_TITLE, now.first).putString(MediaMetadata.METADATA_KEY_ARTIST, now.second)
                .putLong(MediaMetadata.METADATA_KEY_DURATION, now.third).putBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART, cover).build())
            told = now
        }
        val state = when { !one.playing -> PlaybackState.STATE_PAUSED; one.length > 0 -> PlaybackState.STATE_PLAYING; else -> PlaybackState.STATE_BUFFERING }
        session.setPlaybackState(PlaybackState.Builder().setState(state, (one.now * 1000).toLong(), if (state == PlaybackState.STATE_PLAYING) 1f else 0f)
            .setActions(PlaybackState.ACTION_PLAY or PlaybackState.ACTION_PAUSE or PlaybackState.ACTION_PLAY_PAUSE or PlaybackState.ACTION_STOP or
                PlaybackState.ACTION_SEEK_TO or PlaybackState.ACTION_REWIND or PlaybackState.ACTION_FAST_FORWARD)
            .addCustomAction(BACK, "10 seconds back", R.drawable.back).addCustomAction(ON, "10 seconds on", R.drawable.on).build())
    }

    fun closed(one: Played) {
        if (one !== played) return
        played = null
        focus.leave()
        session.setPlaybackState(PlaybackState.Builder().setState(PlaybackState.STATE_NONE, 0, 0f).build())  // or the headphones' buttons would still come here
        session.isActive = false
        app.stopService(service)
        notifications.cancel(PlayingService.NOTIFICATION)
    }

    /** The app's icon, as an album's cover: to the edges, where a launcher would cut it to its own shape. */
    private fun cover(): Bitmap {
        val around = COVER / 4  // an icon's layers are half as large again as what's seen of them
        return createBitmap(COVER, COVER).applyCanvas {
            drawColor(app.getColor(R.color.logo))
            app.getDrawable(R.drawable.logo)?.apply { setBounds(-around, -around, COVER + around, COVER + around) }?.draw(this)
        }
    }

    private companion object {
        const val COVER = 480  // pixels
        const val SKIP = 10.0
        const val BACK = "back"
        const val ON = "on"
    }
}
