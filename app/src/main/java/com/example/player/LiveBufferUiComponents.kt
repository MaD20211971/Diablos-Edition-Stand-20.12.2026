package com.example.player

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle

private val BufferCardBg = Color(0xFF141414)
private val BufferSurfaceBg = Color(0xFF1E1E1E)
private val BufferBorder = Color(0xFF3E3832)
private val BufferRed = Color(0xFFD41122)
private val BufferYellow = Color(0xFFFFD000)
private val BufferTextPrimary = Color(0xFFFFFFFF)
private val BufferTextSecondary = Color(0xFFB5B0A8)

/**
 * Einstellungs-Karte für den wählbaren Live-TV-Puffer- & Timeshift-Modus
 * (15 s / 30 s [Standard] / 60 s / 90 s). VOD-Inhalte bleiben unverändert.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun LiveBufferSettingsCard(
    modifier: Modifier = Modifier,
    isEnglish: Boolean = false
) {
    val context = LocalContext.current
    LaunchedEffect(context) { LiveBufferSettings.ensureInitialized(context) }

    val selectedMode by LiveBufferSettings.bufferMode.collectAsStateWithLifecycle()

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .testTag("settings_live_buffer_card"),
        shape = RoundedCornerShape(14.dp),
        color = BufferCardBg,
        border = BorderStroke(1.dp, BufferBorder)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.Speed,
                    contentDescription = if (isEnglish) "Live TV Buffer" else "Live-TV-Puffer",
                    tint = BufferYellow,
                    modifier = Modifier.size(22.dp)
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = if (isEnglish) "Live TV Buffer & Reserve" else "Live-TV-Puffer & Reserve",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = BufferTextPrimary
                    )
                    Text(
                        text = if (isEnglish) {
                            "Higher reserve adds slight live delay but prevents buffering (VOD unchanged)"
                        } else {
                            "Mehr Live-Reserve verhindert Nachladen (VOD bleibt unverändert)"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = BufferTextSecondary
                    )
                }
            }

            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                LiveBufferMode.entries.forEach { mode ->
                    val isSelected = mode == selectedMode
                    Surface(
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .clickable { LiveBufferSettings.setBufferMode(context, mode) }
                            .testTag("settings_live_buffer_mode_${mode.storageKey}"),
                        shape = RoundedCornerShape(10.dp),
                        color = if (isSelected) BufferRed else BufferSurfaceBg,
                        border = BorderStroke(
                            width = if (isSelected) 1.5.dp else 1.dp,
                            color = if (isSelected) BufferYellow else BufferBorder
                        )
                    ) {
                        Text(
                            text = if (isEnglish) mode.shortLabel else mode.labelDe,
                            color = if (isSelected) Color.White else BufferTextPrimary,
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
                text = selectedMode.descriptionDe,
                style = MaterialTheme.typography.bodySmall,
                color = BufferYellow.copy(alpha = 0.9f)
            )
            Text(
                text = if (isEnglish) {
                    "Note: If a broadcaster's HLS manifest only keeps e.g. 20s before the live edge, the player shows '(Max)'."
                } else {
                    "Hinweis: Liefert ein Sender im Live-Manifest nur z. B. 15–20 s Vorlauf, zeigt der Player „(Max)“ an."
                },
                style = MaterialTheme.typography.bodySmall,
                color = BufferTextSecondary
            )
        }
    }
}

/**
 * Kompakter OSD-Schnellschalter für den Live-TV-Puffer-Modus (15s → 30s → 60s → 90s).
 */
@Composable
fun LiveBufferQuickCycleChip(
    modifier: Modifier = Modifier,
    testTag: String = "player_live_buffer_cycle_chip"
) {
    val context = LocalContext.current
    LaunchedEffect(context) { LiveBufferSettings.ensureInitialized(context) }
    val mode by LiveBufferSettings.bufferMode.collectAsStateWithLifecycle()

    Surface(
        modifier = modifier
            .minimumInteractiveComponentSize()
            .clickable { LiveBufferSettings.cycleNextMode(context) }
            .testTag(testTag),
        shape = RoundedCornerShape(8.dp),
        color = BufferSurfaceBg.copy(alpha = 0.9f),
        border = BorderStroke(1.dp, BufferYellow.copy(alpha = 0.7f))
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp)
        ) {
            Icon(
                imageVector = Icons.Default.Speed,
                contentDescription = "Live-Puffer umschalten",
                tint = BufferYellow,
                modifier = Modifier.size(14.dp)
            )
            Spacer(modifier = Modifier.width(4.dp))
            Text(
                text = mode.shortLabel,
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold,
                color = BufferTextPrimary,
                maxLines = 1
            )
        }
    }
}
