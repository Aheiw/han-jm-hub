package app.dualdeck.hanjm.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class VideoDownloadFilesTest {
    @Test
    fun detectsSegmentedStreamsWithoutConfusingMp4() {
        assertTrue(isSegmentedVideo("application/x-mpegURL", "https://media.test/master"))
        assertTrue(isSegmentedVideo(null, "https://media.test/master.m3u8?token=abc"))
        assertTrue(isSegmentedVideo("application/dash+xml", "https://media.test/manifest"))
        assertFalse(isSegmentedVideo("video/mp4", "https://media.test/video.mp4?token=abc"))
    }

    @Test
    fun namesOrdinaryVideoFilesWithSafeCharactersAndMediaExtension() {
        assertEquals(
            "Sample__Title_1080P.mp4",
            videoDownloadFileName("Sample:/Title", "1080P", "video/mp4")
        )
        assertEquals(
            "Title.webm",
            videoDownloadFileName("Title", "", "video/webm")
        )
    }

    @Test
    fun recognizesTemporaryFilesWithProviderAddedExtension() {
        assertTrue(isVideoDownloadTemporaryFile("Title.mp4.part", "Title.mp4"))
        assertTrue(isVideoDownloadTemporaryFile("Title.mp4.part.mp4", "Title.mp4"))
        assertFalse(isVideoDownloadTemporaryFile("Title.mp4", "Title.mp4"))
        assertFalse(isVideoDownloadTemporaryFile("Title.mp4.particular", "Title.mp4"))
        assertFalse(isVideoDownloadTemporaryFile("Another.mp4.part", "Title.mp4"))
    }

    @Test
    fun repeatedSaveUsesANewNameInsteadOfReplacingExistingFiles() {
        assertEquals("Title.mp4", availableVideoDownloadFileName("Title.mp4", emptySet()))
        assertEquals(
            "Title (3).mp4",
            availableVideoDownloadFileName("Title.mp4", setOf("Title.mp4", "TITLE (2).MP4"))
        )
        assertEquals("Title (2)", availableVideoDownloadFileName("Title", setOf("Title")))
    }

    @Test
    fun directoryPermissionOwnershipExcludesPreviouslyGrantedAccess() {
        val read = 1
        val write = 2
        assertEquals(write, videoDirectoryOwnedPermissionFlags(0, read, read or write))
        assertEquals(0, videoDirectoryOwnedPermissionFlags(0, read or write, read or write))
        assertEquals(read or write, videoDirectoryOwnedPermissionFlags(read, read, read or write))
    }

    @Test
    fun clearingDirectoryReleasesOnlyItsOwnedAccess() {
        assertEquals(2, videoDirectoryPermissionReleaseFlags(2, 3, false, false))
        assertEquals(0, videoDirectoryPermissionReleaseFlags(0, 3, false, false))
        assertEquals(1, videoDirectoryPermissionReleaseFlags(3, 1, false, false))
    }

    @Test
    fun selectedDirectoryAndUnfinishedSavesKeepTheirAccessUntilNoLongerNeeded() {
        assertEquals(0, videoDirectoryPermissionReleaseFlags(3, 3, true, false))
        assertEquals(0, videoDirectoryPermissionReleaseFlags(3, 3, false, true))
        assertEquals(3, videoDirectoryPermissionReleaseFlags(3, 3, false, false))
    }
}
