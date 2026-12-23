package com.example.ui.components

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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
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

@Composable
fun EpgTimelineScreen(
    channels: List<TvChannel>,
    currentEpochSec: Long,
    onInspectProgram: (String, String) -> Unit,
    modifier: Modifier = Modifier
) {
    val channelsWithEpg = remember(channels) {
        channels.filter { it.programs.isNotEmpty() }.distinctBy { it.id }
    }

    if (channelsWithEpg.isEmpty()) {
        EmptyGuideState(
            title = stringResource(R.string.empty_epg_title),
            subtitle = stringResource(R.string.empty_epg_subtitle),
            modifier = modifier
        )
        return
    }

    LazyColumn(
        modifier = modifier
            .fillMaxWidth()
            .testTag("epg_timeline_list"),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        items(channelsWithEpg, key = { it.id }, contentType = { "epg_channel_row" }) { channel ->
            Surface(
                color = CharcoalCard,
                shape = RoundedCornerShape(18.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .border(1.dp, SubtleCardBorderColor, RoundedCornerShape(18.dp))
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(14.dp)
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
                                shape = RoundedCornerShape(8.dp),
                                modifier = Modifier.border(
                                    1.dp,
                                    CinemaCrimsonBright.copy(alpha = 0.45f),
                                    RoundedCornerShape(8.dp)
                                )
                            ) {
                                Text(
                                    text = channel.shortCode,
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = CinemaCrimsonBright,
                                    maxLines = 1,
                                    modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp)
                                )
                            }
                            Text(
                                text = channel.name,
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                color = TextIvory,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }

                        if (channel.group.isNotBlank()) {
                            Spacer(modifier = Modifier.width(8.dp))
                            Surface(
                                color = CharcoalElevated,
                                shape = RoundedCornerShape(8.dp)
                            ) {
                                Text(
                                    text = channel.group,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = TextWarmGray,
                                    maxLines = 1,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                                )
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(12.dp))

                    val uniquePrograms = remember(channel.programs) {
                        channel.programs.distinctBy { it.id }
                    }

                    LazyRow(
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        items(uniquePrograms, key = { it.id }, contentType = { "epg_program_block" }) { program ->
                            EpgProgramBlock(
                                program = program,
                                isLiveNow = program.isRunningAt(currentEpochSec),
                                onClick = { onInspectProgram(channel.id, program.id) }
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun EpgProgramBlock(
    program: TvProgram,
    isLiveNow: Boolean,
    onClick: () -> Unit
) {
    val blockWidth = (program.durationMinutes * 2.4f).coerceIn(176f, 276f).dp
    val borderColor = if (isLiveNow) CinemaCrimsonBright else CharcoalBorder

    val blockShape = RoundedCornerShape(14.dp)
    Surface(
        color = Color.Transparent,
        shape = blockShape,
        modifier = Modifier
            .width(blockWidth)
            .clip(blockShape)
            .background(
                if (isLiveNow) {
                    Brush.linearGradient(
                        colors = listOf(
                            CinemaCrimson.copy(alpha = 0.24f),
                            CharcoalElevated
                        )
                    )
                } else {
                    Brush.verticalGradient(colors = listOf(CharcoalSurface, CharcoalSurface))
                }
            )
            .dpadFocusHighlight(
                shape = blockShape,
                focusColor = CinemaCrimsonBright,
                unfocusedBorderColor = borderColor,
                unfocusedBorderWidth = if (isLiveNow) 1.5.dp else 1.dp
            )
            .clickable(onClick = onClick)
            .testTag("epg_block_${program.id}")
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = program.formattedTimeRange,
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Bold,
                    color = if (isLiveNow) CinemaCrimsonBright else ChampagneGold,
                    maxLines = 1
                )
                if (isLiveNow) {
                    Surface(
                        color = LivePulseRed,
                        shape = RoundedCornerShape(6.dp)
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
                                    .background(Color.White)
                            )
                            Text(
                                text = stringResource(R.string.live_badge),
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                color = Color.White,
                                maxLines = 1
                            )
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(6.dp))

            Text(
                text = program.title,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                color = TextIvory,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )

            if (program.description.isNotBlank()) {
                Spacer(modifier = Modifier.height(3.dp))
                Text(
                    text = program.description,
                    style = MaterialTheme.typography.bodySmall,
                    color = TextWarmGray,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            } else {
                Spacer(modifier = Modifier.height(3.dp))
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
