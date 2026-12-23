package app.dualdeck.hanjm.ui

import androidx.compose.runtime.DisposableEffect
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import app.dualdeck.hanjm.data.HanimeVideoItem
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.activity.compose.setContent
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import androidx.compose.foundation.layout.Column
import androidx.media3.common.Player
import androidx.media3.datasource.ByteArrayDataSource
import androidx.media3.datasource.DataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.test.platform.app.InstrumentationRegistry
import app.dualdeck.hanjm.data.HanimeVideoSource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

class PlayerIntegrationTest {
    @get:Rule val rule = createAndroidComposeRule<PlayerTestActivity>()
    private lateinit var playbackPreferences: android.content.SharedPreferences
    private var previousLoopSetting: Boolean? = null

    @Before fun isolateLoopSetting() {
        playbackPreferences = InstrumentationRegistry.getInstrumentation().targetContext
            .getSharedPreferences("playback", 0)
        previousLoopSetting = if (playbackPreferences.contains("repeat_one")) {
            playbackPreferences.getBoolean("repeat_one", false)
        } else null
        playbackPreferences.edit().putBoolean("repeat_one", false).commit()
    }

    @After fun restoreLoopSetting() {
        playbackPreferences.edit().apply {
            previousLoopSetting?.let { putBoolean("repeat_one", it) } ?: remove("repeat_one")
        }.commit()
    }

    @Test fun gestureLayerReportsHorizontalSeekFromSyntheticInput() {
        val target = AtomicLong(-1L)
        rule.setContent {
            Box(
                Modifier.size(420.dp, 240.dp).testTag("gesture-fixture").videoPlayerGestures(
                    enabled = true,
                    dragEnabled = true,
                    durationMs = { 120_000L },
                    positionMs = { 30_000L },
                    onTap = {},
                    onDoubleTap = {},
                    onLongPressStart = {},
                    onLongPressEnd = {},
                    onSeek = target::set,
                    onIndicator = {}
                )
            )
        }
        rule.onNodeWithTag("gesture-fixture").performTouchInput {
            down(Offset(50f, 120f))
            moveTo(Offset(350f, 120f))
            up()
        }
        assertTrue("gesture layer did not deliver seek: ${target.get()}", target.get() > 30_000L)
    }

    @Test fun nativePlayerGesturesControlsAndEndOfPlaybackWorkWithSyntheticMedia() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val bytes = instrumentation.context.assets.open("fixture-controls.mp4").use { it.readBytes() }
        val source = HanimeVideoSource("fixture", "https://example.invalid/fixture-controls.mp4", 180)
        val nextEpisodes = AtomicInteger()
        lateinit var player: ExoPlayer
        rule.setContent {
            player = remember {
                val factory = DataSource.Factory { ByteArrayDataSource(bytes) }
                ExoPlayer.Builder(instrumentation.targetContext)
                    .setMediaSourceFactory(DefaultMediaSourceFactory(factory))
                    .build()
            }
            DisposableEffect(player) { onDispose { player.release() } }
            HanimePlayerSurface(player, source, "fixture-controls", onNextEpisode = {
                nextEpisodes.incrementAndGet()
            })
        }
        rule.waitUntil(15000) {
            rule.runOnIdle { player.playbackState == Player.STATE_READY && player.isPlaying }
        }
        val seekSlider = SemanticsMatcher.keyIsDefined(SemanticsActions.SetProgress)
        rule.waitUntil(3000) { rule.onAllNodes(seekSlider).fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithTag("video-gestures").assertIsDisplayed()
        rule.onNodeWithContentDescription("暂停").performClick()
        rule.waitUntil(3000) { rule.runOnIdle { !player.isPlaying } }

        val pausedPosition = rule.runOnIdle { player.currentPosition }
        rule.onNodeWithTag("video-gestures").performTouchInput {
            down(Offset(visibleSize.width * 0.2f, visibleSize.height * 0.32f))
            moveTo(Offset(visibleSize.width * 0.8f, visibleSize.height * 0.32f))
            up()
        }
        val seekCompleted = runCatching {
            rule.waitUntil(3000) {
                rule.runOnIdle { player.currentPosition > pausedPosition + 900 }
            }
        }.isSuccess
        val seekPosition = rule.runOnIdle { player.currentPosition }
        assertTrue(
            "gesture did not seek: $pausedPosition -> $seekPosition / ${rule.runOnIdle { player.duration }}",
            seekCompleted && seekPosition > pausedPosition + 900
        )
        assertFalse(rule.runOnIdle { player.isPlaying })

        rule.onNodeWithContentDescription("从头播放").performClick()
        rule.waitUntil(3000) { rule.runOnIdle { player.isPlaying && player.currentPosition < 800 } }
        rule.runOnIdle { player.pause() }
        val loopOn = rule.onAllNodesWithContentDescription("开启单曲循环")
        val loopOff = rule.onAllNodesWithContentDescription("关闭单曲循环")
        fun loopButtonVisible() = loopOn.onFirst().isDisplayed() || loopOff.onFirst().isDisplayed()
        if (!loopButtonVisible()) {
            rule.onNodeWithTag("video-gestures").performTouchInput {
                click(Offset(visibleSize.width * 0.1f, visibleSize.height * 0.2f))
            }
        }
        val loopVisible = runCatching { rule.waitUntil(3000) { loopButtonVisible() } }.isSuccess
        assertTrue("loop controls are not visible:\n${rule.onRoot().printToString()}", loopVisible)
        assertTrue("expected loop-off control:\n${rule.onRoot().printToString()}", loopOn.onFirst().isDisplayed())
        loopOn.onFirst().performClick()
        rule.waitUntil(3000) { rule.runOnIdle { player.repeatMode == Player.REPEAT_MODE_ONE } }

        loopOff.onFirst().performClick()
        rule.waitUntil(3000) { rule.runOnIdle { player.repeatMode == Player.REPEAT_MODE_OFF } }
        rule.runOnIdle {
            player.seekTo((player.duration - 80).coerceAtLeast(0))
            player.play()
        }
        rule.waitUntil(5000) { nextEpisodes.get() == 1 }
        assertEquals(1, nextEpisodes.get())
    }

