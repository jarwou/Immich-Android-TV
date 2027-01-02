package nl.giejay.mediaslider.view

import android.annotation.SuppressLint
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.animation.DecelerateInterpolator
import android.widget.Toast
import androidx.constraintlayout.widget.ConstraintLayout
import androidx.core.view.children
import androidx.core.view.doOnNextLayout
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import androidx.viewpager.widget.ViewPager
import com.google.common.collect.Iterables
import com.google.common.collect.Lists
import com.zeuskartik.mediaslider.R
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import nl.giejay.mediaslider.adapter.ScreenSlidePagerAdapter
import nl.giejay.mediaslider.config.MediaSliderConfiguration
import nl.giejay.mediaslider.config.VideoQuality
import nl.giejay.mediaslider.model.SliderItemType
import nl.giejay.mediaslider.model.SliderItemViewHolder
import nl.giejay.mediaslider.plugin.SliderViewPlugin
import nl.giejay.mediaslider.plugin.SliderViewPluginContext
import nl.giejay.mediaslider.util.FixedSpeedScroller
import nl.giejay.mediaslider.util.LoadMoreResult
import timber.log.Timber
import java.lang.reflect.Field

/**
 * Pager + metadata shell for the media slider. Timeline/memories chrome is provided
 * via pluggable view/controller/key plugins.
 */
