package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil.compose.AsyncImage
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

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ProgramDetailBottomSheet(
    channel: TvChannel,
    selectedProgram: TvProgram?,
    currentEpochSec: Long,
    onSelectProgramInChannel: (String) -> Unit,
    onPlayChannel: (TvChannel, PlayerEngine) -> Unit,
    onDismiss: () -> Unit
) {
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
                    .testTag("program_detail_sheet")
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

                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                                    verticalAlignment = Alignment.Top
                                ) {
                                    if (selectedProgram.imageUrl.isNotBlank()) {
                                        AsyncImage(
                                            model = selectedProgram.imageUrl,
                                            contentDescription = selectedProgram.title,
                                            contentScale = ContentScale.Crop,
                                            modifier = Modifier
                                                .width(if (uiSpec.isLargeScreen) 136.dp else 96.dp)
                                                .height(if (uiSpec.isLargeScreen) 90.dp else 66.dp)
                                                .clip(RoundedCornerShape(10.dp))
                                                .background(CharcoalElevated)
                                                .border(1.dp, CharcoalBorder, RoundedCornerShape(10.dp))
                                        )
                                    }

                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = selectedProgram.title,
                                            style = MaterialTheme.typography.headlineMedium.copy(
                                                fontSize = uiSpec.detailTitleSp.sp,
                                                lineHeight = (uiSpec.detailTitleSp * 1.18f).sp
                                            ),
                                            color = TextIvory
                                        )

                                        val subtitleLine = selectedProgram.formattedSubtitleOrEpisode
                                        if (subtitleLine.isNotBlank()) {
                                            Spacer(modifier = Modifier.height(4.dp))
                                            Text(
                                                text = subtitleLine,
                                                style = MaterialTheme.typography.titleSmall,
                                                fontWeight = FontWeight.SemiBold,
                                                color = ChampagneGold
                                            )
                                        }

                                        if (selectedProgram.hasMetaBadges) {
                                            Spacer(modifier = Modifier.height(6.dp))
                                            FlowRow(
                                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                                verticalArrangement = Arrangement.spacedBy(4.dp)
                                            ) {
                                                if (selectedProgram.year.isNotBlank()) {
                                                    ProgramMetaBadge(text = selectedProgram.year)
                                                }
                                                if (selectedProgram.country.isNotBlank()) {
                                                    ProgramMetaBadge(text = selectedProgram.country)
                                                }
                                                if (selectedProgram.rating.isNotBlank()) {
                                                    ProgramMetaBadge(text = selectedProgram.rating, isAccent = true)
                                                }
                                            }
                                        }
                                    }
                                }

                                val hasBodyDetails = selectedProgram.description.isNotBlank() ||
                                    selectedProgram.directors.isNotBlank() ||
                                    selectedProgram.cast.isNotBlank() ||
                                    selectedProgram.extraDetails.isNotEmpty()

                                if (hasBodyDetails) {
                                    Spacer(modifier = Modifier.height(10.dp))
                                    val detailScrollState = rememberScrollState()
                                    Column(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .heightIn(max = if (uiSpec.isLargeScreen) 240.dp else 190.dp)
                                            .verticalScroll(detailScrollState),
                                        verticalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        if (selectedProgram.description.isNotBlank()) {
                                            Text(
                                                text = selectedProgram.description,
                                                style = MaterialTheme.typography.bodyLarge.copy(
                                                    fontSize = uiSpec.detailBodySp.sp,
                                                    lineHeight = uiSpec.detailBodyLineHeightSp.sp
                                                ),
                                                color = TextIvory.copy(alpha = 0.92f)
                                            )
                                        }
                                        if (selectedProgram.directors.isNotBlank()) {
                                            ProgramInfoLine(label = "Regie", value = selectedProgram.directors)
                                        }
                                        if (selectedProgram.cast.isNotBlank()) {
                                            ProgramInfoLine(label = "Besetzung", value = selectedProgram.cast)
                                        }
                                        selectedProgram.extraDetails.forEach { (label, value) ->
                                            ProgramInfoLine(label = label, value = value)
                                        }
                                    }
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
                        Spacer(modifier = Modifier.height(14.dp))
                        SectionTitleRow(
                            title = stringResource(R.string.full_day_schedule),
                            accentColor = CinemaCrimsonBright
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        HorizontalDivider(color = CharcoalBorder.copy(alpha = 0.60f))

                        val uniquePrograms = remember(channel.programs) {
                            channel.programs.distinctBy { it.id }
                        }
                        LazyColumn(
                            modifier = Modifier
                                .fillMaxWidth()
                                .weight(1f, fill = false)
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
                                        val rowSub = program.formattedSubtitleOrEpisode
                                        if (rowSub.isNotBlank()) {
                                            Text(
                                                text = rowSub,
                                                style = MaterialTheme.typography.bodySmall,
                                                color = ChampagneGold.copy(alpha = 0.88f),
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                        val rowMeta = buildString {
                                            append("${program.durationMinutes} Min.")
                                            if (program.year.isNotBlank()) append(" • ${program.year}")
                                            if (program.rating.isNotBlank()) append(" • ${program.rating}")
                                        }
                                        Text(
                                            text = rowMeta,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = TextMutedGray,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ProgramMetaBadge(text: String, isAccent: Boolean = false) {
    Surface(
        color = if (isAccent) CinemaCrimson.copy(alpha = 0.22f) else CharcoalElevated,
        shape = RoundedCornerShape(6.dp),
        border = if (isAccent) BorderStroke(1.dp, CinemaCrimsonBright.copy(alpha = 0.55f)) else null
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = if (isAccent) FontWeight.Bold else FontWeight.Medium,
            color = if (isAccent) CinemaCrimsonBright else TextWarmGray,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
        )
    }
}

@Composable
private fun ProgramInfoLine(label: String, value: String) {
    Text(
        text = buildAnnotatedString {
            withStyle(SpanStyle(color = ChampagneGold, fontWeight = FontWeight.SemiBold)) {
                append("$label: ")
            }
            withStyle(SpanStyle(color = TextWarmGray)) {
                append(value)
            }
        },
        style = MaterialTheme.typography.bodySmall,
        lineHeight = 18.sp
    )
}
