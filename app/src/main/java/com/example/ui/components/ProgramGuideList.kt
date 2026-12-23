package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.outlined.StarBorder
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.example.R
import com.example.domain.model.ChannelWithSchedule
import com.example.domain.model.PlayerEngine
import com.example.domain.model.TvChannel
import com.example.ui.theme.ChampagneGold
import com.example.ui.theme.CharcoalBorder
import com.example.ui.theme.CharcoalCard
import com.example.ui.theme.CharcoalElevated
import com.example.ui.theme.CharcoalSurface
import com.example.ui.theme.CinemaCrimson
import com.example.ui.theme.CinemaCrimsonBright
import com.example.ui.theme.LivePulseRed
import com.example.ui.theme.OutfitFontFamily
import com.example.ui.theme.TextIvory
import com.example.ui.theme.TextMutedGray
import com.example.ui.theme.TextWarmGray

@Composable
fun SearchInputBar(
    searchQuery: String,
    onSearchQueryChange: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    var textFieldValue by remember {
        mutableStateOf(
            TextFieldValue(
                text = searchQuery,
                selection = TextRange(searchQuery.length)
            )
        )
    }
    val pendingEmits = remember { ArrayDeque<String>() }
    var clearRequested by remember { mutableStateOf(false) }

    LaunchedEffect(searchQuery) {
        if (clearRequested) {
            if (searchQuery.isEmpty()) {
                clearRequested = false
                pendingEmits.clear()
                if (textFieldValue.text.isNotEmpty()) {
                    textFieldValue = TextFieldValue("", selection = TextRange.Zero)
                }
            }
            return@LaunchedEffect
        }
        if (pendingEmits.lastOrNull() == searchQuery) {
            pendingEmits.clear()
            if (textFieldValue.text != searchQuery) {
                textFieldValue = TextFieldValue(
                    text = searchQuery,
                    selection = TextRange(searchQuery.length)
                )
            }
        } else {
            val matchIndex = pendingEmits.indexOf(searchQuery)
            if (matchIndex >= 0) {
                repeat(matchIndex + 1) {
                    if (pendingEmits.isNotEmpty()) pendingEmits.removeFirst()
                }
            } else {
                pendingEmits.clear()
                if (textFieldValue.text != searchQuery) {
                    textFieldValue = TextFieldValue(
                        text = searchQuery,
                        selection = TextRange(searchQuery.length)
                    )
                }
            }
        }
    }

    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
        OutlinedTextField(
            value = textFieldValue,
            onValueChange = { incoming ->
                val previousText = textFieldValue.text
                textFieldValue = incoming
                if (incoming.text != previousText) {
                    clearRequested = false
                    if (pendingEmits.size >= 32) {
                        pendingEmits.removeFirst()
                    }
                    pendingEmits.addLast(incoming.text)
                    onSearchQueryChange(incoming.text)
                }
            },
            textStyle = MaterialTheme.typography.bodyLarge.copy(
                color = TextIvory,
                textDirection = TextDirection.Ltr
            ),
            placeholder = {
                Text(
                    text = stringResource(R.string.search_placeholder),
                    style = MaterialTheme.typography.bodyMedium.copy(
                        textDirection = TextDirection.Ltr
                    ),
                    color = TextMutedGray,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            },
            leadingIcon = {
                Icon(
                    imageVector = Icons.Default.Search,
                    contentDescription = null,
                    tint = CinemaCrimsonBright
                )
            },
            trailingIcon = {
                if (textFieldValue.text.isNotEmpty()) {
                    IconButton(
                        onClick = {
                            clearRequested = true
                            textFieldValue = TextFieldValue("", selection = TextRange.Zero)
                            pendingEmits.clear()
                            pendingEmits.addLast("")
                            onSearchQueryChange("")
                        },
                        modifier = Modifier
                            .dpadFocusHighlight(CircleShape, CinemaCrimsonBright)
                            .testTag("clear_search_button")
                    ) {
                        Icon(
                            imageVector = Icons.Default.Close,
                            contentDescription = stringResource(R.string.clear_search),
                            tint = TextWarmGray
                        )
                    }
                }
            },
            singleLine = true,
            shape = RoundedCornerShape(16.dp),
            colors = OutlinedTextFieldDefaults.colors(
                focusedContainerColor = CharcoalCard,
                unfocusedContainerColor = CharcoalSurface,
                focusedBorderColor = CinemaCrimsonBright,
                unfocusedBorderColor = CharcoalBorder,
                focusedTextColor = TextIvory,
                unfocusedTextColor = TextIvory,
                cursorColor = CinemaCrimsonBright
            ),
            modifier = modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 6.dp)
                .testTag("program_search_input")
        )
    }
}

