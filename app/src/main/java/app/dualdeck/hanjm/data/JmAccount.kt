/*
 * Adapted from JQ-Viewer's ApiService.java (MIT, Copyright (c) 2026 JUKOMU).
 * Replaced bridge callbacks with serialized suspending operations on a dedicated client.
 */
package app.dualdeck.hanjm.data

import io.github.jukomu.jmcomic.api.enums.FavoriteFolderType
import io.github.jukomu.jmcomic.api.model.FavoriteQuery
import io.github.jukomu.jmcomic.core.client.impl.JmApiClient
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.util.concurrent.TimeUnit

internal class JmMember(val name: String)
internal data class JmShelf(
    val comics: List<ComicSummary>,
    val folders: Map<String, String>,
    val hasNext: Boolean
)
internal data class Reaction(val favorite: Boolean, val liked: Boolean)

internal interface JmAccount {
    val member: kotlinx.coroutines.flow.StateFlow<JmMember?>
    suspend fun signIn(name: String, password: String)
    suspend fun signOut()
    suspend fun shelf(owner: JmMember, folder: String, page: Int, history: Boolean): JmShelf
    suspend fun editFolder(owner: JmMember, type: FavoriteFolderType, folder: String, name: String, album: String)
    suspend fun removeFavorite(owner: JmMember, folder: String, album: String)
    suspend fun moveFavorite(owner: JmMember, sourceFolder: String, targetFolder: String, album: String)
    suspend fun reaction(owner: JmMember, album: String): Reaction
    suspend fun toggle(owner: JmMember, album: String, expected: Reaction, favorite: Boolean): Reaction
}

internal enum class JmFavoriteBatchAction { REMOVE, MOVE, SAVE_LOCAL, DOWNLOAD }

internal data class JmFavoriteBatchFailure(val comic: ComicSummary, val reason: String)

internal data class JmFavoriteBatchResult(
    val succeeded: Int,
    val failures: List<JmFavoriteBatchFailure>
)

internal suspend fun executeJmFavoriteBatch(
    account: JmAccount,
    owner: JmMember,
    items: List<ComicSummary>,
    action: JmFavoriteBatchAction,
    sourceFolder: String,
    targetFolder: String = "",
    saveLocal: (ComicSummary) -> Unit = {},
    download: suspend (ComicSummary) -> Unit = {}
): JmFavoriteBatchResult {
    if (action == JmFavoriteBatchAction.MOVE) {
        require(targetFolder.isNotBlank() && targetFolder != sourceFolder)
    }
    var succeeded = 0
    val failures = mutableListOf<JmFavoriteBatchFailure>()
    val uniqueItems = items.distinctBy { it.id }
    for ((index, item) in uniqueItems.withIndex()) {
        if (account.member.value !== owner) {
            uniqueItems.drop(index).forEach {
                failures += JmFavoriteBatchFailure(it, "账号已切换，未执行")
            }
            break
        }
        try {
            when (action) {
                JmFavoriteBatchAction.REMOVE ->
                    account.removeFavorite(owner, sourceFolder, item.id)
                JmFavoriteBatchAction.MOVE ->
                    account.moveFavorite(owner, sourceFolder, targetFolder, item.id)
                JmFavoriteBatchAction.SAVE_LOCAL -> saveLocal(item)
                JmFavoriteBatchAction.DOWNLOAD -> download(item)
            }
            succeeded++
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            failures += JmFavoriteBatchFailure(
                item,
                error.message?.take(120)?.ifBlank { null } ?: "操作失败"
            )
        }
    }
    return JmFavoriteBatchResult(succeeded, failures)
}

internal object JmSession : JmAccount {
    private val lock = Mutex()
    private val active = MutableStateFlow<JmMember?>(null)
    override val member = active.asStateFlow()
    private var client: JmApiClient? = null

    override suspend fun signIn(name: String, password: String) = withContext(Dispatchers.IO) {
        require(name.isNotBlank() && password.isNotEmpty())
        lock.withLock {
            check(client == null)
            val candidate = JmRepository.createClient(account = true).get(45, TimeUnit.SECONDS)
            try {
                currentCoroutineContext().ensureActive()
                val user = candidate.login(name.trim(), password)
                currentCoroutineContext().ensureActive()
                client = candidate
                active.value = JmMember(user.username().orEmpty().ifBlank { name.trim() })
            } finally {
                if (client !== candidate) candidate.close()
            }
        }
    }

    override suspend fun signOut() = withContext(Dispatchers.IO) {
        lock.withLock {
            val previous = client ?: return@withLock
            active.value = null
            client = null
            try {
                previous.logout()
            } finally {
                previous.close()
            }
        }
    }

    private suspend fun <T> request(owner: JmMember, action: JmApiClient.() -> T) =
        withContext(Dispatchers.IO) {
            lock.withLock {
                check(active.value === owner)
                checkNotNull(client).action()
            }
        }

    override suspend fun shelf(owner: JmMember, folder: String, page: Int, history: Boolean) =
        request(owner) {
            if (history) {
                val entries = getWatchHistory(page).orEmpty()
                JmShelf(entries.map { it.summary(this) }, emptyMap(), entries.isNotEmpty())
            } else {
                val query = FavoriteQuery.Builder().folderId(folder.toInt()).page(page).build()
                val result = getFavorites(query, false)
                JmShelf(result.content().orEmpty().map { it.summary(this) },
                    result.folderList().orEmpty(), page < result.totalPages())
            }
        }

    override suspend fun editFolder(
        owner: JmMember, type: FavoriteFolderType, folder: String, name: String, album: String
    ) = request(owner) {
        check(manageFavoriteFolder(type, folder, name.trim(), album).isOk)
    }

    override suspend fun removeFavorite(owner: JmMember, folder: String, album: String) =
        request(owner) {
            toggleAlbumFavorite(album, folder)
        }

    override suspend fun moveFavorite(
        owner: JmMember, sourceFolder: String, targetFolder: String, album: String
    ) {
        require(sourceFolder != targetFolder)
        if (targetFolder == "0") {
            removeFavorite(owner, sourceFolder, album)
            request(owner) { toggleAlbumFavorite(album, targetFolder) }
        } else {
            request(owner) {
                check(manageFavoriteFolder(FavoriteFolderType.MOVE, targetFolder, "", album).isOk)
            }
        }
    }

    private fun JmApiClient.readReaction(album: String) =
        getAlbum(album).let { Reaction(it.isFavorite, it.isLiked) }

    override suspend fun reaction(owner: JmMember, album: String) = request(owner) { readReaction(album) }

    suspend fun favoriteTags(owner: JmMember) = request(owner) {
        getTagsFavorite().map { it.tag().trim() }.filter(String::isNotEmpty).distinct()
    }

    suspend fun publish(owner: JmMember, album: String, parent: String?, text: String) = request(owner) {
        require(text.isNotBlank())
        if (parent == null) postComment(album, text.trim()) else replyToComment(album, text.trim(), parent)
        Unit
    }

    override suspend fun toggle(owner: JmMember, album: String, expected: Reaction, favorite: Boolean) =
        request(owner) {
            // The service only offers a toggle. Never replay one after an uncertain response.
            val before = readReaction(album)
            if (favorite && before.favorite == expected.favorite) toggleAlbumFavorite(album, "0")
            if (!favorite && before.liked == expected.liked) toggleAlbumLike(album)
            readReaction(album)
        }
}
