package com.example.ui.components

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.BatteryChargingFull
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.LiveTv
import androidx.compose.material.icons.filled.PlayCircleFilled
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.filled.Radio
import androidx.compose.material.icons.filled.RadioButtonUnchecked
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.RestartAlt
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.Storage
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.R
import com.example.data.cache.NexusMediaCacheManager
import com.example.data.remote.KoolToApiClient
import com.example.domain.model.KoolScanReport
import com.example.domain.model.PlayerEngine
import com.example.ui.theme.ChampagneGold
import com.example.ui.theme.ChampagneGoldContainer
import com.example.ui.theme.CharcoalBorder
import com.example.ui.theme.CharcoalCard
import com.example.ui.theme.CharcoalElevated
import com.example.ui.theme.CharcoalSurface
import com.example.ui.theme.CinemaCrimson
import com.example.ui.theme.CinemaCrimsonBright
import com.example.ui.theme.CinemaCrimsonContainer
import com.example.ui.theme.EmeraldOnline
import com.example.ui.theme.JetBrainsMonoFamily
import com.example.ui.theme.OutfitFontFamily
import com.example.ui.theme.TextIvory
import com.example.ui.theme.TextMutedGray
import com.example.ui.theme.TextWarmGray
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun SettingsScreen(
    selectedLiveGroup: String,
    availableLiveGroups: List<String>,
    customLiveGroups: Set<String>,
    preferredEngine: PlayerEngine,
    backgroundPlaybackEnabled: Boolean,
    radioAutostartEnabled: Boolean = true,
    cacheSizeLimitMb: Int = 128,
    storageCacheTreeUri: String? = null,
    queuedDownloadCount: Int = 0,
    isRecordingLive: Boolean = false,
    scanReport: KoolScanReport,
    liveTvBaseUrl: String = KoolToApiClient.DEFAULT_LIVE_TV_BASE_URL,
    liveTvUrlStatusMessage: String? = null,
    liveTvUrlIsError: Boolean = false,
    onSelectLiveGroup: (String) -> Unit,
    onAddCustomCountry: (String) -> Unit,
    onRemoveCustomCountry: (String) -> Unit,
    onSetLiveTvBaseUrl: (String) -> Unit = {},
    onResetLiveTvBaseUrl: () -> Unit = {},
    onSelectPlayerEngine: (PlayerEngine) -> Unit,
    onSetBackgroundPlayback: (Boolean) -> Unit,
    onSetRadioAutostartEnabled: (Boolean) -> Unit = {},
    onSetCacheSizeLimit: (Int) -> Unit = {},
    onSetStorageCacheTreeUri: (String?) -> Unit = {},
    onOpenDownloadManager: () -> Unit = {},
    onTriggerPortalSync: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val coroutineScope = rememberCoroutineScope()
    var newCountryInput by rememberSaveable { mutableStateOf("") }
    var isIgnoringBatteryOpt by remember {
        mutableStateOf(isAppIgnoringBatteryOptimizations(context))
    }
    var cacheUsageBytes by remember { mutableLongStateOf(0L) }
    var hasStoragePermission by remember(storageCacheTreeUri) {
        mutableStateOf(NexusMediaCacheManager.hasPersistedStoragePermission(context, storageCacheTreeUri))
    }

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { _ -> }

    val storageTreeLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree()
    ) { treeUri ->
        if (treeUri != null) {
            val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
            runCatching {
                context.contentResolver.takePersistableUriPermission(treeUri, flags)
            }
            val uriStr = treeUri.toString()
            hasStoragePermission = true
            onSetStorageCacheTreeUri(uriStr)
        }
    }

    LaunchedEffect(cacheSizeLimitMb) {
        cacheUsageBytes = withContext(Dispatchers.IO) {
            NexusMediaCacheManager.getCurrentCacheUsageBytes(context)
        }
    }

    DisposableEffect(lifecycleOwner, context, storageCacheTreeUri) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                isIgnoringBatteryOpt = isAppIgnoringBatteryOptimizations(context)
                hasStoragePermission = NexusMediaCacheManager.hasPersistedStoragePermission(context, storageCacheTreeUri)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val allCountriesLabel = stringResource(R.string.group_all)
    val countryMenuEntries = remember(availableLiveGroups, customLiveGroups, allCountriesLabel) {
        buildList {
            add("" to allCountriesLabel)
            val merged = (availableLiveGroups + customLiveGroups.toList())
                .map { it.trim() }
                .filter { it.isNotEmpty() }
                .distinctBy { it.lowercase() }
            merged.forEach { add(it to it) }
        }
    }

    val submitCountry = {
        val trimmed = newCountryInput.trim()
        if (trimmed.isNotEmpty()) {
            onAddCustomCountry(trimmed)
            newCountryInput = ""
        }
    }

    BoxWithConstraints(modifier = modifier.fillMaxSize()) {
        val isWideLayout = maxWidth >= 720.dp
        val countryColumns = when {
            maxWidth >= 980.dp -> 3
            maxWidth >= 420.dp -> 2
            else -> 1
        }
        val countryRows = remember(countryMenuEntries, countryColumns) {
            countryMenuEntries.chunked(countryColumns)
        }

        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .testTag("settings_screen_list"),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Sektion 1: Wiedergabe & Katalog
            item(key = "header_playback_group") {
                SectionTitleRow(
                    title = "Wiedergabe",
                    countBadge = "V.7.0"
                )
            }

            item(key = "section_ui_scale") {
                com.example.ui.scale.UiScaleSettingsCard(isEnglish = false)
            }

            if (isWideLayout) {
                item(key = "section_player_and_sync_wide") {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalAlignment = Alignment.Top
                    ) {
                        Box(modifier = Modifier.weight(1f)) {
                            PlayerEngineCard(
                                preferredEngine = preferredEngine,
                                onSelectPlayerEngine = onSelectPlayerEngine
                            )
                        }
                        Box(modifier = Modifier.weight(1f)) {
                            PortalSyncCard(
                                scanReport = scanReport,
                                onTriggerPortalSync = onTriggerPortalSync
                            )
                        }
                    }
                }
            } else {
                item(key = "section_player") {
                    PlayerEngineCard(
                        preferredEngine = preferredEngine,
                        onSelectPlayerEngine = onSelectPlayerEngine
                    )
                }
            }

            item(key = "section_video_decoder") {
                com.example.player.VideoDecoderSettingsCard(isEnglish = false)
            }

            item(key = "section_live_buffer") {
                com.example.player.LiveBufferSettingsCard(isEnglish = false)
            }

            item(key = "section_timeshift") {
                com.example.player.timeshift.TimeshiftSettingsCard(
                    owner = com.example.player.timeshift.TimeshiftOwner.MAIN_APP,
                    isEnglish = false
                )
            }

            item(key = "section_radio_autostart") {
                RadioAutostartCard(
                    enabled = radioAutostartEnabled,
                    onToggle = onSetRadioAutostartEnabled
                )
            }

            // Sektion 2: Hintergrund & Speicher
            item(key = "header_system_group") {
                Spacer(modifier = Modifier.height(2.dp))
                SectionTitleRow(
                    title = "System & Speicher",
                    countBadge = if (cacheSizeLimitMb > 0) "${cacheSizeLimitMb} MB" else stringResource(R.string.cache_off)
                )
            }

            if (isWideLayout) {
                item(key = "section_background_and_storage_wide") {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalAlignment = Alignment.Top
                    ) {
                        Box(modifier = Modifier.weight(1f)) {
                            PremiumBackgroundSection(
                                backgroundPlaybackEnabled = backgroundPlaybackEnabled,
                                isIgnoringBatteryOptimizations = isIgnoringBatteryOpt,
                                onToggleBackgroundPlayback = { enabled ->
                                    if (enabled && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                        val granted = ContextCompat.checkSelfPermission(
                                            context,
                                            Manifest.permission.POST_NOTIFICATIONS
                                        ) == PackageManager.PERMISSION_GRANTED
                                        if (!granted) {
                                            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                                        }
                                    }
                                    onSetBackgroundPlayback(enabled)
                                },
                                onRequestBatteryExemption = {
                                    requestDisableBatteryOptimization(context)
                                }
                            )
                        }
                        Box(modifier = Modifier.weight(1f)) {
                            StorageAndCachingSection(
                                cacheSizeLimitMb = cacheSizeLimitMb,
                                cacheUsageBytes = cacheUsageBytes,
                                hasStoragePermission = hasStoragePermission,
                                storageFolderLabel = NexusMediaCacheManager.formatReadableFolderLabel(storageCacheTreeUri),
                                queuedDownloadCount = queuedDownloadCount,
                                isRecordingLive = isRecordingLive,
                                onOpenDownloadManager = onOpenDownloadManager,
                                onRequestStorageAccess = {
                                    runCatching { storageTreeLauncher.launch(null) }
                                },
                                onSelectCacheLimit = onSetCacheSizeLimit,
                                onClearCache = {
                                    coroutineScope.launch {
                                        withContext(Dispatchers.IO) {
                                            NexusMediaCacheManager.clearAllCache(context)
                                        }
                                        cacheUsageBytes = withContext(Dispatchers.IO) {
                                            NexusMediaCacheManager.getCurrentCacheUsageBytes(context)
                                        }
                                    }
                                }
                            )
                        }
                    }
                }
            } else {
                item(key = "section_premium_background") {
                    PremiumBackgroundSection(
                        backgroundPlaybackEnabled = backgroundPlaybackEnabled,
                        isIgnoringBatteryOptimizations = isIgnoringBatteryOpt,
                        onToggleBackgroundPlayback = { enabled ->
                            if (enabled && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                val granted = ContextCompat.checkSelfPermission(
                                    context,
                                    Manifest.permission.POST_NOTIFICATIONS
                                ) == PackageManager.PERMISSION_GRANTED
                                if (!granted) {
                                    notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                                }
                            }
                            onSetBackgroundPlayback(enabled)
                        },
                        onRequestBatteryExemption = {
                            requestDisableBatteryOptimization(context)
                        }
                    )
                }

                item(key = "section_caching_and_storage") {
                    StorageAndCachingSection(
                        cacheSizeLimitMb = cacheSizeLimitMb,
                        cacheUsageBytes = cacheUsageBytes,
                        hasStoragePermission = hasStoragePermission,
                        storageFolderLabel = NexusMediaCacheManager.formatReadableFolderLabel(storageCacheTreeUri),
                        queuedDownloadCount = queuedDownloadCount,
                        isRecordingLive = isRecordingLive,
                        onOpenDownloadManager = onOpenDownloadManager,
                        onRequestStorageAccess = {
                            runCatching { storageTreeLauncher.launch(null) }
                        },
                        onSelectCacheLimit = onSetCacheSizeLimit,
                        onClearCache = {
                            coroutineScope.launch {
                                withContext(Dispatchers.IO) {
                                    NexusMediaCacheManager.clearAllCache(context)
                                }
                                cacheUsageBytes = withContext(Dispatchers.IO) {
                                    NexusMediaCacheManager.getCurrentCacheUsageBytes(context)
                                }
                            }
                        }
                    )
                }
            }

            // Sektion 3: Länder anlegen & Ländermenü
            item(key = "header_countries_group") {
                Spacer(modifier = Modifier.height(2.dp))
                SectionTitleRow(
                    title = stringResource(R.string.settings_country_menu_title),
                    countBadge = selectedLiveGroup.ifBlank { allCountriesLabel }
                )
            }

            item(key = "section_create_country") {
                Surface(
                    color = CharcoalCard,
                    shape = RoundedCornerShape(18.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .border(1.dp, SubtleCardBorderColor, RoundedCornerShape(18.dp))
                ) {
                    Column(modifier = Modifier.padding(14.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Public,
                                contentDescription = null,
                                tint = CinemaCrimsonBright,
                                modifier = Modifier.size(20.dp)
                            )
                            Text(
                                text = stringResource(R.string.settings_country_menu_subtitle),
                                style = MaterialTheme.typography.bodySmall,
                                color = TextWarmGray,
                                modifier = Modifier.weight(1f)
                            )
                        }

                        Spacer(modifier = Modifier.height(10.dp))

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            OutlinedTextField(
                                value = newCountryInput,
                                onValueChange = { newCountryInput = it },
                                placeholder = {
                                    Text(
                                        text = stringResource(R.string.settings_add_country_hint),
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = TextMutedGray,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                },
                                singleLine = true,
                                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                                keyboardActions = KeyboardActions(onDone = { submitCountry() }),
                                shape = RoundedCornerShape(12.dp),
                                colors = OutlinedTextFieldDefaults.colors(
                                    focusedContainerColor = CharcoalSurface,
                                    unfocusedContainerColor = CharcoalSurface,
                                    focusedBorderColor = CinemaCrimsonBright,
                                    unfocusedBorderColor = CharcoalBorder,
                                    focusedTextColor = TextIvory,
                                    unfocusedTextColor = TextIvory,
                                    cursorColor = CinemaCrimsonBright
                                ),
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("add_country_input")
                            )

                            Button(
                                onClick = submitCountry,
                                enabled = newCountryInput.trim().isNotEmpty(),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = CinemaCrimson,
                                    contentColor = Color.White,
                                    disabledContainerColor = CharcoalElevated,
                                    disabledContentColor = TextMutedGray
                                ),
                                shape = RoundedCornerShape(12.dp),
                                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                                modifier = Modifier
                                    .height(52.dp)
                                    .dpadFocusHighlight(RoundedCornerShape(12.dp), Color.White)
                                    .testTag("add_country_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Add,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(4.dp))
                                Text(
                                    text = stringResource(R.string.settings_add_country_button),
                                    style = MaterialTheme.typography.labelLarge,
                                    fontFamily = OutfitFontFamily,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1
                                )
                            }
                        }
                    }
                }
            }

            // 4. Compact Multi-Column Country Grid Rows
            items(
                items = countryRows,
                key = { row -> "country_row_" + row.joinToString("_") { it.first } }
            ) { rowEntries ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    rowEntries.forEach { (groupValue, label) ->
                        val isSelected = groupValue.equals(selectedLiveGroup, ignoreCase = true) ||
                            (groupValue.isEmpty() && selectedLiveGroup.isEmpty())
                        val isCustom = groupValue.isNotEmpty() &&
                            customLiveGroups.any { it.equals(groupValue, ignoreCase = true) }

                        CountrySelectionPill(
                            groupValue = groupValue,
                            label = label,
                            isSelected = isSelected,
                            isCustom = isCustom,
                            onSelect = { onSelectLiveGroup(groupValue) },
                            onRemove = { onRemoveCustomCountry(groupValue) },
                            modifier = Modifier.weight(1f)
                        )
                    }
                    repeat(countryColumns - rowEntries.size) {
                        Spacer(modifier = Modifier.weight(1f))
                    }
                }
            }

            if (!isWideLayout) {
                item(key = "header_sync_group") {
                    Spacer(modifier = Modifier.height(2.dp))
                    SectionTitleRow(
                        title = "Katalog-Synchronisation",
                        countBadge = "${scanReport.responseTimeMs} ms"
                    )
                }

                item(key = "section_portal_sync") {
                    PortalSyncCard(
                        scanReport = scanReport,
                        onTriggerPortalSync = onTriggerPortalSync
                    )
                }
            }

            // Letzte Sektion: LiveTV Server-URL
            item(key = "header_livetv_group") {
                Spacer(modifier = Modifier.height(2.dp))
                SectionTitleRow(
                    title = stringResource(R.string.settings_livetv_section_title)
                )
            }

            item(key = "section_livetv_url") {
                LiveTvUrlSettingsCard(
                    activeUrl = liveTvBaseUrl,
                    statusMessage = liveTvUrlStatusMessage,
                    isStatusError = liveTvUrlIsError,
                    onSaveUrl = onSetLiveTvBaseUrl,
                    onResetUrl = onResetLiveTvBaseUrl
                )
            }

            item(key = "settings_bottom_spacer") {
                Spacer(modifier = Modifier.height(12.dp))
            }
        }
    }
}

