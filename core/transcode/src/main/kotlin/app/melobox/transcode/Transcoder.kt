package app.melobox.transcode

import android.content.Context
import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaFormat
import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.inspector.MediaExtractorCompat
import app.melobox.player.alac.AlacConfig
import app.melobox.player.alac.AlacCore
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.coroutines.coroutineContext
import kotlin.random.Random
import kotlinx.coroutines.ensureActive

/** What one transcode produced. */
data class TranscodeResult(val bytes: Long, val durationMs: Long, val loudnessLufs: Double?)

/**
 * Source file (FLAC, ALAC, WAV, …) → Ogg Opus at [bitrate], one pass:
 * decode → (downmix to stereo) → measure EBU R128 → resample to 48 kHz → libopus → Ogg pages.
 * The measured loudness goes into R128_TRACK_GAIN, so normalization works on the result.
 */
@OptIn(UnstableApi::class)
class Transcoder(private val context: Context) {

    /**
     * [tags] are written as given (TITLE, ARTIST, …); R128_TRACK_GAIN is added from the measurement.
     * [onProgress] gets 0..1.
     */
    suspend fun toOpus(input: File, output: File, bitrate: Int, tags: List<Pair<String, String>>, onProgress: (Float) -> Unit = {}): TranscodeResult {
        val audioTmp = File(output.path + ".audio")
        try {
            val extractor = MediaExtractorCompat(context)
            try {
                extractor.setDataSource(Uri.fromFile(input), 0)
                val track = (0 until extractor.trackCount).firstOrNull {
                    extractor.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true
                } ?: throw IOException("no audio track")
                extractor.selectTrack(track)
                val format = extractor.getTrackFormat(track)
                val durationUs = if (format.containsKey(MediaFormat.KEY_DURATION)) format.getLong(MediaFormat.KEY_DURATION) else 0L
                val pipe = Pipeline(audioTmp, bitrate)
                val source: PcmSource = when (format.getString(MediaFormat.KEY_MIME)) {
                    "audio/alac" -> AlacSource(extractor, format)
                    // WAV is PCM already. The system "raw decoder" claims float output while it
                    // hands back 16-bit samples, which halved the length and turned music to noise.
                    "audio/raw" -> RawSource(extractor, format)
                    else -> CodecSource(extractor, format)
                }
                try {
                    while (true) {
                        coroutineContext.ensureActive()
                        val chunk = source.next() ?: break
                        pipe.add(chunk, source.sampleRate, source.channels)
                        if (durationUs > 0) onProgress((chunk.timeUs.toFloat() / durationUs).coerceIn(0f, 1f))
                    }
                } finally {
                    source.release()
                }
                return pipe.finish(output, tags)
            } finally {
                extractor.release()
            }
        } finally {
            audioTmp.delete()
        }
    }

    /** Interleaved float PCM at the source rate, at most two channels. */
    private class Chunk(val pcm: FloatArray, val frames: Int, val timeUs: Long)

    private interface PcmSource {
        val sampleRate: Int
        val channels: Int
        /** Null at the end of the stream. */
        fun next(): Chunk?
        fun release()
    }

    /** Everything after decoding; created lazily because the codec reports the real format late. */
    private class Pipeline(private val audioTmp: File, private val bitrate: Int) {
        private var resampler: Resampler? = null
        private var loudness: Loudness? = null
        private var encoder: OpusEncoder? = null
        private var writer: OggOpusWriter? = null
        private var out: BufferedOutputStream? = null
        private val serial = Random.nextInt()
        private var channels = 0
        private var inputRate = 0
        private var preSkip = 0
        private var frame = FloatArray(0)
        private var frameFill = 0
        private var encoded = 0L // 48 kHz samples fed to the encoder
        private var real = 0L // 48 kHz samples of actual audio

