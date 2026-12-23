/*
 * Adapted from Han1meViewer AnimeShaders.kt and MpvKernel.setSuperResolution,
 * Apache-2.0, revision b7c893b3397bfb8bec6f9bfe401bfb8bb09aab3e.
 * Shader assets are copied unchanged from that revision and retain bloc97's MIT license.
 */
package app.dualdeck.hanjm.ui

import android.content.Context
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.StandardCopyOption

internal enum class HanimeAnime4kMode(val preferenceValue: Int, val label: String) {
    OFF(0, "关闭"),
    PERFORMANCE(1, "性能优先"),
    QUALITY(2, "质量优先");

    companion object {
        fun fromPreference(value: Int): HanimeAnime4kMode =
            entries.firstOrNull { it.preferenceValue == value } ?: OFF
    }
}

internal object HanimeAnimeShaders {
    private const val DIRECTORY = "shaders"

    fun files(mode: HanimeAnime4kMode): List<String> = when (mode) {
        HanimeAnime4kMode.OFF -> emptyList()
        HanimeAnime4kMode.PERFORMANCE -> listOf(
            "Anime4K_Clamp_Highlights.glsl",
            "Anime4K_Restore_CNN_M.glsl",
            "Anime4K_Restore_CNN_S.glsl",
            "Anime4K_Upscale_CNN_x2_M.glsl",
            "Anime4K_AutoDownscalePre_x2.glsl",
            "Anime4K_AutoDownscalePre_x4.glsl",
            "Anime4K_Upscale_CNN_x2_S.glsl"
        )
        HanimeAnime4kMode.QUALITY -> listOf(
            "Anime4K_Clamp_Highlights.glsl",
            "Anime4K_Restore_CNN_VL.glsl",
            "Anime4K_Upscale_CNN_x2_VL.glsl",
            "Anime4K_AutoDownscalePre_x2.glsl",
            "Anime4K_AutoDownscalePre_x4.glsl",
            "Anime4K_Upscale_CNN_x2_M.glsl"
        )
    }

    fun command(mode: HanimeAnime4kMode, directory: File): Array<String> =
        if (mode == HanimeAnime4kMode.OFF) clearCommand() else arrayOf(
            "change-list",
            "glsl-shaders",
            "set",
            files(mode).joinToString(":") { File(directory, it).absolutePath }
        )

    fun clearCommand(): Array<String> = arrayOf("change-list", "glsl-shaders", "clr", "")

    fun prepare(context: Context, mode: HanimeAnime4kMode): Array<String> {
        if (mode == HanimeAnime4kMode.OFF) return clearCommand()
        val directory = File(context.filesDir, DIRECTORY)
        if (!directory.isDirectory && !directory.mkdirs()) {
            throw IOException("Cannot create shader directory")
        }
        for (filename in files(mode)) {
            context.assets.open("$DIRECTORY/$filename").use { input ->
                copyShaderFile(File(directory, filename), input)
            }
        }
        return command(mode, directory)
    }

    internal fun copyShaderFile(target: File, input: InputStream) {
        val temporary = File.createTempFile(target.name, ".tmp", target.parentFile)
        try {
            temporary.outputStream().use { output -> input.copyTo(output) }
            try {
                Files.move(temporary.toPath(), target.toPath(),
                    StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
            } catch (_: AtomicMoveNotSupportedException) {
                Files.move(temporary.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING)
            }
        } finally {
            temporary.delete()
        }
    }
}
