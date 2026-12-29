package nl.giejay.mediaslider.view

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer

class HlsFragmentTimestampStreamTest {
    @Test
    fun repairsOnlyNegativeDecodeTimesWithinMovieFragments() {
        val prefix = box("styp", ByteArray(16))
        val payload = box("mdat", tfdt(-1024))
        val input = prefix + moof(-1024, 96000) + moof(192000, 192000) + payload
        val expected = prefix + moof(0, 96000) + moof(192000, 192000) + payload

        assertArrayEquals(expected, readAll(input))
    }

    @Test
    fun leavesVersionZeroAndUnrelatedOrImplausibleTimestampsAlone() {
        val versionZero = box("tfdt", ByteBuffer.allocate(8).putInt(0).putInt(-1).array())
        val input = box("moof", box("traf", versionZero + tfdt(Long.MIN_VALUE) + tfdt(90000))) +
            box("free", tfdt(-1024))

        assertArrayEquals(input, readAll(input))
    }

    @Test
    fun repairsExtendedSizeMovieFragment() {
        val inner = box("traf", tfdt(-1024))
        val input = extendedBox("moof", inner)
        assertArrayEquals(extendedBox("moof", box("traf", tfdt(0))), readAll(input))
    }

    @Test
    fun streamsMediaBodyWithoutBufferingIt() {
        val input = box("mdat", ByteArray(100_000) { 1 })
        val source = ByteArrayInputStream(input)
        val stream = HlsFragmentTimestampStream(source::read)
        val header = ByteArray(8)

        assertEquals(header.size, stream.read(header, 0, header.size))
        assertEquals(input.size - header.size, source.available())
        assertArrayEquals(input.copyOf(header.size), header)

        val next = ByteArray(16)
        assertEquals(next.size, stream.read(next, 0, next.size))
        assertEquals(input.size - header.size - next.size, source.available())
    }

    @Test
    fun preservesIncompleteHeadersAndBoxes() {
        val truncated = moof(-1024).dropLast(3).toByteArray()
        assertArrayEquals(truncated, readAll(truncated))
        assertArrayEquals(byteArrayOf(1, 2, 3), readAll(byteArrayOf(1, 2, 3)))
    }

    private fun moof(vararg values: Long): ByteArray =
        box("moof", values.fold(ByteArray(0)) { result, value -> result + box("traf", tfdt(value)) })

    private fun tfdt(value: Long): ByteArray =
        box("tfdt", ByteBuffer.allocate(12).putInt(1 shl 24).putLong(value).array())

    private fun box(type: String, payload: ByteArray): ByteArray =
        ByteBuffer.allocate(8 + payload.size).putInt(8 + payload.size)
            .put(type.toByteArray(Charsets.US_ASCII)).put(payload).array()

    private fun extendedBox(type: String, payload: ByteArray): ByteArray =
        ByteBuffer.allocate(16 + payload.size).putInt(1)
            .put(type.toByteArray(Charsets.US_ASCII)).putLong(16L + payload.size).put(payload).array()

    private fun readAll(bytes: ByteArray): ByteArray {
        val source = ByteArrayInputStream(bytes)
        val stream = HlsFragmentTimestampStream { buffer, offset, length ->
            source.read(buffer, offset, minOf(3, length))
        }
        val out = ByteArrayOutputStream()
        val buffer = ByteArray(7)
        while (true) {
            val count = stream.read(buffer, 0, buffer.size)
            if (count < 0) return out.toByteArray()
            out.write(buffer, 0, count)
        }
    }
}
