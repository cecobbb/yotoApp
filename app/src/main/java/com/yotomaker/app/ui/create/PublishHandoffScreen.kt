package com.yotomaker.app.ui.create

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.OpenInNew
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

/**
 * Post-publish 3-step guide connecting the uploaded Yoto cloud playlist (`publishedCardId`)
 * with the official bridge-card linking flow and the Phase 1 NFC Clone Wizard.
 */
@Composable
fun PublishHandoffCard(
    title: String,
    cardId: String,
    onCloneToBlankCard: () -> Unit,
    onStartNewPlaylist: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current

    Card(
        modifier = modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.secondaryContainer,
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
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(
                    imageVector = Icons.Filled.CheckCircle,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSecondaryContainer,
                )
                Text(
                    text = "Плейлистът е готов в Yoto!",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                )
            }

            Text(
                text = "„$title“ • Card ID: $cardId",
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSecondaryContainer,
            )

            Text(
                text = "1. Отвори Yoto приложението и линковай този плейлист към оригиналната си MYO карта-мост.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSecondaryContainer,
            )
            OutlinedButton(
                onClick = {
                    val launchIntent = context.packageManager.getLaunchIntentForPackage("com.yotoplay.yoto")
                        ?: Intent(Intent.ACTION_VIEW, Uri.parse("https://my.yotoplay.com"))
                    runCatching { context.startActivity(launchIntent) }
                },
                modifier = Modifier.fillMaxWidth(),
            ) {
                Icon(imageVector = Icons.Filled.OpenInNew, contentDescription = null)
                Spacer(modifier = Modifier.width(6.dp))
                Text("Отвори Yoto приложението")
            }

            Text(
                text = "2. Постави оригиналната карта за кратко в Yoto плеъра и изчакай траковете да се свалят по Wi-Fi (иконката с облаче да изчезне).",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSecondaryContainer,
            )

            Text(
                text = "3. Запиши копие върху празна MF0UL11 (48B) NFC карта:",
                style = MaterialTheme.typography.bodySmall,
                fontWeight = FontWeight.Medium,
                color = MaterialTheme.colorScheme.onSecondaryContainer,
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Button(
                    onClick = onCloneToBlankCard,
                    modifier = Modifier.weight(1f),
                ) {
                    Icon(imageVector = Icons.Filled.ContentCopy, contentDescription = null)
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Клонирай на празна карта")
                }
            }

            OutlinedButton(
                onClick = onStartNewPlaylist,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text("Започни нов плейлист")
            }
        }
    }
}
