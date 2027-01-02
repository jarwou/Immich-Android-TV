package nl.giejay.mediaslider.plugin

import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.SeekParameters
import nl.giejay.mediaslider.config.VideoScrubSpeed

private const val HOLD_START_MS = 400L
private const val HOLD_TICK_MS = 66L
private const val DOUBLE_TAP_MS = 300L
private const val EDGE_EPSILON_MS = 50L

/** A single remote gesture. All callbacks run on the existing main/UI thread. */
@OptIn(UnstableApi::class)
internal class VideoKeyScrubber(
    private val currentPlayer: () -> ExoPlayer?,
    private val onTarget: (Long) -> Unit = {},
    private val onInteraction: () -> Unit = {},
    private val onEdgeTap: ((Boolean) -> Unit)? = null,
    private val holdSpeed: () -> VideoScrubSpeed = { VideoScrubSpeed.DOUBLE },
    private val frameStep: Boolean = false,
    private val canDoubleTap: (Int) -> Boolean = { false },
) {
    private class Gesture(val player: ExoPlayer, val keyCode: Int, val forward: Boolean, val coarse: Boolean) {
        var coarseMotion: VideoCoarseSeekMotion? = null
        var motion: VideoScrubMotion? = null
        var resumePlayback = false
        var enabledScrubbingMode = false
        var renderTrace: VideoScrubRenderTrace? = null
        val holdStartMs = SystemClock.uptimeMillis() + HOLD_START_MS
        val preview = VideoScrubPreviewTarget()

        /** Coarse holds preview timeline position only; no player seek until release. */
        fun advanceCoarseHold(): Long {
            val motion = coarseMotion ?: VideoCoarseSeekMotion(
                player.currentPosition, player.reviewDuration(), forward,
            ).also { coarseMotion = it }
            motion.advance(SystemClock.uptimeMillis() - holdStartMs)
            return motion.targetMs
        }
    }

    private val handler by lazy { Handler(Looper.getMainLooper()) }
    private var gesture: Gesture? = null
    var coarseTimeline: Boolean = false
        set(value) {
            if (field != value) {
                finishHold()
                clearDoubleTap()
                field = value
            }
        }
    private var lastTap: Gesture? = null
    private var lastTapAtMs = 0L
    private val tick = object : Runnable {
        override fun run() {
            val active = gesture ?: return
            if (currentPlayer() !== active.player || active.player.isReleased || active.player.reviewDuration() <= 0L) {
                discard()
                return
            }
            advanceHold(active)
            handler.postDelayed(this, HOLD_TICK_MS)
        }
    }

    val targetPositionMs: Long?
        get() = gesture?.takeIf { currentPlayer() === it.player }?.let { active ->
            active.coarseMotion?.targetMs ?: active.motion?.targetMs
        }

    fun keyDown(keyCode: Int, forward: Boolean, isRepeat: Boolean): Boolean {
        if (!isRepeat) finishHold()
        val player = currentPlayer()?.takeUnless { it.isReleased } ?: return false
        if (!isRepeat && player.reviewDuration() > 0L) {
            gesture = Gesture(player, keyCode, forward, coarseTimeline)
            handler.postDelayed(tick, HOLD_START_MS)
            onInteraction()
        }
        return true
    }

    fun keyUp(keyCode: Int, cancelled: Boolean): Boolean {
        val active = gesture?.takeIf { it.keyCode == keyCode } ?: return false
        detach()
        if (currentPlayer() === active.player && !active.player.isReleased && active.player.reviewDuration() > 0L) {
            if (active.motion != null || active.coarseMotion != null) {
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
        if (active.motion == null && active.coarseMotion == null) return
        if (currentPlayer() === active.player && !active.player.isReleased && active.player.reviewDuration() > 0L) {
            settleHold(active)
        }
    }

    /** A page transition or teardown must not seek or restart an old/preloaded player. */
    fun discard() {
        if (gesture != null) detach()
        clearDoubleTap()
    }

    fun clearDoubleTap() {
        lastTap = null
    }

    fun discardIfPlayerChanged() {
        if (gesture?.let { currentPlayer() !== it.player } == true) discard()
        if (lastTap?.let { currentPlayer() !== it.player } == true) clearDoubleTap()
    }

    private fun detach() {
        val active = gesture
        gesture = null
        handler.removeCallbacks(tick)
        active?.renderTrace?.close()
        // Restore even if a page changed: the player may be retained for the previous clip.
        if (active?.motion != null && active.enabledScrubbingMode && !active.player.isReleased) {
            active.player.setScrubbingModeEnabled(false)
        }
    }

    private fun advanceHold(active: Gesture) {
        val player = active.player
        if (active.coarse) {
            onTarget(active.advanceCoarseHold())
            onInteraction()
            return
        }
        val motion = active.motion ?: VideoScrubMotion(
            player.currentPosition, player.reviewDuration(), active.forward, holdSpeed(),
        ).also {
            active.motion = it
            clearDoubleTap()
            active.resumePlayback = player.playWhenReady && !frameStep
            player.pause()
            active.renderTrace = VideoScrubRenderTrace.start(player)
            // Media3 owns the in-flight seek and coalesces newer targets until a frame is ready.
            active.enabledScrubbingMode = !player.isScrubbingModeEnabled
            if (active.enabledScrubbingMode) player.setScrubbingModeEnabled(true)
        }
        val now = SystemClock.uptimeMillis()
        motion.advance(now - active.holdStartMs)?.let { target ->
            val cadence = VideoFrameStep(player.videoFormat?.frameRate ?: Float.NaN)
            active.preview.next(cadence.previewTarget(target, player.reviewDuration()))?.let(player::seekForReview)
            onTarget(target)
        }
        onInteraction()
    }

    private fun settleHold(active: Gesture) {
        active.coarseMotion?.let { motion ->
            motion.advance(SystemClock.uptimeMillis() - active.holdStartMs)
            if (motion.hasMoved) active.player.seekTo(motion.targetMs)
            onTarget(motion.targetMs)
            return
        }
        val motion = active.motion ?: return
        val player = active.player
        motion.advance(SystemClock.uptimeMillis() - active.holdStartMs)
        if (motion.hasMoved) player.seekForReview(motion.targetMs)
        onTarget(motion.targetMs)
        if (active.resumePlayback && currentPlayer() === player) player.play()
    }

    private fun tap(active: Gesture) {
        val player = active.player
        val duration = player.reviewDuration()
        if (duration <= 0L) return
        val position = player.currentPosition.coerceIn(0L, duration)
        if (onEdgeTap != null && (isDoubleTap(active) || atReviewEdge(position, duration, active.forward))) {
            clearDoubleTap()
            onEdgeTap.invoke(active.forward)
            return
        }
        val target = when {
            active.coarse -> VideoCoarseSeekMotion(position, duration, active.forward).tapTarget()
            frameStep -> {
                player.pause()
                VideoFrameStep(player.videoFormat?.frameRate ?: Float.NaN).target(position, duration, active.forward)
            }
            else -> {
                val delta = VIDEO_SEEK_STEP_MS * if (active.forward) 1L else -1L
                (position + delta).coerceIn(0L, duration)
            }
        }
        if (target != position) {
            if (active.coarse) player.seekTo(target) else player.seekForReview(target)
        }
        onTarget(target)
    }

    private fun isDoubleTap(active: Gesture): Boolean {
        if (!canDoubleTap(active.keyCode)) {
            clearDoubleTap()
            return false
        }
        val now = SystemClock.uptimeMillis()
        val previous = lastTap
        val matches = previous != null && previous.player === active.player && previous.keyCode == active.keyCode &&
            now - lastTapAtMs <= DOUBLE_TAP_MS
        lastTap = if (matches) null else active
        lastTapAtMs = now
        return matches
    }

}

private fun atReviewEdge(position: Long, duration: Long, forward: Boolean): Boolean =
    if (forward) position >= duration - EDGE_EPSILON_MS else position <= EDGE_EPSILON_MS

internal fun ExoPlayer.reviewSpeed(): VideoReviewSpeed = VideoReviewSpeed.from(playbackParameters.speed)

internal fun ExoPlayer.reviewDuration(): Long = contentDuration.takeIf { it > 0L } ?: duration

@OptIn(UnstableApi::class)
internal fun ExoPlayer.seekForReview(targetMs: Long) {
    // Restore immediately: a retained/preloaded player must never inherit approximate seek settings.
    val previous = seekParameters
    setSeekParameters(SeekParameters.EXACT)
    try {
        seekTo(targetMs)
    } finally {
        setSeekParameters(previous)
    }
}
