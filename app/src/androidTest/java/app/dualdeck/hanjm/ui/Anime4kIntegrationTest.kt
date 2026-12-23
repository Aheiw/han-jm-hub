package app.dualdeck.hanjm.ui

import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.click
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class Anime4kIntegrationTest {
    @get:Rule val rule = createComposeRule()

    @Test
    fun everyReferencedShaderIsBundledAndCopiedWithItsLicense() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        assertArrayEquals(
            HanimeAnimeShaders.clearCommand(),
            HanimeAnimeShaders.prepare(context, HanimeAnime4kMode.OFF)
        )
        for (mode in listOf(HanimeAnime4kMode.PERFORMANCE, HanimeAnime4kMode.QUALITY)) {
            val command = HanimeAnimeShaders.prepare(context, mode)
            for (path in command.last().split(":")) {
                val file = File(path)
                assertTrue("$path was not copied", file.isFile && file.length() > 0L)
                val text = file.readText()
                assertTrue("shader hooks missing from $path", text.contains("//!HOOK"))
                val original = context.assets.open("shaders/${file.name}").use { it.readBytes() }
                assertArrayEquals("shader bytes changed: $path", original, file.readBytes())
            }
        }
        val license = context.assets.open("Anime4K-MIT.txt").use { it.readBytes() }
            .toString(Charsets.UTF_8)
        assertTrue(license.contains("Copyright (c) 2019-2021 bloc97"))
        assertTrue(license.contains("Permission is hereby granted"))
    }

    @Test
    fun mpvMenuAppliesBothUpstreamModesClearsAndPersistsSelection() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val preferences = context.getSharedPreferences("playback", 0)
        val oldMode = preferences.getInt(KEY_MPV_ANIME4K_MODE, 0)
        val hadMode = preferences.contains(KEY_MPV_ANIME4K_MODE)
        val video = File.createTempFile("anime4k-fixture", ".mp4", context.cacheDir)
        instrumentation.context.assets.open("fixture-controls.mp4").use { input ->
            video.outputStream().use { input.copyTo(it) }
        }
        val showing = mutableStateOf(true)
        try {
            writeHanimeAnime4kMode(context, HanimeAnime4kMode.OFF)
            rule.setContent {
                if (showing.value) {
                    MpvPlayer(video.absolutePath, "fixture-anime4k", 0.5f) {}
                }
            }
            rule.waitUntil(15_000) { MpvEngine.playback.positionSeconds >= 0.1 }
            rule.onNodeWithContentDescription("暂停 MPV").performClick()
            for (mode in listOf(HanimeAnime4kMode.PERFORMANCE, HanimeAnime4kMode.QUALITY)) {
                rule.onNodeWithContentDescription("画质增强").performClick()
                rule.onNodeWithText(mode.label).performClick()
                rule.waitUntil(10_000) {
                    val active = MpvEngine.playback.shaderFiles
                    HanimeAnimeShaders.files(mode).all { name -> active.any { it.endsWith("/$name") } }
                }
                assertEquals(mode, readHanimeMpvSettings(context).anime4kMode)
                val positionBeforePlayback = MpvEngine.playback.positionSeconds
                rule.onNodeWithContentDescription("播放 MPV").performClick()
                rule.waitUntil(20_000) {
                    !MpvEngine.playback.paused &&
                        kotlin.math.abs(
                            MpvEngine.playback.positionSeconds - positionBeforePlayback
                        ) > 0.1
                }
                assertTrue(
                    "renderer never advanced the playback position",
                    kotlin.math.abs(MpvEngine.playback.positionSeconds - positionBeforePlayback) > 0.1
                )
                // The player intentionally auto-hides its controls after a
                // few seconds. Reveal them only when they are actually hidden.
                val pause = rule.onAllNodesWithContentDescription("暂停 MPV")
                if (pause.fetchSemanticsNodes().isEmpty()) {
                    rule.onNodeWithTag("video-gestures").performTouchInput { click(center) }
                    rule.waitUntil(2_000) {
                        pause.fetchSemanticsNodes().isNotEmpty() ||
                            rule.onAllNodesWithContentDescription("播放 MPV")
                                .fetchSemanticsNodes().isNotEmpty()
                    }
                }
                if (pause.fetchSemanticsNodes().isEmpty()) {
                    // The short fixture can reach EOF while the renderer
                    // assertion is polling. Restart once, then verify the
                    // normal playing -> paused transition.
                    val play = rule.onAllNodesWithContentDescription("播放 MPV")
                    play[0].performClick()
                    rule.waitUntil(5_000) {
                        !MpvEngine.playback.paused && !MpvEngine.playback.ended
                    }
                    rule.onAllNodesWithContentDescription("暂停 MPV")[0].performClick()
                } else {
                    pause[0].performClick()
                }
            }
            rule.onNodeWithContentDescription("画质增强").performClick()
            rule.onNodeWithText(HanimeAnime4kMode.OFF.label).performClick()
            rule.waitUntil(10_000) { MpvEngine.playback.shaderFiles.isEmpty() }
            assertEquals(HanimeAnime4kMode.OFF, readHanimeMpvSettings(context).anime4kMode)
            rule.runOnUiThread { showing.value = false }
        } finally {
            rule.runOnUiThread { showing.value = false }
            if (hadMode) preferences.edit().putInt(KEY_MPV_ANIME4K_MODE, oldMode).apply()
            else preferences.edit().remove(KEY_MPV_ANIME4K_MODE).apply()
            context.getSharedPreferences("hanime_positions", 0).edit().remove("fixture-anime4k").apply()
            video.delete()
        }
    }
}
