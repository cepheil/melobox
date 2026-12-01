package app.melobox.transcode

import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Runs on the phone: real libopus, real MediaCodec. Each source is transcoded, then decoded
 * back with the system Opus decoder; outputs stay in the test app's files dir for ffprobe.
 */
@RunWith(AndroidJUnit4::class)
class TranscoderDeviceTest {
    private val ctx = InstrumentationRegistry.getInstrumentation().targetContext
    private val testCtx = InstrumentationRegistry.getInstrumentation().context

    private fun asset(name: String): File = File(ctx.cacheDir, name).also { f ->
        testCtx.assets.open(name).use { input -> f.outputStream().use { input.copyTo(it) } }
    }

    private fun run(name: String, bitrate: Int = 160): Pair<File, TranscodeResult> {
        val out = File(ctx.getExternalFilesDir(null), name.substringBeforeLast('.') + ".opus")
        val started = System.nanoTime()
        val r = runBlocking { Transcoder(ctx).toOpus(asset(name), out, bitrate, listOf("TITLE" to "Тест $name", "ARTIST" to "Melobox")) }
        android.util.Log.i("TranscoderDeviceTest", "$name: ${r.durationMs} ms of audio in ${(System.nanoTime() - started) / 1_000_000} ms, ${r.bytes} bytes, ${r.loudnessLufs} LUFS")
        return out to r
    }

    /** Duration (µs of decoded PCM at 48 kHz) as the system decoder sees it, and the header's pre-skip honoured. */
    private fun decodedFrames(file: File): Long {
        val ex = MediaExtractor()
        ex.setDataSource(file.path)
        ex.selectTrack(0)
        val fmt = ex.getTrackFormat(0)
        assertEquals(MediaFormat.MIMETYPE_AUDIO_OPUS, fmt.getString(MediaFormat.KEY_MIME))
        val codec = MediaCodec.createDecoderByType(MediaFormat.MIMETYPE_AUDIO_OPUS)
        codec.configure(fmt, null, null, 0)
        codec.start()
        val info = MediaCodec.BufferInfo()
        var frames = 0L
        var inDone = false
        val channels = fmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
        while (true) {
            if (!inDone) {
                val i = codec.dequeueInputBuffer(10_000)
                if (i >= 0) {
                    val n = ex.readSampleData(codec.getInputBuffer(i)!!, 0)
                    if (n < 0) { codec.queueInputBuffer(i, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM); inDone = true }
                    else { codec.queueInputBuffer(i, 0, n, ex.sampleTime, 0); ex.advance() }
                }
            }
            val o = codec.dequeueOutputBuffer(info, 10_000)
            if (o >= 0) {
                frames += info.size / 2 / channels
                codec.releaseOutputBuffer(o, false)
                if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) break
            }
        }
        codec.release(); ex.release()
        return frames
    }

    @Test
    fun cdFlacToOpus() {
        val (out, r) = run("chord_44k.flac")
        assertEquals(6000.0, r.durationMs.toDouble(), 1.0)
        // ffmpeg's ebur128 filter measures the source at -9.6 LUFS.
        assertEquals(-9.6, r.loudnessLufs!!, 0.3)
        // VBR on these pure synthetic tones lands near 270 kbps, same as ffmpeg -c:a libopus -b:a 160k.
        assertTrue("size ${r.bytes}", r.bytes in 60_000L..260_000L)
        // The system decoder may or may not apply pre-skip/end trim; it must be within one packet + lookahead.
        val frames = decodedFrames(out)
        assertTrue("decoded $frames", frames in 288_000L - 1000..288_000L + 2000)
    }

    @Test
    fun hiResFlacIsDownsampled() {
        val (out, r) = run("hires_96k.flac", bitrate = 128)
        assertEquals(3000.0, r.durationMs.toDouble(), 1.0)
        assertTrue(decodedFrames(out) in 144_000L - 1000..144_000L + 2000)
    }

    @Test
    fun wavKeepsItsLengthAndLoudness() {
        // 3 s, 1 kHz stereo sine at -23 dBFS written as 16-bit WAV: -23 LUFS by definition.
        val rate = 44100
        val frames = rate * 3
        val wav = File(ctx.cacheDir, "sine.wav")
        java.io.DataOutputStream(wav.outputStream().buffered()).use { o ->
            fun le32(v: Int) = o.writeInt(Integer.reverseBytes(v))
            fun le16(v: Int) = o.writeShort(java.lang.Short.reverseBytes(v.toShort()).toInt())
            o.writeBytes("RIFF"); le32(36 + frames * 4); o.writeBytes("WAVEfmt ")
            le32(16); le16(1); le16(2); le32(rate); le32(rate * 4); le16(4); le16(16)
            o.writeBytes("data"); le32(frames * 4)
            val amp = 32767 * Math.pow(10.0, -23.0 / 20)
            for (i in 0 until frames) {
                val v = (amp * Math.sin(2 * Math.PI * 1000 * i / rate)).toInt()
                le16(v); le16(v)
            }
        }
        val out = File(ctx.getExternalFilesDir(null), "sine.opus")
        val r = runBlocking { Transcoder(ctx).toOpus(wav, out, 160, emptyList()) }
        assertEquals(3000.0, r.durationMs.toDouble(), 1.0)
        assertEquals(-23.0, r.loudnessLufs!!, 0.2)
        assertTrue(decodedFrames(out) in 144_000L - 1000..144_000L + 2000)
    }

    @Test
    fun alacUsesOurDecoder() {
        val (out, r) = run("s24_stereo.m4a")
        assertEquals(200.0, r.durationMs.toDouble(), 1.0)
        assertTrue(out.length() > 1000)
    }
}
