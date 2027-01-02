package nl.giejay.mediaslider.view

import android.content.Context
import android.os.Handler
import androidx.annotation.OptIn
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultHttpDataSource
import nl.giejay.mediaslider.config.MediaSliderConfiguration
import nl.giejay.mediaslider.config.VideoQuality
import nl.giejay.mediaslider.model.SliderItemType
import nl.giejay.mediaslider.model.SliderItemViewHolder
import nl.giejay.mediaslider.plugin.ControllerPluginContext
import nl.giejay.mediaslider.plugin.SliderControllerPlugin
import timber.log.Timber

private const val PRELOAD_CHECK_MS = 400L

/**
 * Prepares only the adjacent live video in slideshow direction. Wait for the current video
 * to buffer first and release the retained previous player before preparing another one.
 */
@OptIn(UnstableApi::class)
internal class SlideshowVideoPreloader(
    private val handler: Handler,
    private val pageAt: (Int) -> ExoPlayerView?,
    private val dataSourceFactory: () -> DefaultHttpDataSource.Factory,
) : SliderControllerPlugin {
    private data class Session(val controller: MediaSliderController, val config: MediaSliderConfiguration)
    private data class Destination(val index: Int, val item: SliderItemViewHolder)

    val pages = SlideshowVideoPages()
    private var session: Session? = null
    private val check = Runnable { checkForPreload() }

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
        session = Session(controller, config)
        handler.removeCallbacks(check)
        val liveMode = when (config.videoQuality.selected) {
            VideoQuality.AUTO, VideoQuality.ORIGINAL -> false
            VideoQuality.LIVE -> true
            null -> config.playback.preferLiveVideo
        }
        if (!controller.slideShowPlaying || !liveMode) {
            cancel()
        } else {
            Timber.tag(PRELOAD_TAG).d("Scheduling adjacent preload index=%d", controller.currentSlideIndex())
            handler.post(check)
        }
    }

    private fun checkForPreload() {
        val current = session ?: return
        val index = current.controller.currentSlideIndex()
        val nextIndex = adjacentPreloadIndex(index, current.config.items.size, current.controller.runningDirection)
        val candidate = pages.prepared
        if (candidate?.index != nextIndex || candidate?.view?.getPlayer() == null) {
            pages.discardPrepared()
        }
        val destination = nextIndex?.let { destination(current.config, it) } ?: return
        prepareWhenReady(current, index, destination)
    }

    private fun destination(config: MediaSliderConfiguration, index: Int): Destination? {
        val item = config.items.getOrNull(index) ?: return null
        val eligible = pages.prepared == null && pages.previous?.index != index
        val liveVideo = item.type == SliderItemType.VIDEO && item.mainItem.url != null &&
            config.videoQuality.allowsLivePreload(item.mainItem, config.playback.preferLiveVideo)
        return if (eligible && liveVideo) Destination(index, item) else null
    }

    private fun prepareWhenReady(session: Session, index: Int, destination: Destination) {
        val view = pageAt(destination.index)
        if (view == null || !currentIsBuffered(session, index)) {
            handler.postDelayed(check, PRELOAD_CHECK_MS)
            return
        }
        val player = view.getPlayer()?.takeIf { it.playbackState == Player.STATE_IDLE } ?: return
        pages.markPrepared(SlideshowVideoPage(destination.index, view, true))
        player.playWhenReady = false
        Timber.tag(PRELOAD_TAG).d("Preloading adjacent clip index=%d", destination.index)
        view.prepareVideo(
            destination.item.mainItem, session.config.playback, dataSourceFactory(), session.config.videoQuality,
        )
    }

    private fun currentIsBuffered(session: Session, index: Int): Boolean {
        val isVideo = session.config.items.getOrNull(index)?.type == SliderItemType.VIDEO
        val complete = session.controller.currentPlayer?.let {
            val ready = it.playbackState == Player.STATE_READY || it.playbackState == Player.STATE_ENDED
            ready && hasCompleteVideoBuffer(it.duration, it.bufferedPosition)
        } == true
        return !isVideo || complete
    }

    override fun onSlideShowStopped(controller: MediaSliderController, handler: Handler) = cancel()

    override fun onDestroy(controller: MediaSliderController) {
        cancel()
        pages.destroy()
        session = null
    }

    fun cancel() {
        handler.removeCallbacks(check)
        pages.cancel()
    }
}
