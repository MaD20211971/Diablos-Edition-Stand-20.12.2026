package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Replay
import androidx.compose.material.icons.filled.Tv
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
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
import coil.compose.AsyncImage
import com.example.R
import com.example.domain.model.VodWatchProgress
import com.example.ui.theme.ChampagneGold
import com.example.ui.theme.CharcoalBorder
import com.example.ui.theme.CharcoalCard
import com.example.ui.theme.CharcoalElevated
import com.example.ui.theme.CharcoalSurface
import com.example.ui.theme.CinemaCrimson
import com.example.ui.theme.CinemaCrimsonBright
import com.example.ui.theme.OutfitFontFamily
import com.example.ui.theme.TextIvory
import com.example.ui.theme.TextMutedGray
import com.example.ui.theme.TextWarmGray

@Composable
fun ContinueWatchingVodSection(
    title: String,
    items: List<VodWatchProgress>,
    onResumeItem: (VodWatchProgress) -> Unit,
    onOpenDetails: (VodWatchProgress) -> Unit,
    onRemoveItem: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    if (items.isEmpty()) return

    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(bottom = 6.dp)
            .testTag("continue_watching_section")
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Icon(
                imageVector = Icons.Default.History,
                contentDescription = null,
                tint = ChampagneGold,
                modifier = Modifier.size(18.dp)
            )
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall.copy(
                    fontFamily = OutfitFontFamily,
                    fontWeight = FontWeight.ExtraBold
                ),
                color = TextIvory,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Surface(
                color = ChampagneGold,
                shape = RoundedCornerShape(999.dp)
            ) {
                Text(
                    text = items.size.toString(),
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.ExtraBold,
                    color = Color.Black,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                )
            }
        }

        LazyRow(
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            contentPadding = PaddingValues(end = 6.dp)
        ) {
            items(items, key = { it.progressKey }) { progress ->
                ContinueWatchingVodCard(
                    progress = progress,
                    onResume = { onResumeItem(progress) },
                    onOpenDetails = { onOpenDetails(progress) },
                    onRemove = { onRemoveItem(progress.progressKey) }
                )
            }
        }
    }
}

