package io.github.lafarguem.zong

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.IBinder
import android.os.PowerManager

/** Opens the app as it was. */
fun Context.opens(): PendingIntent = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)

/** Keeps the app going with the phone locked or in another app, for one of the three things that go on by themselves: a take being recorded, one that's played, and takes
 * being sorted. Each says how it goes in a notification, that opens the app. */
abstract class Lasting(private val name: String, protected val notification: Int) : Service() {
    protected val app get() = application as Zong
    protected val notifications: NotificationManager by lazy { getSystemService(NotificationManager::class.java) }
    private val awake by lazy { getSystemService(PowerManager::class.java).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "zong:$name") }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        notifications.createNotificationChannel(NotificationChannel(name, name.replaceFirstChar(Char::uppercase), NotificationManager.IMPORTANCE_LOW))
    }

    override fun onDestroy() {
        awake(false)
        super.onDestroy()
    }

    /** Whether the phone's kept from sleeping. */
    protected fun awake(on: Boolean) { if (on && !awake.isHeld) awake.acquire(LONGEST) else if (!on && awake.isHeld) awake.release() }

    protected fun saying(title: String, text: String?): Notification.Builder = Notification.Builder(this, name).setSmallIcon(R.drawable.recording).setColor(getColor(R.color.hot)).setContentTitle(title).setContentText(text)
        .setContentIntent(opens()).setOnlyAlertOnce(true).setOngoing(true).setVisibility(Notification.VISIBILITY_PUBLIC).setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE)

    private companion object { const val LONGEST = 6 * 3600_000L }
}
