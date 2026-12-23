package app.dualdeck.hanjm.ui

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.dualdeck.hanjm.data.*
import io.github.jukomu.jmcomic.api.enums.FavoriteFolderType
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

@Composable
internal fun JmAccountScreen(
    account: JmAccount = JmSession,
    login: JmLogin? = null,
    onSignedIn: () -> Unit = {},
    onOpen: (ComicSummary) -> Unit
) {
    val owner by account.member.collectAsState()
    var message by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    fun authenticate(failure: String, action: suspend () -> Unit) {
        if (busy) return
        busy = true
        message = null
        scope.launch {
            try {
                action()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                message = failure
            } finally {
                busy = false
            }
        }
    }
    Column(Modifier.fillMaxSize().padding(top = 8.dp)) {
        message?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        val member = owner
        if (member == null) {
            var username by remember { mutableStateOf("") }
            var password by remember { mutableStateOf("") }
            var saveLogin by remember { mutableStateOf(false) }
            var hasSaved by remember { mutableStateOf(login?.saved == true) }
            Column(Modifier.align(Alignment.CenterHorizontally).widthIn(max = 440.dp)
                .verticalScroll(rememberScrollState()).imePadding(),
                verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("登录 JM", style = MaterialTheme.typography.titleMedium)
                OutlinedTextField(username, { username = it }, Modifier.fillMaxWidth().testTag("jm-name"),
                    label = { Text("账号") }, singleLine = true, enabled = !busy)
                OutlinedTextField(password, { password = it }, Modifier.fillMaxWidth().testTag("jm-password"),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    visualTransformation = PasswordVisualTransformation(), enabled = !busy,
                    label = { Text("密码") }, singleLine = true)
                if (login != null) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(saveLogin, { saveLogin = it }, enabled = !busy)
                        Text("加密保存账号和密码，下次自动登录")
                    }
                    if (hasSaved) Row {
                        TextButton(enabled = !busy, onClick = {
                            authenticate("自动登录失败") { check(login.restore()); onSignedIn() }
                        }) { Text("重试自动登录") }
                        TextButton(enabled = !busy, onClick = {
                            authenticate("清除失败") { login.clear(); hasSaved = false }
                        }) { Text("忘记账号") }
                    }
                }
                Button(
                    enabled = !busy && username.isNotBlank() && password.isNotEmpty(),
                    modifier = Modifier.fillMaxWidth(),
                    onClick = {
                        val secret = password
                        password = ""
                        authenticate("登录失败，请检查账号、密码或网络") {
                            if (login == null) account.signIn(username.trim(), secret)
                            else login.signIn(username.trim(), secret, saveLogin)
                            onSignedIn()
                        }
                    }
                ) { Text(if (busy) "登录中" else "登录") }
                if (!saveLogin) Text("登录状态仅在本次运行期间有效。", style = MaterialTheme.typography.bodySmall)
            }
        } else {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(member.name, Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                TextButton(enabled = !busy, onClick = {
                    authenticate("退出未完全确认，请检查登录状态") {
                        if (login == null) account.signOut() else login.signOut()
                    }
                }) { Text("退出登录") }
            }
            key(member) { JmCloudShelf(account, member, onOpen) }
        }
    }
}

