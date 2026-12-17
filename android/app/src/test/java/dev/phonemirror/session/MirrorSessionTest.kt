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
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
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
    var out: (Frame) -> Unit = {}
    override fun start(width: Int, height: Int, preset: Preset, out: (Frame) -> Unit) {
        if (++starts == failOnStart) throw IllegalStateException("encoder broke")
        started = Triple(width, height, preset)
        this.out = out
        out(Frame(FrameType.VIDEO_CONFIG, 0, 0, byteArrayOf(0, 0, 0, 1, 0x67)))
        out(Frame(FrameType.VIDEO_FRAME, Frame.FLAG_KEYFRAME, 1, byteArrayOf(0, 0, 0, 1, 0x65)))
    }
    override fun requestKeyframe() { keyframeRequests++ }
    override fun stop() { stopped = true }
}

class FakeAudio : AudioSource {
    var starts = 0; var stops = 0
    var out: (Frame) -> Unit = {}
    override fun start(out: (Frame) -> Unit) { starts++; this.out = out }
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

    // ---- private apps ----
    private val delta get() = Frame(FrameType.VIDEO_FRAME, 0, 5, byteArrayOf(0, 0, 0, 1, 0x41))
    private val key get() = Frame(FrameType.VIDEO_FRAME, Frame.FLAG_KEYFRAME, 6, byteArrayOf(0, 0, 0, 1, 0x65))
    private val pcm get() = Frame(FrameType.AUDIO_FRAME, 0, 7, ByteArray(1920))

    private fun withAudio(t: FakeTransport, v: FakeVideo, a: FakeAudio, scope: TestScope) =
        MirrorSession(t, v, a, srcWidth = 1440, srcHeight = 3120, preset = Preset.FAST, scope = scope.backgroundScope)

    @Test
    fun privateModeDropsPictureAndSoundAndTellsPc() = runTest(UnconfinedTestDispatcher()) {
        val t = FakeTransport(); val v = FakeVideo(); val a = FakeAudio()
        withAudio(t, v, a, this).apply { start(); setPrivate(true) }
        val before = t.sent.size
        v.out(delta); v.out(key); a.out(pcm)
        assertEquals(before, t.sent.size, "nothing private may leave the phone")
        assertEquals(Control("privacy", on = true), t.controlsSent().last())
    }

    @Test
    fun leavingPrivateModeResumesAtAKeyframe() = runTest(UnconfinedTestDispatcher()) {
        val t = FakeTransport(); val v = FakeVideo(); val a = FakeAudio()
        val s = withAudio(t, v, a, this).apply { start(); setPrivate(true) }
        val requestsBefore = v.keyframeRequests
        s.setPrivate(false)
        assertEquals(Control("privacy", on = false), t.controlsSent().last())
        assertEquals(requestsBefore + 1, v.keyframeRequests)
        val before = t.sent.size
        v.out(delta) // references frames the PC never got
        assertEquals(before, t.sent.size)
        v.out(key); v.out(delta); a.out(pcm)
        assertEquals(listOf(key, delta, pcm), t.sent.drop(before))
    }

    @Test
    fun formatChangesStillReachPcWhilePrivate() = runTest(UnconfinedTestDispatcher()) {
        val t = FakeTransport(); val v = FakeVideo()
        val s = session(t, v, this).apply { start(); setPrivate(true) }
        s.onSourceSizeChanged(3120, 1440)
        assertEquals(2, formats(t).size)
        assertTrue(t.sent.last().type == FrameType.VIDEO_CONFIG, "config passes, keyframe does not")
    }

    @Test
    fun privateBeforeStartIsAnnouncedAtStart() = runTest(UnconfinedTestDispatcher()) {
        val t = FakeTransport(); val v = FakeVideo()
        val s = session(t, v, this)
        s.setPrivate(true)
        assertTrue(t.sent.isEmpty())
        s.start()
        assertEquals(listOf(Control("privacy", on = true)), t.controlsSent())
        assertTrue(t.sent.none { it.type == FrameType.VIDEO_FRAME })
    }

    @Test
    fun repeatedPrivacyStateSendsNothing() = runTest(UnconfinedTestDispatcher()) {
        val t = FakeTransport(); val v = FakeVideo()
        val s = session(t, v, this).apply { start() }
        s.setPrivate(false)
        assertTrue(t.controlsSent().isEmpty())
    }

    @Test
    fun privateModeKeepsTheConnectionAlive() = runTest(StandardTestDispatcher()) {
        // the PC ends a session after 5 s without frames; private mode sends no picture
        val t = FakeTransport(); val v = FakeVideo()
        val s = MirrorSession(t, v, null, 1440, 3120, Preset.FAST, backgroundScope)
        s.start(); s.setPrivate(true)
        advanceTimeBy(4_500)
        assertTrue(t.controlsSent().count { it == Control("privacy", on = true) } >= 4)
        s.setPrivate(false)
        val n = t.sent.size
        advanceTimeBy(3_000)
        assertEquals(n, t.sent.size, "no keep-alive once the private app is closed")
    }
}