@Composable
fun LiveTvFilterControls(
    searchQuery: String,
    isSearchVisible: Boolean,
    onSearchQueryChange: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    if (isSearchVisible || searchQuery.isNotEmpty()) {
        Column(modifier = modifier.fillMaxWidth()) {
            SearchInputBar(
                searchQuery = searchQuery,
                onSearchQueryChange = onSearchQueryChange
            )
            Spacer(modifier = Modifier.height(2.dp))
        }
    }
}

@Composable
fun LastChannelQuickPlayCard(
    channel: TvChannel,
    onPlayLastChannel: () -> Unit,
    modifier: Modifier = Modifier
) {
    val cardShape = RoundedCornerShape(18.dp)
    Surface(
        color = Color.Transparent,
        shape = cardShape,
        modifier = modifier
            .fillMaxWidth()
            .clip(cardShape)
            .background(
                Brush.linearGradient(
                    colors = listOf(
                        CinemaCrimson.copy(alpha = 0.22f),
                        CharcoalElevated
                    )
                )
            )
            .dpadFocusHighlight(
                shape = cardShape,
                focusColor = CinemaCrimsonBright,
                unfocusedBorderColor = CinemaCrimson.copy(alpha = 0.45f),
                unfocusedBorderWidth = 1.dp
            )
            .clickable(onClick = onPlayLastChannel)
            .testTag("last_channel_quick_play_card")
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Surface(
                color = CinemaCrimson.copy(alpha = 0.20f),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier
                    .size(44.dp)
                    .border(1.dp, CinemaCrimsonBright.copy(alpha = 0.45f), RoundedCornerShape(12.dp))
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.Default.History,
                        contentDescription = null,
                        tint = CinemaCrimsonBright,
                        modifier = Modifier.size(22.dp)
                    )
                }
            }

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = stringResource(R.string.last_channel_banner_label),
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Bold,
                    color = CinemaCrimsonBright,
                    maxLines = 1
                )
                Text(
                    text = channel.name,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = TextIvory,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                val subtitle = channel.programs.firstOrNull()?.title?.takeIf { it.isNotBlank() }
                    ?: channel.group.takeIf { it.isNotBlank() }
                if (!subtitle.isNullOrBlank()) {
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = TextWarmGray,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            Button(
                onClick = onPlayLastChannel,
                colors = ButtonDefaults.buttonColors(
                    containerColor = CinemaCrimson,
                    contentColor = Color.White
                ),
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 0.dp),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier
                    .height(44.dp)
                    .dpadFocusHighlight(RoundedCornerShape(12.dp), Color.White)
                    .testTag("play_last_channel_button")
            ) {
                Icon(
                    imageVector = Icons.Default.PlayArrow,
                    contentDescription = stringResource(R.string.play_last_channel),
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(4.dp))
                Text(
                    text = "Starten",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    softWrap = false
                )
            }
        }
    }
}

