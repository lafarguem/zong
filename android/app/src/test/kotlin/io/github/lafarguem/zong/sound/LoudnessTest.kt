package io.github.lafarguem.zong.sound

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LoudnessTest {
    private val loudness = Loudness()

    @Test fun `what's shown goes on evenly though levels come in bursts`() {
        var shown = 0f
        val steps = mutableListOf<Float>()
        for (frame in 0 until 600) {  // 5 s at 120 frames a second
            val due = frame * Loudness.EACH_SECOND / 120 / 2 * 2  // two at a time
            while (loudness.count < due) loudness.add(0.5f)
            val next = loudness.glide(shown, 1 / 120f)
            if (frame > 120) steps += next - shown
            shown = next
            assertTrue(shown <= loudness.count)
        }
        assertEquals(1f / 6, steps.average().toFloat(), 0.005f)
        assertTrue("${steps.min()} to ${steps.max()}", steps.min() > 0.13f && steps.max() < 0.2f)
    }

    @Test fun `it catches up at once after a while unseen`() {
        repeat(100) { loudness.add(0f) }
        assertTrue(loudness.glide(3f, 0.01f) > 97)
    }

    @Test fun `a bar is as high as it got loud, and stays so`() {
        for (level in listOf(0.25f, 1f, 0f, 0.25f)) loudness.add(level)
        assertEquals(listOf(0f, 1f, 0.125f, 0f), (-1..2).map(loudness::height))
        repeat(500) { loudness.add(0.5f) }
        assertEquals(listOf(1f, 0.125f), (0..1).map(loudness::height))
    }
}
