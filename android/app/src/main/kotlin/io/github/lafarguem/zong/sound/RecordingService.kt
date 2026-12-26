package io.github.lafarguem.zong.sound

import android.app.Notification
import android.app.PendingIntent
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.drawable.Icon
import io.github.lafarguem.zong.Lasting
import io.github.lafarguem.zong.R

/** Keeps the app going while a take is recorded: its notification can stop it. */
class RecordingService : Lasting("recording", 1) {
    override fun onStartCommand(intent: Intent?, flags: Int, id: Int): Int {
        val take = app.recorder.now?.take
        val stop = PendingIntent.getService(this, 1, Intent(this, javaClass).setAction(STOP), PendingIntent.FLAG_IMMUTABLE)
        startForeground(notification, saying(take?.song ?: "Recording", null).setColorized(true)
            .setWhen(take?.started ?: System.currentTimeMillis()).setUsesChronometer(true).setShowWhen(true).setCategory(Notification.CATEGORY_STOPWATCH)
            .addAction(Notification.Action.Builder(Icon.createWithResource(this, R.drawable.recording), "Stop", stop).build())
            .build(), ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE)
        if (intent?.action == STOP) app.singing.finish()
        if (app.recorder.now == null) stopSelf() else awake(true)
        return START_NOT_STICKY
    }

    private companion object { const val STOP = "stop" }
}
