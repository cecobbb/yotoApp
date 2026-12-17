package com.yotomaker.app.ui.create

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Radio
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.yotomaker.app.radio.RadioPresets
import com.yotomaker.app.radio.RadioStreamValidator

/**
 * Modal sheet for selecting a curated children's radio preset (*Briefley Radio*, or
 * experimental *Детското.БНР* when enabled in Settings) or entering a custom direct stream URL.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RadioPickerSheet(
    experimentalHttpEnabled: Boolean,
    radioValidator: RadioStreamValidator,
    onSelectRadio: (title: String, url: String, format: String) -> Unit,
    onOpenSettings: () -> Unit,
    onDismiss: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var customTitle by remember { mutableStateOf("") }
    var customUrl by remember { mutableStateOf("") }
    var validationError by remember { mutableStateOf<String?>(null) }

    val visiblePresets = RadioPresets.ALL.filter { !it.isExperimentalHttp || experimentalHttpEnabled }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = "Детска онлайн радио карта",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.SemiBold,
            )

            Text(
                text = "Радио картата съдържа 1 жив поток (изисква Wi-Fi на Yoto плеъра) и не се смесва с офлайн приказки.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            visiblePresets.forEach { preset ->
                Card(
                    colors = CardDefaults.cardColors(
                        containerColor = if (preset.isExperimentalHttp) {
                            MaterialTheme.colorScheme.tertiaryContainer
                        } else {
                            MaterialTheme.colorScheme.secondaryContainer
                        },
                    ),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Icon(imageVector = Icons.Filled.Radio, contentDescription = null)
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            Text(
                                text = preset.title,
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                            )
                            Text(
                                text = preset.subtitle,
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                        Button(
                            onClick = {
                                onSelectRadio(preset.title, preset.streamUrl, preset.format)
                                onDismiss()
                            },
                        ) {
                            Text("Избери")
                        }
                    }
                }
            }

            if (!experimentalHttpEnabled) {
                OutlinedButton(
                    onClick = {
                        onDismiss()
                        onOpenSettings()
                    },
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text("Включи Детското.БНР (експериментален HTTP) в Настройки")
                }
            }

            HorizontalDivider()

            Text(
                text = "Собствен директен поток",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
            )

            OutlinedTextField(
                value = customTitle,
                onValueChange = { customTitle = it },
                label = { Text("Име на станцията") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )

            OutlinedTextField(
                value = customUrl,
                onValueChange = {
                    customUrl = it
                    validationError = null
                },
                label = { Text("Директен MP3/AAC URL (https://...)") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )

            validationError?.let { err ->
                Text(
                    text = err,
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodySmall,
                )
            }

            Button(
                onClick = {
                    radioValidator.validateCustomStreamUrl(customUrl, experimentalHttpEnabled).fold(
                        onSuccess = { validUrl ->
                            val format = radioValidator.inferFormat(validUrl)
                            val title = customTitle.trim().ifEmpty { "Мое радио" }
                            onSelectRadio(title, validUrl, format)
                            onDismiss()
                        },
                        onFailure = { err ->
                            validationError = err.message ?: "Невалиден поток."
                        },
                    )
                },
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text("Добави собствен поток")
            }

            Spacer(modifier = Modifier.height(16.dp))
        }
    }
}
