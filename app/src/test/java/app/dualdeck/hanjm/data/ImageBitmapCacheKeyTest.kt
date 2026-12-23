package app.dualdeck.hanjm.data

import io.github.jukomu.jmcomic.api.model.JmImage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

class ImageBitmapCacheKeyTest {
    private val baseImage = JmImage(
        "photo-1",
        "scramble-a",
        "page-1.jpg",
        "https://img.example/page-1.jpg",
        "token=a",
        1
    )

    @Test
    fun keyIncludesAllImageIdentityFieldsAndNormalizesWidth() {
        val expected = ImageBitmapCacheKey(
            photoId = "photo-1",
            scrambleId = "scramble-a",
            filename = "page-1.jpg",
            url = "https://img.example/page-1.jpg",
            queryParams = "token=a",
            requestedWidth = 720
        )

        assertEquals(expected, imageBitmapCacheKey(baseImage, 720))
        assertEquals(expected.copy(requestedWidth = 1), imageBitmapCacheKey(baseImage, 0))
    }

    @Test
    fun acceptsImagesWithoutQueryParameters() {
        val image = JmImage("1", "2", "00001.webp", "https://img.example/00001.webp", null, 1)
        assertEquals("", imageBitmapCacheKey(image, 720).queryParams)
    }

    @Test
    fun diskPageKeyUsesFullWireIdentityButNotDecodeWidth() {
        val expected = ImagePageCacheKey(
            photoId = "photo-1",
            scrambleId = "scramble-a",
            filename = "page-1.jpg",
            url = "https://img.example/page-1.jpg",
            queryParams = "token=a",
            sortOrder = 1
        )

        assertEquals(expected, imagePageCacheKey(baseImage))
        assertNotEquals(
            imagePageCacheKey(baseImage),
            imagePageCacheKey(
                JmImage(
                    "photo-1",
                    "scramble-a",
                    "page-1.jpg",
                    "https://img.example/page-1.jpg",
                    "token=b",
                    1
                )
            )
        )
    }

    @Test
    fun keyDiffersWhenWireOrDecodeIdentityChanges() {
        assertNotEquals(
            imageBitmapCacheKey(baseImage, 720),
            imageBitmapCacheKey(
                JmImage(
                    "photo-1",
                    "scramble-a",
                    "page-1.jpg",
                    "https://img.example/page-1.jpg",
                    "token=b",
                    1
                ),
                720
            )
        )
        assertNotEquals(
            imageBitmapCacheKey(baseImage, 720),
            imageBitmapCacheKey(
                JmImage(
                    "photo-1",
                    "scramble-b",
                    "page-1.jpg",
                    "https://img.example/page-1.jpg",
                    "token=a",
                    1
                ),
                720
            )
        )
        assertNotEquals(
            imageBitmapCacheKey(baseImage, 720),
            imageBitmapCacheKey(baseImage, 1080)
        )
    }
}
