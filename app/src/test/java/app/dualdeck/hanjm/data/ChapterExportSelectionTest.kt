package app.dualdeck.hanjm.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class ChapterExportSelectionTest {
    @Test
    fun sortsSelectedChaptersBySourceOrder() {
        val later = LocalChapter(
            "102",
            "作品 · 第二章",
            total = 3,
            state = Transfer.COMPLETE,
            albumId = "album-1",
            albumTitle = "作品",
            chapterTitle = "第二章",
            sortOrder = 2
        )
        val first = LocalChapter(
            "101",
            "作品 · 第一章",
            total = 2,
            state = Transfer.COMPLETE,
            albumId = "album-1",
            albumTitle = "作品",
            chapterTitle = "第一章",
            sortOrder = 1
        )

        assertEquals(listOf(first, later), normalizeChapterExportSelection(listOf(later, first)))
    }

    @Test
    fun mergedSelectionRequiresOneKnownAlbum() {
        val first = chapter("101", "album-1", 1)
        val otherAlbum = chapter("202", "album-2", 2)
        val unknownAlbum = chapter("103", "", 0)

        assertThrows(IllegalArgumentException::class.java) {
            normalizeChapterExportSelection(listOf(first, otherAlbum))
        }
        assertThrows(IllegalArgumentException::class.java) {
            normalizeChapterExportSelection(listOf(unknownAlbum, first))
        }
    }

    @Test
    fun followsUpstreamByKeepingUnknownOrdersInTheirSelectedPositions() {
        val later = chapter("104", "album-1", 4)
        val special = chapter("105", "album-1", 0)
        val first = chapter("101", "album-1", 1)
        val negative = chapter("106", "album-1", -1)
        val duplicate = chapter("107", "album-1", 1)

        assertEquals(
            listOf(first, special, duplicate, negative, later),
            normalizeChapterExportSelection(listOf(later, special, first, negative, duplicate))
        )
    }

    @Test
    fun rejectsDuplicateOrIncompleteSelections() {
        val first = chapter("101", "album-1", 1)
        assertThrows(IllegalArgumentException::class.java) {
            normalizeChapterExportSelection(listOf(first, first))
        }
        assertThrows(IllegalArgumentException::class.java) {
            normalizeChapterExportSelection(listOf(first.copy(state = Transfer.ACTIVE)))
        }
        assertThrows(IllegalArgumentException::class.java) {
            normalizeChapterExportSelection(listOf(first.copy(total = 0)))
        }
    }

    @Test
    fun singleChapterExportUsesDefaultTemplateWithAndWithoutAlbumMetadata() {
        val chapter = LocalChapter("101", "Standalone", total = 2, state = Transfer.COMPLETE)

        assertEquals(listOf(chapter), normalizeChapterExportSelection(listOf(chapter)))
        assertEquals("Standalone_101 101.pdf", ChapterExport(chapter, false, 0).name())
        assertEquals("Album_album-1 第1话.cbz", ChapterExport(
            chapter.copy(
                title = "Album · Chapter 1",
                albumId = "album-1",
                albumTitle = "Album",
                chapterTitle = "Chapter 1",
                sortOrder = 1
            ), true, 0
        ).name())
    }

    private fun chapter(id: String, albumId: String, sortOrder: Int) = LocalChapter(
        id = id,
        title = "Album · Chapter $sortOrder",
        total = 1,
        state = Transfer.COMPLETE,
        albumId = albumId,
        albumTitle = "Album",
        chapterTitle = "Chapter $sortOrder",
        sortOrder = sortOrder
    )
}
