package com.example.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.LiveTv
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.example.R
import com.example.domain.model.RecentlyWatchedItem
import com.example.ui.theme.ChampagneGold
import com.example.ui.theme.CharcoalBorder
import com.example.ui.theme.CharcoalCard
import com.example.ui.theme.CharcoalElevated
import com.example.ui.theme.CinemaCrimson
import com.example.ui.theme.CinemaCrimsonBright
import com.example.ui.theme.LivePulseRed
import com.example.ui.theme.TextIvory
import com.example.ui.theme.TextWarmGray

@Composable
fun RecentlyWatchedSection(
    items: List<RecentlyWatchedItem>,
    activeStreamId: String?,
    onSelectItem: (RecentlyWatchedItem) -> Unit,
    modifier: Modifier = Modifier
) {
    if (items.isEmpty()) return
    val visibleItems = remember(items) {
        items.distinctBy { it.historyKey }.take(RecentlyWatchedItem.MAX_HISTORY_ITEMS)
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(top = 2.dp, bottom = 6.dp)
            .testTag("recently_watched_section"),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.History,
                    contentDescription = null,
                    tint = CinemaCrimsonBright,
                    modifier = Modifier.size(18.dp)
                )
                Text(
                    text = stringResource(R.string.recently_watched_title),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = TextIvory
                )
            }

            Surface(
                color = CinemaCrimson.copy(alpha = 0.16f),
                shape = RoundedCornerShape(20.dp),
                modifier = Modifier.border(
                    width = 1.dp,
                    color = CinemaCrimsonBright.copy(alpha = 0.38f),
                    shape = RoundedCornerShape(20.dp)
                )
            ) {
                Text(
                    text = "${visibleItems.size}/${RecentlyWatchedItem.MAX_HISTORY_ITEMS}",
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Bold,
                    color = CinemaCrimsonBright,
                    modifier = Modifier.padding(horizontal = 9.dp, vertical = 3.dp)
                )
            }
        }

        LazyRow(
            contentPadding = PaddingValues(horizontal = 2.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier
                .fillMaxWidth()
                .testTag("recently_watched_row")
        ) {
            items(visibleItems, key = { it.historyKey }) { entry ->
                val itemId = when (entry) {
                    is RecentlyWatchedItem.LiveChannelEntry -> entry.channel.id
                    is RecentlyWatchedItem.MovieEntry -> entry.movie.id
                }
                RecentlyWatchedCard(
                    item = entry,
                    isActive = activeStreamId == itemId,
                    onClick = { onSelectItem(entry) }
                )
            }
        }
    }
}

@Composable
private fun RecentlyWatchedCard(
    item: RecentlyWatchedItem,
    isActive: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val isLive = item is RecentlyWatchedItem.LiveChannelEntry
    val badgeColor = if (isLive) LivePulseRed else ChampagneGold
    val cardShape = RoundedCornerShape(16.dp)

    Surface(
        color = Color.Transparent,
        shape = cardShape,
        modifier = modifier
            .width(196.dp)
            .heightIn(min = 82.dp)
            .clip(cardShape)
            .background(
                Brush.linearGradient(
                    colors = listOf(
                        if (isActive) CinemaCrimson.copy(alpha = 0.28f) else CharcoalElevated,
                        CharcoalCard
                    )
                )
            )
            .dpadFocusHighlight(
                shape = cardShape,
                focusColor = CinemaCrimsonBright,
                unfocusedBorderColor = if (isActive) CinemaCrimsonBright else CharcoalBorder.copy(alpha = 0.80f),
                unfocusedBorderWidth = if (isActive) 1.5.dp else 1.dp
            )
            .clickable(onClick = onClick)
            .testTag("recently_watched_card_${item.historyKey}")
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(11.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Surface(
                color = CharcoalElevated,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier
                    .size(46.dp)
                    .border(1.dp, badgeColor.copy(alpha = 0.45f), RoundedCornerShape(12.dp))
            ) {
                Box(contentAlignment = Alignment.Center) {
                    if (item.imageUrl.isNotBlank()) {
                        AsyncImage(
                            model = item.imageUrl,
                            contentDescription = item.title,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .fillMaxSize()
                                .clip(RoundedCornerShape(12.dp))
                        )
                    } else {
                        Icon(
                            imageVector = if (isLive) Icons.Default.LiveTv else Icons.Default.Movie,
                            contentDescription = null,
                            tint = badgeColor,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                }
            }

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Surface(
                        color = badgeColor.copy(alpha = 0.18f),
                        shape = RoundedCornerShape(6.dp)
                    ) {
                        Text(
                            text = item.badgeText,
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = badgeColor,
                            maxLines = 1,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.dp)
                        )
                    }
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .size(24.dp)
                            .clip(CircleShape)
                            .background(CinemaCrimson)
                    ) {
                        Icon(
                            imageVector = Icons.Default.PlayArrow,
                            contentDescription = stringResource(R.string.recently_watched_resume),
                            tint = Color.White,
                            modifier = Modifier.size(14.dp)
                        )
                    }
                }

                Text(
                    text = item.title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = TextIvory,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )

                Text(
                    text = item.subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = TextWarmGray,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}
