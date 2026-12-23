/*
 * Native adaptation of Han1meViewer account and playlist screens at
 * 4fd85bfed9ac7bd36df6b6cb0a9b0ee3162da122, Apache-2.0.
 */
package app.dualdeck.hanjm.ui

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import app.dualdeck.hanjm.R
import app.dualdeck.hanjm.data.*
import coil3.compose.AsyncImage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

@Composable
internal fun HanimeAccountDialog(
    repository: HanimeRepository,
    initialOwner: String?,
    onDismiss: () -> Unit,
    onWebsite: (String) -> Unit,
    onAccountChanged: (String?) -> Unit
) {
    val scope = rememberCoroutineScope()
    var owner by remember { mutableStateOf(initialOwner) }
    var profile by remember { mutableStateOf<HanimeAccountProfile?>(null) }
    var refresh by remember { mutableIntStateOf(0) }
    var busy by remember { mutableStateOf(false) }
    var uncertain by remember { mutableStateOf(false) }
    var needsPasswordConfirmation by remember { mutableStateOf(false) }
    var needsAvatarConfirmation by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var status by remember { mutableStateOf<String?>(null) }
    var email by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var cookie by remember { mutableStateOf("") }
    var name by remember { mutableStateOf("") }
    var oldPassword by remember { mutableStateOf("") }
    var newPassword by remember { mutableStateOf("") }
    var confirmPassword by remember { mutableStateOf("") }
    var manualCookies by rememberSaveable { mutableStateOf(false) }
    var editingPassword by rememberSaveable { mutableStateOf(false) }
    var confirmLogout by remember { mutableStateOf(false) }
    var avatarSource by remember { mutableStateOf<Uri?>(null) }

    fun submit(action: suspend () -> Unit) {
        if (busy || uncertain) return
        busy = true
        error = null
        status = null
        scope.launch {
            try { action() }
            catch (e: CancellationException) { throw e }
            catch (e: Exception) {
                uncertain = e is HanimeMutationUncertainException
                error = e.message ?: "账号操作失败"
            } finally { busy = false }
        }
    }

    LaunchedEffect(owner, refresh) {
        profile = null
        val id = owner ?: return@LaunchedEffect
        busy = true
        error = null
        status = null
        try {
            val reviews = repository.reconcileAccountMutations(id)
            needsPasswordConfirmation = reviews.any {
                it.key == "$id:password" && it.resolution == HanimeMutationResolution.UNKNOWN
            }
            needsAvatarConfirmation = reviews.any {
                it.key == "$id:avatar" && it.resolution == HanimeMutationResolution.UNKNOWN
            }
            uncertain = reviews.any { it.resolution == HanimeMutationResolution.UNKNOWN }
            profile = repository.accountProfile(id)
            name = checkNotNull(profile).name
            if (reviews.isNotEmpty()) {
                status = reviews.joinToString("；") {
                    when (it.resolution) {
                        HanimeMutationResolution.APPLIED -> "${it.label}已确认完成"
                        HanimeMutationResolution.NOT_APPLIED -> "${it.label}未生效，可以安全重试"
                        HanimeMutationResolution.UNKNOWN -> "${it.label}仍无法确认"
                    }
                }
            }
        } catch (e: CancellationException) { throw e }
        catch (e: Exception) {
            uncertain = repository.hasUnresolvedAccountMutations(id)
            error = e.message ?: "读取账号失败，待核对操作仍被锁定"
        }
        finally { busy = false }
    }
    val avatar = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null && owner != null) avatarSource = uri
    }
    avatarSource?.let { source ->
        HanimeAvatarCrop(source, onDismiss = { avatarSource = null }, onCropped = { bytes ->
            avatarSource = null
            val id = owner
            if (id != null) submit {
                profile = repository.updateAccountAvatar(id, bytes, "image/jpeg")
                status = "头像已更新"
                onAccountChanged(id)
            }
        })
    }

    if (confirmLogout) AlertDialog(
        onDismissRequest = { confirmLogout = false },
        title = { Text("退出 Han1me 账号？") },
        confirmButton = {
            TextButton(onClick = {
                repository.logout()
                owner = null
                profile = null
                cookie = ""
                password = ""
                oldPassword = ""
                newPassword = ""
                confirmPassword = ""
                avatarSource = null
                uncertain = false
                needsPasswordConfirmation = false
                needsAvatarConfirmation = false
                confirmLogout = false
                status = "已退出"
                onAccountChanged(null)
            }) { Text("退出登录") }
        },
        dismissButton = { TextButton({ confirmLogout = false }) { Text("取消") } }
    )

    Dialog(onDismissRequest = { if (!busy) onDismiss() }) {
        Surface(shape = MaterialTheme.shapes.medium) {
            Column(
                Modifier.widthIn(max = 560.dp).fillMaxWidth().heightIn(max = 680.dp)
                    .testTag("hanime_account_dialog")
            ) {
                Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp, top = 8.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Text(if (owner == null) "登录 Han1me" else "Han1me 账号",
                        Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
                    IconButton(enabled = !busy, onClick = onDismiss) { Icon(Icons.Default.Close, "关闭账号") }
                }
                if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                Column(Modifier.verticalScroll(rememberScrollState()).padding(20.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    val id = owner
                    if (id == null) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            FilterChip(!manualCookies, { manualCookies = false }, { Text("邮箱密码") }, enabled = !busy)
                            FilterChip(manualCookies, { manualCookies = true }, { Text("Cookie") }, enabled = !busy)
                        }
                        if (manualCookies) {
                            OutlinedTextField(cookie, { cookie = it }, label = { Text("Cookie") },
                                modifier = Modifier.fillMaxWidth(), enabled = !busy, minLines = 3, maxLines = 6,
                                visualTransformation = PasswordVisualTransformation())
                        } else {
                            OutlinedTextField(email, { email = it }, label = { Text("邮箱") },
                                modifier = Modifier.fillMaxWidth(), enabled = !busy, singleLine = true,
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email))
                            HanimePasswordField(password, { password = it }, "密码", enabled = !busy)
                            HanimePasswordResetButton(enabled = !busy, onOpen = {
                                onDismiss()
                                onWebsite("${HANIME_HOME_URL}password/reset")
                            })
                        }
                        Button(enabled = !busy && if (manualCookies) cookie.isNotBlank()
                            else email.isNotBlank() && password.isNotBlank(),
                            onClick = { submit {
                                val loggedIn = if (manualCookies) repository.useManualCookies(cookie)
                                    else repository.nativeLogin(email, password)
                                password = ""
                                cookie = ""
                                owner = loggedIn
                                uncertain = false
                                onAccountChanged(loggedIn)
                            } }) {
                            Icon(Icons.Default.Login, null)
                            Spacer(Modifier.width(8.dp))
                            Text("登录")
                        }
                        TextButton(onClick = { onDismiss(); onWebsite("${HANIME_HOME_URL}login") }) {
                            Icon(Icons.AutoMirrored.Filled.OpenInNew, null)
                            Spacer(Modifier.width(8.dp))
                            Text("网页登录")
                        }
                    } else {
                        Text("ID $id", style = MaterialTheme.typography.labelLarge)
                        val data = profile
                        if (data != null) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                Box(
                                    Modifier.size(72.dp).clip(CircleShape)
                                        .background(MaterialTheme.colorScheme.surfaceVariant),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(Icons.Default.AccountCircle, null, Modifier.size(48.dp))
                                    AsyncImage(
                                        model = data.avatar.takeIf(String::isNotBlank),
                                        contentDescription = "${data.name} 的头像",
                                        modifier = Modifier.fillMaxSize().testTag("hanime_account_avatar"),
                                        contentScale = ContentScale.Crop,
                                        placeholder = painterResource(R.drawable.h_chan_loading)
                                    )
                                }
                                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Text(data.name, style = MaterialTheme.typography.titleMedium,
                                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text("订阅者 ${data.subscriberCount} · 投稿 ${data.videoCount}",
                                        style = MaterialTheme.typography.bodySmall)
                                    data.joinedLabel?.let {
                                        Text(it, style = MaterialTheme.typography.bodySmall)
                                    }
                                }
                            }
                            Text(data.email)
                            OutlinedTextField(name, { name = it }, label = { Text("昵称") },
                                modifier = Modifier.fillMaxWidth(), singleLine = true, enabled = !busy)
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                TextButton(enabled = !busy && !uncertain && name.isNotBlank(), onClick = { submit {
                                    profile = repository.updateAccountName(id, name)
                                    status = "昵称已更新"
                                    onAccountChanged(id)
                                } }) { Icon(Icons.Default.Save, null); Spacer(Modifier.width(6.dp)); Text("保存昵称") }
                                TextButton(enabled = !busy && !uncertain, onClick = { avatar.launch("image/*") }) {
                                    Icon(Icons.Default.AddPhotoAlternate, null)
                                    Spacer(Modifier.width(6.dp)); Text("更换头像")
                                }
                            }
                            TextButton(enabled = !busy, onClick = { editingPassword = !editingPassword }) {
                                Icon(Icons.Default.Password, null); Spacer(Modifier.width(6.dp)); Text("修改密码")
                            }
                            if (editingPassword) {
                                HanimePasswordField(oldPassword, { oldPassword = it }, "原密码", enabled = !busy)
                                HanimePasswordField(newPassword, { newPassword = it }, "新密码", enabled = !busy)
                                HanimePasswordField(confirmPassword, { confirmPassword = it }, "确认新密码", enabled = !busy)
                                HanimePasswordResetButton(enabled = !busy, onOpen = {
                                    onDismiss()
                                    onWebsite("${HANIME_HOME_URL}password/reset")
                                })
                                Button(enabled = !busy && !uncertain && oldPassword.isNotBlank() &&
                                    newPassword.isNotBlank() && newPassword == confirmPassword, onClick = { submit {
                                        repository.updateAccountPassword(id, oldPassword, newPassword, confirmPassword)
                                        oldPassword = ""; newPassword = ""; confirmPassword = ""
                                        editingPassword = false
                                        status = "密码已更新"
                                    } }) { Text("保存密码") }
                            }
                            if (needsPasswordConfirmation) {
                                Text(
                                    "网站无法读取密码是否已更改。请先到网页登录测试，再明确选择结果；在此之前不会允许再次提交。",
                                    color = MaterialTheme.colorScheme.error
                                )
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    TextButton(enabled = !busy, onClick = {
                                        repository.confirmUncertainPassword(id)
                                        needsPasswordConfirmation = false
                                        uncertain = repository.hasUnresolvedAccountMutations(id)
                                        oldPassword = ""; newPassword = ""; confirmPassword = ""
                                        editingPassword = false
                                        error = null
                                        status = "已按你的确认记录：新密码已生效"
                                    }) { Text("我已确认新密码生效") }
                                    TextButton(enabled = !busy, onClick = {
                                        repository.confirmUncertainPassword(id)
                                        needsPasswordConfirmation = false
                                        uncertain = repository.hasUnresolvedAccountMutations(id)
                                        status = "已按你的确认记录：密码未更改，可以重试"
                                    }) { Text("我已确认密码未更改") }
                                }
                            }
                            if (needsAvatarConfirmation) {
                                Text("网站仍使用同一头像地址，暂时无法自动确认更换结果。",
                                    color = MaterialTheme.colorScheme.error)
                                TextButton(enabled = !busy, onClick = {
                                    repository.confirmUncertainAvatar(id)
                                    needsAvatarConfirmation = false
                                    uncertain = repository.hasUnresolvedAccountMutations(id)
                                    error = null
                                    status = "已记录你核对过头像，可以继续操作"
                                }) { Text("我已在网页核对头像") }
                            }
                            if (needsPasswordConfirmation || needsAvatarConfirmation) {
                                TextButton(enabled = !busy, onClick = {
                                    onDismiss()
                                    onWebsite("${HANIME_HOME_URL}user/$id/edit")
                                }) { Text("打开网页核对") }
                            }
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            TextButton(enabled = !busy, onClick = { refresh++ }) {
                                Icon(Icons.Default.Refresh, null); Spacer(Modifier.width(6.dp)); Text("刷新账号")
                            }
                            TextButton(enabled = !busy, onClick = { confirmLogout = true }) {
                                Icon(Icons.Default.Logout, null); Spacer(Modifier.width(6.dp)); Text("退出登录")
                            }
                        }
                    }
                    error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                    status?.let { Text(it, color = MaterialTheme.colorScheme.primary) }
                }
            }
        }
    }
}

