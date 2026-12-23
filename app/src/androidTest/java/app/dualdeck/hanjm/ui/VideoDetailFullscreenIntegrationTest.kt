package app.dualdeck.hanjm.ui

import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.os.Build
import android.os.ParcelFileDescriptor
import android.view.KeyEvent
import androidx.activity.compose.setContent
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.media3.common.Player
import androidx.media3.datasource.ByteArrayDataSource
import androidx.media3.datasource.DataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import app.dualdeck.hanjm.MainActivity
import app.dualdeck.hanjm.data.ComicSearchPage
import app.dualdeck.hanjm.data.DiscussionPage
import app.dualdeck.hanjm.data.DiscussionPost
import app.dualdeck.hanjm.data.HanimeVideoItem
import app.dualdeck.hanjm.data.HanimeVideoSource
import app.dualdeck.hanjm.data.RepositoryDebugFixtures
import java.io.File
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.abs
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

// Production detail components in MainActivity, with synthetic media rather than site playback.
class VideoDetailFullscreenIntegrationTest {
    @get:Rule val compose = createEmptyComposeRule()
    private val instrumentation get() = InstrumentationRegistry.getInstrumentation()

    @Test
    fun media3SyntheticDetailRestoresBothSelectedSideTabsAfterFullscreen() =
        checkSyntheticDetail(useMpv = false)

    @Test
    fun mpvSyntheticDetailRestoresBothSelectedSideTabsAfterFullscreen() =
        checkSyntheticDetail(useMpv = true)

