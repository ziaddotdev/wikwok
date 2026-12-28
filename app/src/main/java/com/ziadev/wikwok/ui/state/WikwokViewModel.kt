package com.ziadev.wikwok.ui.state

import android.app.Application
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.AudioTrack
import android.media.MediaRecorder
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.ziadev.wikwok.AppContainer
import com.ziadev.wikwok.R
import com.ziadev.wikwok.data.AppLanguage
import com.ziadev.wikwok.data.AppThemeMode
import com.ziadev.wikwok.data.PackWithStickers
import com.ziadev.wikwok.data.StickerEntity
import com.ziadev.wikwok.data.UserSettings
import com.ziadev.wikwok.media.AudioCodecType
import com.ziadev.wikwok.media.AudioProcessor
import com.ziadev.wikwok.media.CacheManager
import com.ziadev.wikwok.media.EncodedStickerResult
import com.ziadev.wikwok.media.FitMode
import com.ziadev.wikwok.media.FrameTransform
import com.ziadev.wikwok.media.GifFrameDecoder
import com.ziadev.wikwok.media.MotionEffect
import com.ziadev.wikwok.media.StickerAudioCodec
import com.ziadev.wikwok.media.StickerEditSpec
import com.ziadev.wikwok.media.StickerEncoder
import com.ziadev.wikwok.media.StickerFrameProcessor
import com.ziadev.wikwok.media.StickerMediaSource
import com.ziadev.wikwok.media.WhatsAppHelper
import com.ziadev.wikwok.media.WhatsAppStatus
import com.ziadev.wikwok.validation.WhatsAppSpecs
import com.ziadev.wikwok.validation.WhatsAppValidator
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

data class EditorSnapshot(
    val startMs: Long = 0L,
    val endMs: Long = 3_000L,
    val isAnimated: Boolean = true,
    val targetFps: Int = 10,
    val targetQuality: Int = 72,
    val transform: FrameTransform = FrameTransform(),
    val emoji: String = "🎵",
    val audioMuted: Boolean = false,
    val audioStartMs: Long = 0L,
    val audioEndMs: Long = 3_000L,
    val audioVolume: Float = 1.0f,
    val fadeInMs: Long = 0L,
    val fadeOutMs: Long = 120L,
    val normalizeLoudness: Boolean = true,
)

data class HistoryEntry(
    val label: String,
    val snapshot: EditorSnapshot,
)

data class EditorUiState(
    val source: StickerMediaSource? = null,
    val sourceDurationMs: Long = 3_000L,
    val sourcePreviewBitmap: Bitmap? = null,
    val filmstrip: List<Bitmap> = emptyList(),
    val playheadMs: Long = 0L,
    val isPlaying: Boolean = false,
    val loopEnabled: Boolean = true,
    val isGifSource: Boolean = false,
    val audioPcm48k: ShortArray? = null,
    val audioWaveform: List<Float> = List(48) { 0.08f },
    val audioLabel: String = "",
    val targetPackId: String? = null,
    val current: EditorSnapshot = EditorSnapshot(),
    val history: List<HistoryEntry> = emptyList(),
    val historyIndex: Int = -1,
    val isLoadingSource: Boolean = false,
    val isEncoding: Boolean = false,
    val encodeProgress: Float = 0f,
    val estimatedBytes: Int = 0,
    val previewResult: EncodedStickerResult? = null,
    val activeCodec: AudioCodecType = AudioCodecType.OPUS,
) {
    val canUndo: Boolean get() = historyIndex > 0
    val canRedo: Boolean get() = historyIndex < history.lastIndex
    val selectedDurationMs: Long get() = (current.endMs - current.startMs).coerceIn(0L, WhatsAppSpecs.MAX_DURATION_MS)
    val maxBytesForCurrent: Int get() = if (current.isAnimated) WhatsAppSpecs.MAX_ANIMATED_WEBP_BYTES else WhatsAppSpecs.MAX_STATIC_WEBP_BYTES
    val isEstimatedOverLimit: Boolean get() = estimatedBytes > maxBytesForCurrent
}

/**
 * One sticker's worth of a long clip: a slice of the source, whether he still wants it, and the
 * frame he sees for it.
 */
data class SplitSegment(
    val index: Int,
    val startMs: Long,
    val endMs: Long,
    val keep: Boolean = true,
    val thumb: Bitmap? = null,
)

/**
 * A long clip cut into consecutive stickers. WhatsApp plays one sticker for at most ten seconds,
 * so a thirty second clip is three stickers. He sees the count and can drop any of them before
 * anything is encoded.
 */
data class SplitPlan(
    val uri: Uri,
    val totalMs: Long,
    val segments: List<SplitSegment>,
    val audioPcm48k: ShortArray? = null,
    val isWorking: Boolean = false,
    val progress: Float = 0f,
    val workingIndex: Int = 0,
) {
    val kept: List<SplitSegment> get() = segments.filter { it.keep }
    val keptCount: Int get() = kept.size
}

data class AudioStudioState(
    val pcm48k: ShortArray? = null,
    val waveform: List<Float> = List(64) { 0.08f },
    val durationMs: Long = 0L,
    val startMs: Long = 0L,
    val endMs: Long = 3_000L,
    val fadeInMs: Long = 0L,
    val fadeOutMs: Long = 120L,
    val volume: Float = 1.0f,
    val normalizeLoudness: Boolean = true,
    val countdownSec: Int = 0,
    val isRecording: Boolean = false,
    val recordingElapsedMs: Long = 0L,
    val inputLevel: Float = 0f,
    val rmsDbfs: Double = -96.0,
    val isPreviewPlaying: Boolean = false,
    val statusMessage: String? = null,
)

