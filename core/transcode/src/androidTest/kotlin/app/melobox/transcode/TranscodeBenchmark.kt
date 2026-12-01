package app.melobox.transcode

import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.io.DataOutputStream
import java.io.File
import java.io.FileOutputStream
import kotlin.math.PI
import kotlin.math.sin
import kotlin.random.Random
import kotlinx.coroutines.runBlocking
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Speed on a real phone: a 4-minute music-like WAV (chords, a beat, some noise) through the
 * whole pipeline. Not a pass/fail test; read the numbers in logcat (tag TranscodeBenchmark).
 * Run alone: -e class app.melobox.transcode.TranscodeBenchmark
 */
@RunWith(AndroidJUnit4::class)
class TranscodeBenchmark {
    private val ctx = InstrumentationRegistry.getInstrumentation().targetContext

    private fun wav(rate: Int, seconds: Int): File {
        val f = File(ctx.cacheDir, "bench_${rate}_$seconds.wav")
        if (f.exists()) return f
        val frames = rate * seconds
        val rnd = Random(1)
        DataOutputStream(FileOutputStream(f).buffered(1 shl 16)).use { o ->
            fun le32(v: Int) = o.writeInt(Integer.reverseBytes(v))
            fun le16(v: Int) = o.writeShort(java.lang.Short.reverseBytes(v.toShort()).toInt())
            o.writeBytes("RIFF"); le32(36 + frames * 4); o.writeBytes("WAVEfmt ")
            le32(16); le16(1); le16(2); le32(rate); le32(rate * 4); le16(4); le16(16)
            o.writeBytes("data"); le32(frames * 4)
            val chords = listOf(doubleArrayOf(220.0, 277.2, 329.6), doubleArrayOf(196.0, 246.9, 293.7), doubleArrayOf(174.6, 220.0, 261.6))
            for (i in 0 until frames) {
                val t = i.toDouble() / rate
                val c = chords[(t / 2).toInt() % chords.size]
                val beat = if ((t * 2) % 1.0 < 0.05) (rnd.nextDouble() - 0.5) * 0.6 else 0.0
                var l = beat + (rnd.nextDouble() - 0.5) * 0.02
                var r = beat + (rnd.nextDouble() - 0.5) * 0.02
                for ((k, hz) in c.withIndex()) {
                    l += 0.12 * sin(2 * PI * hz * t + k)
                    r += 0.12 * sin(2 * PI * hz * 1.003 * t + k)
                }
                le16((l * 32767).toInt().coerceIn(-32768, 32767))
                le16((r * 32767).toInt().coerceIn(-32768, 32767))
            }
        }
        return f
    }

    private fun measure(label: String, input: File, bitrate: Int) {
        val out = File(ctx.cacheDir, "bench_out.opus")
        val tc = Transcoder(ctx)
        runBlocking { tc.toOpus(wav(48000, 5), out, bitrate, emptyList()) } // warm-up (JIT)
        val t0 = System.nanoTime()
        val r = runBlocking { tc.toOpus(input, out, bitrate, emptyList()) }
        val ms = (System.nanoTime() - t0) / 1_000_000
        check(kotlin.math.abs(r.durationMs - input.length() / 4 * 1000 / (if ("44.1" in label) 44100 else 48000)) < 50) { "length changed: ${r.durationMs} ms" }
        val factor = r.durationMs.toDouble() / ms
        Log.i("TranscodeBenchmark", "%s: %d s of audio in %.1f s = %.1fx realtime, %d KB at Opus %d".format(
            label, r.durationMs / 1000, ms / 1000.0, factor, r.bytes / 1024, bitrate))
    }

    @Test
    fun fourMinutes() {
        measure("44.1 kHz (resampled)", wav(44100, 240), 160)
        measure("48 kHz (no resampling)", wav(48000, 240), 160)
    }
}
