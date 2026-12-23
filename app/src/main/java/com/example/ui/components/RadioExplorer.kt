package com.example.ui.components

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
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
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.BookmarkAdd
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.filled.Radio
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.outlined.StarBorder
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.example.R
import com.example.data.radio.RadioStationEntity
import com.example.data.radio.RadioSyncState
import com.example.domain.model.PlayerEngine
import com.example.ui.theme.ChampagneGold
import com.example.ui.theme.ChampagneGoldContainer
import com.example.ui.theme.CharcoalBg
import com.example.ui.theme.CharcoalBorder
import com.example.ui.theme.CharcoalCard
import com.example.ui.theme.CharcoalElevated
import com.example.ui.theme.CharcoalSurface
import com.example.ui.theme.CinemaCrimson
import com.example.ui.theme.CinemaCrimsonBright
import com.example.ui.theme.CinemaCrimsonContainer
import com.example.ui.theme.EmeraldOnline
import com.example.ui.theme.JetBrainsMonoFamily
import com.example.ui.theme.LivePulseRed
import com.example.ui.theme.OutfitFontFamily
import com.example.ui.theme.TextIvory
import com.example.ui.theme.TextMutedGray
import com.example.ui.theme.TextWarmGray
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

enum class RadioSearchScope {
    LOCAL_DB,
    ONLINE_WORLDWIDE
}

enum class RadioRegionFilter(val label: String) {
    ALL("Alle"),
    DEUTSCHROCK("Deutschrock"),
    FAVORITES("Favoriten"),
    GERMANY("Deutschland"),
    AUSTRIA("Österreich"),
    SWITZERLAND("Schweiz"),
    ROCK_METAL("Rock & Metal"),
    POP_CHARTS("Pop & Charts"),
    SCHLAGER("Schlager"),
    INFO_NEWS("Info & News"),
    ELECTRONIC("Electronic"),
    KLASSIK_KULTUR("Klassik & Kultur")
}

