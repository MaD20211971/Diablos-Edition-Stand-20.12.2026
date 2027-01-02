package com.example.player.timeshift

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.FastRewind
import androidx.compose.material.icons.filled.LiveTv
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.Storage
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle

// Diablos Edition – Red, Yellow & Black Palette
private val TsCardBg = Color(0xFF141414)
private val TsSurfaceBg = Color(0xFF1D1D1D)
private val TsBorder = Color(0xFF3E3832)
private val TsRed = Color(0xFFD41122)
private val TsLiveRed = Color(0xFFFF2D20)
private val TsYellow = Color(0xFFFFD000)
private val TsGreen = Color(0xFF2EE58D)
private val TsTextPrimary = Color(0xFFFFFFFF)
private val TsTextSecondary = Color(0xFFB5B0A8)

/**
 * Minimaler Player-Status-Badge passend zum Diablos Red Theme:
 * zeigt `LIVE` / `PAUSIERT -mm:ss` / `TIMESHIFT -mm:ss`, Buffer-Belegung und aktives Profil.
 * Ein Tipp im Pausen-/Timeshift-Zustand springt direkt zurück zu `LIVE`.
 */
@Composable
fun TimeshiftStatusBadge(
    status: TimeshiftStatus,
    onJumpToLive: () -> Unit,
    modifier: Modifier = Modifier,
    compact: Boolean = false,
    testTag: String = "timeshift_status_badge"
) {
    val accent = when (status.mode) {
        TimeshiftPlaybackMode.PAUSED -> TsYellow
        TimeshiftPlaybackMode.TIMESHIFT -> TsYellow
        TimeshiftPlaybackMode.FALLBACK -> TsGreen
        TimeshiftPlaybackMode.LIVE -> TsLiveRed
    }
    val bgColor = when (status.mode) {
        TimeshiftPlaybackMode.PAUSED -> TsYellow.copy(alpha = 0.18f)
        TimeshiftPlaybackMode.TIMESHIFT -> TsRed.copy(alpha = 0.28f)
        TimeshiftPlaybackMode.FALLBACK -> Color(0xFF11241B)
        TimeshiftPlaybackMode.LIVE -> TsRed.copy(alpha = 0.24f)
    }

    val clickableModifier = if (status.isDelayedFromLive) {
        Modifier
            .minimumInteractiveComponentSize()
            .clickable(onClick = onJumpToLive)
    } else {
        Modifier
    }

    Surface(
        shape = RoundedCornerShape(8.dp),
        color = bgColor,
        border = BorderStroke(1.dp, accent.copy(alpha = 0.75f)),
        modifier = modifier
            .then(clickableModifier)
            .testTag(testTag)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp),
            modifier = Modifier.padding(horizontal = if (compact) 7.dp else 9.dp, vertical = 3.dp)
        ) {
            when (status.mode) {
                TimeshiftPlaybackMode.PAUSED -> Icon(
                    imageVector = Icons.Default.Pause,
                    contentDescription = "Timeshift pausiert",
                    tint = accent,
                    modifier = Modifier.size(12.dp)
                )
                TimeshiftPlaybackMode.TIMESHIFT -> Icon(
                    imageVector = Icons.Default.FastRewind,
                    contentDescription = "Timeshift aktiv",
                    tint = accent,
                    modifier = Modifier.size(12.dp)
                )
                else -> Box(
                    modifier = Modifier
                        .size(7.dp)
                        .clip(CircleShape)
                        .background(accent)
                )
            }

            Text(
                text = status.formatPrimaryBadgeText(),
                color = if (status.mode == TimeshiftPlaybackMode.LIVE) TsTextPrimary else accent,
                fontSize = if (compact) 10.sp else 11.sp,
                fontWeight = FontWeight.ExtraBold,
                maxLines = 1,
                softWrap = false
            )

            if (status.isProxySupported && status.isActive && !compact) {
                Text(
                    text = "• ${formatBytesCompact(status.bufferUsedBytes)}",
                    color = TsTextSecondary,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    softWrap = false
                )
            }

            if (!compact) {
                Surface(
                    shape = RoundedCornerShape(4.dp),
                    color = Color.Black.copy(alpha = 0.45f)
                ) {
                    Text(
                        text = status.profile.badgeProfileTag,
                        color = TsTextSecondary,
                        fontSize = 9.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        softWrap = false,
                        modifier = Modifier.padding(horizontal = 4.dp, vertical = 1.dp)
                    )
                }
            }
        }
    }
}

/**
 * Kompakter Button „Zurück zu Live“, sichtbar sobald der Stream pausiert oder zeitversetzt läuft.
 */
@Composable
fun TimeshiftJumpToLiveChip(
    onJumpToLive: () -> Unit,
    modifier: Modifier = Modifier,
    testTag: String = "timeshift_jump_live_chip"
) {
    Surface(
        shape = RoundedCornerShape(8.dp),
        color = TsRed,
        border = BorderStroke(1.dp, TsYellow),
        modifier = modifier
            .minimumInteractiveComponentSize()
            .clickable(onClick = onJumpToLive)
            .testTag(testTag)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            modifier = Modifier.padding(horizontal = 9.dp, vertical = 5.dp)
        ) {
            Icon(
                imageVector = Icons.Default.LiveTv,
                contentDescription = "Zurück zu Live",
                tint = Color.White,
                modifier = Modifier.size(13.dp)
            )
            Text(
                text = "Zurück zu Live",
                color = Color.White,
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                softWrap = false
            )
        }
    }
}

