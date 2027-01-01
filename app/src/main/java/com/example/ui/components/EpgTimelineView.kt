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
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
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
import com.example.ui.scale.LocalResponsiveUiSpec
import com.example.ui.scale.ResponsiveUiSpec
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
import kotlinx.coroutines.delay

@Composable
fun EpgTimelineScreen(
    channels: List<TvChannel>,
    currentEpochSec: Long,
    onInspectProgram: (String, String) -> Unit,
    modifier: Modifier = Modifier
) {
    val uiSpec = LocalResponsiveUiSpec.current

    // Auto-update remaining minutes & progress bars every 30s without requiring a manual reload.
    var liveEpochSec by remember(currentEpochSec) { mutableLongStateOf(currentEpochSec) }
    LaunchedEffect(currentEpochSec) {
        liveEpochSec = currentEpochSec
        while (true) {
            delay(30_000L)
            liveEpochSec = System.currentTimeMillis() / 1000L
        }
    }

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
        contentPadding = PaddingValues(
            horizontal = if (uiSpec.isLargeScreen) 24.dp else 16.dp,
            vertical = 12.dp
        ),
        verticalArrangement = Arrangement.spacedBy(if (uiSpec.isLargeScreen) 16.dp else 12.dp)
    ) {
        itemsIndexed(
            items = channelsWithEpg,
            key = { _, item -> item.id },
            contentType = { _, _ -> "epg_channel_row" }
        ) { _, channel ->
            val uniquePrograms = remember(channel.programs) {
                channel.programs.distinctBy { it.id }
            }
            val currentIdx = uniquePrograms.indexOfFirst { it.isRunningAt(liveEpochSec) }
            val currentProgram = uniquePrograms.getOrNull(currentIdx)
            val nextProgram = if (currentIdx >= 0) uniquePrograms.getOrNull(currentIdx + 1) else null
            val remainingMin = currentProgram?.remainingMinutesAt(liveEpochSec) ?: 0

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
                        .padding(if (uiSpec.isLargeScreen) 18.dp else 14.dp)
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
                                style = if (uiSpec.isLargeScreen) {
                                    MaterialTheme.typography.titleLarge
                                } else {
                                    MaterialTheme.typography.titleMedium
                                },
                                fontWeight = FontWeight.Bold,
                                color = TextIvory,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }

                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            if (remainingMin > 0) {
                                Surface(
                                    color = ChampagneGold.copy(alpha = 0.16f),
                                    shape = RoundedCornerShape(8.dp),
                                    modifier = Modifier
                                        .border(1.dp, ChampagneGold.copy(alpha = 0.55f), RoundedCornerShape(8.dp))
                                        .testTag("epg_channel_remaining_${channel.id}")
                                ) {
                                    Text(
                                        text = stringResource(R.string.remaining_minutes_format, remainingMin),
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.Bold,
                                        color = ChampagneGold,
                                        maxLines = 1,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                                    )
                                }
                            }
                            if (channel.group.isNotBlank()) {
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
                    }

                    if (uiSpec.epgShowNextUpHint && nextProgram != null) {
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = "Danach: ${nextProgram.formattedStartTime} – ${nextProgram.title}",
                            style = MaterialTheme.typography.bodySmall,
                            color = TextWarmGray,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    Spacer(modifier = Modifier.height(12.dp))

                    LazyRow(
                        horizontalArrangement = Arrangement.spacedBy(if (uiSpec.isLargeScreen) 14.dp else 10.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        itemsIndexed(
                            items = uniquePrograms,
                            key = { _, item -> item.id },
                            contentType = { _, _ -> "epg_program_block" }
                        ) { index, program ->
                            val isLive = program.isRunningAt(liveEpochSec)
                            val upcoming = if (isLive) uniquePrograms.getOrNull(index + 1) else null
                            EpgProgramBlock(
                                program = program,
                                isLiveNow = isLive,
                                currentEpochSec = liveEpochSec,
                                nextProgramTitle = upcoming?.title,
                                uiSpec = uiSpec,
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
    currentEpochSec: Long,
    nextProgramTitle: String?,
    uiSpec: ResponsiveUiSpec,
    onClick: () -> Unit
) {
    val blockWidth = (program.durationMinutes * uiSpec.epgWidthPerMinuteDp)
        .coerceIn(uiSpec.epgMinBlockWidthDp, uiSpec.epgMaxBlockWidthDp)
        .dp
    val borderColor = if (isLiveNow) CinemaCrimsonBright else CharcoalBorder
    val remainingMin = if (isLiveNow) program.remainingMinutesAt(currentEpochSec) else 0
    val progress = if (isLiveNow) program.progressAt(currentEpochSec).coerceIn(0f, 1f) else 0f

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
                            CinemaCrimson.copy(alpha = 0.26f),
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
        Column(modifier = Modifier.padding(if (uiSpec.isLargeScreen) 15.dp else 12.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = program.formattedTimeRange,
                    style = MaterialTheme.typography.labelMedium,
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
                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(6.dp)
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

            if (isLiveNow && remainingMin > 0) {
                Spacer(modifier = Modifier.height(6.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = stringResource(R.string.remaining_minutes_format, remainingMin),
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.ExtraBold,
                        color = ChampagneGold,
                        maxLines = 1,
                        modifier = Modifier.testTag("epg_remaining_${program.id}")
                    )
                    Text(
                        text = "${(progress * 100).toInt()}%",
                        style = MaterialTheme.typography.labelSmall,
                        color = TextWarmGray,
                        maxLines = 1
                    )
                }
                Spacer(modifier = Modifier.height(4.dp))
                LinearProgressIndicator(
                    progress = { progress },
                    color = CinemaCrimsonBright,
                    trackColor = CharcoalBorder.copy(alpha = 0.65f),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(5.dp)
                        .clip(RoundedCornerShape(3.dp))
                )
            }

            Spacer(modifier = Modifier.height(8.dp))

            Text(
                text = program.title,
                style = if (uiSpec.isLargeScreen) {
                    MaterialTheme.typography.titleMedium
                } else {
                    MaterialTheme.typography.titleSmall
                },
                fontWeight = FontWeight.Bold,
                color = TextIvory,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )

            val subtitleLine = program.formattedSubtitleOrEpisode
            if (subtitleLine.isNotBlank()) {
                Spacer(modifier = Modifier.height(3.dp))
                Text(
                    text = subtitleLine,
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = ChampagneGold.copy(alpha = 0.92f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Spacer(modifier = Modifier.height(4.dp))
            if (program.description.isNotBlank()) {
                Text(
                    text = program.description,
                    style = MaterialTheme.typography.bodySmall,
                    color = TextWarmGray,
                    maxLines = uiSpec.epgDescriptionMaxLines,
                    overflow = TextOverflow.Ellipsis
                )
            } else if (subtitleLine.isBlank()) {
                Text(
                    text = "Laufzeit: ${program.durationMinutes} Min.",
                    style = MaterialTheme.typography.bodySmall,
                    color = TextMutedGray,
                    maxLines = 1
                )
            }

            val metaLine = listOf(program.year, program.country, program.rating)
                .filter { it.isNotBlank() }
                .joinToString(" • ")
            if (metaLine.isNotBlank()) {
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = metaLine,
                    style = MaterialTheme.typography.labelSmall,
                    color = TextMutedGray,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            if (isLiveNow && !nextProgramTitle.isNullOrBlank()) {
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = "Gleich danach: $nextProgramTitle",
                    style = MaterialTheme.typography.labelSmall,
                    color = ChampagneGold.copy(alpha = 0.9f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}
