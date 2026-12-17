package com.yotomaker.app.ui.create

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Podcasts
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.yotomaker.app.data.cloud.PodcastFeedEntity
import com.yotomaker.app.podcasts.RssEpisode
import java.util.Locale

/**
 * Modal bottom sheet browsing the 9 built-in Bulgarian kids' RSS podcasts (plus custom RSS feeds)
 * and adding selected episodes in Offline MYO (default) or Online Stream mode.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PodcastBrowserSheet(
    feeds: List<PodcastFeedEntity>,
    selectedFeed: PodcastFeedEntity?,
    episodes: List<RssEpisode>,
    isLoadingEpisodes: Boolean,
    episodesError: String?,
    feedbackError: String?,
    feedbackStatus: String?,
    onSelectFeed: (PodcastFeedEntity) -> Unit,
    onBackToFeeds: () -> Unit,
    onAddCustomFeed: (title: String, rssUrl: String) -> Unit,
    onDeleteCustomFeed: (Long) -> Unit,
    onAddEpisode: (episode: RssEpisode, offline: Boolean) -> Unit,
    onDismiss: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var offlineMode by remember { mutableStateOf(true) }
    var showAddRssForm by remember { mutableStateOf(false) }
    var customTitle by remember { mutableStateOf("") }
    var customUrl by remember { mutableStateOf("") }

    LaunchedEffect(feedbackStatus) {
        if (feedbackStatus?.contains("RSS") == true && showAddRssForm) {
            customTitle = ""
            customUrl = ""
            showAddRssForm = false
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            feedbackError?.let { err ->
                Card(
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.errorContainer,
                    ),
                ) {
                    Text(
                        text = err,
                        modifier = Modifier.padding(10.dp),
                        color = MaterialTheme.colorScheme.onErrorContainer,
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }
            feedbackStatus?.let { status ->
                Card(
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.secondaryContainer,
                    ),
                ) {
                    Text(
                        text = status,
                        modifier = Modifier.padding(10.dp),
                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }

            if (selectedFeed == null) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = "Български детски подкасти",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.SemiBold,
                    )
                    TextButton(onClick = { showAddRssForm = !showAddRssForm }) {
                        Text(if (showAddRssForm) "Скрий" else "+ Добави RSS")
                    }
                }

                if (showAddRssForm) {
                    Card(
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.surfaceVariant,
                        ),
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            OutlinedTextField(
                                value = customTitle,
                                onValueChange = { customTitle = it },
                                label = { Text("Име (по избор)") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth(),
                            )
                            OutlinedTextField(
                                value = customUrl,
                                onValueChange = { customUrl = it },
                                label = { Text("RSS URL (https://...)") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth(),
                            )
                            Button(
                                onClick = {
                                    onAddCustomFeed(customTitle, customUrl)
                                },
                                modifier = Modifier.align(Alignment.End),
                            ) {
                                Text("Запази RSS")
                            }
                        }
                    }
                }

                episodesError?.let { error ->
                    Card(
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.errorContainer,
                        ),
                    ) {
                        Text(
                            text = error,
                            modifier = Modifier.padding(12.dp),
                            color = MaterialTheme.colorScheme.onErrorContainer,
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                }

                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(380.dp),
                ) {
                    items(feeds, key = { it.id }) { feed ->
                        ListItem(
                            headlineContent = {
                                Text(feed.title, fontWeight = FontWeight.Medium)
                            },
                            supportingContent = {
                                Text("${feed.author} — ${feed.description}")
                            },
                            leadingContent = {
                                Icon(
                                    imageVector = Icons.Filled.Podcasts,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                )
                            },
                            trailingContent = if (!feed.isBuiltIn) {
                                {
                                    IconButton(onClick = { onDeleteCustomFeed(feed.id) }) {
                                        Icon(
                                            imageVector = Icons.Filled.Delete,
                                            contentDescription = "Изтрий",
                                        )
                                    }
                                }
                            } else {
                                null
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onSelectFeed(feed) },
                        )
                        HorizontalDivider()
                    }
                }
            } else {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconButton(onClick = onBackToFeeds) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = "Назад",
                        )
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = selectedFeed.title,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Text(
                            text = selectedFeed.author,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }

                Card(
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.secondaryContainer,
                    ),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .padding(end = 8.dp),
                        ) {
                            Text(
                                text = if (offlineMode) {
                                    "Офлайн за карта (препоръчано)"
                                } else {
                                    "Онлайн стрийм (изисква Wi-Fi)"
                                },
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onSecondaryContainer,
                            )
                            Text(
                                text = if (offlineMode) {
                                    "Сваля приказката и я качва в Yoto, за да свири без интернет."
                                } else {
                                    "Без качване на MP3; Yoto плеърът стриймва директно по Wi-Fi."
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSecondaryContainer,
                            )
                        }
                        Switch(
                            checked = offlineMode,
                            onCheckedChange = { offlineMode = it },
                        )
                    }
                }

                if (isLoadingEpisodes) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 28.dp),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        CircularProgressIndicator(modifier = Modifier.size(24.dp))
                        Text(
                            text = "Зареждане на епизодите...",
                            modifier = Modifier.padding(start = 12.dp),
                        )
                    }
                } else {
                    episodesError?.let { error ->
                        Card(
                            colors = CardDefaults.cardColors(
                                containerColor = MaterialTheme.colorScheme.errorContainer,
                            ),
                        ) {
                            Column(modifier = Modifier.padding(12.dp)) {
                                Text(
                                    text = error,
                                    color = MaterialTheme.colorScheme.onErrorContainer,
                                    style = MaterialTheme.typography.bodySmall,
                                )
                                OutlinedButton(
                                    onClick = { onSelectFeed(selectedFeed) },
                                    modifier = Modifier.padding(top = 6.dp),
                                ) {
                                    Text("Опитай пак")
                                }
                            }
                        }
                    }

                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(320.dp),
                    ) {
                        items(episodes, key = { it.audioUrl + it.title }) { episode ->
                            val durationLabel = episode.durationSec?.let { formatMinutesSeconds(it) } ?: "—"
                            val sizeLabel = episode.lengthBytes?.let {
                                String.format(Locale.US, "%.1f MB", it / (1024.0 * 1024.0))
                            } ?: "размер неизвестен"
                            ListItem(
                                headlineContent = {
                                    Text(episode.title, fontWeight = FontWeight.Medium)
                                },
                                supportingContent = {
                                    Text("$durationLabel • $sizeLabel")
                                },
                                trailingContent = {
                                    IconButton(
                                        onClick = {
                                            onAddEpisode(episode, offlineMode)
                                        },
                                    ) {
                                        Icon(
                                            imageVector = Icons.Filled.Add,
                                            contentDescription = "Добави",
                                        )
                                    }
                                },
                            )
                            HorizontalDivider()
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(12.dp))
        }
    }
}

internal fun formatMinutesSeconds(totalSec: Int): String {
    val min = totalSec / 60
    val sec = totalSec % 60
    return String.format(Locale.US, "%02d:%02d", min, sec)
}
