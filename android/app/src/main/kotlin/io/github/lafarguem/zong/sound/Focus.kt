package io.github.lafarguem.zong.sound

import android.app.Application
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager

/** Has the phone to itself while it plays: `lost` when another app plays, and `unplugged` when the headphones are. */
class Focus(app: Application, lost: () -> Unit, unplugged: () -> Unit) {
    private val audio = app.getSystemService(AudioManager::class.java)
    private val request = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
        .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build())
        .setOnAudioFocusChangeListener { if (it < 0) lost() }.build()

    init {
        app.registerReceiver(object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) = unplugged()
        }, IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY))
    }

    /** What it's heard in. */
    val device get() = audio.getAudioDevicesForAttributes(request.audioAttributes).firstOrNull()

    fun take() { audio.requestAudioFocus(request) }
    fun leave() { audio.abandonAudioFocusRequest(request) }
}
