package com.example.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Replay
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.domain.model.VodWatchProgress
import com.example.ui.theme.ChampagneGold
import com.example.ui.theme.ChampagneGoldContainer
import com.example.ui.theme.CharcoalBorder
import com.example.ui.theme.CharcoalSurface
import com.example.ui.theme.CinemaCrimson
import com.example.ui.theme.CinemaCrimsonSoft
import com.example.ui.theme.TextIvory
import com.example.ui.theme.TextMutedGray
import com.example.ui.theme.TextWarmGray

private const val TV_DPAD_SEEK_STEP_MS = 15_000L
private const val TOUCH_KEY_SEEK_STEP_MS = 10_000L

/**
 * Interactive VOD timeline progress bar for Movies, Series, and Offline Downloads
 * in the main NexusPlayer (Fullscreen OSD & Docked Mini-Player).
 *
 * Features:
 * - Smooth seek-on-release scrubbing with live target time preview
 * - Buffered-ahead track indicator (`bufferedPositionMs`)
 * - Elapsed / Total / Remaining (`-MM:SS`) timestamp row
 * - Android TV D-Pad focusable scrubbing (15-second steps via Left/Right)
 */
@Composable
fun VodPlaybackSeekBar(
    currentPositionMs: Long,
    durationMs: Long,
    bufferedPositionMs: Long,
    isTvMode: Boolean,
    compact: Boolean = false,
    onScrubStateChanged: (Boolean) -> Unit = {},
    onSeekTo: (Long) -> Unit,
    modifier: Modifier = Modifier
) {
    var isScrubbing by remember { mutableStateOf(false) }
    var scrubTargetMs by remember { mutableLongStateOf(0L) }
    var isTrackFocused by remember { mutableStateOf(false) }

    DisposableEffect(Unit) {
        onDispose {
            if (isScrubbing) {
                onScrubStateChanged(false)
            }
        }
    }

    val safeDurationMs = durationMs.coerceAtLeast(0L)
    val hasValidDuration = safeDurationMs > 0L
    val clampedCurrentMs = if (hasValidDuration) {
        currentPositionMs.coerceIn(0L, safeDurationMs)
    } else {
        currentPositionMs.coerceAtLeast(0L)
    }
    val displayPosMs = if (isScrubbing && hasValidDuration) {
        scrubTargetMs.coerceIn(0L, safeDurationMs)
    } else {
        clampedCurrentMs
    }
    val progressFraction = if (hasValidDuration) {
        (displayPosMs.toFloat() / safeDurationMs.toFloat()).coerceIn(0f, 1f)
    } else {
        0f
    }
    val bufferedFraction = if (hasValidDuration) {
        (bufferedPositionMs.coerceIn(0L, safeDurationMs).toFloat() / safeDurationMs.toFloat())
            .coerceIn(progressFraction, 1f)
    } else {
        0f
    }
    val remainingMs = if (hasValidDuration) {
        (safeDurationMs - displayPosMs).coerceAtLeast(0L)
    } else {
        0L
    }
    val isNearEndHighlight = hasValidDuration && remainingMs in 1L..300_000L
    val seekBarContentDesc = stringResource(R.string.vod_seekbar_content_desc)
    val dpadStepMs = if (isTvMode) TV_DPAD_SEEK_STEP_MS else TOUCH_KEY_SEEK_STEP_MS

    Column(
        modifier = modifier
            .fillMaxWidth()
            .testTag(if (compact) "vod_seekbar_compact" else "vod_seekbar_fullscreen")
    ) {
        // Timestamps row: Elapsed  [◀ 15s ▶ when TV focused]  / Total (-Remaining)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = if (compact) 4.dp else 6.dp)
                .testTag("vod_seekbar_time_row"),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                if (isScrubbing) {
                    Surface(
                        color = ChampagneGoldContainer,
                        shape = RoundedCornerShape(6.dp),
                        modifier = Modifier.border(
                            width = 1.dp,
                            color = ChampagneGold,
                            shape = RoundedCornerShape(6.dp)
                        )
                    ) {
                        Text(
                            text = VodWatchProgress.formatPlaybackTime(displayPosMs),
                            style = if (compact) {
                                MaterialTheme.typography.labelSmall
                            } else {
                                MaterialTheme.typography.labelMedium
                            },
                            fontWeight = FontWeight.ExtraBold,
                            color = ChampagneGold,
                            maxLines = 1,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.dp)
                        )
                    }
                } else {
                    Text(
                        text = VodWatchProgress.formatPlaybackTime(displayPosMs),
                        style = if (compact) {
                            MaterialTheme.typography.labelSmall
                        } else {
                            MaterialTheme.typography.labelMedium
                        },
                        fontWeight = FontWeight.Bold,
                        color = ChampagneGold,
                        maxLines = 1
                    )
                }

                if (isTrackFocused && hasValidDuration) {
                    Surface(
                        color = CinemaCrimson.copy(alpha = 0.9f),
                        shape = RoundedCornerShape(5.dp)
                    ) {
                        Text(
                            text = stringResource(R.string.vod_dpad_scrub_hint),
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold,
                            color = TextIvory,
                            maxLines = 1,
                            modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp)
                        )
                    }
                }
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Text(
                    text = if (hasValidDuration) {
                        VodWatchProgress.formatPlaybackTime(safeDurationMs)
                    } else {
                        "--:--"
                    },
                    style = if (compact) {
                        MaterialTheme.typography.labelSmall
                    } else {
                        MaterialTheme.typography.labelMedium
                    },
                    fontWeight = FontWeight.Medium,
                    color = TextWarmGray,
                    maxLines = 1
                )

                if (hasValidDuration) {
                    Text(
                        text = "(-${VodWatchProgress.formatPlaybackTime(remainingMs)})",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = if (isNearEndHighlight) CinemaCrimsonSoft else TextMutedGray,
                        maxLines = 1
                    )
                }
            }
        }

        // Layered interactive track: custom background + buffered progress + M3 Slider
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(10.dp))
                .then(
                    if (isTrackFocused) {
                        Modifier
                            .background(ChampagneGold.copy(alpha = 0.12f))
                            .border(2.dp, ChampagneGold, RoundedCornerShape(10.dp))
                    } else {
                        Modifier
                    }
                )
                .onFocusChanged { focusState ->
                    isTrackFocused = focusState.isFocused || focusState.hasFocus
                }
                .onPreviewKeyEvent { event ->
                    if (!isTrackFocused || !hasValidDuration || event.type != KeyEventType.KeyDown) {
                        return@onPreviewKeyEvent false
                    }
                    when (event.key) {
                        Key.DirectionRight, Key.MediaFastForward -> {
                            val nextMs = (displayPosMs + dpadStepMs).coerceAtMost(safeDurationMs)
                            onSeekTo(nextMs)
                            true
                        }
                        Key.DirectionLeft, Key.MediaRewind -> {
                            val nextMs = (displayPosMs - dpadStepMs).coerceAtLeast(0L)
                            onSeekTo(nextMs)
                            true
                        }
                        else -> false
                    }
                }
                .focusable()
                .semantics { contentDescription = seekBarContentDesc }
        ) {
            // Background rail + buffered-ahead bar aligned with M3 Slider's inner track bounds
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 10.dp)
                    .height(if (compact) 4.dp else 5.dp)
                    .clip(RoundedCornerShape(50))
                    .background(CharcoalBorder.copy(alpha = 0.8f))
            ) {
                if (bufferedFraction > 0f) {
                    Box(
                        modifier = Modifier
                            .fillMaxHeight()
                            .fillMaxWidth(bufferedFraction)
                            .clip(RoundedCornerShape(50))
                            .background(TextIvory.copy(alpha = 0.36f))
                    )
                }
            }

            Slider(
                value = progressFraction,
                enabled = hasValidDuration,
                onValueChange = { frac ->
                    if (!hasValidDuration) return@Slider
                    if (!isScrubbing) {
                        isScrubbing = true
                        onScrubStateChanged(true)
                    }
                    scrubTargetMs = (frac.coerceIn(0f, 1f) * safeDurationMs).toLong()
                },
                onValueChangeFinished = {
                    if (isScrubbing) {
                        val target = scrubTargetMs.coerceIn(0L, safeDurationMs)
                        isScrubbing = false
                        onScrubStateChanged(false)
                        onSeekTo(target)
                    }
                },
                colors = SliderDefaults.colors(
                    thumbColor = if (isTrackFocused || isScrubbing) TextIvory else ChampagneGold,
                    activeTrackColor = ChampagneGold,
                    inactiveTrackColor = Color.Transparent,
                    disabledThumbColor = CharcoalBorder,
                    disabledActiveTrackColor = ChampagneGold.copy(alpha = 0.45f),
                    disabledInactiveTrackColor = Color.Transparent
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(if (compact) 32.dp else 40.dp)
                    .testTag("vod_seekbar_slider")
            )
        }
    }
}

