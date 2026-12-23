package com.example.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.domain.usecase.VerifyInstallationPinUseCase
import com.example.ui.theme.CharcoalBg
import com.example.ui.theme.CharcoalBorder
import com.example.ui.theme.CharcoalCard
import com.example.ui.theme.CharcoalElevated
import com.example.ui.theme.CharcoalSurface
import com.example.ui.theme.CinemaCrimson
import com.example.ui.theme.CinemaCrimsonBright
import com.example.ui.theme.CinemaCrimsonContainer
import com.example.ui.theme.LivePulseRed
import com.example.ui.theme.OutfitFontFamily
import com.example.ui.theme.TextIvory
import com.example.ui.theme.TextMutedGray
import com.example.ui.theme.TextWarmGray

@Composable
fun InstallationPinScreen(
    errorMessage: String?,
    onClearError: () -> Unit,
    onSubmitPin: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    var pinInput by rememberSaveable { mutableStateOf("") }
    var isPinVisible by rememberSaveable { mutableStateOf(false) }

    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .fillMaxSize()
            .background(
                Brush.radialGradient(
                    colors = listOf(
                        CinemaCrimsonContainer.copy(alpha = 0.45f),
                        CharcoalBg
                    ),
                    radius = 900f
                )
            )
            .windowInsetsPadding(WindowInsets.safeDrawing)
            .padding(20.dp)
            .testTag("installation_pin_screen")
    ) {
        Surface(
            color = CharcoalCard,
            shape = RoundedCornerShape(24.dp),
            modifier = Modifier
                .widthIn(max = 420.dp)
                .fillMaxWidth()
                .border(1.dp, CharcoalBorder, RoundedCornerShape(24.dp))
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(14.dp),
                modifier = Modifier.padding(24.dp)
            ) {
                Surface(
                    color = CinemaCrimson.copy(alpha = 0.16f),
                    shape = RoundedCornerShape(18.dp),
                    modifier = Modifier
                        .size(68.dp)
                        .border(1.dp, CinemaCrimsonBright.copy(alpha = 0.5f), RoundedCornerShape(18.dp))
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        androidx.compose.foundation.Image(
                            painter = androidx.compose.ui.res.painterResource(id = R.drawable.diablos_emblem_transparent),
                            contentDescription = stringResource(R.string.app_name),
                            contentScale = androidx.compose.ui.layout.ContentScale.Fit,
                            modifier = Modifier.size(54.dp)
                        )
                    }
                }

                Text(
                    text = stringResource(R.string.pin_lock_title),
                    style = MaterialTheme.typography.headlineSmall,
                    fontFamily = OutfitFontFamily,
                    fontWeight = FontWeight.Bold,
                    color = TextIvory,
                    textAlign = TextAlign.Center
                )

                Text(
                    text = stringResource(R.string.pin_lock_subtitle),
                    style = MaterialTheme.typography.bodyMedium,
                    color = TextWarmGray,
                    textAlign = TextAlign.Center
                )

                // 12-stelliges Pinfeld (visuelle Slot-Leiste ohne Hinweis auf die PIN-Länge)
                Row(
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 4.dp)
                        .testTag("pin_12_slot_indicator")
                ) {
                    repeat(VerifyInstallationPinUseCase.MAX_PIN_FIELD_LENGTH) { index ->
                        val filled = index < pinInput.length
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .weight(1f)
                                .height(28.dp)
                                .clip(RoundedCornerShape(7.dp))
                                .background(
                                    if (filled) CinemaCrimson.copy(alpha = 0.2f) else CharcoalSurface
                                )
                                .border(
                                    width = 1.dp,
                                    color = if (filled) CinemaCrimsonBright else CharcoalBorder,
                                    shape = RoundedCornerShape(7.dp)
                                )
                        ) {
                            if (filled) {
                                Text(
                                    text = if (isPinVisible) pinInput[index].toString() else "•",
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = TextIvory
                                )
                            }
                        }
                    }
                }

                OutlinedTextField(
                    value = pinInput,
                    onValueChange = { raw ->
                        val digitsOnly = raw.filter(Char::isDigit)
                            .take(VerifyInstallationPinUseCase.MAX_PIN_FIELD_LENGTH)
                        pinInput = digitsOnly
                        if (errorMessage != null) {
                            onClearError()
                        }
                    },
                    label = {
                        Text(
                            text = stringResource(R.string.pin_lock_field_label),
                            color = TextMutedGray
                        )
                    },
                    singleLine = true,
                    isError = errorMessage != null,
                    visualTransformation = if (isPinVisible) {
                        VisualTransformation.None
                    } else {
                        PasswordVisualTransformation()
                    },
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.NumberPassword,
                        imeAction = ImeAction.Done
                    ),
                    keyboardActions = KeyboardActions(
                        onDone = {
                            if (pinInput.isNotEmpty()) {
                                onSubmitPin(pinInput)
                            }
                        }
                    ),
                    trailingIcon = {
                        IconButton(onClick = { isPinVisible = !isPinVisible }) {
                            Icon(
                                imageVector = if (isPinVisible) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                                contentDescription = stringResource(R.string.pin_lock_toggle_visibility),
                                tint = TextWarmGray
                            )
                        }
                    },
                    supportingText = {
                        Text(
                            text = errorMessage ?: "${pinInput.length} / ${VerifyInstallationPinUseCase.MAX_PIN_FIELD_LENGTH}",
                            color = if (errorMessage != null) LivePulseRed else TextMutedGray,
                            style = MaterialTheme.typography.labelSmall
                        )
                    },
                    shape = RoundedCornerShape(14.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedContainerColor = CharcoalSurface,
                        unfocusedContainerColor = CharcoalSurface,
                        focusedBorderColor = CinemaCrimsonBright,
                        unfocusedBorderColor = CharcoalBorder,
                        errorBorderColor = LivePulseRed,
                        focusedTextColor = TextIvory,
                        unfocusedTextColor = TextIvory,
                        cursorColor = CinemaCrimsonBright
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("installation_pin_input")
                )

                Spacer(modifier = Modifier.height(2.dp))

                Button(
                    onClick = { onSubmitPin(pinInput) },
                    enabled = pinInput.isNotEmpty(),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = CinemaCrimson,
                        contentColor = Color.White,
                        disabledContainerColor = CharcoalElevated,
                        disabledContentColor = TextMutedGray
                    ),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(50.dp)
                        .dpadFocusHighlight(RoundedCornerShape(14.dp), Color.White)
                        .testTag("installation_pin_submit_button")
                ) {
                    Text(
                        text = stringResource(R.string.pin_lock_submit),
                        style = MaterialTheme.typography.labelLarge,
                        fontFamily = OutfitFontFamily,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }
    }
}
