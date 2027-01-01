package io.github.lafarguem.zong.library

import android.net.Uri
import org.json.JSONException
import uniffi.zong_core.Named
import uniffi.zong_core.Sheet
import uniffi.zong_core.allButLast
import uniffi.zong_core.sheets
import uniffi.zong_core.songsNamed

// Songs' lyrics as they're written, on lrclib.net, as the Mac gets them (lrclib.py). All this waits, and throws IOException when it can't be reached.

private const val API = "https://lrclib.net/api/search"
private const val SUGGESTED = 6u  // songs, for a name being typed

/** The lyrics of the song called that, by that artist if they're known. */
fun lyricsOf(title: String, artist: String?): List<Sheet> = found("track_name=${Uri.encode(title)}" + artist?.let { "&artist_name=${Uri.encode(it)}" }.orEmpty())

/** The lyrics of the songs whose title, artist or album has what's typed. */
fun lyricsFor(typed: String): List<Sheet> = found("q=${Uri.encode(typed)}")

/** For when there are none of that title by that artist: theirs whose title or album is about that, then others' of that title. */
fun lyricsNear(title: String, artist: String): List<Sheet> = lyricsFor("$artist $title") + lyricsOf(title, null)

/** The songs it may be the start of the name of. */
fun songsNamed(typed: String): List<Named> {
    fun ask(what: String) = read("$API?q=${Uri.encode(what)}")
    val answers = listOf(ask(typed))
    val found = songsNamed(answers, typed, SUGGESTED)
    val shorter = if (found.size < SUGGESTED.toInt()) allButLast(typed) else null
    return if (shorter == null) found else songsNamed(answers + ask(shorter), typed, SUGGESTED)
}

private fun found(asked: String) = sheets(read("$API?$asked")) ?: throw JSONException("not lyrics")

val Sheet.link get() = "https://lrclib.net/api/get/$id"