/**
 * In-player "Weiterschauen" banner shown briefly when a movie or episode resumes
 * from a saved timestamp, offering a 1-tap/D-Pad "Von vorne" restart action.
 */
@Composable
fun VodResumeNoticeBanner(
    visible: Boolean,
    resumePositionMs: Long,
    compact: Boolean = false,
    onRestartFromBeginning: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    AnimatedVisibility(
        visible = visible && resumePositionMs >= VodWatchProgress.MIN_RESUME_POSITION_MS,
        enter = fadeIn(),
        exit = fadeOut(),
        modifier = modifier
    ) {
        Surface(
            color = CharcoalSurface.copy(alpha = 0.94f),
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier
                .border(1.dp, ChampagneGold.copy(alpha = 0.8f), RoundedCornerShape(12.dp))
                .testTag("player_resume_notice_banner")
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(if (compact) 6.dp else 10.dp),
                modifier = Modifier.padding(
                    start = if (compact) 10.dp else 12.dp,
                    end = if (compact) 4.dp else 6.dp,
                    top = if (compact) 4.dp else 6.dp,
                    bottom = if (compact) 4.dp else 6.dp
                )
            ) {
                Icon(
                    imageVector = Icons.Default.History,
                    contentDescription = null,
                    tint = ChampagneGold,
                    modifier = Modifier.size(if (compact) 16.dp else 18.dp)
                )

                Text(
                    text = stringResource(
                        R.string.vod_resumed_from_format,
                        VodWatchProgress.formatPlaybackTime(resumePositionMs)
                    ),
                    style = if (compact) {
                        MaterialTheme.typography.labelSmall
                    } else {
                        MaterialTheme.typography.labelMedium
                    },
                    fontWeight = FontWeight.Bold,
                    color = TextIvory,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false)
                )

                Surface(
                    color = CinemaCrimson,
                    shape = RoundedCornerShape(8.dp),
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .clickable(onClick = onRestartFromBeginning)
                        .testTag("player_resume_restart_button")
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(
                            horizontal = if (compact) 8.dp else 10.dp,
                            vertical = if (compact) 5.dp else 6.dp
                        )
                    ) {
                        Icon(
                            imageVector = Icons.Default.Replay,
                            contentDescription = null,
                            tint = TextIvory,
                            modifier = Modifier.size(14.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = stringResource(R.string.vod_restart_from_beginning),
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.ExtraBold,
                            color = TextIvory,
                            maxLines = 1
                        )
                    }
                }

                IconButton(
                    onClick = onDismiss,
                    modifier = Modifier
                        .size(if (compact) 36.dp else 40.dp)
                        .minimumInteractiveComponentSize()
                        .clip(CircleShape)
                        .testTag("player_resume_dismiss_button")
                ) {
                    Icon(
                        imageVector = Icons.Default.Close,
                        contentDescription = stringResource(R.string.vod_resume_dismiss_desc),
                        tint = TextWarmGray,
                        modifier = Modifier.size(16.dp)
                    )
                }
            }
        }
    }
}
