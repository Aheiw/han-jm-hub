package app.dualdeck.hanjm.ui

import java.io.File
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class HanimeAnimeShadersTest {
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
