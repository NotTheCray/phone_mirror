package dev.phonemirror.session

import dev.phonemirror.protocol.Control
import dev.phonemirror.protocol.Frame
import dev.phonemirror.protocol.FrameType
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class FakeTransport : Transport {
    val sent = mutableListOf<Frame>()
    val incoming = Channel<Control>(Channel.UNLIMITED)
    val closedFlow = MutableStateFlow(false)
    override fun send(f: Frame) { sent += f }
    override val controls: Flow<Control> = incoming.receiveAsFlow()
    override val closed: StateFlow<Boolean> = closedFlow
    override fun close() { closedFlow.value = true }
    fun controlsSent() = sent.filter { it.type == FrameType.CONTROL }.map { Control.fromJson(it.jsonString()) }
}

class FakeVideo : VideoSource {
    var started: Triple<Int, Int, Preset>? = null
    var keyframeRequests = 0
    var stopped = false
    override fun start(width: Int, height: Int, preset: Preset, out: (Frame) -> Unit) {
        started = Triple(width, height, preset)
        out(Frame(FrameType.VIDEO_CONFIG, 0, 0, byteArrayOf(0, 0, 0, 1, 0x67)))
        out(Frame(FrameType.VIDEO_FRAME, Frame.FLAG_KEYFRAME, 1, byteArrayOf(0, 0, 0, 1, 0x65)))
    }
    override fun requestKeyframe() { keyframeRequests++ }
    override fun stop() { stopped = true }
}

@OptIn(ExperimentalCoroutinesApi::class)
class MirrorSessionTest {
    private fun session(t: FakeTransport, v: FakeVideo, scope: TestScope) =
        MirrorSession(t, v, null, srcWidth = 1440, srcHeight = 3120, preset = Preset.FAST, scope = scope.backgroundScope)

    @Test
    fun startSendsFormatBeforeFrames() = runTest(UnconfinedTestDispatcher()) {
        val t = FakeTransport(); val v = FakeVideo()
        session(t, v, this).start()
        val video = t.sent.filter { it.isVideo }
        assertEquals(FrameType.VIDEO_FORMAT, video.first().type)
        assertEquals("""{"width":576,"height":1248}""", video.first().jsonString())
        assertEquals(Triple(576, 1248, Preset.FAST), v.started)
    }

    @Test
    fun projectionStopSendsStopControl() = runTest(UnconfinedTestDispatcher()) {
        val t = FakeTransport(); val v = FakeVideo()
        val s = session(t, v, this)
        s.start()
        s.onProjectionStopped()
        assertEquals(listOf(Control("stop")), t.controlsSent())
        assertTrue(v.stopped)
        assertTrue(t.closedFlow.value)
        assertEquals(SessionState.Stopped, s.state.value)
    }

    @Test
    fun remoteRequestKeyframeForwardsToEncoder() = runTest(UnconfinedTestDispatcher()) {
        val t = FakeTransport(); val v = FakeVideo()
        session(t, v, this).start()
        t.incoming.send(Control("requestKeyframe"))
        assertEquals(1, v.keyframeRequests)
    }

    @Test
    fun transportLossStopsSession() = runTest(UnconfinedTestDispatcher()) {
        val t = FakeTransport(); val v = FakeVideo()
        val s = session(t, v, this)
        s.start()
        t.closedFlow.value = true
        assertEquals(SessionState.Lost, s.state.value)
        assertTrue(v.stopped)
    }
}
