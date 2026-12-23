package com.example.ui.components

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ScreenShare
import androidx.compose.material.icons.automirrored.filled.VolumeOff
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.Cast
import androidx.compose.material.icons.filled.CastConnected
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ConnectedTv
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Devices
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Forward10
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.LinkOff
import androidx.compose.material.icons.filled.LiveTv
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Replay10
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Tv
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
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.cast.CastConnectionState
import com.example.cast.CastDevice
import com.example.cast.CastDiagnosticAction
import com.example.cast.CastDiagnosticHint
import com.example.cast.CastProtocol
import com.example.cast.CastUiState
import com.example.cast.UniversalCastManager
import com.example.domain.model.PlayableStream
import com.example.iptv.cast.ui.QrCodeGenerator
import com.example.ui.theme.ChampagneGold
import com.example.ui.theme.CharcoalBg
import com.example.ui.theme.CharcoalBorder
import com.example.ui.theme.CharcoalCard
import com.example.ui.theme.CharcoalElevated
import com.example.ui.theme.CharcoalSurface
import com.example.ui.theme.CinemaCrimson
import com.example.ui.theme.CinemaCrimsonBright
import com.example.ui.theme.CinemaCrimsonContainer
import com.example.ui.theme.CinemaCrimsonSoft
import com.example.ui.theme.EmeraldOnline
import com.example.ui.theme.JetBrainsMonoFamily
import com.example.ui.theme.LivePulseRed
import com.example.ui.theme.OutfitFontFamily
import com.example.ui.theme.TextIvory
import com.example.ui.theme.TextMutedGray
import com.example.ui.theme.TextWarmGray
import java.util.Locale

