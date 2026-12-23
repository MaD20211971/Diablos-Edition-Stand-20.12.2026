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
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material.icons.outlined.DeveloperBoard
import androidx.compose.material.icons.outlined.Layers
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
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

private val DiablosCardBg = Color(0xFF141414)
private val DiablosSurfaceBg = Color(0xFF1E1E1E)
private val DiablosBorder = Color(0xFF3E3832)
private val DiablosRed = Color(0xFFD41122)
private val DiablosRedSoft = Color(0xFF2D1013)
private val DiablosYellow = Color(0xFFFFD000)
private val DiablosGreen = Color(0xFF2EE58D)
private val DiablosTextPrimary = Color(0xFFFFFFFF)
private val DiablosTextSecondary = Color(0xFFB5B0A8)

/**
 * Gemeinsame Einstellungs-Karte für Video-Decoding (Auto / Hardware / Software),
 * 1-Klick-Rückkehr zu Hardware-Decoding, TextureView-Kompatibilitätsmodus und
 * aktive Decoder-Diagnose – nutzbar in Haupt-App und IPTV-Suite.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun VideoDecoderSettingsCard(
    modifier: Modifier = Modifier,
    isEnglish: Boolean = false
) {
    val context = LocalContext.current
    LaunchedEffect(context) { VideoDecoderSupport.ensureInitialized(context) }

    val decoderMode by VideoDecoderSupport.decoderMode.collectAsStateWithLifecycle()
    val renderSurfaceMode by VideoDecoderSupport.renderSurfaceMode.collectAsStateWithLifecycle()
    val activeDecoder by VideoDecoderSupport.activeVideoDecoderName.collectAsStateWithLifecycle()
    val activeIsSw by VideoDecoderSupport.activeVideoDecoderIsSoftware.collectAsStateWithLifecycle()
    val autoFallback by VideoDecoderSupport.autoFallbackActiveInSession.collectAsStateWithLifecycle()
    val lastError by VideoDecoderSupport.lastDecoderError.collectAsStateWithLifecycle()

    val effectiveMode = VideoDecoderSupport.resolveEffectiveMode(decoderMode, autoFallback)
    val isEffectivelySw = effectiveMode == VideoDecoderMode.SOFTWARE
    val isSafeCpuCanvasActive = isEffectivelySw && renderSurfaceMode == VideoRenderSurfaceMode.CPU_CANVAS
    val envHint = remember { VideoDecoderSupport.detectEnvironmentHint() }
    val diagnosticLine = VideoDecoderSupport.formatDiagnosticLine(
        decoderName = activeDecoder,
        isSoftware = activeIsSw,
        effectiveMode = effectiveMode,
        surfaceMode = renderSurfaceMode
    )

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .testTag("settings_video_decoder_card"),
        shape = RoundedCornerShape(14.dp),
        color = DiablosCardBg,
        border = BorderStroke(
            width = 1.dp,
            color = if (isEffectivelySw) DiablosYellow.copy(alpha = 0.65f) else DiablosBorder
        )
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.Memory,
                    contentDescription = if (isEnglish) "Video Decoding" else "Video-Decoding",
                    tint = if (isEffectivelySw) DiablosYellow else DiablosRed,
                    modifier = Modifier.size(22.dp)
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = if (isEnglish) "Video Decoding & Graphics" else "Video-Decoding & Grafik-Kompatibilität",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = DiablosTextPrimary
                    )
                    Text(
                        text = if (isEnglish) {
                            "Switch to Software decoding on incompatible GPUs or Android-x86"
                        } else {
                            "Software-Decoding für inkompatible Grafikkarten & Android-x86 (z. B. RTX/nouveau)"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = DiablosTextSecondary
                    )
                }
                if (isEffectivelySw) {
                    Surface(
                        shape = RoundedCornerShape(6.dp),
                        color = DiablosYellow
                    ) {
                        Text(
                            text = "SW",
                            color = Color.Black,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.ExtraBold,
                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                        )
                    }
                }
            }

            // Mode selector: Auto / Hardware / Software
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                VideoDecoderMode.entries.forEach { mode ->
                    val selected = decoderMode == mode
                    val chipBg = when {
                        selected && mode == VideoDecoderMode.SOFTWARE -> DiablosYellow
                        selected -> DiablosRed
                        else -> DiablosSurfaceBg
                    }
                    val chipContent = when {
                        selected && mode == VideoDecoderMode.SOFTWARE -> Color.Black
                        selected -> Color.White
                        else -> DiablosTextPrimary
                    }
                    Surface(
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("settings_decoder_mode_${mode.storageKey}")
                            .clickable { VideoDecoderSupport.setDecoderMode(context, mode) },
                        shape = RoundedCornerShape(10.dp),
                        color = chipBg,
                        border = BorderStroke(
                            1.dp,
                            if (selected) chipBg else DiablosBorder
                        )
                    ) {
                        Text(
                            text = when (mode) {
                                VideoDecoderMode.AUTO -> if (isEnglish) "Auto (HW + Fallback)" else "Auto (HW + Fallback)"
                                VideoDecoderMode.HARDWARE -> if (isEnglish) "Hardware" else "Hardware"
                                VideoDecoderMode.SOFTWARE -> if (isEnglish) "Software" else "Software"
                            },
                            color = chipContent,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)
                        )
                    }
                }
            }

            Text(
                text = decoderMode.descriptionDe,
                style = MaterialTheme.typography.bodySmall,
                color = DiablosTextSecondary
            )

            // Prominent 1-click return button when Software mode (or auto-fallback) is active
            if (isEffectivelySw) {
                Button(
                    onClick = { VideoDecoderSupport.reenableHardwareDecoding(context) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("settings_reenable_hardware_button"),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = DiablosRed,
                        contentColor = Color.White
                    ),
                    shape = RoundedCornerShape(10.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Refresh,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = if (isEnglish) {
                            "Re-enable Hardware Decoding"
                        } else {
                            "Hardware-Decoding wieder aktivieren"
                        },
                        fontWeight = FontWeight.Bold
                    )
                }
            }

            // Prominent 1-click rescue button for Android-x86 / RTX 3080 black screens & TextureView crashes
            if (!isSafeCpuCanvasActive) {
                Button(
                    onClick = { VideoDecoderSupport.enableSafeCpuCanvasMode(context) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("settings_safe_cpu_canvas_button"),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = DiablosYellow,
                        contentColor = Color.Black
                    ),
                    shape = RoundedCornerShape(10.dp)
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Layers,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = if (isEnglish) {
                            "Safe Picture Mode (SW + CPU-Canvas)"
                        } else {
                            "Sicherer Bild-Modus (SW + CPU-Canvas)"
                        },
                        fontWeight = FontWeight.ExtraBold
                    )
                }
            }

            // 3-option Video Render Surface selector (SurfaceView / TextureView / CPU-Canvas)
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(10.dp),
                color = DiablosSurfaceBg,
                border = BorderStroke(1.dp, DiablosBorder.copy(alpha = 0.7f))
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Layers,
                            contentDescription = null,
                            tint = if (renderSurfaceMode == VideoRenderSurfaceMode.CPU_CANVAS) DiablosGreen else DiablosTextSecondary,
                            modifier = Modifier.size(20.dp)
                        )
                        Text(
                            text = if (isEnglish) "Video Output Surface" else "Video-Ausgabe",
                            color = DiablosTextPrimary,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        VideoRenderSurfaceMode.entries.forEach { mode ->
                            val selected = renderSurfaceMode == mode
                            val chipBg = when {
                                selected && mode == VideoRenderSurfaceMode.CPU_CANVAS -> DiablosGreen
                                selected && mode == VideoRenderSurfaceMode.TEXTURE_VIEW -> DiablosYellow
                                selected -> DiablosRed
                                else -> DiablosCardBg
                            }
                            val chipContent = when {
                                selected && mode != VideoRenderSurfaceMode.SURFACE_VIEW -> Color.Black
                                selected -> Color.White
                                else -> DiablosTextPrimary
                            }
                            Surface(
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .testTag("settings_render_surface_${mode.storageKey}")
                                    .clickable { VideoDecoderSupport.setRenderSurfaceMode(context, mode) },
                                shape = RoundedCornerShape(9.dp),
                                color = chipBg,
                                border = BorderStroke(
                                    1.dp,
                                    if (selected) chipBg else DiablosBorder
                                )
                            ) {
                                Text(
                                    text = mode.labelDe,
                                    color = chipContent,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp)
                                )
                            }
                        }
                    }
                    Text(
                        text = renderSurfaceMode.descriptionDe,
                        color = DiablosTextSecondary,
                        fontSize = 11.sp
                    )
                }
            }

            // Active decoder diagnostics line
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("settings_decoder_diagnostics"),
                shape = RoundedCornerShape(8.dp),
                color = Color(0xFF0E0E0E),
                border = BorderStroke(1.dp, DiablosBorder.copy(alpha = 0.6f))
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(10.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.DeveloperBoard,
                            contentDescription = null,
                            tint = if (activeIsSw) DiablosYellow else DiablosGreen,
                            modifier = Modifier.size(16.dp)
                        )
                        Text(
                            text = diagnosticLine,
                            color = if (activeIsSw) DiablosYellow else DiablosTextPrimary,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    if (autoFallback) {
                        Text(
                            text = "Hinweis: Auto-Modus ist in dieser Sitzung nach einem Decoder-Fehler auf Software gewechselt.",
                            color = DiablosYellow,
                            fontSize = 11.sp
                        )
                    }
                    if (!envHint.isNullOrBlank()) {
                        Text(
                            text = envHint,
                            color = DiablosTextSecondary,
                            fontSize = 11.sp
                        )
                    }
                    if (!lastError.isNullOrBlank()) {
                        Text(
                            text = "Letzter Decoder-Hinweis: $lastError",
                            color = Color(0xFFFF6B57),
                            fontSize = 11.sp,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }
    }
}

/**
 * Kompakter HW/SW-Schnellschalter + dezentes SW-Badge für Player-OSDs.
 */