@Composable
private fun HanimePasswordField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    enabled: Boolean
) {
    var visible by remember { mutableStateOf(false) }
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        label = { Text(label) },
        modifier = Modifier.fillMaxWidth(),
        enabled = enabled,
        singleLine = true,
        visualTransformation = if (visible) VisualTransformation.None else PasswordVisualTransformation(),
        keyboardOptions = KeyboardOptions(
            keyboardType = if (visible) KeyboardType.Text else KeyboardType.Password
        ),
        trailingIcon = {
            IconButton(enabled = enabled, onClick = { visible = !visible }) {
                Icon(
                    if (visible) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                    if (visible) "隐藏$label" else "显示$label"
                )
            }
        }
    )
}

@Composable
private fun HanimePasswordResetButton(enabled: Boolean, onOpen: () -> Unit) {
    TextButton(enabled = enabled, onClick = onOpen) {
        Icon(Icons.Default.Info, null)
        Spacer(Modifier.width(6.dp))
        Text("忘记密码")
    }
}

@Composable
internal fun HanimePlaylistEditor(
    title: String,
    description: String,
    existing: Boolean,
    onDismiss: () -> Unit,
    onSave: suspend (String, String) -> Unit,
    onDelete: (suspend () -> Unit)? = null,
    onReconcile: (suspend () -> List<HanimeMutationReview>)? = null,
    onReconciled: () -> Unit = {},
    onSaved: () -> Unit
) {
    var editedTitle by remember { mutableStateOf(title) }
    var editedDescription by remember { mutableStateOf(description) }
    var busy by remember { mutableStateOf(false) }
    var uncertain by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var deleting by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    fun submit(delete: Boolean) {
        if (busy || uncertain) return
        busy = true
        error = null
        scope.launch {
            try {
                if (delete) checkNotNull(onDelete).invoke() else onSave(editedTitle, editedDescription)
                onSaved()
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) {
                uncertain = e is HanimeMutationUncertainException
                error = e.message ?: "播放列表操作失败"
            } finally { busy = false }
        }
    }
    if (deleting) AlertDialog(onDismissRequest = { deleting = false },
        title = { Text("删除播放列表？") }, text = { Text(editedTitle) },
        confirmButton = { TextButton({ deleting = false; submit(true) }) { Text("删除") } },
        dismissButton = { TextButton({ deleting = false }) { Text("取消") } })
    AlertDialog(
        onDismissRequest = { if (!busy) onDismiss() },
        title = { Text(if (existing) "编辑播放列表" else "新建播放列表") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()).testTag("hanime_playlist_editor"),
                verticalArrangement = Arrangement.spacedBy(12.dp)) {
                if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                OutlinedTextField(editedTitle, { editedTitle = it }, label = { Text("列表名称") },
                    modifier = Modifier.fillMaxWidth(), enabled = !busy && !uncertain, singleLine = true)
                OutlinedTextField(editedDescription, { editedDescription = it }, label = { Text("描述") },
                    modifier = Modifier.fillMaxWidth(), enabled = !busy && !uncertain, minLines = 2, maxLines = 5)
                if (onDelete != null) TextButton(enabled = !busy && !uncertain, onClick = { deleting = true }) {
                    Icon(Icons.Default.Delete, null); Spacer(Modifier.width(6.dp)); Text("删除列表")
                }
                if (uncertain && onReconcile != null) {
                    TextButton(enabled = !busy, onClick = {
                        busy = true
                        scope.launch {
                            try {
                                val reviews = onReconcile()
                                uncertain = reviews.any {
                                    it.resolution == HanimeMutationResolution.UNKNOWN
                                }
                                error = reviews.filter {
                                    it.resolution == HanimeMutationResolution.UNKNOWN
                                }.joinToString("；") { "${it.label}仍无法确认" }.ifBlank { null }
                                if (!uncertain) onReconciled()
                            } catch (e: CancellationException) { throw e }
                            catch (e: Exception) {
                                error = e.message ?: "核对失败，请稍后重试"
                            } finally { busy = false }
                        }
                    }) { Text("核对操作结果") }
                }
                error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            }
        },
        confirmButton = { TextButton(enabled = !busy && !uncertain && editedTitle.isNotBlank(),
            onClick = { submit(false) }) { Text(if (existing) "保存" else "新建") } },
        dismissButton = { TextButton(enabled = !busy, onClick = onDismiss) { Text("取消") } }
    )
}

