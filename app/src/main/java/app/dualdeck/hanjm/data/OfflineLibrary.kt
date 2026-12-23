package app.dualdeck.hanjm.data

import android.content.Context
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.documentfile.provider.DocumentFile
import androidx.media3.datasource.DataSource
import androidx.media3.database.StandaloneDatabaseProvider
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.datasource.cache.NoOpCacheEvictor
import androidx.media3.datasource.cache.SimpleCache
import androidx.media3.exoplayer.offline.Download
import androidx.media3.exoplayer.offline.DownloadManager
import androidx.media3.exoplayer.offline.DownloadRequest
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONObject
import java.io.File
import java.util.concurrent.Executors

internal enum class Transfer { QUEUED, ACTIVE, PAUSED, FAILED, COMPLETE }

internal data class LocalChapter(
    val id: String, val title: String, val total: Int = 0,
    val count: Int = 0, val state: Transfer = Transfer.QUEUED,
    val albumId: String? = null, val albumTitle: String? = null,
    val chapterTitle: String? = null, val sortOrder: Int = 0
) {
    init { require(id.matches(Regex("[0-9]{1,32}|pdf-[a-f0-9]{32}"))) }
    fun encode(): String = JSONObject().put("id", id).put("title", title).put("total", total)
        .put("count", count).put("state", state.name).put("albumId", albumId)
        .put("albumTitle", albumTitle).put("chapterTitle", chapterTitle)
        .put("sortOrder", sortOrder).toString()

    companion object {
        fun decode(value: String) = JSONObject(value).run {
            LocalChapter(getString("id"), getString("title"), getInt("total"), getInt("count"),
                Transfer.valueOf(getString("state")),
                optString("albumId").takeIf { it.isNotBlank() && it != "null" },
                optString("albumTitle").takeIf { it.isNotBlank() && it != "null" },
                optString("chapterTitle").takeIf { it.isNotBlank() && it != "null" },
                optInt("sortOrder"))
        }
    }
}

