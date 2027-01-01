package com.example.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Radar
import androidx.compose.material.icons.filled.Replay
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.Tv
import androidx.compose.material.icons.outlined.StarBorder
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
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
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil.compose.AsyncImage
import com.example.data.remote.VodHosterDiagnostics
import com.example.R
import com.example.domain.model.KoolScanReport
import com.example.domain.model.PlayerEngine
import com.example.domain.model.SeriesEpisode
import com.example.domain.model.StreamSource
import com.example.domain.model.VodGenreFilter
import com.example.domain.model.VodMovie
import com.example.domain.model.VodSeries
import com.example.domain.model.VodSortOption
import com.example.domain.model.VodWatchProgress
import androidx.compose.foundation.BorderStroke
import com.example.ui.theme.ChampagneGold
import com.example.ui.theme.CharcoalBorder
import com.example.ui.theme.CharcoalCard
import com.example.ui.theme.CharcoalElevated
import com.example.ui.theme.CharcoalSurface
import com.example.ui.theme.CinemaCrimson
import com.example.ui.theme.CinemaCrimsonBright
import com.example.ui.theme.EmeraldOnline
import com.example.ui.theme.LivePulseRed
import com.example.ui.theme.OutfitFontFamily
import com.example.ui.theme.TextIvory
import com.example.ui.theme.TextMutedGray
import com.example.ui.theme.TextWarmGray

@Composable
fun KoolPortalScanStatusBar(
    scanReport: KoolScanReport,
    onTriggerScan: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        color = CharcoalSurface,
        shape = RoundedCornerShape(16.dp),
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 4.dp)
            .border(1.dp, CharcoalBorder, RoundedCornerShape(16.dp))
            .testTag("kool_scan_status_bar")
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.weight(1f)
            ) {
                if (scanReport.isScanning) {
                    CircularProgressIndicator(
                        color = CinemaCrimsonBright,
                        strokeWidth = 2.dp,
                        modifier = Modifier.size(18.dp)
                    )
                } else {
                    Icon(
                        imageVector = Icons.Default.Radar,
                        contentDescription = null,
                        tint = if (scanReport.errorMessage == null) EmeraldOnline else ChampagneGold,
                        modifier = Modifier.size(20.dp)
                    )
                }

                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = if (scanReport.isScanning) {
                            stringResource(R.string.scanning_kool_to)
                        } else {
                            scanReport.statusDetail
                        },
                        style = MaterialTheme.typography.labelLarge,
                        color = TextIvory,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "LiveTV: ${scanReport.liveTvDiscovered} • Filme: ${scanReport.moviesDiscovered} • Serien: ${scanReport.seriesDiscovered} (${scanReport.responseTimeMs} ms)",
                        style = MaterialTheme.typography.labelSmall,
                        color = CinemaCrimsonBright
                    )
                }
            }

            Surface(
                color = CinemaCrimson.copy(alpha = 0.20f),
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier
                    .border(1.dp, CinemaCrimsonBright.copy(alpha = 0.5f), RoundedCornerShape(10.dp))
                    .clip(RoundedCornerShape(10.dp))
                    .clickable(enabled = !scanReport.isScanning, onClick = onTriggerScan)
                    .testTag("scan_kool_button")
            ) {
                Text(
                    text = stringResource(R.string.scan_kool_to),
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Bold,
                    color = TextIvory,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp)
                )
            }
        }
    }
}

@Composable
fun VodCatalogFilterControls(
    searchQuery: String,
    isSearchVisible: Boolean,
    selectedSort: VodSortOption,
    availableSorts: List<VodSortOption>,
    genres: List<VodGenreFilter>,
    selectedGenreKey: String?,
    onSearchQueryChange: (String) -> Unit,
    onSelectSort: (VodSortOption) -> Unit,
    onSelectGenre: (String?) -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(top = 4.dp, bottom = 2.dp)
    ) {
        if (isSearchVisible || searchQuery.isNotEmpty()) {
            SearchInputBar(
                searchQuery = searchQuery,
                onSearchQueryChange = onSearchQueryChange
            )
            Spacer(modifier = Modifier.height(2.dp))
        }

        LazyRow(
            contentPadding = PaddingValues(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            items(availableSorts, key = { it.name }) { sortOpt ->
                val selected = sortOpt == selectedSort
                FilterChip(
                    selected = selected,
                    onClick = { onSelectSort(sortOpt) },
                    label = {
                        Text(
                            text = stringResource(sortOpt.labelResId),
                            style = MaterialTheme.typography.labelLarge,
                            maxLines = 1,
                            softWrap = false
                        )
                    },
                    shape = RoundedCornerShape(20.dp),
                    colors = FilterChipDefaults.filterChipColors(
                        containerColor = CharcoalSurface,
                        labelColor = TextWarmGray,
                        selectedContainerColor = CinemaCrimson,
                        selectedLabelColor = Color.White
                    ),
                    border = FilterChipDefaults.filterChipBorder(
                        enabled = true,
                        selected = selected,
                        borderColor = CharcoalBorder,
                        selectedBorderColor = CinemaCrimsonBright
                    ),
                    modifier = Modifier
                        .dpadFocusHighlight(RoundedCornerShape(20.dp), CinemaCrimsonBright)
                        .testTag("vod_sort_${sortOpt.id}")
                )
            }
        }

        if (genres.isNotEmpty()) {
            LazyRow(
                contentPadding = PaddingValues(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                item(key = "genre_all") {
                    val isAll = selectedGenreKey == null
                    FilterChip(
                        selected = isAll,
                        onClick = { onSelectGenre(null) },
                        label = {
                            Text(
                                text = stringResource(R.string.genre_all),
                                style = MaterialTheme.typography.labelMedium,
                                maxLines = 1,
                                softWrap = false
                            )
                        },
                        shape = RoundedCornerShape(20.dp),
                        colors = FilterChipDefaults.filterChipColors(
                            containerColor = CharcoalSurface,
                            labelColor = TextWarmGray,
                            selectedContainerColor = ChampagneGold,
                            selectedLabelColor = Color.Black
                        ),
                        border = FilterChipDefaults.filterChipBorder(
                            enabled = true,
                            selected = isAll,
                            borderColor = CharcoalBorder,
                            selectedBorderColor = ChampagneGold
                        ),
                        modifier = Modifier.dpadFocusHighlight(RoundedCornerShape(20.dp), CinemaCrimsonBright)
                    )
                }

                items(genres, key = { it.key }) { genre ->
                    val selected = genre.key == selectedGenreKey
                    FilterChip(
                        selected = selected,
                        onClick = { onSelectGenre(genre.key) },
                        label = {
                            Text(
                                text = genre.name,
                                style = MaterialTheme.typography.labelMedium,
                                maxLines = 1,
                                softWrap = false
                            )
                        },
                        shape = RoundedCornerShape(20.dp),
                        colors = FilterChipDefaults.filterChipColors(
                            containerColor = CharcoalSurface,
                            labelColor = TextWarmGray,
                            selectedContainerColor = ChampagneGold,
                            selectedLabelColor = Color.Black
                        ),
                        border = FilterChipDefaults.filterChipBorder(
                            enabled = true,
                            selected = selected,
                            borderColor = CharcoalBorder,
                            selectedBorderColor = ChampagneGold
                        ),
                        modifier = Modifier
                            .dpadFocusHighlight(RoundedCornerShape(20.dp), CinemaCrimsonBright)
                            .testTag("vod_genre_${genre.key}")
                    )
                }
            }
        }
    }
}

@Composable
fun VodMoviesCatalogScreen(
    movies: List<VodMovie>,
    isLoading: Boolean,
    isLoadingMore: Boolean,
    canLoadMore: Boolean,
    errorMessage: String?,
    onOpenMovieDetails: (VodMovie) -> Unit,
    onPlayMovie: (VodMovie, PlayerEngine) -> Unit,
    onDownloadMovie: (VodMovie) -> Unit = {},
    onToggleFavoriteMovie: (String) -> Unit,
    onLoadMore: () -> Unit,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier,
    movieProgressById: Map<String, VodWatchProgress> = emptyMap(),
    headerContent: (@Composable () -> Unit)? = null
) {
    if (isLoading && movies.isEmpty()) {
        Box(contentAlignment = Alignment.Center, modifier = modifier.fillMaxSize()) {
            CircularProgressIndicator(color = CinemaCrimsonBright)
        }
        return
    }

    if (errorMessage != null && movies.isEmpty()) {
        ErrorRetryState(message = errorMessage, onRetry = onRetry, modifier = modifier)
        return
    }

    if (movies.isEmpty()) {
        Column(modifier = modifier.fillMaxSize()) {
            if (headerContent != null) {
                Box(modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp)) {
                    headerContent()
                }
            }
            EmptyGuideState(
                title = stringResource(R.string.empty_search_title),
                subtitle = stringResource(R.string.empty_search_subtitle),
                modifier = Modifier.weight(1f)
            )
        }
        return
    }

    val uniqueMovies = remember(movies) {
        movies.distinctBy { it.id }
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
            modifier = Modifier
                .fillMaxSize()
                .testTag("vod_movies_list"),
            contentPadding = PaddingValues(horizontal = sidePadding, vertical = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            if (headerContent != null) {
                item(
                    key = "movies_scroll_header",
                    span = { GridItemSpan(maxLineSpan) },
                    contentType = "movies_scroll_header"
                ) {
                    headerContent()
                }
            }

            items(uniqueMovies, key = { it.id }, contentType = { "vod_movie" }) { movie ->
                VodMovieCard(
                    movie = movie,
                    watchProgress = movieProgressById[movie.id],
                    onOpenDetails = { onOpenMovieDetails(movie) },
                    onPlayNexus = { onPlayMovie(movie, PlayerEngine.NEXUS_PLAYER) },
                    onPlayVlc = { onPlayMovie(movie, PlayerEngine.VLC_PLAYER) },
                    onDownload = { onDownloadMovie(movie) },
                    onToggleFavorite = { onToggleFavoriteMovie(movie.id) }
                )
            }

            if (canLoadMore) {
                item(
                    key = "load_more_movies",
                    span = { GridItemSpan(maxLineSpan) }
                ) {
                    LoadMoreFooterButton(isLoading = isLoadingMore, onClick = onLoadMore)
                }
            }
        }
    }
}

