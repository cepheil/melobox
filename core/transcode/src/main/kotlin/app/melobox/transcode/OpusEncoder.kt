package app.melobox.transcode

import java.io.Closeable

/** libopus encoder (built from source, see src/main/cpp), 48 kHz, music tuning, VBR. */
class OpusEncoder(val channels: Int, bitrate: Int) : Closeable {
    private var handle: Long = nativeCreate(channels, bitrate).also { require(it != 0L) { "opus_encoder_create failed" } }
    private val packet = ByteArray(MAX_PACKET)

    /** Encoder delay in 48 kHz samples: becomes the stream's pre-skip. */
    val lookahead: Int get() = nativeLookahead(handle)

    /** Encodes exactly [FRAME] interleaved frames. */
    fun encode(pcm: FloatArray): ByteArray {
        require(pcm.size == FRAME * channels)
        val n = nativeEncode(handle, pcm, FRAME, packet)
        check(n > 0) { "opus_encode_float failed: $n" }
        return packet.copyOf(n)
    }

    override fun close() {
        if (handle != 0L) nativeDestroy(handle)
        handle = 0
    }

    companion object {
        /** 20 ms at 48 kHz. */
        const val FRAME = 960
        private const val MAX_PACKET = 4000

        init {
            System.loadLibrary("melobox_opus")
        }

        val version: String get() = nativeVersion()

        @JvmStatic private external fun nativeCreate(channels: Int, bitrate: Int): Long
        @JvmStatic private external fun nativeLookahead(handle: Long): Int
        @JvmStatic private external fun nativeEncode(handle: Long, pcm: FloatArray, frameSize: Int, out: ByteArray): Int
        @JvmStatic private external fun nativeDestroy(handle: Long)
        @JvmStatic private external fun nativeVersion(): String
    }
}
