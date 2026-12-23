package app.dualdeck.hanjm.data

import io.github.jukomu.jmcomic.api.model.JmImage
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.nio.file.Files
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class ReaderChapterManifestTest {
    private val images = listOf(
        JmImage("123", "scramble-1", "001.webp", "https://img.invalid/001.webp", "token=a", 1),
        JmImage("123", "scramble-2", "002.webp", "https://img.invalid/002.webp", null, 2)
    )

    @Test
    fun persistentManifestRestoresFullImageIdentityWithoutANetworkRequest() {
        val root = Files.createTempDirectory("jm-reader-manifest").toFile()
        try {
            BoundedPageByteCache(root, ReaderChapterManifest.MAX_BYTES)
                .put("123", ReaderChapterManifest.encode("123", images))

            val reopened = BoundedPageByteCache(root, ReaderChapterManifest.MAX_BYTES)
            val restored = ReaderChapterManifest.decode("123", checkNotNull(reopened.get("123")))

            assertEquals(images.map(::imagePageCacheKey), restored?.map(::imagePageCacheKey))
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun rejectsWrongChapterTruncatedManifestAndTrailingData() {
        val bytes = ReaderChapterManifest.encode("123", images)
        assertNull(ReaderChapterManifest.decode("456", bytes))
        assertNull(ReaderChapterManifest.decode("123", bytes.copyOf(bytes.size - 1)))
        assertNull(ReaderChapterManifest.decode("123", bytes + byteArrayOf(1)))
        assertNull(ReaderChapterManifest.decode("123", byteArrayOf()))
    }

    @Test
    fun pageStorageKeysCannotCollideThroughSeparatorsInIdentityFields() {
        val first = ImagePageCacheKey("a, scrambleId=b", "c", "d", "e", "f", 1)
        val second = ImagePageCacheKey("a", "b, scrambleId=c", "d", "e", "f", 1)
        assertNotEquals(first.storageKey(), second.storageKey())
    }

    @Test
    fun manifestCarriesFetchTimeAndExpiresAfterSixHours() {
        val bytes = ReaderChapterManifest.encode("123", images, fetchedAtMs = 1_000L)
        val entry = checkNotNull(ReaderChapterManifest.decodeEntry("123", bytes))

        assertTrue(entry.isFresh(1_000L))
        assertTrue(entry.isFresh(1_000L + ReaderChapterManifest.FRESH_FOR_MS - 1L))
        assertFalse(entry.isFresh(1_000L + ReaderChapterManifest.FRESH_FOR_MS))
        assertEquals(images.map(::imagePageCacheKey), entry.images.map(::imagePageCacheKey))
    }

    @Test
    fun versionOneManifestRemainsReadableButIsNotFresh() {
        val bytes = ByteArrayOutputStream().also { output ->
            DataOutputStream(output).use { data ->
                data.writeInt(1)
                data.writeUTF("123")
                data.writeInt(images.size)
                images.forEach { image ->
                    data.writeUTF(image.photoId())
                    data.writeUTF(image.scrambleId())
                    data.writeUTF(image.filename())
                    data.writeUTF(image.url())
                    data.writeUTF(image.queryParams().orEmpty())
                    data.writeInt(image.sortOrder())
                }
            }
        }.toByteArray()

        val entry = checkNotNull(ReaderChapterManifest.decodeEntry("123", bytes))
        assertNull(entry.fetchedAtMs)
        assertFalse(entry.isFresh(System.currentTimeMillis()))
        assertEquals(images.map(::imagePageCacheKey), entry.images.map(::imagePageCacheKey))
    }

    @Test
    fun staleManifestIsShownImmediatelyAndNetworkFailureFallsBackToIt() = runBlocking {
        val root = Files.createTempDirectory("jm-reader-manifest-stale").toFile()
        try {
            val storage = BoundedPageByteCache(root, ReaderChapterManifest.MAX_BYTES)
            storage.put("123", ReaderChapterManifest.encode("123", images, fetchedAtMs = 1L))
            val shown = mutableListOf<List<JmImage>>()
            val cache = ReaderChapterImageCache(
                storage,
                nowMs = { 1L + ReaderChapterManifest.FRESH_FOR_MS }
            )

            val result = cache.images(
                chapterId = "123",
                onCachedImages = { shown += it },
                fetchImages = {
                    assertEquals(1, shown.size)
                    error("offline")
                }
            )

            assertEquals(1, shown.size)
            assertEquals(images.map(::imagePageCacheKey), shown.single().map(::imagePageCacheKey))
            assertEquals(images.map(::imagePageCacheKey), result.map(::imagePageCacheKey))
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun freshManifestDoesNotCallNetworkOrExtendItsExpiry() = runBlocking {
        val root = Files.createTempDirectory("jm-reader-manifest-fresh").toFile()
        try {
            val storage = BoundedPageByteCache(root, ReaderChapterManifest.MAX_BYTES)
            storage.put("123", ReaderChapterManifest.encode("123", images, fetchedAtMs = 1_000L))
            var calls = 0
            val now = 1_000L + ReaderChapterManifest.FRESH_FOR_MS / 2
            val cache = ReaderChapterImageCache(storage, nowMs = { now })

            val result = cache.images("123") {
                calls++
                emptyList()
            }
            val entry = ReaderChapterManifest.decodeEntry("123", checkNotNull(storage.get("123")))

            assertEquals(0, calls)
            assertEquals(images.map(::imagePageCacheKey), result.map(::imagePageCacheKey))
            assertEquals(1_000L, entry?.fetchedAtMs)
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun staleManifestRefreshReplacesItWhenTheNetworkSucceeds() = runBlocking {
        val root = Files.createTempDirectory("jm-reader-manifest-stale-replace").toFile()
        try {
            val storage = BoundedPageByteCache(root, ReaderChapterManifest.MAX_BYTES)
            storage.put("123", ReaderChapterManifest.encode("123", images, fetchedAtMs = 0L))
            val replacement = images.map {
                JmImage(
                    it.photoId(),
                    it.scrambleId(),
                    "new-${it.filename()}",
                    it.url(),
                    it.queryParams(),
                    it.sortOrder()
                )
            }
            val cache = ReaderChapterImageCache(
                storage,
                nowMs = { 1L + ReaderChapterManifest.FRESH_FOR_MS + 10L }
            )

            val result = cache.images("123") { replacement }
            val persisted = ReaderChapterManifest.decodeEntry("123", checkNotNull(storage.get("123")))

            assertEquals(replacement.map(::imagePageCacheKey), result.map(::imagePageCacheKey))
            assertEquals(replacement.map(::imagePageCacheKey), persisted?.images?.map(::imagePageCacheKey))
            assertEquals(1L + ReaderChapterManifest.FRESH_FOR_MS + 10L, persisted?.fetchedAtMs)
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun forceRefreshBypassesFreshManifestAndPersistsTheNewImages() = runBlocking {
        val root = Files.createTempDirectory("jm-reader-manifest-refresh").toFile()
        try {
            val storage = BoundedPageByteCache(root, ReaderChapterManifest.MAX_BYTES)
            storage.put("123", ReaderChapterManifest.encode("123", images, fetchedAtMs = 10L))
            val replacement = images.map {
                JmImage(
                    it.photoId(),
                    it.scrambleId(),
                    "new-${it.filename()}",
                    it.url(),
                    it.queryParams(),
                    it.sortOrder()
                )
            }
            var calls = 0
            val cache = ReaderChapterImageCache(storage, nowMs = { 10L })

            val result = cache.images("123", forceRefresh = true, fetchImages = {
                calls++
                replacement
            })

            assertEquals(1, calls)
            assertEquals(replacement.map(::imagePageCacheKey), result.map(::imagePageCacheKey))
            val persisted = ReaderChapterManifest.decodeEntry("123", checkNotNull(storage.get("123")))
            assertEquals(replacement.map(::imagePageCacheKey), persisted?.images?.map(::imagePageCacheKey))
            assertSame(replacement, result)
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun failedForcedRefreshKeepsFreshManifestAvailable() = runBlocking {
        val root = Files.createTempDirectory("jm-reader-manifest-force-fallback").toFile()
        try {
            val storage = BoundedPageByteCache(root, ReaderChapterManifest.MAX_BYTES)
            storage.put("123", ReaderChapterManifest.encode("123", images, fetchedAtMs = 10L))
            val cache = ReaderChapterImageCache(storage, nowMs = { 10L })
            var shown: List<JmImage>? = null

            val result = cache.images(
                "123",
                forceRefresh = true,
                onCachedImages = { shown = it },
                fetchImages = { error("offline") }
            )

            assertEquals(images.map(::imagePageCacheKey), shown?.map(::imagePageCacheKey))
            assertEquals(images.map(::imagePageCacheKey), result.map(::imagePageCacheKey))
        } finally {
            root.deleteRecursively()
        }
    }
}
