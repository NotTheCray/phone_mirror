package dev.phonemirror.protocol

import org.junit.jupiter.api.Assertions.assertArrayEquals
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import java.io.ByteArrayInputStream
import java.io.DataInputStream
import java.nio.ByteBuffer

class FramingTest {
    private fun read(bytes: ByteArray) = Framing.read(DataInputStream(ByteArrayInputStream(bytes)))

    @Test
    fun roundtripAllTypes() {
        for (t in FrameType.entries) {
            val f = Frame(t, 1, -42, "payload".toByteArray())
            val bytes = Framing.encode(f)
            assertEquals(Framing.HEADER_LEN + 7, bytes.size)
            assertEquals(f, read(bytes))
        }
    }

    @Test
    fun rejectsOversize() {
        val h = ByteBuffer.allocate(14).put(0x12).put(0).putLong(0).putInt(Framing.MAX_PAYLOAD + 1).array()
        assertThrows<ProtocolException> { read(h) }
    }

    @Test
    fun rejectsUnknownType() {
        val h = ByteBuffer.allocate(14).put(0x7F).put(0).putLong(0).putInt(0).array()
        val e = assertThrows<ProtocolException> { read(h) }
        assertEquals("unknown frame type 0x7f", e.message)
    }

    @Test
    fun controlOmitsAbsentFields() {
        assertEquals("""{"cmd":"setAudioMode","mode":"both"}""", Control("setAudioMode", mode = "both").toJson())
        assertEquals(Control("visibility", visible = false), Control.fromJson("""{"cmd":"visibility","visible":false}"""))
    }

    @Test
    fun goldenHelloMatchesRust() {
        val golden = javaClass.classLoader!!.getResourceAsStream("hello.bin")!!.readBytes()
        val hello = Hello(1, "00000000-0000-0000-0000-000000000001", "Test")
        assertArrayEquals(golden, Framing.encode(Frame.json(FrameType.HELLO, hello.toJson())))
    }
}
