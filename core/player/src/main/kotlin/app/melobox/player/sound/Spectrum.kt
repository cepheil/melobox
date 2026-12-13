package app.melobox.player.sound

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/** One analysis of the sound: [BANDS] levels 0..1 (low to high) and a short mono waveform -1..1. */
class SpectrumFrame(val bands: FloatArray, val wave: FloatArray, /** System.nanoTime() when this is heard. */ val at: Long)

/**
 * Spectrum of the music for the player's visualization. Fed mono samples; every [HOP] samples it
 * takes the last [SIZE] through a Hann window and an FFT, folds the bins into [BANDS] bands spaced
 * like hearing (logarithmic, 40 Hz – 16 kHz) and scales them by a slowly following peak, so quiet
 * and loud masters both fill the picture. Pure Kotlin so it can be unit-tested.
 */
class SpectrumAnalyzer(private val sampleRate: Int) {
    private val ring = FloatArray(SIZE)
    private var pos = 0
    private var sinceLast = 0
    private val re = FloatArray(SIZE)
    private val im = FloatArray(SIZE)
    private val window = FloatArray(SIZE) { (0.5 - 0.5 * cos(2 * PI * it / (SIZE - 1))).toFloat() }
    private val peaks = FloatArray(BANDS) { 1e-4f }

    /** Bin range of each band. */
    private val edges: IntArray = IntArray(BANDS + 1) { i ->
        val f = LOW_HZ * (HIGH_HZ / LOW_HZ).pow(i.toDouble() / BANDS)
        (f * SIZE / sampleRate).toInt().coerceIn(1, SIZE / 2)
    }.also { e -> for (i in 1..BANDS) if (e[i] <= e[i - 1]) e[i] = (e[i - 1] + 1).coerceAtMost(SIZE / 2) }

    /** Adds one sample; returns a new frame every [HOP] samples, else null. */
    fun add(sample: Float, heardAt: () -> Long): SpectrumFrame? {
        ring[pos] = sample
        pos = (pos + 1) % SIZE
        if (++sinceLast < HOP) return null
        sinceLast = 0
        return analyze(heardAt())
    }

    private fun analyze(at: Long): SpectrumFrame {
        for (i in 0 until SIZE) {
            re[i] = ring[(pos + i) % SIZE] * window[i]
            im[i] = 0f
        }
        fft(re, im)
        val bands = FloatArray(BANDS)
        for (b in 0 until BANDS) {
            var sum = 0f
            for (k in edges[b] until max(edges[b] + 1, edges[b + 1])) sum += re[k] * re[k] + im[k] * im[k]
            val n = max(1, edges[b + 1] - edges[b])
            // Perceived level: log of the band's energy; high bands get a lift (music has less there).
            val energy = sqrt(sum / n) * (1f + b * 0.12f)
            peaks[b] = max(energy, peaks[b] * PEAK_DECAY).coerceAtLeast(1e-4f)
            val v = (ln(1f + 9f * energy / peaks[b]) / ln(10f)).coerceIn(0f, 1f)
            bands[b] = v
        }
        val wave = FloatArray(WAVE) { i -> ring[(pos + SIZE - WAVE * 2 + i * 2) % SIZE] }
        return SpectrumFrame(bands, wave, at)
    }

    companion object {
        const val SIZE = 1024
        const val HOP = 512
        const val BANDS = 16
        const val WAVE = 256
        private const val LOW_HZ = 40.0
        private const val HIGH_HZ = 16000.0
        /** Per frame (~11 ms at 44.1 kHz): the scale forgets a loud passage in a few seconds. */
        private const val PEAK_DECAY = 0.996f

        /** In-place radix-2 FFT. */
        internal fun fft(re: FloatArray, im: FloatArray) {
            val n = re.size
            var j = 0
            for (i in 1 until n) {
                var bit = n shr 1
                while (j and bit != 0) { j = j xor bit; bit = bit shr 1 }
                j = j or bit
                if (i < j) {
                    var t = re[i]; re[i] = re[j]; re[j] = t
                    t = im[i]; im[i] = im[j]; im[j] = t
                }
            }
            var len = 2
            while (len <= n) {
                val ang = -2 * PI / len
                val wr = cos(ang).toFloat()
                val wi = sin(ang).toFloat()
                var i = 0
                while (i < n) {
                    var cr = 1f
                    var ci = 0f
                    for (k in 0 until len / 2) {
                        val ar = re[i + k + len / 2] * cr - im[i + k + len / 2] * ci
                        val ai = re[i + k + len / 2] * ci + im[i + k + len / 2] * cr
                        re[i + k + len / 2] = re[i + k] - ar
                        im[i + k + len / 2] = im[i + k] - ai
                        re[i + k] += ar
                        im[i + k] += ai
                        val ncr = cr * wr - ci * wi
                        ci = cr * wi + ci * wr
                        cr = ncr
                    }
                    i += len
                }
                len = len shl 1
            }
        }
    }
}

/**
 * The bridge from the audio thread to the picture: the tap publishes frames, the player screen
 * reads the one being heard now. Analysis runs only while someone [watch]es.
 */
object AudioSpectrum {
    @Volatile private var watchers = 0
    private val frames = ArrayDeque<SpectrumFrame>()

    val active: Boolean get() = watchers > 0

    fun watch() = synchronized(this) { watchers++ }

    fun unwatch() = synchronized(this) {
        watchers = (watchers - 1).coerceAtLeast(0)
        if (watchers == 0) frames.clear()
    }

    internal fun publish(f: SpectrumFrame) = synchronized(this) {
        frames.addLast(f)
        while (frames.size > 200) frames.removeFirst()
    }

    internal fun clear() = synchronized(this) { frames.clear() }

    /** The latest frame heard by [now]; null when nothing plays (paused, or the frames are old). */
    fun current(now: Long = System.nanoTime()): SpectrumFrame? = synchronized(this) {
        while (frames.size > 1 && frames[1].at <= now) frames.removeFirst()
        frames.firstOrNull()?.takeIf { it.at <= now && now - it.at < 300_000_000L }
    }
}
