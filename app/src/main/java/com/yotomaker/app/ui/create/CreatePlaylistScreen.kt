package com.yotomaker.app.ui.create

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.AudioFile
import androidx.compose.material.icons.filled.CloudUpload
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.LibraryMusic
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Podcasts
import androidx.compose.material.icons.filled.Radio
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.yotomaker.app.data.cloud.TrackDraftEntity
import com.yotomaker.app.data.cloud.TrackSourceType
import com.yotomaker.app.data.cloud.TrackUploadStatus
import com.yotomaker.app.media.PlaylistLimitValidator
import com.yotomaker.app.media.VoiceRecorderManager
import com.yotomaker.app.radio.RadioStreamValidator
import java.util.Locale

private sealed class IconTarget {
    data object Cover : IconTarget()
    data class Track(val trackId: Long) : IconTarget()
}

/**
 * Main Phase 2 composer screen (`Създай`) supporting local files, voice recording,
 * 9 Bulgarian kids' RSS podcasts, children's radio cards, cloud MYO editing, and publishing.
 */
@Composable
fun CreatePlaylistScreen(
    viewModel: CreatePlaylistViewModel,
    voiceRecorderManager: VoiceRecorderManager,
    radioValidator: RadioStreamValidator,
    onOpenSettings: () -> Unit,
    onNavigateToClone: (title: String, cardId: String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val uiState by viewModel.uiState.collectAsState()

    var showMyPlaylistsSheet by remember { mutableStateOf(false) }
    var showPodcastSheet by remember { mutableStateOf(false) }
    var showRecorderSheet by remember { mutableStateOf(false) }
    var showRadioSheet by remember { mutableStateOf(false) }
    var iconPickerTarget by remember { mutableStateOf<IconTarget?>(null) }

    val filePickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenMultipleDocuments(),
    ) { uris ->
        if (uris.isNotEmpty()) {
            viewModel.addLocalFiles(uris)
        }
    }

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) {
        viewModel.publishPlaylist()
    }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = "Създай плейлист",
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f),
                )
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    OutlinedButton(
                        onClick = {
                            viewModel.loadMyPlaylists()
                            showMyPlaylistsSheet = true
                        },
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Filled.LibraryMusic,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Моите")
                    }
                    OutlinedButton(
                        onClick = onOpenSettings,
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Settings,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                        )
                    }
                }
            }
        }

        if (uiState.draft.editingCardId != null) {
            item {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.primaryContainer,
                    ),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            text = "Редактираш: ${uiState.draft.editingCardId}",
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                        )
                        TextButton(onClick = viewModel::startNewPlaylist) {
                            Text("+ Нов")
                        }
                    }
                }
            }
        }

        if (uiState.clientId.isBlank() || !uiState.isSignedIn) {
            item {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surfaceVariant,
                    ),
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            text = if (uiState.clientId.isBlank()) {
                                "Свържете Yoto акаунта си"
                            } else {
                                "Влезте в Yoto акаунта си"
                            },
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Text(
                            text = "Можете свободно да подреждате тракове и да записвате приказки с диктофона и преди вход. За качване в Yoto въведете Client ID от dashboard.yoto.dev и влезте.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        FilledTonalButton(onClick = onOpenSettings) {
                            Text(if (uiState.clientId.isBlank()) "Настройки" else "Вход с Yoto")
                        }
                    }
                }
            }
        }

        uiState.draft.publishedCardId?.takeIf { !uiState.isPublishing }?.let { publishedId ->
            item {
                PublishHandoffCard(
                    title = uiState.draft.title.ifBlank { "Yoto плейлист" },
                    cardId = publishedId,
                    onCloneToBlankCard = {
                        viewModel.onCloneToBlankCardClick(onNavigateToClone)
                    },
                    onStartNewPlaylist = viewModel::startNewPlaylist,
                )
            }
        }

        uiState.errorMessage?.let { error ->
            item {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.errorContainer,
                    ),
                ) {
                    Text(
                        text = error,
                        modifier = Modifier.padding(14.dp),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onErrorContainer,
                    )
                }
            }
        }

        uiState.statusMessage?.let { msg ->
            item {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.secondaryContainer,
                    ),
                ) {
                    Text(
                        text = msg,
                        modifier = Modifier.padding(14.dp),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                    )
                }
            }
        }

        if (uiState.isPublishing) {
            item {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.primaryContainer,
                    ),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        CircularProgressIndicator(modifier = Modifier.size(22.dp))
                        Text(
                            text = uiState.publishProgressText ?: "Качване в Yoto...",
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Medium,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                        )
                    }
                }
            }
        }

        item {
            ElevatedCard(modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    OutlinedTextField(
                        value = uiState.draft.title,
                        onValueChange = viewModel::updateTitle,
                        enabled = !uiState.isPublishing,
                        label = { Text("Заглавие на картата / плейлиста") },
                        supportingText = {
                            Text("${uiState.draft.title.length} / ${PlaylistLimitValidator.MAX_TITLE_LENGTH}")
                        },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            text = uiState.draft.coverIcon16x16?.let { "Иконка: $it" }
                                ?: "Иконка на картата: по подразбиране",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.weight(1f),
                        )
                        TextButton(
                            enabled = !uiState.isPublishing,
                            onClick = {
                                viewModel.loadIcons()
                                iconPickerTarget = IconTarget.Cover
                            },
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Image,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp),
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("Избери 16×16")
                        }
                    }
                }
            }
        }

        item {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "Добави аудио",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    FilledTonalButton(
                        onClick = { filePickerLauncher.launch(arrayOf("audio/*")) },
                        enabled = !uiState.isPublishing,
                        modifier = Modifier.weight(1f),
                    ) {
                        Icon(
                            imageVector = Icons.Filled.FolderOpen,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Файлове", maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    FilledTonalButton(
                        onClick = { showRecorderSheet = true },
                        enabled = !uiState.isPublishing,
                        modifier = Modifier.weight(1f),
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Mic,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Диктофон", maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    FilledTonalButton(
                        onClick = {
                            viewModel.clearSelectedPodcastFeed()
                            showPodcastSheet = true
                        },
                        enabled = !uiState.isPublishing,
                        modifier = Modifier.weight(1f),
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Podcasts,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("БГ Подкаст", maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    FilledTonalButton(
                        onClick = { showRadioSheet = true },
                        enabled = !uiState.isPublishing,
                        modifier = Modifier.weight(1f),
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Radio,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Радио", maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }

        item {
            val totalMb = uiState.totalOfflineBytes / (1024.0 * 1024.0)
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = "Тракове (${uiState.tracks.size}/${PlaylistLimitValidator.MAX_TRACKS})",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    text = String.format(Locale.US, "%.1f / 500 MB", totalMb),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        if (uiState.tracks.isEmpty()) {
            item {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surfaceVariant,
                    ),
                ) {
                    Text(
                        text = "Все още няма добавени тракове. Изберете MP3/M4A файлове, запишете глас или добавете българска подкаст приказка.",
                        modifier = Modifier.padding(16.dp),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        } else {
            itemsIndexed(uiState.tracks, key = { _, track -> track.id }) { index, track ->
                TrackDraftRow(
                    index = index,
                    totalCount = uiState.tracks.size,
                    track = track,
                    enabled = !uiState.isPublishing,
                    onPickIcon = {
                        viewModel.loadIcons()
                        iconPickerTarget = IconTarget.Track(track.id)
                    },
                    onMoveUp = { viewModel.moveTrackUp(track.id) },
                    onMoveDown = { viewModel.moveTrackDown(track.id) },
                    onDelete = { viewModel.removeTrack(track.id) },
                )
            }
        }

        item {
            Button(
                onClick = {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        val granted = ContextCompat.checkSelfPermission(
                            context,
                            Manifest.permission.POST_NOTIFICATIONS,
                        ) == PackageManager.PERMISSION_GRANTED
                        if (!granted) {
                            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                            return@Button
                        }
                    }
                    viewModel.publishPlaylist()
                },
                enabled = !uiState.isPublishing && uiState.tracks.isNotEmpty(),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 4.dp),
            ) {
                Icon(imageVector = Icons.Filled.CloudUpload, contentDescription = null)
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    if (uiState.draft.editingCardId != null) {
                        "Обнови плейлиста в Yoto"
                    } else {
                        "Публикувай в Yoto"
                    },
                )
            }
        }
    }

    if (showMyPlaylistsSheet) {
        MyYotoPlaylistsSheet(
            playlists = uiState.myPlaylists,
            isLoading = uiState.isLoadingMyPlaylists,
            errorMessage = uiState.myPlaylistsError,
            isSignedIn = uiState.isSignedIn,
            onRefresh = viewModel::loadMyPlaylists,
            onSelectPlaylist = viewModel::loadExistingPlaylist,
            onOpenSettings = onOpenSettings,
            onDismiss = { showMyPlaylistsSheet = false },
        )
    }

    if (showPodcastSheet) {
        PodcastBrowserSheet(
            feeds = uiState.podcastFeeds,
            selectedFeed = uiState.selectedPodcastFeed,
            episodes = uiState.podcastEpisodes,
            isLoadingEpisodes = uiState.isLoadingEpisodes,
            episodesError = uiState.episodesError,
            feedbackError = uiState.errorMessage,
            feedbackStatus = uiState.statusMessage,
            onSelectFeed = viewModel::selectPodcastFeed,
            onBackToFeeds = viewModel::clearSelectedPodcastFeed,
            onAddCustomFeed = viewModel::addCustomPodcast,
            onDeleteCustomFeed = viewModel::deleteCustomPodcast,
            onAddEpisode = viewModel::addPodcastEpisode,
            onDismiss = { showPodcastSheet = false },
        )
    }

    if (showRecorderSheet) {
        VoiceRecorderSheet(
            recorderManager = voiceRecorderManager,
            onAddRecording = viewModel::addRecordedFile,
            onDismiss = { showRecorderSheet = false },
        )
    }

    if (showRadioSheet) {
        RadioPickerSheet(
            experimentalHttpEnabled = uiState.experimentalHttpRadio,
            radioValidator = radioValidator,
            onSelectRadio = viewModel::addRadioStream,
            onOpenSettings = onOpenSettings,
            onDismiss = { showRadioSheet = false },
        )
    }

    iconPickerTarget?.let { target ->
        IconPickerSheet(
            title = if (target is IconTarget.Cover) {
                "Обща 16×16 иконка"
            } else {
                "16×16 иконка на трака"
            },
            icons = uiState.availableIcons,
            isLoading = uiState.isLoadingIcons,
            onSelectIcon = { ref ->
                when (target) {
                    IconTarget.Cover -> viewModel.selectCoverIcon(ref)
                    is IconTarget.Track -> viewModel.selectTrackIcon(target.trackId, ref)
                }
            },
            onDismiss = { iconPickerTarget = null },
        )
    }
}

@Composable
private fun TrackDraftRow(
    index: Int,
    totalCount: Int,
    track: TrackDraftEntity,
    enabled: Boolean,
    onPickIcon: () -> Unit,
    onMoveUp: () -> Unit,
    onMoveDown: () -> Unit,
    onDelete: () -> Unit,
) {
    val durationSec = track.transcodedDuration ?: track.durationSec
    val sizeBytes = track.transcodedSize ?: track.fileSizeBytes
    val metadataParts = buildList {
        add(track.sourceType.localizedSource())
        durationSec?.takeIf { it > 0 }?.let { add(formatMinutesSeconds(it)) }
        sizeBytes?.takeIf { it > 0L }?.let {
            add(String.format(Locale.US, "%.1f MB", it / (1024.0 * 1024.0)))
        }
        add(track.uploadStatus.localizedStatus())
    }

    ElevatedCard(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.Top,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Icon(
                    imageVector = Icons.Filled.AudioFile,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(top = 2.dp),
                )
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text(
                        text = "${index + 1}. ${track.title}",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = metadataParts.joinToString(" • "),
                        style = MaterialTheme.typography.bodySmall,
                        color = when (track.uploadStatus) {
                            TrackUploadStatus.FAILED -> MaterialTheme.colorScheme.error
                            TrackUploadStatus.DONE -> MaterialTheme.colorScheme.secondary
                            else -> MaterialTheme.colorScheme.onSurfaceVariant
                        },
                    )
                }
            }

            track.errorMessage?.let { error ->
                Text(
                    text = error,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
            }

            HorizontalDivider(
                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f),
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                TextButton(
                    onClick = onPickIcon,
                    enabled = enabled,
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                ) {
                    Icon(
                        imageVector = Icons.Filled.Image,
                        contentDescription = "Иконка",
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(if (track.icon16x16 != null) "Иконка ✓" else "Иконка")
                }

                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = onMoveUp, enabled = enabled && index > 0) {
                        Icon(
                            imageVector = Icons.Filled.ArrowUpward,
                            contentDescription = "Нагоре",
                            modifier = Modifier.size(20.dp),
                        )
                    }
                    IconButton(onClick = onMoveDown, enabled = enabled && index < totalCount - 1) {
                        Icon(
                            imageVector = Icons.Filled.ArrowDownward,
                            contentDescription = "Надолу",
                            modifier = Modifier.size(20.dp),
                        )
                    }
                    IconButton(onClick = onDelete, enabled = enabled) {
                        Icon(
                            imageVector = Icons.Filled.Delete,
                            contentDescription = "Изтрий",
                            tint = if (enabled) {
                                MaterialTheme.colorScheme.error
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                            modifier = Modifier.size(20.dp),
                        )
                    }
                }
            }
        }
    }
}

private fun TrackSourceType.localizedSource(): String = when (this) {
    TrackSourceType.LOCAL_FILE -> "Локален файл"
    TrackSourceType.VOICE_RECORDING -> "Диктофон"
    TrackSourceType.RSS_OFFLINE -> "Подкаст (офлайн)"
    TrackSourceType.RSS_STREAM -> "Подкаст (стрийм)"
    TrackSourceType.RADIO_STREAM -> "Радио поток"
    TrackSourceType.EXISTING_REMOTE -> "От Yoto облака"
}

private fun TrackUploadStatus.localizedStatus(): String = when (this) {
    TrackUploadStatus.PENDING -> "Чака качване"
    TrackUploadStatus.DOWNLOADING -> "Сваля се..."
    TrackUploadStatus.UPLOADING -> "Качва се..."
    TrackUploadStatus.TRANSCODING -> "Обработка в Yoto..."
    TrackUploadStatus.DONE -> "Готов"
    TrackUploadStatus.FAILED -> "Грешка"
}