@Composable
private fun CountrySelectionPill(
    groupValue: String,
    label: String,
    isSelected: Boolean,
    isCustom: Boolean,
    onSelect: () -> Unit,
    onRemove: () -> Unit,
    modifier: Modifier = Modifier
) {
    val pillShape = RoundedCornerShape(14.dp)
    Surface(
        color = Color.Transparent,
        shape = pillShape,
        modifier = modifier
            .defaultMinSize(minHeight = 48.dp)
            .clip(pillShape)
            .background(
                if (isSelected) {
                    Brush.linearGradient(
                        listOf(CinemaCrimsonContainer.copy(alpha = 0.85f), CharcoalElevated)
                    )
                } else {
                    Brush.linearGradient(listOf(CharcoalCard, CharcoalSurface))
                }
            )
            .dpadFocusHighlight(
                shape = pillShape,
                focusColor = CinemaCrimsonBright,
                unfocusedBorderColor = if (isSelected) CinemaCrimsonBright else SubtleCardBorderColor,
                unfocusedBorderWidth = if (isSelected) 1.5.dp else 1.dp
            )
            .clickable(onClick = onSelect)
            .testTag("settings_country_item_${groupValue.ifEmpty { "all" }}")
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 12.dp, top = 6.dp, end = if (isCustom) 4.dp else 12.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.weight(1f)
            ) {
                Icon(
                    imageVector = if (isSelected) {
                        Icons.Default.CheckCircle
                    } else {
                        Icons.Default.RadioButtonUnchecked
                    },
                    contentDescription = null,
                    tint = if (isSelected) CinemaCrimsonBright else TextMutedGray,
                    modifier = Modifier.size(18.dp)
                )
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                    color = if (isSelected) TextIvory else TextWarmGray,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            if (isCustom) {
                IconButton(
                    onClick = onRemove,
                    modifier = Modifier
                        .size(40.dp)
                        .dpadFocusHighlight(CircleShape, ChampagneGold)
                        .testTag("remove_country_$groupValue")
                ) {
                    Icon(
                        imageVector = Icons.Default.DeleteOutline,
                        contentDescription = stringResource(R.string.settings_remove_country),
                        tint = TextWarmGray,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun PlayerEngineCard(
    preferredEngine: PlayerEngine,
    onSelectPlayerEngine: (PlayerEngine) -> Unit
) {
    Surface(
        color = CharcoalCard,
        shape = RoundedCornerShape(18.dp),
        modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, SubtleCardBorderColor, RoundedCornerShape(18.dp))
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.PlayCircleFilled,
                    contentDescription = null,
                    tint = CinemaCrimsonBright,
                    modifier = Modifier.size(20.dp)
                )
                Text(
                    text = stringResource(R.string.settings_player_title),
                    style = MaterialTheme.typography.titleMedium,
                    fontFamily = OutfitFontFamily,
                    fontWeight = FontWeight.Bold,
                    color = TextIvory
                )
            }

            Spacer(modifier = Modifier.height(12.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                PlayerEngine.entries.forEach { engine ->
                    val selected = engine == preferredEngine
                    val isNexus = engine == PlayerEngine.NEXUS_PLAYER
                    val activeAccent = if (isNexus) CinemaCrimsonBright else ChampagneGold
                    val activeBg = if (isNexus) CinemaCrimsonContainer else ChampagneGoldContainer
                    val btnShape = RoundedCornerShape(12.dp)
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .clip(btnShape)
                            .background(if (selected) activeBg else CharcoalSurface)
                            .dpadFocusHighlight(
                                shape = btnShape,
                                focusColor = Color.White,
                                unfocusedBorderColor = if (selected) activeAccent else CharcoalBorder,
                                unfocusedBorderWidth = if (selected) 1.5.dp else 1.dp
                            )
                            .clickable { onSelectPlayerEngine(engine) }
                            .testTag("settings_player_${engine.name.lowercase()}")
                    ) {
                        Text(
                            text = engine.displayName,
                            style = MaterialTheme.typography.labelLarge.copy(
                                fontSize = 12.5.sp,
                                lineHeight = 16.sp,
                                letterSpacing = 0.sp
                            ),
                            fontFamily = OutfitFontFamily,
                            fontWeight = FontWeight.Bold,
                            color = if (selected) {
                                if (isNexus) TextIvory else ChampagneGold
                            } else {
                                TextWarmGray
                            },
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(horizontal = 8.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun PortalSyncCard(
    scanReport: KoolScanReport,
    onTriggerPortalSync: () -> Unit
) {
    Surface(
        color = CharcoalCard,
        shape = RoundedCornerShape(18.dp),
        modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, SubtleCardBorderColor, RoundedCornerShape(18.dp))
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.Refresh,
                    contentDescription = null,
                    tint = CinemaCrimsonBright,
                    modifier = Modifier.size(20.dp)
                )
                Text(
                    text = stringResource(R.string.settings_portal_sync_title),
                    style = MaterialTheme.typography.titleMedium,
                    fontFamily = OutfitFontFamily,
                    fontWeight = FontWeight.Bold,
                    color = TextIvory
                )
            }
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = "${scanReport.statusDetail} (${scanReport.responseTimeMs} ms)",
                style = MaterialTheme.typography.bodySmall,
                color = if (scanReport.errorMessage == null) EmeraldOnline else ChampagneGold
            )
            Spacer(modifier = Modifier.height(12.dp))

            OutlinedButton(
                onClick = onTriggerPortalSync,
                enabled = !scanReport.isScanning,
                shape = RoundedCornerShape(12.dp),
                border = BorderStroke(1.dp, CinemaCrimsonBright.copy(alpha = 0.7f)),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .dpadFocusHighlight(RoundedCornerShape(12.dp), CinemaCrimsonBright)
            ) {
                if (scanReport.isScanning) {
                    CircularProgressIndicator(
                        color = CinemaCrimsonBright,
                        strokeWidth = 2.dp,
                        modifier = Modifier.size(18.dp)
                    )
                } else {
                    Icon(
                        imageVector = Icons.Default.Refresh,
                        contentDescription = null,
                        tint = CinemaCrimsonBright,
                        modifier = Modifier.size(18.dp)
                    )
                }
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = stringResource(R.string.scan_kool_to),
                    style = MaterialTheme.typography.labelLarge,
                    fontFamily = OutfitFontFamily,
                    fontWeight = FontWeight.Bold,
                    color = TextIvory,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun RadioAutostartCard(
    enabled: Boolean,
    onToggle: (Boolean) -> Unit
) {
    Surface(
        color = CharcoalCard,
        shape = RoundedCornerShape(18.dp),
        border = BorderStroke(
            width = 1.dp,
            color = if (enabled) CinemaCrimson.copy(alpha = 0.55f) else CharcoalBorder
        ),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("settings_radio_autostart_card")
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.weight(1f)
            ) {
                Surface(
                    color = CinemaCrimsonContainer,
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, CinemaCrimsonBright.copy(alpha = 0.5f))
                ) {
                    Icon(
                        imageVector = Icons.Default.Radio,
                        contentDescription = null,
                        tint = CinemaCrimsonBright,
                        modifier = Modifier
                            .padding(9.dp)
                            .size(20.dp)
                    )
                }
                Column(
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = stringResource(R.string.settings_radio_autostart_title),
                            style = MaterialTheme.typography.titleSmall,
                            fontFamily = OutfitFontFamily,
                            fontWeight = FontWeight.Bold,
                            color = TextIvory,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false)
                        )
                        Surface(
                            color = ChampagneGoldContainer,
                            shape = RoundedCornerShape(6.dp),
                            border = BorderStroke(0.8.dp, ChampagneGold.copy(alpha = 0.5f))
                        ) {
                            Text(
                                text = stringResource(R.string.settings_radio_autostart_badge),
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
                    Text(
                        text = stringResource(R.string.settings_radio_autostart_subtitle),
                        style = MaterialTheme.typography.labelSmall,
                        color = TextWarmGray
                    )
                }
            }
            Spacer(modifier = Modifier.width(8.dp))
            Switch(
                checked = enabled,
                onCheckedChange = onToggle,
                colors = SwitchDefaults.colors(
                    checkedThumbColor = Color.White,
                    checkedTrackColor = CinemaCrimson,
                    uncheckedThumbColor = TextWarmGray,
                    uncheckedTrackColor = CharcoalElevated,
                    uncheckedBorderColor = CharcoalBorder
                ),
                modifier = Modifier
                    .dpadFocusHighlight(RoundedCornerShape(16.dp), CinemaCrimsonBright)
                    .testTag("settings_radio_autostart_switch")
            )
        }
    }
}

@Composable
private fun LiveTvUrlSettingsCard(
    activeUrl: String,
    statusMessage: String?,
    isStatusError: Boolean,
    onSaveUrl: (String) -> Unit,
    onResetUrl: () -> Unit
) {
    var urlInput by rememberSaveable { mutableStateOf(activeUrl) }
    var localErrorMessage by rememberSaveable { mutableStateOf<String?>(null) }
    val invalidUrlText = stringResource(R.string.settings_livetv_url_invalid)
    val isDefaultUrl = activeUrl.equals(KoolToApiClient.DEFAULT_LIVE_TV_BASE_URL, ignoreCase = true)

    LaunchedEffect(activeUrl) {
        urlInput = activeUrl
        localErrorMessage = null
    }

    val submitUrl = {
        val normalized = KoolToApiClient.normalizeLiveTvBaseUrl(urlInput)
        if (normalized == null) {
            localErrorMessage = invalidUrlText
        } else {
            localErrorMessage = null
            urlInput = normalized
            onSaveUrl(normalized)
        }
    }

    Surface(
        color = CharcoalCard,
        shape = RoundedCornerShape(18.dp),
        border = BorderStroke(
            width = 1.dp,
            color = if (!isDefaultUrl) ChampagneGold.copy(alpha = 0.65f) else SubtleCardBorderColor
        ),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("settings_livetv_url_card")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Surface(
                    color = CinemaCrimsonContainer,
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, CinemaCrimsonBright.copy(alpha = 0.5f))
                ) {
                    Icon(
                        imageVector = Icons.Default.LiveTv,
                        contentDescription = null,
                        tint = CinemaCrimsonBright,
                        modifier = Modifier
                            .padding(9.dp)
                            .size(20.dp)
                    )
                }
                Column(
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = stringResource(R.string.settings_livetv_url_title),
                            style = MaterialTheme.typography.titleMedium,
                            fontFamily = OutfitFontFamily,
                            fontWeight = FontWeight.Bold,
                            color = TextIvory,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false)
                        )
                        Surface(
                            color = if (isDefaultUrl) CharcoalElevated else ChampagneGoldContainer,
                            shape = RoundedCornerShape(6.dp),
                            border = BorderStroke(
                                width = 0.8.dp,
                                color = if (isDefaultUrl) CharcoalBorder else ChampagneGold.copy(alpha = 0.6f)
                            )
                        ) {
                            Text(
                                text = stringResource(
                                    if (isDefaultUrl) {
                                        R.string.settings_livetv_url_badge_default
                                    } else {
                                        R.string.settings_livetv_url_badge_custom
                                    }
                                ),
                                style = MaterialTheme.typography.labelSmall,
                                fontFamily = OutfitFontFamily,
                                fontWeight = FontWeight.Bold,
                                color = if (isDefaultUrl) TextWarmGray else ChampagneGold,
                                maxLines = 1,
                                softWrap = false,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                            )
                        }
                    }
                    Text(
                        text = stringResource(R.string.settings_livetv_url_active_format, activeUrl),
                        style = MaterialTheme.typography.labelSmall,
                        fontFamily = JetBrainsMonoFamily,
                        color = ChampagneGold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            Text(
                text = stringResource(R.string.settings_livetv_url_subtitle),
                style = MaterialTheme.typography.bodySmall,
                color = TextWarmGray
            )

            OutlinedTextField(
                value = urlInput,
                onValueChange = {
                    urlInput = it
                    if (localErrorMessage != null) localErrorMessage = null
                },
                placeholder = {
                    Text(
                        text = stringResource(R.string.settings_livetv_url_hint),
                        style = MaterialTheme.typography.bodyMedium,
                        fontFamily = JetBrainsMonoFamily,
                        color = TextMutedGray,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                },
                textStyle = MaterialTheme.typography.bodyMedium.copy(
                    fontFamily = JetBrainsMonoFamily,
                    color = TextIvory
                ),
                singleLine = true,
                isError = localErrorMessage != null || isStatusError,
                keyboardOptions = KeyboardOptions(
                    keyboardType = KeyboardType.Uri,
                    imeAction = ImeAction.Done
                ),
                keyboardActions = KeyboardActions(onDone = { submitUrl() }),
                shape = RoundedCornerShape(12.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedContainerColor = CharcoalSurface,
                    unfocusedContainerColor = CharcoalSurface,
                    focusedBorderColor = CinemaCrimsonBright,
                    unfocusedBorderColor = CharcoalBorder,
                    errorBorderColor = CinemaCrimsonBright,
                    focusedTextColor = TextIvory,
                    unfocusedTextColor = TextIvory,
                    cursorColor = ChampagneGold
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("settings_livetv_url_input")
            )

            val displayedMessage = localErrorMessage ?: statusMessage
            val displayedIsError = localErrorMessage != null || isStatusError
            if (!displayedMessage.isNullOrBlank()) {
                Text(
                    text = displayedMessage,
                    style = MaterialTheme.typography.labelMedium,
                    color = if (displayedIsError) CinemaCrimsonBright else EmeraldOnline,
                    modifier = Modifier.testTag("settings_livetv_url_status")
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Button(
                    onClick = submitUrl,
                    enabled = urlInput.trim().isNotEmpty(),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = CinemaCrimson,
                        contentColor = Color.White,
                        disabledContainerColor = CharcoalElevated,
                        disabledContentColor = TextMutedGray
                    ),
                    shape = RoundedCornerShape(12.dp),
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .dpadFocusHighlight(RoundedCornerShape(12.dp), Color.White)
                        .testTag("settings_livetv_url_save_button")
                ) {
                    Icon(
                        imageVector = Icons.Default.Save,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = stringResource(R.string.settings_livetv_url_save),
                        style = MaterialTheme.typography.labelLarge,
                        fontFamily = OutfitFontFamily,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                OutlinedButton(
                    onClick = {
                        localErrorMessage = null
                        urlInput = KoolToApiClient.DEFAULT_LIVE_TV_BASE_URL
                        onResetUrl()
                    },
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, ChampagneGold.copy(alpha = 0.7f)),
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                    modifier = Modifier
                        .height(48.dp)
                        .dpadFocusHighlight(RoundedCornerShape(12.dp), ChampagneGold)
                        .testTag("settings_livetv_url_reset_button")
                ) {
                    Icon(
                        imageVector = Icons.Default.RestartAlt,
                        contentDescription = null,
                        tint = ChampagneGold,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = stringResource(R.string.settings_livetv_url_reset),
                        style = MaterialTheme.typography.labelLarge,
                        fontFamily = OutfitFontFamily,
                        fontWeight = FontWeight.Bold,
                        color = ChampagneGold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

@Composable
private fun PremiumBackgroundSection(
    backgroundPlaybackEnabled: Boolean,
    isIgnoringBatteryOptimizations: Boolean,
    onToggleBackgroundPlayback: (Boolean) -> Unit,
    onRequestBatteryExemption: () -> Unit
) {
    Surface(
        color = CharcoalCard,
        shape = RoundedCornerShape(18.dp),
        modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, ChampagneGold.copy(alpha = 0.45f), RoundedCornerShape(18.dp))
            .testTag("settings_premium_background_card")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.Shield,
                    contentDescription = null,
                    tint = ChampagneGold,
                    modifier = Modifier.size(20.dp)
                )
                Text(
                    text = stringResource(R.string.premium_background_title),
                    style = MaterialTheme.typography.titleMedium,
                    fontFamily = OutfitFontFamily,
                    fontWeight = FontWeight.Bold,
                    color = ChampagneGold
                )
            }

            Text(
                text = stringResource(R.string.premium_background_subtitle),
                style = MaterialTheme.typography.bodySmall,
                color = TextWarmGray
            )

            Surface(
                color = CharcoalSurface,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .border(1.dp, CharcoalBorder, RoundedCornerShape(14.dp))
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = stringResource(R.string.background_playback_toggle_title),
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = TextIvory
                        )
                        Text(
                            text = stringResource(R.string.background_playback_toggle_subtitle),
                            style = MaterialTheme.typography.labelSmall,
                            color = TextWarmGray
                        )
                    }
                    Spacer(modifier = Modifier.width(8.dp))
                    Switch(
                        checked = backgroundPlaybackEnabled,
                        onCheckedChange = onToggleBackgroundPlayback,
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = Color.White,
                            checkedTrackColor = CinemaCrimson,
                            uncheckedThumbColor = TextWarmGray,
                            uncheckedTrackColor = CharcoalElevated,
                            uncheckedBorderColor = CharcoalBorder
                        ),
                        modifier = Modifier
                            .dpadFocusHighlight(RoundedCornerShape(16.dp), CinemaCrimsonBright)
                            .testTag("settings_background_playback_switch")
                    )
                }
            }

            if (isIgnoringBatteryOptimizations) {
                Surface(
                    color = EmeraldOnline.copy(alpha = 0.14f),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .border(1.dp, EmeraldOnline.copy(alpha = 0.5f), RoundedCornerShape(12.dp))
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.BatteryChargingFull,
                            contentDescription = null,
                            tint = EmeraldOnline,
                            modifier = Modifier.size(18.dp)
                        )
                        Text(
                            text = stringResource(R.string.standby_protection_active),
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold,
                            color = EmeraldOnline
                        )
                    }
                }
            } else {
                OutlinedButton(
                    onClick = onRequestBatteryExemption,
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, ChampagneGold.copy(alpha = 0.65f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .dpadFocusHighlight(RoundedCornerShape(12.dp), ChampagneGold)
                        .testTag("settings_disable_battery_opt_button")
                ) {
                    Icon(
                        imageVector = Icons.Default.BatteryChargingFull,
                        contentDescription = null,
                        tint = ChampagneGold,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = stringResource(R.string.standby_protection_button),
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Bold,
                        color = ChampagneGold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

@Composable
private fun StorageAndCachingSection(
    cacheSizeLimitMb: Int,
    cacheUsageBytes: Long,
    hasStoragePermission: Boolean,
    storageFolderLabel: String,
    queuedDownloadCount: Int,
    isRecordingLive: Boolean,
    onOpenDownloadManager: () -> Unit,
    onRequestStorageAccess: () -> Unit,
    onSelectCacheLimit: (Int) -> Unit,
    onClearCache: () -> Unit
) {
    val usageMbFormatted = remember(cacheUsageBytes) {
        String.format(Locale.GERMAN, "%.1f MB", cacheUsageBytes / (1024.0 * 1024.0))
    }
    val cacheOptions = remember { listOf(0, 64, 128, 256, 512) }

    Surface(
        color = CharcoalCard,
        shape = RoundedCornerShape(18.dp),
        modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, SubtleCardBorderColor, RoundedCornerShape(18.dp))
            .testTag("settings_caching_card")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.Storage,
                    contentDescription = null,
                    tint = CinemaCrimsonBright,
                    modifier = Modifier.size(20.dp)
                )
                Text(
                    text = stringResource(R.string.settings_caching_title),
                    style = MaterialTheme.typography.titleMedium,
                    fontFamily = OutfitFontFamily,
                    fontWeight = FontWeight.Bold,
                    color = TextIvory
                )
            }

            Text(
                text = stringResource(R.string.settings_caching_subtitle),
                style = MaterialTheme.typography.bodySmall,
                color = TextWarmGray
            )

            Surface(
                color = if (hasStoragePermission) EmeraldOnline.copy(alpha = 0.14f) else CharcoalSurface,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .border(
                        width = 1.dp,
                        color = if (hasStoragePermission) EmeraldOnline.copy(alpha = 0.5f) else CharcoalBorder,
                        shape = RoundedCornerShape(12.dp)
                    )
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.FolderOpen,
                        contentDescription = null,
                        tint = if (hasStoragePermission) EmeraldOnline else TextWarmGray,
                        modifier = Modifier.size(18.dp)
                    )
                    Text(
                        text = if (hasStoragePermission) {
                            stringResource(R.string.storage_permission_granted, storageFolderLabel.ifBlank { "Ordner" })
                        } else {
                            stringResource(R.string.storage_permission_app_cache_only)
                        },
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = if (hasStoragePermission) EmeraldOnline else TextWarmGray,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            OutlinedButton(
                onClick = onRequestStorageAccess,
                shape = RoundedCornerShape(12.dp),
                border = BorderStroke(1.dp, CharcoalBorder),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .dpadFocusHighlight(RoundedCornerShape(12.dp), CinemaCrimsonBright)
                    .testTag("settings_request_storage_button")
            ) {
                Icon(
                    imageVector = Icons.Default.FolderOpen,
                    contentDescription = null,
                    tint = CinemaCrimsonBright,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = stringResource(
                        if (hasStoragePermission) R.string.storage_permission_change_button
                        else R.string.storage_permission_grant_button
                    ),
                    style = MaterialTheme.typography.labelLarge,
                    color = TextIvory,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            HorizontalDivider(color = CharcoalBorder.copy(alpha = 0.55f))

            Text(
                text = stringResource(R.string.cache_limit_label),
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.Bold,
                color = TextIvory
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                cacheOptions.forEach { limitMb ->
                    val selected = cacheSizeLimitMb == limitMb
                    val label = if (limitMb == 0) stringResource(R.string.cache_off) else "${limitMb} MB"
                    val chipShape = RoundedCornerShape(10.dp)
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .weight(1f)
                            .height(44.dp)
                            .clip(chipShape)
                            .background(if (selected) CinemaCrimsonContainer else CharcoalSurface)
                            .dpadFocusHighlight(
                                shape = chipShape,
                                focusColor = Color.White,
                                unfocusedBorderColor = if (selected) CinemaCrimsonBright else CharcoalBorder,
                                unfocusedBorderWidth = if (selected) 1.5.dp else 1.dp
                            )
                            .clickable { onSelectCacheLimit(limitMb) }
                            .testTag("cache_limit_$limitMb")
                    ) {
                        Text(
                            text = label,
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontSize = 11.sp,
                                letterSpacing = 0.sp
                            ),
                            fontFamily = JetBrainsMonoFamily,
                            fontWeight = FontWeight.Bold,
                            color = if (selected) TextIvory else TextWarmGray,
                            maxLines = 1,
                            modifier = Modifier.padding(horizontal = 2.dp)
                        )
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = stringResource(R.string.cache_usage_format, usageMbFormatted),
                    style = MaterialTheme.typography.labelMedium,
                    fontFamily = JetBrainsMonoFamily,
                    color = TextWarmGray,
                    modifier = Modifier.weight(1f)
                )

                OutlinedButton(
                    onClick = onClearCache,
                    shape = RoundedCornerShape(10.dp),
                    border = BorderStroke(1.dp, ChampagneGold.copy(alpha = 0.65f)),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                    modifier = Modifier
                        .height(42.dp)
                        .dpadFocusHighlight(RoundedCornerShape(10.dp), ChampagneGold)
                        .testTag("settings_clear_cache_button")
                ) {
                    Text(
                        text = stringResource(R.string.cache_clear_button),
                        style = MaterialTheme.typography.labelMedium,
                        color = ChampagneGold,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1
                    )
                }
            }

            Button(
                onClick = onOpenDownloadManager,
                colors = ButtonDefaults.buttonColors(
                    containerColor = CinemaCrimson,
                    contentColor = Color.White
                ),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .dpadFocusHighlight(RoundedCornerShape(12.dp), Color.White)
                    .testTag("settings_open_downloads_button")
            ) {
                Icon(
                    imageVector = Icons.Default.Download,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = if (queuedDownloadCount > 0 || isRecordingLive) {
                        "${stringResource(R.string.download_manager_title)} ($queuedDownloadCount / 99)"
                    } else {
                        stringResource(R.string.download_manager_title)
                    },
                    style = MaterialTheme.typography.labelLarge,
                    fontFamily = OutfitFontFamily,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

private fun isAppIgnoringBatteryOptimizations(context: Context): Boolean {
    val powerManager = context.getSystemService(PowerManager::class.java) ?: return false
    return runCatching {
        powerManager.isIgnoringBatteryOptimizations(context.packageName)
    }.getOrDefault(false)
}

@SuppressLint("BatteryLife")
private fun requestDisableBatteryOptimization(context: Context) {
    val directIntent = Intent(
        Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
        Uri.parse("package:${context.packageName}")
    ).apply {
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
    val launched = runCatching {
        context.startActivity(directIntent)
        true
    }.getOrDefault(false)

    if (!launched) {
        val fallbackIntent = Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        runCatching { context.startActivity(fallbackIntent) }
    }
}
