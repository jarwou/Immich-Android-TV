package nl.giejay.android.tv.immich.timeline

import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class TimelinePreviewTimingTest {

    @Test
    fun rapidFocusChangesNeverStartThePreview() = runTest {
        var starts = 0
        repeat(8) {
            val focused = launch {
                awaitTimelineVideoPreview()
                starts++
            }
            advanceTimeBy(500)
            focused.cancel()
            runCurrent()
        }
        assertThat(starts).isEqualTo(0)
    }

    @Test
    fun sustainedFocusStartsThePreviewAfterOneSecond() = runTest {
        var started = false
        launch {
            awaitTimelineVideoPreview()
            started = true
        }
        advanceTimeBy(999)
        assertThat(started).isFalse()
        advanceTimeBy(1)
        runCurrent()
        assertThat(started).isTrue()
    }
}
