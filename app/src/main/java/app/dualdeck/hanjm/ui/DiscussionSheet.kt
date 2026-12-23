package app.dualdeck.hanjm.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.clickable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ThumbDown
import androidx.compose.material.icons.filled.ThumbUp
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import app.dualdeck.hanjm.data.*
import coil3.compose.AsyncImage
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
    }, publish = if (owner == null) null else { parent, text ->
        JmSession.publish(owner, album, parent, text)
        null
    })
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun DiscussionSheet(
    close: () -> Unit,
    load: suspend (Int) -> DiscussionPage,
    loadReplies: suspend (String) -> List<DiscussionPost> = { emptyList() },
    publish: (suspend (String?, String) -> DiscussionPublishResult?)? = null,
    report: (suspend (DiscussionPost, String) -> Unit)? = null
) {
    ModalBottomSheet(onDismissRequest = close, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        DiscussionPanel(
            load = load,
            loadReplies = loadReplies,
            publish = publish,
            report = report,
        modifier = Modifier.fillMaxHeight(0.86f),
        sortOptions = listOf(DiscussionSort.DEFAULT)
        )
    }
}

@Composable
internal fun DiscussionPanel(
    load: suspend (Int) -> DiscussionPage,
    loadReplies: suspend (String) -> List<DiscussionPost> = { emptyList() },
    publish: (suspend (String?, String) -> DiscussionPublishResult?)? = null,
    report: (suspend (DiscussionPost, String) -> Unit)? = null,
    vote: (suspend (DiscussionPost, Boolean) -> DiscussionPost)? = null,
    sortOptions: List<DiscussionSort> = listOf(DiscussionSort.DEFAULT, DiscussionSort.NEWEST),
    modifier: Modifier = Modifier.fillMaxSize()
) {
    val scope = rememberCoroutineScope()
    var target by remember { mutableStateOf<DiscussionPost?>(null) }
    var draft by remember { mutableStateOf("") }
    var opened by remember { mutableStateOf(false) }
    var sending by remember { mutableStateOf(false) }
    var uncertain by remember { mutableStateOf(false) }
    var reportTarget by remember { mutableStateOf<DiscussionPost?>(null) }
    var selectedReportReason by remember { mutableStateOf<String?>(null) }
    var reporting by remember { mutableStateOf(false) }
    var reportUncertain by remember { mutableStateOf(false) }
    var reportMessage by remember { mutableStateOf<String?>(null) }
    var lockedReportKeys by remember { mutableStateOf(emptySet<String>()) }
    fun compose(parent: DiscussionPost?) {
        if (target != parent) draft = ""
        target = parent
        opened = true
        uncertain = false
    }
    var comments by remember { mutableStateOf(emptyList<DiscussionPost>()) }
    var repliesByParent by remember { mutableStateOf(emptyMap<String, List<DiscussionPost>>()) }
    var expandedReplyParents by remember { mutableStateOf(emptySet<String>()) }
    var total by remember { mutableIntStateOf(0) }
    var page by remember { mutableIntStateOf(0) }
    var retry by remember { mutableIntStateOf(0) }
    var loading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf(false) }
    var next by remember { mutableStateOf<Int?>(null) }
    var sort by remember(sortOptions) { mutableStateOf(sortOptions.firstOrNull() ?: DiscussionSort.DEFAULT) }
    var sortMenuOpen by remember { mutableStateOf(false) }
    var votingId by remember { mutableStateOf<String?>(null) }
    var voteError by remember { mutableStateOf<String?>(null) }
    fun refreshComments() {
        comments = emptyList()
        page = 0
        next = null
        retry++
    }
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
                        val parent = target?.hanimeReplyTargetId
                        if (uncertain) {
                            if (parent == null) {
                                refreshComments()
                            } else {
                                repliesByParent = repliesByParent + (parent to loadReplies(parent))
                                expandedReplyParents = expandedReplyParents + parent
                            }
                        } else {
                            val result = publish(parent, draft.trim())
                            draft = ""
                            if (parent == null) {
                                val posted = result?.comment
                                if (posted == null) {
                                    refreshComments()
                                } else {
                                    comments = (listOf(posted) + comments).distinctBy { it.id }
                                    total = result.commentCount ?: (total + 1)
                                }
                            } else {
                                val posted = result
                                    ?.takeIf { it.parentCommentId == parent }
                                    ?.comment
                                if (posted == null) {
                                    repliesByParent = repliesByParent + (parent to loadReplies(parent))
                                } else {
                                    val known = repliesByParent[parent]
                                        ?: target?.replies.orEmpty()
                                    repliesByParent = repliesByParent + (
                                        parent to (known + posted).distinctBy { it.hanimeReplyTargetId }
                                    )
                                    expandedReplyParents = expandedReplyParents + parent
                                    comments = comments.map { comment ->
                                        if (comment.hanimeReplyTargetId == parent) {
                                            comment.copy(replyCount = comment.replyCount + 1)
                                        } else comment
                                    }
                                }
                            }
                        }
                        opened = false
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
    val activeReportTarget = reportTarget
    if (activeReportTarget != null && report != null) {
        AlertDialog(
            onDismissRequest = { if (!reporting) reportTarget = null },
            title = { Text("举报评论") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    if (!reportUncertain) {
                        Text("选择举报理由")
                        HANIME_REPORT_REASONS.forEach { reason ->
                            Row(
                                modifier = Modifier.fillMaxWidth().clickable(enabled = !reporting) {
                                    selectedReportReason = reason.key
                                },
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                androidx.compose.material3.RadioButton(
                                    selected = selectedReportReason == reason.key,
                                    enabled = !reporting,
                                    onClick = { selectedReportReason = reason.key }
                                )
                                Text(reason.label, Modifier.weight(1f))
                            }
                        }
                    }
                    reportMessage?.let { message ->
                        Text(message, color = MaterialTheme.colorScheme.error)
                    }
                }
            },
            confirmButton = {
                if (reportUncertain) {
                    TextButton(onClick = { reportTarget = null }) { Text("关闭") }
                } else {
                    TextButton(
                        enabled = !reporting && selectedReportReason != null,
                        onClick = {
                            val key = activeReportTarget.reportKey ?: return@TextButton
                            val reason = selectedReportReason ?: return@TextButton
                            reporting = true
                            reportMessage = null
                            scope.launch {
                                try {
                                    report(activeReportTarget, reason)
                                    lockedReportKeys = lockedReportKeys + key
                                    reportUncertain = true
                                    reportMessage =
                                        "请求已发送，但网站没有确认结果。为避免重复举报，此评论暂不能再次举报。"
                                } catch (e: CancellationException) {
                                    throw e
                                } catch (e: HanimeReportUncertainException) {
                                    lockedReportKeys = lockedReportKeys + key
                                    reportUncertain = true
                                    reportMessage = e.message ?: "结果未确认，请勿重复提交。"
                                } catch (e: HanimeReportRejectedException) {
                                    reportMessage = e.message ?: "站点拒绝了举报，可以重试。"
                                } catch (e: Exception) {
                                    reportMessage =
                                        "请求尚未提交，可以重试。${e.message.orEmpty()}".trim()
                                } finally {
                                    reporting = false
                                }
                            }
                        }
                    ) {
                        Text(if (reporting) "提交中" else "提交举报")
                    }
                }
            },
            dismissButton = {
                if (!reportUncertain) {
                    TextButton(enabled = !reporting, onClick = { reportTarget = null }) { Text("取消") }
                }
            }
        )
    }
    Column(modifier) {
        Row(Modifier.padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(if (total > 0) "$total 条" else "讨论", Modifier.weight(1f),
                style = MaterialTheme.typography.titleMedium)
            if (publish != null) TextButton(onClick = { compose(null) }) { Text("写评论") }
            Box {
                TextButton(onClick = { sortMenuOpen = true }) { Text(sort.label) }
                DropdownMenu(expanded = sortMenuOpen, onDismissRequest = { sortMenuOpen = false }) {
                    sortOptions.distinct().forEach { option ->
                        DropdownMenuItem(
                            text = { Text(option.label) },
                            onClick = { sort = option; sortMenuOpen = false }
                        )
                    }
                }
            }
        }
        voteError?.let { message ->
            Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(message, Modifier.weight(1f), color = MaterialTheme.colorScheme.error)
                TextButton(onClick = { voteError = null; refreshComments() }) {
                    Icon(Icons.Default.Refresh, null)
                    Text("刷新评论")
                }
            }
        }
        val shown = remember(comments, sort) { sortDiscussionPosts(comments, sort) }
        LazyColumn(Modifier.fillMaxWidth().weight(1f), contentPadding = PaddingValues(12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            items(shown, key = { it.id }) { comment ->
                Column {
                    Row(verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        comment.avatarUrl?.takeIf(String::isNotBlank)?.let { avatar ->
                            AsyncImage(
                                model = avatar,
                                contentDescription = "${comment.author}头像",
                                modifier = Modifier.size(36.dp).clip(CircleShape),
                                contentScale = ContentScale.Crop
                            )
                        }
                        Column(Modifier.weight(1f)) {
                            CommentText(comment)
                            VoteSummary(comment)
                        }
                    }
                    if (vote != null && comment.hanimeVote != null) {
                        Row {
                            TextButton(
                                enabled = votingId != comment.id,
                                onClick = {
                                    votingId = comment.id
                                    voteError = null
                                    scope.launch {
                                        try {
                                            val updated = vote(comment, true)
                                            comments = comments.map { if (it.id == comment.id) updated else it }
                                        } catch (e: CancellationException) {
                                            throw e
                                        } catch (e: Exception) {
                                            voteError = e.message ?: "点赞失败"
                                        } finally {
                                            votingId = null
                                        }
                                    }
                                }
                            ) {
                                Icon(Icons.Default.ThumbUp, contentDescription = null)
                                Text(if (comment.hanimeVote.liked) "取消赞" else "赞")
                            }
                            TextButton(
                                enabled = votingId != comment.id,
                                onClick = {
                                    votingId = comment.id
                                    voteError = null
                                    scope.launch {
                                        try {
                                            val updated = vote(comment, false)
                                            comments = comments.map { if (it.id == comment.id) updated else it }
                                        } catch (e: CancellationException) {
                                            throw e
                                        } catch (e: Exception) {
                                            voteError = e.message ?: "点踩失败"
                                        } finally {
                                            votingId = null
                                        }
                                    }
                                }
                            ) {
                                Icon(Icons.Default.ThumbDown, contentDescription = null)
                                Text(if (comment.hanimeVote.disliked) "取消踩" else "踩")
                            }
                        }
                    }
                    if (publish != null) TextButton(onClick = { compose(comment) }) { Text("回复") }
                    val reportKey = comment.reportKey
                    if (report != null && reportKey != null) {
                        val locked = reportKey in lockedReportKeys
                        TextButton(enabled = !locked, onClick = {
                            reportTarget = comment
                            selectedReportReason = null
                            reportUncertain = false
                            reportMessage = null
                        }) { Text(if (locked) "举报结果未确认" else "举报") }
                    }
                    if (comment.replies?.isEmpty() != true ||
                        !repliesByParent[comment.hanimeReplyTargetId].isNullOrEmpty()
                    ) {
                        val scope = rememberCoroutineScope()
                        var replies by remember(comment.id, repliesByParent[comment.hanimeReplyTargetId]) {
                            mutableStateOf(repliesByParent[comment.hanimeReplyTargetId] ?: comment.replies)
                        }
                        var expanded by remember(comment.id, expandedReplyParents.contains(comment.hanimeReplyTargetId)) {
                            mutableStateOf(expandedReplyParents.contains(comment.hanimeReplyTargetId))
                        }
                        var busy by remember { mutableStateOf(false) }
                        var failed by remember { mutableStateOf(false) }
                        TextButton(enabled = !busy, onClick = {
                            if (replies != null) {
                                expanded = !expanded
                                expandedReplyParents = if (expanded) {
                                    expandedReplyParents + comment.hanimeReplyTargetId
                                } else {
                                    expandedReplyParents - comment.hanimeReplyTargetId
                                }
                            } else scope.launch {
                                busy = true
                                failed = false
                                try {
                                    replies = loadReplies(comment.hanimeReplyTargetId).also {
                                        repliesByParent = repliesByParent + (comment.hanimeReplyTargetId to it)
                                    }
                                    expanded = true
                                    expandedReplyParents = expandedReplyParents + comment.hanimeReplyTargetId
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
                            TextButton(enabled = !busy, onClick = {
                                scope.launch {
                                    busy = true
                                    failed = false
                                    try {
                                        replies = loadReplies(comment.hanimeReplyTargetId).also {
                                            repliesByParent = repliesByParent + (comment.hanimeReplyTargetId to it)
                                        }
                                    } catch (e: CancellationException) {
                                        throw e
                                    } catch (_: Exception) {
                                        failed = true
                                    } finally {
                                        busy = false
                                    }
                                }
                            }) {
                                Icon(Icons.Default.Refresh, null)
                                Text(if (failed) "重试核对回复" else "刷新回复")
                            }
                            if (replies.isNullOrEmpty()) Text("暂无回复")
                            replies.orEmpty().forEach { reply ->
                                Row(verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                    reply.avatarUrl?.takeIf(String::isNotBlank)?.let { avatar ->
                                        AsyncImage(
                                            model = avatar,
                                            contentDescription = "${reply.author}头像",
                                            modifier = Modifier.size(32.dp).clip(CircleShape),
                                            contentScale = ContentScale.Crop
                                        )
                                    }
                                    Column(Modifier.weight(1f)) {
                                        CommentText(reply)
                                        VoteSummary(reply)
                                    }
                                }
                                if (vote != null && reply.hanimeVote != null) {
                                    Row {
                                        TextButton(
                                            enabled = votingId != reply.id,
                                            onClick = {
                                                votingId = reply.id
                                                voteError = null
                                                scope.launch {
                                                    try {
                                                        val updated = vote(reply, true)
                                                        replies = replies.orEmpty().map {
                                                            if (it.id == reply.id) updated else it
                                                        }
                                                    } catch (e: CancellationException) {
                                                        throw e
                                                    } catch (e: Exception) {
                                                        voteError = e.message ?: "点赞失败"
                                                    } finally {
                                                        votingId = null
                                                    }
                                                }
                                            }
                                        ) {
                                            Icon(Icons.Default.ThumbUp, contentDescription = null)
                                            Text(if (reply.hanimeVote.liked) "取消赞" else "赞")
                                        }
                                        TextButton(
                                            enabled = votingId != reply.id,
                                            onClick = {
                                                votingId = reply.id
                                                voteError = null
                                                scope.launch {
                                                    try {
                                                        val updated = vote(reply, false)
                                                        replies = replies.orEmpty().map {
                                                            if (it.id == reply.id) updated else it
                                                        }
                                                    } catch (e: CancellationException) {
                                                        throw e
                                                    } catch (e: Exception) {
                                                        voteError = e.message ?: "点踩失败"
                                                    } finally {
                                                        votingId = null
                                                    }
                                                }
                                            }
                                        ) {
                                            Icon(Icons.Default.ThumbDown, contentDescription = null)
                                            Text(if (reply.hanimeVote.disliked) "取消踩" else "踩")
                                        }
                                    }
                                }
                                val reportKey = reply.reportKey
                                if (report != null && reportKey != null) {
                                    val locked = reportKey in lockedReportKeys
                                    TextButton(enabled = !locked, onClick = {
                                        reportTarget = reply
                                        selectedReportReason = null
                                        reportUncertain = false
                                        reportMessage = null
                                    }) {
                                        Text(if (locked) "举报结果未确认" else "举报")
                                    }
                                }
                            }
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
private fun VoteSummary(comment: DiscussionPost) {
    if (comment.voteUpCount == null && comment.voteDownCount == null) return
    Text(
        buildList {
            comment.voteUpCount?.let { add("赞 $it") }
            comment.voteDownCount?.let { add("踩 $it") }
        }.joinToString(" · "),
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant
    )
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