private val MANUAL_PROTOCOLS = listOf(
    CastProtocol.GOOGLE_CAST,
    CastProtocol.DLNA,
    CastProtocol.ROKU,
    CastProtocol.AIRPLAY,
    CastProtocol.KODI
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun UniversalCastSheet(
    castState: CastUiState,
    activeStream: PlayableStream,
    onRefreshScan: () -> Unit,
    onSelectDevice: (CastDevice) -> Unit,
    onStartWebCast: () -> Unit,
    onLaunchMiracast: () -> Unit,
    onConnectManual: (CastProtocol, String, String) -> Unit,
    onToggleRemotePlayPause: () -> Unit,
    onSeekRemoteBy: (Int) -> Unit,
    onSetRemoteVolume: (Float) -> Unit,
    onDisconnect: () -> Unit,
    onDismiss: () -> Unit,
    onToggleRemoteMute: () -> Unit = { UniversalCastManager.toggleRemoteMute() },
    onToggleDlnaTsBridge: (Boolean) -> Unit = { UniversalCastManager.setUseDlnaTsBridge(it) },
    onDeleteSavedDevice: (CastDevice) -> Unit = {},
    onRetryDlnaTsBridge: () -> Unit = {}
) {
    val context = LocalContext.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var showManualPanel by remember { mutableStateOf(false) }
    var manualProtocol by remember { mutableStateOf(CastProtocol.DLNA) }
    var manualHost by remember { mutableStateOf("") }
    var manualPort by remember { mutableStateOf(CastProtocol.DLNA.defaultPort.toString()) }
    var copiedNotice by remember(castState.webCastUrl) { mutableStateOf(false) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = CharcoalSurface,
        contentColor = TextIvory,
        modifier = Modifier.testTag("universal_cast_sheet")
    ) {
        Box(
            contentAlignment = Alignment.TopCenter,
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
        ) {
            LazyColumn(
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 600.dp)
                    .heightIn(max = 640.dp)
                    .testTag("cast_sheet_list")
            ) {
                // Header
                item(key = "cast_header") {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .size(42.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(CinemaCrimsonContainer)
                                .border(1.dp, CinemaCrimsonBright.copy(alpha = 0.5f), RoundedCornerShape(12.dp))
                        ) {
                            Icon(
                                imageVector = if (castState.isCastActive) {
                                    Icons.Default.CastConnected
                                } else {
                                    Icons.Default.Cast
                                },
                                contentDescription = null,
                                tint = CinemaCrimsonBright,
                                modifier = Modifier.size(22.dp)
                            )
                        }
                        Spacer(modifier = Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = stringResource(R.string.cast_sheet_title),
                                style = MaterialTheme.typography.titleMedium,
                                fontFamily = OutfitFontFamily,
                                fontWeight = FontWeight.Bold,
                                color = TextIvory,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = stringResource(R.string.cast_sheet_subtitle),
                                style = MaterialTheme.typography.labelSmall,
                                color = TextWarmGray,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        IconButton(
                            onClick = onRefreshScan,
                            modifier = Modifier
                                .size(48.dp)
                                .dpadFocusHighlight(CircleShape, CinemaCrimsonBright)
                                .testTag("cast_refresh_button")
                        ) {
                            Icon(
                                imageVector = Icons.Default.Refresh,
                                contentDescription = stringResource(R.string.cast_refresh_scan),
                                tint = CinemaCrimsonBright
                            )
                        }
                        IconButton(
                            onClick = onDismiss,
                            modifier = Modifier
                                .size(48.dp)
                                .dpadFocusHighlight(CircleShape, CinemaCrimsonBright)
                                .testTag("cast_close_button")
                        ) {
                            Icon(
                                imageVector = Icons.Default.Close,
                                contentDescription = stringResource(R.string.close_sheet),
                                tint = TextWarmGray
                            )
                        }
                    }
                }

                // Diagnostic hint card with 1-click recovery action (or fallback plain error banner)
                val diagnostic = castState.diagnosticHint
                if (diagnostic != null) {
                    item(key = "cast_diagnostic") {
                        CastDiagnosticCard(
                            hint = diagnostic,
                            onAction = { action ->
                                when (action) {
                                    CastDiagnosticAction.RETRY_DLNA_TS_BRIDGE -> {
                                        onRetryDlnaTsBridge()
                                        UniversalCastManager.retryLastDeviceWithDlnaTsBridge(context)
                                    }
                                    CastDiagnosticAction.OPEN_WEB_CAST -> onStartWebCast()
                                    CastDiagnosticAction.OPEN_MIRACAST -> onLaunchMiracast()
                                    CastDiagnosticAction.RESCAN_DEVICES -> onRefreshScan()
                                }
                            }
                        )
                    }
                } else if (!castState.errorMessage.isNullOrBlank()) {
                    item(key = "cast_error") {
                        Surface(
                            color = LivePulseRed.copy(alpha = 0.14f),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .border(1.dp, LivePulseRed.copy(alpha = 0.55f), RoundedCornerShape(12.dp))
                                .testTag("cast_error_banner")
                        ) {
                            Text(
                                text = castState.errorMessage,
                                style = MaterialTheme.typography.bodySmall,
                                color = TextIvory,
                                modifier = Modifier.padding(12.dp)
                            )
                        }
                    }
                }

                // Active Cast Session Controls
                val activeDevice = castState.activeDevice
                if (activeDevice != null && castState.isCastActive) {
                    item(key = "cast_active_session") {
                        ActiveCastSessionCard(
                            device = activeDevice,
                            castState = castState,
                            isLive = activeStream.isLive,
                            copiedNotice = copiedNotice,
                            onCopyWebUrl = { url ->
                                copyUrlToClipboard(context, url)
                                copiedNotice = true
                            },
                            onShareWebUrl = { url ->
                                shareUrlExternally(context, activeStream.title, url)
                            },
                            onTogglePlayPause = onToggleRemotePlayPause,
                            onToggleMute = onToggleRemoteMute,
                            onSeekBy = onSeekRemoteBy,
                            onVolumeChange = onSetRemoteVolume,
                            onDisconnect = onDisconnect
                        )
                    }
                }

                // DLNA Live-TV MPEG-TS Compatibility Toggle
                item(key = "cast_dlna_ts_toggle") {
                    Surface(
                        color = CharcoalCard,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .border(1.dp, CharcoalBorder, RoundedCornerShape(14.dp))
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 10.dp)
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = stringResource(R.string.cast_dlna_ts_title),
                                    style = MaterialTheme.typography.labelMedium,
                                    fontFamily = OutfitFontFamily,
                                    fontWeight = FontWeight.Bold,
                                    color = TextIvory,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = stringResource(R.string.cast_dlna_ts_subtitle),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = TextWarmGray,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Switch(
                                checked = castState.useDlnaTsBridge,
                                onCheckedChange = onToggleDlnaTsBridge,
                                colors = SwitchDefaults.colors(
                                    checkedThumbColor = Color.White,
                                    checkedTrackColor = EmeraldOnline
                                ),
                                modifier = Modifier.testTag("cast_dlna_ts_switch")
                            )
                        }
                    }
                }

                // Section 1: Discovered LAN Devices
                item(key = "cast_discovered_header") {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = stringResource(R.string.cast_discovered_section),
                            style = MaterialTheme.typography.labelLarge,
                            fontFamily = OutfitFontFamily,
                            fontWeight = FontWeight.Bold,
                            color = TextIvory,
                            modifier = Modifier.weight(1f)
                        )
                        if (castState.isScanning) {
                            CircularProgressIndicator(
                                color = CinemaCrimsonBright,
                                strokeWidth = 2.dp,
                                modifier = Modifier.size(16.dp)
                            )
                            Text(
                                text = stringResource(R.string.cast_scanning_devices),
                                style = MaterialTheme.typography.labelSmall,
                                color = CinemaCrimsonBright
                            )
                        }
                    }
                }

                if (castState.discoveredDevices.isEmpty()) {
                    item(key = "cast_empty_discovered") {
                        Surface(
                            color = CharcoalCard,
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .border(1.dp, CharcoalBorder, RoundedCornerShape(14.dp))
                        ) {
                            Text(
                                text = if (castState.isScanning) {
                                    stringResource(R.string.cast_scanning_devices)
                                } else {
                                    stringResource(R.string.cast_no_devices_found)
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = TextWarmGray,
                                modifier = Modifier.padding(14.dp)
                            )
                        }
                    }
                } else {
                    items(castState.discoveredDevices, key = { it.id }) { device ->
                        val isConnected = castState.activeDevice?.id == device.id && castState.isCastActive
                        CastDeviceRowCard(
                            device = device,
                            isConnected = isConnected,
                            onClick = { onSelectDevice(device) }
                        )
                    }
                }

                // Saved manual devices not already listed in discoveredDevices
                val extraSavedDevices = castState.savedManualDevices.filter { saved ->
                    castState.discoveredDevices.none { it.id == saved.id }
                }
                if (extraSavedDevices.isNotEmpty()) {
                    item(key = "cast_saved_header") {
                        Text(
                            text = stringResource(R.string.cast_saved_devices_section),
                            style = MaterialTheme.typography.labelLarge,
                            fontFamily = OutfitFontFamily,
                            fontWeight = FontWeight.Bold,
                            color = TextIvory,
                            modifier = Modifier.padding(top = 4.dp)
                        )
                    }
                    items(extraSavedDevices, key = { "saved_${it.id}" }) { savedDevice ->
                        val isConnected = castState.activeDevice?.id == savedDevice.id && castState.isCastActive
                        CastDeviceRowCard(
                            device = savedDevice,
                            isConnected = isConnected,
                            onClick = { onSelectDevice(savedDevice) },
                            onDelete = {
                                onDeleteSavedDevice(savedDevice)
                                UniversalCastManager.deleteSavedManualDevice(context, savedDevice.id)
                            }
                        )
                    }
                }

                // Section 2: Web Cast & Miracast
                item(key = "cast_other_header") {
                    Text(
                        text = stringResource(R.string.cast_other_methods_section),
                        style = MaterialTheme.typography.labelLarge,
                        fontFamily = OutfitFontFamily,
                        fontWeight = FontWeight.Bold,
                        color = TextIvory,
                        modifier = Modifier.padding(top = 4.dp)
                    )
                }

                item(key = "cast_web_row") {
                    val isWebActive = castState.activeDevice?.protocol == CastProtocol.WEB_CAST && castState.isCastActive
                    CastActionMethodCard(
                        icon = Icons.Default.Public,
                        accentColor = CinemaCrimsonBright,
                        title = stringResource(R.string.cast_web_title),
                        subtitle = castState.webCastUrl ?: stringResource(R.string.cast_web_subtitle),
                        badgeText = CastProtocol.WEB_CAST.shortBadge,
                        isActive = isWebActive,
                        testTag = "cast_web_option_button",
                        onClick = onStartWebCast
                    )
                }

                item(key = "cast_miracast_row") {
                    val miracastSubtitle = if (castState.isMiracastDisplayConnected && !castState.miracastDisplayName.isNullOrBlank()) {
                        "${castState.miracastDisplayName} • ${stringResource(R.string.cast_miracast_connected_subtitle)}"
                    } else {
                        stringResource(R.string.cast_miracast_subtitle)
                    }
                    CastActionMethodCard(
                        icon = Icons.AutoMirrored.Filled.ScreenShare,
                        accentColor = ChampagneGold,
                        title = stringResource(R.string.cast_miracast_title),
                        subtitle = miracastSubtitle,
                        badgeText = CastProtocol.MIRACAST.shortBadge,
                        isActive = castState.isMiracastDisplayConnected,
                        testTag = "cast_miracast_option_button",
                        onClick = onLaunchMiracast
                    )
                }

                // Collapsible Manual LAN Connect
                item(key = "cast_manual_section") {
                    Surface(
                        color = CharcoalCard,
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .border(1.dp, CharcoalBorder, RoundedCornerShape(16.dp))
                    ) {
                        Column(modifier = Modifier.fillMaxWidth()) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 48.dp)
                                    .clip(RoundedCornerShape(16.dp))
                                    .dpadFocusHighlight(RoundedCornerShape(16.dp), CinemaCrimsonBright)
                                    .clickable { showManualPanel = !showManualPanel }
                                    .padding(horizontal = 14.dp, vertical = 12.dp)
                                    .testTag("cast_manual_toggle_button")
                            ) {
                                Text(
                                    text = stringResource(R.string.cast_manual_toggle),
                                    style = MaterialTheme.typography.labelLarge,
                                    fontFamily = OutfitFontFamily,
                                    fontWeight = FontWeight.SemiBold,
                                    color = TextIvory,
                                    modifier = Modifier.weight(1f)
                                )
                                Icon(
                                    imageVector = if (showManualPanel) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                                    contentDescription = null,
                                    tint = TextWarmGray
                                )
                            }

                            if (showManualPanel) {
                                HorizontalDivider(color = CharcoalBorder)
                                Column(
                                    verticalArrangement = Arrangement.spacedBy(10.dp),
                                    modifier = Modifier.padding(14.dp)
                                ) {
                                    LazyRow(
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        items(MANUAL_PROTOCOLS, key = { it.name }) { proto ->
                                            val selected = manualProtocol == proto
                                            FilterChip(
                                                selected = selected,
                                                onClick = {
                                                    manualProtocol = proto
                                                    manualPort = proto.defaultPort.toString()
                                                },
                                                label = {
                                                    Text(
                                                        text = proto.shortBadge,
                                                        maxLines = 1
                                                    )
                                                },
                                                colors = FilterChipDefaults.filterChipColors(
                                                    selectedContainerColor = CinemaCrimsonContainer,
                                                    selectedLabelColor = TextIvory,
                                                    containerColor = CharcoalElevated,
                                                    labelColor = TextWarmGray
                                                ),
                                                border = FilterChipDefaults.filterChipBorder(
                                                    enabled = true,
                                                    selected = selected,
                                                    borderColor = CharcoalBorder,
                                                    selectedBorderColor = CinemaCrimsonBright
                                                ),
                                                modifier = Modifier.testTag("cast_manual_proto_${proto.name.lowercase()}")
                                            )
                                        }
                                    }

                                    Row(
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        OutlinedTextField(
                                            value = manualHost,
                                            onValueChange = { manualHost = it },
                                            singleLine = true,
                                            label = { Text(stringResource(R.string.cast_manual_ip_hint)) },
                                            colors = OutlinedTextFieldDefaults.colors(
                                                focusedBorderColor = CinemaCrimsonBright,
                                                unfocusedBorderColor = CharcoalBorder,
                                                focusedTextColor = TextIvory,
                                                unfocusedTextColor = TextIvory,
                                                cursorColor = CinemaCrimsonBright
                                            ),
                                            modifier = Modifier
                                                .weight(1.7f)
                                                .testTag("cast_manual_ip_input")
                                        )
                                        OutlinedTextField(
                                            value = manualPort,
                                            onValueChange = { manualPort = it.filter { ch -> ch.isDigit() } },
                                            singleLine = true,
                                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                            label = { Text(stringResource(R.string.cast_manual_port_hint)) },
                                            colors = OutlinedTextFieldDefaults.colors(
                                                focusedBorderColor = CinemaCrimsonBright,
                                                unfocusedBorderColor = CharcoalBorder,
                                                focusedTextColor = TextIvory,
                                                unfocusedTextColor = TextIvory,
                                                cursorColor = CinemaCrimsonBright
                                            ),
                                            modifier = Modifier
                                                .weight(1f)
                                                .testTag("cast_manual_port_input")
                                        )
                                    }

                                    if (manualProtocol == CastProtocol.DLNA) {
                                        Text(
                                            text = stringResource(R.string.cast_manual_dlna_auto_hint),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = ChampagneGold
                                        )
                                    }

                                    Button(
                                        onClick = { onConnectManual(manualProtocol, manualHost, manualPort) },
                                        enabled = manualHost.isNotBlank(),
                                        colors = ButtonDefaults.buttonColors(
                                            containerColor = CinemaCrimson,
                                            contentColor = Color.White,
                                            disabledContainerColor = CharcoalElevated,
                                            disabledContentColor = TextMutedGray
                                        ),
                                        shape = RoundedCornerShape(12.dp),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .heightIn(min = 48.dp)
                                            .testTag("cast_manual_connect_button")
                                    ) {
                                        Text(
                                            text = stringResource(R.string.cast_manual_connect),
                                            fontFamily = OutfitFontFamily,
                                            fontWeight = FontWeight.Bold
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                item(key = "cast_bottom_spacer") {
                    Spacer(modifier = Modifier.height(12.dp))
                }
            }
        }
    }
}

@Composable
private fun ActiveCastSessionCard(
    device: CastDevice,
    castState: CastUiState,
    isLive: Boolean,
    copiedNotice: Boolean,
    onCopyWebUrl: (String) -> Unit,
    onShareWebUrl: (String) -> Unit,
    onTogglePlayPause: () -> Unit,
    onToggleMute: () -> Unit,
    onSeekBy: (Int) -> Unit,
    onVolumeChange: (Float) -> Unit,
    onDisconnect: () -> Unit
) {
    Surface(
        color = CinemaCrimsonContainer.copy(alpha = 0.65f),
        shape = RoundedCornerShape(18.dp),
        modifier = Modifier
            .fillMaxWidth()
            .border(1.5.dp, CinemaCrimsonBright.copy(alpha = 0.7f), RoundedCornerShape(18.dp))
            .testTag("cast_active_session_card")
    ) {
        Column(
            verticalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier.padding(14.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Icon(
                    imageVector = Icons.Default.CastConnected,
                    contentDescription = null,
                    tint = CinemaCrimsonBright,
                    modifier = Modifier.size(22.dp)
                )
                Column(modifier = Modifier.weight(1f)) {
                    val statusLine = if (castState.connectionState == CastConnectionState.CONNECTING) {
                        stringResource(R.string.cast_connecting_to_format, device.name)
                    } else {
                        stringResource(R.string.cast_connected_to_format, device.name)
                    }
                    Text(
                        text = statusLine,
                        style = MaterialTheme.typography.titleSmall,
                        fontFamily = OutfitFontFamily,
                        fontWeight = FontWeight.Bold,
                        color = TextIvory,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    val timeSuffix = formatRemoteTimeLabel(castState.remotePositionMs, castState.remoteDurationMs)
                    val subtitleLine = listOfNotNull(
                        castState.activeStreamTitle?.takeIf { it.isNotBlank() },
                        timeSuffix
                    ).joinToString(" • ")
                    if (subtitleLine.isNotBlank()) {
                        Text(
                            text = subtitleLine,
                            style = MaterialTheme.typography.bodySmall,
                            color = TextWarmGray,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                ProtocolPillBadge(protocol = device.protocol)
            }

            // Web Cast URL + QR-Code box
            val webUrl = castState.webCastUrl
            if (!webUrl.isNullOrBlank()) {
                val qrBitmap = remember(webUrl) { QrCodeGenerator.generateBitmap(webUrl, 320) }
                Surface(
                    color = CharcoalBg,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .border(1.dp, CharcoalBorder, RoundedCornerShape(12.dp))
                        .testTag("cast_web_url_card")
                ) {
                    Column(
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.padding(12.dp)
                    ) {
                        Text(
                            text = stringResource(R.string.cast_web_url_hint),
                            style = MaterialTheme.typography.labelSmall,
                            color = TextWarmGray
                        )
                        if (qrBitmap != null) {
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(Color.White)
                                        .padding(6.dp)
                                ) {
                                    Image(
                                        bitmap = qrBitmap,
                                        contentDescription = stringResource(R.string.cast_web_qr_content_desc),
                                        modifier = Modifier
                                            .size(136.dp)
                                            .testTag("cast_web_qr_image")
                                    )
                                }
                            }
                        }
                        Text(
                            text = webUrl,
                            style = MaterialTheme.typography.bodyMedium,
                            fontFamily = JetBrainsMonoFamily,
                            fontWeight = FontWeight.Bold,
                            color = ChampagneGold,
                            modifier = Modifier.testTag("cast_web_url_text")
                        )
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            OutlinedButton(
                                onClick = { onCopyWebUrl(webUrl) },
                                shape = RoundedCornerShape(10.dp),
                                border = BorderStroke(1.dp, CinemaCrimsonBright.copy(alpha = 0.65f)),
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 48.dp)
                                    .testTag("cast_copy_web_url_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Default.ContentCopy,
                                    contentDescription = null,
                                    tint = CinemaCrimsonBright,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = if (copiedNotice) {
                                        stringResource(R.string.cast_url_copied)
                                    } else {
                                        stringResource(R.string.cast_copy_url)
                                    },
                                    color = TextIvory,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            OutlinedButton(
                                onClick = { onShareWebUrl(webUrl) },
                                shape = RoundedCornerShape(10.dp),
                                border = BorderStroke(1.dp, CharcoalBorder),
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 48.dp)
                                    .testTag("cast_share_web_url_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Share,
                                    contentDescription = null,
                                    tint = TextIvory,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = stringResource(R.string.cast_share_url),
                                    color = TextIvory,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }
            }

            // Playback controls row
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                if (!isLive && device.protocol != CastProtocol.WEB_CAST) {
                    IconButton(
                        onClick = { onSeekBy(-10) },
                        modifier = Modifier
                            .size(48.dp)
                            .clip(CircleShape)
                            .background(CharcoalElevated)
                            .testTag("cast_remote_rewind_button")
                    ) {
                        Icon(
                            imageVector = Icons.Default.Replay10,
                            contentDescription = "-10s",
                            tint = TextIvory
                        )
                    }
                }

                IconButton(
                    onClick = onTogglePlayPause,
                    modifier = Modifier
                        .size(48.dp)
                        .clip(CircleShape)
                        .background(CinemaCrimson)
                        .testTag("cast_remote_play_pause_button")
                ) {
                    Icon(
                        imageVector = if (castState.isRemotePlaying) {
                            Icons.Default.Pause
                        } else {
                            Icons.Default.PlayArrow
                        },
                        contentDescription = if (castState.isRemotePlaying) "Pause" else "Abspielen",
                        tint = Color.White
                    )
                }

                if (!isLive && device.protocol != CastProtocol.WEB_CAST) {
                    IconButton(
                        onClick = { onSeekBy(10) },
                        modifier = Modifier
                            .size(48.dp)
                            .clip(CircleShape)
                            .background(CharcoalElevated)
                            .testTag("cast_remote_forward_button")
                    ) {
                        Icon(
                            imageVector = Icons.Default.Forward10,
                            contentDescription = "+10s",
                            tint = TextIvory
                        )
                    }
                }

                Spacer(modifier = Modifier.weight(1f))

                Button(
                    onClick = onDisconnect,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = LivePulseRed.copy(alpha = 0.22f),
                        contentColor = TextIvory
                    ),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("cast_disconnect_button")
                ) {
                    Icon(
                        imageVector = Icons.Default.LinkOff,
                        contentDescription = null,
                        tint = LivePulseRed,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = stringResource(R.string.cast_disconnect),
                        fontWeight = FontWeight.Bold
                    )
                }
            }

            // Remote volume slider + Mute toggle for protocols that support volume API
            val supportsVolume = device.protocol == CastProtocol.GOOGLE_CAST ||
                device.protocol == CastProtocol.DLNA ||
                device.protocol == CastProtocol.ROKU ||
                device.protocol == CastProtocol.KODI ||
                device.protocol == CastProtocol.WEB_CAST
            if (supportsVolume) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    IconButton(
                        onClick = onToggleMute,
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("cast_remote_mute_button")
                    ) {
                        Icon(
                            imageVector = if (castState.isRemoteMuted) {
                                Icons.AutoMirrored.Filled.VolumeOff
                            } else {
                                Icons.AutoMirrored.Filled.VolumeUp
                            },
                            contentDescription = stringResource(R.string.cast_mute_toggle),
                            tint = if (castState.isRemoteMuted) LivePulseRed else TextWarmGray,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                    Slider(
                        value = castState.remoteVolume,
                        onValueChange = onVolumeChange,
                        valueRange = 0f..1f,
                        colors = SliderDefaults.colors(
                            thumbColor = CinemaCrimsonBright,
                            activeTrackColor = CinemaCrimsonBright,
                            inactiveTrackColor = CharcoalBorder
                        ),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("cast_remote_volume_slider")
                    )
                }
            }
        }
    }
}

@Composable
private fun CastDiagnosticCard(
    hint: CastDiagnosticHint,
    onAction: (CastDiagnosticAction) -> Unit
) {
    Surface(
        color = LivePulseRed.copy(alpha = 0.14f),
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, LivePulseRed.copy(alpha = 0.55f), RoundedCornerShape(14.dp))
            .testTag("cast_diagnostic_card")
    ) {
        Column(
            verticalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.padding(12.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.Info,
                    contentDescription = null,
                    tint = ChampagneGold,
                    modifier = Modifier.size(18.dp)
                )
                Text(
                    text = hint.title,
                    style = MaterialTheme.typography.labelLarge,
                    fontFamily = OutfitFontFamily,
                    fontWeight = FontWeight.Bold,
                    color = TextIvory
                )
            }
            Text(
                text = hint.detail,
                style = MaterialTheme.typography.bodySmall,
                color = TextWarmGray,
                modifier = Modifier.testTag("cast_error_banner")
            )
            val suggestedAction = hint.suggestedAction
            val actionLabel = hint.actionLabel
            if (suggestedAction != null && !actionLabel.isNullOrBlank()) {
                Button(
                    onClick = { onAction(suggestedAction) },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = CinemaCrimson,
                        contentColor = Color.White
                    ),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .testTag("cast_diagnostic_action_button")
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
private fun CastDeviceRowCard(
    device: CastDevice,
    isConnected: Boolean,
    onClick: () -> Unit,
    onDelete: (() -> Unit)? = null
) {
    val accent = protocolAccentColor(device.protocol)
    Surface(
        color = if (isConnected) accent.copy(alpha = 0.16f) else CharcoalCard,
        shape = RoundedCornerShape(16.dp),
        modifier = Modifier
            .fillMaxWidth()
            .border(
                width = if (isConnected) 1.5.dp else 1.dp,
                color = if (isConnected) accent else CharcoalBorder,
                shape = RoundedCornerShape(16.dp)
            )
            .clip(RoundedCornerShape(16.dp))
            .dpadFocusHighlight(RoundedCornerShape(16.dp), CinemaCrimsonBright)
            .clickable(onClick = onClick)
            .testTag("cast_device_item_${device.id}")
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 56.dp)
                .padding(horizontal = 14.dp, vertical = 10.dp)
        ) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(38.dp)
                    .clip(CircleShape)
                    .background(accent.copy(alpha = 0.16f))
            ) {
                Icon(
                    imageVector = protocolIcon(device.protocol),
                    contentDescription = null,
                    tint = accent,
                    modifier = Modifier.size(20.dp)
                )
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = device.name,
                    style = MaterialTheme.typography.bodyMedium,
                    fontFamily = OutfitFontFamily,
                    fontWeight = FontWeight.SemiBold,
                    color = TextIvory,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = device.subtitle,
                    style = MaterialTheme.typography.labelSmall,
                    color = TextWarmGray,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            ProtocolPillBadge(protocol = device.protocol)
            if (onDelete != null) {
                IconButton(
                    onClick = onDelete,
                    modifier = Modifier
                        .size(48.dp)
                        .testTag("cast_delete_saved_${device.id}")
                ) {
                    Icon(
                        imageVector = Icons.Default.Delete,
                        contentDescription = stringResource(R.string.cast_delete_saved_device),
                        tint = LivePulseRed,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        }
    }
}

private fun formatRemoteTimeLabel(positionMs: Long, durationMs: Long): String? {
    if (positionMs <= 0L && durationMs <= 0L) return null
    val pos = formatDurationCompact(positionMs)
    return if (durationMs > 0L) "$pos / ${formatDurationCompact(durationMs)}" else pos
}

private fun formatDurationCompact(ms: Long): String {
    val totalSec = (ms / 1000L).coerceAtLeast(0L)
    val h = totalSec / 3600L
    val m = (totalSec % 3600L) / 60L
    val s = totalSec % 60L
    return if (h > 0L) {
        String.format(Locale.US, "%d:%02d:%02d", h, m, s)
    } else {
        String.format(Locale.US, "%02d:%02d", m, s)
    }
}

@Composable
private fun CastActionMethodCard(
    icon: ImageVector,
    accentColor: Color,
    title: String,
    subtitle: String,
    badgeText: String,
    isActive: Boolean,
    testTag: String,
    onClick: () -> Unit
) {
    Surface(
        color = if (isActive) accentColor.copy(alpha = 0.14f) else CharcoalCard,
        shape = RoundedCornerShape(16.dp),
        modifier = Modifier
            .fillMaxWidth()
            .border(
                width = if (isActive) 1.5.dp else 1.dp,
                color = if (isActive) accentColor else CharcoalBorder,
                shape = RoundedCornerShape(16.dp)
            )
            .clip(RoundedCornerShape(16.dp))
            .dpadFocusHighlight(RoundedCornerShape(16.dp), CinemaCrimsonBright)
            .clickable(onClick = onClick)
            .testTag(testTag)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 56.dp)
                .padding(horizontal = 14.dp, vertical = 10.dp)
        ) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(38.dp)
                    .clip(CircleShape)
                    .background(accentColor.copy(alpha = 0.16f))
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = accentColor,
                    modifier = Modifier.size(20.dp)
                )
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.bodyMedium,
                    fontFamily = OutfitFontFamily,
                    fontWeight = FontWeight.SemiBold,
                    color = TextIvory,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.labelSmall,
                    color = if (isActive) accentColor else TextWarmGray,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Surface(
                color = accentColor.copy(alpha = 0.18f),
                shape = RoundedCornerShape(6.dp)
            ) {
                Text(
                    text = badgeText,
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Bold,
                    color = accentColor,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                )
            }
        }
    }
}

@Composable
private fun ProtocolPillBadge(protocol: CastProtocol) {
    val color = protocolAccentColor(protocol)
    Surface(
        color = color.copy(alpha = 0.18f),
        shape = RoundedCornerShape(6.dp)
    ) {
        Text(
            text = protocol.shortBadge,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.Bold,
            color = color,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
        )
    }
}

private fun protocolIcon(protocol: CastProtocol): ImageVector = when (protocol) {
    CastProtocol.GOOGLE_CAST -> Icons.Default.Cast
    CastProtocol.DLNA -> Icons.Default.Tv
    CastProtocol.ROKU -> Icons.Default.ConnectedTv
    CastProtocol.AIRPLAY -> Icons.Default.Devices
    CastProtocol.KODI -> Icons.Default.LiveTv
    CastProtocol.WEB_CAST -> Icons.Default.Public
    CastProtocol.MIRACAST -> Icons.AutoMirrored.Filled.ScreenShare
}

private fun protocolAccentColor(protocol: CastProtocol): Color = when (protocol) {
    CastProtocol.GOOGLE_CAST -> CinemaCrimsonBright
    CastProtocol.DLNA -> ChampagneGold
    CastProtocol.ROKU -> CinemaCrimsonSoft
    CastProtocol.AIRPLAY -> ChampagneGold
    CastProtocol.KODI -> CinemaCrimsonBright
    CastProtocol.WEB_CAST -> ChampagneGold
    CastProtocol.MIRACAST -> CinemaCrimsonSoft
}

private fun copyUrlToClipboard(context: Context, url: String) {
    runCatching {
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        clipboard?.setPrimaryClip(ClipData.newPlainText("Diablos Edition Web Cast", url))
    }
}

private fun shareUrlExternally(context: Context, title: String, url: String) {
    runCatching {
        val shareIntent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_SUBJECT, "Diablos Edition – $title")
            putExtra(Intent.EXTRA_TEXT, "$title\n$url")
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(Intent.createChooser(shareIntent, title).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }
}
