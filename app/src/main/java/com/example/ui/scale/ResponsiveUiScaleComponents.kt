package com.example.ui.scale

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AspectRatio
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle

val LocalResponsiveUiSpec = compositionLocalOf {
    computeResponsiveUiSpec(widthDp = 412f, heightDp = 915f, isTvDevice = false, mode = UiScaleMode.AUTO)
}

/**
 * Stellt allen untergeordneten Screens ein konsistentes [ResponsiveUiSpec] sowie eine
 * sanft angepasste `fontScale` fuer grosse Displays / 4K bereit.
 * Smartphones bleiben bei `AUTO` / `NORMAL` exakt auf 1.0x.
 */
@Composable
fun ProvideResponsiveUiScale(
    isTvDevice: Boolean,
    modifier: Modifier = Modifier,
    content: @Composable (ResponsiveUiSpec) -> Unit
) {
    val context = LocalContext.current
    LaunchedEffect(context) { UiScaleSettings.ensureInitialized(context) }
    val scaleMode by UiScaleSettings.scaleMode.collectAsStateWithLifecycle()
    val baseDensity = LocalDensity.current

    BoxWithConstraints(modifier = modifier.fillMaxSize()) {
        val spec = remember(maxWidth, maxHeight, isTvDevice, scaleMode) {
            computeResponsiveUiSpec(
                widthDp = maxWidth.value,
                heightDp = maxHeight.value,
                isTvDevice = isTvDevice,
                mode = scaleMode
            )
        }
        val scaledDensity = remember(baseDensity, spec.fontScaleMultiplier) {
            Density(
                density = baseDensity.density,
                fontScale = (baseDensity.fontScale * spec.fontScaleMultiplier).coerceIn(0.85f, 1.55f)
            )
        }
        CompositionLocalProvider(
            LocalResponsiveUiSpec provides spec,
            LocalDensity provides scaledDensity
        ) {
            content(spec)
        }
    }
}

/**
 * Einstellungs-Karte fuer die globale Bildschirmgroessen-Anpassung (Auto / Normal / Gross / Extra Gross).
 * Nutzbar in Haupt-App, IPTV-Suite und Android TV Light.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun UiScaleSettingsCard(
    modifier: Modifier = Modifier,
    isEnglish: Boolean = false
) {
    val context = LocalContext.current
    LaunchedEffect(context) { UiScaleSettings.ensureInitialized(context) }
    val currentMode by UiScaleSettings.scaleMode.collectAsStateWithLifecycle()
    val activeSpec = LocalResponsiveUiSpec.current

    val cardBg = Color(0xFF141414)
    val surfaceBg = Color(0xFF1E1E1E)
    val border = Color(0xFF3E3832)
    val accentRed = Color(0xFFD41122)
    val accentYellow = Color(0xFFFFD000)
    val textPrimary = Color(0xFFFFFFFF)
    val textSecondary = Color(0xFFB5B0A8)

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .testTag("settings_ui_scale_card"),
        shape = RoundedCornerShape(14.dp),
        color = cardBg,
        border = BorderStroke(1.dp, border)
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
                    imageVector = Icons.Default.AspectRatio,
                    contentDescription = if (isEnglish) "Display Scaling" else "Bildschirm-Anpassung",
                    tint = accentYellow,
                    modifier = Modifier.size(22.dp)
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = if (isEnglish) "Display & 4K Scaling" else "Bildschirm- & 4K-Anpassung",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = textPrimary
                    )
                    Text(
                        text = if (isEnglish) {
                            "Optimizes text, navigation rail and EPG readability across phones, tablets & 4K TVs"
                        } else {
                            "Optimiert Schrift, Seitenleiste und EPG fuer Handy, Tablet & 4K-Fernseher"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = textSecondary
                    )
                }
                Surface(
                    shape = RoundedCornerShape(6.dp),
                    color = accentRed
                ) {
                    Text(
                        text = "${(activeSpec.fontScaleMultiplier * 100).toInt()}%",
                        color = Color.White,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.ExtraBold,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                    )
                }
            }

            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                UiScaleMode.entries.forEach { mode ->
                    val selected = currentMode == mode
                    val bg = if (selected) accentYellow else surfaceBg
                    val fg = if (selected) Color.Black else textPrimary
                    Surface(
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("settings_ui_scale_${mode.storageKey}")
                            .clickable { UiScaleSettings.setScaleMode(context, mode) },
                        shape = RoundedCornerShape(10.dp),
                        color = bg,
                        border = BorderStroke(1.dp, if (selected) accentYellow else border)
                    ) {
                        Text(
                            text = when (mode) {
                                UiScaleMode.AUTO -> if (isEnglish) "Auto" else "Auto"
                                UiScaleMode.NORMAL -> if (isEnglish) "Normal" else "Normal"
                                UiScaleMode.LARGE -> if (isEnglish) "Large" else "Gross"
                                UiScaleMode.EXTRA_LARGE -> if (isEnglish) "Extra Large" else "Extra Gross"
                            },
                            color = fg,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)
                        )
                    }
                }
            }

            Text(
                text = currentMode.descriptionDe,
                style = MaterialTheme.typography.bodySmall,
                color = textSecondary
            )
        }
    }
}