/**
 * OSD-Schnellschalter für das aktive Timeshift-Profil (`5 GB` ↔ `TV Light 1 GB`).
 */
@Composable
fun TimeshiftProfileQuickChip(
    owner: TimeshiftOwner,
    modifier: Modifier = Modifier,
    testTag: String = "timeshift_profile_chip"
) {
    val context = LocalContext.current
    LaunchedEffect(context) { TimeshiftSettings.ensureInitialized(context) }
    val profileFlow = if (owner == TimeshiftOwner.TV_LIGHT) {
        TimeshiftSettings.tvLightProfile
    } else {
        TimeshiftSettings.mainProfile
    }
    val activeProfile by profileFlow.collectAsStateWithLifecycle()

    Surface(
        shape = RoundedCornerShape(8.dp),
        color = TsSurfaceBg.copy(alpha = 0.92f),
        border = BorderStroke(
            width = 1.dp,
            color = if (activeProfile == TimeshiftProfile.ANDROID_TV_LIGHT) TsYellow else TsRed.copy(alpha = 0.85f)
        ),
        modifier = modifier
            .minimumInteractiveComponentSize()
            .clickable { TimeshiftSettings.toggleProfile(context, owner) }
            .testTag(testTag)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp)
        ) {
            Icon(
                imageVector = Icons.Default.Storage,
                contentDescription = "Timeshift-Profil umschalten",
                tint = TsYellow,
                modifier = Modifier.size(13.dp)
            )
            Text(
                text = activeProfile.shortLabel,
                color = TsTextPrimary,
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                softWrap = false
            )
        }
    }
}

/**
 * Einstellungs-Karte für Timeshift (Ein/Aus, Profil `Standard 5 GB` / `Android TV Light 1 GB`,
 * Live-Speicherbelegung unter `cacheDir/timeshift/` & manuelles Leeren).
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun TimeshiftSettingsCard(
    owner: TimeshiftOwner = TimeshiftOwner.MAIN_APP,
    modifier: Modifier = Modifier,
    isEnglish: Boolean = false
) {
    val context = LocalContext.current
    LaunchedEffect(context) { TimeshiftSettings.ensureInitialized(context) }

    val enabled by TimeshiftSettings.enabled.collectAsStateWithLifecycle()
    val profileFlow = if (owner == TimeshiftOwner.TV_LIGHT) {
        TimeshiftSettings.tvLightProfile
    } else {
        TimeshiftSettings.mainProfile
    }
    val selectedProfile by profileFlow.collectAsStateWithLifecycle()
    val status by TimeshiftManager.status.collectAsStateWithLifecycle()

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .testTag("settings_timeshift_card"),
        shape = RoundedCornerShape(14.dp),
        color = TsCardBg,
        border = BorderStroke(1.dp, TsBorder)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Icon(
                    imageVector = Icons.Default.Storage,
                    contentDescription = "Timeshift Ringbuffer",
                    tint = TsYellow,
                    modifier = Modifier.size(22.dp)
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = if (isEnglish) "Live TV Timeshift (Ring Buffer)" else "Live-TV Timeshift (Ringbuffer)",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = TsTextPrimary
                    )
                    Text(
                        text = if (isEnglish) {
                            "Pause keeps recording to cacheDir/timeshift/ (FIFO eviction)"
                        } else {
                            "Pause nimmt weiter in cacheDir/timeshift/ auf (FIFO-Löschung)"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = TsTextSecondary
                    )
                }
                Switch(
                    checked = enabled,
                    onCheckedChange = { TimeshiftSettings.setEnabled(context, it) },
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = TsYellow,
                        checkedTrackColor = TsRed
                    ),
                    modifier = Modifier.testTag("settings_timeshift_toggle")
                )
            }

            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                TimeshiftProfile.entries.forEach { profile ->
                    val isSelected = profile == selectedProfile
                    Surface(
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .clickable { TimeshiftSettings.setProfile(context, owner, profile) }
                            .testTag("settings_timeshift_profile_${profile.storageKey}"),
                        shape = RoundedCornerShape(10.dp),
                        color = if (isSelected) TsRed else TsSurfaceBg,
                        border = BorderStroke(
                            width = if (isSelected) 1.5.dp else 1.dp,
                            color = if (isSelected) TsYellow else TsBorder
                        )
                    ) {
                        Text(
                            text = profile.labelDe,
                            color = if (isSelected) Color.White else TsTextPrimary,
                            fontSize = 12.sp,
                            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)
                        )
                    }
                }
            }

            Text(
                text = selectedProfile.descriptionDe,
                style = MaterialTheme.typography.bodySmall,
                color = TsYellow.copy(alpha = 0.92f)
            )

            LinearProgressIndicator(
                progress = { if (status.isActive) status.usageFraction else 0f },
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(4.dp)),
                color = TsRed,
                trackColor = TsSurfaceBg
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = "Belegt: ${formatBytesCompact(status.bufferUsedBytes)} / ${selectedProfile.limitGbLabel}",
                    style = MaterialTheme.typography.bodySmall,
                    color = TsTextSecondary
                )
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = TsSurfaceBg,
                    border = BorderStroke(1.dp, TsBorder),
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .clickable { TimeshiftManager.stopAndClear(context, owner = null) }
                        .testTag("settings_timeshift_clear_button")
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.DeleteSweep,
                            contentDescription = "Timeshift-Ordner leeren",
                            tint = TsYellow,
                            modifier = Modifier.size(16.dp)
                        )
                        Text(
                            text = "Ordner leeren",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = TsTextPrimary
                        )
                    }
                }
            }
        }
    }
}
