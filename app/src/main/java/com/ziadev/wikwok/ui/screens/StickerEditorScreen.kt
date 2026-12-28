package com.ziadev.wikwok.ui.screens

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.Redo
import androidx.compose.material.icons.automirrored.rounded.Undo
import androidx.compose.material.icons.rounded.Audiotrack
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ChevronLeft
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Flip
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Loop
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.RotateRight
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.VolumeOff
import androidx.compose.material.icons.rounded.VolumeUp
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.ziadev.wikwok.R
import com.ziadev.wikwok.app.Space
import com.ziadev.wikwok.app.WikwokButton
import com.ziadev.wikwok.app.WikwokOutlinedButton
import com.ziadev.wikwok.data.PackWithStickers
import com.ziadev.wikwok.media.AudioCodecType
import com.ziadev.wikwok.media.EncodedStickerResult
import com.ziadev.wikwok.media.FitMode
import com.ziadev.wikwok.media.FrameTransform
import com.ziadev.wikwok.media.MotionEffect
import com.ziadev.wikwok.media.StickerFrameProcessor
import com.ziadev.wikwok.ui.components.CheckerboardBox
import com.ziadev.wikwok.ui.components.EncodedFramePlayer
import com.ziadev.wikwok.ui.components.FilmstripWaveformTimeline
import com.ziadev.wikwok.ui.components.MetricPill
import com.ziadev.wikwok.ui.state.EditorSnapshot
import com.ziadev.wikwok.ui.state.EditorUiState
import com.ziadev.wikwok.ui.theme.WikwokTheme
import com.ziadev.wikwok.validation.WhatsAppSpecs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun StickerEditorScreen(
    state: EditorUiState,
    packs: List<PackWithStickers>,
    onBack: () -> Unit,
    onPickVideo: () -> Unit,
    onPickImage: () -> Unit,
    onImportAudio: () -> Unit,
    onOpenMicRecorder: () -> Unit,
    onUpdate: (label: String, recordHistory: Boolean, transform: (EditorSnapshot) -> EditorSnapshot) -> Unit,
    onUndo: () -> Unit,
    onRedo: () -> Unit,
    onJumpHistory: (Int) -> Unit,
    onScrub: (Long) -> Unit,
    onStepFrame: (Int) -> Unit,
    onTogglePlay: () -> Unit,
    onToggleLoop: () -> Unit,
    onEncodePreview: () -> Unit,
    onCancelEncoding: () -> Unit,
    onDismissPreview: () -> Unit,
    onPlayPreviewAudio: (EncodedStickerResult) -> Unit,
    onSaveToPack: (String?) -> Unit,
    modifier: Modifier = Modifier,
) {
    // One line on the first composition, so the wait from "the video was picked" to "the editor is
    // on screen" can be measured instead of felt.
    androidx.compose.runtime.LaunchedEffect(Unit) {
        android.util.Log.i(
            "WIKWOK_T",
            "editor_first_composition t=${android.os.SystemClock.elapsedRealtime()}",
        )
    }
    var selectedTab by remember { mutableIntStateOf(0) }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        bottomBar = {
            if (state.source != null) {
                Surface(color = MaterialTheme.colorScheme.surface) {
                    WikwokButton(
                        label = stringResource(R.string.editor_save_preview),
                        onClick = onEncodePreview,
                        enabled = !state.isEncoding,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 12.dp)
                            .testTag("editor_preview_button"),
                    )
                }
            }
        },
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface,
                ),
                navigationIcon = {
                    IconButton(onClick = onBack, modifier = Modifier.testTag("editor_back_button")) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = stringResource(R.string.cd_back))
                    }
                },
                title = {
                    Column {
                        Text(
                            text = stringResource(R.string.editor_title),
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                            maxLines = 1,
                        )
                        Text(
                            text = stringResource(
                                if (state.current.isAnimated) R.string.editor_sticker_type_animated
                                else R.string.editor_sticker_type_static
                            ),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                },
                actions = {
                    IconButton(
                        onClick = onUndo,
                        enabled = state.canUndo,
                        modifier = Modifier.testTag("editor_undo_button"),
                    ) {
                        Icon(Icons.AutoMirrored.Rounded.Undo, contentDescription = stringResource(R.string.editor_undo))
                    }
                    IconButton(
                        onClick = onRedo,
                        enabled = state.canRedo,
                        modifier = Modifier.testTag("editor_redo_button"),
                    ) {
                        Icon(Icons.AutoMirrored.Rounded.Redo, contentDescription = stringResource(R.string.editor_redo))
                    }
                },
            )
        },
    ) { innerPadding ->
        if (state.source == null) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
                    .padding(24.dp),
                contentAlignment = Alignment.Center,
            ) {
                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    shape = RoundedCornerShape(24.dp),
                    modifier = Modifier.widthIn(max = 420.dp),
                ) {
                    Column(
                        modifier = Modifier.padding(24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(14.dp),
                    ) {
                        Icon(
                            Icons.Rounded.Movie,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(44.dp),
                        )
                        Text(
                            text = stringResource(R.string.editor_pick_video_first),
                            style = MaterialTheme.typography.titleMedium,
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Button(onClick = onPickVideo, modifier = Modifier.testTag("editor_pick_video")) {
                                Icon(Icons.Rounded.Movie, null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(stringResource(R.string.editor_pick_video_cta))
                            }
                            FilledTonalButton(onClick = onPickImage, modifier = Modifier.testTag("editor_pick_image")) {
                                Icon(Icons.Rounded.Image, null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(stringResource(R.string.editor_pick_image_cta))
                            }
                        }
                    }
                }
            }
            return@Scaffold
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .verticalScroll(rememberScrollState()),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 640.dp)
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                // Live rendered 512x512 square stage with pinch-zoom & drag-pan
                LiveStickerStage(
                    sourceBitmap = state.sourcePreviewBitmap,
                    transform = state.current.transform,
                    normalizedTime = if (state.selectedDurationMs > 0) {
                        ((state.playheadMs - state.current.startMs).toFloat() / state.selectedDurationMs).coerceIn(0f, 1f)
                    } else 0f,
                    isGifSource = state.isGifSource,
                    onGestureTransform = { zoomDelta, panDelta ->
                        onUpdate("Pan / zoom", false) { s ->
                            val t = s.transform
                            s.copy(
                                transform = t.copy(
                                    zoom = (t.zoom * zoomDelta).coerceIn(0.45f, 3.5f),
                                    panX = (t.panX + panDelta.x).coerceIn(-1f, 1f),
                                    panY = (t.panY + panDelta.y).coerceIn(-1f, 1f),
                                )
                            )
                        }
                    },
                )

                // Where the playhead sits, in time, right under the picture
                Text(
                    text = clockOf(state.playheadMs - state.current.startMs) +
                        " / " + clockOf(state.selectedDurationMs),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.align(Alignment.CenterHorizontally),
                )

                // Transport row: Prev frame | Play/Pause | Next frame | Loop
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    FilledTonalIconButton(
                        onClick = { onStepFrame(-1) },
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("step_prev_frame"),
                    ) {
                        Icon(Icons.Rounded.ChevronLeft, contentDescription = stringResource(R.string.editor_prev_frame))
                    }
                    Spacer(Modifier.width(10.dp))
                    Button(
                        onClick = onTogglePlay,
                        shape = CircleShape,
                        modifier = Modifier.testTag("editor_play_button"),
                    ) {
                        Icon(
                            if (state.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                            contentDescription = stringResource(R.string.cd_play_pause),
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(stringResource(if (state.isPlaying) R.string.editor_pause else R.string.editor_play))
                    }
                    Spacer(Modifier.width(10.dp))
                    FilledTonalIconButton(
                        onClick = { onStepFrame(1) },
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("step_next_frame"),
                    ) {
                        Icon(Icons.Rounded.ChevronRight, contentDescription = stringResource(R.string.editor_next_frame))
                    }
                    Spacer(Modifier.width(10.dp))
                    FilterChip(
                        selected = state.loopEnabled,
                        onClick = onToggleLoop,
                        leadingIcon = { Icon(Icons.Rounded.Loop, null, modifier = Modifier.size(16.dp)) },
                        label = { Text(stringResource(R.string.editor_loop)) },
                    )
                }

                // Live running numbers readout
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    MetricPill(
                        label = stringResource(R.string.editor_duration_label),
                        value = String.format("%.1fs", state.selectedDurationMs / 1000f),
                        modifier = Modifier.weight(1f),
                    )
                    MetricPill(
                        label = stringResource(R.string.editor_frame_label),
                        value = "512×512",
                        modifier = Modifier.weight(1f),
                    )
                    MetricPill(
                        label = stringResource(R.string.editor_size_label),
                        value = "${state.estimatedBytes / 1000} / ${state.maxBytesForCurrent / 1000} KB",
                        isWarning = state.isEstimatedOverLimit,
                        isOk = !state.isEstimatedOverLimit,
                        modifier = Modifier.weight(1.35f),
                    )
                }

                if (state.isEstimatedOverLimit) {
                    Surface(
                        color = MaterialTheme.colorScheme.errorContainer,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Icon(Icons.Rounded.WarningAmber, null, tint = MaterialTheme.colorScheme.onErrorContainer, modifier = Modifier.size(18.dp))
                            Text(
                                text = stringResource(R.string.editor_limit_exceeded_banner, state.maxBytesForCurrent / 1000),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onErrorContainer,
                            )
                        }
                    }
                }

                // Filmstrip + Waveform Timeline with 10s ceiling window
                FilmstripWaveformTimeline(
                    filmstrip = state.filmstrip,
                    waveform = state.audioWaveform,
                    totalDurationMs = state.sourceDurationMs,
                    startMs = state.current.startMs,
                    endMs = state.current.endMs,
                    playheadMs = state.playheadMs,
                    onTrimChange = { ns, ne ->
                        onUpdate("Trim", false) { it.copy(startMs = ns, endMs = ne) }
                    },
                    onScrub = onScrub,
                )

                // Control Deck Tabs
                val tabs = listOf(
                    stringResource(R.string.editor_tab_trim) to Icons.Rounded.Tune,
                    stringResource(R.string.editor_tab_frame) to Icons.Rounded.Image,
                    stringResource(R.string.editor_tab_audio) to Icons.Rounded.Audiotrack,
                    stringResource(R.string.editor_tab_history) to Icons.Rounded.History,
                )
                TabRow(
                    selectedTabIndex = selectedTab,
                    containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                    modifier = Modifier.clip(RoundedCornerShape(14.dp)),
                ) {
                    tabs.forEachIndexed { idx, (label, icon) ->
                        Tab(
                            selected = selectedTab == idx,
                            onClick = { selectedTab = idx },
                            text = { Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                            icon = { Icon(icon, null, modifier = Modifier.size(18.dp)) },
                        )
                    }
                }

                // Active control panel
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(20.dp)),
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    shape = RoundedCornerShape(20.dp),
                ) {
                    when (selectedTab) {
                        0 -> TrimTabPanel(state = state, onUpdate = onUpdate)
                        1 -> FrameTabPanel(state = state, onUpdate = onUpdate)
                        2 -> SoundTabPanel(
                            state = state,
                            onUpdate = onUpdate,
                            onImportAudio = onImportAudio,
                            onOpenMic = onOpenMicRecorder,
                        )
                        else -> HistoryTabPanel(state = state, onJumpHistory = onJumpHistory)
                    }
                }

                Spacer(Modifier.height(24.dp))
            }
        }
    }

    // Real encoding progress dialog with genuine Cancel
    if (state.isEncoding) {
        AlertDialog(
            onDismissRequest = { /* Require explicit Cancel */ },
            title = { Text(stringResource(R.string.editor_encoding_title)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    LinearProgressIndicator(
                        progress = { state.encodeProgress.coerceIn(0f, 1f) },
                        modifier = Modifier.fillMaxWidth().height(8.dp).clip(CircleShape),
                    )
                    Text(
                        text = stringResource(R.string.editor_encoding_progress, (state.encodeProgress * 100).toInt()),
                        style = MaterialTheme.typography.labelLarge,
                    )
                }
            },
            confirmButton = {
                TextButton(
                    onClick = onCancelEncoding,
                    modifier = Modifier.testTag("cancel_encode_button"),
                ) {
                    Text(stringResource(R.string.cancel))
                }
            },
        )
    }

    // Real Encode Preview Modal Bottom Sheet
    state.previewResult?.let { encoded ->
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = onDismissPreview,
            sheetState = sheetState,
        ) {
            RealEncodePreviewSheet(
                encoded = encoded,
                packs = packs,
                selectedPackId = state.targetPackId,
                onReplayAudio = { onPlayPreviewAudio(encoded) },
                onConfirmAdd = { packId -> onSaveToPack(packId) },
                onDismiss = onDismissPreview,
            )
        }
    }
}