    private fun checkSyntheticDetail(useMpv: Boolean) {
        val context = instrumentation.targetContext
        val bytes = instrumentation.context.assets.open("fixture-controls.mp4").use { it.readBytes() }
        val video = File.createTempFile("detail-synthetic-", ".mp4", context.cacheDir)
        video.outputStream().use { it.write(bytes) }
        val code = "fixture-detail-${UUID.randomUUID()}"
        val positions = context.getSharedPreferences("hanime_positions", 0)
        val isolation = ActivityIsolation(context)
        val display = TabletDisplay()
        val rendered = AtomicBoolean()
        lateinit var player: ExoPlayer
        isolation.install()
        try {
            display.install()
            ActivityScenario.launch<MainActivity>(
                Intent(context, MainActivity::class.java)
            ).use { scenario ->
                lateinit var activity: MainActivity
                var previousOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
                scenario.onActivity {
                    activity = it
                    previousOrientation = it.requestedOrientation
                    it.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
                    it.setContent {
                        WideSyntheticDetail(it) {
                            if (useMpv) {
                                MpvPlayer(
                                    video.absolutePath,
                                    code,
                                    1f,
                                    playerOptions = HanimeMpvSettings(),
                                    fallback = {}
                                )
                            } else {
                                val current = remember {
                                    ExoPlayer.Builder(context)
                                        .setMediaSourceFactory(
                                            DefaultMediaSourceFactory(
                                                DataSource.Factory { ByteArrayDataSource(bytes) }
                                            )
                                        )
                                        .build().apply {
                                            addListener(object : Player.Listener {
                                                override fun onRenderedFirstFrame() {
                                                    rendered.set(true)
                                                }
                                            })
                                            player = this
                                        }
                                }
                                DisposableEffect(current) { onDispose { current.release() } }
                                HanimePlayerSurface(
                                    current,
                                    HanimeVideoSource(
                                        "Synthetic",
                                        "https://example.invalid/synthetic-detail.mp4",
                                        180
                                    ),
                                    code,
                                    playerOptions = HanimeMpvSettings()
                                )
                            }
                        }
                    }
                }
                try {
                    compose.waitForIdle()
                    compose.waitUntil(15_000) {
                        compose.runOnIdle {
                            val configuration = activity.resources.configuration
                            configuration.orientation == Configuration.ORIENTATION_PORTRAIT &&
                                configuration.smallestScreenWidthDp >= 1_000 &&
                                configuration.screenWidthDp >= 1_000 &&
                                abs(activity.resources.displayMetrics.density - 1f) < 0.01f
                        }
                    }
                    compose.waitUntil(if (useMpv) 45_000 else 15_000) {
                        if (useMpv) {
                            MpvEngine.owner != null &&
                                MpvEngine.playback.mediaPath == video.absolutePath &&
                                MpvEngine.playback.durationSeconds > 0.0 &&
                                MpvEngine.playback.renderedFrameEvents > 0 &&
                                MpvEngine.playback.videoWidth == 160 &&
                                MpvEngine.playback.videoHeight == 90
                        } else {
                            rendered.get() &&
                                compose.runOnIdle { player.playbackState == Player.STATE_READY }
                        }
                    }
                    if (useMpv) {
                        compose.onNodeWithTag("video-gestures").performTouchInput {
                            doubleClick(Offset(visibleSize.width * 0.25f, visibleSize.height * 0.25f))
                        }
                        try {
                            compose.waitUntil(5_000) { MpvEngine.playback.paused }
                        } catch (error: Throwable) {
                            throw AssertionError(
                                "MPV did not pause after the detail gesture; playback=${MpvEngine.playback}; " +
                                    fullscreenDiagnostics(activity),
                                error
                            )
                        }
                    } else {
                        compose.runOnIdle {
                            player.pause()
                            player.seekTo(1_200)
                        }
                        compose.waitUntil(5_000) {
                            compose.runOnIdle {
                                !player.isPlaying && player.playbackState == Player.STATE_READY
                            }
                        }
                    }
                    compose.waitUntil(10_000) {
                        activity.resources.configuration.orientation == Configuration.ORIENTATION_PORTRAIT
                    }
                    for ((index, selectedTab) in listOf("评论", "相关推荐").withIndex()) {
                        compose.onNodeWithText(selectedTab).performClick()
                        val payload = if (index == 0) SYNTHETIC_COMMENT else SYNTHETIC_RECOMMENDATION
                        compose.waitUntil(5_000) {
                            compose.onAllNodesWithText(payload).fetchSemanticsNodes().isNotEmpty()
                        }
                        compose.onNodeWithText(selectedTab).assertIsSelected()
                        val original = detailBounds(payload)
                        assertRightRail(original)
                        val orientation = compose.runOnIdle { activity.requestedOrientation }
                        val expectOrientationChange = compose.runOnIdle {
                            Build.VERSION.SDK_INT < 36 ||
                                activity.applicationInfo.targetSdkVersion < 36 ||
                                activity.resources.configuration.smallestScreenWidthDp < 600
                        }
                        val position = if (useMpv) {
                            (MpvEngine.playback.positionSeconds * 1_000).toLong()
                        } else compose.runOnIdle { player.currentPosition }

                        compose.onNodeWithContentDescription("全屏").assertIsDisplayed().performClick()
                        try {
                            compose.waitUntil(15_000) {
                                runCatching {
                                    compose.onNodeWithContentDescription("退出全屏").assertIsDisplayed()
                                    true
                                }.getOrDefault(false)
                            }
                        } catch (error: Throwable) {
                            throw AssertionError(
                                "Fullscreen control was not displayed; ${fullscreenDiagnostics(activity)}",
                                error
                            )
                        }
                        compose.onAllNodes(isDialog()).assertCountEquals(1)
                        if (expectOrientationChange) {
                            try {
                                compose.waitUntil(10_000) {
                                    compose.runOnIdle {
                                        activity.requestedOrientation ==
                                            ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
                                    }
                                }
                            } catch (error: Throwable) {
                                throw AssertionError(
                                    "Fullscreen did not request landscape; " +
                                        fullscreenDiagnostics(activity),
                                    error
                                )
                            }
                            try {
                                compose.waitUntil(30_000) {
                                    compose.runOnIdle {
                                        activity.resources.configuration.orientation ==
                                            Configuration.ORIENTATION_LANDSCAPE
                                    }
                                }
                            } catch (error: Throwable) {
                                throw AssertionError(
                                    "Activity did not rotate to landscape after the request; " +
                                        fullscreenDiagnostics(activity),
                                    error
                                )
                            }
                        }
                        if (index == 0) {
                            compose.onNodeWithContentDescription("退出全屏").performClick()
                        } else {
                            instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
                        }
                        compose.waitUntil(15_000) {
                            runCatching {
                                compose.onAllNodes(isDialog()).fetchSemanticsNodes().isEmpty() &&
                                    original.approximatelyEquals(detailBounds(payload))
                            }.getOrDefault(false)
                        }
                        if (expectOrientationChange) {
                            compose.waitUntil(15_000) {
                                compose.runOnIdle {
                                    activity.requestedOrientation == orientation &&
                                        activity.resources.configuration.orientation ==
                                        Configuration.ORIENTATION_PORTRAIT
                                }
                            }
                        }
                        compose.onNodeWithText(selectedTab).assertIsSelected()
                        compose.onNodeWithContentDescription("全屏").assertIsDisplayed()
                        val restored = detailBounds(payload)
                        assertRightRail(restored)
                        assertTrue("The detail layout moved after fullscreen: $original -> $restored",
                            original.approximatelyEquals(restored))
                        if (useMpv) {
                            compose.waitUntil(45_000) {
                                MpvEngine.playback.videoWidth == 160 &&
                                    MpvEngine.playback.renderedFrameEvents > 0 &&
                                    MpvEngine.playback.paused
                            }
                            assertTrue("MPV resumed after fullscreen", MpvEngine.playback.paused)
                            val restoredPosition = (MpvEngine.playback.positionSeconds * 1_000).toLong()
                            assertTrue("MPV lost paused progress: $position -> $restoredPosition",
                                abs(position - restoredPosition) <= 750L)
                        } else {
                            compose.runOnIdle {
                                assertFalse("Media3 resumed after fullscreen", player.playWhenReady)
                                assertEquals(position, player.currentPosition)
                            }
                        }
                    }
                } finally {
                    scenario.onActivity {
                        it.setContent {}
                        it.requestedOrientation = previousOrientation
                    }
                    compose.waitForIdle()
                }
            }
        } finally {
            try {
                isolation.close()
                positions.edit().remove(code).commit()
                video.delete()
            } finally {
                display.close()
            }
        }
    }

