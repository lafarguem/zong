package io.github.lafarguem.zong.sound

import android.app.Notification
import android.content.Intent
import android.content.pm.ServiceInfo
import android.util.Log
import io.github.lafarguem.zong.Lasting
import io.github.lafarguem.zong.sound.PlayingService.Companion.NOTIFICATION

/** Keeps the app going while a take is played (Background). The phone draws its notification from the session: once it's paused, it can be swiped away. */
class PlayingService : Lasting("playing", NOTIFICATION) {
    override fun onStartCommand(intent: Intent?, flags: Int, id: Int): Int {
        val played = app.background.played
        if (played == null) { stopSelf(); return START_NOT_STICKY }  // it was closed meanwhile
        val said = saying(played.name, played.under).setStyle(Notification.MediaStyle().setMediaSession(app.background.session.sessionToken))
            .setCategory(Notification.CATEGORY_TRANSPORT).setShowWhen(false).setOngoing(played.playing).build()
        if (played.playing) {
            try { startForeground(notification, said, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK) } catch (error: IllegalStateException) {
                Log.w("zong", "it can't be played in the background", error)
            }
        } else {
            stopForeground(STOP_FOREGROUND_DETACH)
            notifications.notify(notification, said)
        }
        awake(played.playing)
        return START_NOT_STICKY
    }

    /** The app was swiped away. */
    override fun onTaskRemoved(rootIntent: Intent?) = app.background.stop()

    companion object { const val NOTIFICATION = 3 }
}
