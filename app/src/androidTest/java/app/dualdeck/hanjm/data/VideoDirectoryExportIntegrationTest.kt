package app.dualdeck.hanjm.data

import android.app.Activity
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.provider.DocumentsContract
import androidx.documentfile.provider.DocumentFile
import androidx.media3.datasource.ByteArrayDataSource
import androidx.media3.datasource.DataSource
import androidx.media3.exoplayer.offline.Download
import androidx.media3.exoplayer.offline.DownloadRequest
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.junit.Assert.*
import org.junit.Test
import java.io.IOException
import java.util.UUID
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

class VideoDirectoryExportIntegrationTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private val fixture get() = instrumentation.context.assets.open("fixture.mp4").use { it.readBytes() }

    @Test
    fun writesTheSelectedTreeThenRenamesOnlyAfterAllBytesAreWritten() = runBlocking {
        withTree { tree, session ->
            val bytes = fixture
            val download = completed(session, bytes.size)
            val destination = VideoFileSave(tree.toString(), "Fixture_90p.mp4", "video/mp4")
            val saved = saveCachedVideoToDirectory(
                context, DataSource.Factory { ByteArrayDataSource(bytes) }, download, destination
            )
            assertEquals("content", saved.scheme)
            val appFolder = checkNotNull(DocumentFile.fromTreeUri(context, tree)?.findFile("Hanjm"))
            assertTrue(checkNotNull(appFolder.findFile(".nomedia")).isFile)
            val folder = checkNotNull(appFolder.findFile(download.request.id))
            val file = checkNotNull(folder.findFile(destination.fileName))
            assertEquals(file.uri, saved)
            assertEquals(listOf(destination.fileName), folder.listFiles().map { it.name })
            assertArrayEquals(bytes, context.contentResolver.openInputStream(saved)!!.use { it.readBytes() })

            val partId = "Hanjm/$session/${destination.fileName}.part"
            val finalId = partId.removeSuffix(".part")
            val operations = trace(tree, session)
            val create = operations.indexOf("create:$partId")
            val open = operations.indexOf("open:$partId:wt")
            val rename = operations.indexOf("rename:$partId->$finalId:${bytes.size}")
            assertTrue("Temporary file was not created", create >= 0)
            assertTrue("Temporary file was not opened after creation", open > create)
            assertTrue("Final name was published before the complete write", rename > open)
        }
    }

    @Test
    fun repeatedSavePreservesTheExistingVideoAndReturnsTheNewDocument() = runBlocking {
        withTree { tree, session ->
            val bytes = fixture
            val download = completed(session, bytes.size)
            val destination = VideoFileSave(tree.toString(), "Fixture.mp4", "video/mp4")
            val source = DataSource.Factory { ByteArrayDataSource(bytes) }
            val first = saveCachedVideoToDirectory(context, source, download, destination)
            val originalBytes = byteArrayOf(1, 4, 9, 16)
            context.contentResolver.openOutputStream(first, "wt")!!.use { it.write(originalBytes) }

            val second = saveCachedVideoToDirectory(context, source, download, destination)
            assertNotEquals(first, second)
            assertEquals("Fixture (2).mp4", DocumentFile.fromSingleUri(context, second)?.name)
            assertArrayEquals(
                originalBytes,
                context.contentResolver.openInputStream(first)!!.use { it.readBytes() }
            )
            assertArrayEquals(bytes, context.contentResolver.openInputStream(second)!!.use { it.readBytes() })
            assertFalse(trace(tree, session).any { it.startsWith("delete:") && it.endsWith("/Fixture.mp4") })
        }
    }

    @Test
    fun rejectedRenamePreservesAnExistingVideo() = runBlocking {
        withTree(rejectRename = true) { tree, session ->
            val bytes = fixture
            val download = completed(session, bytes.size)
            val destination = VideoFileSave(tree.toString(), "Fixture.mp4", "video/mp4")
            val root = checkNotNull(DocumentFile.fromTreeUri(context, tree))
            val folder = checkNotNull(root.findFile("Hanjm")?.findFile(download.request.id))
            val original = checkNotNull(folder.createFile(destination.mime, destination.fileName))
            val originalBytes = byteArrayOf(2, 3, 5, 7, 11)
            context.contentResolver.openOutputStream(original.uri, "wt")!!.use { it.write(originalBytes) }

            assertTrue(runCatching {
                saveCachedVideoToDirectory(
                    context, DataSource.Factory { ByteArrayDataSource(bytes) }, download, destination
                )
            }.isFailure)
            assertEquals(listOf(destination.fileName), folder.listFiles().map { it.name })
            assertArrayEquals(
                originalBytes,
                context.contentResolver.openInputStream(original.uri)!!.use { it.readBytes() }
            )
            assertFalse(trace(tree, session).any { it.startsWith("delete:") && it.endsWith("/Fixture.mp4") })
        }
    }

    @Test
    fun rejectedRenameRemovesTheTemporaryFile() = runBlocking {
        withTree(rejectRename = true) { tree, session ->
            val bytes = fixture
            val download = completed(session, bytes.size)
            val destination = VideoFileSave(tree.toString(), "Fixture.mp4", "video/mp4")
            val result = runCatching {
                saveCachedVideoToDirectory(
                    context, DataSource.Factory { ByteArrayDataSource(bytes) }, download, destination
                )
            }
            assertTrue("Synthetic rename rejection must fail the save", result.isFailure)
            assertEmptyVideoFolder(tree, download)
            val partId = "Hanjm/$session/${destination.fileName}.part"
            val operations = trace(tree, session)
            assertTrue(operations.contains("rename-attempt:$partId:${destination.fileName}:${bytes.size}"))
            assertTrue(operations.contains("delete:$partId"))
            assertFalse(operations.any { it.startsWith("rename:") })
        }
    }

    @Test
    fun interruptedCopyRemovesTheTemporaryFileWithoutPublishingAFinalName() = runBlocking {
        withTree { tree, session ->
            val bytes = fixture
            val download = completed(session, bytes.size)
            val destination = VideoFileSave(tree.toString(), "Fixture.mp4", "video/mp4")
            val source = DataSource.Factory {
                val delegate = ByteArrayDataSource(bytes)
                object : DataSource by delegate {
                    private var reads = 0
                    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
                        if (reads++ > 0) throw IOException("Synthetic interrupted copy")
                        return delegate.read(buffer, offset, minOf(length, bytes.size / 2))
                    }
                }
            }
            assertTrue(runCatching {
                saveCachedVideoToDirectory(context, source, download, destination)
            }.isFailure)
            assertEmptyVideoFolder(tree, download)
            val operations = trace(tree, session)
            val partId = "Hanjm/$session/${destination.fileName}.part"
            assertTrue(operations.contains("delete:$partId"))
            assertFalse(operations.any { it.startsWith("rename-attempt:") })
        }
    }

    @Test
    fun cancellingTheCoroutineRemovesItsTemporaryFile() = runBlocking {
        withTree { tree, session ->
            val bytes = fixture
            val download = completed(session, bytes.size)
            val destination = VideoFileSave(tree.toString(), "Fixture.mp4", "video/mp4")
            val reading = CountDownLatch(1)
            val resumeRead = CountDownLatch(1)
            val source = DataSource.Factory {
                val delegate = ByteArrayDataSource(bytes)
                object : DataSource by delegate {
                    private var reads = 0
                    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
                        if (reads++ > 0) {
                            reading.countDown()
                            check(resumeRead.await(10, TimeUnit.SECONDS))
                        }
                        return delegate.read(buffer, offset, minOf(length, bytes.size / 2))
                    }
                }
            }
            val job = launch(Dispatchers.Default) {
                saveCachedVideoToDirectory(context, source, download, destination)
            }
            try {
                assertTrue(withContext(Dispatchers.IO) { reading.await(10, TimeUnit.SECONDS) })
                job.cancel()
            } finally {
                resumeRead.countDown()
                job.join()
            }
            assertTrue(job.isCancelled)
            assertEmptyVideoFolder(tree, download)
            val operations = trace(tree, session)
            assertTrue(operations.contains("delete:Hanjm/$session/${destination.fileName}.part"))
            assertFalse(operations.any { it.startsWith("rename-attempt:") })
        }
    }

    @Test
    fun clearingSelectionReleasesOnlyItsNewlyPersistedPermissions() = runBlocking {
        withDirectorySettingsRestored {
            withTree { tree, _ ->
                assertEquals(0, persistedFlags(tree))
                VideoDownloadDirectory.select(context, tree)
                assertEquals(3, persistedFlags(tree))
                VideoDownloadDirectory.clear(context)
                assertEquals(0, persistedFlags(tree))

                context.contentResolver.takePersistableUriPermission(
                    tree, Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
                try {
                    VideoDownloadDirectory.select(context, tree)
                    assertEquals(3, persistedFlags(tree))
                    VideoDownloadDirectory.clear(context)
                    assertEquals(Intent.FLAG_GRANT_READ_URI_PERMISSION, persistedFlags(tree))
                } finally {
                    context.contentResolver.releasePersistableUriPermission(
                        tree, Intent.FLAG_GRANT_READ_URI_PERMISSION
                    )
                }
            }
        }
    }

    @Test
    fun pendingSaveKeepsPermissionAndRemovedSaveRecoversAfterRestart() = runBlocking {
        withDirectorySettingsRestored {
            withTree { tree, session ->
                val preferences = context.getSharedPreferences("video_file_saves", Context.MODE_PRIVATE)
                try {
                    VideoDownloadDirectory.select(context, tree)
                    val pending = VideoFileSave(tree.toString(), "Fixture.mp4", "video/mp4")
                        .copy(status = VideoFileSaveStatus.SAVING)
                    check(preferences.edit().putString(session, pending.encode()).commit())
                    VideoDownloadDirectory.clear(context)
                    assertEquals(3, persistedFlags(tree))

                    check(preferences.edit()
                        .putBoolean(REMOVED_VIDEO_FILE_SAVE_PREFIX + session, true).commit())
                    recoverRemovedVideoFileSaves(context)
                    assertFalse(preferences.contains(session))
                    assertFalse(preferences.contains(REMOVED_VIDEO_FILE_SAVE_PREFIX + session))
                    assertEquals(0, persistedFlags(tree))
                } finally {
                    preferences.edit().remove(session)
                        .remove(REMOVED_VIDEO_FILE_SAVE_PREFIX + session).commit()
                    VideoDownloadDirectory.clear(context)
                }
            }
        }
    }

    @Test
    fun removedSaveCleansAnInterruptedPartOnTheNextProcessStart() = runBlocking {
        withDirectorySettingsRestored {
            withTree { tree, session ->
                val preferences = context.getSharedPreferences("video_file_saves", Context.MODE_PRIVATE)
                val destination = VideoFileSave(tree.toString(), "Interrupted.mp4", "video/mp4")
                val root = checkNotNull(DocumentFile.fromTreeUri(context, tree))
                val appFolder = root.findFile("Hanjm") ?: checkNotNull(root.createDirectory("Hanjm"))
                val folder = appFolder.findFile(session) ?: checkNotNull(appFolder.createDirectory(session))
                val part = checkNotNull(folder.createFile(destination.mime, "${destination.fileName}.part"))
                context.contentResolver.openOutputStream(part.uri, "wt")!!.use {
                    it.write(byteArrayOf(1, 3, 3, 7))
                }
                val completed = checkNotNull(folder.createFile(destination.mime, destination.fileName))
                context.contentResolver.openOutputStream(completed.uri, "wt")!!.use {
                    it.write(byteArrayOf(2, 4, 6, 8))
                }
                check(preferences.edit()
                    .putString(session, destination.encode())
                    .putBoolean(REMOVED_VIDEO_FILE_SAVE_PREFIX + session, true)
                    .commit())
                try {
                    assertTrue(recoverRemovedVideoFileSave(context, session))
                    assertFalse(part.exists())
                    assertTrue(completed.exists())
                    assertFalse(preferences.contains(session))
                    assertFalse(preferences.contains(REMOVED_VIDEO_FILE_SAVE_PREFIX + session))
                } finally {
                    preferences.edit().remove(session)
                        .remove(REMOVED_VIDEO_FILE_SAVE_PREFIX + session).commit()
                }
            }
        }
    }

    @Test
    fun failedRemovedSaveCleanupKeepsTheTombstoneForLaterRetry() = runBlocking {
        withDirectorySettingsRestored {
            withTree(rejectDelete = true) { tree, session ->
                val preferences = context.getSharedPreferences("video_file_saves", Context.MODE_PRIVATE)
                val destination = VideoFileSave(tree.toString(), "Interrupted.mp4", "video/mp4")
                val root = checkNotNull(DocumentFile.fromTreeUri(context, tree))
                val appFolder = root.findFile("Hanjm") ?: checkNotNull(root.createDirectory("Hanjm"))
                val folder = appFolder.findFile(session) ?: checkNotNull(appFolder.createDirectory(session))
                val part = checkNotNull(folder.createFile(destination.mime, "${destination.fileName}.part"))
                check(preferences.edit()
                    .putString(session, destination.encode())
                    .putBoolean(REMOVED_VIDEO_FILE_SAVE_PREFIX + session, true)
                    .commit())
                try {
                    assertFalse(recoverRemovedVideoFileSave(context, session))
                    assertTrue(part.exists())
                    assertTrue(preferences.contains(session))
                    assertTrue(preferences.getBoolean(REMOVED_VIDEO_FILE_SAVE_PREFIX + session, false))

                    val deleteGuard = DocumentsContract.buildDocumentUriUsingTree(
                        tree, "Hanjm/$session/${VideoExportDocumentsProvider.REJECT_DELETE_FILE}"
                    )
                    DocumentsContract.deleteDocument(context.contentResolver, deleteGuard)
                    assertTrue(recoverRemovedVideoFileSave(context, session))
                    assertFalse(part.exists())
                    assertFalse(preferences.contains(session))
                    assertFalse(preferences.contains(REMOVED_VIDEO_FILE_SAVE_PREFIX + session))
                } finally {
                    preferences.edit().remove(session)
                        .remove(REMOVED_VIDEO_FILE_SAVE_PREFIX + session).commit()
                }
            }
        }
    }

    private fun persistedFlags(uri: Uri): Int =
        context.contentResolver.persistedUriPermissions.firstOrNull { it.uri == uri }?.let {
            (if (it.isReadPermission) Intent.FLAG_GRANT_READ_URI_PERMISSION else 0) or
                (if (it.isWritePermission) Intent.FLAG_GRANT_WRITE_URI_PERMISSION else 0)
        } ?: 0

    private suspend fun withDirectorySettingsRestored(action: suspend () -> Unit) {
        val preferences = context.getSharedPreferences("video_download_directory", Context.MODE_PRIVATE)
        val original = preferences.all
        check(preferences.edit().clear().commit())
        try {
            action()
        } finally {
            VideoDownloadDirectory.clear(context)
            val restore = preferences.edit().clear()
            original.forEach { (key, value) ->
                when (value) {
                    is String -> restore.putString(key, value)
                    is Int -> restore.putInt(key, value)
                    else -> error("Unexpected video-directory preference type")
                }
            }
            check(restore.commit())
        }
    }

    private fun completed(session: String, length: Int): Download {
        val request = DownloadRequest.Builder(session, Uri.parse("https://example.invalid/fixture.mp4"))
            .setMimeType("video/mp4").build()
        return Download(request, Download.STATE_COMPLETED, 0L, 0L, length.toLong(),
            Download.STOP_REASON_NONE, Download.FAILURE_REASON_NONE)
    }

    private fun assertEmptyVideoFolder(tree: Uri, download: Download) {
        val appFolder = checkNotNull(DocumentFile.fromTreeUri(context, tree)?.findFile("Hanjm"))
        val folder = checkNotNull(appFolder.findFile(download.request.id))
        assertTrue("Failed save left files in the destination", folder.listFiles().isEmpty())
    }

    private fun trace(tree: Uri, session: String): List<String> {
        val document = DocumentsContract.buildDocumentUriUsingTree(tree, "Hanjm/$session")
        return context.contentResolver.query(document, arrayOf(VIDEO_EXPORT_TRACE), null, null, null)!!.use {
            check(it.moveToFirst())
            it.getString(0).lineSequence().filter(String::isNotBlank).toList()
        }
    }

    private suspend fun withTree(
        rejectRename: Boolean = false,
        rejectDelete: Boolean = false,
        action: suspend (Uri, String) -> Unit
    ) {
        val session = "session-${UUID.randomUUID()}"
        val setup = treeCommand(
            session, cleanup = false, rejectRename = rejectRename, rejectDelete = rejectDelete
        )
        check(setup.first == Activity.RESULT_OK) { "Could not prepare test tree: ${setup.second}" }
        try {
            action(Uri.parse(checkNotNull(setup.second)), session)
        } finally {
            val cleanup = treeCommand(session, cleanup = true)
            check(cleanup.first == Activity.RESULT_OK) { "Could not clean test tree: ${cleanup.second}" }
        }
    }

    private fun treeCommand(
        session: String, cleanup: Boolean, rejectRename: Boolean = false,
        rejectDelete: Boolean = false
    ): Pair<Int, String?> {
        val latch = CountDownLatch(1)
        val result = AtomicReference<Pair<Int, String?>>()
        val intent = Intent().apply {
            component = ComponentName(instrumentation.context.packageName, VideoExportTreeReceiver::class.java.name)
            putExtra("session", session)
            putExtra("targetPackage", context.packageName)
            putExtra("cleanup", cleanup)
            putExtra("rejectRename", rejectRename)
            putExtra("rejectDelete", rejectDelete)
            addFlags(Intent.FLAG_INCLUDE_STOPPED_PACKAGES)
        }
        context.sendOrderedBroadcast(intent, null, object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                result.set(resultCode to resultData)
                latch.countDown()
            }
        }, Handler(Looper.getMainLooper()), Activity.RESULT_CANCELED, null, null)
        check(latch.await(15, TimeUnit.SECONDS)) { "Test tree provider did not respond" }
        return checkNotNull(result.get())
    }
}
