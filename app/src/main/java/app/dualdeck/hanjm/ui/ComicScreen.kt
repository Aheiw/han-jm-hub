package app.dualdeck.hanjm.ui

import android.graphics.Bitmap
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import kotlinx.coroutines.CancellationException
import app.dualdeck.hanjm.data.ChapterSummary
import app.dualdeck.hanjm.data.ComicDetail
import app.dualdeck.hanjm.data.ComicSearchPage
import app.dualdeck.hanjm.data.ComicSummary
import app.dualdeck.hanjm.data.JmRepository

private const val ROUTE_SEARCH = "search"
private const val ROUTE_DETAIL = "detail"
private const val ROUTE_READER = "reader"

@Composable
fun ComicScreen(modifier: Modifier = Modifier) {
    var route by rememberSaveable { mutableStateOf(ROUTE_SEARCH) }
    var query by rememberSaveable { mutableStateOf("") }
    var submittedQuery by rememberSaveable { mutableStateOf("") }
    var hasSearched by rememberSaveable { mutableStateOf(false) }
    var page by rememberSaveable { mutableIntStateOf(1) }
    var selectedId by rememberSaveable { mutableStateOf("") }
    var selectedTitle by rememberSaveable { mutableStateOf("") }
    var selectedChapterId by rememberSaveable { mutableStateOf("") }
    var resultPage by remember { mutableStateOf<ComicSearchPage?>(null) }
    var album by remember { mutableStateOf<ComicDetail?>(null) }
    var readerImages by remember {
        mutableStateOf<List<io.github.jukomu.jmcomic.api.model.JmImage>>(emptyList())
    }
    var loading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    BackHandler(enabled = route != ROUTE_SEARCH) {
        route = if (route == ROUTE_READER) ROUTE_DETAIL else ROUTE_SEARCH
    }

    LaunchedEffect(route, selectedId, selectedChapterId) {
        when (route) {
            ROUTE_DETAIL -> {
                loading = true
                error = null
                album = runCatching { JmRepository.album(selectedId) }
                    .onFailure { error = "作品详情暂时无法载入" }
                    .getOrNull()
                loading = false
            }
            ROUTE_READER -> {
                loading = true
                error = null
                readerImages = runCatching { JmRepository.chapterImages(selectedChapterId) }
                    .onFailure { error = "章节暂时无法载入" }
                    .getOrDefault(emptyList())
                loading = false
            }
        }
    }

    LaunchedEffect(route, hasSearched, submittedQuery, page, resultPage == null) {
        if (route == ROUTE_SEARCH && hasSearched && submittedQuery.isNotBlank() && resultPage == null) {
            loading = true
            error = null
            resultPage = runCatching { JmRepository.search(submittedQuery, page) }
                .onFailure { error = "搜索暂时不可用，请稍后重试" }
                .getOrNull()
            loading = false
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(56.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (route != ROUTE_SEARCH) {
                IconButton(
                    onClick = {
                        route = if (route == ROUTE_READER) ROUTE_DETAIL else ROUTE_SEARCH
                    }
                ) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回")
                }
            }
            Text(
                text = when (route) {
                    ROUTE_READER -> selectedTitle
                    ROUTE_DETAIL -> album?.title ?: selectedTitle
                    else -> "JM 漫画"
                },
                modifier = Modifier.weight(1f),
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }

        when (route) {
            ROUTE_SEARCH -> SearchContent(
                query = query,
                onQueryChange = { query = it },
                resultPage = resultPage,
                loading = loading,
                error = error,
                onSearch = {
                    val normalized = query.trim()
                    if (normalized.isNotEmpty()) {
                        query = normalized
                        submittedQuery = normalized
                        page = 1
                        hasSearched = true
                        error = null
                        resultPage = null
                    }
                },
                onPageChange = { nextPage ->
                    page = nextPage
                    resultPage = null
                },
                onSelect = { item ->
                    selectedId = item.id
                    selectedTitle = item.title
                    album = null
                    route = ROUTE_DETAIL
                }
            )
            ROUTE_DETAIL -> DetailContent(
                album = album,
                loading = loading,
                error = error,
                onSelectChapter = { chapter ->
                    selectedChapterId = chapter.id
                    selectedTitle = chapter.title.ifBlank { selectedTitle }
                    route = ROUTE_READER
                }
            )
            ROUTE_READER -> ReaderContent(
                title = selectedTitle,
                images = readerImages,
                loading = loading,
                error = error
            )
        }
    }
}

@Composable
private fun SearchContent(
    query: String,
    onQueryChange: (String) -> Unit,
    resultPage: ComicSearchPage?,
    loading: Boolean,
    error: String?,
    onSearch: () -> Unit,
    onPageChange: (Int) -> Unit,
    onSelect: (ComicSummary) -> Unit
) {
    OutlinedTextField(
        value = query,
        onValueChange = onQueryChange,
        modifier = Modifier.fillMaxWidth(),
        placeholder = { Text("搜索漫画") },
        singleLine = true,
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        keyboardActions = KeyboardActions(onSearch = { onSearch() }),
        trailingIcon = {
            IconButton(onClick = onSearch) {
                Icon(Icons.Default.Search, contentDescription = "搜索")
            }
        }
    )
    Spacer(Modifier.height(12.dp))
    when {
        loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            CircularProgressIndicator()
        }
        error != null -> CenterMessage(error)
        resultPage == null -> Spacer(Modifier.height(1.dp))
        resultPage.items.isEmpty() -> CenterMessage("没有找到作品")
        else -> {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(resultPage.items, key = { it.id }) { item ->
                    SearchResultRow(item = item, onClick = { onSelect(item) })
                }
                item {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 12.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Button(
                            onClick = { onPageChange(resultPage.page - 1) },
                            enabled = resultPage.page > 1
                        ) { Text("上一页") }
                        Text("${resultPage.page} / ${resultPage.totalPages.coerceAtLeast(1)}")
                        Button(
                            onClick = { onPageChange(resultPage.page + 1) },
                            enabled = resultPage.page < resultPage.totalPages
                        ) { Text("下一页") }
                    }
                }
            }
        }
    }
}

