package com.yotomaker.app.ui.clone

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Nfc
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

/**
 * 2-step Yoto card clone wizard screen (`Копирай`).
 */
@Composable
fun CloneScreen(
    viewModel: CloneViewModel,
    modifier: Modifier = Modifier,
) {
    val uiState by viewModel.uiState.collectAsState()
    var titleInput by rememberSaveable(uiState.sourceTagUid, uiState.prefillTitle) {
        mutableStateOf(uiState.prefillTitle.orEmpty())
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Text(
            text = "Копиране на Yoto карта",
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.SemiBold,
        )

        StepHeader(step = uiState.step)

        if (uiState.isBusy) {
            BusyCard(
                message = if (uiState.yotoUri == null) {
                    "Четене на оригиналната карта..."
                } else {
                    "Запис и проверка на 48-байтовата памет..."
                },
            )
        }

        when (uiState.step) {
            CloneStep.WAIT_SOURCE -> {
                WaitSourceCard(prefillTitle = uiState.prefillTitle)
            }

            CloneStep.READY_TO_WRITE -> {
                SourceSummaryCard(uiState = uiState)
                SaveToVaultCard(
                    titleInput = titleInput,
                    onTitleChange = { titleInput = it },
                    savedToVault = uiState.savedToVault,
                    isSavingToVault = uiState.isSavingToVault,
                    statusMessage = uiState.statusMessage,
                    onSaveClick = { viewModel.saveSourceToVault(titleInput) },
                )
                WaitBlankTargetCard(onReset = viewModel::reset)
            }

            CloneStep.ERROR -> {
                if (uiState.yotoUri != null) {
                    SourceSummaryCard(uiState = uiState)
                }
                CloneErrorCard(
                    message = uiState.errorMessage ?: "Възникна грешка при NFC операцията.",
                    isBridgeProtectionBlocked = uiState.isBridgeProtectionBlocked,
                    hasScannedSource = uiState.yotoUri != null,
                    onRetry = viewModel::retryAfterError,
                    onReset = viewModel::reset,
                )
            }

            CloneStep.WRITE_SUCCESS -> {
                WriteSuccessCard(uiState = uiState)
                if (!uiState.wifiQuirkReminder.isNullOrBlank()) {
                    WifiQuirkReminderCard(reminder = uiState.wifiQuirkReminder!!)
                }
                if (!uiState.savedToVault) {
                    SaveToVaultCard(
                        titleInput = titleInput,
                        onTitleChange = { titleInput = it },
                        savedToVault = false,
                        isSavingToVault = uiState.isSavingToVault,
                        statusMessage = uiState.statusMessage,
                        onSaveClick = { viewModel.saveSourceToVault(titleInput) },
                    )
                } else if (!uiState.statusMessage.isNullOrBlank()) {
                    Text(
                        text = uiState.statusMessage!!,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.secondary,
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    FilledTonalButton(
                        onClick = viewModel::writeAnotherCopy,
                        modifier = Modifier.weight(1f),
                    ) {
                        Text("Още едно копие")
                    }
                    Button(
                        onClick = viewModel::reset,
                        modifier = Modifier.weight(1f),
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Refresh,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Ново копиране")
                    }
                }
            }
        }
    }
}

@Composable
private fun StepHeader(step: CloneStep) {
    val label = when (step) {
        CloneStep.WAIT_SOURCE -> "Стъпка 1 от 2: Сканирай оригинална Yoto карта"
        CloneStep.READY_TO_WRITE -> "Стъпка 2 от 2: Допри празна карта (MF0UL11)"
        CloneStep.WRITE_SUCCESS -> "Стъпка 2 от 2: Записът е завършен"
        CloneStep.ERROR -> "Внимание: операцията беше прекъсната"
    }
    Text(
        text = label,
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.primary,
    )
}

@Composable
private fun BusyCard(message: String) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant,
        ),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            CircularProgressIndicator(modifier = Modifier.size(24.dp))
            Text(
                text = message,
                style = MaterialTheme.typography.bodyMedium,
            )
        }
    }
}

@Composable
private fun WaitSourceCard(prefillTitle: String?) {
    ElevatedCard(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Icon(
                imageVector = Icons.Filled.Nfc,
                contentDescription = null,
                modifier = Modifier.size(56.dp),
                tint = MaterialTheme.colorScheme.primary,
            )
            Text(
                text = "Допрете оригиналната Yoto карта",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
            )
            Text(
                text = "Задръжте картата-мост на гърба на телефона, докато се прочетат UID и Yoto NDEF адресът.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (!prefillTitle.isNullOrBlank()) {
                Text(
                    text = "Подготвен плейлист: $prefillTitle",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.secondary,
                )
            }
        }
    }
}

