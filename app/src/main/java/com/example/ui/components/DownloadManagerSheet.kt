package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.FiberManualRecord
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.domain.model.DownloadItem
import com.example.domain.model.DownloadMediaType
import com.example.domain.model.DownloadStatus
import com.example.ui.theme.ChampagneGold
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
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DownloadManagerSheet(
    items: List<DownloadItem>,
    queuedCount: Int,
    isRecordingLive: Boolean,
    recordingElapsedSeconds: Long,
    onStopLiveRecording: () -> Unit,
    onCancelOrRemove: (String) -> Unit,
    onRetry: (String) -> Unit,
    onPlayDownloaded: (DownloadItem) -> Unit,
    onClearCompleted: () -> Unit,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val queuedPositions = remember(items) {
        var idx = 0
        items.associate { item ->
            if (item.status == DownloadStatus.QUEUED) {
                idx += 1
                item.id to idx
            } else {
                item.id to 0
            }
        }
    }
    val hasRemovableFinished = remember(items) {
        items.any {
            it.status == DownloadStatus.COMPLETED ||
                it.status == DownloadStatus.FAILED ||
                it.status == DownloadStatus.CANCELLED
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = CharcoalSurface,
        contentColor = TextIvory,
        modifier = Modifier.testTag("download_manager_sheet")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = SheetMaxContentWidth)
                .padding(horizontal = 20.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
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
                        modifier = Modifier.border(
                            1.dp,
                            CinemaCrimsonBright.copy(alpha = 0.5f),
                            RoundedCornerShape(12.dp)
                        )
                    ) {
                        Icon(
                            imageVector = Icons.Default.Download,
                            contentDescription = null,
                            tint = CinemaCrimsonBright,
                            modifier = Modifier
                                .padding(9.dp)
                                .size(20.dp)
                        )
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = stringResource(R.string.download_manager_title),
                            style = MaterialTheme.typography.titleLarge,
                            fontFamily = OutfitFontFamily,
                            fontWeight = FontWeight.Bold,
                            color = TextIvory,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = stringResource(R.string.download_manager_subtitle),
                            style = MaterialTheme.typography.labelSmall,
                            color = TextWarmGray,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                IconButton(
                    onClick = onDismiss,
                    modifier = Modifier
                        .size(48.dp)
                        .dpadFocusHighlight(CircleShape, CinemaCrimsonBright)
                        .testTag("close_download_manager_button")
                ) {
                    Icon(
                        imageVector = Icons.Default.Close,
                        contentDescription = stringResource(R.string.close_sheet),
                        tint = TextWarmGray
                    )
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Surface(
                        color = CinemaCrimsonContainer,
                        shape = RoundedCornerShape(8.dp),
                        modifier = Modifier.border(
                            1.dp,
                            CinemaCrimsonBright.copy(alpha = 0.55f),
                            RoundedCornerShape(8.dp)
                        )
                    ) {
                        Text(
                            text = stringResource(R.string.download_queue_count_format, queuedCount),
                            style = MaterialTheme.typography.labelMedium,
                            fontFamily = JetBrainsMonoFamily,
                            fontWeight = FontWeight.Bold,
                            color = TextIvory,
                            modifier = Modifier
                                .padding(horizontal = 10.dp, vertical = 5.dp)
                                .testTag("download_queue_counter_badge")
                        )
                    }

                    if (isRecordingLive) {
                        Surface(
                            color = LivePulseRed.copy(alpha = 0.18f),
                            shape = RoundedCornerShape(8.dp),
                            modifier = Modifier.border(
                                1.dp,
                                LivePulseRed.copy(alpha = 0.7f),
                                RoundedCornerShape(8.dp)
                            )
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(5.dp),
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(7.dp)
                                        .clip(CircleShape)
                                        .background(LivePulseRed)
                                )
                                Text(
                                    text = "REC ${formatElapsedClock(recordingElapsedSeconds)}",
                                    style = MaterialTheme.typography.labelMedium,
                                    fontFamily = JetBrainsMonoFamily,
                                    fontWeight = FontWeight.Bold,
                                    color = LivePulseRed
                                )
                            }
                        }
                    }
                }

                if (hasRemovableFinished) {
                    TextButton(
                        onClick = onClearCompleted,
                        modifier = Modifier.testTag("clear_completed_downloads_button")
                    ) {
                        Text(
                            text = stringResource(R.string.download_clear_completed),
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold,
                            color = ChampagneGold
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(8.dp))
            HorizontalDivider(color = CharcoalBorder)

            if (items.isEmpty()) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 36.dp, horizontal = 16.dp)
                        .testTag("download_manager_empty_state")
                ) {
                    Icon(
                        imageVector = Icons.Default.Download,
                        contentDescription = null,
                        tint = TextMutedGray,
                        modifier = Modifier.size(38.dp)
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                    Text(
                        text = stringResource(R.string.download_empty_title),
                        style = MaterialTheme.typography.titleMedium,
                        fontFamily = OutfitFontFamily,
                        color = TextIvory,
                        fontWeight = FontWeight.Bold
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = stringResource(R.string.download_empty_subtitle),
                        style = MaterialTheme.typography.bodyMedium,
                        color = TextWarmGray
                    )
                }
            } else {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 160.dp, max = 420.dp)
                        .testTag("download_items_list"),
                    contentPadding = PaddingValues(vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    items(items, key = { it.id }) { item ->
                        DownloadItemCard(
                            item = item,
                            queuePosition = queuedPositions[item.id] ?: 0,
                            recordingElapsedSeconds = recordingElapsedSeconds,
                            onStopLiveRecording = onStopLiveRecording,
                            onCancelOrRemove = { onCancelOrRemove(item.id) },
                            onRetry = { onRetry(item.id) },
                            onPlayDownloaded = {
                                onPlayDownloaded(item)
                                onDismiss()
                            }
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(14.dp))
        }
    }
}

