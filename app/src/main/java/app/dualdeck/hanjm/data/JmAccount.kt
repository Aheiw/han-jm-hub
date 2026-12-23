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
    suspend fun reaction(owner: JmMember, album: String): Reaction
    suspend fun toggle(owner: JmMember, album: String, expected: Reaction, favorite: Boolean): Reaction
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
