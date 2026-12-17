package dev.phonemirror.capture

/** Re-slices arbitrary PCM reads into fixed-size chunks (1920 bytes = 10 ms of 48 kHz stereo s16). */
class AudioChunker(private val chunkBytes: Int = 1920) {
    private val buf = ByteArray(chunkBytes)
    var pending = 0
        private set

    fun feed(data: ByteArray, len: Int, emit: (ByteArray) -> Unit) {
        var off = 0
        while (off < len) {
            val n = minOf(chunkBytes - pending, len - off)
            System.arraycopy(data, off, buf, pending, n)
            pending += n; off += n
            if (pending == chunkBytes) {
                emit(buf.copyOf())
                pending = 0
            }
        }
    }
}