@Composable
internal fun HanimeAccountShelf(
    repository: HanimeRepository,
    initialOwner: String?,
    shelf: VideoShelf,
    page: Int,
    playlistCode: String?,
    playlistTitle: String,
    grid: LazyGridState,
    modifier: Modifier,
    onBack: () -> Unit,
    onPage: (Int) -> Unit,
    onPlaylist: (PlaylistChoice) -> Unit,
    onTitle: (String) -> Unit,
    onWebsite: (String) -> Unit,
    onVideo: (HanimeVideoItem) -> Unit,
    onArtist: (String) -> Unit = {}
) {
    var owner by remember(initialOwner) { mutableStateOf(initialOwner) }
    var sort by rememberSaveable(initialOwner, shelf) { mutableStateOf(HanimeHistorySort.LATEST) }
    var sortMenu by remember { mutableStateOf(false) }
    var generation by remember { mutableIntStateOf(0) }
    var result by remember(initialOwner, shelf, page, playlistCode, sort) { mutableStateOf<HanimeSearchPage?>(null) }
    var directory by remember(initialOwner, shelf, page, playlistCode) { mutableStateOf<List<PlaylistChoice>?>(null) }
    var managed by remember(initialOwner, playlistCode, page) { mutableStateOf<HanimeManagedPlaylist?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var editor by remember { mutableStateOf(false) }
    var pendingRemoval by remember { mutableStateOf<HanimeVideoItem?>(null) }
    var actionUncertain by remember { mutableStateOf(false) }
    var reviewMessage by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(initialOwner, shelf, page, playlistCode, sort, generation) {
        result = null
        directory = null
        managed = null
        error = null
        try {
            val id = owner ?: checkNotNull(repository.profileId()) { "请先登录 Han1me" }.also { owner = it }
            if (shelf == VideoShelf.PLAYLISTS && playlistCode == null) {
                val (entries, pages) = repository.playlists(id, page)
                directory = entries
                result = HanimeSearchPage(emptyList(), pages)
            } else if (playlistCode != null) {
                managed = repository.managedPlaylist(id, playlistCode, page)
                result = checkNotNull(managed).page
                onTitle(checkNotNull(managed).title)
            } else result = repository.shelf(id, shelf, page, historySort = sort)
        } catch (e: CancellationException) { throw e }
        catch (e: Exception) { error = e.message ?: "无法读取账号列表" }
    }
    if (editor && owner != null) HanimePlaylistEditor(
        title = if (playlistCode == null) "" else managed?.title ?: playlistTitle,
        description = managed?.description.orEmpty(),
        existing = playlistCode != null,
        onDismiss = { editor = false },
        onSave = { title, desc ->
            val id = checkNotNull(owner)
            if (playlistCode == null) repository.createPlaylist(id, title, desc)
            else repository.modifyPlaylist(id, playlistCode, title, desc, false)
        },
        onDelete = if (playlistCode == null) null else suspend {
            repository.modifyPlaylist(checkNotNull(owner), playlistCode, playlistTitle, "", true)
            onBack()
        },
        onReconcile = { repository.reconcileAccountMutations(checkNotNull(owner)) },
        onReconciled = { editor = false; generation++ },
        onSaved = { editor = false; generation++ }
    )
    pendingRemoval?.let { item ->
        AlertDialog(onDismissRequest = { pendingRemoval = null },
            title = { Text(if (playlistCode != null) "从播放列表移除？" else "删除这条观看历史？") },
            text = { Text(item.title) },
            confirmButton = { TextButton(onClick = {
                pendingRemoval = null
                busy = true
                scope.launch {
                    try {
                        val id = checkNotNull(owner)
                        if (playlistCode != null) repository.removePlaylistVideo(id, playlistCode, item.videoCode, page)
                        else repository.deleteCloudHistory(id, item.videoCode)
                        generation++
                    } catch (e: CancellationException) { throw e }
                    catch (e: Exception) {
                        actionUncertain = e is HanimeMutationUncertainException
                        error = e.message ?: "删除失败"
                    } finally { busy = false }
                }
            }) { Text("移除") } },
            dismissButton = { TextButton({ pendingRemoval = null }) { Text("取消") } })
    }
    Column(modifier.fillMaxSize().testTag("hanime_account_shelf")) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "返回视频列表") }
            Text(if (playlistCode == null) shelf.title else playlistTitle, Modifier.weight(1f),
                style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (shelf == VideoShelf.PLAYLISTS) {
                IconButton(enabled = !busy && (playlistCode == null || managed != null),
                    onClick = { editor = true }) {
                    Icon(if (playlistCode == null) Icons.Default.Add else Icons.Default.Edit,
                        if (playlistCode == null) "新建播放列表" else "编辑播放列表")
                }
            }
            IconButton(enabled = !busy, onClick = {
                val id = owner
                if (id == null) generation++ else scope.launch {
                    busy = true
                    try {
                        val reviews = repository.reconcileAccountMutations(id)
                        actionUncertain = reviews.any { it.resolution == HanimeMutationResolution.UNKNOWN }
                        reviewMessage = if (reviews.isEmpty()) null else reviews.joinToString("；") {
                            when (it.resolution) {
                                HanimeMutationResolution.APPLIED -> "${it.label}已确认完成"
                                HanimeMutationResolution.NOT_APPLIED -> "${it.label}未生效，可以安全重试"
                                HanimeMutationResolution.UNKNOWN -> "${it.label}仍无法确认"
                            }
                        }
                        generation++
                    } catch (e: CancellationException) { throw e }
                    catch (e: Exception) {
                        actionUncertain = repository.hasUnresolvedAccountMutations(id)
                        reviewMessage = e.message ?: "核对失败，请稍后重试"
                    } finally { busy = false }
                }
            }) { Icon(Icons.Default.Refresh, "刷新列表") }
            IconButton(onClick = { onWebsite(owner?.let {
                HANIME_HOME_URL + if (playlistCode == null) shelf.route(it) else "playlist?list=$playlistCode"
            } ?: "${HANIME_HOME_URL}login") }) { Icon(Icons.AutoMirrored.Filled.OpenInNew, "网页模式") }
        }
        reviewMessage?.let {
            Text(it, Modifier.padding(horizontal = 12.dp),
                color = if (actionUncertain) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary)
        }
        if (shelf == VideoShelf.HISTORY || shelf == VideoShelf.UPLOADS || shelf == VideoShelf.UPLOADING) {
            Box(Modifier.padding(horizontal = 12.dp)) {
                TextButton(onClick = { sortMenu = true }) { Icon(Icons.Default.Sort, null); Text(sort.label) }
                DropdownMenu(sortMenu, { sortMenu = false }) {
                    HanimeHistorySort.entries.forEach { order ->
                        DropdownMenuItem(text = { Text(order.label) }, onClick = {
                            sortMenu = false; sort = order; onPage(1)
                        })
                    }
                }
            }
        }
        managed?.description?.takeIf(String::isNotBlank)?.let { Text(it, Modifier.padding(12.dp)) }
        error?.let { message ->
            Row(Modifier.padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(message, Modifier.weight(1f), color = MaterialTheme.colorScheme.error)
                IconButton(onClick = { generation++ }) { Icon(Icons.Default.Refresh, "重试列表") }
            }
        }
        val data = result
        if (data == null) {
            if (error == null) LinearProgressIndicator(Modifier.fillMaxWidth())
        } else {
            if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            if (directory?.isEmpty() == true) Text("暂无播放列表", Modifier.padding(16.dp))
            if (directory == null && data.items.isEmpty()) {
                Text(if (shelf == VideoShelf.UPLOADING) "暂无审核中影片" else "暂无视频", Modifier.padding(16.dp))
            }
            LazyVerticalGrid(GridCells.Adaptive(LocalCardWidth.current),
                Modifier.weight(1f).padding(horizontal = 12.dp), state = grid,
                horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                if (shelf == VideoShelf.SUBSCRIPTIONS) {
                    item(key = "subscribed_artists", span = { GridItemSpan(maxLineSpan) }) {
                        HanimeSubscriptionArtists(data.subscribedArtists, onArtist)
                    }
                }
                items(directory.orEmpty(), key = PlaylistChoice::code) { entry ->
                    OutlinedButton(onClick = { onPlaylist(entry) }) {
                        Text(entry.title, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    }
                }
                items(data.items, key = HanimeVideoItem::videoCode) { item ->
                    Box {
                        if (shelf == VideoShelf.UPLOADING) {
                            HanimeUploadingCard(item, onClick = { onVideo(item) })
                        } else {
                            HanimeVideoCard(item, onClick = { onVideo(item) })
                        }
                        if (shelf == VideoShelf.HISTORY || managed?.itemIds?.containsKey(item.videoCode) == true) {
                            FilledIconButton(enabled = !busy && !actionUncertain,
                                modifier = Modifier.align(Alignment.TopEnd).padding(4.dp),
                                onClick = { pendingRemoval = item }) {
                                Icon(Icons.Default.Delete, if (playlistCode == null) "删除观看历史" else "移出播放列表")
                            }
                        }
                    }
                }
            }
            if (data.totalPages > 1 || page > 1) Row(Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
                TextButton(enabled = page > 1 && !busy, onClick = { onPage(page - 1) }) { Text("上一页") }
                Text("$page / ${maxOf(page, data.totalPages)}")
                TextButton(enabled = page < data.totalPages && !busy, onClick = { onPage(page + 1) }) { Text("下一页") }
            }
        }
    }
}