internal class OfflineLibrary(
    private val context: Context,
    private val upstream: DataSource.Factory = videoHttp(),
    private val pages: suspend (String) -> List<suspend () -> ByteArray> = { id ->
        JmRepository.chapterImages(id).map { image -> suspend { JmRepository.pageBytes(image) } }
    }
) {
    private val prefs = context.getSharedPreferences("offline_chapters", 0)
    private val fileSavePrefs = context.getSharedPreferences("video_file_saves", 0).also {
        recoverRemovedVideoFileSaves(context)
    }
    private val folders = context.getSharedPreferences("offline_video_groups", 0)
    private val versions = context.getSharedPreferences("offline_video_versions", 0)
    private val retrying = mutableMapOf<String, Job>()
    private val groups = MutableStateFlow(folders.all.mapValues { it.value as String })
    val videoGroups = groups.asStateFlow()

    fun moveVideo(id: String, name: String) {
        val group = name.trim().take(120)
        folders.edit().putString(id, group).apply()
        groups.value = groups.value + (id to group)
    }
    private val root = File(context.filesDir, "chapters")
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val queue = Mutex()
    private val jobs = mutableMapOf<String, Job>()
    private val entries = MutableStateFlow(prefs.all.values.mapNotNull {
        runCatching { LocalChapter.decode(it as String) }.getOrNull()
    })
    val chapters = entries.asStateFlow()
    private val fileSaveEntries = MutableStateFlow(fileSavePrefs.all.let { saved ->
        saved.mapNotNull { (id, raw) ->
            if (saved[REMOVED_VIDEO_FILE_SAVE_PREFIX + id] == true) null
            else (raw as? String)?.let { value ->
                runCatching { id to VideoFileSave.decode(value) }.getOrNull()
            }
        }.toMap()
    })
    val videoFileSaves = fileSaveEntries.asStateFlow()
    private val fileSaveJobs = mutableMapOf<String, Job>()
    private val database by lazy { StandaloneDatabaseProvider(context) }
    private val cache by lazy { SimpleCache(File(context.filesDir, "videos"), NoOpCacheEvictor(), database) }
    private val manager by lazy {
        DownloadManager(context, database, cache, upstream, Executors.newFixedThreadPool(2)).apply {
            addListener(object : DownloadManager.Listener {
                override fun onDownloadChanged(
                    downloadManager: DownloadManager,
                    download: Download,
                    finalException: Exception?
                ) {
                    if (download.state == Download.STATE_COMPLETED) startVideoFileSave(download)
                }
            })
        }
    }

    fun resume() {
        entries.value.filter { it.state == Transfer.QUEUED || it.state == Transfer.ACTIVE }
            .forEach { enqueue(it) }
        manager.resumeDownloads()
        scope.launch {
            while (!manager.isInitialized) delay(150)
            videos().filter { it.state == Download.STATE_COMPLETED }.forEach(::startVideoFileSave)
            if (progress().count > 0) TransferService.start(context, this@OfflineLibrary)
        }
    }

    fun progress(): TransferProgress {
        val activeVideos = if (manager.downloadsPaused) emptyList() else manager.currentDownloads.filter {
            it.state == Download.STATE_QUEUED || it.state == Download.STATE_DOWNLOADING ||
                it.state == Download.STATE_RESTARTING
        }
        val chapter = entries.value.firstOrNull { it.state == Transfer.ACTIVE && it.id in jobs }
        val percent = if (chapter != null && chapter.total > 0) chapter.count * 100 / chapter.total
            else activeVideos.firstOrNull()?.percentDownloaded?.takeIf { it >= 0 }?.toInt()
        val activeFileSaves = fileSaveEntries.value.values.count {
            it.status == VideoFileSaveStatus.SAVING
        }
        return TransferProgress(jobs.size + activeVideos.size + activeFileSaves, percent)
    }

    fun pauseAll() {
        retrying.values.toList().forEach { it.cancel() }
        retrying.clear()
        jobs.values.toList().forEach { it.cancel() }
        jobs.clear()
        fileSaveJobs.values.toList().forEach { it.cancel() }
        fileSaveJobs.clear()
        manager.pauseDownloads()
    }

    fun file(chapter: LocalChapter, index: Int): File {
        require(index >= 0)
        return File(root, "${chapter.id}/$index.page")
    }

    private fun update(item: LocalChapter) {
        prefs.edit().putString(item.id, item.encode()).apply()
        entries.value = entries.value.filterNot { it.id == item.id } + item
    }

    suspend fun importPdf(uri: Uri, title: String): LocalChapter = withContext(Dispatchers.Main) {
        val id = "pdf-" + java.util.UUID.randomUUID().toString().replace("-", "")
        val folder = File(root, id)
        try {
            val count = withContext(Dispatchers.IO) {
                check(folder.mkdirs())
                val input = checkNotNull(context.contentResolver.openFileDescriptor(uri, "r"))
                ChapterPdf.read(input, folder)
            }
            LocalChapter(id, title, count, count, Transfer.COMPLETE).also(::update)
        } catch (e: Exception) {
            withContext(NonCancellable + Dispatchers.IO) { folder.deleteRecursively() }
            throw e
        }
    }

    fun enqueue(chapter: LocalChapter) {
        require(!chapter.id.startsWith("pdf-"))
        if (jobs[chapter.id]?.isActive == true) return
        entries.value.firstOrNull { it.id == chapter.id && it.state == Transfer.COMPLETE }?.let { existing ->
            val enriched = existing.copy(
                albumId = chapter.albumId?.takeIf(String::isNotBlank) ?: existing.albumId,
                albumTitle = chapter.albumTitle?.takeIf(String::isNotBlank) ?: existing.albumTitle,
                chapterTitle = chapter.chapterTitle?.takeIf(String::isNotBlank) ?: existing.chapterTitle,
                sortOrder = chapter.sortOrder.takeIf { it > 0 } ?: existing.sortOrder
            )
            if (enriched != existing) update(enriched)
            return
        }
        var current = chapter.copy(state = Transfer.QUEUED)
        update(current)
        val job = scope.launch(start = CoroutineStart.LAZY) {
            try {
                queue.withLock {
                    current = current.copy(state = Transfer.ACTIVE)
                    update(current)
                    val images = pages(chapter.id)
                    check(images.isNotEmpty())
                    current = current.copy(total = images.size)
                    images.forEachIndexed { index, image ->
                        val target = file(chapter, index)
                        withContext(Dispatchers.IO) {
                            if (!target.exists()) {
                                val bytes = image()
                                ensureActive()
                                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                                BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
                                check(bounds.outWidth > 0 && bounds.outHeight > 0)
                                target.parentFile?.mkdirs()
                                val temp = File(target.parentFile, "$index.part")
                                temp.writeBytes(bytes)
                                check(temp.renameTo(target))
                            }
                        }
                        current = current.copy(count = index + 1)
                        update(current)
                    }
                    update(current.copy(state = Transfer.COMPLETE))
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                ensureActive()
                update(current.copy(state = Transfer.FAILED))
            } finally {
                if (jobs[chapter.id] === coroutineContext.job) jobs.remove(chapter.id)
            }
        }
        jobs[chapter.id] = job
        TransferService.start(context, this)
        job.start()
    }

    fun pause(item: LocalChapter) {
        val job = jobs.remove(item.id) ?: return
        job.cancel()
        entries.value.find { it.id == item.id }?.let { update(it.copy(state = Transfer.PAUSED)) }
    }

    fun remove(item: LocalChapter) {
        val job = jobs.remove(item.id)
        job?.cancel()
        prefs.edit().remove(item.id).apply()
        context.getSharedPreferences("offline_progress", 0).edit().remove(item.id).apply()
        entries.value = entries.value.filterNot { it.id == item.id }
        scope.launch {
            job?.join()
            queue.withLock {
                if (entries.value.none { it.id == item.id }) {
                    withContext(Dispatchers.IO) { File(root, item.id).deleteRecursively() }
                }
            }
        }
    }

    fun downloadVideo(detail: HanimeVideoDetail, source: HanimeVideoSource): Boolean {
        if (fileSaveJobs[detail.videoCode]?.isActive == true) return true
        versions.edit().putString(detail.videoCode, source.version).apply()
        val directory = VideoDownloadDirectory.read(context)
        val saveAsFile = directory != null && !isSegmentedVideo(source.mime, source.url)
        if (saveAsFile) {
            storeVideoFileSave(detail.videoCode, VideoFileSave(
                directoryUri = checkNotNull(directory).toString(),
                fileName = videoDownloadFileName(detail.title, source.quality, source.mime.orEmpty()),
                mime = source.mime?.takeUnless(String::isBlank) ?: "video/mp4"
            ))
        } else {
            fileSavePrefs.edit().remove(detail.videoCode)
                .remove(REMOVED_VIDEO_FILE_SAVE_PREFIX + detail.videoCode).apply()
            fileSaveEntries.value = fileSaveEntries.value - detail.videoCode
            VideoDownloadDirectory.releaseUnusedPermissions(context)
        }
        val request = DownloadRequest.Builder(detail.videoCode, Uri.parse(source.url))
            .setMimeType(source.mime)
            .setData("${detail.title} · ${source.quality}".toByteArray()).build()
        if (detail.videoCode !in groups.value) detail.seriesName?.let { moveVideo(detail.videoCode, it) }
        manager.addDownload(request)
        if (saveAsFile) {
            scope.launch {
                while (!manager.isInitialized) delay(150)
                videos().firstOrNull {
                    it.request.id == detail.videoCode && it.request.uri.toString() == source.url
                }
                    ?.let(::startVideoFileSave)
            }
        }
        TransferService.start(context, this)
        return saveAsFile
    }

    fun saveCompletedVideoToSelectedDirectory(download: Download): Boolean {
        if (download.state != Download.STATE_COMPLETED) return false
        if (fileSaveJobs[download.request.id]?.isActive == true) return true
        val directory = VideoDownloadDirectory.read(context) ?: return false
        val request = download.request
        val url = request.uri.toString()
        val mime = request.mimeType.orEmpty()
        if (isSegmentedVideo(mime, url)) return false
        val metadata = request.data.decodeToString()
        val title = metadata.substringBeforeLast(" · ", metadata).ifBlank { request.id }
        val quality = metadata.substringAfterLast(" · ", "")
        storeVideoFileSave(
            request.id,
            VideoFileSave(
                directoryUri = directory.toString(),
                fileName = videoDownloadFileName(title, quality, mime),
                mime = mime.takeUnless(String::isBlank) ?: "video/mp4"
            )
        )
        startVideoFileSave(download)
        return true
    }

    private fun storeVideoFileSave(id: String, value: VideoFileSave) {
        fileSavePrefs.edit().putString(id, value.encode())
            .remove(REMOVED_VIDEO_FILE_SAVE_PREFIX + id).apply()
        fileSaveEntries.value = fileSaveEntries.value + (id to value)
        VideoDownloadDirectory.releaseUnusedPermissions(context)
    }

    private fun startVideoFileSave(download: Download) {
        if (download.state != Download.STATE_COMPLETED) return
        val id = download.request.id
        val destination = fileSaveEntries.value[id] ?: return
        if (destination.status == VideoFileSaveStatus.COMPLETE ||
            destination.status == VideoFileSaveStatus.SAVING ||
            fileSaveJobs[id]?.isActive == true
        ) return
        val running = destination.copy(status = VideoFileSaveStatus.SAVING, failure = null)
        storeVideoFileSave(id, running)
        val job = scope.launch {
            try {
                val uri = saveCachedVideoToDirectory(context, offlineVideoSource(), download, running)
                val savedName = withContext(Dispatchers.IO) {
                    DocumentFile.fromSingleUri(context, uri)?.name
                }
                if (fileSaveEntries.value[id] == running) {
                    storeVideoFileSave(id, running.copy(
                        status = VideoFileSaveStatus.COMPLETE,
                        fileName = savedName?.takeIf(String::isNotBlank) ?: running.fileName,
                        outputUri = uri.toString()
                    ))
                }
            } catch (e: CancellationException) {
                if (fileSaveEntries.value[id] == running) {
                    storeVideoFileSave(id, running.copy(status = VideoFileSaveStatus.WAITING))
                }
                throw e
            } catch (e: Exception) {
                if (fileSaveEntries.value[id] == running) {
                    storeVideoFileSave(id, running.copy(
                        status = VideoFileSaveStatus.FAILED,
                        failure = e.message?.take(160) ?: "保存失败"
                    ))
                }
            } finally {
                if (fileSaveJobs[id] === coroutineContext.job) fileSaveJobs.remove(id)
            }
        }
        fileSaveJobs[id] = job
        TransferService.start(context, this)
    }

    fun retryVideoFileSave(id: String) {
        val current = fileSaveEntries.value[id] ?: return
        if (current.status == VideoFileSaveStatus.SAVING) return
        storeVideoFileSave(id, current.copy(status = VideoFileSaveStatus.WAITING, failure = null))
        scope.launch {
            videos().firstOrNull { it.request.id == id && it.state == Download.STATE_COMPLETED }
                ?.let(::startVideoFileSave)
        }
    }

    fun changeVideo(download: Download) {
        if (download.state == Download.STATE_FAILED) {
            val id = download.request.id
            if (retrying[id]?.isActive == true) return
            retrying[id] = scope.launch {
                try {
                    val detail = HanimeRepository().video(id)
                    val quality = download.request.data.decodeToString().substringAfterLast(" · ")
                    val version = versions.getString(id, null)
                    val source = detail.sources.firstOrNull {
                        (version == null || version == it.version) && quality == it.quality &&
                            !it.expired(System.currentTimeMillis())
                    }
                    ensureActive()
                    if (source != null) downloadVideo(detail, source)
                    else android.widget.Toast.makeText(context, "原清晰度不可用，请在详情页重新选择",
                        android.widget.Toast.LENGTH_SHORT).show()
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    manager.addDownload(download.request)
                    TransferService.start(context, this@OfflineLibrary)
                } finally { retrying.remove(id) }
            }
            return
        }
        when (download.state) {
            Download.STATE_STOPPED -> manager.setStopReason(download.request.id, Download.STOP_REASON_NONE)
            else -> manager.setStopReason(download.request.id, 1)
        }
        if (download.state == Download.STATE_STOPPED) {
            TransferService.start(context, this)
        }
    }

    fun removeVideo(download: Download) {
        val id = download.request.id
        retrying.remove(id)?.cancel()
        versions.edit().remove(id).apply()
        if (id in fileSaveEntries.value) {
            // Survive process death while an in-flight copy is being cancelled.
            fileSavePrefs.edit().putBoolean(REMOVED_VIDEO_FILE_SAVE_PREFIX + id, true).commit()
        }
        manager.removeDownload(id)
        val fileSaveJob = fileSaveJobs.remove(id)
        fileSaveJob?.cancel()
        fileSaveEntries.value = fileSaveEntries.value - id
        if (fileSaveJob == null) {
            recoverRemovedVideoFileSave(context, id)
            VideoDownloadDirectory.releaseUnusedPermissions(context)
        } else scope.launch {
            // Keep the persisted lease until temporary-file cleanup has finished.
            fileSaveJob.join()
            if (id !in fileSaveEntries.value) {
                recoverRemovedVideoFileSave(context, id)
            }
            VideoDownloadDirectory.releaseUnusedPermissions(context)
        }
        folders.edit().remove(id).apply()
        groups.value = groups.value - id
    }

    suspend fun videos(): List<Download> = withContext(Dispatchers.IO) {
        val index = withContext(Dispatchers.Main) { manager.downloadIndex }
        index.getDownloads().use { cursor ->
            buildList { while (cursor.moveToNext()) add(cursor.download) }
        }
    }

    fun offlineVideoSource(): CacheDataSource.Factory = CacheDataSource.Factory()
        .setCache(cache).setUpstreamDataSourceFactory(null).setCacheWriteDataSinkFactory(null)

    companion object {
        @Volatile private var instance: OfflineLibrary? = null
        fun get(context: Context): OfflineLibrary = instance ?: synchronized(this) {
            instance ?: OfflineLibrary(context.applicationContext).also { instance = it }
        }

        /**
         * Reads an explicitly downloaded JM page without touching the network.
         *
         * The reader cache is disposable, while these files are user downloads and
         * must remain the source of truth after the cache is cleared or the app is
         * reopened offline. The metadata check prevents partially downloaded
         * chapters from being mistaken for complete offline content.
         */
        internal fun readCompletedChapterPage(
            context: Context,
            chapterId: String,
            pageIndex: Int
        ): ByteArray? {
            if (pageIndex < 0 || !chapterId.matches(Regex("[0-9]{1,32}"))) return null
            val raw = context.applicationContext
                .getSharedPreferences("offline_chapters", 0)
                .getString(chapterId, null)
                ?: return null
            val chapter = runCatching { LocalChapter.decode(raw) }.getOrNull()
                ?: return null
            if (chapter.id != chapterId || chapter.state != Transfer.COMPLETE ||
                chapter.total <= pageIndex || chapter.count < chapter.total
            ) return null
            val file = File(context.applicationContext.filesDir, "chapters/$chapterId/$pageIndex.page")
            return file.takeIf { it.isFile && it.length() > 0L }?.runCatching { readBytes() }?.getOrNull()
        }

        fun videoHttp() = DefaultHttpDataSource.Factory()
            .setUserAgent(HanimeRepository.USER_AGENT)
            .setDefaultRequestProperties(mapOf("Referer" to HANIME_HOME_URL))
    }
}