    @Test fun changingMediaSourceRetainsPausedStateAndDoubleTapResumes() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val bytes = instrumentation.context.assets.open("fixture-controls.mp4").use { it.readBytes() }
        val first = HanimeVideoSource("fixture-a", "https://example.invalid/fixture-a.mp4", 180)
        val second = first.copy(version = "fixture-b", url = "https://example.invalid/fixture-b.mp4")
        val selected = mutableStateOf(first)
        lateinit var player: ExoPlayer
        rule.setContent {
            player = remember {
                val factory = DataSource.Factory { ByteArrayDataSource(bytes) }
                ExoPlayer.Builder(instrumentation.targetContext)
                    .setMediaSourceFactory(DefaultMediaSourceFactory(factory))
                    .build()
            }
            DisposableEffect(player) { onDispose { player.release() } }
            Column {
                HanimePlayerSurface(player, selected.value, "fixture-switch")
                androidx.compose.material3.TextButton(
                    onClick = { selected.value = second },
                    modifier = Modifier.testTag("change-source")
                ) { androidx.compose.material3.Text("Change source") }
            }
        }
        rule.waitUntil(15000) {
            rule.runOnIdle { player.playbackState == Player.STATE_READY && player.isPlaying }
        }
        rule.onNodeWithContentDescription("暂停").performClick()
        rule.waitUntil(3000) { rule.runOnIdle { !player.isPlaying } }
        rule.runOnIdle { player.seekTo(2500) }
        rule.onNodeWithTag("change-source").performClick()
        rule.waitUntil(5000) {
            rule.runOnIdle {
                player.playbackState == Player.STATE_READY &&
                    player.currentMediaItem?.localConfiguration?.uri?.toString() == second.url
            }
        }
        assertFalse(rule.runOnIdle { player.isPlaying })
        assertTrue(rule.runOnIdle { player.currentPosition >= 2000 })

