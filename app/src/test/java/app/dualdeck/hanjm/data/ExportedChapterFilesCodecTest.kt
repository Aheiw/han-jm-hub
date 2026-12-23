package app.dualdeck.hanjm.data

import org.junit.Assert.*
import org.junit.Test

class ExportedChapterFilesCodecTest {
    @Test
    fun exportedFileRetainsLocationAndNativeReadingCopyAcrossPersistence() {
        val original = ExportedChapterFile(
            id = "task-0", taskId = "task", uri = "content://documents/export.pdf",
            name = "Export.pdf", cbz = false, pageCount = 10, createdAt = 123L,
            sizeBytes = 456L, availability = ExportedFileAvailability.AVAILABLE,
            checkedAt = 789L, importedChapterId = "pdf-1234"
        )
        assertEquals(original, ExportedChapterFile.decode(original.encode()))
        assertEquals(original.copy(availability = ExportedFileAvailability.INACCESSIBLE,
            error = "Access expired"), ExportedChapterFile.decode(original.copy(
            availability = ExportedFileAvailability.INACCESSIBLE, error = "Access expired").encode()))
    }

    @Test
    fun exportTaskKeepsEveryVolumeUriAndOlderTaskRecordsRemainReadable() {
        val task = ChapterExportTask(
            "task", listOf(LocalChapter("123", "Comic", 2, 2, Transfer.COMPLETE)),
            true, 1, DEFAULT_CHAPTER_EXPORT_NAME_TEMPLATE, ChapterExportStatus.COMPLETE,
            1L, outputUris = listOf("content://documents/part-1.cbz", "content://documents/part-2.cbz")
        )
        assertEquals(task, ChapterExportTask.decode(task.encode()))
        val legacy = org.json.JSONObject(task.encode()).apply { remove("outputUris") }.toString()
        assertTrue(ChapterExportTask.decode(legacy).outputUris.isEmpty())
    }
}
