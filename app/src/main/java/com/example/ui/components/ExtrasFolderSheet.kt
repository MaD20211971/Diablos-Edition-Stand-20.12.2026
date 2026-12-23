package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.LightMode
import androidx.compose.material.icons.filled.LiveTv
import androidx.compose.material.icons.filled.Radio
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.ui.theme.ChampagneGold
import com.example.ui.theme.CharcoalBorder
import com.example.ui.theme.CharcoalCard
import com.example.ui.theme.CharcoalElevated
import com.example.ui.theme.CharcoalSurface
import com.example.ui.theme.CinemaCrimson
import com.example.ui.theme.CinemaCrimsonBright
import com.example.ui.theme.EmeraldOnline
import com.example.ui.theme.OutfitFontFamily
import com.example.ui.theme.TextIvory
import com.example.ui.theme.TextWarmGray

private data class ExtrasFolderEntry(
    val id: String,
    val title: String,
    val subtitle: String,
    val icon: ImageVector,
    val accentColor: Color,
    val isSelected: Boolean = false,
    val statusBadge: String? = null,
    val statusBadgeColor: Color = EmeraldOnline,
    val testTag: String,
    val onClick: () -> Unit
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ExtrasFolderSheet(
    isRadioSelected: Boolean,
    isRadioStreamPlaying: Boolean,
    onOpenIptv: () -> Unit,
    onOpenRadio: () -> Unit,
    onOpenTvLight: () -> Unit,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    val radioBadge = when {
        isRadioStreamPlaying -> stringResource(R.string.extras_badge_live)
        isRadioSelected -> stringResource(R.string.extras_badge_active)
        else -> null
    }
    val radioBadgeColor = if (isRadioStreamPlaying) EmeraldOnline else CinemaCrimsonBright

    // Modular entry list — new extra features can be appended directly here.
    val entries = listOf(
        ExtrasFolderEntry(
            id = "iptv",
            title = stringResource(R.string.nav_iptv),
            subtitle = stringResource(R.string.extras_iptv_subtitle),
            icon = Icons.Filled.LiveTv,
            accentColor = CinemaCrimsonBright,
            testTag = "nav_tab_iptv",
            onClick = {
                onDismiss()
                onOpenIptv()
            }
        ),
        ExtrasFolderEntry(
            id = "radio",
            title = stringResource(R.string.nav_radio),
            subtitle = stringResource(R.string.extras_radio_subtitle),
            icon = Icons.Filled.Radio,
            accentColor = CinemaCrimsonBright,
            isSelected = isRadioSelected,
            statusBadge = radioBadge,
            statusBadgeColor = radioBadgeColor,
            testTag = "nav_tab_radio",
            onClick = {
                onDismiss()
                onOpenRadio()
            }
        ),
        ExtrasFolderEntry(
            id = "tv_light",
            title = stringResource(R.string.nav_tv_light),
            subtitle = stringResource(R.string.extras_tv_light_subtitle),
            icon = Icons.Filled.LightMode,
            accentColor = ChampagneGold,
            testTag = "nav_tab_tv_light",
            onClick = {
                onDismiss()
                onOpenTvLight()
            }
        )
    )

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = CharcoalSurface,
        contentColor = TextIvory,
        shape = RoundedCornerShape(topStart = 26.dp, topEnd = 26.dp),
        dragHandle = {
            BottomSheetDefaults.DragHandle(color = CharcoalBorder)
        },
        modifier = Modifier.testTag("extras_folder_sheet")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 16.dp)
                .padding(bottom = 18.dp)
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
                        color = CinemaCrimson.copy(alpha = 0.20f),
                        shape = RoundedCornerShape(14.dp),
                        border = BorderStroke(1.dp, CinemaCrimsonBright.copy(alpha = 0.48f)),
                        modifier = Modifier.size(44.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            androidx.compose.foundation.Image(
                                painter = androidx.compose.ui.res.painterResource(id = R.drawable.diablos_emblem_transparent),
                                contentDescription = stringResource(R.string.app_name),
                                contentScale = androidx.compose.ui.layout.ContentScale.Fit,
                                modifier = Modifier.size(36.dp)
                            )
                        }
                    }

                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = stringResource(R.string.extras_folder_title),
                            style = MaterialTheme.typography.titleMedium.copy(
                                fontFamily = OutfitFontFamily,
                                fontWeight = FontWeight.Bold
                            ),
                            color = TextIvory,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = stringResource(R.string.extras_folder_subtitle),
                            style = MaterialTheme.typography.bodySmall,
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
                        .testTag("extras_sheet_close_button")
                ) {
                    Icon(
                        imageVector = Icons.Filled.Close,
                        contentDescription = stringResource(R.string.close_sheet),
                        tint = TextWarmGray
                    )
                }
            }

            Spacer(modifier = Modifier.height(12.dp))
            HorizontalDivider(color = CharcoalBorder.copy(alpha = 0.6f))
            Spacer(modifier = Modifier.height(14.dp))

            Column(
                verticalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                entries.forEach { entry ->
                    ExtrasFolderTile(entry = entry)
                }
            }
        }
    }
}

@Composable
private fun ExtrasFolderTile(entry: ExtrasFolderEntry) {
    val cardShape = RoundedCornerShape(18.dp)
    val borderColor = if (entry.isSelected) {
        entry.accentColor.copy(alpha = 0.85f)
    } else {
        CharcoalBorder.copy(alpha = 0.75f)
    }
    val containerColor = if (entry.isSelected) {
        entry.accentColor.copy(alpha = 0.14f)
    } else {
        CharcoalCard
    }

    Surface(
        color = containerColor,
        contentColor = TextIvory,
        shape = cardShape,
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 68.dp)
            .clip(cardShape)
            .dpadFocusHighlight(
                shape = cardShape,
                focusColor = Color.White,
                unfocusedBorderColor = borderColor,
                unfocusedBorderWidth = if (entry.isSelected) 1.5.dp else 1.dp
            )
            .clickable(onClick = entry.onClick)
            .testTag(entry.testTag)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(44.dp)
                    .clip(RoundedCornerShape(13.dp))
                    .background(entry.accentColor.copy(alpha = 0.18f))
                    .border(
                        width = 1.dp,
                        color = entry.accentColor.copy(alpha = 0.55f),
                        shape = RoundedCornerShape(13.dp)
                    )
            ) {
                Icon(
                    imageVector = entry.icon,
                    contentDescription = entry.title,
                    tint = entry.accentColor,
                    modifier = Modifier.size(22.dp)
                )
            }

            Column(modifier = Modifier.weight(1f)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = entry.title,
                        style = MaterialTheme.typography.titleSmall.copy(
                            fontFamily = OutfitFontFamily,
                            fontWeight = FontWeight.Bold
                        ),
                        color = TextIvory,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (entry.statusBadge != null) {
                        Surface(
                            color = entry.statusBadgeColor.copy(alpha = 0.20f),
                            shape = RoundedCornerShape(8.dp),
                            border = BorderStroke(1.dp, entry.statusBadgeColor.copy(alpha = 0.65f))
                        ) {
                            Text(
                                text = entry.statusBadge,
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                color = entry.statusBadgeColor,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                            )
                        }
                    }
                }
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = entry.subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = TextWarmGray,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(32.dp)
                    .clip(CircleShape)
                    .background(CharcoalElevated)
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                    contentDescription = null,
                    tint = TextWarmGray,
                    modifier = Modifier.size(20.dp)
                )
            }
        }
    }
}