@Composable
private fun LiveStickerStage(
    sourceBitmap: Bitmap?,
    transform: FrameTransform,
    normalizedTime: Float,
    isGifSource: Boolean,
    onGestureTransform: (zoomDelta: Float, panDelta: androidx.compose.ui.geometry.Offset) -> Unit,
) {
    val rendered by produceRenderedPreview(sourceBitmap, transform, normalizedTime)
    Box(
        modifier = Modifier.fillMaxWidth(),
        contentAlignment = Alignment.Center,
    ) {
        CheckerboardBox(
            modifier = Modifier
                .size(260.dp)
                .clip(RoundedCornerShape(24.dp))
                .border(1.5.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(24.dp))
                .pointerInput(Unit) {
                    detectTransformGestures { _, pan, zoom, _ ->
                        onGestureTransform(zoom, pan / 240f)
                    }
                },
            cellSize = 12.dp,
        ) {
            if (rendered != null && !rendered!!.isRecycled) {
                Image(
                    bitmap = rendered!!.asImageBitmap(),
                    contentDescription = stringResource(R.string.cd_sticker_preview),
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.fillMaxSize(),
                )
            }
            if (isGifSource) {
                Surface(
                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.92f),
                    shape = CircleShape,
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(10.dp),
                ) {
                    Text(
                        text = stringResource(R.string.editor_gif_preserved),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                    )
                }
            }
            Surface(
                color = Color.Black.copy(alpha = 0.45f),
                shape = CircleShape,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 8.dp),
            ) {
                Text(
                    text = stringResource(R.string.editor_pinch_hint),
                    style = MaterialTheme.typography.labelSmall,
                    color = Color.White,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 3.dp),
                )
            }
        }
    }
}

