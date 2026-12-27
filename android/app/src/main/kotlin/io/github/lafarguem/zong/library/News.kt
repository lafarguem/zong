package io.github.lafarguem.zong.library

import android.content.SharedPreferences
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.edit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONException
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/** Whether there's a newer Zong than this one, `version`: GitHub is asked once a day, as the app is opened. It's downloaded from there, by you. */
class News(val version: String, private val settings: SharedPreferences, private val scope: CoroutineScope) {
    private var latest by mutableStateOf(settings.getString("latest", null))
    private var seen by mutableStateOf(settings.getString("latest-seen", null))

    /** The newer one, if there is one. */
    val out get() = latest?.takeIf { newer(it, version) }

    /** …and it hasn't been seen in Settings yet. */
    val unseen get() = out != null && out != seen

    fun see() {
        seen = out ?: return
        settings.edit { putString("latest-seen", seen) }
    }

    fun look() {
        val now = System.currentTimeMillis()
        if (now - settings.getLong("looked", 0) in 0 until DAY) return
        scope.launch {
            val found = try { withContext(Dispatchers.IO) { released(ask()) } } catch (_: IOException) { return@launch } catch (_: JSONException) { return@launch }  // the next time
            settings.edit { putLong("looked", now); putString("latest", found) }
            latest = found
        }
    }

    private fun ask(): String {
        val connection = URL("https://api.github.com/repos/lafarguem/zong/releases/latest").openConnection() as HttpURLConnection
        connection.connectTimeout = 10_000
        connection.readTimeout = 10_000
        connection.setRequestProperty("User-Agent", "zong")
        try { return connection.inputStream.use { it.reader().readText() } } finally { connection.disconnect() }
    }

    companion object {
        const val PAGE = "https://github.com/lafarguem/zong/releases/latest"
        private const val DAY = 24 * 3600 * 1000L

        /** The version of what GitHub says is the latest release, if the phone's app is in it. */
        fun released(said: String): String? {
            val release = JSONObject(said)
            val files = release.getJSONArray("assets")
            return release.getString("tag_name").removePrefix("v").takeIf { (0 until files.length()).any { files.getJSONObject(it).getString("name").endsWith(".apk") } }
        }

        fun newer(one: String, other: String): Boolean {
            val (a, b) = listOf(one, other).map { it.split(".").map { part -> part.toIntOrNull() ?: return false } }
            return a.zip(b).firstOrNull { (x, y) -> x != y }?.let { (x, y) -> x > y } ?: (a.size > b.size)
        }
    }
}
