package nl.giejay.mediaslider.view

import android.content.Context
import android.os.Handler
import androidx.annotation.OptIn
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultHttpDataSource
import nl.giejay.mediaslider.config.MediaSliderConfiguration
import nl.giejay.mediaslider.model.SliderItemType
import nl.giejay.mediaslider.plugin.ControllerPluginContext
import nl.giejay.mediaslider.plugin.SliderControllerPlugin
import timber.log.Timber

private const val PRELOAD_CHECK_MS = 400L
private const val PRELOAD_TAG = "SlideshowPreload"

/**
 * Prepares only the adjacent live video in slideshow direction. Let the current video finish
 * buffering first, and release a retained previous player before starting another preload so
 * at most two players are prepared at once.
 */
@OptIn(UnstableApi::class)
internal class SlideshowVideoPreloader(
    private val handler: Handler,
    private val pageAt: (Int) -> ExoPlayerView?,
    private val dataSourceFactory: () -> DefaultHttpDataSource.Factory,
) : SliderControllerPlugin {
    private data class Page(val index: Int, val view: ExoPlayerView, val live: Boolean)

    private var active: Page? = null
    private var selectedIndex: Int? = null
    private var prepared: Page? = null
    private var previous: Page? = null
    private var controller: MediaSliderController? = null
    private var config: MediaSliderConfiguration? = null
    private val check = Runnable { checkForPreload() }

    fun isActive(index: Int, view: ExoPlayerView?): Boolean =
        view != null && active?.let { it.index == index && it.view === view } == true

    fun leavePage(index: Int, slideshowRunning: Boolean) {
        if (selectedIndex == index) return
        selectedIndex = index
        val old = active
        if (old != null && old.index != index) {
            old.view.setPlaybackActive(false)
            active = null
            if (previous?.index == index) previous = null else discardPrevious()
            val player = old.view.getPlayer()
            if (old.live && slideshowRunning && kotlin.math.abs(old.index - index) == 1 &&
                player != null && canRetainLiveClip(
                    player.duration, player.bufferedPosition, player.currentPosition, player.isLoading,
                )
            ) {
                player.pause()
                previous = old
                Timber.tag(PRELOAD_TAG).d("Retained previous clip index=%d", old.index)
            } else if (old.live && slideshowRunning) {
                old.view.discardPreload()
            }
        }
        if (prepared?.index != index) discardPrepared()
        if (!slideshowRunning || previous?.let { kotlin.math.abs(it.index - index) > 1 } == true) {
            discardPrevious()
        }
    }

    /** Returns true only for a prepared first frame, so selecting it does not reset its source. */
    fun activate(index: Int, view: ExoPlayerView, live: Boolean): Boolean {
        if (active?.view !== view) active?.view?.setPlaybackActive(false)
        val cached = prepared?.view === view
        if (cached) prepared = null
        if (previous?.view === view) previous = null
        active = Page(index, view, live)
        view.setPlaybackActive(true)
        val player = view.getPlayer()
        val reused = cached && player != null && player.playbackState != Player.STATE_IDLE &&
            player.currentPosition == 0L
        if (reused && player != null) {
            Timber.tag(PRELOAD_TAG).d("Using prepared clip index=%d, bufferedMs=%d", index, player.bufferedPosition)
        }
        return reused
    }

    override fun onConfigureController(context: ControllerPluginContext) {
        schedule(context.controller, context.config)
    }

    override fun onSlideshowStarted(
        itemType: SliderItemType?,
        controller: MediaSliderController,
        config: MediaSliderConfiguration,
        context: Context,
        handler: Handler,
    ) {
        schedule(controller, config)
    }

    override fun onAssetTimerStarted(
        intervalMs: Long,
        controller: MediaSliderController,
        config: MediaSliderConfiguration,
        context: Context,
        handler: Handler,
    ) {
        schedule(controller, config)
    }

    private fun schedule(controller: MediaSliderController, config: MediaSliderConfiguration) {
        this.controller = controller
        this.config = config
        handler.removeCallbacks(check)
        if (!controller.slideShowPlaying || !config.playback.preferLiveVideo) {
            cancel()
            return
        }
        handler.post(check)
    }

    private fun checkForPreload() {
        val current = controller ?: return
        val session = config ?: return
        val index = current.currentSlideIndex()
        val nextIndex = adjacentPreloadIndex(index, session.items.size, current.runningDirection)
        if (!session.playback.preferLiveVideo || prepared?.index != nextIndex ||
            prepared?.view?.getPlayer() == null
        ) discardPrepared()
        if (nextIndex == null || !session.playback.preferLiveVideo || prepared != null || previous?.index == nextIndex) return
        val next = session.items[nextIndex]
        if (next.type != SliderItemType.VIDEO || next.mainItem.liveVideoUrl == null || next.mainItem.url == null) return
        val target = pageAt(nextIndex)
        if (target == null || !currentIsBuffered(current, session, index)) {
            handler.postDelayed(check, PRELOAD_CHECK_MS)
            return
        }
        val player = target.getPlayer()
        if (player == null || player.playbackState != Player.STATE_IDLE) return
        discardPrevious()
        prepared = Page(nextIndex, target, true)
        player.playWhenReady = false
        Timber.tag(PRELOAD_TAG).d("Preloading adjacent clip index=%d", nextIndex)
        target.videoPlayback.prepare(next.mainItem, session.playback, dataSourceFactory(), player)
    }

    private fun currentIsBuffered(
        controller: MediaSliderController,
        config: MediaSliderConfiguration,
        index: Int,
    ): Boolean {
        if (config.items.getOrNull(index)?.type != SliderItemType.VIDEO) return true
        val player = controller.currentPlayer ?: return false
        return (player.playbackState == Player.STATE_READY || player.playbackState == Player.STATE_ENDED) &&
            hasCompleteVideoBuffer(player.duration, player.bufferedPosition)
    }

    override fun onSlideShowStopped(controller: MediaSliderController, handler: Handler) = cancel()

    override fun onDestroy(controller: MediaSliderController) {
        cancel()
        active?.view?.setPlaybackActive(false)
        active = null
        selectedIndex = null
        this.controller = null
        config = null
    }

    fun cancel() {
        handler.removeCallbacks(check)
        discardPrepared()
        discardPrevious()
    }

    private fun discardPrepared() {
        prepared?.view?.discardPreload()
        prepared = null
    }

    private fun discardPrevious() {
        previous?.view?.discardPreload()
        previous = null
    }
}
