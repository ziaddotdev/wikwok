package com.ziadev.wikwok.app

import android.Manifest
import android.content.pm.PackageManager
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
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
import androidx.compose.material.icons.rounded.FiberManualRecord
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.core.content.ContextCompat
import com.ziadev.wikwok.R
import com.ziadev.wikwok.ui.state.AudioStudioState

/**
 * The voice room. One thing at a time: record, or bring a file in. Once there is a track,
 * the wave shows what was caught and the two exits appear, use it with a new image or
 * attach it to the sticker already in the editor.
 */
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
    onRequestMicPermission: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    // The permission result is handled where the launcher is registered, in the activity: asking
    // for it from inside this screen crashed the app on the audio tab, because a screen composed
    // outside that registration has no ActivityResultRegistryOwner to register with.
    var hasMic by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
                PackageManager.PERMISSION_GRANTED
        )
    }
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                hasMic = ContextCompat.checkSelfPermission(
                    context,
                    Manifest.permission.RECORD_AUDIO,
                ) == PackageManager.PERMISSION_GRANTED
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val hasTrack = state.pcm48k != null

    Scaffold(modifier = modifier.fillMaxSize(), contentWindowInsets = WindowInsets(0)) { inner ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(inner),
            contentAlignment = Alignment.TopCenter,
        ) {
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .widthIn(max = 640.dp),
                contentPadding = PaddingValues(start = Space.l, end = Space.l, top = Space.l, bottom = 96.dp),
                verticalArrangement = Arrangement.spacedBy(Space.m),
            ) {
                item {
                    Column {
                        Text(
                            text = stringResource(R.string.audio_title),
                            style = MaterialTheme.typography.headlineSmall,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        Text(
                            text = stringResource(R.string.audio_subtitle),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }

                item {
                    SectionCard {
                        if (state.isRecording) {
                            Text(
                                text = formatClock(state.recordingElapsedMs),
                                style = MaterialTheme.typography.displaySmall,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                            Spacer(Modifier.height(Space.s))
                            LevelMeter(level = state.inputLevel)
                            Spacer(Modifier.height(Space.s))
                            Text(
                                text = stringResource(R.string.audio_recording_live, formatClock(state.recordingElapsedMs)),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        } else if (hasTrack) {
                            Waveform(values = state.waveform)
                            Spacer(Modifier.height(Space.s))
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(
                                    Icons.Rounded.GraphicEq,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(18.dp),
                                )
                                Spacer(Modifier.width(Space.s))
                                Text(
                                    text = formatClock(state.durationMs),
                                    style = MaterialTheme.typography.titleMedium,
                                    color = MaterialTheme.colorScheme.onSurface,
                                )
                            }
                            Spacer(Modifier.height(Space.xs))
                            Text(
                                text = stringResource(R.string.audio_format_note),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                        } else {
                            Text(
                                text = stringResource(R.string.audio_no_track),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Spacer(Modifier.height(Space.s))
                            Text(
                                text = stringResource(R.string.audio_level_label),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Spacer(Modifier.height(Space.s))
                            LevelMeter(level = 0f)
                        }

                        if (state.countdownSec > 0) {
                            Spacer(Modifier.height(Space.m))
                            Text(
                                text = stringResource(
                                    R.string.audio_countdown_format,
                                    state.countdownSec,
                                ),
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.primary,
                            )
                        }

                        Spacer(Modifier.height(Space.m))

                        if (state.isRecording) {
                            WikwokButton(
                                label = stringResource(R.string.audio_record_stop),
                                onClick = onStopRecording,
                                icon = Icons.Rounded.Stop,
                                modifier = Modifier.fillMaxWidth(),
                            )
                        } else if (!hasMic) {
                            Column {
                                Text(
                                    text = stringResource(R.string.audio_mic_permission_needed),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                Spacer(Modifier.height(Space.s))
                                WikwokButton(
                                    label = stringResource(R.string.audio_grant_permission),
                                    onClick = onRequestMicPermission,
                                    icon = Icons.Rounded.FiberManualRecord,
                                    modifier = Modifier.fillMaxWidth(),
                                )
                            }
                        } else {
                            WikwokButton(
                                label = stringResource(R.string.audio_record_start),
                                onClick = onStartRecording,
                                icon = Icons.Rounded.FiberManualRecord,
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }

                        Spacer(Modifier.height(Space.s))

                        Row(horizontalArrangement = Arrangement.spacedBy(Space.s)) {
                            WikwokOutlinedButton(
                                label = stringResource(R.string.audio_import_file),
                                onClick = onImportAudio,
                                modifier = Modifier.weight(1f),
                            )
                            WikwokOutlinedButton(
                                label = stringResource(R.string.audio_test_chime),
                                onClick = onLoadTestChime,
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }
                }

                if (hasTrack) {
                    item {
                        SectionCard {
                            WikwokOutlinedButton(
                                label = stringResource(R.string.audio_preview_sound),
                                onClick = onPreview,
                                icon = Icons.Rounded.PlayArrow,
                                modifier = Modifier.fillMaxWidth(),
                            )
                            Spacer(Modifier.height(Space.s))
                            WikwokButton(
                                label = stringResource(R.string.audio_use_in_sticker),
                                onClick = onUseWithNewImage,
                                modifier = Modifier.fillMaxWidth(),
                            )
                            Spacer(Modifier.height(Space.s))
                            WikwokButton(
                                label = stringResource(R.string.audio_attach_to_editor),
                                onClick = onAttachToEditor,
                                enabled = hasActiveEditorSource,
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun LevelMeter(level: Float) {
    val clamped = level.coerceIn(0f, 1f)
    val track = MaterialTheme.colorScheme.surfaceVariant
    val fill = MaterialTheme.colorScheme.primary
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(10.dp)
            .clip(RoundedCornerShape(5.dp))
            .background(track),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth(clamped)
                .height(10.dp)
                .background(fill),
        )
    }
}

@Composable
private fun Waveform(values: List<Float>) {
    val bar = MaterialTheme.colorScheme.primary
    val bars = if (values.isEmpty()) List(64) { 0.08f } else values
    Canvas(
        modifier = Modifier
            .fillMaxWidth()
            .height(72.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant),
    ) {
        val count = bars.size
        if (count == 0) return@Canvas
        val slot = size.width / count
        val barWidth = (slot * 0.55f).coerceAtLeast(1f)
        bars.forEachIndexed { index, raw ->
            val h = (raw.coerceIn(0f, 1f) * size.height * 0.9f).coerceAtLeast(1f)
            drawRect(
                color = bar,
                topLeft = Offset(index * slot + (slot - barWidth) / 2f, (size.height - h) / 2f),
                size = Size(barWidth, h),
            )
        }
    }
}

private fun formatClock(ms: Long): String {
    val totalSeconds = (ms / 1000L).coerceAtLeast(0L)
    val minutes = totalSeconds / 60L
    val seconds = totalSeconds % 60L
    return "%d:%02d".format(minutes, seconds)
}