@Composable
private fun SearchResultRow(item: ComicSummary, onClick: () -> Unit) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(4.dp),
        color = MaterialTheme.colorScheme.surface
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 112.dp)
                .padding(8.dp)
        ) {
            AsyncImage(
                model = item.coverUrl,
                contentDescription = "${item.title}封面",
                modifier = Modifier
                    .width(72.dp)
                    .height(96.dp),
                contentScale = ContentScale.Crop
            )
            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(start = 12.dp, top = 2.dp),
                verticalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                Text(item.title, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(
                    item.authors.joinToString().ifBlank { "作者未知" },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    item.tags.take(4).joinToString(" · "),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.secondary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun DetailContent(
    album: ComicDetail?,
    loading: Boolean,
    error: String?,
    onSelectChapter: (ChapterSummary) -> Unit
) {
    when {
        loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            CircularProgressIndicator()
        }
        error != null -> CenterMessage(error)
        album == null -> CenterMessage("作品详情不可用")
        else -> Column(modifier = Modifier.fillMaxSize()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 12.dp)
            ) {
                AsyncImage(
                    model = album.coverUrl,
                    contentDescription = "${album.title}封面",
                    modifier = Modifier
                        .width(112.dp)
                        .height(150.dp),
                    contentScale = ContentScale.Crop
                )
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .padding(start = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(7.dp)
                ) {
                    Text(
                        album.authors.joinToString().ifBlank { "作者未知" },
                        style = MaterialTheme.typography.bodyMedium
                    )
                    Text(
                        album.tags.take(8).joinToString(" · "),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.secondary,
                        maxLines = 4,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        album.description.ifBlank { " " },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 4,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            Text(
                "章节 · ${album.chapters.size}",
                modifier = Modifier.padding(vertical = 8.dp),
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold
            )
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                items(album.chapters, key = { it.id }) { chapter ->
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onSelectChapter(chapter) },
                        color = MaterialTheme.colorScheme.surface,
                        shape = RoundedCornerShape(4.dp)
                    ) {
                        Text(
                            chapter.title.ifBlank { "第 ${chapter.sortOrder} 章" },
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 14.dp),
                            style = MaterialTheme.typography.bodyMedium,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ReaderContent(
    title: String,
    images: List<io.github.jukomu.jmcomic.api.model.JmImage>,
    loading: Boolean,
    error: String?
) {
    when {
        loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            CircularProgressIndicator()
        }
        error != null -> CenterMessage(error)
        images.isEmpty() -> CenterMessage("此章节没有可显示的页面")
        else -> LazyColumn(
            modifier = Modifier.fillMaxSize(),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            items(images, key = { "${it.photoId()}/${it.filename()}" }) { image ->
                ReaderImage(image = image, title = title)
            }
        }
    }
}

@Composable
private fun ReaderImage(image: io.github.jukomu.jmcomic.api.model.JmImage, title: String) {
    val requestedWidth = LocalWindowInfo.current.containerSize.width.coerceAtLeast(1)
    val result by produceState<Result<Bitmap>?>(
        initialValue = null,
        key1 = image.photoId(),
        key2 = image.filename(),
        key3 = requestedWidth
    ) {
        value = try {
            Result.success(JmRepository.imageBitmap(image, requestedWidth))
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            Result.failure(error)
        }
    }

    val bitmap = result?.getOrNull()
    if (result == null) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(230.dp),
            contentAlignment = Alignment.Center
        ) {
            CircularProgressIndicator(modifier = Modifier.size(24.dp))
        }
    } else if (bitmap == null) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(120.dp),
            contentAlignment = Alignment.Center
        ) {
            Text("页面暂时无法载入", color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    } else {
        Image(
            bitmap = bitmap.asImageBitmap(),
            contentDescription = "$title 第${image.sortOrder()}页",
            modifier = Modifier.fillMaxWidth(),
            contentScale = ContentScale.FillWidth
        )
    }
}

@Composable
private fun CenterMessage(message: String) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .padding(24.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(message, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
