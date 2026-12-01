package app.melobox.player.sound

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor.AudioFormat
import androidx.media3.common.util.UnstableApi
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.sin
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(UnstableApi::class)
class EqAudioProcessorTest {

    private fun pcm16(frames: Int, channels: Int = 2, amp: Double = 0.25): ByteBuffer {
        val b = ByteBuffer.allocateDirect(frames * channels * 2).order(ByteOrder.nativeOrder())
        for (i in 0 until frames) {
            val s = (amp * sin(2 * PI * 1000 * i / 44_100) * 32767).toInt().toShort()
            repeat(channels) { b.putShort(s) }
        }
        b.flip()
        return b
    }

    private fun run(p: EqAudioProcessor, input: ByteBuffer): ByteBuffer {
        p.queueInput(input)
        return p.output
    }

    private fun configured(encoding: Int = C.ENCODING_PCM_16BIT) = EqAudioProcessor().apply {
        configure(AudioFormat(44_100, 2, encoding))
        flush()
    }

    @Test
    fun flatEqPassesSamplesUnchanged() {
        val p = configured().apply { params = EqParams(enabled = true) }
        val input = pcm16(1000)
        val expected = input.duplicate()
        val out = run(p, input)
        assertEquals(expected.remaining(), out.remaining())
        while (expected.hasRemaining()) assertEquals(expected.get(), out.get())
    }

    @Test
    fun boostRaisesLevelOf16BitAudio() {
        val p = configured().apply { params = EqParams(enabled = true, bands = List(10) { if (it == 5) 6f else 0f }) }
        val out = run(p, pcm16(44_100))
        var maxIn = 0
        var maxOut = 0
        val input = pcm16(44_100)
        while (out.hasRemaining()) {
            maxOut = maxOf(maxOut, kotlin.math.abs(out.getShort().toInt()))
            maxIn = maxOf(maxIn, kotlin.math.abs(input.getShort().toInt()))
        }
        val ratioDb = 20 * kotlin.math.log10(maxOut.toDouble() / maxIn)
        assertEquals(6.0, ratioDb, 0.3)
    }

    @Test
    fun floatPcmIsProcessed() {
        val p = configured(C.ENCODING_PCM_FLOAT).apply { params = EqParams(enabled = true, preampDb = -6f) }
        val b = ByteBuffer.allocateDirect(8 * 2).order(ByteOrder.nativeOrder())
        repeat(4) { b.putFloat(0.5f) }
        b.flip()
        val out = run(p, b)
        assertEquals(0.25f, out.getFloat(), 0.01f)
    }

    @Test
    fun unsupportedEncodingMakesProcessorInactive() {
        val p = EqAudioProcessor()
        p.configure(AudioFormat(44_100, 2, C.ENCODING_PCM_24BIT))
        assertFalse(p.isActive)
        val q = EqAudioProcessor()
        q.configure(AudioFormat(44_100, 2, C.ENCODING_PCM_16BIT))
        assertTrue(q.isActive)
    }
}
