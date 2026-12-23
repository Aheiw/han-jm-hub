package app.dualdeck.hanjm.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MpvPlaybackStateTest {
    @Test fun cachesPlayerEventsWithoutSynchronousNativeReads() {
        val state = MpvPlaybackState()
        state.eventProperty("path", "/fixture/current.mp4")
        state.eventProperty("time-pos", 12.5)
        state.eventProperty("duration", 90.0)
        state.eventProperty("demuxer-cache-duration", 4.0)
        state.eventProperty("speed", 1.5)
        state.eventProperty("pause", false)
        state.eventProperty("video-params/w", 1080L)
        state.eventProperty("video-params/h", 1920L)
        assertEquals("/fixture/current.mp4", state.mediaPath)
        assertEquals(12.5, state.positionSeconds, 0.0)
        assertEquals(90.0, state.durationSeconds, 0.0)
        assertEquals(4.0, state.cacheSeconds, 0.0)
        assertEquals(1.5, state.speed, 0.0)
        assertFalse(state.paused)
        assertEquals(1080, state.videoWidth)
        assertEquals(1920, state.videoHeight)
    }

    @Test fun rejectsInvalidNumbersAndResetsEndedStateForAnotherFile() {
        val state = MpvPlaybackState()
        state.eventProperty("path", "/fixture/previous.mp4")
        state.eventProperty("time-pos", 9.0)
        state.eventProperty("time-pos", Double.NaN)
        state.eventProperty("duration", Double.POSITIVE_INFINITY)
        state.eventProperty("eof-reached", true)
        state.eventProperty("idle-active", true)
        assertEquals(9.0, state.positionSeconds, 0.0)
        assertEquals(0.0, state.durationSeconds, 0.0)
        assertTrue(state.ended)
        state.prepareForLoad(3.0)
        assertEquals(null, state.mediaPath)
        assertEquals(3.0, state.positionSeconds, 0.0)
        assertFalse(state.ended)
        assertFalse(state.idle)
    }
}
