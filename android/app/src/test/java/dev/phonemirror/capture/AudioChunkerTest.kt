package dev.phonemirror.capture

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class AudioChunkerTest {
    @Test
    fun reslicesUnevenReadsInto1920ByteChunks() {
        val chunks = mutableListOf<ByteArray>()
        val c = AudioChunker(1920)
        c.feed(ByteArray(1000) { 1 }, 1000) { chunks += it }
        assertEquals(0, chunks.size)
        c.feed(ByteArray(3000) { 2 }, 3000) { chunks += it }
        assertEquals(2, chunks.size)
        assertEquals(1920, chunks[0].size)
        assertEquals(1.toByte(), chunks[0][999]); assertEquals(2.toByte(), chunks[0][1000])
    }

    @Test
    fun keepsRemainderBetweenReads() {
        val chunks = mutableListOf<ByteArray>()
        val c = AudioChunker(1920)
        c.feed(ByteArray(4000), 4000) { chunks += it } // 2 chunks, 160 left
        c.feed(ByteArray(1760), 1760) { chunks += it } // 160 + 1760 = 1920
        assertEquals(3, chunks.size)
        assertEquals(0, c.pending)
    }

    @Test
    fun respectsLengthArgument() {
        val chunks = mutableListOf<ByteArray>()
        val c = AudioChunker(4)
        c.feed(byteArrayOf(1, 2, 3, 4, 9, 9), 4) { chunks += it }
        assertEquals(listOf(listOf<Byte>(1, 2, 3, 4)), chunks.map { it.toList() })
    }
}