@Composable
private fun produceRenderedPreview(
    source: Bitmap?,
    transform: FrameTransform,
    normalizedTime: Float,
) = androidx.compose.runtime.produceState<Bitmap?>(
    initialValue = null,
    key1 = source,
    key2 = transform,
    key3 = (normalizedTime * 20).toInt(),
) {
    if (source == null || source.isRecycled) {
        value = null
        return@produceState
    }
    value = withContext(Dispatchers.Default) {
        runCatching {
            StickerFrameProcessor.renderFrame(
                source = source,
                transform = transform,
                normalizedTime = normalizedTime,
                outputSize = 320,
            )
        }.getOrNull()
    }
}

@Composable
private fun TrimTabPanel(
    state: EditorUiState,
    onUpdate: (String, Boolean, (EditorSnapshot) -> EditorSnapshot) -> Unit,
) {
    val labelType = stringResource(R.string.editor_sticker_type_animated)
    val emojis = listOf("🎵", "😂", "🔥", "❤️", "😎", "☕", "👏", "🤯")

    Column(
        modifier = Modifier.padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // Animated vs Static mode
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(
                selected = state.current.isAnimated,
                onClick = { onUpdate(labelType, true) { it.copy(isAnimated = true) } },
                label = { Text(stringResource(R.string.editor_sticker_type_animated)) },
            )
            FilterChip(
                selected = !state.current.isAnimated,
                onClick = { onUpdate("Static WebP", true) { it.copy(isAnimated = false) } },
                label = { Text(stringResource(R.string.editor_sticker_type_static)) },
            )
        }

        // Still / Clip duration slider
        if (state.current.isAnimated) {
            Column {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(stringResource(R.string.editor_still_duration), style = MaterialTheme.typography.labelLarge)
                    Text(String.format("%.1fs", state.selectedDurationMs / 1000f), style = MaterialTheme.typography.labelLarge)
                }
                Slider(
                    value = state.selectedDurationMs.toFloat(),
                    onValueChange = { dur ->
                        onUpdate("Duration", false) { it.copy(endMs = it.startMs + dur.toLong()) }
                    },
                    valueRange = 500f..WhatsAppSpecs.MAX_DURATION_MS.toFloat(),
                )
            }

            // Motion effects for still / animated
            Text(stringResource(R.string.editor_motion_label), style = MaterialTheme.typography.labelLarge)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(
                    selected = state.current.transform.motionEffect == MotionEffect.NONE,
                    onClick = { onUpdate("Static motion", true) { it.copy(transform = it.transform.copy(motionEffect = MotionEffect.NONE)) } },
                    label = { Text(stringResource(R.string.editor_motion_none)) },
                )
                FilterChip(
                    selected = state.current.transform.motionEffect == MotionEffect.SLOW_ZOOM,
                    onClick = { onUpdate("Slow zoom", true) { it.copy(transform = it.transform.copy(motionEffect = MotionEffect.SLOW_ZOOM)) } },
                    label = { Text(stringResource(R.string.editor_motion_zoom)) },
                )
                FilterChip(
                    selected = state.current.transform.motionEffect == MotionEffect.GENTLE_DRIFT,
                    onClick = { onUpdate("Gentle drift", true) { it.copy(transform = it.transform.copy(motionEffect = MotionEffect.GENTLE_DRIFT)) } },
                    label = { Text(stringResource(R.string.editor_motion_drift)) },
                )
            }

            // FPS Slider
            Column {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(stringResource(R.string.editor_fps_label), style = MaterialTheme.typography.labelLarge)
                    Text("${state.current.targetFps} fps", style = MaterialTheme.typography.labelLarge)
                }
                Slider(
                    value = state.current.targetFps.toFloat(),
                    onValueChange = { f -> onUpdate("FPS", false) { it.copy(targetFps = f.toInt()) } },
                    valueRange = 4f..15f,
                    steps = 10,
                )
            }
        }

        // Quality Slider
        Column {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(stringResource(R.string.editor_quality_label), style = MaterialTheme.typography.labelLarge)
                Text("Q${state.current.targetQuality}", style = MaterialTheme.typography.labelLarge)
            }
            Slider(
                value = state.current.targetQuality.toFloat(),
                onValueChange = { q -> onUpdate("Quality", false) { it.copy(targetQuality = q.toInt()) } },
                valueRange = 20f..90f,
            )
        }

        // Emoji tag selector
        Text(stringResource(R.string.editor_emoji_label), style = MaterialTheme.typography.labelLarge)
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            emojis.forEach { emoji ->
                val selected = state.current.emoji == emoji
                Surface(
                    color = if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerHigh,
                    shape = CircleShape,
                    modifier = Modifier
                        .size(40.dp)
                        .clip(CircleShape)
                        .clickable { onUpdate("Emoji $emoji", true) { it.copy(emoji = emoji) } },
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Text(emoji, style = MaterialTheme.typography.titleMedium)
                    }
                }
            }
        }
    }
}

