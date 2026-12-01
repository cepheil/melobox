package app.melobox.player.alac

/**
 * Apple Lossless (ALAC) frame decoder in plain Kotlin.
 *
 * Follows Apple's reference decoder (ALACDecoder.cpp, ag_dec.c, dp_dec.c, matrix_dec.c; released
 * under the Apache License 2.0), so the output is bit-exact: lossless means the decoded samples
 * are exactly the samples that were encoded. No Android dependencies, so it is unit-tested on the JVM.
 */
class AlacConfig(
    val frameLength: Int,
    val bitDepth: Int,
    val pb: Int,
    val mb: Int,
    val kb: Int,
    val numChannels: Int,
    val maxRun: Int,
    val maxFrameBytes: Int,
    val sampleRate: Int,
) {
    /** Bytes per output sample: 16-bit as 2, 20/24-bit packed as 3, 32-bit as 4 (little-endian). */
    val outputBytesPerSample: Int get() = when (bitDepth) { 16 -> 2; 20, 24 -> 3; else -> 4 }

    companion object {
        /**
         * Parses the "magic cookie" (ALACSpecificConfig). Accepts it bare (24 bytes) or still
         * wrapped in its MP4 `alac` atom (size, type, version/flags in front).
         */
        fun parse(cookie: ByteArray): AlacConfig {
            var o = 0
            if (cookie.size >= 36 && String(cookie, 4, 4, Charsets.ISO_8859_1) == "alac") o = 12
            // QuickTime files may nest it in a `frma` + `alac` pair: look for the atom anywhere.
            if (o == 0 && cookie.size > 24) {
                val i = String(cookie, Charsets.ISO_8859_1).indexOf("alac")
                if (i >= 4 && cookie.size >= i + 8 + 24) o = i + 8
            }
            require(cookie.size >= o + 24) { "ALAC config too short" }
            fun u8(i: Int) = cookie[o + i].toInt() and 0xff
            fun u16(i: Int) = (u8(i) shl 8) or u8(i + 1)
            fun u32(i: Int) = (u8(i) shl 24) or (u8(i + 1) shl 16) or (u8(i + 2) shl 8) or u8(i + 3)
            val c = AlacConfig(
                frameLength = u32(0), bitDepth = u8(5), pb = u8(6), mb = u8(7), kb = u8(8),
                numChannels = u8(9), maxRun = u16(10), maxFrameBytes = u32(12), sampleRate = u32(20),
            )
            require(c.bitDepth in setOf(16, 20, 24, 32)) { "Unsupported ALAC bit depth ${c.bitDepth}" }
            require(c.numChannels in 1..8) { "Unsupported ALAC channel count ${c.numChannels}" }
            require(c.frameLength in 1..(1 shl 16)) { "Bad ALAC frame length ${c.frameLength}" }
            return c
        }
    }
}

class AlacFormatException(message: String) : Exception(message)

class AlacCore(val config: AlacConfig) {

    private val n = config.frameLength
    private val mixU = IntArray(n)
    private val mixV = IntArray(n)
    private val predictor = IntArray(n)
    private val shiftBuffer = IntArray(n * 2)
    private val coefsU = IntArray(32)
    private val coefsV = IntArray(32)

