package io.github.lafarguem.zong.sound

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LoudnessTest {
    @Test fun `what's shown goes on evenly though levels come in bursts`() {
        val loudness = Loudness()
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
        val loudness = Loudness()
        repeat(100) { loudness.add(it / 100f) }
        assertTrue(loudness.glide(3f, 0.01f) > 97)
        assertEquals(0.99f, loudness.level(99), 0f)
        assertEquals(0f, loudness.level(100), 0f)
    }
}