@Composable
fun VodMovieCard(
    movie: VodMovie,
    onOpenDetails: () -> Unit,
    onPlayNexus: () -> Unit,
    onPlayVlc: () -> Unit,
    onDownload: () -> Unit = {},
    onToggleFavorite: () -> Unit,
    modifier: Modifier = Modifier,
    watchProgress: VodWatchProgress? = null
) {
    val cardShape = RoundedCornerShape(18.dp)
    val resumableProgress = watchProgress?.takeIf { it.isUnfinished }

    Surface(
        color = Color.Transparent,
        shape = cardShape,
        modifier = modifier
            .fillMaxWidth()
            .clip(cardShape)
            .background(Brush.verticalGradient(colors = listOf(CharcoalCard, CharcoalSurface)))
            .dpadFocusHighlight(
                shape = cardShape,
                focusColor = CinemaCrimsonBright,
                unfocusedBorderColor = SubtleCardBorderColor,
                unfocusedBorderWidth = 1.dp
            )
            .clickable(onClick = onOpenDetails)
            .testTag("movie_card_${movie.id}")
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.Top
            ) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .width(78.dp)
                        .height(114.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(CharcoalElevated)
                        .border(1.dp, CharcoalBorder, RoundedCornerShape(14.dp))
                ) {
                    if (movie.posterUrl.isNotBlank()) {
                        AsyncImage(
                            model = movie.posterUrl,
                            contentDescription = movie.title,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize()
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Default.Movie,
                            contentDescription = null,
                            tint = CinemaCrimsonBright,
                            modifier = Modifier.size(30.dp)
                        )
                    }
                    if (movie.rating.isNotBlank()) {
                        Surface(
                            color = Color.Black.copy(alpha = 0.78f),
                            shape = RoundedCornerShape(bottomEnd = 10.dp),
                            modifier = Modifier.align(Alignment.TopStart)
                        ) {
                            Text(
                                text = "★ ${movie.rating}",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                color = ChampagneGold,
                                maxLines = 1,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                            )
                        }
                    }
                    if (resumableProgress != null) {
                        VodPosterProgressBar(
                            progressFraction = resumableProgress.progressFraction,
                            modifier = Modifier
                                .align(Alignment.BottomCenter)
                                .fillMaxWidth()
                        )
                    }
                }

                Spacer(modifier = Modifier.width(12.dp))

                Column(modifier = Modifier.weight(1f)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Surface(
                                color = CinemaCrimson.copy(alpha = 0.20f),
                                shape = RoundedCornerShape(6.dp)
                            ) {
                                Text(
                                    text = "FILM",
                                    style = MaterialTheme.typography.labelSmall.copy(
                                        fontFamily = OutfitFontFamily,
                                        fontWeight = FontWeight.Bold
                                    ),
                                    color = CinemaCrimsonBright,
                                    maxLines = 1,
                                    modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                                )
                            }
                            if (resumableProgress != null) {
                                Surface(
                                    color = ChampagneGold,
                                    shape = RoundedCornerShape(6.dp)
                                ) {
                                    Text(
                                        text = "Ab ${resumableProgress.formattedPosition}",
                                        style = MaterialTheme.typography.labelSmall.copy(
                                            fontFamily = OutfitFontFamily,
                                            fontWeight = FontWeight.ExtraBold
                                        ),
                                        color = Color.Black,
                                        maxLines = 1,
                                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                    )
                                }
                            }
                            if (movie.releaseYear > 0) {
                                Text(
                                    text = movie.releaseYear.toString(),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = TextWarmGray,
                                    maxLines = 1
                                )
                            }
                            if (movie.runtimeMinutes > 0) {
                                Text(
                                    text = "• ${movie.runtimeMinutes}m",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = TextMutedGray,
                                    maxLines = 1
                                )
                            }
                        }

                        IconButton(
                            onClick = onToggleFavorite,
                            modifier = Modifier
                                .size(48.dp)
                                .dpadFocusHighlight(CircleShape, ChampagneGold)
                                .testTag("fav_movie_${movie.id}")
                        ) {
                            Icon(
                                imageVector = if (movie.isFavorite) Icons.Default.Star else Icons.Outlined.StarBorder,
                                contentDescription = stringResource(R.string.toggle_favorite),
                                tint = if (movie.isFavorite) ChampagneGold else TextMutedGray
                            )
                        }
                    }

                    Text(
                        text = movie.title,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = TextIvory,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )

                    if (movie.genres.isNotEmpty()) {
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = movie.genres.take(3).joinToString(" • "),
                            style = MaterialTheme.typography.labelSmall,
                            color = ChampagneGold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    if (movie.description.isNotBlank()) {
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = movie.description,
                            style = MaterialTheme.typography.bodySmall,
                            color = TextWarmGray,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(12.dp))
            HorizontalDivider(color = CharcoalBorder.copy(alpha = 0.50f))
            Spacer(modifier = Modifier.height(10.dp))

            // Single clean action row: Primary Nexus + compact VLC + compact Download
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Button(
                    onClick = onPlayNexus,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (resumableProgress != null) ChampagneGold else CinemaCrimson,
                        contentColor = if (resumableProgress != null) Color.Black else Color.White
                    ),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 0.dp),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .weight(1f)
                        .height(42.dp)
                        .dpadFocusHighlight(RoundedCornerShape(12.dp), Color.White)
                        .testTag("play_movie_nexus_${movie.id}")
                ) {
                    Icon(
                        imageVector = Icons.Default.PlayArrow,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(
                        text = if (resumableProgress != null) {
                            stringResource(R.string.continue_watching_resume_short)
                        } else {
                            "Nexus"
                        },
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        softWrap = false
                    )
                }

                OutlinedButton(
                    onClick = onPlayVlc,
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 0.dp),
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, ChampagneGold.copy(alpha = 0.65f)),
                    modifier = Modifier
                        .height(42.dp)
                        .dpadFocusHighlight(RoundedCornerShape(12.dp), CinemaCrimsonBright)
                        .testTag("play_movie_vlc_${movie.id}")
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.OpenInNew,
                        contentDescription = stringResource(R.string.play_vlc),
                        tint = ChampagneGold,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(5.dp))
                    Text(
                        text = "VLC",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Bold,
                        color = ChampagneGold,
                        maxLines = 1,
                        softWrap = false
                    )
                }

                Surface(
                    color = CharcoalElevated,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .size(width = 48.dp, height = 42.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .dpadFocusHighlight(
                            shape = RoundedCornerShape(12.dp),
                            focusColor = Color.White,
                            unfocusedBorderColor = CharcoalBorder,
                            unfocusedBorderWidth = 1.dp
                        )
                        .clickable(onClick = onDownload)
                        .testTag("download_movie_${movie.id}")
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Default.Download,
                            contentDescription = stringResource(R.string.download_action),
                            tint = TextIvory,
                            modifier = Modifier.size(19.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun VodSeriesCatalogScreen(
    seriesList: List<VodSeries>,
    isLoading: Boolean,
    isLoadingMore: Boolean,
    canLoadMore: Boolean,
    errorMessage: String?,
    onOpenSeriesDetails: (VodSeries) -> Unit,
    onToggleFavoriteSeries: (String) -> Unit,
    onLoadMore: () -> Unit,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier,
    seriesProgressById: Map<String, VodWatchProgress> = emptyMap(),
    onResumeSeries: (VodWatchProgress) -> Unit = {},
    headerContent: (@Composable () -> Unit)? = null
) {
    if (isLoading && seriesList.isEmpty()) {
        Box(contentAlignment = Alignment.Center, modifier = modifier.fillMaxSize()) {
            CircularProgressIndicator(color = CinemaCrimsonBright)
        }
        return
    }

    if (errorMessage != null && seriesList.isEmpty()) {
        ErrorRetryState(message = errorMessage, onRetry = onRetry, modifier = modifier)
        return
    }

    if (seriesList.isEmpty()) {
        Column(modifier = modifier.fillMaxSize()) {
            if (headerContent != null) {
                Box(modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp)) {
                    headerContent()
                }
            }
            EmptyGuideState(
                title = stringResource(R.string.empty_search_title),
                subtitle = stringResource(R.string.empty_search_subtitle),
                modifier = Modifier.weight(1f)
            )
        }
        return
    }

    val uniqueSeries = remember(seriesList) {
        seriesList.distinctBy { it.id }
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
            modifier = Modifier
                .fillMaxSize()
                .testTag("vod_series_list"),
            contentPadding = PaddingValues(horizontal = sidePadding, vertical = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            if (headerContent != null) {
                item(
                    key = "series_scroll_header",
                    span = { GridItemSpan(maxLineSpan) },
                    contentType = "series_scroll_header"
                ) {
                    headerContent()
                }
            }

            items(uniqueSeries, key = { it.id }, contentType = { "vod_series" }) { series ->
                VodSeriesCard(
                    series = series,
                    watchProgress = seriesProgressById[series.id],
                    onResumeSeries = onResumeSeries,
                    onOpenDetails = { onOpenSeriesDetails(series) },
                    onToggleFavorite = { onToggleFavoriteSeries(series.id) }
                )
            }

            if (canLoadMore) {
                item(
                    key = "load_more_series",
                    span = { GridItemSpan(maxLineSpan) }
                ) {
                    LoadMoreFooterButton(isLoading = isLoadingMore, onClick = onLoadMore)
                }
            }
        }
    }
}

@Composable
fun VodSeriesCard(
    series: VodSeries,
    onOpenDetails: () -> Unit,
    onToggleFavorite: () -> Unit,
    modifier: Modifier = Modifier,
    watchProgress: VodWatchProgress? = null,
    onResumeSeries: ((VodWatchProgress) -> Unit)? = null
) {
    val cardShape = RoundedCornerShape(18.dp)
    val resumableProgress = watchProgress?.takeIf { it.isUnfinished }

    Surface(
        color = Color.Transparent,
        shape = cardShape,
        modifier = modifier
            .fillMaxWidth()
            .clip(cardShape)
            .background(Brush.verticalGradient(colors = listOf(CharcoalCard, CharcoalSurface)))
            .dpadFocusHighlight(
                shape = cardShape,
                focusColor = CinemaCrimsonBright,
                unfocusedBorderColor = SubtleCardBorderColor,
                unfocusedBorderWidth = 1.dp
            )
            .clickable(onClick = onOpenDetails)
            .testTag("series_card_${series.id}")
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.Top
            ) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .width(78.dp)
                        .height(114.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(CharcoalElevated)
                        .border(1.dp, CharcoalBorder, RoundedCornerShape(14.dp))
                ) {
                    if (series.posterUrl.isNotBlank()) {
                        AsyncImage(
                            model = series.posterUrl,
                            contentDescription = series.title,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize()
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Default.Tv,
                            contentDescription = null,
                            tint = CinemaCrimsonBright,
                            modifier = Modifier.size(30.dp)
                        )
                    }
                    if (series.rating.isNotBlank()) {
                        Surface(
                            color = Color.Black.copy(alpha = 0.78f),
                            shape = RoundedCornerShape(bottomEnd = 10.dp),
                            modifier = Modifier.align(Alignment.TopStart)
                        ) {
                            Text(
                                text = "★ ${series.rating}",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                color = ChampagneGold,
                                maxLines = 1,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                            )
                        }
                    }
                    if (resumableProgress != null) {
                        VodPosterProgressBar(
                            progressFraction = resumableProgress.progressFraction,
                            modifier = Modifier
                                .align(Alignment.BottomCenter)
                                .fillMaxWidth()
                        )
                    }
                }

                Spacer(modifier = Modifier.width(12.dp))

                Column(modifier = Modifier.weight(1f)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Surface(
                                color = EmeraldOnline.copy(alpha = 0.16f),
                                shape = RoundedCornerShape(6.dp)
                            ) {
                                Text(
                                    text = "SERIE",
                                    style = MaterialTheme.typography.labelSmall.copy(
                                        fontFamily = OutfitFontFamily,
                                        fontWeight = FontWeight.Bold
                                    ),
                                    color = EmeraldOnline,
                                    maxLines = 1,
                                    modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                                )
                            }
                            if (resumableProgress != null) {
                                Surface(
                                    color = ChampagneGold,
                                    shape = RoundedCornerShape(6.dp)
                                ) {
                                    Text(
                                        text = "${resumableProgress.episodeCodeLabel} • ${resumableProgress.formattedPosition}",
                                        style = MaterialTheme.typography.labelSmall.copy(
                                            fontFamily = OutfitFontFamily,
                                            fontWeight = FontWeight.ExtraBold
                                        ),
                                        color = Color.Black,
                                        maxLines = 1,
                                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                    )
                                }
                            }
                            if (series.releaseDate.isNotBlank()) {
                                Text(
                                    text = series.releaseDate.take(4),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = TextWarmGray,
                                    maxLines = 1
                                )
                            }
                        }

                        IconButton(
                            onClick = onToggleFavorite,
                            modifier = Modifier
                                .size(48.dp)
                                .dpadFocusHighlight(CircleShape, ChampagneGold)
                        ) {
                            Icon(
                                imageVector = if (series.isFavorite) Icons.Default.Star else Icons.Outlined.StarBorder,
                                contentDescription = stringResource(R.string.toggle_favorite),
                                tint = if (series.isFavorite) ChampagneGold else TextMutedGray
                            )
                        }
                    }

                    Text(
                        text = series.title,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = TextIvory,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )

                    if (series.genres.isNotEmpty()) {
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = series.genres.take(3).joinToString(" • "),
                            style = MaterialTheme.typography.labelSmall,
                            color = ChampagneGold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    if (series.description.isNotBlank()) {
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = series.description,
                            style = MaterialTheme.typography.bodySmall,
                            color = TextWarmGray,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(12.dp))
            HorizontalDivider(color = CharcoalBorder.copy(alpha = 0.50f))
            Spacer(modifier = Modifier.height(10.dp))

            if (resumableProgress != null && onResumeSeries != null) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Button(
                        onClick = { onResumeSeries(resumableProgress) },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = ChampagneGold,
                            contentColor = Color.Black
                        ),
                        shape = RoundedCornerShape(12.dp),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp),
                        modifier = Modifier
                            .weight(1.35f)
                            .height(42.dp)
                            .dpadFocusHighlight(RoundedCornerShape(12.dp), CinemaCrimsonBright)
                            .testTag("resume_series_${series.id}")
                    ) {
                        Icon(
                            imageVector = Icons.Default.PlayArrow,
                            contentDescription = null,
                            tint = Color.Black,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = "${stringResource(R.string.continue_watching_resume_short)} ${resumableProgress.episodeCodeLabel}",
                            style = MaterialTheme.typography.labelLarge.copy(fontSize = 12.sp),
                            fontWeight = FontWeight.ExtraBold,
                            color = Color.Black,
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    Surface(
                        color = CinemaCrimson.copy(alpha = 0.18f),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .weight(0.75f)
                            .height(42.dp)
                            .border(1.dp, CinemaCrimsonBright.copy(alpha = 0.45f), RoundedCornerShape(12.dp))
                            .clip(RoundedCornerShape(12.dp))
                            .clickable(onClick = onOpenDetails)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.Center,
                            modifier = Modifier.padding(horizontal = 8.dp)
                        ) {
                            Text(
                                text = stringResource(R.string.continue_watching_episodes_short),
                                style = MaterialTheme.typography.labelLarge.copy(fontSize = 12.sp),
                                fontWeight = FontWeight.Bold,
                                color = TextIvory,
                                maxLines = 1,
                                softWrap = false
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.ArrowForward,
                                contentDescription = null,
                                tint = CinemaCrimsonBright,
                                modifier = Modifier.size(15.dp)
                            )
                        }
                    }
                }
            } else {
                Surface(
                    color = CinemaCrimson.copy(alpha = 0.18f),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .border(1.dp, CinemaCrimsonBright.copy(alpha = 0.45f), RoundedCornerShape(12.dp))
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp)
                    ) {
                        Text(
                            text = stringResource(R.string.series_open_episodes),
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Bold,
                            color = TextIvory,
                            maxLines = 1,
                            softWrap = false
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowForward,
                            contentDescription = null,
                            tint = CinemaCrimsonBright,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MovieDetailBottomSheet(
    movie: VodMovie,
    sources: List<StreamSource>,
    isLoadingDetails: Boolean,
    onPlayMovie: (VodMovie, String?, PlayerEngine) -> Unit,
    onDownloadMovie: (VodMovie, String?) -> Unit = { _, _ -> },
    onRetrySources: (VodMovie) -> Unit = {},
    onToggleFavorite: (String) -> Unit,
    onDismiss: () -> Unit,
    watchProgress: VodWatchProgress? = null,
    onRestartMovie: ((VodMovie, String?, PlayerEngine) -> Unit)? = null,
    onRemoveWatchProgress: ((String) -> Unit)? = null
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val prioritizedSources = remember(sources) {
        sources
            .distinctBy { it.url }
            .sortedWith(
                compareByDescending<StreamSource> {
                    it.languages.any { lang -> lang.equals("de", ignoreCase = true) }
                }.thenByDescending {
                    VodHosterDiagnostics.deriveHosterLabel(it.url, it.name) == "VOE"
                }
            )
    }

    val uiSpec = com.example.ui.scale.LocalResponsiveUiSpec.current
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        sheetMaxWidth = uiSpec.detailSheetMaxWidthDp.dp,
        containerColor = CharcoalSurface,
        contentColor = TextIvory,
        modifier = Modifier.testTag("movie_detail_sheet")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = uiSpec.detailSheetMaxWidthDp.dp)
                .verticalScroll(rememberScrollState())
                .padding(
                    horizontal = if (uiSpec.isLargeScreen) 28.dp else 20.dp,
                    vertical = if (uiSpec.isLargeScreen) 14.dp else 8.dp
                )
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.Top,
                horizontalArrangement = Arrangement.spacedBy(if (uiSpec.isLargeScreen) 20.dp else 12.dp)
            ) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .width(if (uiSpec.useTwoColumnDetail) 136.dp else 66.dp)
                        .height(if (uiSpec.useTwoColumnDetail) 198.dp else 96.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(CharcoalCard)
                        .border(1.dp, CharcoalBorder, RoundedCornerShape(14.dp))
                ) {
                    val artworkUrl = movie.posterUrl.ifBlank { movie.backdropUrl }
                    if (artworkUrl.isNotBlank()) {
                        AsyncImage(
                            model = artworkUrl,
                            contentDescription = movie.title,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize()
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Default.Movie,
                            contentDescription = null,
                            tint = CinemaCrimsonBright,
                            modifier = Modifier.size(if (uiSpec.useTwoColumnDetail) 42.dp else 28.dp)
                        )
                    }
                }

                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = movie.title,
                        style = MaterialTheme.typography.titleLarge.copy(
                            fontSize = uiSpec.detailTitleSp.sp,
                            lineHeight = (uiSpec.detailTitleSp * 1.18f).sp
                        ),
                        fontWeight = FontWeight.Bold,
                        color = TextIvory,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )

                    if (uiSpec.useTwoColumnDetail && movie.description.isNotBlank()) {
                        Spacer(modifier = Modifier.height(10.dp))
                        Text(
                            text = movie.description,
                            style = MaterialTheme.typography.bodyLarge.copy(
                                fontSize = uiSpec.detailBodySp.sp,
                                lineHeight = uiSpec.detailBodyLineHeightSp.sp
                            ),
                            color = TextIvory.copy(alpha = 0.92f),
                            maxLines = uiSpec.detailDescriptionMaxLines,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    val metaParts = buildList {
                        if (movie.releaseYear > 0) add(movie.releaseYear.toString())
                        if (movie.runtimeMinutes > 0) add("${movie.runtimeMinutes} Min.")
                        if (movie.rating.isNotBlank()) add("★ ${movie.rating}")
                    }
                    if (metaParts.isNotEmpty()) {
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = metaParts.joinToString(" • "),
                            style = MaterialTheme.typography.labelLarge,
                            color = CinemaCrimsonBright
                        )
                    }

                    if (movie.genres.isNotEmpty()) {
                        Spacer(modifier = Modifier.height(3.dp))
                        Text(
                            text = movie.genres.take(3).joinToString(" • "),
                            style = MaterialTheme.typography.bodySmall,
                            color = ChampagneGold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    IconButton(
                        onClick = { onToggleFavorite(movie.id) },
                        modifier = Modifier
                            .size(48.dp)
                            .clip(CircleShape)
                            .background(CharcoalCard)
                    ) {
                        Icon(
                            imageVector = if (movie.isFavorite) Icons.Default.Star else Icons.Outlined.StarBorder,
                            contentDescription = stringResource(R.string.toggle_favorite),
                            tint = if (movie.isFavorite) ChampagneGold else TextIvory
                        )
                    }
                    IconButton(
                        onClick = onDismiss,
                        modifier = Modifier
                            .size(48.dp)
                            .clip(CircleShape)
                            .background(CharcoalCard)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Close,
                            contentDescription = stringResource(R.string.close_sheet),
                            tint = TextIvory
                        )
                    }
                }
            }

            val resumableMovieProgress = watchProgress?.takeIf { it.isUnfinished }
            if (resumableMovieProgress != null) {
                Spacer(modifier = Modifier.height(12.dp))
                VodResumeBannerCard(
                    progress = resumableMovieProgress,
                    onResume = {
                        onPlayMovie(
                            movie,
                            resumableMovieProgress.preferredSourceUrl ?: prioritizedSources.firstOrNull()?.url,
                            PlayerEngine.NEXUS_PLAYER
                        )
                        onDismiss()
                    },
                    onRestart = {
                        val restartHandler = onRestartMovie
                        if (restartHandler != null) {
                            restartHandler(
                                movie,
                                prioritizedSources.firstOrNull()?.url,
                                PlayerEngine.NEXUS_PLAYER
                            )
                        } else {
                            onPlayMovie(movie, prioritizedSources.firstOrNull()?.url, PlayerEngine.NEXUS_PLAYER)
                        }
                        onDismiss()
                    },
                    onRemove = onRemoveWatchProgress?.let { removeFn ->
                        { removeFn(resumableMovieProgress.progressKey) }
                    },
                    resumeButtonTestTag = "movie_sheet_resume_nexus",
                    restartButtonTestTag = "movie_sheet_restart_nexus"
                )
            }

            Spacer(modifier = Modifier.height(14.dp))
            HorizontalDivider(color = CharcoalBorder.copy(alpha = 0.6f))
            Spacer(modifier = Modifier.height(12.dp))

            SectionTitleRow(
                title = stringResource(R.string.movie_sources_title),
                countBadge = prioritizedSources.size.takeIf { it > 0 }?.toString(),
                accentColor = CinemaCrimsonBright
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = stringResource(R.string.movie_sources_subtitle),
                style = MaterialTheme.typography.bodySmall,
                color = TextWarmGray
            )
            Spacer(modifier = Modifier.height(10.dp))

            if (isLoadingDetails && prioritizedSources.isEmpty()) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.padding(vertical = 12.dp)
                ) {
                    CircularProgressIndicator(color = CinemaCrimsonBright, strokeWidth = 2.dp, modifier = Modifier.size(20.dp))
                    Text(stringResource(R.string.loading_details), style = MaterialTheme.typography.bodyMedium, color = TextWarmGray)
                }
            } else if (prioritizedSources.isEmpty()) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = stringResource(R.string.no_sources_found),
                        style = MaterialTheme.typography.bodyMedium,
                        color = TextMutedGray
                    )
                    OutlinedButton(
                        onClick = { onRetrySources(movie) },
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.dp, CinemaCrimsonBright.copy(alpha = 0.6f)),
                        modifier = Modifier
                            .height(48.dp)
                            .testTag("retry_movie_sources_button")
                    ) {
                        Text(
                            text = stringResource(R.string.retry_find_sources),
                            color = CinemaCrimsonBright,
                            style = MaterialTheme.typography.labelLarge
                        )
                    }
                }
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    prioritizedSources.forEach { src ->
                        val isVoe = VodHosterDiagnostics.deriveHosterLabel(src.url, src.name) == "VOE"
                        StreamSourceMirrorRow(
                            source = src,
                            isRecommended = isVoe,
                            onPlayNexus = {
                                onPlayMovie(movie, src.url, PlayerEngine.NEXUS_PLAYER)
                                onDismiss()
                            },
                            onPlayVlc = {
                                onPlayMovie(movie, src.url, PlayerEngine.VLC_PLAYER)
                                onDismiss()
                            },
                            onDownload = {
                                onDownloadMovie(movie, src.url)
                            }
                        )
                    }
                }
            }

            if ((!uiSpec.useTwoColumnDetail && movie.description.isNotBlank()) || movie.director.isNotBlank() || movie.cast.isNotBlank()) {
                Spacer(modifier = Modifier.height(16.dp))
                HorizontalDivider(color = CharcoalBorder.copy(alpha = 0.6f))
                Spacer(modifier = Modifier.height(12.dp))

                if (!uiSpec.useTwoColumnDetail && movie.description.isNotBlank()) {
                    Text(
                        text = movie.description,
                        style = MaterialTheme.typography.bodyLarge.copy(
                            fontSize = uiSpec.detailBodySp.sp,
                            lineHeight = uiSpec.detailBodyLineHeightSp.sp
                        ),
                        color = TextIvory.copy(alpha = 0.92f)
                    )
                }
                if (movie.director.isNotBlank()) {
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = "Regie: ${movie.director}",
                        style = MaterialTheme.typography.labelLarge.copy(
                            fontSize = (uiSpec.detailBodySp * 0.88f).sp
                        ),
                        color = TextIvory
                    )
                }
                if (movie.cast.isNotBlank()) {
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = "Besetzung: ${movie.cast}",
                        style = MaterialTheme.typography.bodyMedium.copy(
                            fontSize = (uiSpec.detailBodySp * 0.86f).sp,
                            lineHeight = (uiSpec.detailBodySp * 1.22f).sp
                        ),
                        color = TextWarmGray
                    )
                }
            }

            Spacer(modifier = Modifier.height(16.dp))
            HorizontalDivider(color = CharcoalBorder.copy(alpha = 0.6f))
            Spacer(modifier = Modifier.height(12.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Button(
                    onClick = {
                        onPlayMovie(movie, prioritizedSources.firstOrNull()?.url, PlayerEngine.NEXUS_PLAYER)
                        onDismiss()
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = CinemaCrimson,
                        contentColor = Color.White
                    ),
                    shape = RoundedCornerShape(14.dp),
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .dpadFocusHighlight(RoundedCornerShape(14.dp), Color.White)
                        .testTag("movie_sheet_play_nexus")
                ) {
                    Icon(Icons.Default.PlayArrow, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(
                        text = stringResource(R.string.play_nexus),
                        style = MaterialTheme.typography.labelLarge.copy(
                            fontSize = 12.sp,
                            lineHeight = 16.sp,
                            letterSpacing = 0.sp
                        ),
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                OutlinedButton(
                    onClick = {
                        onPlayMovie(movie, prioritizedSources.firstOrNull()?.url, PlayerEngine.VLC_PLAYER)
                        onDismiss()
                    },
                    shape = RoundedCornerShape(14.dp),
                    border = BorderStroke(1.dp, ChampagneGold.copy(alpha = 0.65f)),
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .dpadFocusHighlight(RoundedCornerShape(14.dp), CinemaCrimsonBright)
                        .testTag("movie_sheet_play_vlc")
                ) {
                    Icon(
                        Icons.AutoMirrored.Filled.OpenInNew,
                        contentDescription = null,
                        tint = ChampagneGold,
                        modifier = Modifier.size(15.dp)
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(
                        text = stringResource(R.string.play_vlc),
                        style = MaterialTheme.typography.labelLarge.copy(
                            fontSize = 12.sp,
                            lineHeight = 16.sp,
                            letterSpacing = 0.sp
                        ),
                        fontWeight = FontWeight.SemiBold,
                        color = ChampagneGold,
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            OutlinedButton(
                onClick = {
                    onDownloadMovie(movie, prioritizedSources.firstOrNull()?.url)
                },
                shape = RoundedCornerShape(14.dp),
                border = BorderStroke(1.dp, CharcoalBorder),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .testTag("sheet_download_movie_${movie.id}")
            ) {
                Icon(
                    Icons.Default.Download,
                    contentDescription = null,
                    tint = TextIvory,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = stringResource(R.string.download_action),
                    fontWeight = FontWeight.Bold,
                    color = TextIvory
                )
            }

            Spacer(modifier = Modifier.height(24.dp))
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SeriesDetailBottomSheet(
    series: VodSeries,
    episodeSources: Map<String, List<StreamSource>>,
    isLoadingDetails: Boolean,
    loadingEpisodeSourcesId: String?,
    onPlayEpisode: (VodSeries, SeriesEpisode, String?, PlayerEngine) -> Unit,
    onDownloadEpisode: (VodSeries, SeriesEpisode, String?) -> Unit = { _, _, _ -> },
    onDownloadSeason: (VodSeries, List<SeriesEpisode>) -> Unit = { _, _ -> },
    onLoadEpisodeSources: (VodSeries, SeriesEpisode) -> Unit,
    onToggleFavorite: (String) -> Unit,
    onDismiss: () -> Unit,
    latestSeriesProgress: VodWatchProgress? = null,
    episodeProgressByKey: Map<String, VodWatchProgress> = emptyMap(),
    onResumeSeries: ((VodWatchProgress) -> Unit)? = null,
    onRestartEpisode: ((VodSeries, SeriesEpisode, String?, PlayerEngine) -> Unit)? = null,
    onRemoveWatchProgress: ((String) -> Unit)? = null
) {
    val availableSeasons = androidx.compose.runtime.remember(series.episodes) {
        series.episodes.map { it.seasonNumber }.distinct().sorted()
    }
    val resumableSeriesProgress = latestSeriesProgress?.takeIf { it.isUnfinished }
    val preferredInitialSeason = resumableSeriesProgress
        ?.seasonNumber
        ?.takeIf { availableSeasons.contains(it) }
        ?: availableSeasons.firstOrNull()
        ?: 1
    var selectedSeason by rememberSaveable(series.id, preferredInitialSeason) {
        mutableIntStateOf(preferredInitialSeason)
    }
    val episodesForSeason = androidx.compose.runtime.remember(series.episodes, selectedSeason) {
        series.episodes.filter { it.seasonNumber == selectedSeason }.distinctBy { it.id }
    }

    val uiSpec = com.example.ui.scale.LocalResponsiveUiSpec.current
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false
        )
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.65f))
                .statusBarsPadding()
                .navigationBarsPadding()
                .padding(horizontal = 8.dp, vertical = 6.dp)
        ) {
            Box(
                modifier = Modifier
                    .matchParentSize()
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = onDismiss
                    )
            )
            Surface(
                color = CharcoalSurface,
                contentColor = TextIvory,
                shape = RoundedCornerShape(22.dp),
                border = BorderStroke(1.dp, CharcoalBorder),
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .fillMaxWidth()
                    .widthIn(max = uiSpec.detailSheetMaxWidthDp.dp)
                    .testTag("series_detail_sheet")
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(
                            horizontal = if (uiSpec.isLargeScreen) 28.dp else 20.dp,
                            vertical = 16.dp
                        )
                ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.Top,
                horizontalArrangement = Arrangement.spacedBy(if (uiSpec.useTwoColumnDetail) 18.dp else 10.dp)
            ) {
                if (uiSpec.useTwoColumnDetail && (series.posterUrl.isNotBlank() || series.backdropUrl.isNotBlank())) {
                    Box(
                        modifier = Modifier
                            .width(120.dp)
                            .height(172.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .background(CharcoalCard)
                            .border(1.dp, CharcoalBorder, RoundedCornerShape(14.dp))
                    ) {
                        AsyncImage(
                            model = series.posterUrl.ifBlank { series.backdropUrl },
                            contentDescription = series.title,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize()
                        )
                    }
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = series.title,
                        style = MaterialTheme.typography.headlineMedium.copy(
                            fontSize = uiSpec.detailTitleSp.sp,
                            lineHeight = (uiSpec.detailTitleSp * 1.18f).sp
                        ),
                        fontWeight = FontWeight.Bold,
                        color = TextIvory,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (series.genres.isNotEmpty() || series.rating.isNotBlank()) {
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = buildString {
                                if (series.rating.isNotBlank()) append("★ ${series.rating}")
                                if (series.genres.isNotEmpty()) {
                                    if (isNotEmpty()) append(" • ")
                                    append(series.genres.take(3).joinToString(", "))
                                }
                            },
                            style = MaterialTheme.typography.labelLarge,
                            color = ChampagneGold
                        )
                    }
                    if (uiSpec.useTwoColumnDetail && series.description.isNotBlank()) {
                        Spacer(modifier = Modifier.height(10.dp))
                        Text(
                            text = series.description,
                            style = MaterialTheme.typography.bodyLarge.copy(
                                fontSize = uiSpec.detailBodySp.sp,
                                lineHeight = uiSpec.detailBodyLineHeightSp.sp
                            ),
                            color = TextIvory.copy(alpha = 0.92f),
                            maxLines = uiSpec.detailDescriptionMaxLines,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    IconButton(
                        onClick = { onToggleFavorite(series.id) },
                        modifier = Modifier
                            .size(48.dp)
                            .clip(CircleShape)
                            .background(CharcoalCard)
                    ) {
                        Icon(
                            imageVector = if (series.isFavorite) Icons.Default.Star else Icons.Outlined.StarBorder,
                            contentDescription = stringResource(R.string.toggle_favorite),
                            tint = if (series.isFavorite) ChampagneGold else TextMutedGray
                        )
                    }
                    IconButton(
                        onClick = onDismiss,
                        modifier = Modifier
                            .size(48.dp)
                            .clip(CircleShape)
                            .background(CharcoalCard)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Close,
                            contentDescription = stringResource(R.string.close_sheet),
                            tint = TextIvory
                        )
                    }
                }
            }

            if (!uiSpec.useTwoColumnDetail && series.description.isNotBlank()) {
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = series.description,
                    style = MaterialTheme.typography.bodyLarge.copy(
                        fontSize = uiSpec.detailBodySp.sp,
                        lineHeight = uiSpec.detailBodyLineHeightSp.sp
                    ),
                    color = TextIvory.copy(alpha = 0.92f),
                    maxLines = uiSpec.detailDescriptionMaxLines,
                    overflow = TextOverflow.Ellipsis
                )
            }

            if (resumableSeriesProgress != null && onResumeSeries != null) {
                Spacer(modifier = Modifier.height(10.dp))
                VodResumeBannerCard(
                    progress = resumableSeriesProgress,
                    onResume = {
                        onResumeSeries(resumableSeriesProgress)
                        onDismiss()
                    },
                    onRestart = {
                        val targetEp = series.episodes.firstOrNull {
                            it.seasonNumber == resumableSeriesProgress.seasonNumber &&
                                it.episodeNumber == resumableSeriesProgress.episodeNumber
                        } ?: SeriesEpisode(
                            id = resumableSeriesProgress.episodeId.ifBlank {
                                "${series.id}_s${resumableSeriesProgress.seasonNumber}_e${resumableSeriesProgress.episodeNumber}"
                            },
                            seriesId = series.id,
                            seasonNumber = resumableSeriesProgress.seasonNumber.coerceAtLeast(1),
                            episodeNumber = resumableSeriesProgress.episodeNumber.coerceAtLeast(1),
                            title = resumableSeriesProgress.episodeTitle.ifBlank {
                                resumableSeriesProgress.episodeCodeLabel
                            },
                            releaseDate = "",
                            posterUrl = series.posterUrl
                        )
                        val restartHandler = onRestartEpisode
                        if (restartHandler != null) {
                            restartHandler(series, targetEp, null, PlayerEngine.NEXUS_PLAYER)
                        } else {
                            onPlayEpisode(series, targetEp, null, PlayerEngine.NEXUS_PLAYER)
                        }
                        onDismiss()
                    },
                    onRemove = onRemoveWatchProgress?.let { removeFn ->
                        { removeFn(resumableSeriesProgress.progressKey) }
                    },
                    resumeButtonTestTag = "series_sheet_resume_button",
                    restartButtonTestTag = "series_sheet_restart_button"
                )
            }

            Spacer(modifier = Modifier.height(12.dp))

            if (isLoadingDetails && series.episodes.isEmpty()) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.padding(vertical = 24.dp)
                ) {
                    CircularProgressIndicator(color = CinemaCrimsonBright, strokeWidth = 2.dp, modifier = Modifier.size(22.dp))
                    Text(stringResource(R.string.loading_details), style = MaterialTheme.typography.bodyMedium, color = TextWarmGray)
                }
            } else {
                if (availableSeasons.isNotEmpty()) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        LazyRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            items(availableSeasons, key = { it }) { seasonNum ->
                                val selected = seasonNum == selectedSeason
                                FilterChip(
                                    selected = selected,
                                    onClick = { selectedSeason = seasonNum },
                                    label = {
                                        Text(
                                            text = "Staffel $seasonNum",
                                            style = MaterialTheme.typography.labelLarge,
                                            maxLines = 1,
                                            softWrap = false
                                        )
                                    },
                                    shape = RoundedCornerShape(20.dp),
                                    colors = FilterChipDefaults.filterChipColors(
                                        containerColor = CharcoalCard,
                                        labelColor = TextWarmGray,
                                        selectedContainerColor = CinemaCrimson,
                                        selectedLabelColor = Color.White
                                    ),
                                    border = FilterChipDefaults.filterChipBorder(
                                        enabled = true,
                                        selected = selected,
                                        borderColor = CharcoalBorder,
                                        selectedBorderColor = CinemaCrimsonBright
                                    )
                                )
                            }
                        }

                        if (episodesForSeason.isNotEmpty()) {
                            Surface(
                                color = CharcoalElevated,
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier
                                    .border(
                                        1.dp,
                                        CinemaCrimsonBright.copy(alpha = 0.55f),
                                        RoundedCornerShape(12.dp)
                                    )
                                    .clip(RoundedCornerShape(12.dp))
                                    .clickable { onDownloadSeason(series, episodesForSeason) }
                                    .testTag("download_season_button")
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 9.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Download,
                                        contentDescription = null,
                                        tint = CinemaCrimsonBright,
                                        modifier = Modifier.size(15.dp)
                                    )
                                    Text(
                                        text = stringResource(R.string.download_season_action),
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.Bold,
                                        color = TextIvory,
                                        maxLines = 1,
                                        softWrap = false
                                    )
                                }
                            }
                        }
                    }
                    Spacer(modifier = Modifier.height(8.dp))
                }

                HorizontalDivider(color = CharcoalBorder.copy(alpha = 0.6f))

                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f, fill = false),
                    contentPadding = PaddingValues(vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    items(episodesForSeason, key = { it.id }) { ep ->
                        val loadedMirrors = episodeSources[ep.id]
                        val isLoadingMirrors = loadingEpisodeSourcesId == ep.id
                        val epProgressKey = VodWatchProgress.episodeKey(
                            seriesId = series.id,
                            seasonNumber = ep.seasonNumber,
                            episodeNumber = ep.episodeNumber
                        )
                        val epProgress = episodeProgressByKey[epProgressKey]?.takeIf { it.isUnfinished }

                        Surface(
                            color = CharcoalCard,
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .border(
                                    1.dp,
                                    if (epProgress != null) ChampagneGold.copy(alpha = 0.6f) else SubtleCardBorderColor,
                                    RoundedCornerShape(14.dp)
                                )
                                .clickable { onLoadEpisodeSources(series, ep) }
                        ) {
                            Column(modifier = Modifier.padding(12.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    if (ep.posterUrl.isNotBlank()) {
                                        Box(
                                            modifier = Modifier
                                                .width(68.dp)
                                                .height(44.dp)
                                                .clip(RoundedCornerShape(8.dp))
                                        ) {
                                            AsyncImage(
                                                model = ep.posterUrl,
                                                contentDescription = ep.title,
                                                contentScale = ContentScale.Crop,
                                                modifier = Modifier.fillMaxSize()
                                            )
                                            if (epProgress != null) {
                                                VodPosterProgressBar(
                                                    progressFraction = epProgress.progressFraction,
                                                    modifier = Modifier
                                                        .align(Alignment.BottomCenter)
                                                        .fillMaxWidth()
                                                )
                                            }
                                        }
                                        Spacer(modifier = Modifier.width(10.dp))
                                    }
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = "${ep.codeLabel} • ${ep.title}",
                                            style = MaterialTheme.typography.titleSmall,
                                            fontWeight = FontWeight.SemiBold,
                                            color = TextIvory,
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        if (epProgress != null) {
                                            val progressInfo = buildString {
                                                append("Ab ${epProgress.formattedPosition}")
                                                if (epProgress.remainingMinutes > 0) {
                                                    append(" • ")
                                                    append(
                                                        stringResource(
                                                            R.string.remaining_minutes_format,
                                                            epProgress.remainingMinutes
                                                        )
                                                    )
                                                }
                                            }
                                            Text(
                                                text = progressInfo,
                                                style = MaterialTheme.typography.labelSmall,
                                                fontWeight = FontWeight.Bold,
                                                color = ChampagneGold
                                            )
                                        } else if (ep.releaseDate.isNotBlank()) {
                                            Text(
                                                text = ep.releaseDate,
                                                style = MaterialTheme.typography.labelSmall,
                                                color = TextMutedGray
                                            )
                                        }
                                    }
                                }

                                if (epProgress != null && ep.posterUrl.isBlank()) {
                                    Spacer(modifier = Modifier.height(6.dp))
                                    VodPosterProgressBar(
                                        progressFraction = epProgress.progressFraction,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clip(RoundedCornerShape(999.dp))
                                    )
                                }

                                Spacer(modifier = Modifier.height(10.dp))

                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Surface(
                                        color = if (epProgress != null) ChampagneGold else CinemaCrimson,
                                        shape = RoundedCornerShape(10.dp),
                                        modifier = Modifier
                                            .weight(1f)
                                            .height(40.dp)
                                            .clip(RoundedCornerShape(10.dp))
                                            .clickable {
                                                onPlayEpisode(series, ep, null, PlayerEngine.NEXUS_PLAYER)
                                                onDismiss()
                                            }
                                            .testTag("play_episode_nexus_${ep.id}")
                                    ) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.Center,
                                            modifier = Modifier.padding(horizontal = 8.dp)
                                        ) {
                                            Icon(
                                                imageVector = Icons.Default.PlayArrow,
                                                contentDescription = stringResource(R.string.play_nexus),
                                                tint = if (epProgress != null) Color.Black else Color.White,
                                                modifier = Modifier.size(16.dp)
                                            )
                                            Spacer(modifier = Modifier.width(4.dp))
                                            Text(
                                                text = if (epProgress != null) {
                                                    stringResource(R.string.continue_watching_resume_short)
                                                } else {
                                                    "Nexus"
                                                },
                                                style = MaterialTheme.typography.labelMedium,
                                                fontWeight = FontWeight.Bold,
                                                color = if (epProgress != null) Color.Black else Color.White,
                                                maxLines = 1,
                                                softWrap = false
                                            )
                                        }
                                    }

                                    if (epProgress != null && onRestartEpisode != null) {
                                        Surface(
                                            color = CharcoalElevated,
                                            shape = RoundedCornerShape(10.dp),
                                            modifier = Modifier
                                                .size(width = 48.dp, height = 40.dp)
                                                .border(1.dp, CharcoalBorder, RoundedCornerShape(10.dp))
                                                .clip(RoundedCornerShape(10.dp))
                                                .clickable {
                                                    onRestartEpisode(series, ep, null, PlayerEngine.NEXUS_PLAYER)
                                                    onDismiss()
                                                }
                                                .testTag("restart_episode_nexus_${ep.id}")
                                        ) {
                                            Box(contentAlignment = Alignment.Center) {
                                                Icon(
                                                    imageVector = Icons.Default.Replay,
                                                    contentDescription = stringResource(R.string.continue_watching_restart),
                                                    tint = TextIvory,
                                                    modifier = Modifier.size(18.dp)
                                                )
                                            }
                                        }
                                    }

                                    Surface(
                                        color = CharcoalElevated,
                                        shape = RoundedCornerShape(10.dp),
                                        modifier = Modifier
                                            .weight(1f)
                                            .height(40.dp)
                                            .border(1.dp, ChampagneGold.copy(alpha = 0.6f), RoundedCornerShape(10.dp))
                                            .clip(RoundedCornerShape(10.dp))
                                            .clickable {
                                                onPlayEpisode(series, ep, null, PlayerEngine.VLC_PLAYER)
                                                onDismiss()
                                            }
                                            .testTag("play_episode_vlc_${ep.id}")
                                    ) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.Center,
                                            modifier = Modifier.padding(horizontal = 8.dp)
                                        ) {
                                            Icon(
                                                imageVector = Icons.AutoMirrored.Filled.OpenInNew,
                                                contentDescription = stringResource(R.string.play_vlc),
                                                tint = ChampagneGold,
                                                modifier = Modifier.size(15.dp)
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

                                    Surface(
                                        color = CharcoalElevated,
                                        shape = RoundedCornerShape(10.dp),
                                        modifier = Modifier
                                            .size(width = 48.dp, height = 40.dp)
                                            .border(1.dp, CharcoalBorder, RoundedCornerShape(10.dp))
                                            .clip(RoundedCornerShape(10.dp))
                                            .clickable {
                                                onDownloadEpisode(series, ep, null)
                                            }
                                            .testTag("download_episode_${ep.id}")
                                    ) {
                                        Box(contentAlignment = Alignment.Center) {
                                            Icon(
                                                imageVector = Icons.Default.Download,
                                                contentDescription = stringResource(R.string.download_action),
                                                tint = TextIvory,
                                                modifier = Modifier.size(18.dp)
                                            )
                                        }
                                    }
                                }

                                if (isLoadingMirrors) {
                                    Spacer(modifier = Modifier.height(8.dp))
                                    CircularProgressIndicator(
                                        color = CinemaCrimsonBright,
                                        strokeWidth = 2.dp,
                                        modifier = Modifier.size(16.dp)
                                    )
                                } else if (loadedMirrors != null && loadedMirrors.isEmpty()) {
                                    Spacer(modifier = Modifier.height(8.dp))
                                    Text(
                                        text = "${stringResource(R.string.no_sources_found)} (${stringResource(R.string.retry_find_sources)})",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = TextMutedGray
                                    )
                                } else if (!loadedMirrors.isNullOrEmpty()) {
                                    Spacer(modifier = Modifier.height(8.dp))
                                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                        loadedMirrors.forEach { src ->
                                            StreamSourceMirrorRow(
                                                source = src,
                                                onPlayNexus = {
                                                    onPlayEpisode(series, ep, src.url, PlayerEngine.NEXUS_PLAYER)
                                                    onDismiss()
                                                },
                                                onPlayVlc = {
                                                    onPlayEpisode(series, ep, src.url, PlayerEngine.VLC_PLAYER)
                                                    onDismiss()
                                                },
                                                onDownload = {
                                                    onDownloadEpisode(series, ep, src.url)
                                                }
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
            Spacer(modifier = Modifier.height(6.dp))
                }
            }
        }
    }
}

