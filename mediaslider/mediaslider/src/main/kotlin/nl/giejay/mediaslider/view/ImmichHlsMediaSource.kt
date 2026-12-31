package nl.giejay.mediaslider.view

import androidx.annotation.OptIn
import androidx.media3.common.MediaItem
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.exoplayer.hls.HlsMediaSource

/** Applies Immich-specific fMP4 compatibility fixes only to the live HLS source. */
@OptIn(UnstableApi::class)
internal fun createImmichHlsMediaSource(factory: DataSource.Factory, item: MediaItem): HlsMediaSource =
    HlsMediaSource.Factory(DataSource.Factory { HlsTimestampDataSource(factory.createDataSource()) })
        // Immich can declare AAC in its master playlist even when a video has no audio.
        // Read the init/media fragment to discover the actual tracks instead.
        .setAllowChunklessPreparation(false)
        .createMediaSource(item)

@OptIn(UnstableApi::class)
private class HlsTimestampDataSource(private val upstream: DataSource) : DataSource by upstream {
    private var stream: HlsFragmentTimestampStream? = null

    override fun open(dataSpec: DataSpec): Long {
        val length = upstream.open(dataSpec)
        // Immich sends whole fMP4 segments, not byte ranges. Leave manifests, init files
        // and any resumed partial range unmodified.
        stream = if (dataSpec.position == 0L && dataSpec.uri.path?.endsWith(".m4s") == true) {
            HlsFragmentTimestampStream(upstream::read)
        } else {
            null
        }
        return length
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int =
        stream?.read(buffer, offset, length) ?: upstream.read(buffer, offset, length)

    override fun close() {
        stream = null
        upstream.close()
    }
}
