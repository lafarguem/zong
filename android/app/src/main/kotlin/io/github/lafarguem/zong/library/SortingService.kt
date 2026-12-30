package io.github.lafarguem.zong.library

import android.app.Application
import android.app.ForegroundServiceStartNotAllowedException
import android.app.Notification
import android.content.Intent
import android.content.pm.ServiceInfo
import androidx.compose.runtime.snapshotFlow
import io.github.lafarguem.zong.Lasting
import kotlinx.coroutines.Job
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.takeWhile
import kotlinx.coroutines.launch

/** Keeps the app going while takes are sorted and originals are set, here or by the Mac, and while what that takes is downloaded, with the phone locked or in another app, and says how it goes in a
 * notification. It ends by itself once there's nothing left to do. */
class SortingService : Lasting("sorting", 2) {
    private val scope = MainScope()
    private var telling: Job? = null  // the notification how it goes

    override fun onStartCommand(intent: Intent?, flags: Int, id: Int): Int {
        startForeground(notification, drawn(told() ?: Told("Sorting your take", null, null)), ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROCESSING)
        awake(true)
        app.sorter.soon()
        telling?.cancel()
        telling = scope.launch {
            snapshotFlow(::told).conflate().takeWhile { it != null }.collect { notifications.notify(notification, drawn(it!!)); delay(1000) }  // Android drops those that come too often
            running = false
            stopSelf(id)  // unless it was started again meanwhile
        }
        return START_STICKY  // the app may be closed meanwhile, for its memory: it goes on once there's some
    }

    /** What the notification says: `percent` is null when that's not known yet. */
    private data class Told(val title: String, val text: String?, val percent: Int?)

    /** Null once there's nothing left to do. */
    private fun told(): Told? {
        val (sorting, sending) = app.sorter.busy to app.sync.busy
        if (!sorting && !sending) return if (app.models.pitch.going) Told("Downloading pitch tracking", null, (app.models.pitch.got * 100).toInt()) else null
        val take = app.takes.all.find { it.state == State.Filing && (if (it.macId == null) sorting else sending) }
        if (take == null && sorting) {
            if (!app.models.ready) return Told("Downloading the models", null, (app.models.got * 100).toInt())
            app.originals.coming.find { it.stage == Stage.Getting || it.stage == Stage.Listening }?.let {
                return Told(it.title, if (it.stage == Stage.Getting) "Downloading the original" else "Listening to the original", (app.originals.progress(it) * 100).toInt())
            }
            app.preparer.next()?.let { if (app.takes.all.none { take -> take.state == State.Kept }) return Told(it.title, "Setting the original", null) }  // it's about to be
        }
        val waiting = app.takes.all.filter { it.state == State.Kept || it.state == State.Waiting && sending }
        val first = take ?: waiting.lastOrNull()
        val more = waiting.count { it != first }
        return Told(first?.song?.let { "Rating $it" } ?: "Sorting your take",
            listOfNotNull(if (sending && take?.macId != null) "On your Mac" else if (sending && take == null) "Sending it to your Mac" else null, if (more > 0) "$more more waiting" else null).joinToString(" · ").ifEmpty { null },
            take?.let(app.takes::progress)?.let { (it * 100).toInt() })
    }

    private fun drawn(told: Told) = saying(told.title, told.text).setSubText(told.percent?.let { "$it%" }).setProgress(100, told.percent ?: 0, told.percent == null)
        .setCategory(Notification.CATEGORY_PROGRESS).build()

    /** Android gives it 6 hours a day. */
    override fun onTimeout(id: Int, type: Int) { app.sorter.stop(); app.sync.leave(); running = false; stopSelf() }

    override fun onDestroy() { running = false; scope.cancel(); super.onDestroy() }

    companion object {
        private var running = false

        /** Whether it's there. Android doesn't let it start while the app isn't on the screen, unless you've just tapped a notification of its. */
        fun start(app: Application): Boolean {
            if (running) return true
            try { app.startForegroundService(Intent(app, SortingService::class.java)) } catch (_: ForegroundServiceStartNotAllowedException) { return false }
            running = true
            return true
        }
    }
}
