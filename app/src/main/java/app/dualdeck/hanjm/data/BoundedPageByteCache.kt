package app.dualdeck.hanjm.data

import java.io.File
import java.io.IOException
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest

internal data class PageByteCacheStats(
    val usedBytes: Long,
    val maxBytes: Long
)

internal class BoundedPageByteCache(
    private val directory: File,
    private val maxBytes: Long = DEFAULT_MAX_BYTES
) {
    private val lock = Any()
    private var accessTick = System.currentTimeMillis()
    private var generation = 0L

    init {
        require(maxBytes >= 0)
        directory.listFiles().orEmpty()
            .filter { it.isFile && it.extension == "tmp" }
            .forEach(File::delete)
        accessTick = maxOf(accessTick, cacheFiles().maxOfOrNull(File::lastModified) ?: 0L)
        evict()
    }

    fun get(key: String): ByteArray? = synchronized(lock) {
        val file = fileFor(key)
        if (!file.isFile) return@synchronized null
        if (file.length() <= 0L || file.length() > maxBytes) {
            file.delete()
            return@synchronized null
        }

        try {
            file.readBytes().also { touch(file) }
        } catch (_: IOException) {
            file.delete()
            null
        }
    }

    fun generation(): Long = synchronized(lock) { generation }

    fun put(key: String, bytes: ByteArray, expectedGeneration: Long = generation()) = synchronized(lock) {
        if (expectedGeneration != generation || maxBytes == 0L ||
            bytes.isEmpty() || bytes.size.toLong() > maxBytes) {
            return@synchronized
        }
        if (!directory.exists() && !directory.mkdirs()) return@synchronized

        val target = fileFor(key)
        val temporary = File(directory, "${target.name}.${System.nanoTime()}.tmp")
        try {
            temporary.writeBytes(bytes)
            try {
                Files.move(
                    temporary.toPath(),
                    target.toPath(),
                    StandardCopyOption.ATOMIC_MOVE,
                    StandardCopyOption.REPLACE_EXISTING
                )
            } catch (_: AtomicMoveNotSupportedException) {
                Files.move(temporary.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING)
            }
            touch(target)
            evict()
        } catch (_: IOException) {
            temporary.delete()
        }
    }

    fun stats(): PageByteCacheStats = synchronized(lock) {
        PageByteCacheStats(
            usedBytes = cacheFiles().sumOf(File::length),
            maxBytes = maxBytes
        )
    }

    fun clear() = synchronized(lock) {
        generation++
        directory.listFiles().orEmpty()
            .filter { it.isFile && (it.extension == "page" || it.extension == "tmp") }
            .forEach(File::delete)
    }

    fun removeIfUnchanged(key: String, bytes: ByteArray, expectedGeneration: Long) = synchronized(lock) {
        if (expectedGeneration != generation) return@synchronized
        val file = fileFor(key)
        try {
            if (file.isFile && file.readBytes().contentEquals(bytes)) file.delete()
        } catch (_: IOException) {
            file.delete()
        }
    }

    private fun evict() {
        var remaining = cacheFiles().sumOf(File::length)
        if (remaining <= maxBytes) return

        cacheFiles()
            .sortedWith(compareBy<File> { it.lastModified() }.thenBy { it.name })
            .forEach { file ->
                val size = file.length()
                if (remaining > maxBytes && file.delete()) {
                    remaining -= size
                }
            }
    }

    private fun cacheFiles(): List<File> =
        directory.listFiles().orEmpty().filter { it.isFile && it.extension == "page" }

    private fun fileFor(key: String): File = File(directory, "${digest(key)}.page")

    private fun touch(file: File) {
        accessTick = maxOf(System.currentTimeMillis(), accessTick + 1L)
        file.setLastModified(accessTick)
    }

    private fun digest(key: String): String {
        val bytes = MessageDigest.getInstance("SHA-256").digest(key.toByteArray(Charsets.UTF_8))
        return bytes.joinToString("") { "%02x".format(it) }
    }

    companion object {
        const val DEFAULT_MAX_BYTES = 256L * 1024L * 1024L
    }
}