    /**
     * Decodes one compressed frame into interleaved little-endian PCM in [out] (at least
     * frameLength * channels * outputBytesPerSample bytes). Returns the number of samples per channel.
     */
    fun decode(frame: ByteArray, frameSize: Int, out: ByteArray): Int {
        // read32 below may look up to 4 bytes past the last bit: work on a padded copy.
        val data = if (frame.size >= frameSize + 8) frame else frame.copyOf(frameSize + 8)
        val bits = Bits(data, frameSize)
        val channels = config.numChannels
        var channelIndex = 0
        var numSamples = n
        val bps = config.outputBytesPerSample
        while (true) {
            if (bits.pos >= bits.limit) throw AlacFormatException("frame ended without END element")
            when (bits.read(3)) {
                ID_SCE, ID_LFE -> {
                    if (channelIndex + 1 > channels) return numSamples
                    numSamples = decodeMono(bits, numSamples)
                    writeMono(out, channelIndex, numSamples, bps)
                    channelIndex += 1
                }
                ID_CPE -> {
                    if (channelIndex + 2 > channels) return numSamples
                    numSamples = decodeStereo(bits, numSamples, out, channelIndex, bps)
                    channelIndex += 2
                }
                ID_CCE, ID_PCE -> throw AlacFormatException("unsupported ALAC element")
                ID_DSE -> {
                    bits.read(4) // element instance tag
                    val align = bits.read(1)
                    var count = bits.read(8)
                    if (count == 255) count += bits.read(8)
                    if (align != 0) bits.byteAlign()
                    bits.skip(count * 8)
                }
                ID_FIL -> {
                    var count = bits.read(4)
                    if (count == 15) count += bits.read(8) - 1
                    bits.skip(count * 8)
                }
                ID_END -> return numSamples
            }
            if (channelIndex >= channels) return numSamples
        }
    }

    // ---------- Elements ----------

    private var bytesShifted = 0

    private fun decodeMono(bits: Bits, samplesIn: Int): Int {
        bits.read(4) // element instance tag
        if (bits.read(12) != 0) throw AlacFormatException("bad element header")
        val header = bits.read(4)
        val partial = header shr 3
        var shifted = (header shr 1) and 3
        if (shifted == 3) throw AlacFormatException("bad shift")
        val escape = header and 1
        val chanBits = config.bitDepth - shifted * 8
        var numSamples = samplesIn
        if (partial != 0) numSamples = (bits.read(16) shl 16) or bits.read(16)
        if (numSamples !in 1..n) throw AlacFormatException("bad sample count $numSamples")
        var shiftPos = -1
        if (escape == 0) {
            bits.read(8); bits.read(8) // mixBits, mixRes: no mixing for mono
            var h = bits.read(8)
            val modeU = h shr 4
            val denShiftU = h and 0xf
            h = bits.read(8)
            val pbFactorU = h shr 5
            val numU = h and 0x1f
            for (i in 0 until numU) coefsU[i] = bits.read(16).toShort().toInt()
            if (shifted != 0) { shiftPos = bits.pos; bits.skip(shifted * 8 * numSamples) }
            decompress(bits, numSamples, chanBits, pbFactorU)
            predict(modeU, mixU, numSamples, coefsU, numU, chanBits, denShiftU)
        } else {
            readUncompressed(bits, mixU, null, numSamples, chanBits)
            shifted = 0
        }
        if (shifted != 0) {
            val sb = Bits(bits.data, bits.limit, shiftPos)
            for (i in 0 until numSamples) shiftBuffer[i] = sb.read(shifted * 8)
        }
        bytesShifted = shifted
        return numSamples
    }

