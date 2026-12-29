package nl.giejay.mediaslider.view

import java.nio.ByteBuffer

internal const val MP4_BOX_HEADER_SIZE = 8
internal const val MP4_EXTENDED_HEADER_SIZE = 16
internal const val MP4_BOX_MOOF = 0x6d6f6f66

private const val MP4_BOX_TRAF = 0x74726166
private const val MP4_BOX_TFDT = 0x74666474
private const val MP4_FULL_BOX_HEADER_SIZE = 4
private const val MP4_EXTENDED_SIZE = 1L
private const val UINT32_MASK = 0xffffffffL
private const val MAX_NEGATIVE_PRIMING_TICKS = 4096L

private data class Mp4Box(val type: Int, val payloadStart: Int, val end: Int)

/**
 * Immich v4 can put AAC encoder priming (for example -1024 ticks) into the unsigned
 * 64-bit tfdt field. Media3 rejects the resulting high bit. Clamp only a small
 * negative version-1 decode time to zero; keep all valid timestamps and media bytes.
 */
internal fun repairHlsFragmentDecodeTime(bytes: ByteArray) {
    val data = ByteBuffer.wrap(bytes)
    for (moof in boxes(data, 0, bytes.size).filter { it.type == MP4_BOX_MOOF }) {
        repairMoof(data, moof)
    }
}

private fun repairMoof(data: ByteBuffer, moof: Mp4Box) {
    for (traf in boxes(data, moof.payloadStart, moof.end).filter { it.type == MP4_BOX_TRAF }) {
        for (tfdt in boxes(data, traf.payloadStart, traf.end).filter { it.type == MP4_BOX_TFDT }) {
            repairTfdt(data, tfdt)
        }
    }
}

private fun repairTfdt(data: ByteBuffer, box: Mp4Box) {
    val valueOffset = box.payloadStart + MP4_FULL_BOX_HEADER_SIZE
    if (box.end - valueOffset < Long.SIZE_BYTES || data.get(box.payloadStart).toInt() != 1) return
    val value = data.getLong(valueOffset)
    if (value in -MAX_NEGATIVE_PRIMING_TICKS..-1L) data.putLong(valueOffset, 0L)
}

private fun boxes(data: ByteBuffer, start: Int, end: Int): Sequence<Mp4Box> = sequence {
    var offset = start
    while (end - offset >= MP4_BOX_HEADER_SIZE) {
        val box = readBox(data, offset, end) ?: break
        yield(box)
        offset = box.end
    }
}

private fun readBox(data: ByteBuffer, offset: Int, end: Int): Mp4Box? {
    val size32 = data.getInt(offset).toLong() and UINT32_MASK
    val type = data.getInt(offset + Int.SIZE_BYTES)
    val headerSize = if (size32 == MP4_EXTENDED_SIZE) MP4_EXTENDED_HEADER_SIZE else MP4_BOX_HEADER_SIZE
    if (end - offset < headerSize) return null
    val size = when (size32) {
        0L -> (end - offset).toLong()
        MP4_EXTENDED_SIZE -> data.getLong(offset + MP4_BOX_HEADER_SIZE)
        else -> size32
    }
    return if (size < headerSize || size > end - offset) {
        null
    } else {
        Mp4Box(type, offset + headerSize, offset + size.toInt())
    }
}
