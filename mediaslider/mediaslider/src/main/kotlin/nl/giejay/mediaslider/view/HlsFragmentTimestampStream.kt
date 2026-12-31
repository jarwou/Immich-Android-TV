package nl.giejay.mediaslider.view

import java.io.IOException
import java.nio.ByteBuffer

/**
 * Reads an Immich fMP4 segment one top-level box at a time. Only a small moof
 * is buffered for timestamp repair; large mdat payloads pass through unchanged.
 * Preserves stream byte counts and the original packet data.
 */
internal class HlsFragmentTimestampStream(private val readSource: (ByteArray, Int, Int) -> Int) {
    private var pending = ByteArray(0)
    private var pendingOffset = 0
    private var boxRemaining = 0L
    private var passThrough = false

    fun read(buffer: ByteArray, offset: Int, length: Int): Int = when {
        length == 0 -> 0
        pendingOffset < pending.size -> drain(buffer, offset, length)
        passThrough -> readSource(buffer, offset, length)
        boxRemaining > 0 -> readBody(buffer, offset, length)
        queueBox() -> drain(buffer, offset, length)
        else -> END_OF_INPUT
    }

    private fun drain(buffer: ByteArray, offset: Int, length: Int): Int {
        val count = minOf(length, pending.size - pendingOffset)
        pending.copyInto(buffer, offset, pendingOffset, pendingOffset + count)
        pendingOffset += count
        return count
    }

    private fun readBody(buffer: ByteArray, offset: Int, length: Int): Int {
        val count = readSource(buffer, offset, minOf(boxRemaining, length.toLong()).toInt())
        if (count > 0) boxRemaining -= count
        return count
    }

    private fun queueBox(): Boolean {
        val header = readHeader() ?: return false
        if (header.size < header.bytes.size) {
            // Size zero extends to EOF; an incomplete/invalid box is for Media3 to diagnose.
            passThrough = true
            queue(header.bytes)
        } else if (header.type == MP4_BOX_MOOF && header.size <= MAX_MOOF_BYTES) {
            queueMoof(header)
        } else {
            queue(header.bytes)
            boxRemaining = header.size - header.bytes.size
        }
        return true
    }

    private fun readHeader(): StreamBoxHeader? {
        val bytes = ByteArray(MP4_BOX_HEADER_SIZE)
        val count = fill(bytes, 0, bytes.size)
        return when {
            count == 0 -> null
            count < bytes.size -> StreamBoxHeader(bytes.copyOf(count), 0, 0)
            else -> decodeHeader(bytes)
        }
    }

    private fun decodeHeader(bytes: ByteArray): StreamBoxHeader {
        val data = ByteBuffer.wrap(bytes)
        val size = data.int.toLong() and UINT32_MASK
        val type = data.int
        return if (size == EXTENDED_SIZE) readExtendedHeader(bytes, type) else StreamBoxHeader(bytes, type, size)
    }

    private fun readExtendedHeader(bytes: ByteArray, type: Int): StreamBoxHeader {
        val extended = bytes.copyOf(MP4_EXTENDED_HEADER_SIZE)
        val extra = fill(extended, bytes.size, extended.size - bytes.size)
        return if (extra < extended.size - bytes.size) {
            StreamBoxHeader(extended.copyOf(bytes.size + extra), 0, 0)
        } else {
            StreamBoxHeader(extended, type, ByteBuffer.wrap(extended).getLong(bytes.size))
        }
    }

    private fun queueMoof(header: StreamBoxHeader) {
        val bytes = header.bytes.copyOf(header.size.toInt())
        val count = fill(bytes, header.bytes.size, bytes.size - header.bytes.size)
        if (header.bytes.size + count == bytes.size) {
            repairHlsFragmentDecodeTime(bytes)
            queue(bytes)
        } else {
            passThrough = true
            queue(bytes.copyOf(header.bytes.size + count))
        }
    }

    private fun queue(bytes: ByteArray) {
        pending = bytes
        pendingOffset = 0
    }

    private fun fill(bytes: ByteArray, offset: Int, length: Int): Int {
        var count = 0
        while (count < length) {
            val read = readSource(bytes, offset + count, length - count)
            if (read == END_OF_INPUT) break
            if (read <= 0) throw IOException("Invalid HLS data source read")
            count += read
        }
        return count
    }

    private data class StreamBoxHeader(val bytes: ByteArray, val type: Int, val size: Long)

    private companion object {
        const val END_OF_INPUT = -1
        const val EXTENDED_SIZE = 1L
        const val UINT32_MASK = 0xffffffffL
        const val MAX_MOOF_BYTES = 1024L * 1024
    }
}