@Composable
private fun DownloadItemCard(
    item: DownloadItem,
    queuePosition: Int,
    recordingElapsedSeconds: Long,
    onStopLiveRecording: () -> Unit,
    onCancelOrRemove: () -> Unit,
    onRetry: () -> Unit,
    onPlayDownloaded: () -> Unit
) {
    val typeBadge = when (item.mediaType) {
        DownloadMediaType.MOVIE -> "FILM"
        DownloadMediaType.SERIES_EPISODE -> "SERIE"
        DownloadMediaType.LIVE_RECORDING -> "LIVE REC"
        DownloadMediaType.RADIO_RECORDING -> "RADIO REC"
    }

    val statusColor = when (item.status) {
        DownloadStatus.RECORDING -> LivePulseRed
        DownloadStatus.DOWNLOADING -> CinemaCrimsonBright
        DownloadStatus.QUEUED -> ChampagneGold
        DownloadStatus.COMPLETED -> EmeraldOnline
        DownloadStatus.FAILED -> LivePulseRed
        DownloadStatus.CANCELLED -> TextMutedGray
    }

    val statusLabel = when (item.status) {
        DownloadStatus.RECORDING -> "Aufnahme läuft • ${formatElapsedClock(recordingElapsedSeconds)}"
        DownloadStatus.DOWNLOADING -> if (item.progress >= 0f) {
            "Lädt • ${(item.progress * 100f).toInt().coerceIn(0, 100)}%"
        } else {
            "Lädt…"
        }
        DownloadStatus.QUEUED -> "Warteschlange #$queuePosition"
        DownloadStatus.COMPLETED -> "Abgeschlossen"
        DownloadStatus.FAILED -> "Fehlgeschlagen"
        DownloadStatus.CANCELLED -> "Abgebrochen"
    }

    Surface(
        color = CharcoalCard,
        shape = RoundedCornerShape(16.dp),
        modifier = Modifier
            .fillMaxWidth()
            .border(
                width = 1.dp,
                color = if (item.status == DownloadStatus.RECORDING || item.status == DownloadStatus.DOWNLOADING) {
                    statusColor.copy(alpha = 0.65f)
                } else {
                    CharcoalBorder
                },
                shape = RoundedCornerShape(16.dp)
            )
            .testTag("download_item_${item.id}")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Surface(
                        color = CharcoalElevated,
                        shape = RoundedCornerShape(6.dp)
                    ) {
                        Text(
                            text = typeBadge,
                            style = MaterialTheme.typography.labelSmall,
                            color = CinemaCrimsonBright,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                        )
                    }
                    Surface(
                        color = statusColor.copy(alpha = 0.16f),
                        shape = RoundedCornerShape(6.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                        ) {
                            if (item.status == DownloadStatus.RECORDING) {
                                Icon(
                                    imageVector = Icons.Default.FiberManualRecord,
                                    contentDescription = null,
                                    tint = LivePulseRed,
                                    modifier = Modifier.size(10.dp)
                                )
                            }
                            Text(
                                text = statusLabel,
                                style = MaterialTheme.typography.labelSmall,
                                color = statusColor,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }

                if (item.bytesDownloaded > 0L) {
                    val sizeText = if (item.totalBytes > 0L) {
                        "${formatBytes(item.bytesDownloaded)} / ${formatBytes(item.totalBytes)}"
                    } else {
                        formatBytes(item.bytesDownloaded)
                    }
                    Text(
                        text = sizeText,
                        style = MaterialTheme.typography.labelSmall,
                        fontFamily = JetBrainsMonoFamily,
                        color = TextWarmGray
                    )
                }
            }

            Column {
                Text(
                    text = item.title,
                    style = MaterialTheme.typography.titleSmall,
                    fontFamily = OutfitFontFamily,
                    fontWeight = FontWeight.Bold,
                    color = TextIvory,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (item.subtitle.isNotBlank()) {
                    Text(
                        text = item.subtitle,
                        style = MaterialTheme.typography.labelMedium,
                        color = TextWarmGray,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            if (item.status == DownloadStatus.DOWNLOADING) {
                if (item.progress >= 0f) {
                    LinearProgressIndicator(
                        progress = { item.progress.coerceIn(0f, 1f) },
                        color = CinemaCrimsonBright,
                        trackColor = CharcoalElevated,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(6.dp)
                            .clip(RoundedCornerShape(4.dp))
                    )
                } else {
                    LinearProgressIndicator(
                        color = CinemaCrimsonBright,
                        trackColor = CharcoalElevated,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(6.dp)
                            .clip(RoundedCornerShape(4.dp))
                    )
                }
            }

            if (!item.errorMessage.isNullOrBlank()) {
                Text(
                    text = item.errorMessage,
                    style = MaterialTheme.typography.labelSmall,
                    color = LivePulseRed,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                when (item.status) {
                    DownloadStatus.RECORDING -> {
                        Button(
                            onClick = onStopLiveRecording,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = LivePulseRed,
                                contentColor = Color.White
                            ),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(44.dp)
                                .testTag("stop_recording_button_${item.id}")
                        ) {
                            Icon(
                                imageVector = Icons.Default.Stop,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = stringResource(R.string.rec_stop),
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }

                    DownloadStatus.DOWNLOADING -> {
                        OutlinedButton(
                            onClick = onCancelOrRemove,
                            shape = RoundedCornerShape(12.dp),
                            border = BorderStroke(1.dp, LivePulseRed.copy(alpha = 0.65f)),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(44.dp)
                                .testTag("cancel_download_${item.id}")
                        ) {
                            Icon(
                                imageVector = Icons.Default.Close,
                                contentDescription = null,
                                tint = LivePulseRed,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = stringResource(R.string.download_cancel),
                                style = MaterialTheme.typography.labelMedium,
                                color = LivePulseRed,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }

                    DownloadStatus.QUEUED -> {
                        OutlinedButton(
                            onClick = onCancelOrRemove,
                            shape = RoundedCornerShape(12.dp),
                            border = BorderStroke(1.dp, CharcoalBorder),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(44.dp)
                                .testTag("remove_download_${item.id}")
                        ) {
                            Icon(
                                imageVector = Icons.Default.DeleteOutline,
                                contentDescription = null,
                                tint = TextWarmGray,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = stringResource(R.string.download_remove),
                                style = MaterialTheme.typography.labelMedium,
                                color = TextWarmGray,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }

                    DownloadStatus.COMPLETED -> {
                        Button(
                            onClick = onPlayDownloaded,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = CinemaCrimson,
                                contentColor = Color.White
                            ),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .weight(1f)
                                .height(44.dp)
                                .testTag("play_download_${item.id}")
                        ) {
                            Icon(
                                imageVector = Icons.Default.PlayArrow,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(
                                text = stringResource(R.string.download_play),
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1
                            )
                        }
                        OutlinedButton(
                            onClick = onCancelOrRemove,
                            shape = RoundedCornerShape(12.dp),
                            border = BorderStroke(1.dp, LivePulseRed.copy(alpha = 0.55f)),
                            modifier = Modifier
                                .height(44.dp)
                                .testTag("delete_download_${item.id}")
                        ) {
                            Icon(
                                imageVector = Icons.Default.DeleteOutline,
                                contentDescription = stringResource(R.string.download_delete),
                                tint = LivePulseRed,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(
                                text = stringResource(R.string.download_delete),
                                style = MaterialTheme.typography.labelMedium,
                                color = LivePulseRed,
                                maxLines = 1
                            )
                        }
                    }

                    DownloadStatus.FAILED, DownloadStatus.CANCELLED -> {
                        Button(
                            onClick = onRetry,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = CinemaCrimson,
                                contentColor = Color.White
                            ),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .weight(1f)
                                .height(44.dp)
                                .testTag("retry_download_${item.id}")
                        ) {
                            Icon(
                                imageVector = Icons.Default.Refresh,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(
                                text = stringResource(R.string.download_retry),
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1
                            )
                        }
                        OutlinedButton(
                            onClick = onCancelOrRemove,
                            shape = RoundedCornerShape(12.dp),
                            border = BorderStroke(1.dp, CharcoalBorder),
                            modifier = Modifier
                                .height(44.dp)
                                .testTag("remove_download_${item.id}")
                        ) {
                            Icon(
                                imageVector = Icons.Default.DeleteOutline,
                                contentDescription = stringResource(R.string.download_remove),
                                tint = TextWarmGray,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}

private fun formatBytes(bytes: Long): String {
    if (bytes <= 0L) return "0 MB"
    val mb = bytes / (1024.0 * 1024.0)
    return if (mb >= 1024.0) {
        String.format(Locale.GERMAN, "%.2f GB", mb / 1024.0)
    } else {
        String.format(Locale.GERMAN, "%.1f MB", mb)
    }
}

fun formatElapsedClock(seconds: Long): String {
    val safe = seconds.coerceAtLeast(0L)
    val mins = safe / 60L
    val secs = safe % 60L
    return String.format(Locale.US, "%02d:%02d", mins, secs)
}
