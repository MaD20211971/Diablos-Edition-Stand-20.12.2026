package com.example.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.ui.theme.CharcoalBorder
import com.example.ui.theme.CinemaCrimsonBright

/**
 * Adds a high-visibility D-pad / keyboard focus ring for Android TV and external keyboards
 * without disturbing touch interactions on smartphones.
 */
fun Modifier.dpadFocusHighlight(
    shape: Shape = RoundedCornerShape(16.dp),
    focusColor: Color = CinemaCrimsonBright,
    unfocusedBorderColor: Color = Color.Transparent,
    unfocusedBorderWidth: Dp = 0.dp,
    focusedBorderWidth: Dp = 2.dp
): Modifier = composed {
    var isFocused by remember { mutableStateOf(false) }
    val borderColor by animateColorAsState(
        targetValue = if (isFocused) focusColor else unfocusedBorderColor,
        animationSpec = tween(durationMillis = 120),
        label = "focus_border_color"
    )
    val borderWidth = if (isFocused) focusedBorderWidth else unfocusedBorderWidth
    val overlayColor = if (isFocused) focusColor.copy(alpha = 0.10f) else Color.Transparent

    this
        .onFocusChanged { focusState ->
            isFocused = focusState.isFocused
        }
        .then(
            if (borderWidth > 0.dp) {
                Modifier.border(borderWidth, borderColor, shape)
            } else {
                Modifier
            }
        )
        .background(overlayColor, shape)
}

@Composable
fun SectionTitleRow(
    title: String,
    countBadge: String? = null,
    accentColor: Color = CinemaCrimsonBright,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier.weight(1f)
        ) {
            Box(
                modifier = Modifier
                    .width(4.dp)
                    .height(18.dp)
                    .clip(RoundedCornerShape(4.dp))
                    .background(accentColor)
            )
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onBackground,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        if (!countBadge.isNullOrBlank()) {
            Surface(
                color = accentColor.copy(alpha = 0.15f),
                shape = RoundedCornerShape(20.dp),
                modifier = Modifier.border(
                    1.dp,
                    accentColor.copy(alpha = 0.38f),
                    RoundedCornerShape(20.dp)
                )
            ) {
                Text(
                    text = countBadge,
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Bold,
                    color = accentColor,
                    maxLines = 1,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 3.dp)
                )
            }
        }
    }
}

val SheetMaxContentWidth = 680.dp
val SubtleCardBorderColor = CharcoalBorder.copy(alpha = 0.72f)
