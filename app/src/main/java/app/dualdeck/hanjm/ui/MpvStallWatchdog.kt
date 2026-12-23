package app.dualdeck.hanjm.ui

internal class MpvStallWatchdog(
    private val stalledAfterMs: Long = 3_000L,
    private val failureWindowMs: Long = 20_000L,
    private val minimumWindowProgressSeconds: Double = 0.5,
    private val emptyCacheSeconds: Double = 1.0
) {
    private var lastPosition: Double? = null
    private var lastAdvanceAtMs = 0L
    private var checkpointAtMs = 0L
    private var checkpointPosition = 0.0
    private var stallReported = false

    fun hasFailed(
        nowMs: Long,
        positionSeconds: Double,
        cacheSeconds: Double,
        paused: Boolean
    ): Boolean {
        if (!positionSeconds.isFinite()) return false

        val previous = lastPosition
        if (previous == null || paused) {
            reset(nowMs, positionSeconds)
            return false
        }
        if (positionSeconds > previous + 0.05) lastAdvanceAtMs = nowMs
        lastPosition = positionSeconds

        val stalled = nowMs - lastAdvanceAtMs >= stalledAfterMs &&
            cacheSeconds.isFinite() && cacheSeconds < emptyCacheSeconds
        if (!stalled) {
            stallReported = false
            checkpointAtMs = nowMs
            checkpointPosition = positionSeconds
            return false
        }

        if (!stallReported) {
            // Start the recovery window when the empty-cache stall is first
            // observed, rather than at the last healthy sample.
            stallReported = true
            checkpointAtMs = nowMs
            checkpointPosition = positionSeconds
            return false
        }
        if (nowMs - checkpointAtMs < failureWindowMs) return false
        if (positionSeconds - checkpointPosition < minimumWindowProgressSeconds) return true

        checkpointAtMs = nowMs
        checkpointPosition = positionSeconds
        return false
    }

    private fun reset(nowMs: Long, positionSeconds: Double) {
        lastPosition = positionSeconds
        lastAdvanceAtMs = nowMs
        checkpointAtMs = nowMs
        checkpointPosition = positionSeconds
        stallReported = false
    }
}
