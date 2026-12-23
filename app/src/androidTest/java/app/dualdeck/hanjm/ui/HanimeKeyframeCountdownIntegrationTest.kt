package app.dualdeck.hanjm.ui

import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.media3.common.Player
import androidx.media3.datasource.ByteArrayDataSource
import androidx.media3.datasource.DataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.test.platform.app.InstrumentationRegistry
import app.dualdeck.hanjm.data.HanimeKeyframe
import app.dualdeck.hanjm.data.HanimeVideoSource
import org.junit.Rule
import org.junit.Test

class HanimeKeyframeCountdownIntegrationTest {
    @get:Rule val rule = createComposeRule()

    @Test
    fun countdownIsHiddenInlineAndAppearsInFullscreenForLocalKeyframe() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val bytes = instrumentation.context.assets.open("fixture-controls.mp4").use { it.readBytes() }
        val source = HanimeVideoSource("fixture", "https://example.invalid/keyframes.mp4", 180)
        val frames = mutableStateOf(listOf(HanimeKeyframe(5_000L, "mark")))
        lateinit var player: ExoPlayer

        rule.setContent {
            player = remember {
                val data = DataSource.Factory { ByteArrayDataSource(bytes) }
                ExoPlayer.Builder(instrumentation.targetContext)
                    .setMediaSourceFactory(DefaultMediaSourceFactory(data)).build()
            }
            DisposableEffect(player) { onDispose { player.release() } }
            HanimePlayerSurface(
                player = player,
                source = source,
                code = "fixture-keyframes",
                keyframes = frames.value,
                playerOptions = HanimeMpvSettings(showCountdownPrompt = true)
            )
        }
        rule.waitUntil(15_000) { rule.runOnIdle { player.playbackState == Player.STATE_READY } }
        rule.runOnIdle {
            player.pause()
            player.seekTo(1_000L)
        }
        rule.onNodeWithText("#1 mark").assertDoesNotExist()
        rule.onNodeWithContentDescription("全屏").performClick()
        rule.waitUntil(3_000) {
            rule.onAllNodes(hasText("#1 mark")).fetchSemanticsNodes().isNotEmpty()
        }
        rule.onNodeWithText("#1 mark").assertIsDisplayed()
        rule.onNodeWithText("5").assertIsDisplayed()
    }
}