@Composable
fun DecoderQuickToggleChip(
    modifier: Modifier = Modifier,
    testTag: String = "player_decoder_toggle_chip"
) {
    val context = LocalContext.current
    LaunchedEffect(context) { VideoDecoderSupport.ensureInitialized(context) }

    val configuredMode by VideoDecoderSupport.decoderMode.collectAsStateWithLifecycle()
    val autoFallback by VideoDecoderSupport.autoFallbackActiveInSession.collectAsStateWithLifecycle()
    val isSw = VideoDecoderSupport.resolveEffectiveMode(configuredMode, autoFallback) == VideoDecoderMode.SOFTWARE

    Surface(
        modifier = modifier
            .minimumInteractiveComponentSize()
            .testTag(testTag)
            .clickable {
                if (isSw) {
                    VideoDecoderSupport.reenableHardwareDecoding(context)
                } else {
                    VideoDecoderSupport.enableSoftwareDecoding(context)
                }
            },
        shape = RoundedCornerShape(8.dp),
        color = if (isSw) DiablosYellow else Color(0xCC1E1E1E),
        border = BorderStroke(
            width = 1.dp,
            color = if (isSw) DiablosYellow else DiablosBorder
        )
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Icon(
                imageVector = Icons.Default.Memory,
                contentDescription = if (isSw) "Hardware-Decoding wieder aktivieren" else "Software-Decoding aktivieren",
                tint = if (isSw) Color.Black else Color.White,
                modifier = Modifier.size(14.dp)
            )
            Text(
                text = if (isSw) "SW" else "HW",
                color = if (isSw) Color.Black else Color.White,
                fontSize = 11.sp,
                fontWeight = FontWeight.ExtraBold
            )
        }
    }
}

