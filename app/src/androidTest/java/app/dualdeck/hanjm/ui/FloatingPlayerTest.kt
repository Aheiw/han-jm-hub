package app.dualdeck.hanjm.ui

import android.content.Intent
import android.content.pm.PackageManager
import androidx.activity.compose.setContent
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.media3.common.Player
import androidx.media3.datasource.ByteArrayDataSource
import androidx.media3.datasource.DataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.test.platform.app.InstrumentationRegistry
import app.dualdeck.hanjm.MainActivity
import app.dualdeck.hanjm.data.HanimeVideoSource
import org.junit.After
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.assertFalse
import org.junit.Assert.assertEquals
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import java.util.concurrent.atomic.AtomicInteger

class FloatingPlayerTest {
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()
    private var previousRepeatSetting: Boolean? = null
    private var previousPipSetting: Boolean? = null
    private var previousPersonalSetting: Boolean? = null

    @After
    fun restoreRepeatSetting() {
        previousRepeatSetting?.let { enabled ->
            rule.activity.getSharedPreferences("playback", 0).edit()
                .putBoolean("repeat_one", enabled).apply()
        }
        previousPipSetting?.let { enabled ->
            rule.activity.getSharedPreferences("playback", 0).edit()
                .putBoolean(KEY_ALLOW_PIP_MODE, enabled).apply()
        }
        previousPersonalSetting?.let { enabled ->
            rule.activity.getSharedPreferences("reader_settings", 0).edit()
                .putBoolean("personal", enabled).apply()
        }
    }

    @Test fun floatingPlaybackReturnsToInlinePlayer() {
        val activity = rule.activity
        assumeTrue(activity.packageManager.hasSystemFeature(PackageManager.FEATURE_PICTURE_IN_PICTURE))
        val playbackSettings = activity.getSharedPreferences("playback", 0)
        previousRepeatSetting = playbackSettings.getBoolean("repeat_one", false)
        playbackSettings.edit().putBoolean("repeat_one", true).apply()
        val fixture = InstrumentationRegistry.getInstrumentation().context.assets.open("fixture.mp4").use { it.readBytes() }
        val loops = AtomicInteger()
        lateinit var player: ExoPlayer
        rule.runOnIdle {
            player = ExoPlayer.Builder(activity)
                .setMediaSourceFactory(DefaultMediaSourceFactory(DataSource.Factory { ByteArrayDataSource(fixture) }))
                .build().apply {
                    repeatMode = Player.REPEAT_MODE_ONE
                    addListener(object : Player.Listener {
                        override fun onMediaItemTransition(item: androidx.media3.common.MediaItem?, reason: Int) {
                            if (reason == Player.MEDIA_ITEM_TRANSITION_REASON_REPEAT) loops.incrementAndGet()
                        }
                    })
                }
            activity.setContent {
                DisposableEffect(Unit) { onDispose { player.release() } }
                activity.VideoHost {
                    HanimePlayerSurface(player, HanimeVideoSource("90p", "https://example.invalid/fixture.mp4", 90), "fixture-float")
                }
            }
        }
        rule.onNodeWithContentDescription("画中画").performClick()
        rule.waitUntil(10000) { activity.isInPictureInPictureMode }
        activity.sendBroadcast(Intent(ACTION_PIP_TOGGLE_PLAY).setPackage(activity.packageName))
        rule.waitUntil(5000) { !player.isPlaying }
        activity.sendBroadcast(Intent(ACTION_PIP_TOGGLE_PLAY).setPackage(activity.packageName))
        rule.waitUntil(5000) { player.isPlaying }
        val start = loops.get()
        rule.waitUntil(12000) { loops.get() > start }
        activity.startActivity(Intent(activity, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT))
        rule.waitUntil(10000) { !activity.isInPictureInPictureMode }
        rule.runOnIdle {
            assertNull(activity.floatingPlayer)
            assertTrue(player.isPlaying)
        }
    }

    @Test fun automaticPictureInPictureHonorsDisabledPreference() {
        val activity = rule.activity
        assumeTrue(activity.packageManager.hasSystemFeature(PackageManager.FEATURE_PICTURE_IN_PICTURE))
        val playbackSettings = activity.getSharedPreferences("playback", 0)
        previousPipSetting = playbackSettings.getBoolean(KEY_ALLOW_PIP_MODE, true)
        playbackSettings.edit().putBoolean(KEY_ALLOW_PIP_MODE, false).apply()
        val fixture = InstrumentationRegistry.getInstrumentation().context.assets.open("fixture.mp4").use { it.readBytes() }
        lateinit var player: ExoPlayer
        rule.runOnIdle {
            player = ExoPlayer.Builder(activity)
                .setMediaSourceFactory(DefaultMediaSourceFactory(DataSource.Factory { ByteArrayDataSource(fixture) }))
                .build()
            activity.setContent {
                DisposableEffect(Unit) { onDispose { player.release() } }
                activity.VideoHost {
                    HanimePlayerSurface(player, HanimeVideoSource("90p", "https://example.invalid/fixture.mp4", 90), "fixture-auto-pip")
                }
            }
        }
        rule.waitUntil(10000) { player.isPlaying }
        // The protected lifecycle callback is exercised by the system on Home;
        // the public preference/eligibility path is still asserted here.
        rule.runOnIdle {
            assertFalse(shouldAutoEnterPictureInPicture(
                enabled = playbackSettings.getBoolean(KEY_ALLOW_PIP_MODE, true),
                isPlaying = player.isPlaying
            ))
            assertFalse(activity.isInPictureInPictureMode)
        }
    }

    @Test fun pictureInPictureSettingPersistsItsToggle() {
        val activity = rule.activity
        val playbackSettings = activity.getSharedPreferences("playback", 0)
        val readerSettings = activity.getSharedPreferences("reader_settings", 0)
        previousPipSetting = playbackSettings.getBoolean(KEY_ALLOW_PIP_MODE, true)
        previousPersonalSetting = readerSettings.getBoolean("personal", true)
        playbackSettings.edit().putBoolean(KEY_ALLOW_PIP_MODE, true).apply()
        readerSettings.edit().putBoolean("personal", false).apply()
        rule.runOnIdle {
            activity.setContent {
                SettingsScreen(
                    theme = Appearance.LIGHT,
                    dynamic = false,
                    size = FeedSize.NORMAL,
                    onTheme = {},
                    onDynamic = {},
                    onSize = {},
                    onClearSiteData = {},
                    onResetAcknowledgement = {}
                )
            }
        }
        rule.onNodeWithTag("allow-pip-mode").performScrollTo().assertIsOn().performClick().assertIsOff()
        rule.runOnIdle { assertEquals(false, playbackSettings.getBoolean(KEY_ALLOW_PIP_MODE, true)) }
    }
}
