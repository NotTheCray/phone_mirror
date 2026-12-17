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

class FakeVideo(var failOnStart: Int = 0) : VideoSource {
    private var starts = 0
    var started: Triple<Int, Int, Preset>? = null
    var keyframeRequests = 0
    var stopped = false
    override fun start(width: Int, height: Int, preset: Preset, out: (Frame) -> Unit) {
        if (++starts == failOnStart) throw IllegalStateException("encoder broke")
        started = Triple(width, height, preset)
        out(Frame(FrameType.VIDEO_CONFIG, 0, 0, byteArrayOf(0, 0, 0, 1, 0x67)))
        out(Frame(FrameType.VIDEO_FRAME, Frame.FLAG_KEYFRAME, 1, byteArrayOf(0, 0, 0, 1, 0x65)))
    }
    override fun requestKeyframe() { keyframeRequests++ }
    override fun stop() { stopped = true }
}

class FakeAudio : AudioSource {
    var starts = 0; var stops = 0
    override fun start(out: (Frame) -> Unit) { starts++ }
    override fun stop() { stops++ }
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

    private fun formats(t: FakeTransport) = t.sent.filter { it.type == FrameType.VIDEO_FORMAT }.map { it.jsonString() }

    @Test
    fun setQualityControlReconfiguresWithPreset() = runTest(UnconfinedTestDispatcher()) {
        val t = FakeTransport(); val v = FakeVideo(); var saved: String? = null
        MirrorSession(t, v, null, 1440, 3120, Preset.FAST, backgroundScope, onPreset = { saved = it }).start()
        t.incoming.send(Control("setQuality", preset = "saver"))
        assertEquals(Triple(432, 928, Preset.SAVER), v.started)
        assertEquals(listOf("""{"width":576,"height":1248}""", """{"width":432,"height":928}"""), formats(t))
        assertEquals("saver", saved)
    }

    @Test
    fun rotationReconfiguresWithSwappedSize() = runTest(UnconfinedTestDispatcher()) {
        val t = FakeTransport(); val v = FakeVideo()
        val s = session(t, v, this); s.start()
        s.onSourceSizeChanged(3120, 1440)
        assertEquals(Triple(1248, 576, Preset.FAST), v.started)
    }

    @Test
    fun contentResizeReconfigures() = runTest(UnconfinedTestDispatcher()) {
        val t = FakeTransport(); val v = FakeVideo()
        val s = session(t, v, this); s.start()
        s.onSourceSizeChanged(1000, 2000)
        assertEquals(Triple(640, 1280, Preset.FAST), v.started)
    }

    @Test
    fun unchangedSizeDoesNothing() = runTest(UnconfinedTestDispatcher()) {
        val t = FakeTransport(); val v = FakeVideo()
        val s = session(t, v, this); s.start()
        s.onSourceSizeChanged(1440, 3120)
        assertEquals(1, formats(t).size)
    }

    @Test
    fun reconfigureDoesNotRestartAudio() = runTest(UnconfinedTestDispatcher()) {
        val t = FakeTransport(); val v = FakeVideo(); val a = FakeAudio()
        val s = MirrorSession(t, v, a, 1440, 3120, Preset.FAST, backgroundScope)
        s.start()
        s.onSourceSizeChanged(3120, 1440)
        t.incoming.send(Control("setQuality", preset = "sharp"))
        assertEquals(1, a.starts); assertEquals(0, a.stops)
    }

    @Test
    fun encoderFailureAtStartFailsSessionWithoutCrash() = runTest(UnconfinedTestDispatcher()) {
        val t = FakeTransport(); val v = FakeVideo(failOnStart = 1)
        val s = session(t, v, this)
        s.start()
        assertEquals(SessionState.Failed, s.state.value)
        assertEquals(listOf(Control("stop")), t.controlsSent())
        assertTrue(t.closedFlow.value)
    }

    @Test
    fun encoderFailureOnReconfigureFailsSession() = runTest(UnconfinedTestDispatcher()) {
        val t = FakeTransport(); val v = FakeVideo(failOnStart = 2)
        val s = session(t, v, this)
        s.start()
        s.onSourceSizeChanged(3120, 1440)
        assertEquals(SessionState.Failed, s.state.value)
        assertTrue(v.stopped)
    }

    @Test
    fun remoteStopEndsSession() = runTest(UnconfinedTestDispatcher()) {
        val t = FakeTransport(); val v = FakeVideo()
        val s = session(t, v, this)
        s.start()
        t.incoming.send(Control("stop"))
        assertEquals(SessionState.Stopped, s.state.value)
        assertTrue(t.closedFlow.value)
    }
}
