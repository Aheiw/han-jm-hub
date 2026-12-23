package app.dualdeck.hanjm.data

import java.io.File
import java.nio.file.Files
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BoundedPageByteCacheTest {
    @Test
    fun cacheSurvivesRecreationAndClearOnlyRemovesCacheFiles() {
        val root = Files.createTempDirectory("jm-page-cache").toFile()
        try {
            val cacheDirectory = File(root, "reader-cache")
            val downloadedChapter = File(root, "chapters/123/0.page")
            downloadedChapter.parentFile?.mkdirs()
            downloadedChapter.writeBytes(byteArrayOf(9, 8, 7))

            BoundedPageByteCache(cacheDirectory, 32).put("page-key", byteArrayOf(1, 2, 3, 4))
            val reopened = BoundedPageByteCache(cacheDirectory, 32)

            assertArrayEquals(byteArrayOf(1, 2, 3, 4), reopened.get("page-key"))
            reopened.clear()

            assertNull(reopened.get("page-key"))
            assertArrayEquals(byteArrayOf(9, 8, 7), downloadedChapter.readBytes())
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun evictsLeastRecentlyUsedPagesToStayWithinCapacity() {
        val root = Files.createTempDirectory("jm-page-cache-lru").toFile()
        try {
            val cache = BoundedPageByteCache(root, 6)
            cache.put("first", byteArrayOf(1, 1, 1))
            cache.put("second", byteArrayOf(2, 2, 2))
            cache.get("first")
            cache.put("third", byteArrayOf(3, 3, 3))

            assertArrayEquals(byteArrayOf(1, 1, 1), cache.get("first"))
            assertNull(cache.get("second"))
            assertArrayEquals(byteArrayOf(3, 3, 3), cache.get("third"))
            assertEquals(6L, cache.stats().usedBytes)
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun oversizedPagesAreNotPersisted() {
        val root = Files.createTempDirectory("jm-page-cache-limit").toFile()
        try {
            val cache = BoundedPageByteCache(root, 2)
            cache.put("too-large", byteArrayOf(1, 2, 3))

            assertNull(cache.get("too-large"))
            assertEquals(0L, cache.stats().usedBytes)
            assertFalse(root.listFiles().orEmpty().any { it.extension == "page" })
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun clearRejectsPendingWritesButAllowsNewLoads() {
        val root = Files.createTempDirectory("jm-page-cache-clear").toFile()
        try {
            val cache = BoundedPageByteCache(root, 32)
            val pendingGeneration = cache.generation()
            cache.clear()
            cache.put("stale", byteArrayOf(1), pendingGeneration)

            assertNull(cache.get("stale"))
            cache.put("fresh", byteArrayOf(2), cache.generation())
            assertArrayEquals(byteArrayOf(2), cache.get("fresh"))
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun recreatingCacheEnforcesReducedLimitAndRemovesAbandonedWrites() {
        val root = Files.createTempDirectory("jm-page-cache-reopen").toFile()
        try {
            val cache = BoundedPageByteCache(root, 6)
            cache.put("old", byteArrayOf(1, 1, 1))
            cache.put("new", byteArrayOf(2, 2, 2))
            val abandoned = File(root, "abandoned.tmp").apply { writeBytes(byteArrayOf(3)) }

            val reopened = BoundedPageByteCache(root, 3)

            assertNull(reopened.get("old"))
            assertArrayEquals(byteArrayOf(2, 2, 2), reopened.get("new"))
            assertEquals(3L, reopened.stats().usedBytes)
            assertFalse(abandoned.exists())
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun corruptReaderCannotDeleteAReplacementFromAnotherRequest() {
        val root = Files.createTempDirectory("jm-page-cache-replacement").toFile()
        try {
            val cache = BoundedPageByteCache(root, 32)
            val generation = cache.generation()
            val corrupt = byteArrayOf(1)
            val replacement = byteArrayOf(2)
            cache.put("page", corrupt)
            cache.put("page", replacement)
            cache.removeIfUnchanged("page", corrupt, generation)
            assertArrayEquals(replacement, cache.get("page"))

            cache.removeIfUnchanged("page", replacement, generation)
            assertNull(cache.get("page"))
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun zeroLengthFilesAreDiscarded() {
        val root = Files.createTempDirectory("jm-page-cache-empty").toFile()
        try {
            val cache = BoundedPageByteCache(root, 32)
            cache.put("page", byteArrayOf(1))
            val file = root.listFiles().orEmpty().single()
            file.writeBytes(byteArrayOf())

            assertNull(cache.get("page"))
            assertFalse(file.exists())
        } finally {
            root.deleteRecursively()
        }
    }
}
