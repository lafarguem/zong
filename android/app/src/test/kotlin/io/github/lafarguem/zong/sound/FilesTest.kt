package io.github.lafarguem.zong.sound

import android.media.AudioFormat
import org.junit.Assert.assertEquals
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder

class FilesTest {
    private fun of(size: Int, fill: ByteBuffer.() -> Unit) = ByteBuffer.allocate(size).order(ByteOrder.LITTLE_ENDIAN).apply(fill).flip() as ByteBuffer
    private fun samples(from: ByteBuffer, encoding: Int) = sixteen(from, encoding).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer().let { all -> List(all.remaining()) { all.get(it).toInt() } }

    @Test fun `samples of any size are heard the same`() {
        val same = listOf(0, 16384, -16384)
        assertEquals(same, samples(of(6) { for (x in same) putShort(x.toShort()) }, AudioFormat.ENCODING_PCM_16BIT))
        assertEquals(same, samples(of(9) { for (x in same) { put(7); putShort(x.toShort()) } }, AudioFormat.ENCODING_PCM_24BIT_PACKED))
        assertEquals(same, samples(of(12) { for (x in same) putInt(x shl 16) }, AudioFormat.ENCODING_PCM_32BIT))
        assertEquals(same, samples(of(3) { for (x in same) put(((x shr 8) + 128).toByte()) }, AudioFormat.ENCODING_PCM_8BIT))
        assertEquals(listOf(0, 16383, -32767), samples(of(12) { putFloat(0f); putFloat(.5f); putFloat(-2f) }, AudioFormat.ENCODING_PCM_FLOAT))
    }
}