sealed interface UiEvent {
    data class Toast(val message: String) : UiEvent
    data class LaunchWhatsAppPack(val packId: String, val packName: String, val targetPackage: String?) : UiEvent
    data class ConfirmOldWhatsApp(val packId: String, val packName: String, val versionName: String, val targetPackage: String?) : UiEvent
    data object OpenEditor : UiEvent
    data object OpenSplit : UiEvent
    data object SplitDone : UiEvent
}

class WikwokViewModel(
    private val app: Application,
    private val container: AppContainer,
) : AndroidViewModel(app) {

    val packs: StateFlow<List<PackWithStickers>> = container.packRepository.packsWithStickers
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val settings: StateFlow<UserSettings> = container.settingsRepository.settings
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), UserSettings())

    private val _whatsAppStatus = MutableStateFlow(WhatsAppHelper.checkInstalledStatus(app))
    val whatsAppStatus: StateFlow<WhatsAppStatus> = _whatsAppStatus.asStateFlow()

    private val _editorState = MutableStateFlow(
        EditorUiState(activeCodec = StickerAudioCodec.preferredCodec())
    )
    val editorState: StateFlow<EditorUiState> = _editorState.asStateFlow()

    private val _audioState = MutableStateFlow(AudioStudioState())
    val audioState: StateFlow<AudioStudioState> = _audioState.asStateFlow()

    private val _splitPlan = MutableStateFlow<SplitPlan?>(null)
    val splitPlan: StateFlow<SplitPlan?> = _splitPlan.asStateFlow()

    private val _events = MutableSharedFlow<UiEvent>(extraBufferCapacity = 8)
    val events = _events.asSharedFlow()

    private var encodeJob: Job? = null
    private var playbackJob: Job? = null
    private var recordJob: Job? = null
    private var activeAudioTrack: AudioTrack? = null
    private var scrubJob: Job? = null

    init {
        viewModelScope.launch {
            val currentSettings = container.settingsRepository.settings.first()
            _editorState.update { state ->
                val updated = state.current.copy(
                    transform = state.current.transform.copy(whiteStrokeEnabled = currentSettings.defaultWhiteStroke),
                    normalizeLoudness = currentSettings.defaultNormalizeAudio,
                )
                state.copy(current = updated)
            }
            if (!currentSettings.hasSeededStarters) {
                val existing = packs.first { true }
                if (existing.isEmpty()) {
                    runCatching {
                        container.packRepository.seedStarterPack(
                            packName = app.getString(R.string.packs_starter_pack_name),
                            publisher = app.getString(R.string.packs_starter_publisher),
                        )
                        container.settingsRepository.markStartersSeeded()
                    }
                } else {
                    container.settingsRepository.markStartersSeeded()
                }
            }
        }
    }

    fun refreshWhatsAppStatus() {
        _whatsAppStatus.value = WhatsAppHelper.checkInstalledStatus(app)
    }

    // ---- Settings ----
    fun setLanguage(language: AppLanguage) = viewModelScope.launch {
        container.settingsRepository.setLanguage(language)
    }

    fun setThemeMode(mode: AppThemeMode) = viewModelScope.launch {
        container.settingsRepository.setThemeMode(mode)
    }

    fun setDefaultWhiteStroke(enabled: Boolean) = viewModelScope.launch {
        container.settingsRepository.setDefaultWhiteStroke(enabled)
    }

    fun setDefaultNormalizeAudio(enabled: Boolean) = viewModelScope.launch {
        container.settingsRepository.setDefaultNormalizeAudio(enabled)
    }

    fun sweepCacheNow() = viewModelScope.launch(Dispatchers.IO) {
        val freed = CacheManager.sweepTempCache(app)
        _events.tryEmit(UiEvent.Toast(app.getString(R.string.settings_cache_swept, CacheManager.formatBytes(freed))))
    }

    // ---- Packs ----
    fun createPack(name: String, publisher: String, isAnimated: Boolean) = viewModelScope.launch {
        val pack = container.packRepository.createPack(name, publisher, isAnimated)
        _editorState.update { it.copy(targetPackId = pack.id) }
    }

    fun loadStarterPack() = viewModelScope.launch {
        runCatching {
            val pack = container.packRepository.seedStarterPack(
                packName = app.getString(R.string.packs_starter_pack_name),
                publisher = app.getString(R.string.packs_starter_publisher),
            )
            _editorState.update { it.copy(targetPackId = pack.id) }
        }.onFailure {
            _events.tryEmit(UiEvent.Toast(it.message ?: "Failed to load starters"))
        }
    }

    fun deletePack(packId: String) = viewModelScope.launch {
        container.packRepository.deletePack(packId)
    }

    fun deleteSticker(sticker: StickerEntity) = viewModelScope.launch {
        container.packRepository.deleteSticker(sticker)
        _events.tryEmit(UiEvent.Toast(app.getString(R.string.packs_sticker_removed)))
    }

    fun selectTargetPack(packId: String) {
        _editorState.update { it.copy(targetPackId = packId) }
    }

    fun playSavedStickerAudio(sticker: StickerEntity) = viewModelScope.launch {
        val sfName = sticker.soundFileName ?: return@launch
        val file = container.packRepository.stickerFile(sticker.packId, sfName)
        if (!file.exists()) return@launch
        withContext(Dispatchers.IO) {
            val decoded = StickerAudioCodec.decodeUriToMonoPcm(app, Uri.fromFile(file)) ?: return@withContext
            val pcm48 = AudioProcessor.resampleMono(decoded.monoPcm, decoded.sampleRate, WhatsAppSpecs.TARGET_SAMPLE_RATE_HZ)
            playPcm48k(pcm48, loop = false)
        }
    }

    fun exportPackToWhatsApp(packId: String, ignoreOldVersionWarning: Boolean = false) = viewModelScope.launch {
        refreshWhatsAppStatus()
        val report = container.packRepository.validatePackForExport(packId)
        if (!report.isValid) {
            val firstError = report.errors.firstOrNull()?.message ?: "Pack validation failed"
            _events.tryEmit(UiEvent.Toast(firstError))
            return@launch
        }
        val pws = packs.value.firstOrNull { it.pack.id == packId } ?: return@launch
        val hasAnySound = pws.stickers.any { it.hasSound }
        val status = _whatsAppStatus.value
        if (!status.isInstalled) {
            _events.tryEmit(UiEvent.Toast(app.getString(R.string.packs_export_wa_unavailable)))
            return@launch
        }
        if (hasAnySound && !status.supportsSoundStickers && !ignoreOldVersionWarning) {
            _events.tryEmit(
                UiEvent.ConfirmOldWhatsApp(
                    packId = pws.pack.id,
                    packName = pws.pack.name,
                    versionName = status.versionName.orEmpty(),
                    targetPackage = status.packageName,
                )
            )
            return@launch
        }
        _events.tryEmit(
            UiEvent.LaunchWhatsAppPack(
                packId = pws.pack.id,
                packName = pws.pack.name,
                targetPackage = status.packageName,
            )
        )
    }

    // ---- Media Loading into Editor ----
    fun loadVideo(uri: Uri) = viewModelScope.launch {
        // Timings for the "open a video" path, so the cost of each step can be read off logcat on
        // a phone instead of guessed at.
        val t0 = android.os.SystemClock.elapsedRealtime()
        fun mark(step: String) {
            android.util.Log.i(
                "WIKWOK_T",
                "loadVideo $step t=${android.os.SystemClock.elapsedRealtime()} " +
                    "dt=${android.os.SystemClock.elapsedRealtime() - t0} " +
                    "thread=${Thread.currentThread().name}",
            )
        }
        mark("enter")
        stopPlayback()
        _editorState.update { it.copy(isLoadingSource = true) }
        mark("loading_state")
        val durationMs = StickerEncoder.videoDurationMs(app, uri)
        mark("duration durationMs=$durationMs")
        val safeDur = durationMs.coerceAtLeast(1_000L)
        if (safeDur > WhatsAppSpecs.MAX_DURATION_MS) {
            // Longer than one sticker can hold: cut it into consecutive stickers and let him see
            // the count before anything is encoded.
            val splitAudio = withContext(Dispatchers.IO) { StickerAudioCodec.decodeUriToMonoPcm(app, uri) }
            val splitPcm = splitAudio?.let {
                AudioProcessor.resampleMono(it.monoPcm, it.sampleRate, WhatsAppSpecs.TARGET_SAMPLE_RATE_HZ)
            }
            mark("split_audio")
            _splitPlan.value = buildSplitPlan(uri, safeDur, splitPcm)
            mark("split_plan segments=${_splitPlan.value?.segments?.size ?: 0}")
            _editorState.update { it.copy(isLoadingSource = false) }
            _events.tryEmit(UiEvent.OpenSplit)
            mark("open_split_emitted")
            return@launch
        }
        val thumbs = StickerEncoder.extractFilmstrip(app, uri, frameCount = 10).second
        mark("filmstrip frames=${thumbs.size}")
        val firstFrame = StickerEncoder.decodeVideoFrameAt(app, uri, 0L)
        mark("first_frame")
        val decodedAudio = withContext(Dispatchers.IO) { StickerAudioCodec.decodeUriToMonoPcm(app, uri) }
        mark("audio_decode")
        val pcm48 = decodedAudio?.let {
            AudioProcessor.resampleMono(it.monoPcm, it.sampleRate, WhatsAppSpecs.TARGET_SAMPLE_RATE_HZ)
        }
        mark("audio_resample")
        val waveform = AudioProcessor.extractWaveform(pcm48 ?: ShortArray(0), barCount = 56)
        mark("waveform")
        val defaultEnd = min(safeDur, WhatsAppSpecs.MAX_DURATION_MS)
        val s = settings.value
        val initial = EditorSnapshot(
            startMs = 0L,
            endMs = defaultEnd,
            isAnimated = true,
            targetFps = if (defaultEnd > 6_000L) 8 else 10,
            targetQuality = 70,
            transform = FrameTransform(
                fitMode = FitMode.CROP_FILL,
                transparentBackground = true,
                whiteStrokeEnabled = s.defaultWhiteStroke,
            ),
            audioMuted = pcm48 == null,
            audioStartMs = 0L,
            audioEndMs = defaultEnd,
            normalizeLoudness = s.defaultNormalizeAudio,
        )
        val source = StickerMediaSource.Video(uri, safeDur)
        val est = StickerEncoder.estimateBytes(toEditSpec(source, initial, pcm48))
        _editorState.update {
            it.copy(
                source = source,
                sourceDurationMs = safeDur,
                sourcePreviewBitmap = firstFrame,
                filmstrip = thumbs,
                playheadMs = 0L,
                isGifSource = false,
                audioPcm48k = pcm48,
                audioWaveform = waveform,
                audioLabel = if (pcm48 != null) app.getString(R.string.editor_audio_original) else "",
                current = initial,
                history = listOf(HistoryEntry(app.getString(R.string.editor_history_reset), initial)),
                historyIndex = 0,
                isLoadingSource = false,
                estimatedBytes = est,
                previewResult = null,
            )
        }
        mark("state_ready")
        _events.tryEmit(UiEvent.OpenEditor)
        mark("open_editor_emitted")
    }

    fun loadImageOrGif(uri: Uri, attachAudioFromStudio: Boolean = false) = viewModelScope.launch {
        stopPlayback()
        _editorState.update { it.copy(isLoadingSource = true) }
        val isGif = withContext(Dispatchers.IO) { GifFrameDecoder.isGif(app, uri) }
        val previewBmp = if (isGif) {
            withContext(Dispatchers.IO) { GifFrameDecoder.decodeFrames(app, uri, maxDurationMs = 2000L, targetFps = 6).firstOrNull()?.bitmap }
        } else {
            StickerEncoder.decodeImageBitmap(app, uri)
        }
        val studioPcm = if (attachAudioFromStudio) _audioState.value.pcm48k else null
        val s = settings.value
        val dur = if (studioPcm != null) {
            (_audioState.value.endMs - _audioState.value.startMs).coerceIn(500L, WhatsAppSpecs.MAX_DURATION_MS)
        } else 3_000L
        val source = if (isGif) StickerMediaSource.AnimatedGif(uri) else StickerMediaSource.StaticImage(uri)
        val initial = EditorSnapshot(
            startMs = 0L,
            endMs = dur,
            isAnimated = true,
            targetFps = if (isGif) 10 else 8,
            targetQuality = 72,
            transform = FrameTransform(
                fitMode = FitMode.CONTAIN,
                transparentBackground = true,
                whiteStrokeEnabled = s.defaultWhiteStroke,
                motionEffect = if (isGif) MotionEffect.NONE else MotionEffect.SLOW_ZOOM,
            ),
            audioMuted = studioPcm == null,
            audioStartMs = if (studioPcm != null) _audioState.value.startMs else 0L,
            audioEndMs = if (studioPcm != null) _audioState.value.endMs else dur,
            fadeInMs = if (studioPcm != null) _audioState.value.fadeInMs else 0L,
            fadeOutMs = if (studioPcm != null) _audioState.value.fadeOutMs else 120L,
            normalizeLoudness = s.defaultNormalizeAudio,
        )
        val thumbs = if (previewBmp != null) List(6) { previewBmp } else emptyList()
        val est = StickerEncoder.estimateBytes(toEditSpec(source, initial, studioPcm))
        _editorState.update {
            it.copy(
                source = source,
                sourceDurationMs = WhatsAppSpecs.MAX_DURATION_MS,
                sourcePreviewBitmap = previewBmp,
                filmstrip = thumbs,
                playheadMs = 0L,
                isGifSource = isGif,
                audioPcm48k = studioPcm,
                audioWaveform = AudioProcessor.extractWaveform(studioPcm ?: ShortArray(0), 56),
                audioLabel = if (studioPcm != null) app.getString(R.string.audio_title) else "",
                current = initial,
                history = listOf(HistoryEntry(app.getString(R.string.editor_history_reset), initial)),
                historyIndex = 0,
                isLoadingSource = false,
                estimatedBytes = est,
                previewResult = null,
            )
        }
        _events.tryEmit(UiEvent.OpenEditor)
    }

    fun importAudioIntoEditor(uri: Uri) = viewModelScope.launch {
        val decoded = withContext(Dispatchers.IO) { StickerAudioCodec.decodeUriToMonoPcm(app, uri) }
        if (decoded == null) {
            _events.tryEmit(UiEvent.Toast("Could not decode audio file"))
            return@launch
        }
        val pcm48 = AudioProcessor.resampleMono(decoded.monoPcm, decoded.sampleRate, WhatsAppSpecs.TARGET_SAMPLE_RATE_HZ)
        val maxEnd = min(decoded.durationMs.coerceAtLeast(300L), WhatsAppSpecs.MAX_DURATION_MS)
        val waveform = AudioProcessor.extractWaveform(pcm48, 56)
        _editorState.update { state ->
            val next = state.current.copy(
                audioMuted = false,
                audioStartMs = 0L,
                audioEndMs = maxEnd,
            )
            val pushed = pushHistory(state, app.getString(R.string.editor_audio_import), next)
            pushed.copy(
                audioPcm48k = pcm48,
                audioWaveform = waveform,
                audioLabel = app.getString(R.string.editor_audio_import),
            )
        }
    }

    // ---- Editor Edits + Undo / Redo ----
    fun updateEditor(label: String, recordHistory: Boolean = true, transform: (EditorSnapshot) -> EditorSnapshot) {
        _editorState.update { state ->
            val nextRaw = transform(state.current)
            // Enforce hard 10s trim window
            val start = nextRaw.startMs.coerceIn(0L, max(0L, state.sourceDurationMs - 200L))
            val end = nextRaw.endMs.coerceIn(start + 200L, min(state.sourceDurationMs, start + WhatsAppSpecs.MAX_DURATION_MS))
            val audioStart = nextRaw.audioStartMs.coerceAtLeast(0L)
            val audioEnd = nextRaw.audioEndMs.coerceIn(audioStart, audioStart + WhatsAppSpecs.MAX_DURATION_MS)
            val next = nextRaw.copy(
                startMs = start,
                endMs = end,
                audioStartMs = audioStart,
                audioEndMs = audioEnd,
            )
            val est = state.source?.let { StickerEncoder.estimateBytes(toEditSpec(it, next, state.audioPcm48k)) } ?: 0
            val updated = if (recordHistory) pushHistory(state, label, next) else state.copy(current = next)
            updated.copy(estimatedBytes = est, previewResult = null)
        }
    }

    private fun pushHistory(state: EditorUiState, label: String, next: EditorSnapshot): EditorUiState {
        val truncated = state.history.take(state.historyIndex + 1)
        val newList = (truncated + HistoryEntry(label, next)).takeLast(40)
        return state.copy(
            current = next,
            history = newList,
            historyIndex = newList.lastIndex,
        )
    }

    fun undo() {
        _editorState.update { state ->
            if (!state.canUndo) return@update state
            val idx = state.historyIndex - 1
            val snap = state.history[idx].snapshot
            val est = state.source?.let { StickerEncoder.estimateBytes(toEditSpec(it, snap, state.audioPcm48k)) } ?: 0
            state.copy(current = snap, historyIndex = idx, estimatedBytes = est, previewResult = null)
        }
    }

    fun redo() {
        _editorState.update { state ->
            if (!state.canRedo) return@update state
            val idx = state.historyIndex + 1
            val snap = state.history[idx].snapshot
            val est = state.source?.let { StickerEncoder.estimateBytes(toEditSpec(it, snap, state.audioPcm48k)) } ?: 0
            state.copy(current = snap, historyIndex = idx, estimatedBytes = est, previewResult = null)
        }
    }

    fun jumpToHistory(index: Int) {
        _editorState.update { state ->
            val clamped = index.coerceIn(0, state.history.lastIndex.coerceAtLeast(0))
            if (state.history.isEmpty()) return@update state
            val snap = state.history[clamped].snapshot
            val est = state.source?.let { StickerEncoder.estimateBytes(toEditSpec(it, snap, state.audioPcm48k)) } ?: 0
            state.copy(current = snap, historyIndex = clamped, estimatedBytes = est, previewResult = null)
        }
    }

    fun scrubTo(timeMs: Long) {
        val state = _editorState.value
        val clamped = timeMs.coerceIn(0L, state.sourceDurationMs)
        _editorState.update { it.copy(playheadMs = clamped) }
        val src = state.source
        if (src is StickerMediaSource.Video) {
            scrubJob?.cancel()
            scrubJob = viewModelScope.launch {
                val frame = StickerEncoder.decodeVideoFrameAt(app, src.uri, clamped)
                if (frame != null) {
                    _editorState.update { it.copy(sourcePreviewBitmap = frame) }
                }
            }
        }
    }

    fun stepFrame(deltaFrames: Int) {
        val state = _editorState.value
        val stepMs = (1000L / state.current.targetFps.coerceIn(4, 30))
        val target = (state.playheadMs + deltaFrames * stepMs)
            .coerceIn(state.current.startMs, state.current.endMs)
        scrubTo(target)
    }

    fun toggleLoop() {
        _editorState.update { it.copy(loopEnabled = !it.loopEnabled) }
    }

    fun toggleEditorPlayback() {
        if (_editorState.value.isPlaying) {
            stopPlayback()
        } else {
            startEditorPlayback()
        }
    }

    private fun startEditorPlayback() {
        val state = _editorState.value
        val start = state.current.startMs
        val end = state.current.endMs
        _editorState.update { it.copy(isPlaying = true, playheadMs = start) }
        playbackJob?.cancel()
        playbackJob = viewModelScope.launch {
            val pcm = if (!state.current.audioMuted) state.audioPcm48k else null
            if (pcm != null && pcm.isNotEmpty()) {
                launch {
                    val processed = withContext(Dispatchers.Default) {
                        AudioProcessor.process(
                            monoInput = pcm,
                            sourceSampleRate = WhatsAppSpecs.TARGET_SAMPLE_RATE_HZ,
                            config = AudioProcessor.ProcessConfig(
                                startMs = state.current.audioStartMs,
                                endMs = state.current.audioEndMs,
                                volume = state.current.audioVolume,
                                fadeInMs = state.current.fadeInMs,
                                fadeOutMs = state.current.fadeOutMs,
                                normalizeLoudness = state.current.normalizeLoudness,
                            ),
                        )
                    }
                    playPcm48k(processed, loop = state.loopEnabled)
                }
            }
            val startWall = System.currentTimeMillis()
            val dur = (end - start).coerceAtLeast(200L)
            while (isActive && _editorState.value.isPlaying) {
                val elapsed = System.currentTimeMillis() - startWall
                if (elapsed >= dur && !_editorState.value.loopEnabled) {
                    stopPlayback()
                    break
                }
                val pos = start + (elapsed % dur)
                _editorState.update { it.copy(playheadMs = pos) }
                delay(65L)
            }
        }
    }

    fun stopPlayback() {
        playbackJob?.cancel()
        playbackJob = null
        runCatching { activeAudioTrack?.stop(); activeAudioTrack?.release() }
        activeAudioTrack = null
        _editorState.update { it.copy(isPlaying = false) }
        _audioState.update { it.copy(isPreviewPlaying = false) }
    }

    fun playEncodedPreviewAudio(encoded: EncodedStickerResult) = viewModelScope.launch {
        val audio = encoded.audioResult ?: return@launch
        val tempFile = File(CacheManager.tempDir(app), "prev_${audio.fileName}")
        withContext(Dispatchers.IO) {
            tempFile.writeBytes(audio.bytes)
            val decoded = StickerAudioCodec.decodeUriToMonoPcm(app, Uri.fromFile(tempFile))
            tempFile.delete()
            if (decoded != null) {
                val pcm48 = AudioProcessor.resampleMono(decoded.monoPcm, decoded.sampleRate, WhatsAppSpecs.TARGET_SAMPLE_RATE_HZ)
                playPcm48k(pcm48, loop = false)
            }
        }
    }

    private suspend fun playPcm48k(pcm: ShortArray, loop: Boolean) = withContext(Dispatchers.IO) {
        if (pcm.isEmpty()) return@withContext
        runCatching { activeAudioTrack?.stop(); activeAudioTrack?.release() }
        val minBuf = AudioTrack.getMinBufferSize(
            WhatsAppSpecs.TARGET_SAMPLE_RATE_HZ,
            AudioFormat.CHANNEL_OUT_MONO,
            AudioFormat.ENCODING_PCM_16BIT,
        ).coerceAtLeast(4096)
        val track = AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build()
            )
            .setAudioFormat(
                AudioFormat.Builder()
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setSampleRate(WhatsAppSpecs.TARGET_SAMPLE_RATE_HZ)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                    .build()
            )
            .setBufferSizeInBytes(max(minBuf, pcm.size * 2).coerceAtMost(WhatsAppSpecs.TARGET_SAMPLE_RATE_HZ * 2 * 10))
            .setTransferMode(AudioTrack.MODE_STREAM)
            .build()
        activeAudioTrack = track
        try {
            track.play()
            do {
                var offset = 0
                while (offset < pcm.size && isActive && activeAudioTrack === track) {
                    val count = min(2048, pcm.size - offset)
                    track.write(pcm, offset, count)
                    offset += count
                }
            } while (loop && isActive && activeAudioTrack === track)
        } catch (_: Throwable) {
            // Safe cleanup if playback stopped mid-write
        } finally {
            if (activeAudioTrack === track) {
                runCatching { track.stop(); track.release() }
                activeAudioTrack = null
            }
        }
    }

    // ---- Real Encode + Preview + Save ----
    fun encodeForPreview() {
        val state = _editorState.value
        val src = state.source ?: return
        stopPlayback()
        encodeJob?.cancel()
        _editorState.update { it.copy(isEncoding = true, encodeProgress = 0f, previewResult = null) }
        encodeJob = viewModelScope.launch {
            runCatching {
                val baseId = "stk_${UUID.randomUUID().toString().replace("-", "").take(10)}"
                val result = StickerEncoder.encode(
                    context = app,
                    spec = toEditSpec(src, state.current, state.audioPcm48k),
                    baseId = baseId,
                    onProgress = { p -> _editorState.update { it.copy(encodeProgress = p) } },
                )
                _editorState.update {
                    it.copy(
                        isEncoding = false,
                        encodeProgress = 1f,
                        previewResult = result,
                    )
                }
            }.onFailure { err ->
                _editorState.update { it.copy(isEncoding = false, encodeProgress = 0f) }
                if (err !is kotlinx.coroutines.CancellationException) {
                    _events.tryEmit(UiEvent.Toast(err.message ?: "Encode failed"))
                }
            }
        }
    }

    fun cancelEncoding() {
        encodeJob?.cancel()
        encodeJob = null
        _editorState.update { it.copy(isEncoding = false, encodeProgress = 0f) }
    }

    fun dismissPreview() {
        stopPlayback()
        _editorState.update { it.copy(previewResult = null) }
    }

    fun savePreviewToPack(packId: String?) = viewModelScope.launch {
        val state = _editorState.value
        val encoded = state.previewResult ?: return@launch
        if (!encoded.validationReport.isValid) {
            _events.tryEmit(UiEvent.Toast(encoded.validationReport.errors.firstOrNull()?.message ?: "Invalid sticker"))
            return@launch
        }
        val targetPack = if (packId != null) {
            packs.value.firstOrNull { it.pack.id == packId }?.pack
        } else null

        val matchingPack = if (targetPack != null && targetPack.isAnimated == encoded.isAnimated) {
            targetPack
        } else {
            packs.value.firstOrNull { it.pack.isAnimated == encoded.isAnimated }?.pack
                ?: container.packRepository.createPack(
                    name = app.getString(R.string.packs_starter_pack_name),
                    publisher = app.getString(R.string.packs_starter_publisher),
                    isAnimated = encoded.isAnimated,
                )
        }

        container.packRepository.saveEncodedStickerToPack(
            packId = matchingPack.id,
            encoded = encoded,
            emoji = state.current.emoji,
            isStarter = false,
        )
        _editorState.update { it.copy(previewResult = null, targetPackId = matchingPack.id) }
        _events.tryEmit(UiEvent.Toast(app.getString(R.string.editor_save_success, matchingPack.name)))
    }

    // ---- Long clip: consecutive stickers ----
    private suspend fun buildSplitPlan(uri: Uri, totalMs: Long, pcm: ShortArray?): SplitPlan {
        val max = WhatsAppSpecs.MAX_DURATION_MS
        val count = ((totalMs + max - 1) / max).toInt().coerceAtLeast(1)
        val segments = (0 until count).map { i ->
            val start = (i.toLong() * totalMs / count)
            val end = ((i + 1).toLong() * totalMs / count).coerceAtMost(totalMs)
            val mid = start + (end - start) / 2
            SplitSegment(
                index = i,
                startMs = start,
                endMs = end,
                thumb = StickerEncoder.decodeVideoFrameAt(app, uri, mid),
            )
        }
        return SplitPlan(uri = uri, totalMs = totalMs, segments = segments, audioPcm48k = pcm)
    }

    fun toggleSplitSegment(index: Int) {
        _splitPlan.update { plan ->
            plan?.copy(
                segments = plan.segments.map { if (it.index == index) it.copy(keep = !it.keep) else it },
            )
        }
    }

    fun cancelSplit() {
        _splitPlan.value = null
    }

    /** Encodes every segment he kept, in order, into the animated pack. */
    fun commitSplit() = viewModelScope.launch {
        val plan = _splitPlan.value ?: return@launch
        if (plan.isWorking) return@launch
        val kept = plan.kept
        if (kept.isEmpty()) {
            _events.tryEmit(UiEvent.Toast(app.getString(R.string.split_none_kept)))
            return@launch
        }
        stopPlayback()
        _splitPlan.update { it?.copy(isWorking = true, progress = 0f, workingIndex = 0) }
        val s = settings.value
        var saved = 0
        var failed = 0
        val pack = packs.value.firstOrNull { it.pack.isAnimated }?.pack
            ?: container.packRepository.createPack(
                name = app.getString(R.string.packs_starter_pack_name),
                publisher = app.getString(R.string.packs_starter_publisher),
                isAnimated = true,
            )
        kept.forEachIndexed { i, seg ->
            _splitPlan.update { it?.copy(workingIndex = i, progress = i.toFloat() / kept.size) }
            val spec = StickerEditSpec(
                source = StickerMediaSource.Video(uri = plan.uri, sourceDurationMs = plan.totalMs),
                startMs = seg.startMs,
                endMs = seg.endMs,
                isAnimated = true,
                targetFps = if (seg.endMs - seg.startMs > 6_000L) 8 else 10,
                targetQuality = 70,
                transform = FrameTransform(
                    fitMode = FitMode.CROP_FILL,
                    transparentBackground = true,
                    whiteStrokeEnabled = s.defaultWhiteStroke,
                ),
                audioMuted = plan.audioPcm48k == null,
                audioPcm48k = plan.audioPcm48k,
                audioStartMs = seg.startMs,
                audioEndMs = seg.endMs,
                normalizeLoudness = s.defaultNormalizeAudio,
            )
            val baseId = "stk_${UUID.randomUUID().toString().replace("-", "").take(10)}"
            val result = runCatching {
                StickerEncoder.encode(
                    context = app,
                    spec = spec,
                    baseId = baseId,
                    onProgress = { p ->
                        _splitPlan.update {
                            it?.copy(progress = (i + p) / kept.size)
                        }
                    },
                )
            }.getOrNull()
            if (result != null && result.validationReport.isValid) {
                container.packRepository.saveEncodedStickerToPack(
                    packId = pack.id,
                    encoded = result,
                    emoji = spec.emoji,
                    isStarter = false,
                )
                saved++
            } else {
                failed++
            }
        }
        _splitPlan.value = null
        _events.tryEmit(
            UiEvent.Toast(
                if (failed == 0) {
                    app.getString(R.string.split_done, saved, pack.name)
                } else {
                    app.getString(R.string.split_done_partial, saved, failed)
                },
            ),
        )
        _events.tryEmit(UiEvent.SplitDone)
    }

    // ---- Audio Studio & Mic Recorder ----
    fun startMicRecordingWithCountdown() {
        if (_audioState.value.isRecording || _audioState.value.countdownSec > 0) return
        stopPlayback()
        recordJob?.cancel()
        recordJob = viewModelScope.launch {
            for (c in 3 downTo 1) {
                _audioState.update { it.copy(countdownSec = c) }
                delay(700L)
            }
            _audioState.update { it.copy(countdownSec = 0, isRecording = true, recordingElapsedMs = 0L, inputLevel = 0f) }
            runMicCapture()
        }
    }

    private suspend fun runMicCapture() = withContext(Dispatchers.IO) {
        val sampleRate = WhatsAppSpecs.TARGET_SAMPLE_RATE_HZ
        val bufSize = AudioRecord.getMinBufferSize(
            sampleRate,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT,
        ).coerceAtLeast(4096)

        val recorder = try {
            AudioRecord(
                MediaRecorder.AudioSource.MIC,
                sampleRate,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
                bufSize * 2,
            )
        } catch (_: SecurityException) {
            _audioState.update { it.copy(isRecording = false, statusMessage = app.getString(R.string.audio_mic_permission_needed)) }
            return@withContext
        }

        if (recorder.state != AudioRecord.STATE_INITIALIZED) {
            runCatching { recorder.release() }
            _audioState.update { it.copy(isRecording = false, statusMessage = "Microphone unavailable") }
            return@withContext
        }

        val maxSamples = (WhatsAppSpecs.MAX_DURATION_MS * sampleRate / 1000L).toInt()
        val captured = ArrayList<Short>(sampleRate * 4)
        val readBuf = ShortArray(1024)

        try {
            recorder.startRecording()
            while (isActive && _audioState.value.isRecording && captured.size < maxSamples) {
                val read = recorder.read(readBuf, 0, readBuf.size)
                if (read > 0) {
                    var sumSq = 0.0
                    for (i in 0 until read) {
                        val s = readBuf[i]
                        if (captured.size < maxSamples) captured.add(s)
                        val v = s / 32768.0
                        sumSq += v * v
                    }
                    val rms = sqrt(sumSq / read).toFloat()
                    val level = (rms * 4.5f).coerceIn(0f, 1f)
                    val elapsedMs = (captured.size.toLong() * 1000L) / sampleRate
                    _audioState.update {
                        it.copy(
                            inputLevel = level,
                            recordingElapsedMs = elapsedMs,
                        )
                    }
                }
            }
        } finally {
            runCatching { recorder.stop() }
            runCatching { recorder.release() }
        }

        val finalPcm = ShortArray(captured.size) { captured[it] }
        val durMs = AudioProcessor.calculateDurationMs(finalPcm.size, sampleRate)
        val waveform = AudioProcessor.extractWaveform(finalPcm, 64)
        val rmsDb = AudioProcessor.calculateRmsDbfs(finalPcm)
        _audioState.update {
            it.copy(
                isRecording = false,
                countdownSec = 0,
                inputLevel = 0f,
                pcm48k = finalPcm,
                waveform = waveform,
                durationMs = durMs,
                startMs = 0L,
                endMs = durMs.coerceIn(200L, WhatsAppSpecs.MAX_DURATION_MS),
                rmsDbfs = rmsDb,
            )
        }
    }

    fun stopMicRecording() {
        recordJob?.cancel()
        _audioState.update { it.copy(isRecording = false, countdownSec = 0, inputLevel = 0f) }
    }

    fun loadAudioIntoStudio(uri: Uri) = viewModelScope.launch {
        val decoded = withContext(Dispatchers.IO) { StickerAudioCodec.decodeUriToMonoPcm(app, uri) }
        if (decoded == null) {
            _events.tryEmit(UiEvent.Toast("Could not decode audio"))
            return@launch
        }
        val pcm48 = AudioProcessor.resampleMono(decoded.monoPcm, decoded.sampleRate, WhatsAppSpecs.TARGET_SAMPLE_RATE_HZ)
        val dur = AudioProcessor.calculateDurationMs(pcm48.size, WhatsAppSpecs.TARGET_SAMPLE_RATE_HZ)
        _audioState.update {
            it.copy(
                pcm48k = pcm48,
                waveform = AudioProcessor.extractWaveform(pcm48, 64),
                durationMs = dur,
                startMs = 0L,
                endMs = min(dur.coerceAtLeast(200L), WhatsAppSpecs.MAX_DURATION_MS),
                rmsDbfs = AudioProcessor.calculateRmsDbfs(pcm48),
            )
        }
    }

    fun loadTestChimeIntoStudio() {
        val pcm = AudioProcessor.generateChime(
            notesHz = doubleArrayOf(523.25, 659.25, 783.99, 1046.5),
            totalDurationMs = 1800,
        )
        _audioState.update {
            it.copy(
                pcm48k = pcm,
                waveform = AudioProcessor.extractWaveform(pcm, 64),
                durationMs = 1800L,
                startMs = 0L,
                endMs = 1800L,
                rmsDbfs = AudioProcessor.calculateRmsDbfs(pcm),
            )
        }
    }

    fun updateAudioStudio(transform: (AudioStudioState) -> AudioStudioState) {
        _audioState.update { prev ->
            val next = transform(prev)
            val start = next.startMs.coerceIn(0L, max(0L, next.durationMs - 200L))
            val end = next.endMs.coerceIn(start + 200L, min(max(next.durationMs, 200L), start + WhatsAppSpecs.MAX_DURATION_MS))
            next.copy(startMs = start, endMs = end)
        }
    }

    fun previewAudioStudio() = viewModelScope.launch {
        val st = _audioState.value
        val pcm = st.pcm48k ?: return@launch
        if (st.isPreviewPlaying) {
            stopPlayback()
            return@launch
        }
        val processed = withContext(Dispatchers.Default) {
            AudioProcessor.process(
                monoInput = pcm,
                sourceSampleRate = WhatsAppSpecs.TARGET_SAMPLE_RATE_HZ,
                config = AudioProcessor.ProcessConfig(
                    startMs = st.startMs,
                    endMs = st.endMs,
                    volume = st.volume,
                    fadeInMs = st.fadeInMs,
                    fadeOutMs = st.fadeOutMs,
                    normalizeLoudness = st.normalizeLoudness,
                ),
            )
        }
        _audioState.update { it.copy(isPreviewPlaying = true) }
        playPcm48k(processed, loop = false)
        _audioState.update { it.copy(isPreviewPlaying = false) }
    }

    fun attachStudioAudioToEditor() {
        val st = _audioState.value
        val pcm = st.pcm48k ?: return
        _editorState.update { state ->
            val next = state.current.copy(
                audioMuted = false,
                audioStartMs = st.startMs,
                audioEndMs = st.endMs,
                audioVolume = st.volume,
                fadeInMs = st.fadeInMs,
                fadeOutMs = st.fadeOutMs,
                normalizeLoudness = st.normalizeLoudness,
            )
            pushHistory(state, app.getString(R.string.audio_title), next).copy(
                audioPcm48k = pcm,
                audioWaveform = st.waveform,
                audioLabel = app.getString(R.string.audio_title),
            )
        }
        _events.tryEmit(UiEvent.OpenEditor)
    }

    private fun toEditSpec(
        source: StickerMediaSource,
        s: EditorSnapshot,
        pcm: ShortArray?,
    ): StickerEditSpec = StickerEditSpec(
        source = source,
        startMs = s.startMs,
        endMs = s.endMs,
        isAnimated = s.isAnimated,
        targetFps = s.targetFps,
        targetQuality = s.targetQuality,
        transform = s.transform,
        emoji = s.emoji,
        audioMuted = s.audioMuted,
        audioPcm48k = pcm,
        audioStartMs = s.audioStartMs,
        audioEndMs = s.audioEndMs,
        audioVolume = s.audioVolume,
        fadeInMs = s.fadeInMs,
        fadeOutMs = s.fadeOutMs,
        normalizeLoudness = s.normalizeLoudness,
    )

    override fun onCleared() {
        super.onCleared()
        stopPlayback()
        encodeJob?.cancel()
        recordJob?.cancel()
    }
}
