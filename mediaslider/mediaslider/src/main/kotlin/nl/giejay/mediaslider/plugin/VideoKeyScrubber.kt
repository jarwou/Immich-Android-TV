package nl.giejay.mediaslider.plugin

import android.os.Handler
import android.os.Looper
import androidx.annotation.OptIn
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.SeekParameters

private const val HOLD_START_MS = 400L
private const val HOLD_TICK_MS = 250L
private const val EDGE_EPSILON_MS = 50L

/** A single remote gesture. All callbacks run on the existing main/UI thread. */
internal class VideoKeyScrubber(
    private val currentPlayer: () -> ExoPlayer?,
    private val onTarget: (Long) -> Unit = {},
    private val onInteraction: () -> Unit = {},
    private val onEdgeTap: ((Boolean) -> Unit)? = null,
) {
    private class Gesture(val player: ExoPlayer, val keyCode: Int, val forward: Boolean) {
        var motion: VideoScrubMotion? = null
        var resumePlayback = false
    }

    private val handler by lazy { Handler(Looper.getMainLooper()) }
    private var gesture: Gesture? = null
    private val tick = object : Runnable {
        override fun run() {
            val active = gesture ?: return
            if (currentPlayer() !== active.player || active.player.reviewDuration() <= 0L) {
                discard()
                return
            }
            advanceHold(active)
            handler.postDelayed(this, HOLD_TICK_MS)
        }
    }

    val targetPositionMs: Long?
        get() = gesture?.takeIf { currentPlayer() === it.player }?.motion?.targetMs

    fun keyDown(keyCode: Int, forward: Boolean, isRepeat: Boolean): Boolean {
        if (!isRepeat) finishHold()
        val player = currentPlayer() ?: return false
        if (!isRepeat && player.reviewDuration() > 0L) {
            gesture = Gesture(player, keyCode, forward)
            handler.postDelayed(tick, HOLD_START_MS)
            onInteraction()
        }
        return true
    }

    fun keyUp(keyCode: Int, cancelled: Boolean): Boolean {
        val active = gesture?.takeIf { it.keyCode == keyCode } ?: return false
        detach()
        if (currentPlayer() === active.player && active.player.reviewDuration() > 0L) {
            if (active.motion != null) {
                settleHold(active)
            } else if (!cancelled) {
                tap(active)
            }
        }
        onInteraction()
        return true
    }

    /** Focus moved within this clip: settle an active hold, but do not turn a pending tap into a seek. */
    fun finishHold() {
        val active = gesture ?: return
        detach()
        if (currentPlayer() === active.player && active.motion != null && active.player.reviewDuration() > 0L) {
            settleHold(active)
        }
    }

    /** A page transition or teardown must not seek or restart an old/preloaded player. */
    fun discard() {
        if (gesture != null) detach()
    }

    fun discardIfPlayerChanged() {
        if (gesture?.let { currentPlayer() !== it.player } == true) discard()
    }

    private fun detach() {
        gesture = null
        handler.removeCallbacks(tick)
    }

    private fun advanceHold(active: Gesture) {
        val player = active.player
        val motion = active.motion ?: VideoScrubMotion(
            player.currentPosition, player.reviewDuration(), active.forward, player.reviewSpeed(),
        ).also {
            active.motion = it
            active.resumePlayback = player.playWhenReady
            if (active.resumePlayback) player.pause()
        }
        motion.advance()?.let { target ->
            // Do not keep cancelling HLS loads while the decoder is already buffering a preview.
            if (player.playbackState != Player.STATE_BUFFERING) player.seekForReview(target, preview = true)
            onTarget(target)
        }
        onInteraction()
    }

    private fun settleHold(active: Gesture) {
        val motion = active.motion ?: return
        val player = active.player
        if (motion.hasMoved) player.seekForReview(motion.targetMs)
        onTarget(motion.targetMs)
        if (active.resumePlayback && currentPlayer() === player) player.play()
    }

    private fun tap(active: Gesture) {
        val player = active.player
        val duration = player.reviewDuration()
        if (duration <= 0L) return
        val position = player.currentPosition.coerceIn(0L, duration)
        if (onEdgeTap != null && atEdge(position, duration, active.forward)) {
            onEdgeTap.invoke(active.forward)
            return
        }
        val delta = player.reviewSpeed().seekStepMs * if (active.forward) 1L else -1L
        val target = (position + delta).coerceIn(0L, duration)
        if (target != position) player.seekForReview(target)
        onTarget(target)
    }

    private fun atEdge(position: Long, duration: Long, forward: Boolean): Boolean =
        if (forward) position >= duration - EDGE_EPSILON_MS else position <= EDGE_EPSILON_MS
}

internal fun ExoPlayer.reviewSpeed(): VideoReviewSpeed = VideoReviewSpeed.from(playbackParameters.speed)

internal fun ExoPlayer.reviewDuration(): Long = contentDuration.takeIf { it > 0L } ?: duration

@OptIn(UnstableApi::class)
internal fun ExoPlayer.seekForReview(targetMs: Long, preview: Boolean = false) {
    // Restore immediately: a retained/preloaded player must never inherit approximate seek settings.
    val previous = seekParameters
    setSeekParameters(if (preview) SeekParameters.CLOSEST_SYNC else SeekParameters.EXACT)
    try {
        seekTo(targetMs)
    } finally {
        setSeekParameters(previous)
    }
}
