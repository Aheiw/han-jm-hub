package app.dualdeck.hanjm.ui

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MpvStallWatchdogTest {
    @Test
    fun reportsOnlyAfterPositionAndCacheRemainStalledForTheWindow() {
        val watchdog = MpvStallWatchdog()
        assertFalse(watchdog.hasFailed(0, 0.0, 0.5, paused = false))
        assertFalse(watchdog.hasFailed(2_999, 0.0, 0.5, paused = false))
        assertFalse(watchdog.hasFailed(3_000, 0.0, 0.5, paused = false))
        assertFalse(watchdog.hasFailed(22_999, 0.0, 0.5, paused = false))
        assertTrue(watchdog.hasFailed(23_000, 0.0, 0.5, paused = false))
    }

    @Test
    fun advancingPlaybackAndAvailableCacheDoNotCountAsDeadPlayback() {
        val watchdog = MpvStallWatchdog()
        assertFalse(watchdog.hasFailed(0, 0.0, 5.0, paused = false))
        assertFalse(watchdog.hasFailed(10_000, 0.1, 5.0, paused = false))
        assertFalse(watchdog.hasFailed(30_000, 0.1, 5.0, paused = false))
        assertFalse(watchdog.hasFailed(40_000, 0.1, 0.5, paused = false))
    }

    @Test
    fun pausingResetsTheStallWindowBeforePlaybackResumes() {
        val watchdog = MpvStallWatchdog()
        assertFalse(watchdog.hasFailed(0, 0.0, 0.5, paused = false))
        assertFalse(watchdog.hasFailed(25_000, 0.0, 0.5, paused = true))
        assertFalse(watchdog.hasFailed(27_999, 0.0, 0.5, paused = false))
        assertFalse(watchdog.hasFailed(28_000, 0.0, 0.5, paused = false))
        assertFalse(watchdog.hasFailed(47_999, 0.0, 0.5, paused = false))
        assertTrue(watchdog.hasFailed(48_000, 0.0, 0.5, paused = false))
    }
}