@Composable
private fun SourceSummaryCard(uiState: CloneUiState) {
    ElevatedCard(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text(
                text = "Прочетена оригинална карта",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
            )
            DetailRow(label = "Card ID", value = uiState.cardId.orEmpty())
            DetailRow(label = "URL", value = uiState.yotoUri.orEmpty(), monospace = true)
            DetailRow(label = "Защитен UID", value = uiState.sourceTagUid.orEmpty(), monospace = true)
            uiState.payloadBytes?.let { bytes ->
                DetailRow(label = "NDEF размер", value = "$bytes / 48 байта")
            }
            uiState.sourceChipLabel?.let { label ->
                DetailRow(label = "Чип", value = label)
            }
        }
    }
}

@Composable
private fun SaveToVaultCard(
    titleInput: String,
    onTitleChange: (String) -> Unit,
    savedToVault: Boolean,
    isSavingToVault: Boolean,
    statusMessage: String?,
    onSaveClick: () -> Unit,
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant,
        ),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                text = "Запазване в библиотеката",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
            )
            OutlinedTextField(
                value = titleInput,
                onValueChange = onTitleChange,
                label = { Text("Заглавие на картата") },
                placeholder = { Text("напр. Приказки за лека нощ") },
                singleLine = true,
                enabled = !savedToVault && !isSavingToVault,
                modifier = Modifier.fillMaxWidth(),
            )
            if (savedToVault) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(
                        imageVector = Icons.Filled.CheckCircle,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.secondary,
                    )
                    Text(
                        text = statusMessage ?: "Картата е запазена в библиотеката.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.secondary,
                    )
                }
            } else {
                FilledTonalButton(
                    onClick = onSaveClick,
                    enabled = !isSavingToVault,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    if (isSavingToVault) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            strokeWidth = 2.dp,
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                    }
                    Text("Запази в библиотеката")
                }
            }
        }
    }
}

@Composable
private fun WaitBlankTargetCard(onReset: () -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.primaryContainer,
        ),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Icon(
                    imageVector = Icons.Filled.Nfc,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onPrimaryContainer,
                )
                Text(
                    text = "Готово за запис на празна карта",
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                    fontWeight = FontWeight.SemiBold,
                )
            }
            Text(
                text = "Допрете празна MIFARE Ultralight EV1 (MF0UL11, 48B) карта. Приложението автоматично ще я форматира и ще защити оригиналната карта по UID.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onPrimaryContainer,
            )
            OutlinedButton(onClick = onReset) {
                Text("Ново копиране")
            }
        }
    }
}

@Composable
private fun CloneErrorCard(
    message: String,
    isBridgeProtectionBlocked: Boolean,
    hasScannedSource: Boolean,
    onRetry: () -> Unit,
    onReset: () -> Unit,
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.errorContainer,
        ),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Icon(
                    imageVector = Icons.Filled.Warning,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onErrorContainer,
                )
                Text(
                    text = if (isBridgeProtectionBlocked) {
                        "ЗАЩИТА НА ОРИГИНАЛНАТА КАРТА"
                    } else {
                        "Грешка при NFC операция"
                    },
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onErrorContainer,
                )
            }
            Text(
                text = message,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onErrorContainer,
            )
            if (hasScannedSource) {
                Text(
                    text = "Можете директно да допрете друга празна MF0UL11 карта.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onErrorContainer,
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Button(
                    onClick = onRetry,
                    modifier = Modifier.weight(1f),
                ) {
                    Text(if (hasScannedSource) "Друга карта" else "Опитай отново")
                }
                OutlinedButton(
                    onClick = onReset,
                    modifier = Modifier.weight(1f),
                ) {
                    Text("Ново копиране")
                }
            }
        }
    }
}

@Composable
private fun WriteSuccessCard(uiState: CloneUiState) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.secondaryContainer,
        ),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Icon(
                    imageVector = Icons.Filled.CheckCircle,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSecondaryContainer,
                )
                Text(
                    text = "Копието е записано и проверено!",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                )
            }
            uiState.cardId?.let {
                DetailRow(label = "Card ID", value = it)
            }
            uiState.targetChipInspection?.let { target ->
                DetailRow(label = "Целеви UID", value = target.uidHex, monospace = true)
                DetailRow(label = "Чип", value = target.chipLabel)
            }
            Text(
                text = "Прочетените 48 байта и CC (E1 10 06 00) съвпадат напълно.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSecondaryContainer,
            )
        }
    }
}

@Composable
private fun WifiQuirkReminderCard(reminder: String) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.tertiaryContainer,
        ),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.Top,
        ) {
            Icon(
                imageVector = Icons.Filled.Info,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onTertiaryContainer,
            )
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = "Напомняне за Wi-Fi кеш",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onTertiaryContainer,
                )
                Text(
                    text = reminder,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onTertiaryContainer,
                )
            }
        }
    }
}

@Composable
private fun DetailRow(
    label: String,
    value: String,
    monospace: Boolean = false,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.Top,
    ) {
        Text(
            text = "$label:",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(end = 8.dp),
        )
        Text(
            text = value,
            style = if (monospace) {
                MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace)
            } else {
                MaterialTheme.typography.bodySmall
            },
            fontWeight = FontWeight.Medium,
        )
    }
}
