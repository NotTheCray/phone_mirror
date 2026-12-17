package dev.phonemirror.protocol

import java.io.DataInputStream
import java.io.EOFException
import java.nio.ByteBuffer

/** Wire format, see protocol/PROTOCOL.md. */
enum class FrameType(val code: Int) {
    HELLO(0x01), HELLO_ACK(0x02),
    VIDEO_FORMAT(0x10), VIDEO_CONFIG(0x11), VIDEO_FRAME(0x12),
    AUDIO_FORMAT(0x20), AUDIO_FRAME(0x21),
    CONTROL(0x30);

    companion object {
        fun of(code: Int): FrameType =
            entries.firstOrNull { it.code == code }
                ?: throw ProtocolException("unknown frame type 0x%02x".format(code))
    }
}

class ProtocolException(message: String) : java.io.IOException(message)

class Frame(val type: FrameType, val flags: Int, val ptsUs: Long, val payload: ByteArray) {
    val isKeyframe: Boolean get() = flags and FLAG_KEYFRAME != 0
    val isVideo: Boolean get() = type.code in 0x10..0x1F

    override fun equals(other: Any?) = other is Frame && type == other.type && flags == other.flags &&
        ptsUs == other.ptsUs && payload.contentEquals(other.payload)
    override fun hashCode() = (type.hashCode() * 31 + flags) * 31 + payload.contentHashCode()
    override fun toString() = "Frame($type, flags=$flags, pts=$ptsUs, ${payload.size} bytes)"

    fun jsonString(): String = payload.toString(Charsets.UTF_8)

    companion object {
        const val FLAG_KEYFRAME = 0x01
        fun json(type: FrameType, json: String, ptsUs: Long = 0) = Frame(type, 0, ptsUs, json.toByteArray(Charsets.UTF_8))
    }
}

object Framing {
    const val HEADER_LEN = 14
    const val MAX_PAYLOAD = 8 * 1024 * 1024
    const val PROTOCOL_VERSION = 1
    const val PORT = 27183
    const val SERVICE_TYPE = "_phonemirror._tcp."

    fun encode(f: Frame): ByteArray =
        ByteBuffer.allocate(HEADER_LEN + f.payload.size)
            .put(f.type.code.toByte()).put(f.flags.toByte()).putLong(f.ptsUs).putInt(f.payload.size)
            .put(f.payload).array()

    /** Blocking read of one frame. Throws [EOFException] at end of stream, [ProtocolException] on bad data. */
    fun read(input: DataInputStream): Frame {
        val type = FrameType.of(input.readUnsignedByte())
        val flags = input.readUnsignedByte()
        val pts = input.readLong()
        val len = input.readInt()
        if (len < 0 || len > MAX_PAYLOAD) throw ProtocolException("payload too large: $len")
        val payload = ByteArray(len)
        input.readFully(payload)
        return Frame(type, flags, pts, payload)
    }
}
