package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.domain.model.PlayerEngine
import com.example.domain.model.TvChannel
import com.example.domain.model.TvProgram
import com.example.ui.theme.ChampagneGold
import com.example.ui.theme.CharcoalBorder
import com.example.ui.theme.CharcoalCard
import com.example.ui.theme.CharcoalElevated
import com.example.ui.theme.CharcoalSurface
import com.example.ui.theme.CinemaCrimson
import com.example.ui.theme.CinemaCrimsonBright
import com.example.ui.theme.LivePulseRed
import com.example.ui.theme.TextIvory
import com.example.ui.theme.TextMutedGray
import com.example.ui.theme.TextWarmGray

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ProgramDetailBottomSheet(
    channel: TvChannel,
    selectedProgram: TvProgram?,
    currentEpochSec: Long,
    onSelectProgramInChannel: (String) -> Unit,
    onPlayChannel: (TvChannel, PlayerEngine) -> Unit,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    val uiSpec = com.example.ui.scale.LocalResponsiveUiSpec.current
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        sheetMaxWidth = uiSpec.detailSheetMaxWidthDp.dp,
        containerColor = CharcoalSurface,
        contentColor = TextIvory,
        modifier = Modifier.testTag("program_detail_sheet")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = uiSpec.detailSheetMaxWidthDp.dp)
                .padding(horizontal = if (uiSpec.isLargeScreen) 28.dp else 20.dp)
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
                        color = CinemaCrimson.copy(alpha = 0.20f),
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.border(
                            1.dp,
                            CinemaCrimsonBright.copy(alpha = 0.45f),
                            RoundedCornerShape(10.dp)
                        )
                    ) {
                        Text(
                            text = "${channel.formattedChannelNumber} • ${channel.shortCode}",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold,
                            color = CinemaCrimsonBright,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                        )
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = channel.name,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = TextIvory,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = channel.group.ifBlank { "LiveTV" },
                            style = MaterialTheme.typography.labelSmall,
                            color = TextMutedGray
                        )
                    }
                }

                IconButton(
                    onClick = onDismiss,
                    modifier = Modifier
                        .size(48.dp)
                        .clip(CircleShape)
                        .background(CharcoalElevated)
                        .testTag("close_detail_sheet_button")
                ) {
                    Icon(
                        imageVector = Icons.Default.Close,
                        contentDescription = stringResource(R.string.close_sheet),
                        tint = TextIvory
                    )
                }
            }

            Spacer(modifier = Modifier.height(14.dp))

            Surface(
                color = CharcoalCard,
                shape = RoundedCornerShape(18.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .border(1.dp, SubtleCardBorderColor, RoundedCornerShape(18.dp))
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    if (selectedProgram != null) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = selectedProgram.formattedTimeRange,
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Bold,
                                color = CinemaCrimsonBright
                            )
                            if (selectedProgram.category.isNotBlank()) {
                                Surface(
                                    color = CharcoalElevated,
                                    shape = RoundedCornerShape(6.dp)
                                ) {
                                    Text(
                                        text = selectedProgram.category,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = ChampagneGold,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                                    )
                                }
                            }
                        }

                        val nowSec = currentEpochSec
                        if (selectedProgram.isRunningAt(nowSec)) {
                            val remaining = selectedProgram.remainingMinutesAt(nowSec)
                            if (remaining > 0) {
                                Spacer(modifier = Modifier.height(6.dp))
                                Text(
                                    text = stringResource(R.string.remaining_minutes_format, remaining),
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.Bold,
                                    color = ChampagneGold
                                )
                            }
                        }

                        Spacer(modifier = Modifier.height(8.dp))

                        Text(
                            text = selectedProgram.title,
                            style = MaterialTheme.typography.headlineMedium.copy(
                                fontSize = uiSpec.detailTitleSp.sp,
                                lineHeight = (uiSpec.detailTitleSp * 1.18f).sp
                            ),
                            color = TextIvory
                        )

                        if (selectedProgram.description.isNotBlank()) {
                            Spacer(modifier = Modifier.height(8.dp))
                            Text(
                                text = selectedProgram.description,
                                style = MaterialTheme.typography.bodyLarge.copy(
                                    fontSize = uiSpec.detailBodySp.sp,
                                    lineHeight = uiSpec.detailBodyLineHeightSp.sp
                                ),
                                color = TextIvory.copy(alpha = 0.92f)
                            )
                        }
                    } else {
                        Text(
                            text = channel.name,
                            style = MaterialTheme.typography.headlineMedium,
                            color = TextIvory
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = "Live-Direktstream (${channel.group.ifBlank { "LiveTV" }})",
                            style = MaterialTheme.typography.bodyMedium,
                            color = TextWarmGray
                        )
                    }

                    Spacer(modifier = Modifier.height(16.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Button(
                            onClick = {
                                onPlayChannel(channel, PlayerEngine.NEXUS_PLAYER)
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
                                .testTag("sheet_tune_channel_button")
                        ) {
                            Icon(
                                imageVector = Icons.Default.PlayArrow,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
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
                                onPlayChannel(channel, PlayerEngine.VLC_PLAYER)
                                onDismiss()
                            },
                            shape = RoundedCornerShape(14.dp),
                            border = BorderStroke(1.dp, ChampagneGold.copy(alpha = 0.65f)),
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .dpadFocusHighlight(RoundedCornerShape(14.dp), CinemaCrimsonBright)
                                .testTag("sheet_vlc_channel_button")
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.OpenInNew,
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
                }
            }

            if (channel.programs.isNotEmpty()) {
                Spacer(modifier = Modifier.height(16.dp))
                SectionTitleRow(
                    title = stringResource(R.string.full_day_schedule),
                    accentColor = CinemaCrimsonBright
                )
                Spacer(modifier = Modifier.height(8.dp))
                HorizontalDivider(color = CharcoalBorder.copy(alpha = 0.60f))

                val uniquePrograms = androidx.compose.runtime.remember(channel.programs) {
                    channel.programs.distinctBy { it.id }
                }
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(260.dp)
                        .testTag("sheet_full_day_list"),
                    contentPadding = PaddingValues(vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    items(uniquePrograms, key = { it.id }) { program ->
                        val isSelected = program.id == selectedProgram?.id
                        val isLive = program.isRunningAt(currentEpochSec)

                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(if (isSelected) CharcoalElevated else Color.Transparent)
                                .border(
                                    width = if (isSelected) 1.dp else 0.dp,
                                    color = if (isSelected) CinemaCrimsonBright else Color.Transparent,
                                    shape = RoundedCornerShape(12.dp)
                                )
                                .clickable { onSelectProgramInChannel(program.id) }
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = program.formattedStartTime,
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = if (isLive) FontWeight.Bold else FontWeight.Medium,
                                color = if (isLive) CinemaCrimsonBright else TextWarmGray,
                                modifier = Modifier.width(56.dp)
                            )

                            Column(modifier = Modifier.weight(1f)) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    if (isLive) {
                                        Surface(
                                            color = LivePulseRed,
                                            shape = RoundedCornerShape(4.dp)
                                        ) {
                                            Text(
                                                text = stringResource(R.string.live_badge),
                                                style = MaterialTheme.typography.labelSmall,
                                                fontWeight = FontWeight.Bold,
                                                color = Color.White,
                                                modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp)
                                            )
                                        }
                                    }
                                    Text(
                                        text = program.title,
                                        style = MaterialTheme.typography.titleSmall,
                                        color = TextIvory,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                Text(
                                    text = "${program.durationMinutes} Min.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = TextMutedGray,
                                    maxLines = 1
                                )
                            }
                        }
                    }
                }
            } else {
                Spacer(modifier = Modifier.height(22.dp))
            }
        }
    }
}
