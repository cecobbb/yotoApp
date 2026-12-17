package com.yotomaker.app.ui.inspector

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
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.Nfc
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.yotomaker.app.nfc.ChipCompatibility
import com.yotomaker.app.nfc.ChipInspectionResult
import com.yotomaker.app.nfc.YotoCardPayload
import java.util.Locale

/**
 * NFC chip diagnostics and formatting screen (`Инспектор`).
 */
@Composable
fun InspectorScreen(
    viewModel: InspectorViewModel,
    onOpenSettings: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val uiState by viewModel.uiState.collectAsState()

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = "Инспектор на NFC чип",
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.weight(1f),
            )
            OutlinedButton(onClick = onOpenSettings) {
                Icon(
                    imageVector = Icons.Filled.Settings,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text("Настр.")
            }
        }

        if (uiState.isFormatArmed) {
            ArmedFormatCard(onCancel = viewModel::cancelFormat)
        } else {
            TapPromptCard()
        }

        if (uiState.isBusy) {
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
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    CircularProgressIndicator(modifier = Modifier.size(24.dp))
                    Text(
                        text = if (uiState.isFormatArmed) {
                            "Форматиране на страници 3..5 (0xA2)..."
                        } else {
                            "Проверка на чипа (GET_VERSION / NDEF)..."
                        },
                    )
                }
            }
        }

        uiState.formatMessage?.let { msg ->
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(
                    containerColor = if (uiState.isFormatError) {
                        MaterialTheme.colorScheme.errorContainer
                    } else {
                        MaterialTheme.colorScheme.secondaryContainer
                    },
                ),
            ) {
                Text(
                    text = msg,
                    modifier = Modifier.padding(16.dp),
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (uiState.isFormatError) {
                        MaterialTheme.colorScheme.onErrorContainer
                    } else {
                        MaterialTheme.colorScheme.onSecondaryContainer
                    },
                )
            }
        }

        uiState.inspection?.let { inspection ->
            CompatibilityCard(inspection = inspection)
            ChipDetailsCard(inspection = inspection)
            NdefDetailsCard(
                payload = uiState.decodedPayload,
                statusMessage = uiState.ndefStatusMessage,
            )

            if (inspection.compatibility == ChipCompatibility.COMPATIBLE_MF0UL11 && !uiState.isFormatArmed) {
                FilledTonalButton(
                    onClick = viewModel::armFormat,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Icon(
                        imageVector = Icons.Filled.Memory,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Форматирай празна карта (0xA2)")
                }
            }

            OutlinedButton(
                onClick = viewModel::clearResult,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text("Изчисти резултата")
            }
        }
    }
}

@Composable
private fun TapPromptCard() {
    ElevatedCard(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Icon(
                imageVector = Icons.Filled.Nfc,
                contentDescription = null,
                modifier = Modifier.size(36.dp),
                tint = MaterialTheme.colorScheme.primary,
            )
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = "Допрете NFC карта",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    text = "Проверява дали чипът е MIFARE Ultralight EV1 (MF0UL11, 48B), показва UID/ATQA/SAK, CC (страница 3) и Yoto NDEF.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun ArmedFormatCard(onCancel: () -> Unit) {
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
            Text(
                text = "Режим форматиране (0xA2) е активен",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onPrimaryContainer,
            )
            Text(
                text = "Допрете празна MF0UL11 (48B) карта, за да запишете CC E1 10 06 00 в страница 3 и празен NDEF TLV в страници 4–5.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onPrimaryContainer,
            )
            Button(onClick = onCancel) {
                Text("Отказ от форматиране")
            }
        }
    }
}

@Composable
private fun CompatibilityCard(inspection: ChipInspectionResult) {
    val isCompatible = inspection.compatibility == ChipCompatibility.COMPATIBLE_MF0UL11
    val containerColor = if (isCompatible) {
        MaterialTheme.colorScheme.secondaryContainer
    } else {
        MaterialTheme.colorScheme.errorContainer
    }
    val contentColor = if (isCompatible) {
        MaterialTheme.colorScheme.onSecondaryContainer
    } else {
        MaterialTheme.colorScheme.onErrorContainer
    }

    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = containerColor),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Icon(
                imageVector = if (isCompatible) Icons.Filled.CheckCircle else Icons.Filled.Warning,
                contentDescription = null,
                tint = contentColor,
            )
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = if (isCompatible) {
                        "Съвместим с Yoto (MF0UL11)"
                    } else {
                        "Несъвместим за запис на Yoto копие"
                    },
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = contentColor,
                )
                Text(
                    text = inspection.chipLabel,
                    style = MaterialTheme.typography.bodyMedium,
                    color = contentColor,
                )
            }
        }
    }
}

@Composable
private fun ChipDetailsCard(inspection: ChipInspectionResult) {
    val ccHex = inspection.page3Bytes?.joinToString(" ") {
        "%02X".format(Locale.US, it.toInt() and 0xFF)
    } ?: "—"

    val ccStatus = when {
        inspection.isNdefFormattedFor48B -> "Валиден 48B NDEF CC (E1 10 06 00)"
        inspection.page3Bytes != null -> "Неформатиран / различен CC ($ccHex)"
        else -> "Не е наличен"
    }

    ElevatedCard(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = "Технически данни на чипа",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
            )
            HorizontalDivider()
            InspectorDetailRow("Съвместимост", inspection.compatibility.localizedLabel())
            InspectorDetailRow("UID", inspection.uidHex, monospace = true)
            InspectorDetailRow("ATQA", inspection.atqaHex, monospace = true)
            InspectorDetailRow("SAK", inspection.sakHex, monospace = true)
            InspectorDetailRow("Страница 3 (CC)", ccHex, monospace = true)
            InspectorDetailRow("NDEF формат", ccStatus)
        }
    }
}

@Composable
private fun NdefDetailsCard(
    payload: YotoCardPayload?,
    statusMessage: String?,
) {
    ElevatedCard(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = "Декодиран Yoto NDEF",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
            )
            HorizontalDivider()
            if (payload != null) {
                InspectorDetailRow("Card ID", payload.cardId)
                InspectorDetailRow("Yoto URI", payload.uri, monospace = true)
                InspectorDetailRow("Размер", "${payload.payloadByteCount} / 48 байта")
            } else {
                Text(
                    text = statusMessage ?: "Няма валиден Yoto NDEF запис на картата.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

private fun ChipCompatibility.localizedLabel(): String = when (this) {
    ChipCompatibility.COMPATIBLE_MF0UL11 -> "Съвместим (MF0UL11, 48B)"
    ChipCompatibility.INCOMPATIBLE_MF0UL21 -> "Несъвместим (MF0UL21, 128B)"
    ChipCompatibility.INCOMPATIBLE_NTAG -> "Несъвместим (NTAG21x)"
    ChipCompatibility.UNKNOWN_OR_UNSUPPORTED -> "Неразпознат / неподдържан"
}

@Composable
private fun InspectorDetailRow(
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
