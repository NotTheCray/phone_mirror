package dev.phonemirror.net

import dev.phonemirror.protocol.Frame
import dev.phonemirror.protocol.FrameType
import java.util.ArrayDeque
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock

/**
 * Outgoing frames. When more than [maxVideoBacklogUs] of video is waiting (slow Wi-Fi), all queued
 * delta video frames are dropped and further deltas are skipped until the next keyframe;
 * [onKeyframeNeeded] is called once per such episode. Audio and control frames are never dropped.
 */
class SendQueue(
    private val maxVideoBacklogUs: Long = 200_000,
    /** Hard cap on queued bytes; exceeding it means the PC is gone: the queue closes. */
    private val maxBytes: Int = 8 * 1024 * 1024,
    private val onOverflow: () -> Unit = {},
    private val onKeyframeNeeded: () -> Unit,
) {
    private var bytes = 0
    private val lock = ReentrantLock()
    private val notEmpty = lock.newCondition()
    private val q = ArrayDeque<Frame>()
    private var dropping = false
    private var closed = false

    private fun isDelta(f: Frame) = f.type == FrameType.VIDEO_FRAME && !f.isKeyframe

    /** Returns false if the queue is closed. */
    fun offer(f: Frame): Boolean {
        var request = false
        var overflow = false
        lock.withLock {
            if (closed) return false
            if (bytes + f.payload.size > maxBytes) {
                closed = true; q.clear(); bytes = 0; notEmpty.signalAll()
                overflow = true
            }
        }
        if (overflow) { onOverflow(); return false }
        lock.withLock {
            if (closed) return false
            if (f.type == FrameType.VIDEO_FRAME) {
                if (f.isKeyframe) dropping = false
                else if (dropping) return true
                else {
                    val oldest = q.firstOrNull { it.type == FrameType.VIDEO_FRAME }
                    if (oldest != null && f.ptsUs - oldest.ptsUs > maxVideoBacklogUs) {
                        q.filter { isDelta(it) }.forEach { bytes -= it.payload.size }
                        q.removeAll { isDelta(it) }
                        dropping = true
                        request = true
                    }
                }
            }
            if (!(dropping && isDelta(f))) { q.addLast(f); bytes += f.payload.size }
            notEmpty.signal()
        }
        if (request) onKeyframeNeeded()
        return true
    }

    /** Blocks until a frame is available; null once closed. */
    fun take(): Frame? = lock.withLock {
        while (q.isEmpty() && !closed) notEmpty.await()
        if (closed) null else q.removeFirst().also { bytes -= it.payload.size }
    }

    /** Removes and returns everything queued (for tests). */
    fun drain(): List<Frame> = lock.withLock { q.toList().also { q.clear(); bytes = 0 } }

    fun close() = lock.withLock {
        closed = true
        q.clear()
        bytes = 0
        notEmpty.signalAll()
    }
}