/**
 * Kleines Hinweis-Banner im Player bei Decoder-Fehlern oder aktivem Auto-Fallback
 * mit 1-Klick-Umschaltung auf Software- bzw. zurück auf Hardware-Decoding.
 */
@Composable
fun DecoderFallbackBanner(
    modifier: Modifier = Modifier,
    testTag: String = "player_decoder_fallback_banner"
) {
    val context = LocalContext.current
    LaunchedEffect(context) { VideoDecoderSupport.ensureInitialized(context) }

    val configuredMode by VideoDecoderSupport.decoderMode.collectAsStateWithLifecycle()
    val renderSurfaceMode by VideoDecoderSupport.renderSurfaceMode.collectAsStateWithLifecycle()
    val autoFallback by VideoDecoderSupport.autoFallbackActiveInSession.collectAsStateWithLifecycle()
    val lastError by VideoDecoderSupport.lastDecoderError.collectAsStateWithLifecycle()
    val isSw = VideoDecoderSupport.resolveEffectiveMode(configuredMode, autoFallback) == VideoDecoderMode.SOFTWARE
    val isCpuCanvas = renderSurfaceMode == VideoRenderSurfaceMode.CPU_CANVAS

    val shouldShow = !lastError.isNullOrBlank() || autoFallback
    if (!shouldShow) return

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 10.dp, vertical = 4.dp)
            .testTag(testTag),
        shape = RoundedCornerShape(10.dp),
        color = DiablosRedSoft.copy(alpha = 0.94f),
        border = BorderStroke(1.dp, DiablosYellow.copy(alpha = 0.7f))
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Icon(
                imageVector = Icons.Default.Warning,
                contentDescription = null,
                tint = DiablosYellow,
                modifier = Modifier.size(18.dp)
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = if (isSw && isCpuCanvas) {
                        "SW + CPU-Canvas aktiv"
                    } else if (isSw) {
                        "Software-Decoding aktiv"
                    } else {
                        "Decoder-Fehler erkannt"
                    },
                    color = Color.White,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (!lastError.isNullOrBlank()) {
                    Text(
                        text = lastError.orEmpty(),
                        color = DiablosTextSecondary,
                        fontSize = 10.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            if (!isCpuCanvas) {
                Surface(
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("player_decoder_banner_cpu_canvas_action")
                        .clickable { VideoDecoderSupport.enableSafeCpuCanvasMode(context) },
                    shape = RoundedCornerShape(8.dp),
                    color = DiablosGreen
                ) {
                    Text(
                        text = "CPU-Canvas",
                        color = Color.Black,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(horizontal = 9.dp, vertical = 6.dp)
                    )
                }
            }
            Surface(
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .testTag("player_decoder_banner_action")
                    .clickable {
                        if (isSw) {
                            VideoDecoderSupport.reenableHardwareDecoding(context)
                        } else {
                            VideoDecoderSupport.enableSoftwareDecoding(context)
                        }
                    },
                shape = RoundedCornerShape(8.dp),
                color = if (isSw) DiablosRed else DiablosYellow
            ) {
                Text(
                    text = if (isSw) "HW aktivieren" else "Zu SW wechseln",
                    color = if (isSw) Color.White else Color.Black,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                )
            }
        }
    }
}
