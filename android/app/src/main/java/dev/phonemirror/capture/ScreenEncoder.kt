package dev.phonemirror.capture

import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.projection.MediaProjection
import android.os.Build
import android.os.Bundle
import android.view.Surface
import dev.phonemirror.protocol.Frame
import dev.phonemirror.protocol.FrameType
import dev.phonemirror.session.Preset
import dev.phonemirror.session.VideoSource
import kotlin.concurrent.thread

/**
 * MediaProjection → VirtualDisplay → hardware H.264 (Annex-B). The VirtualDisplay is created once per
 * projection (Android 14+ allows only one) and re-pointed at a new encoder surface on restart.
 */
class ScreenEncoder(private val projection: MediaProjection, private val densityDpi: Int) : VideoSource {
    private var codec: MediaCodec? = null
    private var surface: Surface? = null
    private var display: VirtualDisplay? = null
    private var drainThread: Thread? = null
    @Volatile private var running = false

    override fun start(width: Int, height: Int, preset: Preset, out: (Frame) -> Unit) {
        display?.surface = null // never let the display draw into a released surface
        stopEncoder()
        val format = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, width, height).apply {
            setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface)
            setInteger(MediaFormat.KEY_BIT_RATE, preset.bitrate)
            setInteger(MediaFormat.KEY_BITRATE_MODE, MediaCodecInfo.EncoderCapabilities.BITRATE_MODE_VBR)
            setInteger(MediaFormat.KEY_FRAME_RATE, preset.fps)
            setFloat(MediaFormat.KEY_MAX_FPS_TO_ENCODER, preset.fps.toFloat())
            setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 10)
            setLong(MediaFormat.KEY_REPEAT_PREVIOUS_FRAME_AFTER, 100_000)
            setInteger(MediaFormat.KEY_MAX_B_FRAMES, 0)
            setInteger(MediaFormat.KEY_PRIORITY, 0)
            if (Build.VERSION.SDK_INT >= 30) setInteger(MediaFormat.KEY_LOW_LATENCY, 1)
            // SPS/PPS before every keyframe: the PC can recover from decoder errors at any keyframe
            setInteger(MediaFormat.KEY_PREPEND_HEADER_TO_SYNC_FRAMES, 1)
        }
        val c = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC)
        val high = c.codecInfo.getCapabilitiesForType(MediaFormat.MIMETYPE_VIDEO_AVC).profileLevels
            .any { it.profile == MediaCodecInfo.CodecProfileLevel.AVCProfileHigh }
        format.setInteger(
            MediaFormat.KEY_PROFILE,
            if (high) MediaCodecInfo.CodecProfileLevel.AVCProfileHigh else MediaCodecInfo.CodecProfileLevel.AVCProfileBaseline,
        )
        try {
            c.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
        } catch (e: Exception) {
            c.reset()
            format.removeKey(MediaFormat.KEY_PROFILE) // some encoders reject explicit profiles
            if (Build.VERSION.SDK_INT >= 30) format.removeKey(MediaFormat.KEY_LOW_LATENCY)
            c.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
        }
        val s = c.createInputSurface()
        c.start()
        codec = c; surface = s
        val d = display
        if (d == null) {
            display = projection.createVirtualDisplay(
                "PhoneMirror", width, height, densityDpi,
                DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR, s, null, null,
            )
        } else {
            d.resize(width, height, densityDpi)
            d.surface = s
        }
        running = true
        drainThread = thread(name = "pm-video", isDaemon = true) { drain(c, out) }
    }

    private fun drain(c: MediaCodec, out: (Frame) -> Unit) {
        val info = MediaCodec.BufferInfo()
        try {
            while (running) {
                val idx = c.dequeueOutputBuffer(info, 100_000)
                if (idx < 0) continue
                val buf = c.getOutputBuffer(idx)
                if (buf != null && info.size > 0) {
                    val bytes = ByteArray(info.size)
                    buf.position(info.offset); buf.get(bytes)
                    val frame = when {
                        info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG != 0 ->
                            Frame(FrameType.VIDEO_CONFIG, 0, info.presentationTimeUs, bytes)
                        else -> Frame(
                            FrameType.VIDEO_FRAME,
                            if (info.flags and MediaCodec.BUFFER_FLAG_KEY_FRAME != 0) Frame.FLAG_KEYFRAME else 0,
                            info.presentationTimeUs, bytes,
                        )
                    }
                    out(frame)
                }
                c.releaseOutputBuffer(idx, false)
            }
        } catch (_: IllegalStateException) {
            // codec released while draining
        }
    }

    override fun requestKeyframe() {
        runCatching {
            codec?.setParameters(Bundle().apply { putInt(MediaCodec.PARAMETER_KEY_REQUEST_SYNC_FRAME, 0) })
        }
    }

    private fun stopEncoder() {
        running = false
        drainThread?.join(500); drainThread = null
        codec?.let { runCatching { it.stop() }; runCatching { it.release() } }
        codec = null
        surface?.release(); surface = null
    }

    override fun stop() {
        display?.surface = null
        stopEncoder()
        display?.release(); display = null
    }
}