        fun add(chunk: Chunk, rate: Int, ch: Int) {
            if (encoder == null) {
                channels = ch
                inputRate = rate
                resampler = Resampler(rate, 48000, ch)
                loudness = Loudness(rate, ch)
                encoder = OpusEncoder(ch, bitrate * 1000).also { preSkip = it.lookahead }
                out = BufferedOutputStream(FileOutputStream(audioTmp), 1 shl 16)
                // Headers go in front later (they need the measured loudness): audio pages start at 2.
                writer = OggOpusWriter(out!!, serial, firstSequence = 2)
                frame = FloatArray(OpusEncoder.FRAME * ch)
            }
            loudness!!.add(chunk.pcm, chunk.frames)
            push(resampler!!.process(chunk.pcm, chunk.frames), real = true)
        }

        private fun push(pcm: FloatArray, real: Boolean) {
            if (real) this.real += pcm.size / channels
            var i = 0
            while (i < pcm.size) {
                val n = minOf(frame.size - frameFill, pcm.size - i)
                System.arraycopy(pcm, i, frame, frameFill, n)
                frameFill += n
                i += n
                if (frameFill == frame.size) encodeFrame()
            }
        }

        private fun encodeFrame() {
            val packet = encoder!!.encode(frame)
            encoded += OpusEncoder.FRAME
            writer!!.writePacket(packet, granuleAfter = encoded)
            frameFill = 0
        }

        fun finish(output: File, tags: List<Pair<String, String>>): TranscodeResult {
            val enc = encoder ?: throw IOException("no audio decoded")
            try {
                push(resampler!!.finish(), real = true)
                // Flush the encoder's lookahead with silence, then pad the last frame.
                while (encoded < real + preSkip) {
                    val zeros = FloatArray(frame.size - frameFill)
                    push(zeros, real = false)
                }
                writer!!.finish(finalGranule = preSkip + real)
                out!!.close()
            } finally {
                enc.close()
            }
            val lufs = loudness!!.integrated()
            val allTags = tags.filterNot { it.first.equals("R128_TRACK_GAIN", true) } +
                listOfNotNull(lufs?.let { "R128_TRACK_GAIN" to Loudness.r128GainQ78(it).toString() })
            FileOutputStream(output).use { fos ->
                val head = BufferedOutputStream(fos)
                OggOpusWriter(head, serial, firstSequence = 0)
                    .writeHeaders(channels, preSkip, inputRate, tags = OpusTags("Melobox (libopus ${OpusEncoder.version})", allTags))
                head.flush()
                audioTmp.inputStream().use { it.copyTo(fos, 1 shl 16) }
            }
            return TranscodeResult(output.length(), real * 1000 / 48000, lufs)
        }
    }

    /** Any format MediaCodec can decode on this phone (FLAC, MP3, AAC, Vorbis, Opus, PCM). */
    private class CodecSource(private val extractor: MediaExtractorCompat, format: MediaFormat) : PcmSource {
        private val codec: MediaCodec = MediaCodec.createDecoderByType(format.getString(MediaFormat.KEY_MIME)!!)
        override var sampleRate = format.getInteger(MediaFormat.KEY_SAMPLE_RATE)
        private var srcChannels = format.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
        override val channels get() = minOf(2, srcChannels)
        private var float = false
        private var inputDone = false
        private var atEnd = false
        private val info = MediaCodec.BufferInfo()

        init {
            // Ask for float output (no 24 → 16-bit truncation); fall back if the decoder refuses.
            try {
                format.setInteger(MediaFormat.KEY_PCM_ENCODING, AudioFormat.ENCODING_PCM_FLOAT)
                codec.configure(format, null, null, 0)
            } catch (e: Exception) {
                codec.reset()
                format.removeKey(MediaFormat.KEY_PCM_ENCODING)
                codec.configure(format, null, null, 0)
            }
            codec.start()
            readFormat(codec.outputFormat)
        }

        private fun readFormat(f: MediaFormat) {
            sampleRate = f.getInteger(MediaFormat.KEY_SAMPLE_RATE)
            srcChannels = f.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
            float = f.containsKey(MediaFormat.KEY_PCM_ENCODING) && f.getInteger(MediaFormat.KEY_PCM_ENCODING) == AudioFormat.ENCODING_PCM_FLOAT
        }

