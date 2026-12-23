package app.dualdeck.hanjm.data

import org.junit.Assert.assertEquals
import org.junit.Test

class ChapterExportTemplateTest {
    @Test
    fun rendersUpstreamTemplateVariablesFromSavedChapterMetadata() {
        val chapter = chapter(
            id = "1001",
            order = 2,
            title = "Series",
            authors = listOf("Author One", "Author Two"),
            tags = listOf("Action", "Drama")
        )

        assertEquals(
            "Series|album-7|1001|第2话|Chapter 2|2|12|Author One|Author One、Author Two|Action、Drama",
            renderChapterExportNameTemplate(
                "{title}|{id}|{chapterId}|{chapterName}|{chapterTitle}|{index}|{pageCount}|{author}|{authors}|{tags}",
                listOf(chapter)
            )
        )
    }

    @Test
    fun mergedTemplateUsesContiguousChapterRangeAndCombinedPageCount() {
        val chapters = listOf(
            chapter("1001", 1, pages = 4),
            chapter("1002", 2, pages = 7),
            chapter("1003", 3, pages = 5)
        )

        assertEquals("Series 第1-3话 16", renderChapterExportNameTemplate(
            "{title} {chapterRange} {pageCount}",
            chapters
        ))
    }

    @Test
    fun chapterRangeKeepsUnknownAndDuplicateOrdersAsIndividualLabels() {
        val chapters = listOf(
            chapter("1001", 1),
            chapter("1002", 0, chapterTitle = "Extra"),
            chapter("1003", 2),
            chapter("1004", 2, chapterTitle = "Bonus"),
            chapter("1005", 4)
        )

        assertEquals("第1话+Extra+Chapter 2+Bonus+第4话", exportChapterRange(chapters))
    }

    @Test
    fun conditionalTagTokensMatchOrAndAndExpressions() {
        val chapter = chapter("1001", 1, tags = listOf("Action", "Drama"))

        assertEquals(
            "matched=Action;both=Action、Drama;missing=",
            renderChapterExportNameTemplate(
                "matched={tag=Action|Comedy};both={tag=Action&Drama};missing={tag=Missing}",
                listOf(chapter)
            )
        )
        assertEquals(
            "",
            renderChapterExportNameTemplate("{tag=Action&Drama|Comedy}", listOf(chapter))
        )
    }

    @Test
    fun exportNamesAreSanitizedAndKeepSplitSuffixAndFormatExtension() {
        val chapter = chapter("1001", 1, title = "Bad/Name")
        val export = ChapterExport(listOf(chapter), cbz = true, pagesPerPart = 1, nameTemplate = "{title}.cbz")

        assertEquals("Bad_Name-001.cbz", export.name(0))
        assertEquals("Bad_Name-002.cbz", export.name(1))
    }

    @Test
    fun emptyOrInvalidNamesFallBackToTheChapterId() {
        assertEquals("1001", sanitizeChapterExportBaseName(" /<>.pdf ", "1001"))
    }

    private fun chapter(
        id: String,
        order: Int,
        title: String = "Series",
        chapterTitle: String = "Chapter $order",
        pages: Int = 12,
        authors: List<String> = emptyList(),
        tags: List<String> = emptyList()
    ) = LocalChapter(
        id = id,
        title = "$title · $chapterTitle",
        total = pages,
        state = Transfer.COMPLETE,
        albumId = "album-7",
        albumTitle = title,
        chapterTitle = chapterTitle,
        sortOrder = order,
        authors = authors,
        tags = tags
    )
}
