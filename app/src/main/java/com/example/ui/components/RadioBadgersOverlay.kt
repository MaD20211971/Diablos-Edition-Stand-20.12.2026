package com.example.ui.components

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.ui.theme.CinemaCrimson
import com.example.ui.theme.CinemaCrimsonBright
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

private const val BADGERS_LOGO_ASPECT_RATIO = 1f

/**
 * Sanft schwebendes, transparent freigestelltes Diablos-Emblem für den Radio-Player.
 *
 * - Passt seine Größe automatisch an den verfügbaren Player-Bereich an (angedockt & Vollbild).
 * - Gleitet langsam in 2D über Senderlogo/Anzeige und prallt weich an allen vier Rändern ab.
 * - Gekoppelt an [isPlaying]: pausiert sanft an Ort und Stelle bei Pause und spart Ressourcen.
 * - Verbraucht weder Touch- noch D-Pad-Events, sodass Bedien-Overlays uneingeschränkt erreichbar bleiben.
 */
@Composable
fun RadioBadgersOverlay(
    isPlaying: Boolean,
    compact: Boolean,
    modifier: Modifier = Modifier
) {
    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .clipToBounds()
    ) {
        val density = LocalDensity.current
        val containerWidthPx = with(density) { maxWidth.toPx() }
        val containerHeightPx = with(density) { maxHeight.toPx() }

        val logoHeightDp = if (compact) {
            (maxHeight * 0.42f).coerceIn(54.dp, 92.dp)
        } else {
            val minSide = if (maxWidth < maxHeight) maxWidth else maxHeight
            (minSide * 0.28f).coerceIn(96.dp, 168.dp)
        }
        val logoWidthDp = logoHeightDp * BADGERS_LOGO_ASPECT_RATIO
        val edgePaddingDp = if (compact) 6.dp else 14.dp

        val logoWidthPx = with(density) { logoWidthDp.toPx() }
        val logoHeightPx = with(density) { logoHeightDp.toPx() }
        val edgePaddingPx = with(density) { edgePaddingDp.toPx() }

        val minX = edgePaddingPx
        val minY = edgePaddingPx
        val maxX = (containerWidthPx - logoWidthPx - edgePaddingPx).coerceAtLeast(minX)
        val maxY = (containerHeightPx - logoHeightPx - edgePaddingPx).coerceAtLeast(minY)

        val speedXPxPerSec = with(density) { (if (compact) 26.dp else 34.dp).toPx() }
        val speedYPxPerSec = with(density) { (if (compact) 18.dp else 23.dp).toPx() }

        var posX by remember { mutableFloatStateOf(-1f) }
        var posY by remember { mutableFloatStateOf(-1f) }
        var dirX by remember { mutableFloatStateOf(1f) }
        var dirY by remember { mutableFloatStateOf(1f) }

        // Startposition initialisieren oder bei Größenwechsel sauber im neuen Rahmen halten
        LaunchedEffect(minX, maxX, minY, maxY) {
            if (posX < 0f || posY < 0f) {
                posX = (minX + (maxX - minX) * 0.14f).coerceIn(minX, maxX)
                posY = (minY + (maxY - minY) * 0.22f).coerceIn(minY, maxY)
            } else {
                posX = posX.coerceIn(minX, maxX)
                posY = posY.coerceIn(minY, maxY)
            }
        }

        // 2D-Abprall-Animation (nur aktiv solange Radio spielt)
        LaunchedEffect(isPlaying, minX, maxX, minY, maxY, speedXPxPerSec, speedYPxPerSec) {
            if (!isPlaying) return@LaunchedEffect
            val canMoveX = maxX > minX + 1f
            val canMoveY = maxY > minY + 1f
            if (!canMoveX && !canMoveY) return@LaunchedEffect

            var lastFrameNanos = 0L
            while (true) {
                withFrameNanos { frameNanos ->
                    if (lastFrameNanos != 0L) {
                        val dtSec = ((frameNanos - lastFrameNanos) / 1_000_000_000f)
                            .coerceIn(0f, 0.05f)
                        if (canMoveX) {
                            var nextX = posX + dirX * speedXPxPerSec * dtSec
                            if (nextX <= minX) {
                                nextX = minX
                                dirX = abs(dirX)
                            } else if (nextX >= maxX) {
                                nextX = maxX
                                dirX = -abs(dirX)
                            }
                            posX = nextX
                        }
                        if (canMoveY) {
                            var nextY = posY + dirY * speedYPxPerSec * dtSec
                            if (nextY <= minY) {
                                nextY = minY
                                dirY = abs(dirY)
                            } else if (nextY >= maxY) {
                                nextY = maxY
                                dirY = -abs(dirY)
                            }
                            posY = nextY
                        }
                    }
                    lastFrameNanos = frameNanos
                }
            }
        }

        Box(
            modifier = Modifier
                .size(width = logoWidthDp, height = logoHeightDp)
                .graphicsLayer {
                    translationX = if (posX < 0f) minX else posX.coerceIn(minX, maxX)
                    translationY = if (posY < 0f) minY else posY.coerceIn(minY, maxY)
                    alpha = if (compact) 0.84f else 0.88f
                }
                .drawBehind {
                    val radius = min(size.width, size.height) * 0.72f
                    drawCircle(
                        brush = Brush.radialGradient(
                            colors = listOf(
                                CinemaCrimson.copy(alpha = if (compact) 0.24f else 0.30f),
                                CinemaCrimsonBright.copy(alpha = if (compact) 0.08f else 0.10f),
                                Color.Transparent
                            ),
                            center = Offset(size.width / 2f, size.height / 2f),
                            radius = radius
                        ),
                        radius = radius,
                        center = Offset(size.width / 2f, size.height / 2f)
                    )
                }
                .testTag("radio_badgers_floating_logo")
        ) {
            Image(
                painter = painterResource(id = R.drawable.radio_badgers_logo),
                contentDescription = null,
                contentScale = ContentScale.Fit,
                modifier = Modifier.fillMaxSize()
            )
        }
    }
}

