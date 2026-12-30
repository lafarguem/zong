package io.github.lafarguem.zong.sound

import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import uniffi.zong_core.head
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.ShortBuffer
import java.nio.channels.FileChannel

private const val HEAD = 44  // of a WAV, in bytes
const val KEPT_RATE = 48_000  // of what's kept of songs' originals: the only one Opus is recorded at
private const val KEPT_BITS = 96_000  // a second
private const val SHARED_BITS = 128_000  // a second, for each side

/** A recording, decoded: its samples stay in a file, not in memory. */
class Decoded(val rate: Int, val channels: Int, val wav: File, private val samples: ShortBuffer) {
    val frames get() = samples.limit() / channels
    val seconds get() = frames.toDouble() / rate

    /** Only what's from `start` to `end`, in seconds. */
    fun part(start: Double, end: Double): Decoded {
        val (from, to) = listOf(start, end).map { (it * rate).toInt().coerceIn(0, frames) * channels }
        return Decoded(rate, channels, wav, (samples.duplicate().position(from).limit(to) as ShortBuffer).slice())
    }

    /** The sample at this frame, on the left (0) or the right (1). */
    fun at(frame: Int, side: Int): Short = if (frame < frames) samples.get(frame * channels + minOf(side, channels - 1)) else 0
}

private fun samples(wav: File) = RandomAccessFile(wav, "r").use { it.channel.map(FileChannel.MapMode.READ_ONLY, 0, it.length()) }.order(ByteOrder.LITTLE_ENDIAN)

/** Decodes a recording, next to it in `cache` for the next time. Waits. */
fun decoded(file: File, cache: File): Decoded {
    cache.mkdirs()
    val whole = cache.resolve("${file.parentFile!!.name}-${file.name}-${file.lastModified()}.wav")
    if (!whole.exists()) {
        val part = cache.resolve("${whole.name}.part")
        try { decode(file, part); part.renameTo(whole) } finally { part.delete() }
    }
    whole.setLastModified(System.currentTimeMillis())
    // Only the latest few are kept: a song takes 40 MB.
    cache.listFiles().orEmpty().sortedByDescending(File::lastModified).drop(8).forEach(File::delete)
    return opened(whole)
}

/** One that's a WAV already. */
fun opened(wav: File): Decoded {
    val sound = samples(wav)
    return Decoded(sound.getInt(24), sound.getShort(22).toInt(), wav, (sound.position(HEAD) as ByteBuffer).slice().order(ByteOrder.LITTLE_ENDIAN).asShortBuffer())
}

/** Samples as 16 bits: a WAV's come as they're written in it, which can be in more. */
fun sixteen(from: ByteBuffer, encoding: Int): ByteBuffer {
    from.order(ByteOrder.LITTLE_ENDIAN)
    val (bytes, next) = when (encoding) {
        AudioFormat.ENCODING_PCM_8BIT -> 1 to { ((from.get().toInt() and 0xff) - 128 shl 8).toShort() }
        AudioFormat.ENCODING_PCM_24BIT_PACKED -> 3 to { from.get(); from.getShort() }
        AudioFormat.ENCODING_PCM_32BIT -> 4 to { from.getShort(); from.getShort() }
        AudioFormat.ENCODING_PCM_FLOAT -> 4 to { (from.getFloat().coerceIn(-1f, 1f) * Short.MAX_VALUE).toInt().toShort() }
        else -> return from
    }
    val to = ByteBuffer.allocate(from.remaining() / bytes * Short.SIZE_BYTES).order(ByteOrder.LITTLE_ENDIAN)
    while (to.hasRemaining()) to.putShort(next())
    return to.flip() as ByteBuffer
}

