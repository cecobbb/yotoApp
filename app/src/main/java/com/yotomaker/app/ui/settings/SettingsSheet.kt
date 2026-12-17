package com.yotomaker.app.ui.settings

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Login
import androidx.compose.material.icons.filled.Logout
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
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.yotomaker.app.auth.AppSettingsStore
import com.yotomaker.app.auth.YotoAuthManager
import kotlinx.coroutines.launch

/**
 * Shared Settings modal sheet for Yoto Developer `client_id`, OAuth2 PKCE sign-in/sign-out,
 * and experimental HTTP radio stream toggle.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsSheet(
    settingsStore: AppSettingsStore,
    authManager: YotoAuthManager,
    onDismiss: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scope = rememberCoroutineScope()

    val savedClientId by settingsStore.clientId.collectAsState()
    val experimentalHttp by settingsStore.experimentalHttpRadioEnabled.collectAsState()
    val isSignedIn by authManager.isSignedIn.collectAsState()

    var clientIdInput by remember(savedClientId) { mutableStateOf(savedClientId) }
    var feedbackMessage by remember { mutableStateOf<String?>(null) }
    var isFeedbackError by remember { mutableStateOf(false) }

    val authLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult(),
    ) { activityResult ->
        scope.launch {
            val result = authManager.handleAuthorizationResponse(activityResult.data)
            result.fold(
                onSuccess = {
                    isFeedbackError = false
                    feedbackMessage = "Успешен вход в Yoto акаунта."
                },
                onFailure = { error ->
                    isFeedbackError = true
                    feedbackMessage = error.message ?: "Неуспешен вход в Yoto."
                },
            )
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Text(
                text = "Настройки на Yoto акаунт",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.SemiBold,
            )

            Card(
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.surfaceVariant,
                ),
            ) {
                Column(
                    modifier = Modifier.padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text(
                        text = "Настройка в dashboard.yoto.dev",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        text = "Създай публично приложение (Public / Mobile app) в dashboard.yoto.dev, добави Redirect URI: ${YotoAuthManager.REDIRECT_URI} и постави своя Client ID по-долу.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            OutlinedTextField(
                value = clientIdInput,
                onValueChange = { clientIdInput = it },
                label = { Text("Yoto Client ID") },
                placeholder = { Text("Напр. 9f8a7b6c...") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                OutlinedButton(
                    onClick = {
                        settingsStore.setClientId(clientIdInput)
                        isFeedbackError = false
                        feedbackMessage = "Client ID е запазен."
                    },
                    modifier = Modifier.weight(1f),
                ) {
                    Text("Запази")
                }

                if (isSignedIn) {
                    OutlinedButton(
                        onClick = {
                            authManager.signOut()
                            isFeedbackError = false
                            feedbackMessage = "Излязохте от Yoto акаунта."
                        },
                        modifier = Modifier.weight(1f),
                    ) {
                        Icon(imageVector = Icons.Filled.Logout, contentDescription = null)
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Изход")
                    }
                } else {
                    Button(
                        onClick = {
                            val trimmed = clientIdInput.trim()
                            settingsStore.setClientId(trimmed)
                            runCatching { authManager.buildAuthorizationIntent(trimmed) }
                                .onSuccess { intent ->
                                    feedbackMessage = null
                                    authLauncher.launch(intent)
                                }
                                .onFailure { err ->
                                    isFeedbackError = true
                                    feedbackMessage = err.message ?: "Невалиден Client ID."
                                }
                        },
                        modifier = Modifier.weight(1f),
                    ) {
                        Icon(imageVector = Icons.Filled.Login, contentDescription = null)
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Вход с Yoto")
                    }
                }
            }

            if (isSignedIn) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(
                        imageVector = Icons.Filled.CheckCircle,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                    )
                    Text(
                        text = "Свързан към Yoto Developer API",
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Medium,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
            }

            feedbackMessage?.let { msg ->
                Card(
                    colors = CardDefaults.cardColors(
                        containerColor = if (isFeedbackError) {
                            MaterialTheme.colorScheme.errorContainer
                        } else {
                            MaterialTheme.colorScheme.secondaryContainer
                        },
                    ),
                ) {
                    Text(
                        text = msg,
                        modifier = Modifier.padding(12.dp),
                        style = MaterialTheme.typography.bodySmall,
                        color = if (isFeedbackError) {
                            MaterialTheme.colorScheme.onErrorContainer
                        } else {
                            MaterialTheme.colorScheme.onSecondaryContainer
                        },
                    )
                }
            }

            HorizontalDivider()

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .padding(end = 12.dp),
                ) {
                    Text(
                        text = "Покажи експериментални HTTP потоци (Детското.БНР)",
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Medium,
                    )
                    Text(
                        text = "Нешифровани http:// AAC потоци — може да не тръгнат на всички Yoto плеъри.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Switch(
                    checked = experimentalHttp,
                    onCheckedChange = { settingsStore.setExperimentalHttpRadioEnabled(it) },
                )
            }

            Spacer(modifier = Modifier.height(16.dp))
        }
    }
}