    @Composable
    private fun WideSyntheticDetail(activity: MainActivity, player: @Composable () -> Unit) {
        MaterialTheme {
            activity.VideoHost {
                VideoDetailLayout(
                    listOf(HanimeVideoItem("fixture-recommendation", SYNTHETIC_RECOMMENDATION, "")),
                    {},
                    comments = {
                        DiscussionPanel(load = {
                            DiscussionPage(
                                listOf(DiscussionPost("fixture-comment", "Synthetic author", "", SYNTHETIC_COMMENT)),
                                null
                            )
                        })
                    }
                ) {
                    player()
                    Text("Synthetic video detail", Modifier.testTag("synthetic-detail-title"))
                }
            }
        }
    }

    private fun detailBounds(payload: String) = DetailBounds(
        compose.onNodeWithTag("video-frame").fetchSemanticsNode().boundsInWindow,
        compose.onNodeWithTag("synthetic-detail-title").assertIsDisplayed().fetchSemanticsNode().boundsInWindow,
        compose.onNodeWithText("相关推荐").assertIsDisplayed().fetchSemanticsNode().boundsInWindow,
        compose.onNodeWithText("评论").assertIsDisplayed().fetchSemanticsNode().boundsInWindow,
        compose.onNodeWithText(payload).assertIsDisplayed().fetchSemanticsNode().boundsInWindow
    )

    private fun assertRightRail(bounds: DetailBounds) {
        assertTrue("Recommendations are no longer to the right of the video", bounds.recommendation.left >= bounds.player.right - 1f)
        assertTrue("Comments are no longer to the right of the video", bounds.comment.left >= bounds.player.right - 1f)
        assertTrue("Selected panel content is no longer in the side rail", bounds.payload.left >= bounds.player.right - 1f)
        assertTrue("Detail text overlaps the video", bounds.title.top >= bounds.player.bottom - 1f)
    }

    private fun fullscreenDiagnostics(activity: MainActivity): String {
        fun snapshot(read: () -> String) = runCatching(read).getOrElse {
            "${it.javaClass.simpleName}: ${it.message}"
        }
        val exitNodes = snapshot {
            compose.onAllNodesWithContentDescription("退出全屏").fetchSemanticsNodes()
                .joinToString { "id=${it.id}, bounds=${it.boundsInWindow}" }
        }
        val dialogs = snapshot { compose.onAllNodes(isDialog()).printToString() }
        val roots = snapshot { compose.onAllNodes(isRoot()).printToString() }
        val configuration = snapshot {
            compose.runOnIdle {
                val config = activity.resources.configuration
                "requested=${activity.requestedOrientation}, actual=${config.orientation}, " +
                    "dp=${config.screenWidthDp}x${config.screenHeightDp}, " +
                    "smallest=${config.smallestScreenWidthDp}, " +
                    "density=${activity.resources.displayMetrics.density}, " +
                    "mpv=${MpvEngine.playback.videoWidth}x${MpvEngine.playback.videoHeight}"
            }
        }
        return "configuration=$configuration; exitNodes=[$exitNodes]; dialogs=$dialogs; roots=$roots"
    }