    private fun decodeStereo(bits: Bits, samplesIn: Int, out: ByteArray, channelIndex: Int, bps: Int): Int {
        bits.read(4)
        if (bits.read(12) != 0) throw AlacFormatException("bad element header")
        val header = bits.read(4)
        val partial = header shr 3
        var shifted = (header shr 1) and 3
        if (shifted == 3) throw AlacFormatException("bad shift")
        val escape = header and 1
        val chanBits = config.bitDepth - shifted * 8 + 1
        var numSamples = samplesIn
        if (partial != 0) numSamples = (bits.read(16) shl 16) or bits.read(16)
        if (numSamples !in 1..n) throw AlacFormatException("bad sample count $numSamples")
        var mixBits = 0
        var mixRes = 0
        var shiftPos = -1
        if (escape == 0) {
            mixBits = bits.read(8)
            mixRes = bits.read(8).toByte().toInt()
            var h = bits.read(8)
            val modeU = h shr 4
            val denShiftU = h and 0xf
            h = bits.read(8)
            val pbFactorU = h shr 5
            val numU = h and 0x1f
            for (i in 0 until numU) coefsU[i] = bits.read(16).toShort().toInt()
            h = bits.read(8)
            val modeV = h shr 4
            val denShiftV = h and 0xf
            h = bits.read(8)
            val pbFactorV = h shr 5
            val numV = h and 0x1f
            for (i in 0 until numV) coefsV[i] = bits.read(16).toShort().toInt()
            if (shifted != 0) { shiftPos = bits.pos; bits.skip(shifted * 8 * 2 * numSamples) }
            decompress(bits, numSamples, chanBits, pbFactorU)
            predict(modeU, mixU, numSamples, coefsU, numU, chanBits, denShiftU)
            decompress(bits, numSamples, chanBits, pbFactorV)
            predict(modeV, mixV, numSamples, coefsV, numV, chanBits, denShiftV)
        } else {
            readUncompressed(bits, mixU, mixV, numSamples, config.bitDepth)
            shifted = 0
        }
        if (shifted != 0) {
            val sb = Bits(bits.data, bits.limit, shiftPos)
            for (i in 0 until numSamples * 2) shiftBuffer[i] = sb.read(shifted * 8)
        }
        unmix(out, channelIndex, numSamples, mixBits, mixRes, shifted, bps)
        return numSamples
    }

    private fun readUncompressed(bits: Bits, u: IntArray, v: IntArray?, numSamples: Int, chanBits: Int) {
        val shift = 32 - chanBits
        fun one(): Int = if (chanBits <= 16) {
            (bits.read(chanBits) shl shift) shr shift
        } else {
            val hi = (bits.read(16) shl 16) shr shift
            hi or bits.read(chanBits - 16)
        }
        for (i in 0 until numSamples) {
            u[i] = one()
            if (v != null) v[i] = one()
        }
    }

    // ---------- Adaptive Golomb decoding (ag_dec.c) ----------

    private fun decompress(bits: Bits, numSamples: Int, maxSize: Int, pbFactor: Int) {
        val pb = (config.pb * pbFactor) / 4
        val kb = config.kb
        val wb = (1 shl kb) - 1
        var mb = config.mb.toLong()
        var zmode = 0
        var c = 0
        while (c < numSamples) {
            if (bits.pos >= bits.limit) throw AlacFormatException("ran off the end of the frame")
            var m = (mb shr QBSHIFT).toInt()
            var k = lg3a(m)
            if (k > kb) k = kb
            m = (1 shl k) - 1
            val nv = getRice32(bits, m, k, maxSize)
            val nd = nv + zmode
            predictor[c++] = if (nd and 1L != 0L) -((nd + 1) shr 1).toInt() else ((nd + 1) shr 1).toInt()
            mb = (pb * (nv + zmode) + mb - ((pb * mb) shr QBSHIFT)) and 0xffffffffL
            if (nv > N_MAX_MEAN_CLAMP) mb = N_MEAN_CLAMP_VAL
            zmode = 0
            if ((mb shl MMULSHIFT) < QB && c < numSamples) {
                zmode = 1
                val kz = lead32(mb.toInt()) - BITOFF + ((mb + MOFF) shr MDENSHIFT).toInt()
                val mz = ((1 shl kz) - 1) and wb
                val run = getRice16(bits, mz, kz)
                if (c + run > numSamples) throw AlacFormatException("zero run too long")
                repeat(run) { predictor[c++] = 0 }
                if (run >= 65535) zmode = 0
                mb = 0
            }
        }
    }

    /** dyn_get: run lengths. */
    private fun getRice16(bits: Bits, m: Int, k: Int): Int {
        var pos = bits.pos
        val stream = bits.peek32(pos)
        val pre = lead32(stream.inv())
        val result: Int
        if (pre >= MAX_PREFIX_16) {
            pos += MAX_PREFIX_16
            result = bits.readAt(pos, MAX_DATATYPE_BITS_16)
            pos += MAX_DATATYPE_BITS_16
        } else {
            pos += pre + 1
            val v = if (k == 0) 0 else bits.readAt(pos, k)
            pos += k
            var r = pre * m + v - 1
            if (v < 2) { r -= v - 1; pos -= 1 }
            result = r
        }
        bits.pos = pos
        return result
    }

