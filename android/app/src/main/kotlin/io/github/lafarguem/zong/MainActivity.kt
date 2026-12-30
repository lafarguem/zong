package io.github.lafarguem.zong

import android.Manifest
import android.app.NotificationManager
import android.content.pm.PackageManager
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.LaunchedEffect
import io.github.lafarguem.zong.ui.May
import io.github.lafarguem.zong.ui.Shell
import io.github.lafarguem.zong.ui.Theme
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

class MainActivity : ComponentActivity(), May {
    private val app get() = application as Zong
    private var pending: Pair<List<String>, () -> Unit>? = null  // what's asked for, and what it's for
    override var refused by mutableStateOf<String?>(null)
    override var tells by mutableStateOf(true); private set
    private val asking = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        val (permissions, then) = pending ?: return@registerForActivityResult
        pending = null
        // What it says was given isn't enough: it's empty if you were interrupted.
        refused = permissions.find { it != Manifest.permission.POST_NOTIFICATIONS && !can(it) }
        if (refused == null) then()
    }

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        val clear = SystemBarStyle.auto(0, 0)
        enableEdgeToEdge(clear, clear)
        window.isNavigationBarContrastEnforced = false
        setContent {
            LaunchedEffect(app.singing.playing) {  // the screen stays on while you sing
                if (app.singing.playing) window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                else window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            }
            val goesOn = (app.sorter.busy || app.sync.busy || app.models.pitch.going) && app.recorder.now == null && !app.singing.playing
            LaunchedEffect(goesOn) { if (goesOn) telling() }
            Theme { Shell(app, this) }
        }
    }

    override fun onStart() {
        super.onStart()
        app.sync.start()
        app.news.look()
    }

    override fun onResume() {
        super.onResume()  // from its settings, or from what asks
        val notifications = getSystemService(NotificationManager::class.java)
        tells = notifications.areNotificationsEnabled() && notifications.getNotificationChannel("sorting")?.importance != NotificationManager.IMPORTANCE_NONE
    }

    override fun onStop() {
        super.onStop()
        app.sync.stop()
        if (!app.singing.recording) {
            app.singing.pause()
            app.tracker.unload()
        }
    }

    override fun can(permission: String) = checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED

    override fun settings() = startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null)))

    override fun listening(then: () -> Unit) = having(listOf(Manifest.permission.RECORD_AUDIO), then)
    override fun recording(then: () -> Unit) = having(listOf(Manifest.permission.RECORD_AUDIO, Manifest.permission.POST_NOTIFICATIONS), then)
    override fun seeing(then: () -> Unit) = having(listOf(Manifest.permission.CAMERA), then)

    override fun notifications() = startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, packageName))

    /** Something goes on by itself, which a notification says how far is. Nothing waits for that: Android only asks the first times. */
    private fun telling() { if (pending == null && !can(Manifest.permission.POST_NOTIFICATIONS)) asking.launch(arrayOf(Manifest.permission.POST_NOTIFICATIONS)) }

    private fun having(permissions: List<String>, then: () -> Unit) {
        val missing = permissions.filterNot(::can)
        // Without the notifications, a take is recorded all the same: they're only asked for along with the microphone.
        if (missing.isEmpty() || missing == listOf(Manifest.permission.POST_NOTIFICATIONS)) return then()
        if (pending != null) return  // it's being asked
        pending = permissions to then
        asking.launch(missing.toTypedArray())
    }
}
