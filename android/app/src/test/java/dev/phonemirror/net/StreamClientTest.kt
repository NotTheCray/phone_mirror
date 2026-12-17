package dev.phonemirror.net

import dev.phonemirror.protocol.Control
import dev.phonemirror.protocol.Frame
import dev.phonemirror.protocol.FrameType
import dev.phonemirror.protocol.Framing
import dev.phonemirror.protocol.Hello
import dev.phonemirror.protocol.HelloAck
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.io.DataInputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import kotlin.concurrent.thread

class StreamClientTest {
    private val server = ServerSocket(0, 1, InetAddress.getLoopbackAddress())
    private val pc get() = PcInfo("pc1", "PC", InetAddress.getLoopbackAddress(), server.localPort)
    private val hello = Hello(1, "dev", "Galaxy")

    @AfterEach fun tearDown() = server.close()

    private fun fakePc(ack: String, after: (Socket) -> Unit = {}) = thread {
        server.accept().use { s ->
            val first = Framing.read(DataInputStream(s.getInputStream()))
            assertEquals(FrameType.HELLO, first.type)
            s.getOutputStream().write(Framing.encode(Frame.json(FrameType.HELLO_ACK, ack)))
            after(s)
        }
    }

    @Test
    fun connectSendsHelloAndReturnsAck() = runBlocking {
        val t = fakePc("""{"accepted":true,"reason":null}""")
        val c = StreamClient()
        assertEquals(HelloAck(true, null), c.connect(pc, hello))
        c.close(); t.join()
    }

    @Test
    fun deniedAckIsReturned() = runBlocking {
        val t = fakePc("""{"accepted":false,"reason":"denied"}""")
        val c = StreamClient()
        assertEquals(HelloAck(false, "denied"), c.connect(pc, hello))
        c.close(); t.join()
    }

    @Test
    fun controlsFlowEmitsIncomingControl() = runBlocking {
        val t = fakePc("""{"accepted":true,"reason":null}""") { s ->
            s.getOutputStream().write(Framing.encode(Control("requestKeyframe").toFrame()))
            Thread.sleep(300)
        }
        val c = StreamClient()
        c.connect(pc, hello)
        val ctl = withTimeout(2000) { c.controls.first() }
        assertEquals(Control("requestKeyframe"), ctl)
        c.close(); t.join()
    }

    @Test
    fun sentFramesArriveInOrder() = runBlocking {
        val got = mutableListOf<FrameType>()
        val t = fakePc("""{"accepted":true,"reason":null}""") { s ->
            val input = DataInputStream(s.getInputStream())
            repeat(2) { got += Framing.read(input).type }
        }
        val c = StreamClient()
        c.connect(pc, hello)
        c.send(Frame.json(FrameType.VIDEO_FORMAT, """{"width":1,"height":1}"""))
        c.send(Frame(FrameType.AUDIO_FRAME, 0, 1, ByteArray(1920)))
        t.join(2000)
        assertEquals(listOf(FrameType.VIDEO_FORMAT, FrameType.AUDIO_FRAME), got)
        c.close()
    }
}

class StreamClientTimeoutTest {
    private val server = ServerSocket(0, 1, InetAddress.getLoopbackAddress())
    @AfterEach fun tearDown() = server.close()

    @Test
    fun closesWhenPcGoesSilent() = runBlocking {
        val t = thread {
            server.accept().use { s ->
                Framing.read(DataInputStream(s.getInputStream()))
                s.getOutputStream().write(Framing.encode(Frame.json(FrameType.HELLO_ACK, """{"accepted":true,"reason":null}""")))
                Thread.sleep(1500) // half-open: no pings, no FIN
            }
        }
        val c = StreamClient(readTimeoutMs = 300)
        c.connect(PcInfo("pc", "PC", InetAddress.getLoopbackAddress(), server.localPort), Hello(1, "d", "G"))
        withTimeout(1200) { c.closed.first { it } }
        t.join()
    }
}

class SendQueueTest {
    private fun video(ptsMs: Long, key: Boolean = false) =
        Frame(FrameType.VIDEO_FRAME, if (key) Frame.FLAG_KEYFRAME else 0, ptsMs * 1000, ByteArray(10))
    private fun audio(ptsMs: Long) = Frame(FrameType.AUDIO_FRAME, 0, ptsMs * 1000, ByteArray(1920))

    @Test
    fun videoBacklogDropsDeltaFramesKeepsAudio() {
        var keyframeRequests = 0
        val q = SendQueue(maxVideoBacklogUs = 200_000) { keyframeRequests++ }
        q.offer(video(0, key = true))
        for (ms in 10L..300L step 10) {
            q.offer(audio(ms))
            q.offer(video(ms))
        }
        val left = q.drain()
        assertEquals(30, left.count { it.type == FrameType.AUDIO_FRAME }, "audio is never dropped")
        assertTrue(left.count { it.type == FrameType.VIDEO_FRAME && !it.isKeyframe } < 30, "old delta frames dropped")
        assertEquals(1, keyframeRequests)
        // after a keyframe, delta frames flow again
        q.offer(video(310, key = true)); q.offer(video(320))
        val after = q.drain()
        assertTrue(after.any { it.type == FrameType.VIDEO_FRAME && it.ptsUs == 320_000L })
    }

    @Test
    fun noDropWithoutBacklog() {
        val q = SendQueue(maxVideoBacklogUs = 200_000) { error("no keyframe request expected") }
        q.offer(video(0, key = true)); q.offer(video(10)); q.offer(video(20))
        assertEquals(3, q.drain().size)
    }

    @Test
    fun closedQueueReturnsNull() {
        val q = SendQueue {}
        q.close()
        assertFalse(q.offer(audio(0)))
        assertEquals(null, q.take())
    }

    @Test
    fun overflowClosesQueue() {
        var overflow = 0
        val q = SendQueue(maxBytes = 5000, onOverflow = { overflow++ }) {}
        assertTrue(q.offer(audio(0))); assertTrue(q.offer(audio(10)))
        assertFalse(q.offer(audio(20)))
        assertEquals(1, overflow)
        assertEquals(null, q.take())
    }
}