@Composable
internal fun HanimeUploadingCard(item: HanimeVideoItem, onClick: () -> Unit) {
    Column {
        Box {
            HanimeVideoCard(
                item,
                onClick = onClick,
                enabled = item.remoteVideoUrl != null
            )
            val status = item.reviewStatus.orEmpty()
            val label = when {
                status.contains("已上傳") -> "已上传"
                status.contains("排隊") -> "排队中"
                status.contains("待處理") -> "待处理"
                status.contains("轉檔") -> "转码中"
                else -> status
            }
            val color = when {
                status.contains("已上傳") -> Color(0xFF27C93F)
                status.contains("排隊") -> Color(0xFFF9A825)
                status.contains("待處理") -> Color(0xFFFF9800)
                status.contains("轉檔") -> Color(0xFF42A5F5)
                else -> MaterialTheme.colorScheme.onSurfaceVariant
            }
            Surface(
                modifier = Modifier.align(Alignment.TopStart).padding(6.dp),
                color = MaterialTheme.colorScheme.surface.copy(alpha = 0.94f),
                shape = MaterialTheme.shapes.extraSmall
            ) {
                Text(label, Modifier.padding(horizontal = 6.dp, vertical = 3.dp),
                    color = color, style = MaterialTheme.typography.labelMedium)
            }
        }
        TextButton(
            enabled = item.remoteVideoUrl != null,
            onClick = onClick,
            modifier = Modifier.align(Alignment.End)
        ) {
            Icon(Icons.Default.PlayArrow, null)
            Text(if (item.remoteVideoUrl == null) "暂不可预览" else "预览")
        }
    }
}
