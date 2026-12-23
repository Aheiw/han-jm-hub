package app.dualdeck.hanjm.ui

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.net.Uri
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class HanimeAvatarCropTest {
    @get:Rule val rule = createComposeRule()

    @Test fun cropWritesSquareJpegAtUpstreamQuality() {
        val context = androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().targetContext
        val fixtureBytes = avatarFixture()
        val fixture = decodeAvatar(context, Uri.EMPTY) {
            ByteArrayInputStream(fixtureBytes)
        }
        var result: ByteArray? = null
        rule.setContent {
            MaterialTheme {
                HanimeAvatarCrop(
                    avatarFixtureUri(),
                    onDismiss = {},
                    onCropped = { result = it },
                    initialImage = fixture
                )
            }
        }
        rule.onNodeWithText("裁剪头像").assertIsDisplayed()
        var decodeFailureVisible = false
        rule.waitUntil(5_000) {
            decodeFailureVisible = rule.onAllNodesWithText("无法读取这张图片")
                .fetchSemanticsNodes().isNotEmpty()
            decodeFailureVisible || runCatching {
                rule.onNodeWithTag("hanime-avatar-crop-confirm").assertIsEnabled()
            }.isSuccess
        }
        assertTrue("avatar fixture should decode before crop", !decodeFailureVisible)
        rule.onNodeWithTag("hanime-avatar-crop-confirm").assertIsEnabled().performClick()
        rule.waitUntil(5_000) { result != null }
        val bytes = checkNotNull(result)
        assertTrue(bytes.size > 4)
        assertEquals(0xff, bytes[0].toInt() and 0xff)
        assertEquals(0xd8, bytes[1].toInt() and 0xff)
        val decoded = BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
        assertNotNull(decoded)
        assertEquals(decoded.width, decoded.height)
        decoded.recycle()
    }

    @Test fun cancelDoesNotReturnImageBytes() {
        val context = androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().targetContext
        val fixtureBytes = avatarFixture()
        val fixture = decodeAvatar(context, Uri.EMPTY) {
            ByteArrayInputStream(fixtureBytes)
        }
        var dismissed = false
        var result: ByteArray? = null
        rule.setContent {
            MaterialTheme {
                HanimeAvatarCrop(
                    avatarFixtureUri(),
                    onDismiss = { dismissed = true },
                    onCropped = { result = it },
                    initialImage = fixture
                )
            }
        }
        rule.waitUntil(5_000) {
            rule.onAllNodesWithTag("hanime-avatar-crop-cancel").fetchSemanticsNodes().isNotEmpty()
        }
        rule.onNodeWithText("裁剪头像").assertIsDisplayed()
        rule.onNodeWithTag("hanime-avatar-crop-cancel").performClick()
        rule.runOnIdle {
            assertTrue(dismissed)
            assertEquals(null, result)
        }
    }

    @Test fun veryLargeSourceIsSampledBeforeBitmapDecode() {
        val sample = avatarDecodeSampleSize(24_000, 18_000)
        assertTrue(sample >= 8)
        assertTrue(24_000 / sample <= 4096)
        assertTrue(18_000 / sample <= 4096)
        assertTrue((24_000L / sample) * (18_000L / sample) <= 12_000_000L)
    }

    private fun avatarFixtureUri() = Uri.EMPTY

    private fun avatarFixture(): ByteArray {
        val bitmap = Bitmap.createBitmap(800, 800, Bitmap.Config.ARGB_8888)
        try {
            Canvas(bitmap).drawColor(Color.CYAN)
            return ByteArrayOutputStream().use { output ->
                check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, output))
                output.toByteArray()
            }
        } finally {
            bitmap.recycle()
        }
    }
}