@Composable
private fun androidx.compose.foundation.layout.ColumnScope.JmCloudShelf(
    account: JmAccount,
    member: JmMember,
    onOpen: (ComicSummary) -> Unit
) {
    val context = androidx.compose.ui.platform.LocalContext.current.applicationContext
    val localLibrary = remember(context) {
        ComicLibraryStore(context.getSharedPreferences("dual_deck_preferences", 0))
    }
    var history by rememberSaveable { mutableStateOf(false) }
    var folder by rememberSaveable { mutableStateOf("0") }
    var page by rememberSaveable { mutableIntStateOf(1) }
    var refresh by remember { mutableIntStateOf(0) }
    var result by remember { mutableStateOf<JmShelf?>(null) }
    var folders by remember { mutableStateOf<Map<String, String>>(emptyMap()) }
    var error by remember { mutableStateOf<String?>(null) }
    var edit by remember { mutableStateOf<FavoriteFolderType?>(null) }
    var moving by remember { mutableStateOf<String?>(null) }
    var saving by remember { mutableStateOf(false) }
    var searchOpen by rememberSaveable(history, folder) { mutableStateOf(false) }
    var query by rememberSaveable(history, folder) { mutableStateOf("") }
    var submitted by rememberSaveable(history, folder) { mutableStateOf("") }
    var searching by remember { mutableStateOf(false) }
    var selecting by rememberSaveable { mutableStateOf(false) }
    var selectedItems by remember { mutableStateOf<Map<String, ComicSummary>>(emptyMap()) }
    var allFavoritesSelected by remember { mutableStateOf(false) }
    var selectionGeneration by remember { mutableIntStateOf(0) }
    var batchRunning by remember { mutableStateOf(false) }
    var preparingSelection by remember { mutableStateOf(false) }
    var confirmRemove by remember { mutableStateOf(false) }
    var confirmDownload by remember { mutableStateOf(false) }
    var chooseMoveTarget by remember { mutableStateOf(false) }
    var batchResult by remember { mutableStateOf<JmFavoriteBatchResult?>(null) }
    var batchResultNote by remember { mutableStateOf<String?>(null) }
    val focus = LocalFocusManager.current
    val grid = rememberLazyGridState()
    val scope = rememberCoroutineScope()
    LaunchedEffect(member, history, folder, submitted) {
        selectionGeneration++
        selecting = false
        selectedItems = emptyMap()
        allFavoritesSelected = false
    }

    fun matchesSearch(item: ComicSummary): Boolean {
        if (submitted.isBlank()) return true
        val term = submitted.removePrefix("JM").ifEmpty { submitted }
        return item.id.contains(term) || item.title.contains(submitted, true) ||
            item.authors.any { it.contains(submitted, true) }
    }

    fun toggleSelection(item: ComicSummary) {
        if (preparingSelection || batchRunning) return
        selectedItems = selectedItems.toMutableMap().apply {
            if (remove(item.id) == null) put(item.id, item)
        }
        allFavoritesSelected = false
    }

    fun selectAllFavorites() {
        if (preparingSelection || batchRunning) return
        if (allFavoritesSelected) {
            selectionGeneration++
            selectedItems = emptyMap()
            allFavoritesSelected = false
            return
        }
        val request = ++selectionGeneration
        preparingSelection = true
        scope.launch {
            try {
                val all = linkedMapOf<String, ComicSummary>()
                var nextPage = 1
                var hasNext = true
                while (hasNext) {
                    val data = account.shelf(member, folder, nextPage, false)
                    if (request != selectionGeneration) return@launch
                    if (nextPage == 1) {
                        folders = data.folders.filterKeys { it.toIntOrNull() != null && it != "0" }
                    }
                    data.comics.filter(::matchesSearch).forEach { all.putIfAbsent(it.id, it) }
                    hasNext = data.hasNext
                    nextPage++
                    check(nextPage <= 10_000) { "收藏夹页数异常" }
                }
                if (request != selectionGeneration) return@launch
                selectedItems = all
                allFavoritesSelected = true
                selecting = true
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                error = "读取完整收藏夹失败，未更改选择"
            } finally {
                if (request == selectionGeneration) preparingSelection = false
            }
        }
    }

    fun runBatch(action: JmFavoriteBatchAction, targetFolder: String = "") {
        if (batchRunning || selectedItems.isEmpty()) return
        val items = selectedItems.values.toList()
        batchRunning = true
        scope.launch {
            try {
                val result = executeJmFavoriteBatch(
                    account = account,
                    owner = member,
                    items = items,
                    action = action,
                    sourceFolder = folder,
                    targetFolder = targetFolder,
                    saveLocal = { item ->
                        localLibrary.addFavorites(
                            listOf(ComicLibraryItem(item.id, item.title, item.coverUrl))
                        )
                    },
                    download = { item ->
                        val album = JmRepository.album(item.id)
                        check(album.chapters.isNotEmpty()) { "作品没有可下载章节" }
                        val offline = OfflineLibrary.get(context)
                        album.chapters.forEach { chapter ->
                            val title = chapter.title.ifBlank { "第 ${chapter.sortOrder} 章" }
                            offline.enqueue(
                                LocalChapter(
                                    chapter.id,
                                    "${album.title} · $title",
                                    albumId = album.id,
                                    albumTitle = album.title,
                                    chapterTitle = title,
                                    sortOrder = chapter.sortOrder,
                                    authors = album.authors,
                                    tags = album.tags
                                )
                            )
                        }
                    }
                )
                batchResult = result
                batchResultNote = if (action == JmFavoriteBatchAction.MOVE && targetFolder == "0") {
                    "接口返回成功不代表已核实云端位置；请刷新后确认是否已进入默认收藏夹。"
                } else {
                    null
                }
                if (action == JmFavoriteBatchAction.REMOVE || action == JmFavoriteBatchAction.MOVE) {
                    page = 1
                    refresh++
                }
                selecting = false
                selectedItems = emptyMap()
                allFavoritesSelected = false
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                error = "批量操作未完成：${e.message?.take(100).orEmpty()}"
            } finally {
                batchRunning = false
            }
        }
    }
    fun applyChange(type: FavoriteFolderType, target: String, name: String = "", album: String = "") {
        if (saving) return
        saving = true
        scope.launch {
            try {
                account.editFolder(member, type, target, name, album)
                if (type == FavoriteFolderType.DELETE) folder = "0"
                page = 1
                refresh++
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                error = "收藏夹修改未确认，请刷新"
            } finally {
                saving = false
            }
        }
    }
    LaunchedEffect(history, folder, page, refresh, submitted) {
        error = null
        result = null
        searching = submitted.isNotBlank()
        try {
            if (!searching) {
                val data = account.shelf(member, folder, page, history)
                if (!history) folders = data.folders.filterKeys { it.toIntOrNull() != null && it != "0" }
                result = data
            } else {
                val seen = mutableSetOf<String>()
                val matches = mutableListOf<ComicSummary>()
                var index = 1
                do {
                    val part = account.shelf(member, folder, index++, false)
                    val fresh = part.comics.filter { seen.add(it.id) }
                    if (index == 2) folders = part.folders.filterKeys { it.toIntOrNull() != null && it != "0" }
                    matches += fresh.filter { item ->
                        item.id.contains(submitted.removePrefix("JM").ifEmpty { submitted }) ||
                            item.title.contains(submitted, true) || item.authors.any { it.contains(submitted, true) }
                    }
                    result = JmShelf(matches.toList(), folders, false)
                } while (fresh.isNotEmpty() && part.hasNext)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            error = "读取失败，请刷新或重新登录"
        } finally {
            searching = false
        }
    }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        listOf("云收藏", "云历史").forEachIndexed { index, text ->
            FilterChip(history == (index == 1), { history = index == 1; page = 1 },
                { Text(text) }, modifier = Modifier.padding(end = 6.dp))
        }
        Spacer(Modifier.weight(1f))
        if (!history) {
            IconButton(onClick = {
                searchOpen = !searchOpen
                if (!searchOpen) { query = ""; submitted = "" }
            }) {
                Icon(if (searchOpen) Icons.Default.Close else Icons.Default.Search, if (searchOpen) "关闭搜索" else "搜索云收藏")
            }
            IconButton(
                onClick = {
                    selectionGeneration++
                    preparingSelection = false
                    selecting = !selecting
                    selectedItems = emptyMap()
                    allFavoritesSelected = false
                },
                enabled = !saving && !batchRunning
            ) {
                Icon(
                    if (selecting) Icons.Default.Close else Icons.Default.Check,
                    if (selecting) "退出多选" else "多选收藏"
                )
            }
            var expanded by remember { mutableStateOf(false) }
            Box {
                IconButton(onClick = { expanded = true }, enabled = !saving) {
                    Icon(Icons.Default.CreateNewFolder, "管理收藏夹")
                }
                DropdownMenu(expanded, { expanded = false }) {
                    listOf(FavoriteFolderType.ADD to "新建", FavoriteFolderType.EDIT to "重命名",
                        FavoriteFolderType.DELETE to "删除").forEach { (type, title) ->
                        DropdownMenuItem({ Text(title) }, enabled = type == FavoriteFolderType.ADD || folder != "0",
                            onClick = { expanded = false; edit = type })
                    }
                }
            }
        }
        IconButton(onClick = { refresh++ }) { Icon(Icons.Default.Refresh, "刷新账号内容") }
    }
    if (searchOpen && !history) {
        fun submit() {
            focus.clearFocus()
            submitted = query.trim()
            page = 1
            grid.requestScrollToItem(0)
        }
        OutlinedTextField(query, { query = it }, Modifier.fillMaxWidth().testTag("jm-shelf-search"),
            singleLine = true, placeholder = { Text("标题、作者或编号") },
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { submit() }),
            trailingIcon = { IconButton(onClick = ::submit) { Icon(Icons.Default.Search, "查找收藏") } })
    }
    if (!history && (folders.isNotEmpty() || folder != "0")) {
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            (mapOf("0" to "全部") + folders).forEach { (id, name) ->
                FilterChip(folder == id, { folder = id; page = 1 }, { Text(name) })
            }
        }
    }
    val loaded = result
    if (saving || searching || batchRunning || preparingSelection || (loaded == null && error == null))
        LinearProgressIndicator(Modifier.fillMaxWidth())
    error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
    LazyVerticalGrid(GridCells.Adaptive(276.dp), Modifier.weight(1f), state = grid,
        horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (!searching && loaded?.comics?.isEmpty() == true) item {
            Text(if (history) "暂无历史" else if (submitted.isNotBlank()) "没有匹配的收藏" else "暂无收藏")
        }
        items(loaded?.comics.orEmpty().distinctBy { it.id }, key = { it.id }) { comic ->
            Column(Modifier.testTag("jm-favorite-${comic.id}")) {
                Box {
                    SearchResultRow(comic) {
                        if (selecting) toggleSelection(comic) else onOpen(comic)
                    }
                    if (selecting) {
                        Checkbox(
                            checked = comic.id in selectedItems,
                            onCheckedChange = { toggleSelection(comic) },
                            modifier = Modifier.align(Alignment.CenterEnd)
                                .padding(end = 4.dp)
                                .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.94f))
                                .testTag("jm-select-${comic.id}")
                        )
                    }
                }
                if (!history && !selecting && folders.isNotEmpty()) {
                    TextButton(onClick = { moving = comic.id }, enabled = !saving) { Text("移动到收藏夹") }
                }
            }
        }
        if (page > 1 || loaded?.hasNext == true) item(span = { GridItemSpan(maxLineSpan) }) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically) {
                TextButton(enabled = page > 1, onClick = { page-- }) { Text("上一页") }
                Text("$page")
                TextButton(enabled = loaded?.hasNext == true, onClick = { page++ }) { Text("下一页") }
            }
        }
    }
    if (selecting && !history) {
        Surface(tonalElevation = 3.dp, shadowElevation = 3.dp) {
            Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())
                    .padding(horizontal = 8.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Text("${selectedItems.size} 项", Modifier.padding(horizontal = 6.dp),
                    style = MaterialTheme.typography.labelMedium)
                TextButton(enabled = !preparingSelection && !batchRunning, onClick = ::selectAllFavorites) {
                    Text(if (allFavoritesSelected) "取消全选" else "全选")
                }
                TextButton(enabled = selectedItems.isNotEmpty() && !batchRunning,
                    onClick = { chooseMoveTarget = true }) { Text("移动") }
                TextButton(enabled = selectedItems.isNotEmpty() && !batchRunning,
                    onClick = { confirmRemove = true }) { Text("取消收藏") }
                TextButton(enabled = selectedItems.isNotEmpty() && !batchRunning,
                    onClick = { runBatch(JmFavoriteBatchAction.SAVE_LOCAL) }) { Text("加入书架") }
                TextButton(enabled = selectedItems.isNotEmpty() && !batchRunning,
                    onClick = { confirmDownload = true }) { Text("下载") }
                TextButton(enabled = !batchRunning, onClick = {
                    selectionGeneration++
                    preparingSelection = false
                    selecting = false
                    selectedItems = emptyMap()
                    allFavoritesSelected = false
                }) { Text("退出") }
            }
        }
    }
    if (confirmRemove) {
        AlertDialog(
            onDismissRequest = { confirmRemove = false },
            title = { Text("取消 ${selectedItems.size} 项云收藏？") },
            text = { Text("此操作会从当前云收藏夹移除所选作品。") },
            confirmButton = {
                TextButton(onClick = {
                    confirmRemove = false
                    runBatch(JmFavoriteBatchAction.REMOVE)
                }) { Text("确认取消收藏") }
            },
            dismissButton = { TextButton(onClick = { confirmRemove = false }) { Text("保留") } }
        )
    }
    if (confirmDownload) {
        AlertDialog(
            onDismissRequest = { confirmDownload = false },
            title = { Text("下载 ${selectedItems.size} 部作品？") },
            text = { Text("会将每部作品的章节加入本机下载队列。") },
            confirmButton = {
                TextButton(onClick = {
                    confirmDownload = false
                    runBatch(JmFavoriteBatchAction.DOWNLOAD)
                }) { Text("加入下载") }
            },
            dismissButton = { TextButton(onClick = { confirmDownload = false }) { Text("取消") } }
        )
    }
    if (chooseMoveTarget) {
        val targets = (mapOf("0" to "默认收藏夹") + folders).filterKeys { it != folder }
        AlertDialog(
            onDismissRequest = { chooseMoveTarget = false },
            title = { Text("移动 ${selectedItems.size} 项到") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    if (targets.isEmpty()) Text("没有其他收藏夹")
                    targets.forEach { (id, name) ->
                        TextButton(
                            modifier = Modifier.testTag("jm-move-target-$id"),
                            enabled = !batchRunning,
                            onClick = {
                                chooseMoveTarget = false
                                runBatch(JmFavoriteBatchAction.MOVE, id)
                            }
                        ) { Text(name) }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { chooseMoveTarget = false }) { Text("关闭") } }
        )
    }
    batchResult?.let { result ->
        AlertDialog(
            onDismissRequest = { batchResult = null },
            title = { Text("完成 ${result.succeeded} 项，失败 ${result.failures.size} 项") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    if (result.failures.isNotEmpty()) {
                        Text("失败项未自动重试，请刷新后核对云端结果。")
                    }
                    batchResultNote?.let { Text(it) }
                    result.failures.forEach { failure ->
                        Text("${failure.comic.title.ifBlank { failure.comic.id }}：${failure.reason}")
                    }
                    if (result.failures.isEmpty()) Text("所选作品已全部处理。")
                }
            },
            confirmButton = { TextButton(onClick = { batchResult = null }) { Text("知道了") } }
        )
    }
    moving?.let { album ->
        AlertDialog(onDismissRequest = { moving = null }, title = { Text("移动到收藏夹") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    folders.forEach { (id, name) ->
                        TextButton(onClick = {
                            moving = null
                            applyChange(FavoriteFolderType.MOVE, id, album = album)
                        }) { Text(name) }
                    }
                }
            }, confirmButton = { TextButton(onClick = { moving = null }) { Text("取消") } })
    }
    edit?.let { type ->
        val deleting = type == FavoriteFolderType.DELETE
        val creating = type == FavoriteFolderType.ADD
        var name by remember { mutableStateOf(if (creating) "" else folders[folder].orEmpty()) }
        AlertDialog(onDismissRequest = { edit = null },
            title = { Text(if (deleting) "删除收藏夹「$name」？" else if (creating) "新建收藏夹" else "重命名收藏夹") },
            text = {
                if (!deleting) OutlinedTextField(name, { name = it }, singleLine = true, label = { Text("名称") })
            },
            confirmButton = {
                TextButton(enabled = deleting || name.isNotBlank(), onClick = {
                    edit = null
                    applyChange(type, if (creating) "" else folder, if (deleting) "" else name)
                }) { Text(if (deleting) "删除" else "保存") }
            },
            dismissButton = { TextButton(onClick = { edit = null }) { Text("取消") } })
    }
}

