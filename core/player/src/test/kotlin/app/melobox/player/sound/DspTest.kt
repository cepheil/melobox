package app.melobox.player.sound

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin
import kotlin.math.sqrt
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DspTest {

    @Test
    fun peakingFilterHitsItsGainAtCenterAndLeavesFarFrequenciesAlone() {
        val f = Biquad(1).apply { setPeaking(44_100, 1000f, 6f) }
        assertEquals(6f, f.responseDb(44_100, 1000f), 0.05f)
        assertEquals(0f, f.responseDb(44_100, 30f), 0.3f)
        assertEquals(0f, f.responseDb(44_100, 18_000f), 0.3f)
    }

    @Test
    fun cutIsSymmetricToBoost() {
        val f = Biquad(1).apply { setPeaking(48_000, 250f, -9f) }
        assertEquals(-9f, f.responseDb(48_000, 250f), 0.05f)
    }

    @Test
    fun bandAboveNyquistStaysFlat() {
        val f = Biquad(1).apply { setPeaking(32_000, 16_000f, 6f) }
        assertTrue(f.isIdentity)
    }

    @Test
    fun flatChainIsBitExact() {
        val chain = SoundChain(44_100, 2).apply { update(EqParams(enabled = true)) }
        val input = FloatArray(200) { sin(it * 0.1f) * 0.5f }
        val buf = input.copyOf()
        chain.process(buf, 100)
        assertArrayEquals(input, buf, 0f)
    }

    @Test
    fun disabledEqIgnoresBandsAndPreamp() {
        val chain = SoundChain(44_100, 1).apply { update(EqParams(enabled = false, bands = List(10) { 12f }, preampDb = 6f)) }
        val buf = FloatArray(100) { 0.3f }
        chain.process(buf, 100)
        assertTrue(buf.all { it == 0.3f })
    }

    @Test
    fun boostedSineGetsLouderByTheBandGain() {
        val rate = 44_100
        val chain = SoundChain(rate, 1).apply {
            update(EqParams(enabled = true, bands = List(10) { if (it == 5) 6f else 0f }))
        }
        val n = rate // one second of 1 kHz at -20 dBFS: far from the limiter
        val buf = FloatArray(n) { (0.1 * sin(2 * PI * 1000 * it / rate)).toFloat() }
        chain.process(buf, n)
        val rmsDb = linearToDb(rms(buf, from = n / 2)) - linearToDb(0.1f / sqrt(2f))
        assertEquals(6f, rmsDb, 0.2f)
    }

    @Test
    fun limiterKeepsBoostedFullScaleSignalBelowCeiling() {
        val rate = 44_100
        val chain = SoundChain(rate, 2).apply { update(EqParams(enabled = true, bands = List(10) { 12f }, preampDb = 6f)) }
        val frames = rate
        val buf = FloatArray(frames * 2) { i -> (0.99 * sin(2 * PI * 100 * (i / 2) / rate)).toFloat() }
        chain.process(buf, frames)
        assertTrue("max ${buf.maxOf { abs(it) }}", buf.all { abs(it) <= 0.98f + 1e-6f })
    }

    @Test
    fun dbConversionsRoundTrip() {
        assertEquals(-6.02f, linearToDb(0.5f), 0.01f)
        assertEquals(2f, dbToLinear(6.0206f), 0.001f)
    }

    private fun rms(x: FloatArray, from: Int): Float {
        var s = 0.0
        for (i in from until x.size) s += x[i] * x[i]
        return sqrt(s / (x.size - from)).toFloat()
    }
}
