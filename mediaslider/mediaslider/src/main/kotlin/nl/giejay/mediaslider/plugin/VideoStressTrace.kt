package nl.giejay.mediaslider.plugin

import android.os.SystemClock
import android.util.Log
import androidx.media3.exoplayer.ExoPlayer

private const val TRACE_TAG = "VideoStressTrace"

/**
 * Opt-in test diagnostic from the normal controls poll. Repeated remote accessibility reads
 * compete with decoding on software-emulated TVs; sample the same player clock on-device.
 */
internal fun ExoPlayer.traceStressPlayback() {
    if (Log.isLoggable(TRACE_TAG, Log.DEBUG)) {
        Log.d(
            TRACE_TAG,
            "sample player=${System.identityHashCode(this)} wall=${SystemClock.elapsedRealtime()} " +
                "media=$currentPosition duration=$duration buffered=$bufferedPosition state=$playbackState",
        )
    }
}
