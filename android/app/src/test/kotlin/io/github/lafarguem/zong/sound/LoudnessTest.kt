package io.github.lafarguem.zong.sound

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class LoudnessTest {
    private val loudness = Loudness()

    @Test fun `what's shown goes on evenly though levels come in bursts`() {
        var shown = 0f
        val steps = mutableListOf<Float>()
        for (frame in 0 until 600) {  // 5 s at 120 frames a second
            val due = frame * Loudness.EACH_SECOND / 120 / 2 * 2  // two at a time
            while (loudness.count < due) loudness.add(0.5f)
            val next = loudness.flow(shown, 1 / 120f)
            if (frame > 120) steps += next - shown
            shown = next
            assertTrue(shown <= loudness.count)
        }
        assertEquals(1f / 6, steps.average().toFloat(), 0.005f)
        assertTrue("${steps.min()} to ${steps.max()}", steps.min() > 0.13f && steps.max() < 0.2f)
    }

    @Test fun `it catches up at once after a while unseen`() {
        repeat(100) { loudness.add(0f) }
        assertTrue(loudness.flow(3f, 0.01f) > 97)
    }

    @Test fun `a sound goes from bar to bar without a jump`() {
        repeat(100) { loudness.add(if (it in 60..69) 1f else 0f) }
        fun bars(shown: Float) = (0 until 40).map { loudness.height(it, shown) }
        assertEquals(1f, bars(90f).max(), 0.001f)
        assertEquals(bars(90f).dropLast(1), bars(92f).drop(1))  // a bar further two levels later
        for (step in 0 until 60) {  // 120 frames a second
            val (now, next) = bars(80 + step / 6f) to bars(80 + (step + 1) / 6f)
            assertTrue(now.zip(next).all { (a, b) -> abs(a - b) < 0.15f })
        }
    }

    @Test fun `there's nothing before the take, and a steady sound is drawn as loud as it is`() {
        repeat(20) { loudness.add(1f) }
        assertEquals(listOf(1f, 1f, 0f), listOf(0, 9, 10).map { loudness.begun(it, 20f) })
        assertEquals(1f, loudness.height(0, 20f), 0.001f)
        assertEquals(0f, loudness.height(11, 20f), 0.001f)
    }
}
