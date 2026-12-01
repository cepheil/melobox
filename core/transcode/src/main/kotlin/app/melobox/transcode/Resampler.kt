package app.melobox.transcode

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * Streaming sample-rate converter for interleaved float PCM (Opus needs 48 kHz; CDs are 44.1).
 *
 * Exact rational ratio (44100 → 48000 is 160/147) with a polyphase windowed-sinc filter
 * (Blackman-Harris window, cutoff just under the lower Nyquist). Output length is exactly
 * ceil(input * out / in) and output sample n sits at input time n * in / out: no delay to undo.
 */
class Resampler(inRate: Int, outRate: Int, private val channels: Int) {
    private val up: Int
    private val down: Int
    /** Taps on each side of the output instant. */
    private val half: Int
    private val coef: Array<FloatArray> // [phase][tap], tap k reads input base - half + 1 + k
    val passThrough = inRate == outRate

    init {
        val g = gcd(inRate, outRate)
        up = outRate / g
        down = inRate / g
        // Downsampling needs a longer filter for the same transition band.
        half = (HALF_TAPS * max(1.0, down.toDouble() / up)).toInt()
        val cutoff = CUTOFF * min(1.0, up.toDouble() / down) // fraction of the input Nyquist
        coef = Array(if (passThrough) 0 else up) { p ->
            val frac = p.toDouble() / up
            val taps = FloatArray(2 * half)
            var sum = 0.0
            for (k in 0 until 2 * half) {
                val d = frac + (half - 1 - k) // output instant minus tap position, in input samples
                val x = d * cutoff
                val sinc = if (abs(x) < 1e-12) 1.0 else sin(PI * x) / (PI * x)
                val v = sinc * window((d + half) / (2.0 * half))
                taps[k] = v.toFloat()
                sum += v
            }
            for (k in taps.indices) taps[k] = (taps[k] / sum).toFloat() // unity gain at DC
            taps
        }
    }

    private var buf = FloatArray(0)
    private var bufFrames = 0
    /** Absolute input index of buf[0]; negative while the leading zeros are still held. */
    private var bufStart = 0L
    private var inputFrames = 0L
    private var nextOut = 0L
    private var started = false

    /** Feeds interleaved frames; returns whatever output is ready (possibly empty). */
    fun process(input: FloatArray, frames: Int = input.size / channels): FloatArray {
        if (passThrough) return input.copyOf(frames * channels)
        if (!started) {
            // Zeros before the first sample, so the first outputs have a full filter.
            append(FloatArray((half - 1) * channels), half - 1)
            bufStart = -(half - 1).toLong()
            started = true
        }
        append(input, frames)
        inputFrames += frames
        return drain(limit = Long.MAX_VALUE)
    }

    /** Flushes the tail at the end of the stream. */
    fun finish(): FloatArray {
        if (passThrough || !started) return FloatArray(0)
        append(FloatArray(half * channels), half)
        return drain(limit = (inputFrames * up + down - 1) / down)
    }

    private fun append(data: FloatArray, frames: Int) {
        val need = (bufFrames + frames) * channels
        if (need > buf.size) buf = buf.copyOf(max(need, buf.size * 2))
        System.arraycopy(data, 0, buf, bufFrames * channels, frames * channels)
        bufFrames += frames
    }

    private fun drain(limit: Long): FloatArray {
        val out = FloatArray(estimate() * channels)
        var n = 0
        while (nextOut < limit) {
            val pos = nextOut * down
            val base = pos / up
            val first = base - half + 1 - bufStart // buf index of tap 0
            if (first + 2 * half > bufFrames) break
            val taps = coef[(pos % up).toInt()]
            val firstIdx = (first * channels).toInt()
            for (c in 0 until channels) {
                var acc = 0f
                var idx = firstIdx + c
                for (k in taps.indices) { acc += taps[k] * buf[idx]; idx += channels }
                out[n++] = acc
            }
            nextOut++
        }
        // Drop input no later output can reach.
        val keepFrom = ((nextOut * down / up) - half + 1 - bufStart).coerceIn(0, bufFrames.toLong()).toInt()
        if (keepFrom > 0) {
            System.arraycopy(buf, keepFrom * channels, buf, 0, (bufFrames - keepFrom) * channels)
            bufFrames -= keepFrom
            bufStart += keepFrom
        }
        return out.copyOf(n)
    }

    /** Upper bound of outputs the buffered input can give. */
    private fun estimate(): Int = ((bufFrames.toLong() * up) / down + 2).toInt()

    private companion object {
        const val HALF_TAPS = 32
        const val CUTOFF = 0.94

        /** 4-term Blackman-Harris over [0, 1]. */
        fun window(t: Double): Double {
            if (t < 0 || t > 1) return 0.0
            val x = 2 * PI * t
            return 0.35875 - 0.48829 * cos(x) + 0.14128 * cos(2 * x) - 0.01168 * cos(3 * x)
        }

        tailrec fun gcd(a: Int, b: Int): Int = if (b == 0) a else gcd(b, a % b)
    }
}
