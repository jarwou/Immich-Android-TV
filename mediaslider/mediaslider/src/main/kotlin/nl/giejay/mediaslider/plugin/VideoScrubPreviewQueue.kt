package nl.giejay.mediaslider.plugin

private const val FRAME_ACK_TIMEOUT_MS = 300L

/**
 * One in-flight preview and one replaceable target. A reverse seek may decode a whole GOP,
 * so submitting every key repeat can keep aborting the very frame the user wants to see.
 * The timeout permits progress on renderers that occasionally omit the first-frame callback.
 */
internal class VideoScrubPreviewQueue(
    private val frameAckTimeoutMs: Long = FRAME_ACK_TIMEOUT_MS,
) {
    private var requestedMs: Long? = null
    private var issuedMs: Long? = null
    private var lastIssueAtMs = 0L
    private var waitingForFrame = false

    fun offer(targetMs: Long) {
        requestedMs = targetMs
    }

    fun next(nowMs: Long, ready: Boolean): Long? {
        val requested = requestedMs ?: return null
        val awaitingAcknowledgement = waitingForFrame && nowMs - lastIssueAtMs < frameAckTimeoutMs
        return if (!ready || requested == issuedMs || awaitingAcknowledgement) {
            null
        } else {
            issuedMs = requested
            lastIssueAtMs = nowMs
            waitingForFrame = true
            requested
        }
    }

    fun onFrameRendered() {
        waitingForFrame = false
    }
}