    /** dyn_get_32bit: sample residuals, as unsigned. */
    private fun getRice32(bits: Bits, m: Int, k: Int, maxBits: Int): Long {
        var pos = bits.pos
        val stream = bits.peek32(pos)
        var result = lead32(stream.inv()).toLong()
        if (result >= MAX_PREFIX_32) {
            result = bits.readAtLong(pos + MAX_PREFIX_32, maxBits)
            pos += MAX_PREFIX_32 + maxBits
        } else {
            pos += result.toInt() + 1
            if (k != 1) {
                val v = if (k == 0) 0 else bits.readAt(pos, k)
                pos += k - 1
                result *= m
                if (v >= 2) { result += v - 1; pos += 1 }
            }
        }
        bits.pos = pos
        return result
    }

    // ---------- Prediction (dp_dec.c) ----------

    private fun predict(mode: Int, out: IntArray, num: Int, coefs: IntArray, numActive: Int, chanBits: Int, denShift: Int) {
        if (mode == 0) {
            unpcBlock(predictor, out, num, coefs, numActive, chanBits, denShift)
        } else {
            // "numActive == 31": a first-order pass in place, then the normal predictor.
            unpcBlock(predictor, predictor, num, coefs, 31, chanBits, 0)
            unpcBlock(predictor, out, num, coefs, numActive, chanBits, denShift)
        }
    }

    private fun unpcBlock(pc: IntArray, out: IntArray, num: Int, coefs: IntArray, numActive: Int, chanBits: Int, denShift: Int) {
        val chanShift = 32 - chanBits
        val denHalf = if (denShift == 0) 0 else 1 shl (denShift - 1)
        out[0] = pc[0]
        if (numActive == 0) {
            if (num > 1 && pc !== out) System.arraycopy(pc, 1, out, 1, num - 1)
            return
        }
        if (numActive == 31) {
            var prev = out[0]
            for (j in 1 until num) {
                val del = pc[j] + prev
                prev = (del shl chanShift) shr chanShift
                out[j] = prev
            }
            return
        }
        for (j in 1..minOf(numActive, num - 1)) {
            val del = pc[j] + out[j - 1]
            out[j] = (del shl chanShift) shr chanShift
        }
        val lim = numActive + 1
        for (j in lim until num) {
            var sum = 0
            val top = out[j - lim]
            for (k in 0 until numActive) sum += coefs[k] * (out[j - 1 - k] - top)
            var del = pc[j]
            var del0 = del
            val sg = signOf(del)
            del += top + ((sum + denHalf) shr denShift)
            out[j] = (del shl chanShift) shr chanShift
            if (sg > 0) {
                for (k in numActive - 1 downTo 0) {
                    val dd = top - out[j - 1 - k]
                    val sgn = signOf(dd)
                    coefs[k] = (coefs[k] - sgn).toShort().toInt()
                    del0 -= (numActive - k) * ((sgn * dd) shr denShift)
                    if (del0 <= 0) break
                }
            } else if (sg < 0) {
                for (k in numActive - 1 downTo 0) {
                    val dd = top - out[j - 1 - k]
                    val sgn = signOf(dd)
                    coefs[k] = (coefs[k] + sgn).toShort().toInt()
                    del0 -= (numActive - k) * ((-sgn * dd) shr denShift)
                    if (del0 >= 0) break
                }
            }
        }
    }

    // ---------- Output (matrix_dec.c) ----------

    private fun writeMono(out: ByteArray, channel: Int, numSamples: Int, bps: Int) {
        val stride = config.numChannels
        val shift = bytesShifted * 8
        for (i in 0 until numSamples) {
            var s = mixU[i]
            if (bytesShifted != 0) s = (s shl shift) or shiftBuffer[i]
            put(out, (i * stride + channel) * bps, s, bps)
        }
    }

