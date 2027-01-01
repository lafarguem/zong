package io.github.lafarguem.zong.library

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import uniffi.zong_core.Heard
import uniffi.zong_core.HeardWord
import uniffi.zong_core.sheets
import java.io.File

class OriginalTest {
    private val sung = listOf("the harbor lights are low tonight", "and i am going home", "oh the tide the rising tide", "carry me along")

    /** A word every half second, a line every five. */
    private fun original(): Original {
        val words = sung.flatMapIndexed { i, line -> line.split(" ").mapIndexed { j, word -> HeardWord(word, 5.0 * i + 0.5 * j, 5.0 * i + 0.5 * j + 0.4, i.toUInt()) } }
        val melody = Heard(sung, words, emptyList(), null).json()
        return Original.of("Harbor Lights", File("nowhere"), JSONObject().put("melody", melody).put("contour", JSONArray(List(1000) { JSONObject.NULL })))
    }

    private fun sheet(vararg lines: String, id: Int = 1) = JSONObject().put("id", id).put("trackName", "Harbor Lights").put("artistName", "The Tide").put("albumName", "Low Water")
        .put("duration", 20).put("instrumental", false).put("plainLyrics", lines.joinToString("\n"))
        .put("syncedLyrics", lines.withIndex().joinToString("\n") { (i, line) -> "[00:%02d.00] %s".format(5 * i, line) })

    private val right = sheet("The harbor lights are low tonight", "And I am going home", "Oh, the tide, the rising tide", "Carry me along")
    private fun read(vararg one: JSONObject) = sheets(JSONArray(one.toList()).toString())!!

    @Test fun `the lyrics are those of what's sung, however many there are`() {
        val found = read(sheet("Something else entirely", "With nothing in common", "Whatever it says", "Nobody sang any", id = 2), right)
        assertEquals("1", original().likeliest(found, null)!!.id.toString())
        assertNull(original().likeliest(found.take(1), null))
    }

    @Test fun `they're written as the Mac writes them`() {
        val original = original()
        assertTrue(original.write(read(right).single()))
        val kept = original.json.getJSONObject("lyrics")
        assertEquals("https://lrclib.net/api/get/1", kept.getString("from"))
        assertEquals("Harbor Lights" to "The Tide", kept.getString("title") to kept.getString("artist"))
        assertEquals(listOf(0.0, 5.0, 10.0, 15.0), List(4) { kept.getJSONArray("since").getDouble(it) })
        assertEquals("Harbor Lights by The Tide, on LRCLIB", original.whose)
        assertEquals("Oh, the tide, the rising tide", original.text.lines()[2])
    }

    @Test fun `correcting them keeps when the others are sung`() {
        val original = original().apply { write(read(right).single()) }
        assertTrue(original.edit(original.text.replace("low tonight", "low, tonight") + "\nNa na"))
        val kept = original.json.getJSONObject("lyrics")
        assertEquals("The harbor lights are low, tonight", kept.getJSONArray("text").getString(0))
        assertEquals(5.0, kept.getJSONArray("since").getDouble(1), 0.0)
        assertTrue(kept.getJSONArray("since").isNull(4))
        assertTrue(original.corrected)
        assertEquals("Harbor Lights by The Tide, on LRCLIB, corrected", original.whose)
    }

    @Test fun `what isn't sung is kept, and said not to be`() {
        val original = original()
        assertFalse(original.write(read(sheet("Something else entirely", "With nothing in common", "Whatever it says", "Nobody sang any")).single()))
        assertFalse(original.sung)
        assertEquals("Something else entirely", original.text.lines()[0])
    }

    @Test fun `without any, what's heard is corrected, and it's yours`() {
        val original = original()
        assertNull(original.whose)
        assertTrue(original.edit(original.text.replace("harbor", "Harbor")))
        assertEquals("Yours", original.whose)
    }
}