@Composable
fun ChannelProgramList(
    items: List<ChannelWithSchedule>,
    activeChannelId: String?,
    isLoading: Boolean,
    isLoadingMore: Boolean,
    canLoadMore: Boolean,
    errorMessage: String?,
    onPlayChannel: (TvChannel, PlayerEngine) -> Unit,
    onOpenChannelDetails: (String, String?) -> Unit,
    onToggleFavorite: (String) -> Unit,
    onLoadMore: () -> Unit,
    onRetry: () -> Unit,
    emptyTitle: String,
    emptySubtitle: String,
    modifier: Modifier = Modifier,
    gridState: LazyGridState = rememberLazyGridState(),
    headerContent: (@Composable () -> Unit)? = null
) {
    if (isLoading && items.isEmpty()) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = modifier.fillMaxSize()
        ) {
            CircularProgressIndicator(color = CinemaCrimsonBright)
        }
        return
    }

    if (errorMessage != null && items.isEmpty()) {
        ErrorRetryState(
            message = errorMessage,
            onRetry = onRetry,
            modifier = modifier
        )
        return
    }

    if (items.isEmpty()) {
        Column(modifier = modifier.fillMaxSize()) {
            if (headerContent != null) {
                Box(modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp)) {
                    headerContent()
                }
            }
            EmptyGuideState(
                title = emptyTitle,
                subtitle = emptySubtitle,
                modifier = Modifier.weight(1f)
            )
        }
        return
    }

    val uniqueItems = remember(items) {
        items.distinctBy { it.channel.id }
    }

    BoxWithConstraints(modifier = modifier.fillMaxSize()) {
        val columnCount = when {
            maxWidth >= 1020.dp -> 3
            maxWidth >= 600.dp -> 2
            else -> 1
        }
        val sidePadding = if (columnCount > 1) 16.dp else 14.dp

        LazyVerticalGrid(
            columns = GridCells.Fixed(columnCount),
            state = gridState,
            modifier = Modifier
                .fillMaxSize()
                .testTag("channel_program_list"),
            contentPadding = PaddingValues(horizontal = sidePadding, vertical = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            if (headerContent != null) {
                item(
                    key = "live_scroll_header",
                    span = { GridItemSpan(maxLineSpan) },
                    contentType = "live_scroll_header"
                ) {
                    headerContent()
                }
            }

            items(
                items = uniqueItems,
                key = { it.channel.id },
                contentType = { "channel_card" }
            ) { item ->
                ChannelProgramCard(
                    item = item,
                    isTuned = item.channel.id == activeChannelId,
                    onPlayNexus = { onPlayChannel(item.channel, PlayerEngine.NEXUS_PLAYER) },
                    onPlayVlc = { onPlayChannel(item.channel, PlayerEngine.VLC_PLAYER) },
                    onInspect = {
                        onOpenChannelDetails(item.channel.id, item.currentProgram?.id)
                    },
                    onToggleFavorite = { onToggleFavorite(item.channel.id) }
                )
            }

            if (canLoadMore) {
                item(
                    key = "load_more_live",
                    span = { GridItemSpan(maxLineSpan) }
                ) {
                    LoadMoreFooterButton(
                        isLoading = isLoadingMore,
                        onClick = onLoadMore
                    )
                }
            }
        }
    }
}

