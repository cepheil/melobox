package app.melobox.player.sound

import kotlin.math.abs
import kotlin.math.max

/** What the sound chain does; immutable so the audio thread can read it without locks. */
data class EqParams(
    val enabled: Boolean = false,
    /** Gains in dB for [EQ_FREQUENCIES], each within ±[EQ_MAX_DB]. */
    val bands: List<Float> = List(EQ_FREQUENCIES.size) { 0f },
    val preampDb: Float = 0f,
) {
    val isFlat: Boolean get() = !enabled || (preampDb == 0f && bands.all { it == 0f })
}

/**
 * The equalizer path on float samples in [-1, 1], interleaved: preamp → 10 peaking filters →
 * limiter. Pure Kotlin so it can be unit-tested; [EqAudioProcessor] adapts it to Media3.
 */
class SoundChain(private val sampleRate: Int, private val channels: Int) {
    private val filters = Array(EQ_FREQUENCIES.size) { Biquad(channels) }
    private val limiter = Limiter(sampleRate)
    private var preamp = 1f
    private var applied: EqParams? = null
    private var bypass = true

    fun update(params: EqParams) {
        if (params == applied) return
        applied = params
        bypass = params.isFlat
        val bands = if (params.enabled) params.bands else List(filters.size) { 0f }
        filters.forEachIndexed { i, f -> f.setPeaking(sampleRate, EQ_FREQUENCIES[i], bands.getOrElse(i) { 0f }) }
        preamp = if (params.enabled) dbToLinear(params.preampDb) else 1f
    }

    /** Processes [frames] interleaved frames of [buffer] in place. */
    fun process(buffer: FloatArray, frames: Int) {
        if (bypass) return
        var i = 0
        for (frame in 0 until frames) {
            var peak = 0f
            for (ch in 0 until channels) {
                var x = buffer[i + ch] * preamp
                for (f in filters) if (!f.isIdentity) x = f.process(x, ch)
                buffer[i + ch] = x
                peak = max(peak, abs(x))
            }
            val g = limiter.gainFor(peak)
            if (g < 1f) for (ch in 0 until channels) buffer[i + ch] *= g
            i += channels
        }
    }

    fun reset() {
        filters.forEach { it.reset() }
        limiter.reset()
    }

    /** Combined response of all bands plus preamp, dB: the curve drawn in the UI. */
    fun responseDb(frequency: Float): Float =
        (applied?.preampDb ?: 0f) + filters.sumOf { it.responseDb(sampleRate, frequency).toDouble() }.toFloat()
}
