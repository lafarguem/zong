package io.github.lafarguem.zong.library

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class SharerTest {
    @get:Rule val folder = TemporaryFolder()
    private fun file(vararg bytes: Int) = folder.newFile().apply { writeBytes(ByteArray(bytes.size) { bytes[it].toByte() }) }
    private val sound = intArrayOf(0xff, 0xfb, 0x90, 0x00, 1, 2, 3, 4, 5, 6, 7, 8)

    @Test fun `a file is called as its take is, but for what a name can't have`() {
        assertEquals("Harbor Lights (take 3)", Sharer.named("Harbor Lights (take 3)"))
        assertEquals("AC-DC- live- (2026-06-01 20-00)", Sharer.named("AC/DC: live? (2026-06-01 20:00)"))
        assertEquals("Take", Sharer.named("..."))
    }

    @Test fun `a recording is what's in it`() {
        assertEquals(Sound.Wav, Sharer.soundOf(file('R'.code, 'I'.code, 'F'.code, 'F'.code)))
        assertEquals(Sound.Mp3, Sharer.soundOf(file('I'.code, 'D'.code, '3'.code, 4)))
        assertEquals(Sound.Mp3, Sharer.soundOf(file(*sound)))
        assertEquals(Sound.Other, Sharer.soundOf(file(0, 0, 0, 0x20)))
        assertEquals(Sound.Other, Sharer.soundOf(file()))
    }

    @Test fun `what's shared doesn't say what Zong heard in it`() {
        val tag = intArrayOf('I'.code, 'D'.code, '3'.code, 4, 0, 0, 0, 0, 1, 2) + IntArray(130) { 'x'.code }  // 1 x 128 + 2 bytes
        for (mp3 in listOf(file(*tag, *sound), file(*sound))) {
            val to = folder.newFile()
            Sharer.untagged(mp3, to)
            assertArrayEquals(file(*sound).readBytes(), to.readBytes())
        }
    }
}
