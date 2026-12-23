package app.dualdeck.hanjm.ui

import android.view.KeyEvent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ReaderAutoPlayTest {
    @Test
    fun intervalKeepsDirectionAndClampsToUpstreamRange() {
        assertEquals(10f, readerAutoInterval(Float.NaN), 0f)
        assertEquals(10f, readerAutoInterval(0f), 0f)
        assertEquals(0.1f, readerAutoInterval(0.01f), 0f)
        assertEquals(30f, readerAutoInterval(60f), 0f)
        assertEquals(-0.1f, readerAutoInterval(-0.01f), 0f)
        assertEquals(-30f, readerAutoInterval(-60f), 0f)
    }

    @Test
    fun horizontalAutoPageMovesInConfiguredDirectionAndStopsAtBoundary() {
        assertEquals(1, readerAutoNextPage(0, 3, 10f))
        assertEquals(2, readerAutoNextPage(1, 3, 10f))
        assertNull(readerAutoNextPage(2, 3, 10f))
        assertEquals(1, readerAutoNextPage(2, 3, -10f))
        assertEquals(0, readerAutoNextPage(1, 3, -10f))
        assertNull(readerAutoNextPage(0, 3, -10f))
        assertNull(readerAutoNextPage(0, 0, 10f))
    }

    @Test
    fun volumeAndDirectionKeysAdjustSpeedAndSwitchDirectionAtLimits() {
        assertEquals(2.2f, readerAutoIntervalForVolume(2f, -1), 0.001f)
        assertEquals(1.8f, readerAutoIntervalForVolume(2f, 1), 0.001f)
        assertEquals(-1.8f, readerAutoIntervalForVolume(-2f, -1), 0.001f)
        assertEquals(-2.2f, readerAutoIntervalForVolume(-2f, 1), 0.001f)
        assertEquals(-30f, readerAutoIntervalForVolume(29f, -1), 0f)
        assertEquals(30f, readerAutoIntervalForVolume(-29f, 1), 0f)
        assertEquals(0.1f, readerAutoIntervalForVolume(0.1f, 1), 0f)
        assertEquals(-0.1f, readerAutoIntervalForVolume(-0.1f, -1), 0f)
        assertEquals(2f, readerAutoIntervalForVolume(2f, 0), 0f)
    }

    @Test
    fun keyboardCommandsMatchUpstreamVolumeDirectionAndStopAction() {
        assertEquals(ReaderAutoKeyCommand.UP, readerAutoKeyCommand(KeyEvent.KEYCODE_VOLUME_UP))
        assertEquals(ReaderAutoKeyCommand.UP, readerAutoKeyCommand(KeyEvent.KEYCODE_DPAD_UP))
        assertEquals(ReaderAutoKeyCommand.UP, readerAutoKeyCommand(KeyEvent.KEYCODE_DPAD_LEFT))
        assertEquals(ReaderAutoKeyCommand.DOWN, readerAutoKeyCommand(KeyEvent.KEYCODE_VOLUME_DOWN))
        assertEquals(ReaderAutoKeyCommand.DOWN, readerAutoKeyCommand(KeyEvent.KEYCODE_DPAD_DOWN))
        assertEquals(ReaderAutoKeyCommand.DOWN, readerAutoKeyCommand(KeyEvent.KEYCODE_DPAD_RIGHT))
        assertEquals(ReaderAutoKeyCommand.STOP, readerAutoKeyCommand(KeyEvent.KEYCODE_SPACE))
        assertNull(readerAutoKeyCommand(KeyEvent.KEYCODE_ENTER))
    }

    @Test
    fun pagedInteractionPausePreservesRemainingDelay() {
        val state = ReaderAutoPlayState(
            seconds = 2f,
            showControlsAtEnd = true,
            saveInterval = {},
            saveShowControlsAtEnd = {}
        )
        state.toggle()
        state.preparePageDelay(4)
        assertFalse(state.advancePageDelay(1_000_000_000L))
        state.pauseForInteraction()
        assertFalse(state.advancePageDelay(5_000_000_000L))
        state.resumeAfterInteraction()
        assertFalse(state.advancePageDelay(999_000_000L))
        assertTrue(state.advancePageDelay(1_000_000L))
    }

    @Test
    fun speedUpdateRestartsTheCurrentPageDelayAndSpaceStops() {
        val saved = mutableListOf<Float>()
        val state = ReaderAutoPlayState(
            seconds = 2f,
            showControlsAtEnd = true,
            saveInterval = saved::add,
            saveShowControlsAtEnd = {}
        )
        assertFalse(state.handleVolumeDirection(-1))
        assertFalse(state.handleSpaceKey())
        state.toggle()
        state.preparePageDelay(1)
        assertFalse(state.advancePageDelay(1_000_000_000L))
        assertTrue(state.handleVolumeDirection(-1))
        assertEquals(2.2f, state.intervalSeconds, 0.001f)
        assertEquals(listOf(2.2f), saved)
        state.preparePageDelay(1)
        assertFalse(state.advancePageDelay(2_000_000_000L))
        assertTrue(state.handleSpaceKey())
        assertFalse(state.playing)
    }

    @Test
    fun endControlsOnlyTriggerAfterMovementToEnd() {
        val lastPage = ReaderEndPosition(page = 4, offset = 0, atEnd = true)
        assertFalse(readerMovedToEnd(null, lastPage))
        assertFalse(readerMovedToEnd(
            ReaderEndPosition(page = 4, offset = 0, atEnd = false),
            ReaderEndPosition(page = 4, offset = 0, atEnd = false)
        ))
        assertTrue(readerMovedToEnd(
            ReaderEndPosition(page = 3, offset = 0, atEnd = false),
            lastPage
        ))
        assertTrue(readerMovedToEnd(
            ReaderEndPosition(page = 4, offset = 20, atEnd = false),
            lastPage
        ))
    }

    @Test
    fun endControlsWaitForTheLastPageToSettleAfterMovement() {
        val beforeLastPage = ReaderEndPosition(page = 3, offset = 0, atEnd = false)
        val lastPageWhileMoving = ReaderEndPosition(page = 4, offset = 0, atEnd = false)
        val lastPageSettled = ReaderEndPosition(page = 4, offset = 0, atEnd = true)
        assertFalse(readerMovedToEnd(beforeLastPage, lastPageWhileMoving, hasMoved = true))
        assertTrue(readerMovedToEnd(lastPageWhileMoving, lastPageSettled, hasMoved = true))
        assertFalse(readerMovedToEnd(lastPageWhileMoving, lastPageSettled, hasMoved = false))
        assertFalse(readerMovedToEnd(lastPageSettled, lastPageSettled, hasMoved = true))
        assertFalse(readerMovedToEnd(null, lastPageSettled, hasMoved = false))
    }

    @Test
    fun controlsCanStopAndSaveReaderPreferences() {
        var savedInterval = 10f
        var savedShowAtEnd = true
        val state = ReaderAutoPlayState(
            seconds = 10f,
            showControlsAtEnd = true,
            saveInterval = { savedInterval = it },
            saveShowControlsAtEnd = { savedShowAtEnd = it }
        )
        state.toggle()
        assertTrue(state.playing)
        state.updateInterval(-4f)
        state.updateShowControlsAtEnd(false)
        assertEquals(-4f, savedInterval, 0f)
        assertFalse(savedShowAtEnd)
        state.stop()
        assertFalse(state.playing)
    }
}
