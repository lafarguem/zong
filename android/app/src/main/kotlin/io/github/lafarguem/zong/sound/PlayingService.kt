package io.github.lafarguem.zong.sound

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.IBinder
import android.os.PowerManager
import android.util.Log
import io.github.lafarguem.zong.R
import io.github.lafarguem.zong.Zong

/** Keeps the app going while a take is played (Background). The phone draws its notification from the session: once it's paused, it can be swiped away. */
class PlayingService : Service() {
    private val awake by lazy { getSystemService(PowerManager::class.java).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "zong:playing") }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, id: Int): Int {
        val background = (application as Zong).background
        val played = background.played
        if (played == null) { stopSelf(); return START_NOT_STICKY }  // it was closed meanwhile
        val notifications = getSystemService(NotificationManager::class.java)
        notifications.createNotificationChannel(NotificationChannel("playing", "Playing", NotificationManager.IMPORTANCE_LOW))
        val notification = Notification.Builder(this, "playing").setSmallIcon(R.drawable.recording).setContentTitle(played.name).setContentText(played.under)
            .setStyle(Notification.MediaStyle().setMediaSession(background.session.sessionToken)).setCategory(Notification.CATEGORY_TRANSPORT)
            .setVisibility(Notification.VISIBILITY_PUBLIC).setShowWhen(false).setOngoing(played.playing).setContentIntent(background.open).build()
        if (played.playing) {
            try { startForeground(NOTIFICATION, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK) } catch (error: IllegalStateException) {
                Log.w("zong", "it can't be played in the background", error)
            }
            if (!awake.isHeld) awake.acquire(LONGEST)
        } else {
            stopForeground(STOP_FOREGROUND_DETACH)
            notifications.notify(NOTIFICATION, notification)
            if (awake.isHeld) awake.release()
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() { if (awake.isHeld) awake.release() }

    companion object {
        const val NOTIFICATION = 3
        private const val LONGEST = 6 * 3600_000L
    }
}
