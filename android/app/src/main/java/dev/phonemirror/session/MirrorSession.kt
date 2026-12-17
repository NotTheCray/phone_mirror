package dev.phonemirror.session

import dev.phonemirror.protocol.Control
import dev.phonemirror.protocol.Frame
import dev.phonemirror.protocol.FrameType
import dev.phonemirror.protocol.VideoFormat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/** What the session needs from the network (implemented by StreamClient). */
interface Transport {
    fun send(f: Frame)
    val controls: Flow<Control>
    val closed: StateFlow<Boolean>
    fun close()
}

interface VideoSource {
    /** Starts encoding at [width]x[height]; emits VIDEO_CONFIG and VIDEO_FRAME frames. */
    fun start(width: Int, height: Int, preset: Preset, out: (Frame) -> Unit)
    fun requestKeyframe()
    fun stop()
}

interface AudioSource {
    /** Emits AUDIO_FORMAT once, then AUDIO_FRAMEs. */
    fun start(out: (Frame) -> Unit)
    fun stop()
}

enum class SessionState { Idle, Running, Stopped, Lost, Failed }

/** Ties capture sources to the transport. All callbacks may come from any thread. */
class MirrorSession(
    private val transport: Transport,
    private val video: VideoSource,
    private val audio: AudioSource?,
    private var srcWidth: Int,
    private var srcHeight: Int,
    private var preset: Preset,
    private val scope: CoroutineScope,
    private val onAudioMode: (String) -> Unit = {},
    private val onVisibility: (Boolean) -> Unit = {},
    private val onPreset: (String) -> Unit = {},
) {
    private val _state = MutableStateFlow(SessionState.Idle)
    val state: StateFlow<SessionState> = _state

    /** A private app is on screen: no picture or sound leaves the phone. */
    @Volatile private var private = false
    /** After private mode: drop delta frames until the requested keyframe arrives. */
    @Volatile private var awaitKeyframe = false
    /** Re-announces private mode every second: the PC ends sessions after 5 s without frames. */
    private var keepAlive: Job? = null

    fun start() {
        _state.value = SessionState.Running
        try {
            startVideo()
            if (private) {
                transport.send(Control("privacy", on = true).toFrame())
                startKeepAlive()
            }
            audio?.start(::emitAudio)
        } catch (e: Exception) {
            shutdown(SessionState.Failed, sendStop = true)
            return
        }
        scope.launch { transport.controls.collect(::onControl) }
        scope.launch {
            transport.closed.first { it }
            if (_state.value == SessionState.Running) shutdown(SessionState.Lost, sendStop = false)
        }
    }

    private fun startVideo() {
        val (w, h) = preset.sizeFor(srcWidth, srcHeight)
        transport.send(Frame.json(FrameType.VIDEO_FORMAT, VideoFormat(w, h).toJson()))
        video.start(w, h, preset, ::emitVideo)
    }

    private fun emitVideo(f: Frame) {
        if (f.type == FrameType.VIDEO_FRAME) {
            if (private) return
            if (awaitKeyframe) {
                if (!f.isKeyframe) return
                awaitKeyframe = false
            }
        }
        transport.send(f)
    }

    private fun emitAudio(f: Frame) {
        if (f.type == FrameType.AUDIO_FRAME && private) return
        transport.send(f)
    }

    /** A private app appeared/disappeared. Safe to call before [start] and from any thread. */
    @Synchronized
    fun setPrivate(value: Boolean) {
        if (value == private) return
        private = value
        if (_state.value != SessionState.Running) return
        transport.send(Control("privacy", on = value).toFrame())
        if (value) startKeepAlive() else {
            keepAlive?.cancel(); keepAlive = null
            awaitKeyframe = true
            video.requestKeyframe()
        }
    }

    private fun onControl(c: Control) {
        when (c.cmd) {
            "requestKeyframe" -> video.requestKeyframe()
            "setAudioMode" -> c.mode?.let(onAudioMode)
            "setQuality" -> c.preset?.let { key -> setPreset(Preset.fromKey(key)); onPreset(key) }
            "stop" -> stop()
        }
    }

    private fun startKeepAlive() {
        keepAlive?.cancel()
        keepAlive = scope.launch {
            while (true) {
                delay(1_000)
                if (!private || _state.value != SessionState.Running) break
                transport.send(Control("privacy", on = true).toFrame())
            }
        }
    }

    /** Rotation or (Android 14+ single-app) captured content resize. Restarts video only. */
    @Synchronized
    fun onSourceSizeChanged(width: Int, height: Int) {
        if (width == srcWidth && height == srcHeight) return
        reconfigure(width, height, preset)
    }

    @Synchronized
    fun setPreset(p: Preset) {
        if (p != preset) reconfigure(srcWidth, srcHeight, p)
    }

    private fun reconfigure(width: Int, height: Int, p: Preset) {
        srcWidth = width; srcHeight = height; preset = p
        if (_state.value != SessionState.Running) return
        try {
            startVideo()
        } catch (e: Exception) {
            shutdown(SessionState.Failed, sendStop = true)
        }
    }

    /** Local keyframe need (e.g. send queue dropped frames). */
    fun requestKeyframe() = video.requestKeyframe()

    /** Android 14+ single-app sharing: the shared app became (in)visible. */
    fun onVisibilityChanged(visible: Boolean) {
        onVisibility(visible)
        transport.send(Control("visibility", visible = visible).toFrame())
    }

    fun onProjectionStopped() = stop()

    fun stop() {
        if (_state.value == SessionState.Running) shutdown(SessionState.Stopped, sendStop = true)
    }

    private fun shutdown(end: SessionState, sendStop: Boolean) {
        _state.value = end
        keepAlive?.cancel()
        if (sendStop) transport.send(Control("stop").toFrame())
        runCatching { video.stop() }
        runCatching { audio?.stop() }
        if (sendStop) Thread.sleep(50) // let the writer flush the stop frame
        transport.close()
    }
}
