package nl.giejay.mediaslider.view

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.drawable.BitmapDrawable
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.view.PixelCopy
import android.view.SurfaceView
import kotlinx.coroutines.Job
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import timber.log.Timber
import kotlin.coroutines.resume

private const val PROBE_WIDTH = 32
private const val PROBE_HEIGHT = 18
private const val PROBE_DEADLINE_MS = 650L
private const val PROBE_MAX_SAMPLES = 3
private const val PROBE_RETRY_MS = 32L

/** Read a tiny, decoded SurfaceView frame asynchronously. No extra decoder, stream or screenshot
 * of the window is involved. Unsupported surfaces or unavailable preview pixels fail open.
 */
internal class LiveLandscapeFrameProbe {
    private val scope = MainScope()
    private var job: Job? = null
    private var checked = false
    val isChecking: Boolean get() = job?.isActive == true

    fun check(surface: SurfaceView, preview: () -> BitmapDrawable?, result: (Boolean) -> Unit): Boolean {
        if (checked || job?.isActive == true) return false
        job = scope.launch {
            val match = withTimeoutOrNull(PROBE_DEADLINE_MS) {
                val reference = awaitPreviewPixels(preview)
                compareAvailableFrames(surface, reference)
            } ?: LandscapeFrameMatch.INCONCLUSIVE
            checked = true
            job = null
            val inverted = match == LandscapeFrameMatch.INVERTED
            Timber.tag("LandscapeRotation").d("Decoded frame comparison: halfTurn=%s match=%s", inverted, match)
            result(inverted)
        }
        return true
    }

    fun cancelPending() {
        job?.cancel()
        job = null
    }

    fun reset() {
        cancelPending()
        checked = false
    }

    fun release() = scope.cancel()
}

// PixelCopy immediately after onRenderedFirstFrame can return an empty or stale buffer.
// Do not make that first sample a permanent orientation decision.
private suspend fun compareAvailableFrames(surface: SurfaceView, reference: IntArray): LandscapeFrameMatch {
    repeat(PROBE_MAX_SAMPLES) { attempt ->
        val evidence = captureFrame(surface)?.let { compareLandscapeFrames(reference, it) }
        Timber.tag("LandscapeRotation").d("Sample %d: %s", attempt + 1, evidence)
        val match = evidence?.match ?: LandscapeFrameMatch.INCONCLUSIVE
        if (match != LandscapeFrameMatch.INCONCLUSIVE) return match
        delay(PROBE_RETRY_MS)
    }
    return LandscapeFrameMatch.INCONCLUSIVE
}

private suspend fun awaitPreviewPixels(preview: () -> BitmapDrawable?): IntArray {
    while (true) {
        preview()?.probePixels()?.let { return it }
        delay(PROBE_RETRY_MS)
    }
}

private fun BitmapDrawable.probePixels(): IntArray? {
    val hardware = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && bitmap.config == Bitmap.Config.HARDWARE
    if (bitmap.isRecycled || hardware) return null
    val sample = Bitmap.createBitmap(PROBE_WIDTH, PROBE_HEIGHT, Bitmap.Config.ARGB_8888)
    return try {
        Canvas(sample).drawBitmap(bitmap, null, Rect(0, 0, PROBE_WIDTH, PROBE_HEIGHT), Paint(Paint.FILTER_BITMAP_FLAG))
        sample.readProbePixels()
    } finally {
        sample.recycle()
    }
}

private suspend fun captureFrame(surface: SurfaceView): IntArray? = suspendCancellableCoroutine { continuation ->
    if (!surface.holder.surface.isValid) {
        continuation.resume(null)
        return@suspendCancellableCoroutine
    }
    val sample = Bitmap.createBitmap(PROBE_WIDTH, PROBE_HEIGHT, Bitmap.Config.ARGB_8888)
    // PixelCopy owns the bitmap until the callback even if the page is cancelled in the meantime.
    try {
        PixelCopy.request(surface, sample, { status ->
            if (status != PixelCopy.SUCCESS) Timber.tag("LandscapeRotation").d("PixelCopy status=%d", status)
            val pixels = if (status == PixelCopy.SUCCESS && continuation.isActive) sample.readProbePixels() else null
            sample.recycle()
            if (continuation.isActive) continuation.resume(pixels)
        }, Handler(Looper.getMainLooper()))
    } catch (error: IllegalArgumentException) {
        Timber.tag("LandscapeRotation").d(error, "Cannot capture video surface")
        sample.recycle()
        continuation.resume(null)
    }
}

private fun Bitmap.readProbePixels(): IntArray = IntArray(PROBE_WIDTH * PROBE_HEIGHT).also {
    getPixels(it, 0, PROBE_WIDTH, 0, 0, PROBE_WIDTH, PROBE_HEIGHT)
}
