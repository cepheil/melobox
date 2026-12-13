package app.melobox.player.sound

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.sin

class SpectrumTest {
    private fun frameOf(freq: Double, rate: Int = 44100): SpectrumFrame {
        val a = SpectrumAnalyzer(rate)
        var last: SpectrumFrame? = null
        for (i in 0 until rate / 2) a.add((0.5 * sin(2 * PI * freq * i / rate)).toFloat()) { i.toLong() }?.let { last = it }
        return last!!
    }

    private fun loudest(f: SpectrumFrame) = f.bands.indices.maxBy { f.bands[it] }

    @Test
    fun fftFindsTheBin() {
        val n = 64
        val re = FloatArray(n) { sin(2 * PI * 5 * it / n).toFloat() }
        val im = FloatArray(n)
        SpectrumAnalyzer.fft(re, im)
        val mag = FloatArray(n / 2) { re[it] * re[it] + im[it] * im[it] }
        assertEquals(5, mag.indices.maxBy { mag[it] })
    }

    @Test
    fun lowToneLightsLowBandsAndHighToneHighBands() {
        assertTrue(loudest(frameOf(60.0)) <= 2)
        assertTrue(loudest(frameOf(1000.0)) in 6..10)
        assertTrue(loudest(frameOf(10000.0)) >= 13)
    }

    @Test
    fun framesEveryHopAndStampedWhenHeard() {
        val a = SpectrumAnalyzer(48000)
        var count = 0
        for (i in 0 until SpectrumAnalyzer.HOP * 4) if (a.add(0f) { 0L } != null) count++
        assertEquals(4, count)
    }

    @Test
    fun currentGivesTheFrameBeingHeard() {
        AudioSpectrum.watch()
        try {
            AudioSpectrum.clear()
            val b = FloatArray(SpectrumAnalyzer.BANDS)
            AudioSpectrum.publish(SpectrumFrame(b, FloatArray(0), 1_000_000L))
            AudioSpectrum.publish(SpectrumFrame(b, FloatArray(0), 2_000_000L))
            assertNull(AudioSpectrum.current(500_000L))
            assertEquals(1_000_000L, AudioSpectrum.current(1_500_000L)?.at)
            assertEquals(2_000_000L, AudioSpectrum.current(2_500_000L)?.at)
            assertNull(AudioSpectrum.current(2_000_000L + 400_000_000L)) // paused: frames too old
        } finally {
            AudioSpectrum.unwatch()
        }
    }
}