@Composable
private fun ContinueWatchingVodCard(
    progress: VodWatchProgress,
    onResume: () -> Unit,
    onOpenDetails: () -> Unit,
    onRemove: () -> Unit
) {
    val cardShape = RoundedCornerShape(16.dp)

    Surface(
        color = Color.Transparent,
        shape = cardShape,
        modifier = Modifier
            .width(268.dp)
            .clip(cardShape)
            .background(Brush.verticalGradient(colors = listOf(CharcoalCard, CharcoalSurface)))
            .dpadFocusHighlight(
                shape = cardShape,
                focusColor = ChampagneGold,
                unfocusedBorderColor = ChampagneGold.copy(alpha = 0.45f),
                unfocusedBorderWidth = 1.dp
            )
            .clickable(onClick = onOpenDetails)
            .testTag("continue_watching_card_${progress.progressKey}")
    ) {
        Column(modifier = Modifier.padding(11.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.Top,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .width(56.dp)
                        .height(82.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(CharcoalElevated)
                        .border(1.dp, CharcoalBorder, RoundedCornerShape(10.dp))
                ) {
                    if (progress.posterUrl.isNotBlank()) {
                        AsyncImage(
                            model = progress.posterUrl,
                            contentDescription = progress.title,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize()
                        )
                    } else {
                        Icon(
                            imageVector = if (progress.isSeries) Icons.Default.Tv else Icons.Default.Movie,
                            contentDescription = null,
                            tint = CinemaCrimsonBright,
                            modifier = Modifier.size(24.dp)
                        )
                    }
                    VodPosterProgressBar(
                        progressFraction = progress.progressFraction,
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .fillMaxWidth()
                    )
                }

                Column(modifier = Modifier.weight(1f)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Surface(
                            color = if (progress.isSeries) CinemaCrimson else ChampagneGold,
                            shape = RoundedCornerShape(6.dp)
                        ) {
                            Text(
                                text = if (progress.isSeries && progress.episodeCodeLabel.isNotBlank()) {
                                    progress.episodeCodeLabel
                                } else {
                                    "FILM"
                                },
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontFamily = OutfitFontFamily,
                                    fontWeight = FontWeight.ExtraBold
                                ),
                                color = if (progress.isSeries) Color.White else Color.Black,
                                maxLines = 1,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                            )
                        }

                        IconButton(
                            onClick = onRemove,
                            modifier = Modifier
                                .size(36.dp)
                                .clip(CircleShape)
                                .dpadFocusHighlight(CircleShape, CinemaCrimsonBright)
                                .testTag("remove_continue_watching_${progress.progressKey}")
                        ) {
                            Icon(
                                imageVector = Icons.Default.Close,
                                contentDescription = stringResource(R.string.continue_watching_remove_desc),
                                tint = TextMutedGray,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    }

                    Text(
                        text = progress.title,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = TextIvory,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )

                    if (progress.isSeries && progress.episodeTitle.isNotBlank()) {
                        Text(
                            text = progress.episodeTitle,
                            style = MaterialTheme.typography.labelSmall,
                            color = TextWarmGray,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    Spacer(modifier = Modifier.height(4.dp))

                    val metaText = buildString {
                        append("Ab ${progress.formattedPosition}")
                        if (progress.remainingMinutes > 0) {
                            append(" • ")
                            append(stringResource(R.string.remaining_minutes_format, progress.remainingMinutes))
                        }
                    }
                    Text(
                        text = metaText,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = ChampagneGold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            Spacer(modifier = Modifier.height(9.dp))

            Button(
                onClick = onResume,
                colors = ButtonDefaults.buttonColors(
                    containerColor = ChampagneGold,
                    contentColor = Color.Black
                ),
                shape = RoundedCornerShape(10.dp),
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(40.dp)
                    .dpadFocusHighlight(RoundedCornerShape(10.dp), CinemaCrimsonBright)
                    .testTag("resume_continue_watching_${progress.progressKey}")
            ) {
                Icon(
                    imageVector = Icons.Default.PlayArrow,
                    contentDescription = null,
                    tint = Color.Black,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(4.dp))
                Text(
                    text = stringResource(
                        R.string.continue_watching_resume_from_format,
                        progress.formattedPosition
                    ),
                    style = MaterialTheme.typography.labelLarge.copy(fontSize = 12.sp),
                    fontWeight = FontWeight.ExtraBold,
                    color = Color.Black,
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
fun VodPosterProgressBar(
    progressFraction: Float,
    modifier: Modifier = Modifier
) {
    val clamped = progressFraction.coerceIn(0.04f, 1f)
    Box(
        modifier = modifier
            .height(5.dp)
            .background(Color.Black.copy(alpha = 0.85f))
    ) {
        Box(
            modifier = Modifier
                .fillMaxHeight()
                .fillMaxWidth(clamped)
                .background(ChampagneGold)
        )
    }
}

@Composable
fun VodResumeBannerCard(
    progress: VodWatchProgress,
    onResume: () -> Unit,
    onRestart: () -> Unit,
    onRemove: (() -> Unit)? = null,
    resumeButtonTestTag: String,
    restartButtonTestTag: String,
    modifier: Modifier = Modifier
) {
    val cardShape = RoundedCornerShape(14.dp)
    Surface(
        color = CharcoalCard,
        shape = cardShape,
        modifier = modifier
            .fillMaxWidth()
            .border(1.2.dp, ChampagneGold.copy(alpha = 0.72f), cardShape)
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        if (progress.isSeries && progress.episodeCodeLabel.isNotBlank()) {
                            Surface(
                                color = CinemaCrimson,
                                shape = RoundedCornerShape(6.dp)
                            ) {
                                Text(
                                    text = progress.episodeCodeLabel,
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.ExtraBold,
                                    color = Color.White,
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                )
                            }
                        }
                        Text(
                            text = if (progress.isSeries && progress.episodeTitle.isNotBlank()) {
                                progress.episodeTitle
                            } else {
                                stringResource(
                                    R.string.continue_watching_paused_at_format,
                                    progress.formattedPosition
                                )
                            },
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = TextIvory,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Spacer(modifier = Modifier.height(3.dp))
                    val detailLine = buildString {
                        append(
                            stringResource(
                                R.string.continue_watching_paused_at_format,
                                progress.formattedPosition
                            )
                        )
                        if (progress.durationMs > 0L) {
                            append(" / ${progress.formattedDuration}")
                        }
                        if (progress.remainingMinutes > 0) {
                            append(" • ")
                            append(stringResource(R.string.remaining_minutes_format, progress.remainingMinutes))
                        }
                    }
                    Text(
                        text = detailLine,
                        style = MaterialTheme.typography.labelSmall,
                        color = ChampagneGold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                if (onRemove != null) {
                    IconButton(
                        onClick = onRemove,
                        modifier = Modifier
                            .size(40.dp)
                            .clip(CircleShape)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Close,
                            contentDescription = stringResource(R.string.continue_watching_remove_desc),
                            tint = TextMutedGray,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(8.dp))

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(6.dp)
                    .clip(RoundedCornerShape(999.dp))
                    .background(CharcoalElevated)
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxHeight()
                        .fillMaxWidth(progress.progressFraction.coerceIn(0.04f, 1f))
                        .clip(RoundedCornerShape(999.dp))
                        .background(ChampagneGold)
                )
            }

            Spacer(modifier = Modifier.height(10.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Button(
                    onClick = onResume,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = ChampagneGold,
                        contentColor = Color.Black
                    ),
                    shape = RoundedCornerShape(12.dp),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp),
                    modifier = Modifier
                        .weight(1.35f)
                        .height(44.dp)
                        .dpadFocusHighlight(RoundedCornerShape(12.dp), CinemaCrimsonBright)
                        .testTag(resumeButtonTestTag)
                ) {
                    Icon(
                        imageVector = Icons.Default.PlayArrow,
                        contentDescription = null,
                        tint = Color.Black,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(
                        text = stringResource(
                            R.string.continue_watching_resume_from_format,
                            progress.formattedPosition
                        ),
                        style = MaterialTheme.typography.labelLarge.copy(fontSize = 12.sp),
                        fontWeight = FontWeight.ExtraBold,
                        color = Color.Black,
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                OutlinedButton(
                    onClick = onRestart,
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, CharcoalBorder),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp),
                    modifier = Modifier
                        .weight(0.75f)
                        .height(44.dp)
                        .dpadFocusHighlight(RoundedCornerShape(12.dp), CinemaCrimsonBright)
                        .testTag(restartButtonTestTag)
                ) {
                    Icon(
                        imageVector = Icons.Default.Replay,
                        contentDescription = null,
                        tint = TextIvory,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(
                        text = stringResource(R.string.continue_watching_restart),
                        style = MaterialTheme.typography.labelLarge.copy(fontSize = 12.sp),
                        fontWeight = FontWeight.Bold,
                        color = TextIvory,
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}
