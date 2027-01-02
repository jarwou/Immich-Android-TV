package nl.giejay.mediaslider.view

import kotlinx.coroutines.Job
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private const val NATIVE_FIRST_FRAME_TIMEOUT_MS = 5_000L

/** A progressing playback clock is not evidence of a rendered video frame. */
internal class NativeStartupWatchdog {
    private val scope = MainScope()
    private var job: Job? = null

    fun update(waitingForFrame: Boolean, onTimeout: () -> Unit) {
        if (!waitingForFrame) {
            cancel()
        } else if (job == null) {
            job = scope.launch {
                delay(NATIVE_FIRST_FRAME_TIMEOUT_MS)
                job = null
                onTimeout()
            }
        }
    }

    fun cancel() {
        job?.cancel()
        job = null
    }

    fun release() {
        cancel()
        scope.cancel()
    }
}
