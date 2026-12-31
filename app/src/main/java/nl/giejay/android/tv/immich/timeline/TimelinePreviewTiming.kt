package nl.giejay.android.tv.immich.timeline

import kotlinx.coroutines.delay

private const val VIDEO_PREVIEW_DELAY_MS = 1_000L

/** Give remote navigation time to settle before opening a potentially expensive video stream. */
internal suspend fun awaitTimelineVideoPreview() = delay(VIDEO_PREVIEW_DELAY_MS)