@Composable
private fun StreamSourceMirrorRow(
    source: StreamSource,
    isRecommended: Boolean = false,
    onPlayNexus: () -> Unit,
    onPlayVlc: () -> Unit,
    onDownload: () -> Unit = {}
) {
    val hosterLabel = remember(source.url, source.name) {
        VodHosterDiagnostics.deriveHosterLabel(source.url, source.name)
    }
    val isGerman = remember(source.languages) {
        source.languages.any { it.equals("de", ignoreCase = true) }
    }
    val badgeColor = if (isGerman) EmeraldOnline else CinemaCrimsonBright
    val rowBackground = if (isRecommended) {
        CinemaCrimson.copy(alpha = 0.12f)
    } else {
        CharcoalElevated
    }
    val rowBorderColor = if (isRecommended) {
        CinemaCrimsonBright.copy(alpha = 0.55f)
    } else {
        CharcoalBorder
    }

    Surface(
        color = rowBackground,
        shape = RoundedCornerShape(12.dp),
        modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, rowBorderColor, RoundedCornerShape(12.dp))
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onPlayNexus)
            .testTag("source_mirror_row_$hosterLabel")
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Surface(
                        color = badgeColor.copy(alpha = 0.16f),
                        shape = RoundedCornerShape(6.dp),
                        modifier = Modifier.border(
                            1.dp,
                            badgeColor.copy(alpha = 0.45f),
                            RoundedCornerShape(6.dp)
                        )
                    ) {
                        Text(
                            text = hosterLabel,
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = badgeColor,
                            maxLines = 1,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                        )
                    }
                    if (isRecommended) {
                        Surface(
                            color = CinemaCrimson,
                            shape = RoundedCornerShape(6.dp)
                        ) {
                            Text(
                                text = stringResource(R.string.recommended_source_badge),
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                color = Color.White,
                                maxLines = 1,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                            )
                        }
                    }
                    if (!source.tag.isNullOrBlank()) {
                        Text(
                            text = source.tag,
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = ChampagneGold,
                            maxLines = 1
                        )
                    }
                    if (source.languages.isNotEmpty()) {
                        Text(
                            text = source.languages.joinToString("/").uppercase(),
                            style = MaterialTheme.typography.labelSmall,
                            color = TextWarmGray,
                            maxLines = 1
                        )
                    }
                }
                Text(
                    text = source.displayLabel,
                    style = MaterialTheme.typography.bodySmall,
                    color = TextWarmGray,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Spacer(modifier = Modifier.width(8.dp))
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                Surface(
                    color = CinemaCrimson,
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier
                        .defaultMinSize(minWidth = 48.dp, minHeight = 44.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .clickable(onClick = onPlayNexus)
                        .testTag("source_play_nexus_$hosterLabel")
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Text(
                            text = "Nexus",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = Color.White,
                            maxLines = 1,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                        )
                    }
                }
                Surface(
                    color = ChampagneGold.copy(alpha = 0.16f),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier
                        .defaultMinSize(minWidth = 48.dp, minHeight = 44.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .clickable(onClick = onPlayVlc)
                        .testTag("source_play_vlc_$hosterLabel")
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Text(
                            text = "VLC",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = ChampagneGold,
                            maxLines = 1,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                        )
                    }
                }
                Surface(
                    color = CharcoalCard,
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier
                        .defaultMinSize(minWidth = 44.dp, minHeight = 44.dp)
                        .border(1.dp, CharcoalBorder, RoundedCornerShape(10.dp))
                        .clip(RoundedCornerShape(10.dp))
                        .clickable(onClick = onDownload)
                        .testTag("source_download_$hosterLabel")
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Default.Download,
                            contentDescription = stringResource(R.string.download_action),
                            tint = TextIvory,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }
        }
    }
}
