package com.yotomaker.app.ui.create

import android.Manifest
import android.content.pm.PackageManager
import android.media.MediaPlayer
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.FiberManualRecord
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.yotomaker.app.media.VoiceRecorderManager
import kotlinx.coroutines.delay
import java.io.File

private enum class RecorderPhase {
    IDLE,
    RECORDING,
    PAUSED,
    PREVIEW,
}

/**
 * Modal voice-story recorder producing Yoto-compatible `.m4a` files with pause/resume,
 * preview playback, and title assignment.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun VoiceRecorderSheet(
    recorderManager: VoiceRecorderManager,
    onAddRecording: (file: File, title: String) -> Unit,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    var phase by remember { mutableStateOf(RecorderPhase.IDLE) }
    var elapsedSec by remember { mutableIntStateOf(0) }
    var recordedFile by remember { mutableStateOf<File?>(null) }
    var trackTitle by remember { mutableStateOf("Семейна приказка") }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var isPreviewPlaying by remember { mutableStateOf(false) }
    var addedToPlaylist by remember { mutableStateOf(false) }

    val mediaPlayer = remember { MediaPlayer() }

    DisposableEffect(Unit) {
        onDispose {
            runCatching {
                if (mediaPlayer.isPlaying) mediaPlayer.stop()
                mediaPlayer.release()
            }
            if (phase == RecorderPhase.RECORDING || phase == RecorderPhase.PAUSED) {
                recorderManager.cancel()
            }
            if (!addedToPlaylist) {
                recordedFile?.delete()
            }
        }
    }

    LaunchedEffect(phase) {
        while (phase == RecorderPhase.RECORDING) {
            delay(1_000L)
            elapsedSec += 1
        }
    }

    val startRecordingAction = {
        elapsedSec = 0
        errorMessage = null
        recorderManager.startRecording(trackTitle).fold(
            onSuccess = {
                recordedFile = null
                phase = RecorderPhase.RECORDING
            },
            onFailure = { err ->
                errorMessage = err.message ?: "Неуспешен старт на микрофона."
            },
        )
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { granted ->
        if (granted) {
            startRecordingAction()
        } else {
            errorMessage = "Необходимо е разрешение за микрофон, за да записвате приказки."
        }
    }

    ModalBottomSheet(
        onDismissRequest = {
            if (phase == RecorderPhase.RECORDING || phase == RecorderPhase.PAUSED) {
                recorderManager.cancel()
            }
            onDismiss()
        },
        sheetState = sheetState,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Text(
                text = "Диктофон за семейна приказка",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.SemiBold,
            )

            OutlinedTextField(
                value = trackTitle,
                onValueChange = { trackTitle = it },
                label = { Text("Заглавие на записа") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )

            Text(
                text = formatMinutesSeconds(elapsedSec),
                style = MaterialTheme.typography.displaySmall,
                fontWeight = FontWeight.Bold,
                color = if (phase == RecorderPhase.RECORDING) {
                    MaterialTheme.colorScheme.error
                } else {
                    MaterialTheme.colorScheme.onSurface
                },
            )

            errorMessage?.let { msg ->
                Card(
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.errorContainer,
                    ),
                ) {
                    Text(
                        text = msg,
                        modifier = Modifier.padding(12.dp),
                        color = MaterialTheme.colorScheme.onErrorContainer,
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }

            when (phase) {
                RecorderPhase.IDLE -> {
                    Button(
                        onClick = {
                            val hasPerm = ContextCompat.checkSelfPermission(
                                context,
                                Manifest.permission.RECORD_AUDIO,
                            ) == PackageManager.PERMISSION_GRANTED
                            if (hasPerm) {
                                startRecordingAction()
                            } else {
                                permissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                            }
                        },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Icon(imageVector = Icons.Filled.FiberManualRecord, contentDescription = null)
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Започни запис (.m4a)")
                    }
                }

                RecorderPhase.RECORDING -> {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        OutlinedButton(
                            onClick = {
                                recorderManager.pause()
                                    .onSuccess { phase = RecorderPhase.PAUSED }
                                    .onFailure { err -> errorMessage = err.message ?: "Грешка при пауза." }
                            },
                            modifier = Modifier.weight(1f),
                        ) {
                            Icon(imageVector = Icons.Filled.Pause, contentDescription = null)
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Пауза")
                        }
                        Button(
                            onClick = {
                                recorderManager.stop().fold(
                                    onSuccess = { file ->
                                        recordedFile = file
                                        phase = RecorderPhase.PREVIEW
                                    },
                                    onFailure = { err ->
                                        errorMessage = err.message ?: "Грешка при спиране на записа."
                                        phase = RecorderPhase.IDLE
                                    },
                                )
                            },
                            modifier = Modifier.weight(1f),
                        ) {
                            Icon(imageVector = Icons.Filled.Stop, contentDescription = null)
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Стоп")
                        }
                    }
                }

                RecorderPhase.PAUSED -> {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Button(
                            onClick = {
                                recorderManager.resume()
                                    .onSuccess { phase = RecorderPhase.RECORDING }
                                    .onFailure { err -> errorMessage = err.message ?: "Грешка при продължаване." }
                            },
                            modifier = Modifier.weight(1f),
                        ) {
                            Icon(imageVector = Icons.Filled.PlayArrow, contentDescription = null)
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Продължи")
                        }
                        OutlinedButton(
                            onClick = {
                                recorderManager.stop().fold(
                                    onSuccess = { file ->
                                        recordedFile = file
                                        phase = RecorderPhase.PREVIEW
                                    },
                                    onFailure = { err ->
                                        errorMessage = err.message ?: "Грешка при спиране."
                                        phase = RecorderPhase.IDLE
                                    },
                                )
                            },
                            modifier = Modifier.weight(1f),
                        ) {
                            Icon(imageVector = Icons.Filled.Stop, contentDescription = null)
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Стоп")
                        }
                    }
                }

                RecorderPhase.PREVIEW -> {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        OutlinedButton(
                            onClick = {
                                val file = recordedFile ?: return@OutlinedButton
                                if (isPreviewPlaying) {
                                    runCatching { mediaPlayer.stop() }
                                    isPreviewPlaying = false
                                } else {
                                    runCatching {
                                        mediaPlayer.reset()
                                        mediaPlayer.setDataSource(file.absolutePath)
                                        mediaPlayer.setOnCompletionListener { isPreviewPlaying = false }
                                        mediaPlayer.prepare()
                                        mediaPlayer.start()
                                        isPreviewPlaying = true
                                    }.onFailure { err ->
                                        errorMessage = err.message ?: "Не може да се прослуша."
                                    }
                                }
                            },
                            modifier = Modifier.weight(1f),
                        ) {
                            Icon(
                                imageVector = if (isPreviewPlaying) Icons.Filled.Stop else Icons.Filled.PlayArrow,
                                contentDescription = null,
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(if (isPreviewPlaying) "Спри преслушване" else "Прослушай")
                        }

                        OutlinedButton(
                            onClick = {
                                runCatching { if (mediaPlayer.isPlaying) mediaPlayer.stop() }
                                isPreviewPlaying = false
                                recordedFile?.delete()
                                recordedFile = null
                                elapsedSec = 0
                                phase = RecorderPhase.IDLE
                            },
                            modifier = Modifier.weight(1f),
                        ) {
                            Text("Запиши наново")
                        }
                    }

                    Button(
                        onClick = {
                            val file = recordedFile ?: return@Button
                            runCatching { if (mediaPlayer.isPlaying) mediaPlayer.stop() }
                            isPreviewPlaying = false
                            addedToPlaylist = true
                            onAddRecording(file, trackTitle.trim().ifEmpty { "Семейна приказка" })
                            onDismiss()
                        },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text("Добави в плейлиста")
                    }
                }
            }

            Spacer(modifier = Modifier.height(16.dp))
        }
    }
}