/** Makes a WAV of any recording. Waits. */
fun decode(file: File, wav: File) {
    val from = MediaExtractor()
    var codec: MediaCodec? = null
    try {
        from.setDataSource(file.path)
        val track = (0 until from.trackCount).find { from.getTrackFormat(it).getString(MediaFormat.KEY_MIME)!!.startsWith("audio/") } ?: throw IOException("there's no sound in it")
        from.selectTrack(track)
        val format = from.getTrackFormat(track)
        codec = MediaCodec.createDecoderByType(format.getString(MediaFormat.KEY_MIME)!!)
        codec.configure(format, null, null, 0)
        codec.start()
        var out = format
        val info = MediaCodec.BufferInfo()
        wav.outputStream().channel.use { to ->
            to.write(ByteBuffer.allocate(HEAD))
            var read = false
            while (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM == 0) {
                while (!read) {  // all it can take
                    val index = codec.dequeueInputBuffer(0)
                    if (index < 0) break
                    val size = from.readSampleData(codec.getInputBuffer(index)!!, 0)
                    read = size < 0
                    codec.queueInputBuffer(index, 0, maxOf(size, 0), if (read) 0 else from.sampleTime, if (read) MediaCodec.BUFFER_FLAG_END_OF_STREAM else 0)
                    from.advance()
                }
                val index = codec.dequeueOutputBuffer(info, 5_000)
                if (index == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) out = codec.outputFormat
                if (index >= 0) { to.write(sixteen(codec.getOutputBuffer(index)!!, out.getInteger(MediaFormat.KEY_PCM_ENCODING, AudioFormat.ENCODING_PCM_16BIT))); codec.releaseOutputBuffer(index, false) }
            }
        }
        head(wav.path, out.getInteger(MediaFormat.KEY_SAMPLE_RATE).toUInt(), out.getInteger(MediaFormat.KEY_CHANNEL_COUNT).toUInt())
    } catch (error: RuntimeException) {  // what the decoder throws
        throw IOException("it can't be played", error)
    } finally { codec?.release(); from.release() }
}

/** Makes a small file (Opus) of a WAV of one side, at KEPT_RATE. Waits. */
fun encode(wav: File, to: File) =
    encode(wav, to, MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_OPUS, KEPT_RATE, 1).apply { setInteger(MediaFormat.KEY_BIT_RATE, KEPT_BITS) }, MediaMuxer.OutputFormat.MUXER_OUTPUT_OGG)

/** Makes an m4a (AAC) of a WAV: any app plays it. Waits. */
fun compress(wav: File, to: File) {
    val (rate, sides) = opened(wav).run { rate to channels }
    encode(wav, to, MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, rate, sides).apply {
        setInteger(MediaFormat.KEY_BIT_RATE, SHARED_BITS * sides)
        setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
    }, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
}

private fun encode(wav: File, to: File, format: MediaFormat, container: Int) {
    val frame = format.getInteger(MediaFormat.KEY_CHANNEL_COUNT) * Short.SIZE_BYTES
    val rate = format.getInteger(MediaFormat.KEY_SAMPLE_RATE)
    val sound = (samples(wav).position(HEAD) as ByteBuffer).slice()
    val codec = MediaCodec.createEncoderByType(format.getString(MediaFormat.KEY_MIME)!!)
    val muxer = MediaMuxer(to.path, container)
    try {
        codec.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
        codec.start()
        val info = MediaCodec.BufferInfo()
        var (track, given) = -1 to false
        while (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM == 0) {
            while (!given) {
                val index = codec.dequeueInputBuffer(0)
                if (index < 0) break
                val room = codec.getInputBuffer(index)!!
                val (at, size) = sound.position() to minOf(room.remaining() / frame * frame, sound.remaining())
                room.put(sound.slice(at, size))
                sound.position(at + size)
                given = !sound.hasRemaining()
                codec.queueInputBuffer(index, 0, size, at / frame * 1_000_000L / rate, if (given) MediaCodec.BUFFER_FLAG_END_OF_STREAM else 0)
            }
            val index = codec.dequeueOutputBuffer(info, 5_000)
            if (index == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) { track = muxer.addTrack(codec.outputFormat); muxer.start() }
            if (index >= 0) {
                if (info.size > 0 && info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG == 0) muxer.writeSampleData(track, codec.getOutputBuffer(index)!!, info)
                codec.releaseOutputBuffer(index, false)
            }
        }
        muxer.stop()
    } catch (error: RuntimeException) { throw IOException("it couldn't be written", error) } finally { codec.release(); muxer.release() }
}
