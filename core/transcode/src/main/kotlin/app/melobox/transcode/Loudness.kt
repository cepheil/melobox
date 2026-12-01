package app.melobox.transcode

import kotlin.math.PI
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.tan

/**
 * Integrated loudness per EBU R128 / ITU-R BS.1770-4: K-weighting, 400 ms blocks with 75 %
 * overlap, absolute gate at -70 LUFS and relative gate 10 LU below. Filter coefficients are
 * derived for any sample rate the same way libebur128 does it.
 */
class Loudness(sampleRate: Int, private val channels: Int) {
    private val shelf: Biquad
    private val highPass: Biquad
    private val state = Array(channels) { DoubleArray(4) { 0.0 } } // two biquads, 2 state values each
    private val subBlock = sampleRate / 10 // 100 ms
    private var subFrames = 0
    private val subEnergy = DoubleArray(channels)
    /** Energy (channel-summed mean square) of each 100 ms sub-block. */
    private val subBlocks = ArrayList<Double>()

    init {
        val fs = sampleRate.toDouble()
        // Stage 1: high shelf (head effects).
        var f0 = 1681.974450955533
        val g = 3.999843853973347
        var q = 0.7071752369554196
        var k = tan(PI * f0 / fs)
        val vh = 10.0.pow(g / 20.0)
        val vb = vh.pow(0.4996667741545416)
        var a0 = 1.0 + k / q + k * k
        shelf = Biquad(
            (vh + vb * k / q + k * k) / a0, 2.0 * (k * k - vh) / a0, (vh - vb * k / q + k * k) / a0,
            2.0 * (k * k - 1.0) / a0, (1.0 - k / q + k * k) / a0,
        )
        // Stage 2: RLB high-pass.
        f0 = 38.13547087602444
        q = 0.5003270373238773
        k = tan(PI * f0 / fs)
        a0 = 1.0 + k / q + k * k
        highPass = Biquad(1.0, -2.0, 1.0, 2.0 * (k * k - 1.0) / a0, (1.0 - k / q + k * k) / a0)
    }

    /** Feeds interleaved frames. */
    fun add(pcm: FloatArray, frames: Int = pcm.size / channels) {
        var i = 0
        for (f in 0 until frames) {
            for (c in 0 until channels) {
                val s = state[c]
                val x = pcm[i++].toDouble()
                // Direct form II transposed, two stages.
                val y1 = shelf.b0 * x + s[0]
                s[0] = shelf.b1 * x - shelf.a1 * y1 + s[1]
                s[1] = shelf.b2 * x - shelf.a2 * y1
                val y2 = highPass.b0 * y1 + s[2]
                s[2] = highPass.b1 * y1 - highPass.a1 * y2 + s[3]
                s[3] = highPass.b2 * y1 - highPass.a2 * y2
                subEnergy[c] += y2 * y2
            }
            if (++subFrames == subBlock) {
                // Channel weights are 1.0 for left, right and centre (we only see mono/stereo).
                subBlocks += subEnergy.sum() / subBlock
                subEnergy.fill(0.0)
                subFrames = 0
            }
        }
    }

    /** Integrated loudness in LUFS; null for silence or audio shorter than one 400 ms block. */
    fun integrated(): Double? {
        if (subBlocks.size < 4) return null
        val blocks = DoubleArray(subBlocks.size - 3) { i -> (subBlocks[i] + subBlocks[i + 1] + subBlocks[i + 2] + subBlocks[i + 3]) / 4.0 }
        fun lufs(e: Double) = -0.691 + 10.0 * log10(e)
        val absGated = blocks.filter { it > 0 && lufs(it) > -70.0 }
        if (absGated.isEmpty()) return null
        val relGate = lufs(absGated.average()) - 10.0
        val gated = absGated.filter { lufs(it) > relGate }
        return if (gated.isEmpty()) null else lufs(gated.average())
    }

    private class Biquad(val b0: Double, val b1: Double, val b2: Double, val a1: Double, val a2: Double)

    companion object {
        /** R128_TRACK_GAIN value (Q7.8, relative to -23 LUFS) that brings [lufs] to the reference. */
        fun r128GainQ78(lufs: Double): Int = Math.round((-23.0 - lufs) * 256).toInt().coerceIn(-32768, 32767)
    }
}