    private inner class TabletDisplay : AutoCloseable {
        private val previousSize = readOverride(
            "wm size",
            Regex("""(?m)^Physical size:\s*\d+x\d+\s*$"""),
            Regex("""(?m)^Override size:\s*(\d+x\d+)\s*$""")
        )
        private val previousDensity = readOverride(
            "wm density",
            Regex("""(?m)^Physical density:\s*\d+\s*$"""),
            Regex("""(?m)^Override density:\s*(\d+)\s*$""")
        )
        private var changed = false

        fun install() {
            // Use an actual tablet window so Dialog and the detail share system density.
            changed = true
            shell("wm size 1600x1200")
            shell("wm density 160")
        }

        override fun close() {
            if (!changed) return
            try {
                shell("wm size ${previousSize ?: "reset"}")
            } finally {
                shell("wm density ${previousDensity ?: "reset"}")
            }
        }

        private fun readOverride(command: String, physical: Regex, overridePattern: Regex): String? {
            val output = shell(command)
            check(physical.containsMatchIn(output)) { "Cannot record display before test: $command: $output" }
            return overridePattern.find(output)?.groupValues?.get(1)
        }

        private fun shell(command: String): String =
            ParcelFileDescriptor.AutoCloseInputStream(
                instrumentation.uiAutomation.executeShellCommand(command)
            ).bufferedReader().use { it.readText() }
    }

    private data class DetailBounds(
        val player: Rect,
        val title: Rect,
        val recommendation: Rect,
        val comment: Rect,
        val payload: Rect
    ) {
        fun approximatelyEquals(other: DetailBounds): Boolean =
            listOf(player to other.player, title to other.title, recommendation to other.recommendation,
                comment to other.comment, payload to other.payload).all { (before, after) ->
                abs(before.left - after.left) <= 2f && abs(before.top - after.top) <= 2f &&
                    abs(before.right - after.right) <= 2f && abs(before.bottom - after.bottom) <= 2f
            }
    }

    private class ActivityIsolation(context: Context) {
        private val preferences = context.getSharedPreferences("dual_deck_preferences", 0)
        private val playback = context.getSharedPreferences("playback", 0)
        private val previousAdult = preferences.booleanOrNull("adult_acknowledged")
        private val previousLoop = playback.booleanOrNull("repeat_one")
        private val previousClient = RepositoryDebugFixtures.hanimeClient
        private val previousSearch = RepositoryDebugFixtures.comicSearch
        private val previousTags = RepositoryDebugFixtures.comicHotTags
        private val client = OkHttpClient.Builder().addInterceptor { chain ->
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1)
                .code(200).message("Synthetic fixture").body("<html></html>".toResponseBody()).build()
        }.build()

        fun install() {
            preferences.edit().putBoolean("adult_acknowledged", true).commit()
            playback.edit().putBoolean("repeat_one", true).commit()
            RepositoryDebugFixtures.hanimeClient = client
            RepositoryDebugFixtures.comicSearch = { _, page, _ -> ComicSearchPage(emptyList(), page, 1) }
            RepositoryDebugFixtures.comicHotTags = { emptyList() }
        }

        fun close() {
            RepositoryDebugFixtures.hanimeClient = previousClient
            RepositoryDebugFixtures.comicSearch = previousSearch
            RepositoryDebugFixtures.comicHotTags = previousTags
            preferences.restoreBoolean("adult_acknowledged", previousAdult)
            playback.restoreBoolean("repeat_one", previousLoop)
            client.connectionPool.evictAll()
            client.dispatcher.executorService.shutdown()
        }

        private fun SharedPreferences.booleanOrNull(key: String) =
            if (contains(key)) getBoolean(key, false) else null

        private fun SharedPreferences.restoreBoolean(key: String, previous: Boolean?) {
            edit().apply {
                if (previous == null) remove(key) else putBoolean(key, previous)
            }.commit()
        }
    }

    private companion object {
        const val SYNTHETIC_COMMENT = "Synthetic fixture comment"
        const val SYNTHETIC_RECOMMENDATION = "Synthetic fixture recommendation"
    }
}
