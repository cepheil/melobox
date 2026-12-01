package app.melobox.player.alac

import android.os.Handler
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import androidx.media3.common.util.Util
import androidx.media3.decoder.CryptoConfig
import androidx.media3.decoder.DecoderException
import androidx.media3.decoder.DecoderInputBuffer
import androidx.media3.decoder.SimpleDecoder
import androidx.media3.decoder.SimpleDecoderOutputBuffer
import androidx.media3.exoplayer.audio.AudioRendererEventListener
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DecoderAudioRenderer

/** Media3 decoder around [AlacCore]: one ALAC frame in, interleaved PCM out. */
@OptIn(UnstableApi::class)
class AlacDecoder(format: Format) : SimpleDecoder<DecoderInputBuffer, SimpleDecoderOutputBuffer, DecoderException>(
    // SimpleDecoder fills the arrays itself through createInputBuffer/createOutputBuffer.
    @Suppress("UNCHECKED_CAST") (arrayOfNulls<DecoderInputBuffer>(BUFFERS) as Array<DecoderInputBuffer>),
    @Suppress("UNCHECKED_CAST") (arrayOfNulls<SimpleDecoderOutputBuffer>(BUFFERS) as Array<SimpleDecoderOutputBuffer>),
) {
    val config: AlacConfig = AlacConfig.parse(format.initializationData.first())
    private val core = AlacCore(config)
    private var frame = ByteArray(0)
    private val pcm = ByteArray(config.frameLength * config.numChannels * config.outputBytesPerSample)

    init {
        val maxFrame = when {
            format.maxInputSize != Format.NO_VALUE -> format.maxInputSize
            config.maxFrameBytes > 0 -> config.maxFrameBytes
            // Worst case: an uncompressed frame plus headers.
            else -> config.frameLength * config.numChannels * 4 + 64
        }
        setInitialInputBufferSize(maxFrame)
    }

    val pcmEncoding: Int get() = when (config.bitDepth) {
        16 -> C.ENCODING_PCM_16BIT
        20, 24 -> C.ENCODING_PCM_24BIT
        else -> C.ENCODING_PCM_32BIT
    }

    override fun getName() = "melobox-alac"

    override fun createInputBuffer() = DecoderInputBuffer(DecoderInputBuffer.BUFFER_REPLACEMENT_MODE_NORMAL)

    override fun createOutputBuffer() = SimpleDecoderOutputBuffer { releaseOutputBuffer(it) }

    override fun createUnexpectedDecodeException(error: Throwable) = DecoderException("Unexpected ALAC decode error", error)

    override fun decode(inputBuffer: DecoderInputBuffer, outputBuffer: SimpleDecoderOutputBuffer, reset: Boolean): DecoderException? {
        val data = inputBuffer.data ?: return DecoderException("No input data")
        val size = data.remaining()
        if (frame.size < size + 8) frame = ByteArray(size + 8)
        data.get(frame, 0, size)
        val samples = try {
            core.decode(frame, size, pcm)
        } catch (e: AlacFormatException) {
            return DecoderException(e.message ?: "Bad ALAC frame", e)
        } catch (e: IndexOutOfBoundsException) {
            return DecoderException("Corrupt ALAC frame", e)
        }
        val bytes = samples * config.numChannels * config.outputBytesPerSample
        val out = outputBuffer.init(inputBuffer.timeUs, bytes)
        out.put(pcm, 0, bytes)
        out.position(0)
        return null
    }

    private companion object {
        const val BUFFERS = 16
    }
}

/**
 * Plays ALAC when the phone has no ALAC MediaCodec (most Android phones). Added after the
 * MediaCodec audio renderer, so a system decoder still wins where one exists.
 */
@OptIn(UnstableApi::class)
class AlacAudioRenderer(handler: Handler?, listener: AudioRendererEventListener?, sink: AudioSink) :
    DecoderAudioRenderer<AlacDecoder>(handler, listener, sink) {

    override fun getName() = "AlacAudioRenderer"

    override fun supportsFormatInternal(format: Format): Int {
        if (format.sampleMimeType != MimeTypes.AUDIO_ALAC) return C.FORMAT_UNSUPPORTED_TYPE
        val cookie = format.initializationData.firstOrNull() ?: return C.FORMAT_UNSUPPORTED_SUBTYPE
        val config = runCatching { AlacConfig.parse(cookie) }.getOrNull() ?: return C.FORMAT_UNSUPPORTED_SUBTYPE
        val encoding = when (config.bitDepth) { 16 -> C.ENCODING_PCM_16BIT; 20, 24 -> C.ENCODING_PCM_24BIT; else -> C.ENCODING_PCM_32BIT }
        return if (sinkSupportsFormat(Util.getPcmFormat(encoding, config.numChannels, config.sampleRate))) {
            C.FORMAT_HANDLED
        } else {
            C.FORMAT_UNSUPPORTED_SUBTYPE
        }
    }

    override fun createDecoder(format: Format, cryptoConfig: CryptoConfig?) = AlacDecoder(format)

    override fun getOutputFormat(decoder: AlacDecoder): Format =
        Util.getPcmFormat(decoder.pcmEncoding, decoder.config.numChannels, decoder.config.sampleRate)
}