        override fun next(): Chunk? {
            while (true) {
                if (!inputDone) {
                    val i = codec.dequeueInputBuffer(TIMEOUT_US)
                    if (i >= 0) {
                        val buf = codec.getInputBuffer(i)!!
                        val n = if (atEnd) -1 else extractor.readSampleData(buf, 0)
                        if (n < 0) {
                            codec.queueInputBuffer(i, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            inputDone = true
                        } else {
                            val t = extractor.sampleTime
                            codec.queueInputBuffer(i, 0, n, t, 0)
                            atEnd = !advance(extractor, t)
                        }
                    }
                }
                val o = codec.dequeueOutputBuffer(info, TIMEOUT_US)
                when {
                    o == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> readFormat(codec.outputFormat)
                    o >= 0 -> {
                        val eos = info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0
                        // The format of this very buffer: decoders may change it without telling.
                        codec.getOutputFormat(o).let(::readFormat)
                        val buf = codec.getOutputBuffer(o)!!.order(ByteOrder.nativeOrder())
                        buf.position(info.offset).limit(info.offset + info.size)
                        val chunk = if (info.size > 0) toChunk(buf, info.presentationTimeUs) else null
                        codec.releaseOutputBuffer(o, false)
                        if (chunk != null) return chunk
                        if (eos) return null
                    }
                }
            }
        }

        private fun toChunk(buf: ByteBuffer, timeUs: Long): Chunk {
            val samples = if (float) buf.remaining() / 4 else buf.remaining() / 2
            val src = FloatArray(samples)
            if (float) buf.asFloatBuffer().get(src) else {
                val s = buf.asShortBuffer()
                for (i in 0 until samples) src[i] = s.get(i) / 32768f
            }
            val frames = samples / srcChannels
            return Chunk(downmix(src, frames, srcChannels), frames, timeUs)
        }

        override fun release() {
            runCatching { codec.stop() }
            codec.release()
        }
    }

    /** WAV/PCM straight from the extractor, in whatever integer or float encoding it has. */
    private class RawSource(private val extractor: MediaExtractorCompat, format: MediaFormat) : PcmSource {
        override val sampleRate = format.getInteger(MediaFormat.KEY_SAMPLE_RATE)
        private val srcChannels = format.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
        override val channels get() = minOf(2, srcChannels)
        private val encoding =
            if (format.containsKey(MediaFormat.KEY_PCM_ENCODING)) format.getInteger(MediaFormat.KEY_PCM_ENCODING) else AudioFormat.ENCODING_PCM_16BIT
        private val bytes = when (encoding) {
            AudioFormat.ENCODING_PCM_8BIT -> 1
            AudioFormat.ENCODING_PCM_16BIT -> 2
            AudioFormat.ENCODING_PCM_24BIT_PACKED -> 3
            AudioFormat.ENCODING_PCM_32BIT, AudioFormat.ENCODING_PCM_FLOAT -> 4
            else -> throw IOException("unsupported PCM encoding $encoding")
        }
        private var buf = ByteBuffer.allocate(256 * 1024).order(ByteOrder.LITTLE_ENDIAN)
        private var atEnd = false

        override fun next(): Chunk? {
            if (atEnd) return null
            val size = extractor.sampleSize.toInt()
            if (size < 0) return null
            if (buf.capacity() < size) buf = ByteBuffer.allocate(size).order(ByteOrder.LITTLE_ENDIAN)
            buf.clear()
            val n = extractor.readSampleData(buf, 0)
            if (n < 0) return null
            val time = extractor.sampleTime
            atEnd = !advance(extractor, time)
            buf.position(0).limit(n)
            val samples = n / bytes
            val out = FloatArray(samples)
            for (i in 0 until samples) {
                out[i] = when (encoding) {
                    AudioFormat.ENCODING_PCM_8BIT -> ((buf.get().toInt() and 0xff) - 128) / 128f
                    AudioFormat.ENCODING_PCM_16BIT -> buf.short / 32768f
                    AudioFormat.ENCODING_PCM_24BIT_PACKED -> {
                        val b0 = buf.get().toInt() and 0xff
                        val b1 = buf.get().toInt() and 0xff
                        val b2 = buf.get().toInt()
                        ((b2 shl 16) or (b1 shl 8) or b0) / 8388608f
                    }
                    AudioFormat.ENCODING_PCM_32BIT -> buf.int / 2147483648f
                    else -> buf.float
                }
            }
            val frames = samples / srcChannels
            return Chunk(downmix(out, frames, srcChannels), frames, time)
        }

