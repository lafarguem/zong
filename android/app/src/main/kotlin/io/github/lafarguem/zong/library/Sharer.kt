package io.github.lafarguem.zong.library

import android.app.Application
import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.Intent
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.FileProvider
import io.github.lafarguem.zong.sound.compress
import io.github.lafarguem.zong.sound.decoded
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile

private const val DAY = 24 * 60 * 60 * 1000L

/** What a recording is, whatever its name. */
enum class Sound { Wav, Mp3, Other }

/** Gives a take to another app, picked in Android's own menu: a copy any of them plays, which says nothing of what Zong keeps in it. Used from the main thread. */
class Sharer(private val app: Application, private val takes: Takes, private val songs: Songs, private val scope: CoroutineScope, private val mac: () -> Mac?) {
    /** While the copy is made. */
    var busy by mutableStateOf(false); private set
    /** Why it couldn't be, until it's been read. */
    var failed by mutableStateOf<String?>(null)
    private val folder = app.cacheDir.resolve("shared")  // all that other apps can be given (res/xml/shared.xml)

    fun share(take: Filed) = share("${take.song} (take ${take.number})") { songs.audio(take, mac()) }
    fun share(take: Take) = share("${take.song ?: "Take"} (${stamp(take.started)})") { takes.file(take) }

    private fun share(name: String, recording: () -> File) {
        if (busy) return
        busy = true
        scope.launch {
            try {
                val copy = withContext(Dispatchers.IO) { copy(recording(), named(name)) }
                val at = FileProvider.getUriForFile(app, "${app.packageName}.shared", copy)
                val given = Intent(Intent.ACTION_SEND).setType(TYPES.getValue(copy.extension)).putExtra(Intent.EXTRA_STREAM, at).putExtra(Intent.EXTRA_TITLE, name)
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                given.clipData = ClipData.newRawUri(name, at)  // the menu shows it too
                app.startActivity(Intent.createChooser(given, null).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            } catch (error: IOException) { couldnt(error) } catch (error: ActivityNotFoundException) { couldnt(error) } finally { busy = false }
        }
    }

    private fun couldnt(error: Exception) {
        Log.w("zong", "a take can't be shared", error)
        failed = "Its recording couldn't be read or copied. If it's still on your Mac, open Zong there, and check there's room left on this phone."
    }

    private fun copy(from: File, name: String): File {
        folder.mkdirs()
        // One shared a while ago may still be being sent.
        folder.listFiles().orEmpty().filter { it.lastModified() < System.currentTimeMillis() - DAY }.forEach(File::delete)
        val part = File.createTempFile("copy", ".part", folder)
        fun done(kind: String) = folder.resolve("$name.$kind").also { if (!part.renameTo(it)) throw IOException("it can't be renamed") }
        try {
            if (soundOf(from) == Sound.Mp3) { untagged(from, part); return done("mp3") }
            val wav = if (soundOf(from) == Sound.Wav) from else decoded(from, app.cacheDir.resolve("songs")).wav
            try { compress(wav, part) } catch (error: IOException) {  // at a rate it can't be compressed at, say
                Log.w("zong", "a take to share can't be compressed", error)
                wav.copyTo(part, overwrite = true)
                return done("wav")
            }
            return done("m4a")
        } finally { part.delete() }
    }

    companion object {
        private val TYPES = mapOf("mp3" to "audio/mpeg", "m4a" to "audio/mp4", "wav" to "audio/x-wav")

        /** As a file can be called, wherever it's sent. */
        fun named(name: String) = name.replace(Regex("""[/\\:*?"<>|\p{Cntrl}]"""), "-").trim(' ', '.').take(100).ifEmpty { "Take" }

        fun soundOf(file: File): Sound {
            val head = file.inputStream().use { it.readNBytes(4) }
            return when {
                head.size < 4 -> Sound.Other
                String(head, Charsets.ISO_8859_1) == "RIFF" -> Sound.Wav
                String(head, 0, 3, Charsets.ISO_8859_1) == "ID3" || head[0] == 0xff.toByte() && head[1].toInt() and 0xe0 == 0xe0 -> Sound.Mp3
                else -> Sound.Other
            }
        }

        /** Copies an mp3 without its tags: the Mac keeps there what was heard in a take, and how it rated. */
        fun untagged(mp3: File, to: File) = RandomAccessFile(mp3, "r").use { from ->
            val head = ByteArray(10)
            if (from.length() >= head.size) from.readFully(head)
            val tagged = String(head, 0, 3, Charsets.ISO_8859_1) == "ID3"
            val size = head.drop(6).fold(0) { all, byte -> (all shl 7) or (byte.toInt() and 0x7f) }  // 7 bits of each byte count
            val footer = if (head[5].toInt() and 0x10 != 0) head.size else 0
            from.seek(if (tagged) (head.size + size + footer).toLong().coerceAtMost(from.length()) else 0)
            to.outputStream().use { out -> java.nio.channels.Channels.newInputStream(from.channel).copyTo(out) }
            Unit
        }
    }
}
