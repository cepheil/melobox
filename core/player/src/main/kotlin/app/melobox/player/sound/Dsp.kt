package app.melobox.player.sound

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin

/** Graphic equalizer bands, Hz. One octave apart, so each peaking filter uses Q = √2. */
val EQ_FREQUENCIES = floatArrayOf(31f, 62f, 125f, 250f, 500f, 1000f, 2000f, 4000f, 8000f, 16000f)
const val EQ_MAX_DB = 12f

fun dbToLinear(db: Float): Float = 10f.pow(db / 20f)
fun linearToDb(x: Float): Float = 20f * log10(max(x, 1e-9f))

/**
 * Peaking biquad from the RBJ Audio EQ Cookbook, transposed direct form II.
 * State is per channel; coefficients can be swapped without resetting it.
 */
class Biquad(channels: Int) {
    private var b0 = 1f
    private var b1 = 0f
    private var b2 = 0f
    private var a1 = 0f
    private var a2 = 0f
    private val z1 = FloatArray(channels)
    private val z2 = FloatArray(channels)

    var isIdentity = true
        private set

    fun setPeaking(sampleRate: Int, frequency: Float, gainDb: Float, q: Float = SQRT2) {
        // Bands at or above Nyquist (16 kHz at 32 kHz sampling) cannot be shaped: leave them flat.
        if (gainDb == 0f || frequency >= sampleRate / 2f * 0.95f) {
            b0 = 1f; b1 = 0f; b2 = 0f; a1 = 0f; a2 = 0f
            isIdentity = true
            return
        }
        val a = 10.0.pow(gainDb / 40.0)
        val w0 = 2.0 * PI * frequency / sampleRate
        val alpha = sin(w0) / (2.0 * q)
        val cosW0 = cos(w0)
        val a0 = 1.0 + alpha / a
        b0 = ((1.0 + alpha * a) / a0).toFloat()
        b1 = ((-2.0 * cosW0) / a0).toFloat()
        b2 = ((1.0 - alpha * a) / a0).toFloat()
        a1 = ((-2.0 * cosW0) / a0).toFloat()
        a2 = ((1.0 - alpha / a) / a0).toFloat()
        isIdentity = false
    }

    fun process(x: Float, channel: Int): Float {
        val y = b0 * x + z1[channel]
        z1[channel] = b1 * x - a1 * y + z2[channel]
        z2[channel] = b2 * x - a2 * y
        return y
    }

    fun reset() {
        z1.fill(0f)
        z2.fill(0f)
    }

    /** Magnitude response in dB at [frequency]; used by tests and the response curve in the UI. */
    fun responseDb(sampleRate: Int, frequency: Float): Float {
        val w = 2.0 * PI * frequency / sampleRate
        // H(e^jw) = (b0 + b1 e^-jw + b2 e^-2jw) / (1 + a1 e^-jw + a2 e^-2jw)
        val nr = b0 + b1 * cos(w) + b2 * cos(2 * w)
        val ni = -(b1 * sin(w) + b2 * sin(2 * w))
        val dr = 1 + a1 * cos(w) + a2 * cos(2 * w)
        val di = -(a1 * sin(w) + a2 * sin(2 * w))
        return (20 * log10(hypot(nr, ni) / hypot(dr, di))).toFloat()
    }

    companion object {
        const val SQRT2 = 1.4142135f
    }
}

/**
 * Peak limiter: instant attack, exponential release. Output never exceeds [ceiling].
 * Instant attack is safe here because the gain for a frame is computed from that same frame.
 */
class Limiter(sampleRate: Int, private val ceiling: Float = 0.98f, releaseMs: Float = 150f) {
    private val release = 1f - kotlin.math.exp(-1f / (releaseMs / 1000f * sampleRate))
    private var envelope = 1f

    /** Gain to apply to a frame whose loudest channel has absolute value [peak]. */
    fun gainFor(peak: Float): Float {
        val target = if (peak > ceiling) ceiling / peak else 1f
        envelope = if (target < envelope) target else envelope + (target - envelope) * release
        return min(envelope, target)
    }

    fun reset() {
        envelope = 1f
    }
}