@Composable
private fun FrameTabPanel(
    state: EditorUiState,
    onUpdate: (String, Boolean, (EditorSnapshot) -> EditorSnapshot) -> Unit,
) {
    val swatches = listOf(0xFF0E2D25.toInt(), 0xFFFFFFFF.toInt(), 0xFF1A1A1A.toInt(), 0xFFE8642C.toInt(), 0xFFF4C553.toInt())
    val t = state.current.transform

    Column(
        modifier = Modifier.padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // Fit Mode
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(
                selected = t.fitMode == FitMode.CROP_FILL,
                onClick = { onUpdate("Crop to fill", true) { it.copy(transform = it.transform.copy(fitMode = FitMode.CROP_FILL)) } },
                label = { Text(stringResource(R.string.editor_fit_crop)) },
            )
            FilterChip(
                selected = t.fitMode == FitMode.CONTAIN,
                onClick = { onUpdate("Fit inside", true) { it.copy(transform = it.transform.copy(fitMode = FitMode.CONTAIN)) } },
                label = { Text(stringResource(R.string.editor_fit_contain)) },
            )
        }

        // White 8px outline stroke switch (ON by default)
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(stringResource(R.string.editor_white_stroke), style = MaterialTheme.typography.bodyLarge)
            Switch(
                checked = t.whiteStrokeEnabled,
                onCheckedChange = { enabled ->
                    onUpdate("White stroke", true) { it.copy(transform = it.transform.copy(whiteStrokeEnabled = enabled)) }
                },
                modifier = Modifier.testTag("white_stroke_switch"),
            )
        }

        // Background mode + swatches
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            FilterChip(
                selected = t.transparentBackground,
                onClick = { onUpdate("Transparent bg", true) { it.copy(transform = it.transform.copy(transparentBackground = true)) } },
                label = { Text(stringResource(R.string.editor_bg_transparent)) },
            )
            swatches.forEach { argb ->
                val isSelected = !t.transparentBackground && t.backgroundColorArgb == argb
                Box(
                    modifier = Modifier
                        .size(34.dp)
                        .clip(CircleShape)
                        .background(Color(argb))
                        .border(
                            width = if (isSelected) 3.dp else 1.dp,
                            color = if (isSelected) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.outline,
                            shape = CircleShape,
                        )
                        .clickable {
                            onUpdate("Background color", true) {
                                it.copy(transform = it.transform.copy(transparentBackground = false, backgroundColorArgb = argb))
                            }
                        },
                )
            }
        }

        // Rotate / Flip / Reset
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            OutlinedButton(
                onClick = {
                    onUpdate("Rotate 90°", true) {
                        it.copy(transform = it.transform.copy(rotationDegrees = (it.transform.rotationDegrees + 90) % 360))
                    }
                },
                modifier = Modifier.weight(1f).testTag("rotate_button"),
            ) {
                Icon(Icons.Rounded.RotateRight, null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(4.dp))
                Text(stringResource(R.string.editor_rotate), maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            OutlinedButton(
                onClick = {
                    onUpdate("Flip H", true) {
                        it.copy(transform = it.transform.copy(flipHorizontal = !it.transform.flipHorizontal))
                    }
                },
                modifier = Modifier.weight(1f).testTag("flip_button"),
            ) {
                Icon(Icons.Rounded.Flip, null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(4.dp))
                Text(stringResource(R.string.editor_flip), maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            FilledTonalIconButton(
                onClick = {
                    onUpdate("Reset frame", true) {
                        it.copy(transform = FrameTransform(whiteStrokeEnabled = it.transform.whiteStrokeEnabled))
                    }
                },
            ) {
                Icon(Icons.Rounded.Refresh, contentDescription = stringResource(R.string.editor_reset_frame))
            }
        }
    }
}

@Composable
private fun SoundTabPanel(
    state: EditorUiState,
    onUpdate: (String, Boolean, (EditorSnapshot) -> EditorSnapshot) -> Unit,
    onImportAudio: () -> Unit,
    onOpenMic: () -> Unit,
) {
    Column(
        modifier = Modifier.padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // Codec readout pill
        Surface(
            color = MaterialTheme.colorScheme.tertiaryContainer,
            shape = CircleShape,
        ) {
            Text(
                text = stringResource(
                    if (state.activeCodec == AudioCodecType.OPUS) R.string.editor_output_codec_opus
                    else R.string.editor_output_codec_m4a
                ),
                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                color = MaterialTheme.colorScheme.onTertiaryContainer,
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
            )
        }

        // Source chips: Original / Mute / Import / Mic
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            FilterChip(
                selected = !state.current.audioMuted && state.audioPcm48k != null,
                onClick = { onUpdate("Unmute", true) { it.copy(audioMuted = false) } },
                leadingIcon = { Icon(Icons.Rounded.VolumeUp, null, modifier = Modifier.size(16.dp)) },
                label = { Text(stringResource(R.string.editor_audio_original)) },
            )
            FilterChip(
                selected = state.current.audioMuted || state.audioPcm48k == null,
                onClick = { onUpdate("Mute", true) { it.copy(audioMuted = true) } },
                leadingIcon = { Icon(Icons.Rounded.VolumeOff, null, modifier = Modifier.size(16.dp)) },
                label = { Text(stringResource(R.string.editor_audio_mute)) },
            )
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            OutlinedButton(
                onClick = onImportAudio,
                modifier = Modifier.weight(1f).testTag("editor_import_audio_button"),
            ) {
                Icon(Icons.Rounded.Audiotrack, null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text(stringResource(R.string.editor_audio_import), maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            FilledTonalButton(
                onClick = onOpenMic,
                modifier = Modifier.weight(1f).testTag("editor_record_audio_button"),
            ) {
                Icon(Icons.Rounded.Mic, null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text(stringResource(R.string.editor_audio_record), maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }

        if (!state.current.audioMuted && state.audioPcm48k != null) {
            Column {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(stringResource(R.string.editor_volume), style = MaterialTheme.typography.labelLarge)
                    Text("${(state.current.audioVolume * 100).toInt()}%", style = MaterialTheme.typography.labelLarge)
                }
                Slider(
                    value = state.current.audioVolume,
                    onValueChange = { v -> onUpdate("Volume", false) { it.copy(audioVolume = v) } },
                    valueRange = 0f..2f,
                )
            }

            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Column(Modifier.weight(1f)) {
                    Text("${stringResource(R.string.editor_fade_in)} (${state.current.fadeInMs}ms)", style = MaterialTheme.typography.labelSmall)
                    Slider(
                        value = state.current.fadeInMs.toFloat(),
                        onValueChange = { f -> onUpdate("Fade in", false) { it.copy(fadeInMs = f.toLong()) } },
                        valueRange = 0f..1500f,
                    )
                }
                Column(Modifier.weight(1f)) {
                    Text("${stringResource(R.string.editor_fade_out)} (${state.current.fadeOutMs}ms)", style = MaterialTheme.typography.labelSmall)
                    Slider(
                        value = state.current.fadeOutMs.toFloat(),
                        onValueChange = { f -> onUpdate("Fade out", false) { it.copy(fadeOutMs = f.toLong()) } },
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
                    checked = state.current.normalizeLoudness,
                    onCheckedChange = { norm ->
                        onUpdate("Normalize", true) { it.copy(normalizeLoudness = norm) }
                    },
                )
            }
        }
    }
}

@Composable
private fun HistoryTabPanel(
    state: EditorUiState,
    onJumpHistory: (Int) -> Unit,
) {
    Column(
        modifier = Modifier.padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (state.history.isEmpty()) {
            Text(stringResource(R.string.editor_history_empty), style = MaterialTheme.typography.bodyMedium)
        } else {
            state.history.forEachIndexed { idx, entry ->
                val active = idx == state.historyIndex
                Surface(
                    color = if (active) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerHigh,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .clickable { onJumpHistory(idx) },
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "${idx + 1}. ${entry.label}",
                            style = MaterialTheme.typography.bodyMedium.copy(
                                fontWeight = if (active) FontWeight.Bold else FontWeight.Normal,
                            ),
                            color = if (active) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface,
                        )
                        if (active) {
                            Icon(Icons.Rounded.CheckCircle, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(16.dp))
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun RealEncodePreviewSheet(
    encoded: EncodedStickerResult,
    packs: List<PackWithStickers>,
    selectedPackId: String?,
    onReplayAudio: () -> Unit,
    onConfirmAdd: (String?) -> Unit,
    onDismiss: () -> Unit,
) {
    val compatiblePacks = packs.filter { it.pack.isAnimated == encoded.isAnimated }
    var targetId by remember(selectedPackId, compatiblePacks) {
        mutableStateOf(
            selectedPackId?.takeIf { id -> compatiblePacks.any { it.pack.id == id } }
                ?: compatiblePacks.firstOrNull()?.pack?.id
        )
    }

    LaunchedEffect(encoded) {
        if (encoded.audioResult != null) onReplayAudio()
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp)
            .padding(bottom = 28.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(stringResource(R.string.preview_title), style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold))
        Text(
            text = stringResource(R.string.preview_subtitle),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        CheckerboardBox(
            modifier = Modifier
                .size(200.dp)
                .clip(RoundedCornerShape(22.dp))
                .border(1.5.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(22.dp))
                .clickable(onClick = onReplayAudio),
            cellSize = 11.dp,
        ) {
            EncodedFramePlayer(
                frames = encoded.previewFrames,
                durationsMs = encoded.previewFrameDurationsMs,
                isPlaying = true,
                modifier = Modifier.fillMaxSize().padding(6.dp),
            )
            if (encoded.audioResult != null) {
                Surface(
                    color = MaterialTheme.colorScheme.secondary,
                    shape = CircleShape,
                    modifier = Modifier.align(Alignment.BottomEnd).padding(8.dp),
                ) {
                    Icon(
                        Icons.Rounded.VolumeUp,
                        contentDescription = stringResource(R.string.preview_tap_to_play),
                        tint = MaterialTheme.colorScheme.onSecondary,
                        modifier = Modifier.padding(6.dp).size(16.dp),
                    )
                }
            }
        }

        // Real encoded metrics
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            MetricPill(
                label = stringResource(R.string.preview_image_size),
                value = "${encoded.imageBytes.size / 1000} KB",
                isOk = encoded.validationReport.isValid,
                modifier = Modifier.weight(1f),
            )
            MetricPill(
                label = stringResource(R.string.preview_audio_size),
                value = encoded.audioResult?.let { "${it.bytes.size / 1000} KB (${it.codec.extension})" }
                    ?: stringResource(R.string.preview_no_sound),
                isWarning = (encoded.audioResult?.bytes?.size ?: 0) > WhatsAppSpecs.RECOMMENDED_SOUND_BYTES,
                modifier = Modifier.weight(1.3f),
            )
        }

        if (encoded.tradeOffApplied) {
            Surface(
                color = MaterialTheme.colorScheme.tertiaryContainer,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    text = stringResource(
                        R.string.editor_tradeoff_note,
                        encoded.actualFps,
                        encoded.actualQuality,
                        (if (encoded.isAnimated) WhatsAppSpecs.MAX_ANIMATED_WEBP_BYTES else WhatsAppSpecs.MAX_STATIC_WEBP_BYTES) / 1000,
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onTertiaryContainer,
                    modifier = Modifier.padding(10.dp),
                )
            }
        }

        // Validation status banner
        if (encoded.validationReport.isValid) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Icon(Icons.Rounded.CheckCircle, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
                Text(
                    text = stringResource(R.string.preview_all_valid),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
        } else {
            Surface(
                color = MaterialTheme.colorScheme.errorContainer,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(stringResource(R.string.preview_issues_found), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onErrorContainer)
                    encoded.validationReport.errors.forEach { err ->
                        Text("• ${err.message}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onErrorContainer)
                    }
                }
            }
        }

        // Target pack chips
        if (compatiblePacks.isNotEmpty()) {
            LazyRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(Space.s),
            ) {
                items(compatiblePacks, key = { it.pack.id }) { pws ->
                    FilterChip(
                        selected = targetId == pws.pack.id,
                        onClick = { targetId = pws.pack.id },
                        label = {
                            Text(pws.pack.name, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        },
                    )
                }
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(Space.s),
        ) {
            WikwokOutlinedButton(
                label = stringResource(R.string.preview_close),
                onClick = onDismiss,
                modifier = Modifier.weight(1f),
            )
            WikwokButton(
                label = stringResource(R.string.preview_confirm_add),
                onClick = { onConfirmAdd(targetId) },
                enabled = encoded.validationReport.isValid,
                modifier = Modifier
                    .weight(1.3f)
                    .testTag("confirm_add_sticker_button"),
            )
        }
    }
}

@Preview(showBackground = true)
@Composable
private fun StickerEditorEmptyPreview() {
    WikwokTheme {
        StickerEditorScreen(
            state = EditorUiState(),
            packs = emptyList(),
            onBack = {},
            onPickVideo = {},
            onPickImage = {},
            onImportAudio = {},
            onOpenMicRecorder = {},
            onUpdate = { _, _, _ -> },
            onUndo = {},
            onRedo = {},
            onJumpHistory = {},
            onScrub = {},
            onStepFrame = {},
            onTogglePlay = {},
            onToggleLoop = {},
            onEncodePreview = {},
            onCancelEncoding = {},
            onDismissPreview = {},
            onPlayPreviewAudio = {},
            onSaveToPack = {},
        )
    }
}

/** m:ss.d, the shape a person reads a playhead in. */
private fun clockOf(ms: Long): String {
    val clamped = ms.coerceAtLeast(0L)
    val minutes = clamped / 60_000L
    val seconds = (clamped % 60_000L) / 1000L
    val tenths = (clamped % 1000L) / 100L
    return "%d:%02d.%d".format(minutes, seconds, tenths)
}
