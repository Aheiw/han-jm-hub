package app.dualdeck.hanjm.ui

import java.io.File
import java.io.IOException
import java.io.InputStream
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class HanimeAnimeShadersTest {
    @get:Rule val temporary = TemporaryFolder()

    @Test
    fun failedCopyDoesNotTruncateAnInstalledShader() {
        val directory = temporary.newFolder()
        val target = File(directory, "shader.glsl").apply { writeText("original shader") }
        val broken = object : InputStream() {
            private var reads = 0
            override fun read(): Int {
                if (reads++ < 3) return 'x'.code
                throw IOException("Simulated storage failure")
            }
        }
        assertThrows(IOException::class.java) {
            HanimeAnimeShaders.copyShaderFile(target, broken)
        }
        assertEquals("original shader", target.readText())
        assertEquals(listOf("shader.glsl"), directory.list()!!.toList())
    }

    @Test
    fun successfulCopyReplacesTheWholeShaderWithoutTemporaryFiles() {
        val directory = temporary.newFolder()
        val target = File(directory, "shader.glsl").apply { writeText("previous shader") }
        "updated shader".byteInputStream().use { HanimeAnimeShaders.copyShaderFile(target, it) }
        assertEquals("updated shader", target.readText())
        assertEquals(listOf("shader.glsl"), directory.list()!!.toList())
    }

    @Test
    fun defaultsOffAndRejectsUnknownStoredModes() {
        assertEquals(HanimeAnime4kMode.OFF, HanimeMpvSettings().anime4kMode)
        assertEquals(HanimeAnime4kMode.OFF, HanimeAnime4kMode.fromPreference(-1))
        assertEquals(HanimeAnime4kMode.OFF, HanimeAnime4kMode.fromPreference(9))
        for (mode in HanimeAnime4kMode.entries) {
            assertEquals(mode, HanimeAnime4kMode.fromPreference(mode.preferenceValue))
        }
    }

    @Test
    fun preservesUpstreamPerformanceShaderOrder() {
        assertEquals(
            listOf(
                "Anime4K_Clamp_Highlights.glsl",
                "Anime4K_Restore_CNN_M.glsl",
                "Anime4K_Restore_CNN_S.glsl",
                "Anime4K_Upscale_CNN_x2_M.glsl",
                "Anime4K_AutoDownscalePre_x2.glsl",
                "Anime4K_AutoDownscalePre_x4.glsl",
                "Anime4K_Upscale_CNN_x2_S.glsl"
            ),
            HanimeAnimeShaders.files(HanimeAnime4kMode.PERFORMANCE)
        )
    }

    @Test
    fun preservesUpstreamQualityShaderOrder() {
        assertEquals(
            listOf(
                "Anime4K_Clamp_Highlights.glsl",
                "Anime4K_Restore_CNN_VL.glsl",
                "Anime4K_Upscale_CNN_x2_VL.glsl",
                "Anime4K_AutoDownscalePre_x2.glsl",
                "Anime4K_AutoDownscalePre_x4.glsl",
                "Anime4K_Upscale_CNN_x2_M.glsl"
            ),
            HanimeAnimeShaders.files(HanimeAnime4kMode.QUALITY)
        )
    }

    @Test
    fun buildsUpstreamMpvSetAndClearCommandsWithoutRestartingTheEngine() {
        val directory = File("shaders").absoluteFile
        assertArrayEquals(
            arrayOf("change-list", "glsl-shaders", "clr", ""),
            HanimeAnimeShaders.command(HanimeAnime4kMode.OFF, directory)
        )
        val command = HanimeAnimeShaders.command(HanimeAnime4kMode.PERFORMANCE, directory)
        assertEquals(listOf("change-list", "glsl-shaders", "set"), command.take(3))
        assertEquals(
            HanimeAnimeShaders.files(HanimeAnime4kMode.PERFORMANCE)
                .joinToString(":") { File(directory, it).absolutePath },
            command.last()
        )
        assertFalse(hanimeMpvOptionValues(HanimeMpvSettings()).containsKey("glsl-shaders"))
    }
}
