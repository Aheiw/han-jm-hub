/*
 * Adapted from Han1meViewer SubscriptionContent.kt and ArtistItem.kt.
 * Copyright (c) 2021 Yenaly Liew. Licensed under Apache-2.0.
 */
package app.dualdeck.hanjm.ui

import androidx.compose.foundation.border
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.dualdeck.hanjm.R
import app.dualdeck.hanjm.data.HanimeSubscribedArtist
import coil3.compose.AsyncImage

@Composable
internal fun HanimeSubscriptionArtists(
    artists: List<HanimeSubscribedArtist>,
    onArtist: (String) -> Unit
) {
    val scrollState = rememberScrollState()
    val columnCount = (artists.size + ARTIST_ROWS - 1) / ARTIST_ROWS
    val hasMore by remember(scrollState, columnCount) {
        derivedStateOf { columnCount > 0 && scrollState.value < scrollState.maxValue }
    }

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "订阅作者 ${artists.size}",
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurface
            )
            if (hasMore) {
                Text(
                    text = "滑动查看更多  →",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        Box(Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(scrollState)
                    .padding(end = 28.dp, bottom = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                repeat(columnCount) { column ->
                    Column(
                        modifier = Modifier.width(72.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        repeat(ARTIST_ROWS) { row ->
                            val artist = artists.getOrNull(column * ARTIST_ROWS + row)
                            if (artist == null) {
                                Spacer(Modifier.size(width = 72.dp, height = 76.dp))
                            } else {
                                ArtistItem(artist, onClick = { onArtist(artist.name) })
                            }
                        }
                    }
                }
            }
            if (hasMore) {
                Box(
                    modifier = Modifier
                        .align(Alignment.CenterEnd)
                        .width(32.dp)
                        .fillMaxHeight()
                        .background(
                            Brush.horizontalGradient(
                                colors = listOf(
                                    Color.Transparent,
                                    MaterialTheme.colorScheme.background
                                )
                            )
                        )
                )
            }
        }
    }
}

@Composable
private fun ArtistItem(artist: HanimeSubscribedArtist, onClick: () -> Unit) {
    Column(
        modifier = Modifier
            .width(72.dp)
            .clickable(onClick = onClick),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        AsyncImage(
            model = artist.avatar,
            contentDescription = "${artist.name}头像",
            modifier = Modifier
                .size(56.dp)
                .clip(CircleShape)
                .border(4.dp, MaterialTheme.colorScheme.primaryContainer, CircleShape),
            contentScale = ContentScale.Crop,
            placeholder = painterResource(R.drawable.h_chan_loading_small),
            error = painterResource(R.drawable.h_chan_loading_small)
        )
        Spacer(Modifier.height(4.dp))
        Text(
            text = artist.name,
            style = MaterialTheme.typography.labelSmall,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

private const val ARTIST_ROWS = 3
