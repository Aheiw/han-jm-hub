package app.dualdeck.hanjm.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.dualdeck.hanjm.data.ComicLibraryItem

@Composable
internal fun ContinueScreen(
    modifier: Modifier = Modifier,
    latestComic: ComicLibraryItem?,
    hasHanimeResume: Boolean,
    hanimeResumeTitle: String?,
    onContinueComic: (ComicLibraryItem) -> Unit,
    onBrowseComics: () -> Unit,
    onContinueVideo: () -> Unit
) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = 20.dp, vertical = 20.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Text("继续", style = MaterialTheme.typography.headlineSmall)

        ContinueSection(
            title = "漫画阅读",
            itemTitle = latestComic?.title ?: "暂无记录",
            subtitle = latestComic?.let {
                "${it.chapterTitle.ifBlank { "继续阅读" }} · 第 ${it.pageIndex + 1} 页"
            },
            icon = Icons.AutoMirrored.Filled.MenuBook,
            actionLabel = if (latestComic == null) "搜索漫画" else "继续阅读",
            onClick = {
                if (latestComic == null) onBrowseComics()
                else onContinueComic(latestComic)
            }
        )

        ContinueSection(
            title = "Hanime",
            itemTitle = hanimeResumeTitle
                ?: if (hasHanimeResume) "最近访问的页面" else "暂无记录",
            subtitle = null,
            icon = Icons.Default.PlayArrow,
            actionLabel = if (hasHanimeResume) "继续浏览" else "打开网站",
            onClick = onContinueVideo
        )
    }
}

@Composable
private fun ContinueSection(
    title: String,
    itemTitle: String,
    subtitle: String?,
    icon: ImageVector,
    actionLabel: String,
    onClick: () -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            title,
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold
        )
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(4.dp),
            color = MaterialTheme.colorScheme.surface
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 12.dp, end = 8.dp, top = 12.dp, bottom = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Box(
                    modifier = Modifier.size(42.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(
                        itemTitle,
                        style = MaterialTheme.typography.titleSmall,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (subtitle != null) {
                        Text(
                            subtitle,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                Button(onClick = onClick) { Text(actionLabel) }
            }
        }
    }
}