@Composable
internal fun JmActions(album: String, onLogin: () -> Unit, account: JmAccount = JmSession) {
    val owner by account.member.collectAsState()
    val member = owner
    if (member == null) {
        TextButton(onClick = onLogin) { Text("登录 JM") }
        return
    }
    val scope = rememberCoroutineScope()
    var reaction by remember(member, album) { mutableStateOf<Reaction?>(null) }
    var loading by remember(member, album) { mutableStateOf(false) }
    var attempt by remember { mutableIntStateOf(0) }
    suspend fun load(favorite: Boolean? = null) {
        if (loading) return
        loading = true
        try {
            reaction = if (favorite == null) account.reaction(member, album)
                else account.toggle(member, album, checkNotNull(reaction), favorite)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            reaction = null
        } finally {
            loading = false
        }
    }
    LaunchedEffect(member, album, attempt) { load() }
    val state = reaction
    when {
        loading -> CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 2.dp)
        state == null -> TextButton(onClick = { attempt++ }) { Text("重查收藏") }
        else -> {
            IconButton(onClick = { scope.launch { load(false) } }) {
                Icon(if (state.liked) Icons.Default.Favorite else Icons.Default.FavoriteBorder,
                    if (state.liked) "取消点赞" else "点赞")
            }
            IconButton(onClick = { scope.launch { load(true) } }) {
                Icon(if (state.favorite) Icons.Default.Bookmark else Icons.Default.BookmarkBorder,
                    if (state.favorite) "取消云收藏" else "加入云收藏")
            }
        }
    }
}
