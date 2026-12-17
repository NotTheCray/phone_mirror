package dev.phonemirror.net

import dev.phonemirror.protocol.Control
import dev.phonemirror.protocol.Frame
import dev.phonemirror.protocol.FrameType
import dev.phonemirror.protocol.Framing
import dev.phonemirror.protocol.Hello
import dev.phonemirror.protocol.HelloAck
import dev.phonemirror.protocol.ProtocolException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext
import java.io.BufferedOutputStream
import java.io.DataInputStream
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import kotlin.concurrent.thread

data class PcInfo(val id: String, val name: String, val host: InetAddress, val port: Int)

/** One TCP session to the PC. Writer and reader run on their own threads (blocking IO). */
class StreamClient(
    /** The PC pings every second; no data for this long means the PC is gone (half-open TCP). */
    private val readTimeoutMs: Int = 5000,
) : dev.phonemirror.session.Transport {
    private val socket = Socket()
    private val queue = SendQueue(onOverflow = { close() }) { send(Control("requestKeyframe").toFrame().also { localKeyframeRequests.tryEmit(Unit) }) }
    private val _controls = Channel<Control>(capacity = 64, onBufferOverflow = BufferOverflow.DROP_OLDEST)
    private val _closed = MutableStateFlow(false)

    /** Controls sent by the PC (single consumer; buffered until collected). */
    override val controls: Flow<Control> = _controls.receiveAsFlow()
    /** Emits when the local queue dropped video and wants a keyframe from the encoder. */
    val localKeyframeRequests = MutableSharedFlow<Unit>(extraBufferCapacity = 4, onBufferOverflow = BufferOverflow.DROP_OLDEST)
    /** True once the connection is gone (error, EOF or [close]). */
    override val closed: StateFlow<Boolean> = _closed

    suspend fun connect(pc: PcInfo, hello: Hello): HelloAck = withContext(Dispatchers.IO) {
        socket.tcpNoDelay = true
        socket.connect(InetSocketAddress(pc.host, pc.port), 5000)
        socket.soTimeout = 35_000 // pairing prompt waits up to 30 s
        val out = socket.getOutputStream()
        out.write(Framing.encode(Frame.json(FrameType.HELLO, hello.toJson())))
        out.flush()
        val input = DataInputStream(socket.getInputStream().buffered())
        val first = Framing.read(input)
        if (first.type != FrameType.HELLO_ACK) throw ProtocolException("expected HELLO_ACK, got ${first.type}")
        val ack = HelloAck.fromJson(first.jsonString())
        if (!ack.accepted) {
            close()
            return@withContext ack
        }
        socket.soTimeout = readTimeoutMs
        startWriter(BufferedOutputStream(out, 64 * 1024))
        startReader(input)
        ack
    }

    /** Queue a frame (never blocks). Local keyframe requests are not sent to the PC. */
    override fun send(f: Frame) {
        if (f.type == FrameType.CONTROL && f.jsonString().contains("\"requestKeyframe\"")) return
        queue.offer(f)
    }

    private fun startWriter(out: BufferedOutputStream) = thread(name = "pm-writer", isDaemon = true) {
        try {
            while (true) {
                val f = queue.take() ?: break
                out.write(Framing.encode(f))
                out.flush()
            }
        } catch (_: Exception) {
        } finally {
            close()
        }
    }

    private fun startReader(input: DataInputStream) = thread(name = "pm-reader", isDaemon = true) {
        try {
            while (true) {
                val f = Framing.read(input)
                if (f.type == FrameType.CONTROL) _controls.trySend(Control.fromJson(f.jsonString()))
            }
        } catch (_: Exception) {
        } finally {
            close()
        }
    }

    override fun close() {
        queue.close()
        _controls.close()
        try { socket.close() } catch (_: Exception) {}
        _closed.value = true
    }
}
