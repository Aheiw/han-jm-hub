package app.dualdeck.hanjm.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.dualdeck.hanjm.data.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

@Composable
internal fun ComicComments(album: String, close: () -> Unit) {
    val user by JmSession.member.collectAsState()
    val owner = user
    DiscussionSheet(close, load = { index ->
        val data = JmRepository.comments(album, index + 1)
        val posts = data.list.orEmpty().map { it.post() }
        DiscussionPage(posts, if (posts.isEmpty()) null else index + 1, data.total)
    }, publish = if (owner == null) null else { parent, text -> JmSession.publish(owner, album, parent, text) })
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun DiscussionSheet(
    close: () -> Unit,
    load: suspend (Int) -> DiscussionPage,
    loadReplies: suspend (String) -> List<DiscussionPost> = { emptyList() },
    publish: (suspend (String?, String) -> Unit)? = null
) {
    ModalBottomSheet(onDismissRequest = close, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        DiscussionPanel(load, loadReplies, publish, Modifier.fillMaxHeight(0.86f))
    }
}

@Composable
internal fun DiscussionPanel(
    load: suspend (Int) -> DiscussionPage,
    loadReplies: suspend (String) -> List<DiscussionPost> = { emptyList() },
    publish: (suspend (String?, String) -> Unit)? = null,
    modifier: Modifier = Modifier.fillMaxSize()
) {
    val scope = rememberCoroutineScope()
    var target by remember { mutableStateOf<DiscussionPost?>(null) }
    var draft by remember { mutableStateOf("") }
    var opened by remember { mutableStateOf(false) }
    var sending by remember { mutableStateOf(false) }
    var uncertain by remember { mutableStateOf(false) }
    fun compose(parent: DiscussionPost?) {
        if (target != parent) draft = ""
        target = parent
        opened = true
        uncertain = false
    }
    var comments by remember { mutableStateOf(emptyList<DiscussionPost>()) }
    var total by remember { mutableIntStateOf(0) }
    var page by remember { mutableIntStateOf(0) }
    var retry by remember { mutableIntStateOf(0) }
    var loading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf(false) }
    var next by remember { mutableStateOf<Int?>(null) }
    var sortByDate by remember { mutableStateOf(false) }
    LaunchedEffect(page, retry) {
        loading = true
        error = false
        try {
            val result = load(page)
            total = result.total ?: 0
            val merged = (comments + result.posts).distinctBy { it.id }
            next = result.next?.takeIf { merged.size > comments.size && (total == 0 || merged.size < total) }
            comments = merged
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            error = true
        } finally {
            loading = false
        }
    }
    if (opened && publish != null) AlertDialog(
        onDismissRequest = { if (!sending) opened = false },
        title = { Text(target?.let { "回复 ${it.author}" } ?: "写评论", maxLines = 2) },
        text = {
            Column {
                OutlinedTextField(draft, { draft = it }, enabled = !sending && !uncertain,
                    minLines = 2, maxLines = 5, modifier = Modifier.fillMaxWidth(), label = { Text("公开内容") })
                if (uncertain) Text("发布结果未确认，请先核对评论列表", color = MaterialTheme.colorScheme.error)
            }
        },
        confirmButton = {
            TextButton(enabled = !sending && (uncertain || draft.isNotBlank()), onClick = {
                if (sending) return@TextButton
                sending = true
                scope.launch {
                    try {
                        if (!uncertain) {
                            publish(target?.id, draft.trim())
                            draft = ""
                        }
                        opened = false
                        comments = emptyList()
                        page = 0
                        next = null
                        retry++
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {
                        uncertain = true
                    } finally {
                        sending = false
                    }
                }
            }) { Text(if (uncertain) "刷新评论" else if (sending) "发布中" else "发布") }
        },
        dismissButton = { TextButton(enabled = !sending, onClick = { opened = false }) { Text("取消") } }
    )
    Column(modifier) {
        Row(Modifier.padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(if (total > 0) "$total 条" else "讨论", Modifier.weight(1f),
                style = MaterialTheme.typography.titleMedium)
            if (publish != null) TextButton(onClick = { compose(null) }) { Text("写评论") }
            TextButton(onClick = { sortByDate = !sortByDate }) { Text(if (sortByDate) "最新优先" else "默认排序") }
        }
        val shown = remember(comments, sortByDate) {
            if (sortByDate) comments.sortedByDescending { it.id.toLongOrNull() } else comments
        }
        LazyColumn(Modifier.fillMaxWidth().weight(1f), contentPadding = PaddingValues(12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            items(shown, key = { it.id }) { comment ->
                Column {
                    CommentText(comment)
                    if (publish != null) TextButton(onClick = { compose(comment) }) { Text("回复") }
                    if (comment.replies?.isEmpty() != true) {
                        val scope = rememberCoroutineScope()
                        var replies by remember { mutableStateOf(comment.replies) }
                        var expanded by remember { mutableStateOf(false) }
                        var busy by remember { mutableStateOf(false) }
                        var failed by remember { mutableStateOf(false) }
                        TextButton(enabled = !busy, onClick = {
                            if (replies != null) expanded = !expanded else scope.launch {
                                busy = true
                                failed = false
                                try {
                                    replies = loadReplies(comment.id)
                                    expanded = true
                                } catch (e: CancellationException) {
                                    throw e
                                } catch (_: Exception) {
                                    failed = true
                                } finally {
                                    busy = false
                                }
                            }
                        }) {
                            Text(when {
                                failed -> "重试加载回复"
                                busy -> "加载中"
                                expanded -> "收起回复"
                                else -> "查看回复"
                            })
                        }
                        if (expanded) Column(Modifier.padding(start = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            if (replies.isNullOrEmpty()) Text("暂无回复")
                            replies.orEmpty().forEach { CommentText(it) }
                        }
                    }
                    HorizontalDivider(Modifier.padding(top = 12.dp))
                }
            }
            item {
                Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                    when {
                        loading -> CircularProgressIndicator()
                        error -> TextButton(onClick = { retry++ }) { Text("加载失败，重试") }
                        comments.isEmpty() -> Text("暂无评论")
                        next != null -> TextButton(onClick = { next?.let { page = it } }) { Text("更多评论") }
                    }
                }
            }
        }
    }
}

@Composable
private fun CommentText(comment: DiscussionPost) {
    var reveal by rememberSaveable(comment.id) { mutableStateOf(false) }
    Text(listOf(comment.author, comment.date)
        .filter(String::isNotBlank).joinToString(" · "),
        style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
    if (comment.spoiler && !reveal) {
        TextButton(onClick = { reveal = true }) { Text("展开剧透") }
    } else {
        SelectionContainer { Text(comment.text) }
    }
}
