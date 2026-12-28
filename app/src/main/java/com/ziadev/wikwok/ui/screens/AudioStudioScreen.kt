package com.ziadev.wikwok.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Audiotrack
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RangeSlider
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.ziadev.wikwok.R
import com.ziadev.wikwok.ui.state.AudioStudioState
import com.ziadev.wikwok.ui.theme.WikwokTheme
import com.ziadev.wikwok.validation.WhatsAppSpecs
import kotlin.math.min

@Composable
fun AudioStudioScreen(
    state: AudioStudioState,
    hasActiveEditorSource: Boolean,
    onStartRecording: () -> Unit,
    onStopRecording: () -> Unit,
    onImportAudio: () -> Unit,
    onLoadTestChime: () -> Unit,
    onPreview: () -> Unit,
    onUpdate: ((AudioStudioState) -> AudioStudioState) -> Unit,
    onUseWithNewImage: () -> Unit,
    onAttachToEditor: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    var hasMicPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
                PackageManager.PERMISSION_GRANTED
        )
    }
    val micLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasMicPermission = granted
        if (granted) onStartRecording()
    }

    Box(modifier = modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 640.dp),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            item {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = stringResource(R.string.audio_title),
                        style = MaterialTheme.typography.headlineMedium.copy(fontWeight = FontWeight.Bold),
                    )
                    Text(
                        text = stringResource(R.string.audio_subtitle),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            // Mic Recorder Hero Card with Countdown & Live Level Meter
            item {
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(24.dp)),
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    shape = RoundedCornerShape(24.dp),
                ) {
                    Column(
                        modifier = Modifier.padding(20.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(14.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(92.dp)
                                .clip(CircleShape)
                                .background(
                                    when {
                                        state.isRecording -> MaterialTheme.colorScheme.errorContainer
                                        state.countdownSec > 0 -> MaterialTheme.colorScheme.tertiaryContainer
                                        else -> MaterialTheme.colorScheme.secondaryContainer
                                    }
                                ),
                            contentAlignment = Alignment.Center,
                        ) {
                            when {
                                state.countdownSec > 0 -> {
                                    Text(
                                        text = "${state.countdownSec}",
                                        style = MaterialTheme.typography.displayLarge,
                                        color = MaterialTheme.colorScheme.onTertiaryContainer,
                                    )
                                }
                                else -> {
                                    Icon(
                                        Icons.Rounded.Mic,
                                        contentDescription = null,
                                        modifier = Modifier.size(42.dp),
                                        tint = if (state.isRecording) MaterialTheme.colorScheme.error
                                        else MaterialTheme.colorScheme.secondary,
                                    )
                                }
                            }
                        }

                        if (state.isRecording) {
                            Text(
                                text = stringResource(
                                    R.string.audio_recording_live,
                                    String.format("%.1fs", state.recordingElapsedMs / 1000f),
                                ),
                                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                                color = MaterialTheme.colorScheme.error,
                            )
                        } else if (state.countdownSec > 0) {
                            Text(
                                text = stringResource(R.string.audio_countdown_format, state.countdownSec),
                                style = MaterialTheme.typography.titleMedium,
                            )
                        }

                        // Real-time input level meter
                        Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text(stringResource(R.string.audio_level_label), style = MaterialTheme.typography.labelSmall)
                                Text(
                                    text = "${(state.inputLevel * 100).toInt()}%",
                                    style = MaterialTheme.typography.labelSmall,
                                )
                            }
                            LinearProgressIndicator(
                                progress = { state.inputLevel.coerceIn(0f, 1f) },
                                modifier = Modifier.fillMaxWidth().height(10.dp).clip(CircleShape),
                                color = if (state.inputLevel > 0.8f) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                                trackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                            )
                        }

                        if (!hasMicPermission && !state.isRecording) {
                            Text(
                                text = stringResource(R.string.audio_mic_permission_needed),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }

                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            if (state.isRecording || state.countdownSec > 0) {
                                Button(
                                    onClick = onStopRecording,
                                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                                    modifier = Modifier.testTag("stop_record_button"),
                                ) {
                                    Icon(Icons.Rounded.Stop, null, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text(stringResource(R.string.audio_record_stop))
                                }
                            } else {
                                Button(
                                    onClick = {
                                        if (hasMicPermission) onStartRecording()
                                        else micLauncher.launch(Manifest.permission.RECORD_AUDIO)
                                    },
                                    // Both buttons share the row equally. Without the weights the
                                    // import button was squeezed to a few characters and its label
                                    // broke mid-word ("Impo / rt / audio / file").
                                    modifier = Modifier.weight(1f).testTag("start_record_button"),
                                ) {
                                    Icon(Icons.Rounded.Mic, null, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text(stringResource(R.string.audio_record_start))
                                }
                            }
                            OutlinedButton(
                                onClick = onImportAudio,
                                modifier = Modifier.weight(1f).testTag("audio_import_button"),
                            ) {
                                Icon(Icons.Rounded.Audiotrack, null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(stringResource(R.string.audio_import_file))
                            }
                        }

                        FilledTonalButton(
                            onClick = onLoadTestChime,
                            modifier = Modifier.testTag("audio_test_chime_button"),
                        ) {
                            Icon(Icons.Rounded.MusicNote, null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(stringResource(R.string.audio_test_chime))
                        }
                    }
                }
            }

            // Loaded Audio Waveform Editor
            item {
                if (state.pcm48k == null || state.durationMs <= 0L) {
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                        shape = RoundedCornerShape(18.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            text = stringResource(R.string.audio_no_track),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(18.dp),
                        )
                    }
                } else {
                    val safeDur = state.durationMs.coerceAtLeast(300L).toFloat()
                    val waveColor = MaterialTheme.colorScheme.tertiary
                    val activeWave = MaterialTheme.colorScheme.secondary

                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(22.dp)),
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                        shape = RoundedCornerShape(22.dp),
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = String.format("%.1fs / 10.0s", (state.endMs - state.startMs) / 1000f),
                                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                                )
                                Surface(
                                    color = MaterialTheme.colorScheme.primaryContainer,
                                    shape = CircleShape,
                                ) {
                                    Text(
                                        text = String.format("%.1f dBFS", state.rmsDbfs),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                                    )
                                }
                            }

                            // Waveform canvas
                            Canvas(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(72.dp)
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                                    .padding(horizontal = 8.dp, vertical = 8.dp),
                            ) {
                                val bars = state.waveform
                                val step = size.width / bars.size.coerceAtLeast(1)
                                val bw = (step * 0.58f).coerceAtLeast(2f)
                                val sF = state.startMs / safeDur
                                val eF = state.endMs / safeDur
                                bars.forEachIndexed { idx, amp ->
                                    val frac = idx.toFloat() / bars.size.coerceAtLeast(1)
                                    val bh = (amp * size.height * 0.92f).coerceAtLeast(4f)
                                    drawRoundRect(
                                        color = if (frac in sF..eF) activeWave else waveColor.copy(alpha = 0.25f),
                                        topLeft = Offset(idx * step + (step - bw) / 2f, (size.height - bh) / 2f),
                                        size = Size(bw, bh),
                                        cornerRadius = CornerRadius(bw / 2f),
                                    )
                                }
                            }

                            // Trim RangeSlider enforcing 10s ceiling
                            RangeSlider(
                                value = state.startMs.toFloat()..state.endMs.toFloat(),
                                onValueChange = { range ->
                                    val s = range.start.toLong()
                                    val e = min(range.endInclusive.toLong(), s + WhatsAppSpecs.MAX_DURATION_MS)
                                    onUpdate { it.copy(startMs = s, endMs = e) }
                                },
                                valueRange = 0f..safeDur,
                            )

                            // Volume + Fades + Normalize
                            Column {
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                    Text(stringResource(R.string.editor_volume), style = MaterialTheme.typography.labelLarge)
                                    Text("${(state.volume * 100).toInt()}%", style = MaterialTheme.typography.labelLarge)
                                }
                                Slider(
                                    value = state.volume,
                                    onValueChange = { v -> onUpdate { it.copy(volume = v) } },
                                    valueRange = 0f..2f,
                                )
                            }

                            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                Column(Modifier.weight(1f)) {
                                    Text("${stringResource(R.string.editor_fade_in)} (${state.fadeInMs}ms)", style = MaterialTheme.typography.labelSmall)
                                    Slider(
                                        value = state.fadeInMs.toFloat(),
                                        onValueChange = { f -> onUpdate { it.copy(fadeInMs = f.toLong()) } },
                                        valueRange = 0f..1500f,
                                    )
                                }
                                Column(Modifier.weight(1f)) {
                                    Text("${stringResource(R.string.editor_fade_out)} (${state.fadeOutMs}ms)", style = MaterialTheme.typography.labelSmall)
                                    Slider(
                                        value = state.fadeOutMs.toFloat(),
                                        onValueChange = { f -> onUpdate { it.copy(fadeOutMs = f.toLong()) } },
                                        valueRange = 0f..1500f,
                                    )
                                }
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(stringResource(R.string.editor_normalize), style = MaterialTheme.typography.bodyMedium)
                                Switch(
                                    checked = state.normalizeLoudness,
                                    onCheckedChange = { n -> onUpdate { it.copy(normalizeLoudness = n) } },
                                )
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                OutlinedButton(
                                    onClick = onPreview,
                                    modifier = Modifier.weight(1f).testTag("audio_preview_button"),
                                ) {
                                    Icon(
                                        if (state.isPreviewPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                                        null,
                                        modifier = Modifier.size(18.dp),
                                    )
                                    Spacer(Modifier.width(4.dp))
                                    Text(stringResource(R.string.audio_preview_sound))
                                }
                                Button(
                                    onClick = if (hasActiveEditorSource) onAttachToEditor else onUseWithNewImage,
                                    modifier = Modifier.weight(1.25f).testTag("audio_attach_button"),
                                ) {
                                    Icon(Icons.Rounded.Image, null, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text(
                                        stringResource(
                                            if (hasActiveEditorSource) R.string.audio_attach_to_editor
                                            else R.string.audio_use_in_sticker
                                        )
                                    )
                                }
                            }
                        }
                    }
                }
            }

            item {
                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainerLowest,
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(16.dp)),
                ) {
                    Text(
                        text = stringResource(R.string.audio_format_note),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(14.dp),
                    )
                }
            }

            item { Spacer(Modifier.height(16.dp)) }
        }
    }
}

@Preview(showBackground = true)
@Composable
private fun AudioStudioScreenPreview() {
    WikwokTheme {
        AudioStudioScreen(
            state = AudioStudioState(),
            hasActiveEditorSource = false,
            onStartRecording = {},
            onStopRecording = {},
            onImportAudio = {},
            onLoadTestChime = {},
            onPreview = {},
            onUpdate = {},
            onUseWithNewImage = {},
            onAttachToEditor = {},
        )
    }
}