open class MediaSliderView(context: Context) : ConstraintLayout(context) {
    // view elements
    protected val mainHandler = Handler(Looper.getMainLooper())
    protected val mPager: ViewPager
    private val volumeReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (intent.action == "android.media.VOLUME_CHANGED_ACTION" && isConfigReady) {
                if (currentItemType() == SliderItemType.VIDEO
                    && controller.currentPlayer?.isPlaying == true
                    && controller.currentPlayer?.volume == 0f
                ) {
                    Timber.i("Volume changed detected, unmuting video")
                    Toast.makeText(context, "Volume changed detected, unmuting video", Toast.LENGTH_SHORT).show()
                    controller.toggleMute()
                }
            }
        }
    }

    // config
    protected lateinit var config: MediaSliderConfiguration
        private set
    protected val isConfigReady: Boolean get() = this::config.isInitialized
    private var isVolumeReceiverRegistered = false

    // internal
    protected val controller: MediaSliderController
    private var defaultExoFactory = DefaultHttpDataSource.Factory()
    private var pagerAdapter: ScreenSlidePagerAdapter? = null
    private val videoPreloader by lazy {
        SlideshowVideoPreloader(
            mainHandler,
            { mPager.videoPageAt(it) },
            { defaultExoFactory },
        )
    }
    private var loading = false
    private val trashedAssetIds = mutableSetOf<String>()
    private val ioScope = CoroutineScope(Job() + Dispatchers.IO)
    private val viewPlugins = mutableListOf<SliderViewPlugin>()
    private val viewPluginContext by lazy {
        SliderViewPluginContext(
            context,
            findViewById<ConstraintLayout>(R.id.plugin_layer),
            controller,
            ioScope
        ) { currentItem() }
    }

    init {
        inflate(getContext(), R.layout.slider, this)

        val playButton: View = findViewById(R.id.playPause)
        mPager = findViewById(R.id.pager)
        controller = MediaSliderController(
            context = context,
            mainHandler = mainHandler,
            pager = mPager,
            playButtonView = playButton,
            controllerRootView = this,
            onShuffleItems = ::shuffleItems,
            onVideoQualityChanged = ::changeVideoQuality,
        )
        playButton.setOnClickListener { controller.toggleSlideshow(true) }
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        hideSystemBars()
        if (!isVolumeReceiverRegistered) {
            val filter = IntentFilter("android.media.VOLUME_CHANGED_ACTION")
            context.registerReceiver(volumeReceiver, filter)
            isVolumeReceiverRegistered = true
        }
    }

    override fun onDetachedFromWindow() {
        showSystemBars()
        super.onDetachedFromWindow()
        if (isConfigReady) videoPreloader.cancel()
        if (isVolumeReceiverRegistered) {
            try {
                context.unregisterReceiver(volumeReceiver)
            } catch (e: IllegalArgumentException) {
                Timber.e(e, "volumeReceiver not registered")
            }
            isVolumeReceiverRegistered = false
        }
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (mPager.adapter == null) {
            return super.dispatchKeyEvent(event)
        }
        return controller.dispatchKeyEvent(event) { super.dispatchKeyEvent(event) }
    }

    open fun loadMediaSliderView(config: MediaSliderConfiguration) {
        this.config = config
        videoPreloader.cancel()
        config.controllerPlugins = config.controllerPlugins.filterNot { it is SlideshowVideoPreloader } + videoPreloader
        trashedAssetIds.clear()
        viewPlugins.clear()
        viewPlugins.addAll(config.viewPlugins)

        val listener: ExoPlayerListener = object : ExoPlayerListener {
            override fun onPlaybackStateChanged(playbackState: Int) {
                controller.onPlaybackStateChanged(playbackState)
            }

            override fun onIsPlayingChanged(isPlaying: Boolean) {
                controller.onIsPlayingChanged(isPlaying)
            }

            override fun onPlayerError(error: PlaybackException) {
                controller.onPlayerError(error)
            }
        }
        controller.initialize(config)
        viewPlugins.forEach { it.attachView(viewPluginContext.rootView) }
        viewPlugins.forEach { it.onLoadConfig(viewPluginContext, config) }
        initViewsAndSetAdapter(listener)
    }

    private fun setStartPosition() {
        val start = config.playback.startPosition
        if (start >= 0) {
            if (start > config.items.size) {
                mPager.currentItem = (config.items.size - 1)
                return
            }
            mPager.currentItem = start
        } else {
            mPager.currentItem = 0
        }
        mPager.offscreenPageLimit = 1
        controller.restorePagerFocus()
    }

    private fun initViewsAndSetAdapter(listener: ExoPlayerListener) {
        pagerAdapter = ScreenSlidePagerAdapter(
            context,
            config.items,
            config,
            { mPager.currentItem },
            listener
        )

        try {
            if (config.effects.enableSlideAnimation && config.effects.animationSpeedMillis > 0) {
                val mScroller: Field = ViewPager::class.java.getDeclaredField("mScroller")
                mScroller.isAccessible = true
                val scroller = FixedSpeedScroller(
                    mPager.context,
                    DecelerateInterpolator(0.75F),
                    config.effects.animationSpeedMillis,
                )
                mScroller.set(mPager, scroller)
            }
        } catch (e: Exception) {
            Timber.e(e, "Could not set scroller")
        }

        mPager.setAdapter(pagerAdapter)
        mPager.addOnPageChangeListener(object : ViewPager.OnPageChangeListener {
            override fun onPageScrolled(sliderItemIndex: Int, v: Float, i1: Int) {
                if (config.loadMore != null && mPager.currentItem > config.items.size - 40 && !loading) {
                    loading = true
                    ioScope.launch {
                        val loadMore = config.loadMore ?: return@launch
                        val result: LoadMoreResult = loadMore()
                        // Skip addItemsMain when the final batch is empty so the adapter does not
                        // recreate views or reset slideshow timers.
                        if (result.items.isNotEmpty()) {
                            addItemsMain(result.items)
                        }
                        if (!result.canLoadMore) {
                            config.loadMore = null
                        }
                        loading = false
                    }
                }
                settlePage(sliderItemIndex)
            }

            override fun onPageSelected(i: Int) {
                viewPlugins.forEach { it.onPageSelected(viewPluginContext, i) }
                if (!controller.isControllerVisible) {
                    controller.restorePagerFocus()
                }
            }

            override fun onPageScrollStateChanged(i: Int) {}
        })
        // Register the listener before selecting the start page so the first asset
        // still gets onPageSelected / onPageSettled (metadata, date overlay, etc.).
        setStartPosition()
    }

    private fun settlePage(sliderItemIndex: Int) {
        val selected = mPager.currentItem
        if (sliderItemIndex == selected && controller.slideShowPlaying &&
            videoPreloader.pages.isActive(selected, mPager.videoPageAt(selected))
        ) return
        videoPreloader.pages.leavePage(selected, controller.slideShowPlaying)
        controller.stopPlayer()
        if (sliderItemIndex == selected) {
            val sliderItem = config.items.getOrNull(sliderItemIndex) ?: return
            viewPlugins.forEach {
                it.onPageSettled(viewPluginContext, config, sliderItem, sliderItemIndex, mainHandler)
            }
            config.onAssetSelected(sliderItem)
            if (sliderItem.type == SliderItemType.VIDEO) {
                settleVideoPage(sliderItem, sliderItemIndex)
            } else {
                settleImagePage(sliderItem, sliderItemIndex)
            }
        }
    }

    private fun settleVideoPage(sliderItem: SliderItemViewHolder, index: Int) {
        val viewTag = mPager.videoPageAt(index) ?: return
        val player = viewTag.getPlayer()
        if (!viewTag.isReady() || player == null) {
            Timber.e("Player is not initialized properly, cannot play video.")
            Toast.makeText(context, "Player is not initialized properly, cannot play video.", Toast.LENGTH_LONG)
                .show()
            return
        }
        controller.setCurrentPlayer(player)
        val reused = videoPreloader.pages.activate(
            index, viewTag, config.videoQuality.allowsLivePreload(sliderItem.mainItem, config.playback.preferLiveVideo),
        )
        viewTag.onActivated(config)
        if (!reused) player.seekTo(0, 0)
        if (sliderItem.url != null && (player.playbackState == Player.STATE_IDLE ||
                viewTag.videoPlayback.preparedMode != config.videoQuality.selected)) {
            viewTag.prepareVideo(sliderItem.mainItem, config.playback, defaultExoFactory, config.videoQuality)
        }
        if (!config.playback.isVideoSoundEnable) player.volume = 0f
        player.playWhenReady = true
        controller.configureController(sliderItem, index)
    }

    private fun changeVideoQuality(quality: VideoQuality) {
        val index = mPager.currentItem
        val item = config.items.getOrNull(index)?.takeIf { it.mainItem.qualitySources != null }
        val view = mPager.videoPageAt(index)
        val player = view?.getPlayer()
        if (item == null || view == null || player == null) return
        if (config.videoQuality.selected == quality) return
        val position = player.currentPosition.coerceAtLeast(0L)
        val playWhenReady = player.playWhenReady
        videoPreloader.cancel()
        config.videoQuality.select(quality)
        view.startupFrames.restartTiming()
        videoPreloader.pages.activate(
            index, view, config.videoQuality.allowsLivePreload(item.mainItem, config.playback.preferLiveVideo),
        )
        view.prepareVideo(item.mainItem, config.playback, defaultExoFactory, config.videoQuality, position)
        player.playWhenReady = playWhenReady
        controller.configureController(item, index)
    }

    private fun settleImagePage(sliderItem: SliderItemViewHolder, index: Int) {
        controller.setCurrentPlayer(null)
        controller.configureController(sliderItem, index)
        if (!controller.slideShowPlaying) return
        controller.startTimerNextAsset()
        val viewTag = mPager.findViewWithTag<ViewGroup>("view$index")
        val touchImageView = viewTag?.children?.firstOrNull() as? TouchImageView ?: return
        if (config.effects.zoomAndScrollPanorama) {
            if (config.playback.interval >= PANORAMA_MIN_INTERVAL_SECONDS && sliderItem.mainItem.isPanorama) {
                touchImageView.zoomAndScrollPanorama(config, sliderItem)
            } else if (!sliderItem.mainItem.isPanorama) {
                touchImageView.zoomAndPanEffect(config, sliderItem)
            }
        }
    }

    fun onDestroy() {
        ioScope.cancel()
        viewPlugins.forEach { it.onDestroy(viewPluginContext) }
        controller.onDestroy()
    }

    fun setDefaultExoFactory(defaultExoFactory: DefaultHttpDataSource.Factory) {
        this.defaultExoFactory = defaultExoFactory
    }

    suspend fun addItemsMain(items: List<SliderItemViewHolder>) = withContext(Dispatchers.Main) {
        addItems(items)
    }

    private fun addItems(items: List<SliderItemViewHolder>) {
        val untrashed = items.filterNot { it.mainItem.id in trashedAssetIds }
        if (untrashed.isNotEmpty()) setItems(Lists.newArrayList(Iterables.concat(config.items, untrashed)).distinct())
    }

    fun setItems(items: List<SliderItemViewHolder>) {
        if (items.isEmpty()) {
            Toast.makeText(context, "No items received to show in slideshow", Toast.LENGTH_SHORT).show()
            return
        }
        if (controller.slideShowPlaying) {
            // Cancel any pending auto-advance to avoid timing races when new items arrive.
            controller.cancelNextAssetTimer()
        }
        videoPreloader.cancel()
        config.items = items
        pagerAdapter!!.setItems(items)
        if (controller.slideShowPlaying && currentItemType() == SliderItemType.IMAGE) {
            controller.startTimerNextAsset()
        }
    }

    /** Remove only the clip acknowledged by the server, and keep the next clip at the same index. */
    fun removeTrashedVideo(assetId: String): Boolean {
        val removalIndex = config.items.indexOfFirst {
            it.type == SliderItemType.VIDEO && it.mainItem.id == assetId
        }
        if (removalIndex == -1) return config.items.isNotEmpty()
        trashedAssetIds.add(assetId)
        val active = config.items.getOrNull(mPager.currentItem)
        val remaining = config.items.filterNot { it.type == SliderItemType.VIDEO && it.mainItem.id == assetId }
        return if (remaining.isEmpty()) {
            controller.stopPlayer()
            false
        } else {
            replaceRemovedClip(remaining, active, removalIndex)
            true
        }
    }

    private fun replaceRemovedClip(
        remaining: List<SliderItemViewHolder>,
        active: SliderItemViewHolder?,
        removalIndex: Int,
    ) {
        val target = remaining.indexOfFirst { it === active }.takeIf { it >= 0 }
            ?: removalIndex.coerceAtMost(remaining.lastIndex)
        controller.stopPlayer()
        controller.setCurrentPlayer(null)
        setItems(remaining)
        mPager.setCurrentItem(target, false)
        mPager.doOnNextLayout {
            if (mPager.currentItem == target && config.items.getOrNull(target) == remaining[target]) {
                val nextPlayer = mPager.videoPageAt(target)?.getPlayer()
                if (nextPlayer == null || controller.currentPlayer !== nextPlayer) settlePage(target)
            }
        }
        mPager.requestLayout()
    }

    protected fun currentItem(): SliderItemViewHolder = config.items[mPager.currentItem]
    protected fun currentItemType(): SliderItemType = currentItem().type

    /** Suspend the active clip while choosing a review destination. */
    fun pauseVideoForReview(): Boolean {
        val player = controller.currentPlayer ?: return false
        val wasPlaying = player.playWhenReady
        player.pause()
        return wasPlaying
    }

    /** Resume only after the review overlay is dismissed without assigning the clip. */
    fun resumeVideoAfterReview() {
        controller.currentPlayer?.play()
    }

    /** Advance only within the loaded review list, never wrap to its first clip. */
    fun advanceAfterReview(assetId: String): Boolean {
        val index = mPager.currentItem
        if (config.items.getOrNull(index)?.mainItem?.id != assetId || index >= config.items.lastIndex) return false
        controller.skipToNextAndRestartTimer()
        return true
    }

    fun currentSlideIndex(): Int = mPager.currentItem

    fun isSlideshowPlaying(): Boolean = controller.slideShowPlaying

    /** The direction the slideshow is moving in, or null while it is stopped. */
    fun runningDirection(): SlideshowDirection? = controller.runningDirection

    fun isControllerVisible(): Boolean = controller.isControllerVisible

    fun setExternalOverlayActive(active: Boolean) {
        val wasActive = !mPager.isFocusable
        mPager.isFocusable = !active
        mPager.isFocusableInTouchMode = !active
        mPager.descendantFocusability = if (active) FOCUS_BLOCK_DESCENDANTS else FOCUS_AFTER_DESCENDANTS
        if (!active && wasActive) controller.restorePagerFocus()
    }

    fun shuffleItems() {
        val currentList = config.items
        if (currentList.size <= 1) return
        val currentIndex = mPager.currentItem
        val currentItem = currentList.getOrNull(currentIndex)
        val remaining = currentList.filterIndexed { idx, _ -> idx != currentIndex }.shuffled()
        val reordered = if (currentItem != null) listOf(currentItem) + remaining else currentList.shuffled()
        if (controller.slideShowPlaying) controller.cancelNextAssetTimer()
        videoPreloader.cancel()
        config.items = reordered
        pagerAdapter?.setItems(reordered)
        config.playback = config.playback.copy(startPosition = 0)
        mPager.setCurrentItem(0, false)
        viewPlugins.forEach { it.onPageSettled(viewPluginContext, config, reordered[0], 0, mainHandler) }
        controller.configureController(reordered[0], 0)
        if (controller.slideShowPlaying && currentItemType() == SliderItemType.IMAGE) {
            controller.startTimerNextAsset()
        }
    }

    /** Delegates to [MediaSliderController.toggleSlideshow]. Part of the public API for external callers. */
    open fun toggleSlideshow(
        showPlayIndicator: Boolean,
        direction: SlideshowDirection = controller.slideshowDirection,
    ) = controller.toggleSlideshow(showPlayIndicator, direction)

    companion object {
        @SuppressLint("UnsafeOptInUsageError")
        fun prepareMedia(
            mediaUrl: String,
            player: ExoPlayer,
            factory: DefaultHttpDataSource.Factory,
            liveVideo: Boolean = false,
        ) {
            val mediaItem = MediaItem.fromUri(Uri.parse(mediaUrl))
            val mediaSource = if (liveVideo) {
                // Immich can take up to 15 seconds to transcode a requested segment.
                factory.setReadTimeoutMs(LIVE_VIDEO_READ_TIMEOUT_MS)
                createImmichHlsMediaSource(factory, mediaItem)
            } else {
                ProgressiveMediaSource.Factory(factory).createMediaSource(mediaItem)
            }
            player.setMediaSource(mediaSource, 0L)
            player.prepare()
        }

        private const val LIVE_VIDEO_READ_TIMEOUT_MS = 30_000
        private const val PANORAMA_MIN_INTERVAL_SECONDS = 10
    }
}