@Composable
fun RadioExplorerScreen(
    localRadioStations: List<RadioStationEntity>,
    onlineSearchResults: List<RadioStationEntity>,
    syncState: RadioSyncState,
    isSearchingOnline: Boolean,
    onlineSearchError: String?,
    activeRadioStationUuid: String?,
    onPlayStation: (RadioStationEntity, PlayerEngine?) -> Unit,
    onToggleFavorite: (RadioStationEntity) -> Unit,
    onSyncRadioBrowser: () -> Unit,
    onSearchOnline: (query: String, onlyMp3: Boolean) -> Unit,
    onClearOnlineSearch: () -> Unit,
    onSaveStationLocally: (RadioStationEntity) -> Unit,
    onOpenRecordings: () -> Unit,
    modifier: Modifier = Modifier
) {
    var searchScope by rememberSaveable { mutableStateOf(RadioSearchScope.LOCAL_DB) }
    var selectedFilter by rememberSaveable { mutableStateOf(RadioRegionFilter.ALL) }
    var searchQuery by rememberSaveable { mutableStateOf("") }
    var onlyMp3Filter by rememberSaveable { mutableStateOf(false) }

    val localUuidSet = remember(localRadioStations) {
        localRadioStations.mapTo(HashSet(localRadioStations.size)) { it.stationUuid }
    }

    LaunchedEffect(searchScope, searchQuery, onlyMp3Filter) {
        if (searchScope == RadioSearchScope.ONLINE_WORLDWIDE) {
            if (searchQuery.trim().length >= 2) {
                onSearchOnline(searchQuery, onlyMp3Filter)
            } else {
                onClearOnlineSearch()
            }
        }
    }

    val displayedStations by androidx.compose.runtime.produceState<List<RadioStationEntity>>(
        initialValue = emptyList(),
        key1 = searchScope,
        key2 = localRadioStations,
        key3 = Triple(onlineSearchResults, selectedFilter, searchQuery to onlyMp3Filter)
    ) {
        value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
            if (searchScope == RadioSearchScope.ONLINE_WORLDWIDE) {
                if (onlyMp3Filter) onlineSearchResults.filter { it.isMp3Stream() } else onlineSearchResults
            } else {
                var list = when (selectedFilter) {
                    RadioRegionFilter.ALL -> localRadioStations
                    RadioRegionFilter.DEUTSCHROCK -> localRadioStations.filter { it.isDeutschrock }
                    RadioRegionFilter.FAVORITES -> localRadioStations.filter { it.isFavorite }
                    RadioRegionFilter.GERMANY -> localRadioStations.filter { it.countryCode == "DE" }
                    RadioRegionFilter.AUSTRIA -> localRadioStations.filter { it.countryCode == "AT" }
                    RadioRegionFilter.SWITZERLAND -> localRadioStations.filter { it.countryCode == "CH" }
                    RadioRegionFilter.ROCK_METAL -> localRadioStations.filter {
                        val g = "${it.name} ${it.tags}".uppercase()
                        it.isDeutschrock || g.contains("ROCK") || g.contains("METAL") ||
                            g.contains("ALTERNATIVE") || g.contains("PUNK")
                    }
                    RadioRegionFilter.POP_CHARTS -> localRadioStations.filter {
                        val g = "${it.name} ${it.tags}".uppercase()
                        g.contains("POP") || g.contains("HIT") || g.contains("CHARTS") ||
                            g.contains("TOP") || g.contains("ANTENNE")
                    }
                    RadioRegionFilter.SCHLAGER -> localRadioStations.filter {
                        val g = "${it.name} ${it.tags}".uppercase()
                        g.contains("SCHLAGER") || g.contains("VOLK") || g.contains("HEIMAT") ||
                            g.contains("PALOMA") || g.contains("BALLERMANN")
                    }
                    RadioRegionFilter.INFO_NEWS -> localRadioStations.filter {
                        val g = "${it.name} ${it.tags}".uppercase()
                        g.contains("INFO") || g.contains("NEWS") || g.contains("AKTUELL") ||
                            g.contains("DLF") || g.contains("TALK")
                    }
                    RadioRegionFilter.ELECTRONIC -> localRadioStations.filter {
                        val g = "${it.name} ${it.tags}".uppercase()
                        g.contains("ELECTRO") || g.contains("DANCE") || g.contains("HOUSE") ||
                            g.contains("TECHNO") || g.contains("EDM")
                    }
                    RadioRegionFilter.KLASSIK_KULTUR -> localRadioStations.filter {
                        val g = "${it.name} ${it.tags}".uppercase()
                        g.contains("KLASSIK") || g.contains("KULTUR") || g.contains("JAZZ") ||
                            g.contains("CLASSIC")
                    }
                }

                if (onlyMp3Filter) {
                    list = list.filter { it.isMp3Stream() }
                }

                if (searchQuery.isNotBlank()) {
                    val q = searchQuery.trim()
                    list = list.filter {
                        it.name.contains(q, ignoreCase = true) ||
                            it.tags.contains(q, ignoreCase = true) ||
                            it.country.contains(q, ignoreCase = true) ||
                            it.countryCode.contains(q, ignoreCase = true)
                    }
                }

                // Precompute sort keys once instead of calling lowercase() on every comparison
                list.map { st ->
                    val countryRank = when (st.countryCode) {
                        "DE" -> 0
                        "AT" -> 1
                        "CH" -> 2
                        else -> 3
                    }
                    Triple(st, countryRank, st.name.lowercase())
                }.sortedWith(
                    compareByDescending<Triple<RadioStationEntity, Int, String>> { it.first.isDeutschrock }
                        .thenByDescending { it.first.isFavorite }
                        .thenBy { it.second }
                        .thenByDescending { it.first.votes }
                        .thenBy { it.third }
                ).map { it.first }
            }
        }
    }

    val notSyncedLabel = stringResource(R.string.radio_not_synced_yet)
    val lastSyncLabel = remember(syncState.lastSyncedAt, notSyncedLabel) {
        if (syncState.lastSyncedAt > 0L) {
            val fmt = SimpleDateFormat("dd.MM. HH:mm", Locale.GERMAN)
            "Sync: ${fmt.format(Date(syncState.lastSyncedAt))}"
        } else {
            notSyncedLabel
        }
    }

    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .background(CharcoalBg)
            .testTag("radio_explorer_view")
    ) {
        val columns = when {
            maxWidth >= 980.dp -> 3
            maxWidth >= 600.dp -> 2
            else -> 1
        }
        val isCompactTvLayout = maxHeight < 460.dp || maxWidth >= 600.dp

        LazyVerticalGrid(
            columns = GridCells.Fixed(columns),
            contentPadding = PaddingValues(bottom = 14.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier
                .fillMaxSize()
                .testTag("radio_grid")
        ) {
            item(
                key = "radio_header_controls",
                span = { GridItemSpan(maxLineSpan) }
            ) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    // Header Row: Title + Counter + Recordings & Sync Actions
                    Surface(
                        color = CharcoalSurface,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(
                                    horizontal = 14.dp,
                                    vertical = if (isCompactTvLayout) 6.dp else 10.dp
                                ),
                            verticalArrangement = Arrangement.spacedBy(if (isCompactTvLayout) 6.dp else 8.dp)
                        ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Surface(
                            color = CinemaCrimsonContainer,
                            shape = RoundedCornerShape(12.dp),
                            border = BorderStroke(1.dp, CinemaCrimsonBright.copy(alpha = 0.55f))
                        ) {
                            Icon(
                                imageVector = Icons.Default.Radio,
                                contentDescription = stringResource(R.string.nav_radio),
                                tint = CinemaCrimsonBright,
                                modifier = Modifier
                                    .padding(8.dp)
                                    .size(20.dp)
                            )
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = stringResource(R.string.radio_title),
                                style = MaterialTheme.typography.titleMedium,
                                fontFamily = OutfitFontFamily,
                                fontWeight = FontWeight.Bold,
                                color = TextIvory,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = "${displayedStations.size} angezeigt • ${localRadioStations.size} DB • $lastSyncLabel",
                                style = MaterialTheme.typography.labelSmall,
                                fontFamily = JetBrainsMonoFamily,
                                color = TextWarmGray,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Surface(
                            color = CharcoalElevated,
                            shape = RoundedCornerShape(10.dp),
                            border = BorderStroke(1.dp, CharcoalBorder),
                            modifier = Modifier
                                .clip(RoundedCornerShape(10.dp))
                                .dpadFocusHighlight(RoundedCornerShape(10.dp), CinemaCrimsonBright)
                                .clickable(onClick = onOpenRecordings)
                                .testTag("radio_open_recordings_button")
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Download,
                                    contentDescription = stringResource(R.string.radio_recordings_button),
                                    tint = ChampagneGold,
                                    modifier = Modifier.size(15.dp)
                                )
                                Text(
                                    text = stringResource(R.string.radio_recordings_button),
                                    style = MaterialTheme.typography.labelSmall,
                                    fontFamily = OutfitFontFamily,
                                    fontWeight = FontWeight.Bold,
                                    color = TextIvory,
                                    maxLines = 1,
                                    softWrap = false
                                )
                            }
                        }

                        Surface(
                            color = if (syncState.isSyncing) CinemaCrimson.copy(alpha = 0.25f) else CinemaCrimson,
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier
                                .clip(RoundedCornerShape(10.dp))
                                .dpadFocusHighlight(RoundedCornerShape(10.dp), Color.White)
                                .clickable(enabled = !syncState.isSyncing, onClick = onSyncRadioBrowser)
                                .testTag("radio_sync_button")
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp)
                            ) {
                                RadioSyncRefreshIcon(
                                    isSyncing = syncState.isSyncing,
                                    contentDescription = stringResource(R.string.radio_sync_button)
                                )
                                Text(
                                    text = if (syncState.isSyncing) {
                                        stringResource(R.string.radio_syncing_button)
                                    } else {
                                        stringResource(R.string.radio_sync_button)
                                    },
                                    style = MaterialTheme.typography.labelSmall,
                                    fontFamily = OutfitFontFamily,
                                    fontWeight = FontWeight.Bold,
                                    color = Color.White,
                                    maxLines = 1,
                                    softWrap = false
                                )
                            }
                        }
                    }
                }

                // Sync status or error banner
                val isSyncErr = !syncState.errorMessage.isNullOrBlank() && !syncState.isSyncing
                if (syncState.isSyncing || isSyncErr) {
                    Surface(
                        color = if (isSyncErr) LivePulseRed.copy(alpha = 0.14f) else CinemaCrimson.copy(alpha = 0.14f),
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(
                            1.dp,
                            if (isSyncErr) LivePulseRed.copy(alpha = 0.55f) else CinemaCrimsonBright.copy(alpha = 0.45f)
                        ),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                        ) {
                            if (syncState.isSyncing) {
                                CircularProgressIndicator(
                                    color = CinemaCrimsonBright,
                                    strokeWidth = 2.dp,
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                            Text(
                                text = if (isSyncErr) {
                                    syncState.errorMessage.orEmpty()
                                } else {
                                    syncState.statusText.ifBlank { "Synchronisiere radio-browser.info…" }
                                },
                                style = MaterialTheme.typography.labelMedium,
                                color = if (isSyncErr) LivePulseRed else TextIvory,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }

                // Search input
                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = { searchQuery = it },
                    singleLine = true,
                    placeholder = {
                        Text(
                            text = if (searchScope == RadioSearchScope.ONLINE_WORLDWIDE) {
                                stringResource(R.string.radio_search_online_hint)
                            } else {
                                stringResource(R.string.radio_search_local_hint)
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = TextMutedGray,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    },
                    leadingIcon = {
                        Icon(
                            imageVector = if (searchScope == RadioSearchScope.ONLINE_WORLDWIDE) {
                                Icons.Default.Public
                            } else {
                                Icons.Default.Search
                            },
                            contentDescription = null,
                            tint = if (searchScope == RadioSearchScope.ONLINE_WORLDWIDE) {
                                ChampagneGold
                            } else {
                                CinemaCrimsonBright
                            }
                        )
                    },
                    trailingIcon = {
                        if (isSearchingOnline && searchScope == RadioSearchScope.ONLINE_WORLDWIDE) {
                            CircularProgressIndicator(
                                color = ChampagneGold,
                                strokeWidth = 2.dp,
                                modifier = Modifier.size(18.dp)
                            )
                        } else if (searchQuery.isNotEmpty()) {
                            IconButton(
                                onClick = {
                                    searchQuery = ""
                                    onClearOnlineSearch()
                                },
                                modifier = Modifier.size(48.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Close,
                                    contentDescription = stringResource(R.string.clear_search),
                                    tint = TextWarmGray
                                )
                            }
                        }
                    },
                    shape = RoundedCornerShape(14.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = if (searchScope == RadioSearchScope.ONLINE_WORLDWIDE) {
                            ChampagneGold
                        } else {
                            CinemaCrimsonBright
                        },
                        unfocusedBorderColor = CharcoalBorder,
                        focusedContainerColor = CharcoalCard,
                        unfocusedContainerColor = CharcoalCard,
                        focusedTextColor = TextIvory,
                        unfocusedTextColor = TextIvory,
                        cursorColor = CinemaCrimsonBright
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("radio_search_input")
                )

                // Scope pills (Local DB vs Worldwide Online) + Only MP3 toggle
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    RadioScopePill(
                        label = "${stringResource(R.string.radio_scope_local)} (${localRadioStations.size})",
                        selected = searchScope == RadioSearchScope.LOCAL_DB,
                        accentColor = CinemaCrimsonBright,
                        testTag = "radio_scope_local",
                        onClick = { searchScope = RadioSearchScope.LOCAL_DB },
                        modifier = Modifier.weight(1f)
                    )
                    RadioScopePill(
                        label = stringResource(R.string.radio_scope_online),
                        selected = searchScope == RadioSearchScope.ONLINE_WORLDWIDE,
                        accentColor = ChampagneGold,
                        testTag = "radio_scope_online",
                        onClick = { searchScope = RadioSearchScope.ONLINE_WORLDWIDE },
                        modifier = Modifier.weight(1f)
                    )
                    Surface(
                        color = if (onlyMp3Filter) EmeraldOnline.copy(alpha = 0.22f) else CharcoalCard,
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(
                            1.dp,
                            if (onlyMp3Filter) EmeraldOnline else CharcoalBorder
                        ),
                        modifier = Modifier
                            .clip(RoundedCornerShape(12.dp))
                            .dpadFocusHighlight(RoundedCornerShape(12.dp), EmeraldOnline)
                            .clickable { onlyMp3Filter = !onlyMp3Filter }
                            .testTag("radio_filter_only_mp3")
                    ) {
                        Text(
                            text = stringResource(R.string.radio_only_mp3),
                            style = MaterialTheme.typography.labelSmall,
                            fontFamily = OutfitFontFamily,
                            fontWeight = FontWeight.Bold,
                            color = if (onlyMp3Filter) EmeraldOnline else TextWarmGray,
                            maxLines = 1,
                            softWrap = false,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 9.dp)
                        )
                    }
                }
            }
        }

                    // Category / Region Chips (Local DB mode)
                    if (searchScope == RadioSearchScope.LOCAL_DB) {
                        LazyRow(
                            contentPadding = PaddingValues(
                                horizontal = 14.dp,
                                vertical = if (isCompactTvLayout) 4.dp else 6.dp
                            ),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            items(RadioRegionFilter.entries, key = { it.name }) { filter ->
                                val isSelected = selectedFilter == filter
                                val isDeutschrock = filter == RadioRegionFilter.DEUTSCHROCK
                                FilterChip(
                                    selected = isSelected,
                                    onClick = { selectedFilter = filter },
                                    label = {
                                        Text(
                                            text = filter.label,
                                            fontFamily = OutfitFontFamily,
                                            fontWeight = if (isSelected || isDeutschrock) FontWeight.Bold else FontWeight.Medium,
                                            maxLines = 1,
                                            softWrap = false
                                        )
                                    },
                                    colors = FilterChipDefaults.filterChipColors(
                                        selectedContainerColor = if (isDeutschrock) ChampagneGold else CinemaCrimson,
                                        selectedLabelColor = if (isDeutschrock) Color.Black else Color.White,
                                        containerColor = if (isDeutschrock) ChampagneGoldContainer else CharcoalCard,
                                        labelColor = if (isDeutschrock) ChampagneGold else TextWarmGray
                                    ),
                                    border = FilterChipDefaults.filterChipBorder(
                                        enabled = true,
                                        selected = isSelected,
                                        borderColor = if (isDeutschrock) ChampagneGold.copy(alpha = 0.55f) else CharcoalBorder,
                                        selectedBorderColor = if (isDeutschrock) ChampagneGold else CinemaCrimsonBright
                                    ),
                                    modifier = Modifier
                                        .dpadFocusHighlight(RoundedCornerShape(10.dp), CinemaCrimsonBright)
                                        .testTag("radio_filter_${filter.name.lowercase()}")
                                )
                            }
                        }
                    }
                }
            }

            // Content Grid or Empty States
            when {
                searchScope == RadioSearchScope.ONLINE_WORLDWIDE && searchQuery.trim().length < 2 -> {
                    item(key = "radio_empty_online", span = { GridItemSpan(maxLineSpan) }) {
                        RadioEmptyState(
                            title = stringResource(R.string.radio_online_prompt_title),
                            subtitle = stringResource(R.string.radio_online_prompt_subtitle),
                            actionLabel = null,
                            onAction = {},
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 24.dp)
                        )
                    }
                }
                searchScope == RadioSearchScope.ONLINE_WORLDWIDE && !onlineSearchError.isNullOrBlank() -> {
                    item(key = "radio_error_online", span = { GridItemSpan(maxLineSpan) }) {
                        RadioEmptyState(
                            title = "Online-Suche fehlgeschlagen",
                            subtitle = onlineSearchError,
                            actionLabel = "Erneut suchen",
                            onAction = { onSearchOnline(searchQuery, onlyMp3Filter) },
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 24.dp)
                        )
                    }
                }
                displayedStations.isEmpty() -> {
                    item(key = "radio_empty_list", span = { GridItemSpan(maxLineSpan) }) {
                        val isDbEmpty = localRadioStations.isEmpty() && searchScope == RadioSearchScope.LOCAL_DB
                        RadioEmptyState(
                            title = if (isDbEmpty) {
                                stringResource(R.string.radio_empty_db_title)
                            } else {
                                stringResource(R.string.radio_empty_search_title)
                            },
                            subtitle = if (isDbEmpty) {
                                stringResource(R.string.radio_empty_db_subtitle)
                            } else {
                                stringResource(R.string.radio_empty_search_subtitle)
                            },
                            actionLabel = when {
                                isDbEmpty -> stringResource(R.string.radio_sync_now)
                                searchScope == RadioSearchScope.LOCAL_DB && searchQuery.isNotBlank() ->
                                    stringResource(R.string.radio_search_online_action)
                                else -> null
                            },
                            onAction = {
                                if (isDbEmpty) {
                                    onSyncRadioBrowser()
                                } else if (searchScope == RadioSearchScope.LOCAL_DB && searchQuery.isNotBlank()) {
                                    searchScope = RadioSearchScope.ONLINE_WORLDWIDE
                                }
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 24.dp)
                        )
                    }
                }
                else -> {
                    items(
                        items = displayedStations,
                        key = { "${searchScope.name}_${it.stationUuid}" }
                    ) { station ->
                        val isSavedLocally = station.stationUuid in localUuidSet
                        Box(
                            modifier = Modifier.padding(horizontal = 14.dp)
                        ) {
                            RadioStationCard(
                                station = station,
                                isPlaying = station.stationUuid == activeRadioStationUuid,
                                isSavedLocally = isSavedLocally,
                                onPlayDefault = { onPlayStation(station, null) },
                                onPlayNexus = { onPlayStation(station, PlayerEngine.NEXUS_PLAYER) },
                                onPlayVlc = { onPlayStation(station, PlayerEngine.VLC_PLAYER) },
                                onToggleFavorite = { onToggleFavorite(station) },
                                onSaveLocally = { onSaveStationLocally(station) }
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun RadioScopePill(
    label: String,
    selected: Boolean,
    accentColor: Color,
    testTag: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        color = if (selected) accentColor.copy(alpha = 0.22f) else CharcoalCard,
        shape = RoundedCornerShape(12.dp),
        border = BorderStroke(
            width = if (selected) 1.5.dp else 1.dp,
            color = if (selected) accentColor else CharcoalBorder
        ),
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .dpadFocusHighlight(RoundedCornerShape(12.dp), accentColor)
            .clickable(onClick = onClick)
            .testTag(testTag)
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            fontFamily = OutfitFontFamily,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            color = if (selected) TextIvory else TextWarmGray,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 9.dp)
        )
    }
}

@Composable
private fun RadioEmptyState(
    title: String,
    subtitle: String,
    actionLabel: String?,
    onAction: () -> Unit,
    modifier: Modifier = Modifier
) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .fillMaxWidth()
            .padding(24.dp)
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Surface(
                color = CinemaCrimsonContainer,
                shape = CircleShape,
                border = BorderStroke(1.dp, CinemaCrimsonBright.copy(alpha = 0.45f))
            ) {
                androidx.compose.foundation.Image(
                    painter = androidx.compose.ui.res.painterResource(id = R.drawable.diablos_emblem_transparent),
                    contentDescription = null,
                    contentScale = ContentScale.Fit,
                    modifier = Modifier
                        .padding(10.dp)
                        .size(48.dp)
                )
            }
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                fontFamily = OutfitFontFamily,
                fontWeight = FontWeight.Bold,
                color = TextIvory,
                textAlign = TextAlign.Center
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = TextWarmGray,
                textAlign = TextAlign.Center
            )
            if (!actionLabel.isNullOrBlank()) {
                Spacer(modifier = Modifier.height(4.dp))
                Button(
                    onClick = onAction,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = CinemaCrimson,
                        contentColor = Color.White
                    ),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Text(
                        text = actionLabel,
                        fontFamily = OutfitFontFamily,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }
    }
}

