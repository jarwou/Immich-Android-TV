package nl.giejay.mediaslider.view

import android.view.View
import androidx.media3.common.Player
import androidx.viewpager.widget.ViewPager
import timber.log.Timber
import kotlin.math.abs

internal const val PRELOAD_TAG = "SlideshowPreload"

internal data class SlideshowVideoPage(val index: Int, val view: ExoPlayerView, val live: Boolean)

/** Owns the playable pages, while the controller plugin only schedules preloads. */
internal class SlideshowVideoPages {
    private var active: SlideshowVideoPage? = null
    private var selectedIndex: Int? = null
    var prepared: SlideshowVideoPage? = null
        private set
    var previous: SlideshowVideoPage? = null
        private set

    fun isActive(index: Int, view: ExoPlayerView?): Boolean =
        view != null && active?.let { it.index == index && it.view === view } == true

    fun leavePage(index: Int, slideshowRunning: Boolean) {
        if (selectedIndex == index) return
        selectedIndex = index
        active?.takeIf { it.index != index }?.let { leaveActive(it, index, slideshowRunning) }
        if (prepared?.index != index) discardPrepared()
        if (!slideshowRunning || previous?.let { abs(it.index - index) > 1 } == true) discardPrevious()
    }

    private fun leaveActive(old: SlideshowVideoPage, index: Int, running: Boolean) {
        old.view.playbackActive = false
        active = null
        if (previous?.index == index) previous = null else discardPrevious()
        val player = old.view.getPlayer()
        val adjacentLiveClip = old.live && running && abs(old.index - index) == 1
        val retained = player?.let {
            canRetainLiveClip(it.duration, it.bufferedPosition, it.currentPosition, it.isLoading)
        } == true
        if (adjacentLiveClip && retained && player != null) {
            player.pause()
            previous = old
            Timber.tag(PRELOAD_TAG).d("Retained previous clip index=%d", old.index)
        } else if (old.live && running) {
            old.view.discardPreload()
        }
    }

    /** A previously prepared first frame can play without resetting the media source. */
    fun activate(index: Int, view: ExoPlayerView, live: Boolean): Boolean {
        if (active?.view !== view) active?.view?.playbackActive = false
        val cached = prepared?.view === view
        if (cached) prepared = null
        if (previous?.view === view) previous = null
        active = SlideshowVideoPage(index, view, live)
        view.playbackActive = true
        val player = view.getPlayer()
        val reused = cached && player?.let {
            it.playbackState != Player.STATE_IDLE && it.currentPosition == 0L
        } == true
        if (reused) {
            Timber.tag(PRELOAD_TAG).d("Using prepared clip index=%d, bufferedMs=%d", index, player?.bufferedPosition)
        }
        return reused
    }

    fun markPrepared(page: SlideshowVideoPage) {
        discardPrevious()
        prepared = page
    }

    fun discardPrepared() {
        prepared?.view?.discardPreload()
        prepared = null
    }

    private fun discardPrevious() {
        previous?.view?.discardPreload()
        previous = null
    }

    fun cancel() {
        discardPrepared()
        discardPrevious()
    }

    fun destroy() {
        cancel()
        active?.view?.playbackActive = false
        active = null
        selectedIndex = null
    }
}

/** Discarding an offscreen player must not stop the visible video or its slideshow. */
internal fun ExoPlayerView.discardPreload() {
    if (playbackActive) return
    videoPlayback.clear()
    clearPoster()
    getPlayer()?.let {
        it.playWhenReady = false
        it.stop()
        it.clearMediaItems()
    }
}

/** Image and video pages share tags; a mixed album must never cast an image to a player. */
internal fun ViewPager.videoPageAt(index: Int): ExoPlayerView? =
    findViewWithTag<View>("view$index") as? ExoPlayerView