@Composable
fun ChannelProgramCard(
    item: ChannelWithSchedule,
    isTuned: Boolean,
    onPlayNexus: () -> Unit,
    onPlayVlc: () -> Unit,
    onInspect: () -> Unit,
    onToggleFavorite: () -> Unit,
    modifier: Modifier = Modifier
) {
    val cardShape = RoundedCornerShape(18.dp)
    val currentProg = item.currentProgram
    val nextProg = item.nextProgram

    Surface(
        color = Color.Transparent,
        shape = cardShape,
        modifier = modifier
            .fillMaxWidth()
            .clip(cardShape)
            .background(
                if (isTuned) {
                    Brush.linearGradient(
                        colors = listOf(
                            CinemaCrimson.copy(alpha = 0.24f),
                            CharcoalElevated
                        )
                    )
                } else {
                    Brush.verticalGradient(
                        colors = listOf(CharcoalCard, CharcoalSurface)
                    )
                }
            )
            .dpadFocusHighlight(
                shape = cardShape,
                focusColor = CinemaCrimsonBright,
                unfocusedBorderColor = if (isTuned) CinemaCrimsonBright else SubtleCardBorderColor,
                unfocusedBorderWidth = if (isTuned) 1.5.dp else 1.dp
            )
            .clickable(onClick = onInspect)
            .testTag("channel_card_${item.channel.id}")
    ) {
        Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 13.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.Top
            ) {
                // Left Channel Logo Tile + Quick Launch
                val badgeShape = RoundedCornerShape(14.dp)
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier
                        .width(62.dp)
                        .clip(badgeShape)
                        .background(if (isTuned) CinemaCrimson.copy(alpha = 0.20f) else CharcoalSurface)
                        .dpadFocusHighlight(
                            shape = badgeShape,
                            focusColor = CinemaCrimsonBright,
                            unfocusedBorderColor = if (isTuned) CinemaCrimsonBright else CharcoalBorder,
                            unfocusedBorderWidth = 1.dp
                        )
                        .clickable(onClick = onPlayNexus)
                        .padding(vertical = 8.dp, horizontal = 4.dp)
                        .testTag("tune_badge_${item.channel.id}")
                ) {
                    Text(
                        text = item.channel.formattedChannelNumber,
                        style = MaterialTheme.typography.labelSmall,
                        color = if (isTuned) CinemaCrimsonBright else TextMutedGray,
                        maxLines = 1
                    )
                    Spacer(modifier = Modifier.height(5.dp))
                    if (item.channel.logoUrl.isNotBlank()) {
                        AsyncImage(
                            model = item.channel.logoUrl,
                            contentDescription = item.channel.name,
                            contentScale = ContentScale.Fit,
                            modifier = Modifier
                                .size(32.dp)
                                .clip(RoundedCornerShape(8.dp))
                        )
                    } else {
                        Text(
                            text = item.channel.shortCode,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = if (isTuned) TextIvory else CinemaCrimsonBright,
                            maxLines = 1
                        )
                    }
                    Spacer(modifier = Modifier.height(6.dp))
                    Surface(
                        color = if (isTuned) CinemaCrimson else CharcoalElevated,
                        shape = RoundedCornerShape(6.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.PlayArrow,
                                contentDescription = stringResource(R.string.tune_channel),
                                tint = if (isTuned) Color.White else CinemaCrimsonBright,
                                modifier = Modifier.size(11.dp)
                            )
                            Text(
                                text = if (isTuned) "AKTIV" else "PLAY",
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontFamily = OutfitFontFamily,
                                    fontSize = 9.5.sp,
                                    lineHeight = 11.sp
                                ),
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                softWrap = false,
                                color = if (isTuned) Color.White else TextIvory
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.width(12.dp))

                // Center: Full-width channel title + uncluttered metadata + program progress
                Column(modifier = Modifier.weight(1f)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.Top
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = item.channel.name,
                                style = MaterialTheme.typography.titleMedium.copy(
                                    fontFamily = OutfitFontFamily,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 15.5.sp,
                                    lineHeight = 20.sp
                                ),
                                color = TextIvory,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.testTag("channel_name_${item.channel.id}")
                            )

                            Spacer(modifier = Modifier.height(4.dp))

                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Surface(
                                    color = LivePulseRed.copy(alpha = 0.20f),
                                    shape = RoundedCornerShape(6.dp),
                                    modifier = Modifier.testTag("channel_live_badge_${item.channel.id}")
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .size(5.dp)
                                                .clip(CircleShape)
                                                .background(LivePulseRed)
                                        )
                                        Text(
                                            text = stringResource(R.string.live_badge),
                                            style = MaterialTheme.typography.labelSmall.copy(
                                                fontFamily = OutfitFontFamily,
                                                fontWeight = FontWeight.Bold,
                                                fontSize = 10.sp,
                                                lineHeight = 12.sp
                                            ),
                                            color = LivePulseRed,
                                            maxLines = 1,
                                            softWrap = false
                                        )
                                    }
                                }

                                if (item.channel.group.isNotBlank()) {
                                    Surface(
                                        color = CharcoalElevated,
                                        shape = RoundedCornerShape(6.dp),
                                        modifier = Modifier.testTag("channel_group_badge_${item.channel.id}")
                                    ) {
                                        Text(
                                            text = item.channel.group,
                                            style = MaterialTheme.typography.labelSmall.copy(
                                                fontFamily = OutfitFontFamily,
                                                fontWeight = FontWeight.Medium,
                                                fontSize = 10.5.sp,
                                                lineHeight = 13.sp
                                            ),
                                            color = TextWarmGray,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                                        )
                                    }
                                }
                            }
                        }

                        IconButton(
                            onClick = onToggleFavorite,
                            modifier = Modifier
                                .size(48.dp)
                                .dpadFocusHighlight(CircleShape, ChampagneGold)
                                .testTag("fav_button_${item.channel.id}")
                        ) {
                            Icon(
                                imageVector = if (item.isFavorite) Icons.Default.Star else Icons.Outlined.StarBorder,
                                contentDescription = stringResource(R.string.toggle_favorite),
                                tint = if (item.isFavorite) ChampagneGold else TextMutedGray
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(6.dp))

                    if (currentProg != null) {
                        Text(
                            text = currentProg.title,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = TextIvory,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        if (currentProg.description.isNotBlank()) {
                            Text(
                                text = currentProg.description,
                                style = MaterialTheme.typography.bodySmall,
                                color = TextWarmGray,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Spacer(modifier = Modifier.height(7.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = currentProg.formattedTimeRange,
                                style = MaterialTheme.typography.labelSmall,
                                color = CinemaCrimsonBright
                            )
                            Text(
                                text = stringResource(
                                    R.string.remaining_minutes_format,
                                    item.remainingLiveMinutes
                                ),
                                style = MaterialTheme.typography.labelSmall,
                                color = TextWarmGray
                            )
                        }
                        Spacer(modifier = Modifier.height(4.dp))
                        LinearProgressIndicator(
                            progress = { item.liveProgress },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(4.dp)
                                .clip(RoundedCornerShape(4.dp)),
                            color = CinemaCrimsonBright,
                            trackColor = CharcoalSurface
                        )
                    } else {
                        Text(
                            text = "Live-Stream • ${item.channel.group.ifBlank { "LiveTV" }}",
                            style = MaterialTheme.typography.bodySmall,
                            color = TextWarmGray,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(10.dp))
            HorizontalDivider(color = CharcoalBorder.copy(alpha = 0.50f))
            Spacer(modifier = Modifier.height(10.dp))

            // Clean Bottom Strip: Next Program + Direct Nexus & VLC Actions
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    if (nextProg != null) {
                        Text(
                            text = "${stringResource(R.string.up_next_prefix)} ${nextProg.formattedStartTime}:",
                            style = MaterialTheme.typography.labelSmall,
                            color = TextMutedGray,
                            maxLines = 1,
                            softWrap = false
                        )
                        Text(
                            text = nextProg.title,
                            style = MaterialTheme.typography.bodySmall,
                            color = TextWarmGray,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    } else {
                        Text(
                            text = "Direct HLS",
                            style = MaterialTheme.typography.labelSmall,
                            color = TextMutedGray,
                            maxLines = 1
                        )
                    }
                }

                Spacer(modifier = Modifier.width(8.dp))

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    val btnShape = RoundedCornerShape(10.dp)
                    Surface(
                        color = CinemaCrimson,
                        shape = btnShape,
                        modifier = Modifier
                            .defaultMinSize(minHeight = 36.dp)
                            .clip(btnShape)
                            .dpadFocusHighlight(
                                shape = btnShape,
                                focusColor = Color.White
                            )
                            .clickable(onClick = onPlayNexus)
                            .testTag("card_nexus_btn_${item.channel.id}")
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.PlayArrow,
                                contentDescription = stringResource(R.string.play_nexus),
                                tint = Color.White,
                                modifier = Modifier.size(14.dp)
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(
                                text = "Nexus",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Bold,
                                color = Color.White,
                                maxLines = 1,
                                softWrap = false
                            )
                        }
                    }

                    Surface(
                        color = CharcoalSurface,
                        shape = btnShape,
                        modifier = Modifier
                            .defaultMinSize(minHeight = 36.dp)
                            .clip(btnShape)
                            .dpadFocusHighlight(
                                shape = btnShape,
                                focusColor = CinemaCrimsonBright,
                                unfocusedBorderColor = ChampagneGold.copy(alpha = 0.55f),
                                unfocusedBorderWidth = 1.dp
                            )
                            .clickable(onClick = onPlayVlc)
                            .testTag("card_vlc_btn_${item.channel.id}")
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.padding(horizontal = 11.dp, vertical = 7.dp)
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.OpenInNew,
                                contentDescription = stringResource(R.string.play_vlc),
                                tint = ChampagneGold,
                                modifier = Modifier.size(13.dp)
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(
                                text = "VLC",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Bold,
                                color = ChampagneGold,
                                maxLines = 1,
                                softWrap = false
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun LoadMoreFooterButton(
    isLoading: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .fillMaxWidth()
            .padding(vertical = 10.dp)
    ) {
        OutlinedButton(
            onClick = onClick,
            enabled = !isLoading,
            shape = RoundedCornerShape(14.dp),
            border = BorderStroke(1.dp, CinemaCrimson.copy(alpha = 0.65f)),
            modifier = Modifier
                .widthIn(max = 420.dp)
                .fillMaxWidth()
                .height(48.dp)
                .dpadFocusHighlight(RoundedCornerShape(14.dp), CinemaCrimsonBright)
                .testTag("load_more_button")
        ) {
            if (isLoading) {
                CircularProgressIndicator(
                    color = CinemaCrimsonBright,
                    strokeWidth = 2.dp,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
            }
            Text(
                text = stringResource(R.string.load_more),
                style = MaterialTheme.typography.labelLarge,
                color = CinemaCrimsonBright
            )
        }
    }
}

@Composable
fun ErrorRetryState(
    message: String,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier
) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .fillMaxSize()
            .padding(24.dp)
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Text(
                text = message,
                style = MaterialTheme.typography.bodyLarge,
                color = ChampagneGold,
                textAlign = TextAlign.Center
            )
            Button(
                onClick = onRetry,
                colors = ButtonDefaults.buttonColors(
                    containerColor = CinemaCrimson,
                    contentColor = Color.White
                ),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .height(48.dp)
                    .dpadFocusHighlight(RoundedCornerShape(14.dp), Color.White)
            ) {
                Icon(
                    imageVector = Icons.Default.Refresh,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = stringResource(R.string.retry_connection),
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold
                )
            }
        }
    }
}

@Composable
fun EmptyGuideState(
    title: String,
    subtitle: String,
    modifier: Modifier = Modifier
) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .fillMaxSize()
            .padding(32.dp)
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Surface(
                color = CharcoalCard,
                shape = RoundedCornerShape(22.dp),
                modifier = Modifier
                    .size(72.dp)
                    .border(1.dp, CharcoalBorder, RoundedCornerShape(22.dp))
            ) {
                Box(contentAlignment = Alignment.Center) {
                    androidx.compose.foundation.Image(
                        painter = androidx.compose.ui.res.painterResource(id = R.drawable.diablos_emblem_transparent),
                        contentDescription = null,
                        contentScale = ContentScale.Fit,
                        modifier = Modifier.size(54.dp)
                    )
                }
            }
            Text(
                text = title,
                style = MaterialTheme.typography.titleLarge,
                color = TextIvory,
                textAlign = TextAlign.Center
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodyMedium,
                color = TextWarmGray,
                textAlign = TextAlign.Center
            )
        }
    }
}
