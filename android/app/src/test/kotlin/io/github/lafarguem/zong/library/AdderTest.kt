package io.github.lafarguem.zong.library

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.Instant

class AdderTest {
    @Test fun `a recording is of when it says it was made, if it does`() {
        assertEquals(Instant.parse("2026-03-04T18:30:05Z").toEpochMilli(), Adder.made("20260304T183005.000Z"))
        for (said in listOf(null, "2019", "19040101T000000.000Z", "29990101T000000.000Z")) assertNull(Adder.made(said))
    }

    @Test fun `what's left out is counted`() {
        assertEquals("It can't be read.", Adder.leftOut(listOf(LeftOut.Unreadable), 1))
        assertEquals("2 were already added, 1 is silent.", Adder.leftOut(listOf(LeftOut.Silent, LeftOut.Already, LeftOut.Already), 5))
    }
}