    private fun unmix(out: ByteArray, channel: Int, numSamples: Int, mixBits: Int, mixRes: Int, shifted: Int, bps: Int) {
        val stride = config.numChannels
        val shift = shifted * 8
        for (j in 0 until numSamples) {
            var l: Int
            var r: Int
            if (mixRes != 0) {
                l = mixU[j] + mixV[j] - ((mixRes * mixV[j]) shr mixBits)
                r = l - mixV[j]
            } else {
                l = mixU[j]
                r = mixV[j]
            }
            if (shifted != 0) {
                l = (l shl shift) or shiftBuffer[2 * j]
                r = (r shl shift) or shiftBuffer[2 * j + 1]
            }
            put(out, (j * stride + channel) * bps, l, bps)
            put(out, (j * stride + channel + 1) * bps, r, bps)
        }
    }

    private fun put(out: ByteArray, at: Int, sample: Int, bps: Int) {
        // 20-bit samples go out as 24-bit, shifted into the high bits like the reference decoder.
        val s = if (config.bitDepth == 20) sample shl 4 else sample
        out[at] = s.toByte()
        out[at + 1] = (s shr 8).toByte()
        if (bps >= 3) out[at + 2] = (s shr 16).toByte()
        if (bps == 4) out[at + 3] = (s shr 24).toByte()
    }

    /** Big-endian bit reader over one frame. */
    private class Bits(val data: ByteArray, bytes: Int, var pos: Int = 0) {
        val limit = bytes * 8

        fun peek32(at: Int): Int {
            val b = at ushr 3
            val word = ((data[b].toInt() and 0xff) shl 24) or ((data[b + 1].toInt() and 0xff) shl 16) or
                ((data[b + 2].toInt() and 0xff) shl 8) or (data[b + 3].toInt() and 0xff)
            return word shl (at and 7)
        }

        fun readAtLong(at: Int, count: Int): Long {
            if (count == 0) return 0
            var b = at ushr 3
            var acc = 0L
            var have = 0
            // Load enough whole bytes to cover the bit range (count <= 32, so at most 5 bytes).
            val need = (at and 7) + count
            while (have < need) { acc = (acc shl 8) or (data[b++].toLong() and 0xff); have += 8 }
            return (acc ushr (have - need)) and ((1L shl count) - 1)
        }

        fun readAt(at: Int, count: Int): Int = readAtLong(at, count).toInt()

        fun read(count: Int): Int {
            if (pos + count > limit) throw AlacFormatException("read past the end of the frame")
            val v = readAt(pos, count)
            pos += count
            return v
        }

        fun skip(count: Int) { pos += count }

        fun byteAlign() { pos = (pos + 7) and 7.inv() }
    }

    private companion object {
        const val ID_SCE = 0
        const val ID_CPE = 1
        const val ID_CCE = 2
        const val ID_LFE = 3
        const val ID_DSE = 4
        const val ID_PCE = 5
        const val ID_FIL = 6
        const val ID_END = 7

        const val QBSHIFT = 9
        const val QB = 1L shl QBSHIFT
        const val MMULSHIFT = 2
        const val MDENSHIFT = QBSHIFT - MMULSHIFT - 1
        const val MOFF = 1L shl (MDENSHIFT - 2)
        const val BITOFF = 24
        const val N_MAX_MEAN_CLAMP = 0xffffL
        const val N_MEAN_CLAMP_VAL = 0xffffL
        const val MAX_PREFIX_16 = 9
        const val MAX_PREFIX_32 = 9
        const val MAX_DATATYPE_BITS_16 = 16

        fun lead32(x: Int) = Integer.numberOfLeadingZeros(x)
        fun lg3a(x: Int) = 31 - lead32(x + 3)
        fun signOf(i: Int) = ((-i) ushr 31) or (i shr 31)
    }
}