@Composable
fun RadioStationCard(
    station: RadioStationEntity,
    isPlaying: Boolean,
    isSavedLocally: Boolean,
    onPlayDefault: () -> Unit,
    onPlayNexus: () -> Unit,
    onPlayVlc: () -> Unit,
    onToggleFavorite: () -> Unit,
    onSaveLocally: () -> Unit,
    modifier: Modifier = Modifier
) {
    val cardShape = RoundedCornerShape(16.dp)
    val borderColor = when {
        isPlaying -> CinemaCrimsonBright
        station.isDeutschrock -> ChampagneGold.copy(alpha = 0.65f)
        else -> CharcoalBorder
    }

    Surface(
        color = CharcoalCard,
        shape = cardShape,
        border = BorderStroke(if (isPlaying) 1.5.dp else 1.dp, borderColor),
        modifier = modifier
            .fillMaxWidth()
            .clip(cardShape)
            .dpadFocusHighlight(cardShape, CinemaCrimsonBright)
            .clickable(onClick = onPlayDefault)
            .testTag("radio_card_${station.stationUuid}")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            // Top Meta Row: Country Flag + Quality Badge + Deutschrock Badge + Favorite Button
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
                    val flag = when (station.countryCode) {
                        "DE" -> "🇩🇪"
                        "AT" -> "🇦🇹"
                        "CH" -> "🇨🇭"
                        else -> "🌐"
                    }
                    Surface(
                        color = CharcoalElevated,
                        shape = RoundedCornerShape(6.dp)
                    ) {
                        Text(
                            text = "$flag ${station.countryCode}",
                            style = MaterialTheme.typography.labelSmall,
                            fontFamily = JetBrainsMonoFamily,
                            fontWeight = FontWeight.Bold,
                            color = TextIvory,
                            maxLines = 1,
                            softWrap = false,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                        )
                    }

                    val badgeColor = if (station.isMp3Stream()) EmeraldOnline else ChampagneGold
                    Surface(
                        color = badgeColor.copy(alpha = 0.16f),
                        shape = RoundedCornerShape(6.dp),
                        border = BorderStroke(0.8.dp, badgeColor.copy(alpha = 0.45f))
                    ) {
                        Text(
                            text = station.qualityBadge(),
                            style = MaterialTheme.typography.labelSmall,
                            fontFamily = JetBrainsMonoFamily,
                            fontWeight = FontWeight.Bold,
                            color = badgeColor,
                            maxLines = 1,
                            softWrap = false,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                        )
                    }

                    if (station.isDeutschrock) {
                        Surface(
                            color = ChampagneGoldContainer,
                            shape = RoundedCornerShape(6.dp),
                            border = BorderStroke(0.8.dp, ChampagneGold.copy(alpha = 0.55f))
                        ) {
                            Text(
                                text = "ROCK",
                                style = MaterialTheme.typography.labelSmall,
                                fontFamily = OutfitFontFamily,
                                fontWeight = FontWeight.Bold,
                                color = ChampagneGold,
                                maxLines = 1,
                                softWrap = false,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                            )
                        }
                    }
                }

                IconButton(
                    onClick = onToggleFavorite,
                    modifier = Modifier
                        .size(48.dp)
                        .dpadFocusHighlight(CircleShape, ChampagneGold)
                        .testTag("radio_fav_${station.stationUuid}")
                ) {
                    Icon(
                        imageVector = if (station.isFavorite) Icons.Filled.Star else Icons.Outlined.StarBorder,
                        contentDescription = stringResource(R.string.toggle_favorite),
                        tint = if (station.isFavorite) ChampagneGold else TextWarmGray
                    )
                }
            }

            // Station Logo + Name + Tags
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(46.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(CharcoalElevated)
                        .border(
                            1.dp,
                            if (isPlaying) CinemaCrimsonBright else CharcoalBorder,
                            RoundedCornerShape(12.dp)
                        )
                ) {
                    if (station.favicon.isNotBlank()) {
                        AsyncImage(
                            model = station.favicon,
                            contentDescription = station.name,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .fillMaxSize()
                                .clip(RoundedCornerShape(12.dp))
                        )
                    } else {
                        androidx.compose.foundation.Image(
                            painter = androidx.compose.ui.res.painterResource(id = R.drawable.diablos_emblem_transparent),
                            contentDescription = null,
                            contentScale = ContentScale.Fit,
                            modifier = Modifier.size(34.dp)
                        )
                    }
                }

                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Text(
                        text = station.name,
                        style = MaterialTheme.typography.titleSmall,
                        fontFamily = OutfitFontFamily,
                        fontWeight = FontWeight.Bold,
                        color = if (isPlaying) CinemaCrimsonBright else TextIvory,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = station.displayCategory(),
                        style = MaterialTheme.typography.bodySmall,
                        color = TextWarmGray,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            // Bottom Actions: NexusPlayer + VLC + optional Save Locally (for online hits)
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Surface(
                    color = CinemaCrimson,
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(10.dp))
                        .dpadFocusHighlight(RoundedCornerShape(10.dp), Color.White)
                        .clickable(onClick = onPlayNexus)
                        .testTag("radio_play_nexus_${station.stationUuid}")
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.PlayArrow,
                            contentDescription = null,
                            tint = Color.White,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = stringResource(R.string.play_nexus),
                            style = MaterialTheme.typography.labelMedium,
                            fontFamily = OutfitFontFamily,
                            fontWeight = FontWeight.Bold,
                            color = Color.White,
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                }

                Surface(
                    color = ChampagneGoldContainer,
                    shape = RoundedCornerShape(10.dp),
                    border = BorderStroke(1.dp, ChampagneGold.copy(alpha = 0.5f)),
                    modifier = Modifier
                        .clip(RoundedCornerShape(10.dp))
                        .dpadFocusHighlight(RoundedCornerShape(10.dp), ChampagneGold)
                        .clickable(onClick = onPlayVlc)
                        .testTag("radio_play_vlc_${station.stationUuid}")
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.OpenInNew,
                            contentDescription = stringResource(R.string.play_vlc),
                            tint = ChampagneGold,
                            modifier = Modifier.size(14.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = "VLC",
                            style = MaterialTheme.typography.labelMedium,
                            fontFamily = OutfitFontFamily,
                            fontWeight = FontWeight.Bold,
                            color = ChampagneGold,
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                }

                if (!isSavedLocally) {
                    Surface(
                        color = CharcoalElevated,
                        shape = RoundedCornerShape(10.dp),
                        border = BorderStroke(1.dp, EmeraldOnline.copy(alpha = 0.55f)),
                        modifier = Modifier
                            .clip(RoundedCornerShape(10.dp))
                            .dpadFocusHighlight(RoundedCornerShape(10.dp), EmeraldOnline)
                            .clickable(onClick = onSaveLocally)
                            .testTag("radio_save_local_${station.stationUuid}")
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.Center,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.BookmarkAdd,
                                contentDescription = stringResource(R.string.radio_save_local),
                                tint = EmeraldOnline,
                                modifier = Modifier.size(15.dp)
                            )
                        }
                    }
                } else if (station.votes > 0) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(3.dp),
                        modifier = Modifier.padding(horizontal = 4.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.CheckCircle,
                            contentDescription = stringResource(R.string.radio_saved_local),
                            tint = EmeraldOnline.copy(alpha = 0.8f),
                            modifier = Modifier.size(13.dp)
                        )
                        Text(
                            text = "${station.votes}",
                            style = MaterialTheme.typography.labelSmall,
                            fontFamily = JetBrainsMonoFamily,
                            fontSize = 11.sp,
                            color = TextMutedGray,
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun RadioSyncRefreshIcon(
    isSyncing: Boolean,
    contentDescription: String
) {
    val rotation = if (isSyncing) {
        val syncTransition = rememberInfiniteTransition(label = "radio_sync_spin")
        val animated by syncTransition.animateFloat(
            initialValue = 0f,
            targetValue = 360f,
            animationSpec = infiniteRepeatable(animation = tween(900, easing = LinearEasing)),
            label = "radio_sync_rotation"
        )
        animated
    } else {
        0f
    }
    Icon(
        imageVector = Icons.Default.Refresh,
        contentDescription = contentDescription,
        tint = Color.White,
        modifier = Modifier
            .size(15.dp)
            .rotate(rotation)
    )
}