        override fun release() = Unit
    }

    /** ALAC: no MediaCodec on most phones, so our own bit-exact decoder. */
    private class AlacSource(private val extractor: MediaExtractorCompat, format: MediaFormat) : PcmSource {
        private val config: AlacConfig
        private val core: AlacCore
        private var frame = ByteArray(64 * 1024)
        private val pcm: ByteArray
        override val sampleRate: Int
        override val channels: Int

        init {
            val csd = format.getByteBuffer("csd-0") ?: throw IOException("ALAC without config")
            val cookie = ByteArray(csd.remaining()).also { csd.duplicate().get(it) }
            config = AlacConfig.parse(cookie)
            core = AlacCore(config)
            pcm = ByteArray(config.frameLength * config.numChannels * config.outputBytesPerSample)
            sampleRate = config.sampleRate
            channels = minOf(2, config.numChannels)
        }

        private var atEnd = false

        override fun next(): Chunk? {
            if (atEnd) return null
            val size = extractor.sampleSize.toInt()
            if (size < 0) return null
            if (frame.size < size + 8) frame = ByteArray(size + 8)
            val buf = ByteBuffer.wrap(frame)
            val n = extractor.readSampleData(buf, 0)
            if (n < 0) return null
            val time = extractor.sampleTime
            atEnd = !advance(extractor, time)
            val samples = core.decode(frame, n, pcm)
            val ch = config.numChannels
            val bps = config.outputBytesPerSample
            val out = FloatArray(samples * ch)
            val scale = when (config.bitDepth) { 16 -> 1f / 32768f; 20, 24 -> 1f / 8388608f; else -> 1f / 2147483648f }
            for (i in out.indices) {
                val o = i * bps
                val v = when (bps) {
                    2 -> ((pcm[o + 1].toInt() shl 8) or (pcm[o].toInt() and 0xff)).toShort().toInt()
                    3 -> (pcm[o + 2].toInt() shl 16) or ((pcm[o + 1].toInt() and 0xff) shl 8) or (pcm[o].toInt() and 0xff)
                    else -> (pcm[o + 3].toInt() shl 24) or ((pcm[o + 2].toInt() and 0xff) shl 16) or ((pcm[o + 1].toInt() and 0xff) shl 8) or (pcm[o].toInt() and 0xff)
                }
                out[i] = v * scale
            }
            return Chunk(downmix(out, samples, ch), samples, time)
        }

        override fun release() = Unit
    }

    companion object {
        private const val TIMEOUT_US = 10_000L

        /**
         * Moves to the next sample; false at the end. MediaExtractorCompat (Media3 1.11) keeps
         * returning the last sample with advance() = true at the end of some files, so a sample
         * time that does not move forward also counts as the end.
         */
        private fun advance(e: MediaExtractorCompat, before: Long): Boolean =
            e.advance() && e.sampleTime >= 0 && e.sampleTime > before

        /** MIME type of the first audio track ("audio/flac", "audio/alac", …), or null. */
        fun audioMime(context: Context, file: File): String? {
            val e = MediaExtractorCompat(context)
            return try {
                e.setDataSource(Uri.fromFile(file), 0)
                (0 until e.trackCount).firstNotNullOfOrNull { i ->
                    e.getTrackFormat(i).getString(MediaFormat.KEY_MIME)?.takeIf { it.startsWith("audio/") }
                }
            } catch (_: IOException) {
                null
            } finally {
                e.release()
            }
        }

        /** Mono and stereo pass through; more channels fold to stereo (front L/R plus centre). */
        private fun downmix(src: FloatArray, frames: Int, ch: Int): FloatArray {
            if (ch <= 2) return if (src.size == frames * ch) src else src.copyOf(frames * ch)
            val out = FloatArray(frames * 2)
            for (f in 0 until frames) {
                val b = f * ch
                val c = src[b + 2] * 0.7071f
                out[2 * f] = (src[b] + c) * 0.7071f
                out[2 * f + 1] = (src[b + 1] + c) * 0.7071f
            }
            return out
        }
    }
}
