package io.github.lafarguem.zong.library

import android.app.Application
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.DocumentsContract
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import io.github.lafarguem.zong.sound.decode
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import uniffi.zong_core.Failed
import uniffi.zong_core.Outcome
import uniffi.zong_core.recorded
import java.io.File
import java.io.IOException
import java.security.DigestInputStream
import java.security.MessageDigest
import java.time.DateTimeException
import java.time.Instant
import java.time.OffsetDateTime
import java.time.format.DateTimeFormatter

/** Why a recording isn't added. */
enum class LeftOut(val one: String, val more: String) {
    Already("was already added", "were already added"), Silent("is silent", "are silent"), Unreadable("can't be read", "can't be read")
}

/** Adds recordings picked on this phone: each becomes a take, of when it was recorded, sorted as the others are. The files are left where they are. Used from the
 * main thread. */
class Adder(private val app: Application, private val takes: Takes, private val songs: Songs, private val scope: CoroutineScope, private val added: () -> Unit) {
    /** How many are done, of how many, while there are any. */
    var going by mutableStateOf<Pair<Int, Int>?>(null); private set
    /** What wasn't added, until it's been read. */
    var said by mutableStateOf<Pair<String, String>?>(null)
    private val waiting = ArrayDeque<Uri>()
    private val list = app.filesDir.resolve("added.json")  // what tells each file from the others -> the take it became, and when that was recorded

    fun add(files: List<Uri>) {
        if (files.isEmpty()) return
        waiting += files
        val (done, of) = going ?: (0 to 0)
        going = done to of + files.size
        if (of > 0) return  // they come after the others
        scope.launch {
            val why = mutableListOf<LeftOut>()
            var count = 0
            while (true) {
                val file = waiting.removeFirstOrNull() ?: break
                one(file)?.let(why::add)
                count++
                going = going?.copy(first = count)
            }
            going = null
            if (why.isNotEmpty()) said = (if (why.size == count) "Nothing was added" else "Not everything was added") to leftOut(why, count)
        }
    }

    /** Why it's left out, if it is. */
    private suspend fun one(file: Uri): LeftOut? {
        val copy = app.cacheDir.resolve("adding")
        val wav = app.cacheDir.resolve("adding.wav")
        try {
            val source = withContext(Dispatchers.IO) { copy(file, copy) }
            if (there(source)) return LeftOut.Already
            val (worth, at) = withContext(Dispatchers.IO) {
                decode(copy, wav)
                recorded(wav.path) to (recordedAt(copy) ?: changedAt(file) ?: System.currentTimeMillis())
            }
            if (worth.outcome == Outcome.SILENT) return LeftOut.Silent
            val take = takes.add(wav, at, worth.seconds)
            note(source, take)
            added()
            return null
        } catch (error: IOException) { return unreadable(error) } catch (error: SecurityException) { return unreadable(error) } catch (error: Failed) { return unreadable(error)
        } finally { copy.delete(); wav.delete() }
    }

    private fun unreadable(error: Exception): LeftOut { Log.w("zong", "a recording can't be added", error); return LeftOut.Unreadable }

    /** What tells it from any other, as on the Mac (library.py). */
    private fun copy(from: Uri, to: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        val open = app.contentResolver.openInputStream(from) ?: throw IOException("it can't be opened")
        DigestInputStream(open, digest).use { read -> to.outputStream().use(read::copyTo) }
        return digest.digest().joinToString("") { "%02x".format(it) }.take(32)
    }

    private fun known() = runCatching { JSONObject(list.readText()) }.getOrElse { JSONObject() }

    /** Whether it was added, and the take it became is still there, here or on the Mac. */
    private fun there(source: String): Boolean {
        val (id, at) = known().optJSONArray(source)?.let { it.getString(0) to it.getLong(1) } ?: return false
        return takes[id] != null || songs.all.any { song -> song.takes.any { it.recorded == stamp(at) } }
    }

    private fun note(source: String, take: Take) {
        try { list.replace(known().put(source, JSONArray(listOf(take.id, take.started))).toString()) } catch (error: IOException) { Log.w("zong", "what's added can't be noted", error) }
    }

    private fun recordedAt(file: File): Long? = try {
        MediaMetadataRetriever().use { it.setDataSource(file.path); made(it.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DATE)) }
    } catch (_: RuntimeException) { null }  // it says nothing of itself

    private fun changedAt(file: Uri): Long? = try {
        app.contentResolver.query(file, arrayOf(DocumentsContract.Document.COLUMN_LAST_MODIFIED), null, null, null)?.use { if (it.moveToFirst()) it.getLong(0) else null }?.takeIf { it > 0 }
    } catch (_: RuntimeException) { null }  // whoever has it doesn't say

    companion object {
        private val MADE = DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss[.SSS]X")
        private val EARLIEST = Instant.parse("1980-01-01T00:00:00Z")  // what has no date often says 1904, or 1970

        /** When a recording says it was made. */
        fun made(said: String?): Long? = try { said?.let { OffsetDateTime.parse(it, MADE).toInstant() }?.takeIf { it > EARLIEST && it < Instant.now() }?.toEpochMilli() } catch (_: DateTimeException) { null }

        fun leftOut(why: List<LeftOut>, of: Int): String =
            if (of == 1) "It ${why[0].one}." else LeftOut.entries.mapNotNull { one -> why.count { it == one }.takeIf { it > 0 }?.let { "$it ${if (it == 1) one.one else one.more}" } }.joinToString(", ") + "."
    }
}