        rule.onNodeWithTag("video-gestures").performTouchInput {
            doubleClick(Offset(visibleSize.width * 0.8f, visibleSize.height * 0.28f))
        }
        rule.waitUntil(3000) { rule.runOnIdle { player.isPlaying } }
    }

    @Test fun recreatedNativePlayerRestoresSavedPositionFromPreferences() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val bytes = instrumentation.context.assets.open("fixture-controls.mp4").use { it.readBytes() }
        val source = HanimeVideoSource("fixture-reopen", "https://example.invalid/fixture-reopen.mp4", 180)
        val code = "fixture-player-reopen"
        val storage = context.getSharedPreferences("hanime_positions", 0)
        val hadSavedPosition = storage.contains(code)
        val previousPosition = storage.getLong(code, 0)
        val showing = mutableStateOf(true)
        lateinit var player: ExoPlayer

        fun createPlayer() = ExoPlayer.Builder(context)
            .setMediaSourceFactory(
                DefaultMediaSourceFactory(DataSource.Factory { ByteArrayDataSource(bytes) })
            )
            .build()

        try {
            storage.edit().remove(code).commit()
            rule.setContent {
                if (showing.value) {
                    val current = remember { createPlayer().also { player = it } }
                    DisposableEffect(current) { onDispose { current.release() } }
                    HanimePlayerSurface(current, source, code)
                }
            }
            rule.waitUntil(15_000) {
                rule.runOnIdle { player.playbackState == Player.STATE_READY && player.isPlaying }
            }
            rule.runOnIdle {
                player.seekTo(2_500)
                player.pause()
            }
            rule.waitUntil(3_000) { storage.getLong(code, 0) >= 2_000 }
            val savedPosition = storage.getLong(code, 0)

            rule.runOnUiThread { showing.value = false }
            rule.waitForIdle()
            rule.runOnUiThread { showing.value = true }
            rule.waitUntil(15_000) {
                rule.runOnIdle { player.playbackState == Player.STATE_READY }
            }
            val restoredPosition = rule.runOnIdle { player.currentPosition }
            assertTrue(
                "reopened player did not restore saved progress: saved=$savedPosition, restored=$restoredPosition",
                restoredPosition >= savedPosition - 700 && restoredPosition <= savedPosition + 1_500
            )
        } finally {
            rule.runOnUiThread { showing.value = false }
            rule.waitForIdle()
            storage.edit().apply {
                if (hadSavedPosition) putLong(code, previousPosition) else remove(code)
            }.commit()
        }
    }

    @Test fun media3PlaysHlsWithAnExtensionlessUrl() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val playlist = java.io.File(context.cacheDir, "fixture-stream")
        val segment = java.io.File(context.cacheDir, "fixture0.ts")
        val ready = AtomicBoolean()
        try {
            for ((asset, file) in listOf("fixture.m3u8" to playlist, "fixture0.ts" to segment)) {
                instrumentation.context.assets.open(asset).use { input -> file.outputStream().use { input.copyTo(it) } }
            }
            val source = HanimeVideoSource("90p", android.net.Uri.fromFile(playlist).toString(), 90,
                type = "application/vnd.apple.mpegurl")
            rule.setContent {
                val player = remember {
                    ExoPlayer.Builder(context).build().apply {
                        addListener(object : Player.Listener {
                            override fun onRenderedFirstFrame() { ready.set(true) }
                        })
                    }
                }
                DisposableEffect(Unit) { onDispose { player.release() } }
                HanimePlayerSurface(player, source, "fixture-hls")
            }
            rule.waitUntil(15000) { ready.get() }
        } finally {
            playlist.delete()
            segment.delete()
        }
    }

    @Test fun mpvDecodesFixtureAndKeepsSpeedAcrossFullscreen() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val video = java.io.File.createTempFile("mpv-fixture", ".mp4", context.cacheDir)
        instrumentation.context.assets.open("fixture-controls.mp4").use { input ->
            video.outputStream().use { input.copyTo(it) }
        }
        val showing = mutableStateOf(true)
        val storage = context.getSharedPreferences("hanime_positions", 0)
        val playback = context.getSharedPreferences("playback", 0)
        val hadLoopSetting = playback.contains("repeat_one")
        val oldLoopSetting = playback.getBoolean("repeat_one", false)
        storage.edit().putLong("fixture-mpv", 500).apply()
        playback.edit().putBoolean("repeat_one", true).apply()
        try {
            rule.runOnIdle {
                rule.setContent {
                    if (showing.value) MpvPlayer(video.absolutePath, "fixture-mpv", 0.5f) {}
                }
            }
            rule.waitForIdle()
            rule.waitUntil(45000) {
                MpvEngine.playback.durationSeconds > 0.0 &&
                    MpvEngine.playback.renderedFrameEvents > 0
            }
            rule.onNodeWithTag("video-gestures").performTouchInput {
                doubleClick(Offset(visibleSize.width * 0.25f, visibleSize.height * 0.25f))
            }
            rule.waitUntil(5_000) { MpvEngine.playback.paused }
            val originalFrame = rule.onNodeWithTag("video-frame").fetchSemanticsNode().boundsInWindow
            val originalOrientation = rule.runOnIdle { rule.activity.requestedOrientation }
            rule.onNodeWithContentDescription("全屏").performClick()
            rule.onNodeWithContentDescription("退出全屏").assertIsDisplayed().performClick()
            rule.onAllNodes(isDialog()).assertCountEquals(0)
            rule.waitUntil(15_000) {
                val restored = rule.onNodeWithTag("video-frame").fetchSemanticsNode().boundsInWindow
                restored == originalFrame &&
                    rule.runOnIdle { rule.activity.requestedOrientation == originalOrientation }
            }
            rule.onNodeWithContentDescription("全屏").assertIsDisplayed()
            assertTrue("player resumed after leaving fullscreen", MpvEngine.playback.paused)
            rule.waitUntil(45_000) { MpvEngine.playback.videoWidth == 160 }
            assertEquals(0.5, MpvEngine.playback.speed, 0.01)
            assertTrue("UI stopped responding after fullscreen transition",
                rule.runOnIdle { true })
            val releaseStarted = android.os.SystemClock.elapsedRealtime()
            rule.runOnUiThread { showing.value = false }
            rule.waitForIdle()
            rule.waitUntil(5_000) { MpvEngine.owner == null }
            assertTrue("leaving the player blocked the UI",
                android.os.SystemClock.elapsedRealtime() - releaseStarted < 2_000)
            assertTrue(storage.getLong("fixture-mpv", 0) >= 500)
        } finally {
            rule.runOnUiThread { showing.value = false }
            storage.edit().remove("fixture-mpv").apply()
            if (hadLoopSetting) playback.edit().putBoolean("repeat_one", oldLoopSetting).apply()
            else playback.edit().remove("repeat_one").apply()
            video.delete()
        }
    }

    @Test fun recommendationRailOnlyAppearsWithEnoughRoom() {
        val width = mutableStateOf(900)
        rule.setContent {
            CompositionLocalProvider(LocalDensity provides Density(1f)) {
                Box(Modifier.size(width.value.dp, 700.dp)) {
                    VideoDetailLayout(listOf(HanimeVideoItem("7", "Other", "")), {}, comments = {
                        DiscussionPanel(load = {
                            app.dualdeck.hanjm.data.DiscussionPage(listOf(
                                app.dualdeck.hanjm.data.DiscussionPost("1", "Tester", "", "Test comment")
                            ), null)
                        })
                    }) {
                        Box(Modifier.fillMaxWidth().aspectRatio(16f / 9f).testTag("movie"))
                    }
                }
            }
        }
        for (size in listOf(900, 390, 720)) {
            rule.runOnIdle { width.value = size }
            val player = rule.onNodeWithTag("movie").fetchSemanticsNode().boundsInRoot
            val list = rule.onNodeWithText("相关推荐").fetchSemanticsNode().boundsInRoot
            assertTrue(if (size >= 680) list.left >= player.right else list.top >= player.bottom)
            rule.onNodeWithText("评论").performClick()
            val comment = rule.onNodeWithText("Test comment").assertIsDisplayed().fetchSemanticsNode().boundsInRoot
            assertTrue(if (size >= 680) comment.left >= player.right else comment.top >= player.bottom)
            rule.onNodeWithTag("movie").assertIsDisplayed()
            rule.onNodeWithText("相关推荐").performClick()
            rule.onNodeWithText("Test comment").assertDoesNotExist()
        }
    }

    @Test fun fullscreenRetainsPausedPosition() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val bytes = instrumentation.context.assets.open("fixture.mp4").use { it.readBytes() }
        val source = HanimeVideoSource("90p", "https://example.invalid/fixture.mp4", 90)
        val ready = AtomicBoolean()
        lateinit var player: ExoPlayer
        rule.setContent {
            player = remember {
                val factory = DataSource.Factory { ByteArrayDataSource(bytes) }
                ExoPlayer.Builder(instrumentation.targetContext)
                    .setMediaSourceFactory(DefaultMediaSourceFactory(factory)).build().apply {
                        addListener(object : Player.Listener {
                            override fun onPlaybackStateChanged(playbackState: Int) {
                                if (playbackState == Player.STATE_READY && !ready.getAndSet(true)) {
                                    pause()
                                    seekTo(700)
                                }
                            }
                        })
                    }
            }
            DisposableEffect(Unit) { onDispose { player.release() } }
            HanimePlayerSurface(player, source, "fixture-fullscreen")
        }
        rule.waitUntil(15000) { ready.get() }
        val originalFrame = rule.onNodeWithTag("video-frame").fetchSemanticsNode().boundsInWindow
        val originalOrientation = rule.runOnIdle { rule.activity.requestedOrientation }
        rule.onNodeWithContentDescription("全屏").performClick()
        rule.onNodeWithContentDescription("退出全屏").assertIsDisplayed().performClick()
        rule.onAllNodes(isDialog()).assertCountEquals(0)
        rule.onNodeWithContentDescription("全屏").assertIsDisplayed()
        rule.waitUntil(15_000) {
            rule.onNodeWithTag("video-frame").fetchSemanticsNode().boundsInWindow == originalFrame &&
                rule.runOnIdle { rule.activity.requestedOrientation == originalOrientation }
        }
        rule.runOnIdle {
            assertFalse(player.playWhenReady)
            assertEquals(700L, player.currentPosition)
        }
    }
}
