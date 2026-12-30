package io.github.lafarguem.zong

import io.github.lafarguem.zong.library.Undo
import io.github.lafarguem.zong.library.Held
import io.github.lafarguem.zong.library.Filed
import io.github.lafarguem.zong.library.Take
import io.github.lafarguem.zong.library.Adder
import io.github.lafarguem.zong.library.Coming
import android.app.Application
import io.github.lafarguem.zong.library.Later
import io.github.lafarguem.zong.library.News
import io.github.lafarguem.zong.library.Originals
import io.github.lafarguem.zong.library.Preparer
import io.github.lafarguem.zong.library.YouTube
import androidx.compose.runtime.snapshotFlow
import androidx.core.content.edit
import io.github.lafarguem.zong.library.Shared
import io.github.lafarguem.zong.library.Sharer
import io.github.lafarguem.zong.library.Songs
import io.github.lafarguem.zong.library.Sorter
import io.github.lafarguem.zong.library.Sync
import io.github.lafarguem.zong.library.Takes
import io.github.lafarguem.zong.sound.Background
import io.github.lafarguem.zong.sound.Listener
import io.github.lafarguem.zong.sound.Microphone
import io.github.lafarguem.zong.sound.Models
import io.github.lafarguem.zong.sound.Recorder
import io.github.lafarguem.zong.sound.Replaying
import io.github.lafarguem.zong.sound.Singing
import io.github.lafarguem.zong.sound.Tracker
import io.github.lafarguem.zong.sound.Tuner
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first

private const val SHOWN = 2  // to bump when what's shown of a take changes though it hasn't: those sorted here are rated again

/** What the app is made of. It outlives its window: a take goes on being recorded without it. */
class Zong : Application() {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    val undo = Undo(scope)
    lateinit var news: News private set
    lateinit var takes: Takes private set
    lateinit var adder: Adder private set
    lateinit var originals: Originals private set
    lateinit var youtube: YouTube private set
    lateinit var preparer: Preparer private set
    lateinit var songs: Songs private set
    lateinit var microphone: Microphone private set
    lateinit var recorder: Recorder private set
    lateinit var models: Models private set
    lateinit var tracker: Tracker private set
    lateinit var singing: Singing private set
    lateinit var tuner: Tuner private set
    lateinit var background: Background private set
    lateinit var replaying: Replaying private set
    lateinit var shared: Shared private set
    lateinit var sorter: Sorter private set
    lateinit var sync: Sync private set
    lateinit var sharer: Sharer private set

    override fun onCreate() {
        super.onCreate()
        val settings = getSharedPreferences("settings", MODE_PRIVATE)
        news = News(packageManager.getPackageInfo(packageName, 0).versionName!!, settings, scope)
        takes = Takes(filesDir.resolve("takes"), undo::hides)
        originals = Originals(filesDir.resolve("originals"))
        val later = Later(filesDir.resolve("later.json"))
        songs = Songs(filesDir.resolve("songs"), filesDir.resolve("heard"), later, takes, originals, undo::hides)
        microphone = Microphone(this, settings)
        recorder = Recorder(this, microphone, takes)
        models = Models(filesDir.resolve("models"), scope)
        tracker = Tracker(models.pitch)
        singing = Singing(this, microphone, recorder, tracker, songs, settings)
        tuner = Tuner(microphone, settings)
        // Not while you record or sing: it would get in the way.
        val listener = Listener(models) { snapshotFlow { recorder.now == null && !singing.playing }.first { it } }
        shared = Shared(settings)
        youtube = YouTube(this, settings)
        preparer = Preparer(this, originals, songs, youtube, listener, shared, scope)
        sorter = Sorter(this, takes, songs, models, listener, shared, preparer, scope)
        sync = Sync(this, settings, takes, songs, originals, later, sorter, shared, scope)
        sharer = Sharer(this, takes, songs, scope) { sync.mac }
        adder = Adder(this, takes, songs, scope) { sync.recorded() }
        background = Background(this) { recorder.now != null || singing.playing }
        // What's played stops for what would record it, and pauses for the tuner, that would hear it.
        recorder.starting = background::stop
        singing.starting = background::stop
        tuner.starting = background::pause
        replaying = Replaying(this, songs, models, listener, background) { sync.mac?.takeIf { sync.there } }
        sync.held = ::held
        sync.renaming = { title, name ->
            if (background.played?.name == title) background.stop()  // its recording won't be where it was
            following(title, name)
        }
        sorter.alone = { !sync.there }
        preparer.starting = undo::settle
        preparer.replaced = undo::replace
        preparer.changed = { sorter.rate(); sync.soon() }
        if (settings.getInt("shown", 1) != SHOWN) {
            sorter.rate()
            settings.edit { putInt("shown", SHOWN) }
        }
        recorder.end = singing::finish
        recorder.kept = { sync.recorded() }
    }

    var following: (String, String) -> Unit = { _, _ -> }  // what's on the screen, as a song is called something else

    private fun held(title: String) = preparer.busy(title) || singing.title == title

    /** Gives a song another name, and says who sings it. Why it can't be, if so. */
    fun edit(title: String, name: String, artist: String): String? {
        val now = songs.cleaned(name)
        if (now.isEmpty() || now.equals("Unsorted", ignoreCase = true)) return "A song can't be called that."
        songs.all.find { it.title != title && it.title.equals(now, ignoreCase = true) }?.let { return "You already have “${it.title}”." }
        if (held(title)) return "Zong is still working on it. Try again once that's done."
        undo.settle()
        sync.edit(title, now, artist.trim())
        return null
    }

    // What's deleted: each can be undone for a while

    fun delete(take: Filed) {
        if (take.here != null) delete(take.here) else undo.delete("Take deleted", Held.Filed(take.song, take.file)) { sync.delete(take) }
    }
    fun delete(take: Take) = undo.delete("Take deleted", Held.Here(take.id)) { sync.delete(takes[take.id] ?: take) }

    fun removeOriginal(title: String) = undo.delete("Original removed", Held.Original(title)) {
        songs.removeOriginal(title)
        preparer.changed()
    }

    fun drop(coming: Coming) = undo.delete("Original removed", Held.Coming(coming.title)) {
        if (originals.coming(coming.title) != null) {
            sorter.forget(coming.title)
            originals.drop(coming.title)
        } else {  // it's been set meanwhile
            songs.removeOriginal(coming.title)
            preparer.changed()
        }
    }

    fun removeTab(title: String) = undo.delete("Tab removed", Held.Tab(title)) { preparer.removeTab(title) }

    fun removeToken() = undo.delete("Genius token removed", Held.Token) {
        shared.change(null as String?)
        sync.soon()
    }

    /** An original on its way, unless it was just removed. */
    fun coming(title: String) = originals.coming(title)?.takeUnless { undo.hides(Held.Coming(title)) }

    fun unpair() {
        undo.settle()
        sync.unpair()
    }
}
