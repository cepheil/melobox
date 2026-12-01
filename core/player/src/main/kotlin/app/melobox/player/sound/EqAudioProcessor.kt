package app.melobox.player.sound

import app.melobox.player.alac.AlacAudioRenderer
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector
import androidx.media3.exoplayer.audio.AudioRendererEventListener
import androidx.media3.exoplayer.Renderer
import android.os.Handler
import android.content.Context
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.AudioProcessor.AudioFormat
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import java.nio.ByteBuffer
import kotlin.math.roundToInt

/** Media3 adapter for [SoundChain]: 16-bit and float PCM; other encodings pass through untouched. */
@OptIn(UnstableApi::class)
class EqAudioProcessor : BaseAudioProcessor() {

    /** Written from the main thread, read on the audio thread. */
    @Volatile
    var params: EqParams = EqParams()

    private var chain: SoundChain? = null
    private var scratch = FloatArray(0)

    override fun onConfigure(inputAudioFormat: AudioFormat): AudioFormat {
        if (inputAudioFormat.encoding != C.ENCODING_PCM_16BIT && inputAudioFormat.encoding != C.ENCODING_PCM_FLOAT) {
            return AudioFormat.NOT_SET // inactive: Media3 skips this processor
        }
        chain = SoundChain(inputAudioFormat.sampleRate, inputAudioFormat.channelCount)
        return inputAudioFormat
    }

    override fun queueInput(inputBuffer: ByteBuffer) {
        val bytes = inputBuffer.remaining()
        if (bytes == 0) return
        val out = replaceOutputBuffer(bytes)
        val p = params
        val c = chain
        if (c == null || p.isFlat) {
            out.put(inputBuffer)
            out.flip()
            return
        }
        c.update(p)
        val format = inputAudioFormat
        val isFloat = format.encoding == C.ENCODING_PCM_FLOAT
        val samples = bytes / if (isFloat) 4 else 2
        if (scratch.size < samples) scratch = FloatArray(samples)
        if (isFloat) {
            for (i in 0 until samples) scratch[i] = inputBuffer.getFloat()
        } else {
            for (i in 0 until samples) scratch[i] = inputBuffer.getShort() / 32768f
        }
        c.process(scratch, samples / format.channelCount)
        if (isFloat) {
            for (i in 0 until samples) out.putFloat(scratch[i])
        } else {
            for (i in 0 until samples) out.putShort((scratch[i] * 32767f).roundToInt().coerceIn(-32768, 32767).toShort())
        }
        out.flip()
    }

    override fun onFlush(streamMetadata: AudioProcessor.StreamMetadata) {
        chain?.reset()
    }

    override fun onReset() {
        chain = null
    }
}

/** Renderers whose audio sink runs our sound chain. */
@OptIn(UnstableApi::class)
class SoundRenderersFactory(context: Context, private val processor: EqAudioProcessor) : DefaultRenderersFactory(context) {
    override fun buildAudioSink(
        context: Context,
        enableFloatOutput: Boolean,
        enableAudioTrackPlaybackParams: Boolean,
    ): AudioSink = DefaultAudioSink.Builder(context)
        .setEnableFloatOutput(enableFloatOutput)
        .setEnableAudioOutputPlaybackParameters(enableAudioTrackPlaybackParams)
        .setAudioProcessors(arrayOf(processor))
        .build()

    override fun buildAudioRenderers(
        context: Context,
        extensionRendererMode: Int,
        mediaCodecSelector: MediaCodecSelector,
        enableDecoderFallback: Boolean,
        audioSink: AudioSink,
        eventHandler: Handler,
        eventListener: AudioRendererEventListener,
        out: ArrayList<Renderer>,
    ) {
        super.buildAudioRenderers(context, extensionRendererMode, mediaCodecSelector, enableDecoderFallback, audioSink, eventHandler, eventListener, out)
        // Last, so a system ALAC decoder (where the phone has one) is preferred.
        out.add(AlacAudioRenderer(eventHandler, eventListener, audioSink))
    }
}