/**
 * Minimaler, kaum wahrnehmbarer OLED-/TV-Einbrennschutz-Drift für den zentralen Radio-Infoblock
 * im Vollbildmodus. Pausiert automatisch, sobald die Wiedergabe angehalten wird, und liefert
 * eine Provider-Funktion für direkte Auswertung in `Modifier.graphicsLayer` ohne Rekomposition.
 */
@Composable
internal fun rememberOledRadioDriftProvider(
    enabled: Boolean,
    isPlaying: Boolean
): () -> Offset {
    val density = LocalDensity.current
    val amplitudeXPx = with(density) { 10.dp.toPx() }
    val amplitudeYPx = with(density) { 7.dp.toPx() }
    val phaseSecondsState = remember { mutableFloatStateOf(0f) }

    LaunchedEffect(enabled, isPlaying) {
        if (!enabled || !isPlaying) return@LaunchedEffect
        var lastNanos = 0L
        while (true) {
            withFrameNanos { now ->
                if (lastNanos != 0L) {
                    val dt = ((now - lastNanos) / 1_000_000_000f).coerceIn(0f, 0.05f)
                    phaseSecondsState.floatValue += dt
                }
                lastNanos = now
            }
        }
    }

    return remember(enabled, amplitudeXPx, amplitudeYPx) {
        {
            if (!enabled) {
                Offset.Zero
            } else {
                val phase = phaseSecondsState.floatValue
                val dx = sin(phase * (2f * Math.PI.toFloat() / 48f)) * amplitudeXPx
                val dy = cos(phase * (2f * Math.PI.toFloat() / 63f)) * amplitudeYPx
                Offset(dx, dy)
            }
        }
    }
}
