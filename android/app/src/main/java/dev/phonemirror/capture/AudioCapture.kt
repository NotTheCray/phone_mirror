package dev.phonemirror.capture

import android.annotation.SuppressLint
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioPlaybackCaptureConfiguration
import android.media.AudioRecord
import android.media.projection.MediaProjection
import dev.phonemirror.protocol.Frame
import dev.phonemirror.protocol.FrameType
import dev.phonemirror.session.AudioSource
import kotlin.concurrent.thread
import dev.phonemirror.protocol.AudioFormat as WireAudioFormat

/** Captures what other apps play (media, games) as 48 kHz stereo s16le, 10 ms per frame. */
class AudioCapture(private val projection: MediaProjection) : AudioSource {
    private var record: AudioRecord? = null
    @Volatile private var running = false
    private var worker: Thread? = null

    @SuppressLint("MissingPermission") // RECORD_AUDIO is requested by MainActivity
    override fun start(out: (Frame) -> Unit) {
        val config = AudioPlaybackCaptureConfiguration.Builder(projection)
            .addMatchingUsage(AudioAttributes.USAGE_MEDIA)
            .addMatchingUsage(AudioAttributes.USAGE_GAME)
            .addMatchingUsage(AudioAttributes.USAGE_UNKNOWN)
            .build()
        val format = AudioFormat.Builder()
            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
            .setSampleRate(SAMPLE_RATE)
            .setChannelMask(AudioFormat.CHANNEL_IN_STEREO)
            .build()
        val minBuf = AudioRecord.getMinBufferSize(SAMPLE_RATE, AudioFormat.CHANNEL_IN_STEREO, AudioFormat.ENCODING_PCM_16BIT)
        val r = try {
            AudioRecord.Builder()
                .setAudioFormat(format)
                .setBufferSizeInBytes(maxOf(minBuf, CHUNK_BYTES * 4))
                .setAudioPlaybackCaptureConfig(config)
                .build()
        } catch (e: Exception) {
            return // no RECORD_AUDIO permission or capture not possible: mirror without sound
        }
        record = r
        out(Frame.json(FrameType.AUDIO_FORMAT, WireAudioFormat().toJson()))
        r.startRecording()
        running = true
        worker = thread(name = "pm-audio", isDaemon = true, priority = Thread.MAX_PRIORITY) {
            val chunker = AudioChunker(CHUNK_BYTES)
            val buf = ByteArray(CHUNK_BYTES)
            while (running) {
                val n = r.read(buf, 0, buf.size)
                if (n <= 0) { if (n < 0) break else continue }
                chunker.feed(buf, n) { chunk ->
                    // pts = capture time of the first sample in this chunk (same clock as video)
                    val pts = System.nanoTime() / 1000 - CHUNK_US
                    out(Frame(FrameType.AUDIO_FRAME, 0, pts, chunk))
                }
            }
        }
    }

    override fun stop() {
        running = false
        worker?.join(300); worker = null
        record?.let { runCatching { it.stop() }; it.release() }
        record = null
    }

    companion object {
        const val SAMPLE_RATE = 48_000
        const val CHUNK_BYTES = 1920
        const val CHUNK_US = 10_000L
    }
}
