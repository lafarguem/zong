package io.github.lafarguem.zong.library

import io.github.lafarguem.zong.sound.Moment
import io.github.lafarguem.zong.sound.before
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import uniffi.zong_core.Heard
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs
import kotlin.random.Random

class ReplayedTest {
    private val random = Random(7)
    private val tune = List(60) { Triple(it * 0.5, it * 0.5 + 0.4, random.nextInt(-12, 1).toFloat()) }  // half a minute that doesn't repeat itself

    /** Its singer's pitch, from `after` s in, `by` semitones higher. */
    private fun sung(after: Double, by: Float) = MutableList<Float?>(((after + 31) / 0.02).toInt()) { null }.also { all ->
        for ((start, end, pitch) in tune) for (i in ((start + after) / 0.02).toInt() until ((end + after) / 0.02).toInt()) all[i] = pitch + by
    }

    private fun packed(pitches: List<Float?>) = ByteBuffer.allocate(4 * pitches.size).order(ByteOrder.LITTLE_ENDIAN).apply { for (one in pitches) putFloat(one ?: Float.NaN) }.array()

    private fun original(): Original {
        val words = JSONArray(tune.take(4).mapIndexed { i, (start, end, _) -> JSONArray(listOf("word$i", start, end)) })
        return Original.of("Harbor Lights", File("nowhere"), JSONObject()
            .put("melody", Heard(emptyList(), emptyList(), emptyList(), null).json())
            .put("contour", JSONArray(sung(0.0, 0f).map { it?.toDouble() ?: JSONObject.NULL }))
            .put("lyrics", JSONObject().put("lines", JSONArray().put(JSONObject().put("text", "word0 word1 word2 word3").put("start", 0.0).put("end", 1.9).put("words", words)))))
    }

    @Test fun `the melody and its words are laid along a take, where it's sung`() {
        val mine = sung(after = 5.0, by = 0.3f)  // it starts later than the recording, and a little over its notes
        val replayed = original().replayed(packed(mine), null)
        assertEquals(mine, replayed.sung)
        assertEquals(0.3f, replayed.lean, 0.05f)
        val apart = mine.indices.mapNotNull { i -> mine[i]?.let { pitch -> replayed.tune.contour.getOrNull(i)?.let { abs(pitch - it) } } }
        assertTrue("${apart.size}", apart.size > 0.8 * mine.count { it != null })
        assertEquals(0.3f, apart.sorted()[apart.size / 2], 0.05f)
        assertEquals("word0 word1 word2 word3", replayed.tune.lyrics.single().text)
        assertEquals(5.0, replayed.tune.lyrics.single().start, 0.2)
    }

    @Test fun `what the Mac says of a take is read`() {
        val said = JSONObject("""{"lines": [{"text": "low", "start": 1, "end": 2, "words": [["low", 1, 2]]}], "notes": null, "lean": -0.2,
            "contour": {"hop": 0.02, "pitch": [null, -3]}, "sung": {"hop": 0.02, "pitch": [-3.5, null]}}""")
        val replayed = Replayed.of(said)
        assertEquals(listOf(null, -3f), replayed.tune.contour)
        assertEquals(listOf(-3.5f, null), replayed.sung)
        assertEquals(emptyList<Any>(), replayed.tune.notes)
        assertEquals("low", replayed.tune.lyrics.single().text)
        assertEquals(-0.2f, replayed.lean, 0f)
    }

    @Test fun `only what was sung before then is picked`() {
        val trace = listOf(1.0, 2.0, 2.0, 3.0).map { Moment(it, 0f, null, true) }
        assertEquals(listOf(0, 0, 1, 3, 4), listOf(0.0, 1.0, 1.5, 2.5, 9.0).map { trace.before(it).size })
        assertEquals(1, trace.before(2.0).size)
    }
}
