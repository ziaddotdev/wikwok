package com.ziadev.wikwok

import android.content.Context
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.LayoutDirection
import androidx.activity.compose.LocalActivityResultRegistryOwner
import androidx.activity.result.ActivityResultRegistry
import androidx.activity.result.ActivityResultRegistryOwner
import androidx.activity.result.contract.ActivityResultContract
import androidx.core.app.ActivityOptionsCompat
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.ziadev.wikwok.app.AudioStudioScreen
import com.ziadev.wikwok.app.PacksScreen
import com.ziadev.wikwok.app.SettingsScreen
import com.ziadev.wikwok.app.StudioScreen
import com.ziadev.wikwok.app.StudioUiState
import com.ziadev.wikwok.data.AppLanguage
import com.ziadev.wikwok.data.AppThemeMode
import com.ziadev.wikwok.data.PackWithStickers
import com.ziadev.wikwok.data.StickerEntity
import com.ziadev.wikwok.data.StickerPackEntity
import com.ziadev.wikwok.data.UserSettings
import com.ziadev.wikwok.media.AudioCodecType
import com.ziadev.wikwok.media.EncodedAudioResult
import com.ziadev.wikwok.media.EncodedStickerResult
import com.ziadev.wikwok.media.StickerMediaSource
import com.ziadev.wikwok.media.WhatsAppStatus
import com.ziadev.wikwok.ui.state.AudioStudioState
import com.ziadev.wikwok.ui.state.EditorSnapshot
import com.ziadev.wikwok.ui.state.EditorUiState
import com.ziadev.wikwok.ui.screens.RealEncodePreviewSheet
import com.ziadev.wikwok.ui.screens.StickerEditorScreen
import com.ziadev.wikwok.ui.theme.WikwokTheme
import com.ziadev.wikwok.validation.WhatsAppValidator
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.io.FileOutputStream
import java.util.Locale

/**
 * Pictures of every screen, at the size the app is actually used at.
 *
 * A rebuild that compiles and passes its tests can still be wrong in the only way a person
 * notices: a label that clips, a row that overflows, a button pushed off the bottom. This renders
 * each screen with real state, in English and in Arabic, at 360x772 dp, and writes the PNGs out
 * so they can be looked at.
 */
@RunWith(AndroidJUnit4::class)
class ScreenshotTest {

    @get:Rule
    val rule = createComposeRule()

    private val target: Context get() = InstrumentationRegistry.getInstrumentation().targetContext

    /**
     * The voice room asks for the microphone through an activity result launcher. A plain compose
     * rule has no activity behind it, so the launcher needs an owner to register with; this one
     * never launches anything, it just lets the screen exist.
     */
    private val registryOwner = object : ActivityResultRegistryOwner {
        override val activityResultRegistry: ActivityResultRegistry =
            object : ActivityResultRegistry() {
                override fun <I, O> onLaunch(
                    requestCode: Int,
                    contract: ActivityResultContract<I, O>,
                    input: I,
                    options: ActivityOptionsCompat?,
                ) = Unit
            }
    }

    private fun arabicContext(): Context {
        val base = target
        val config = Configuration(base.resources.configuration)
        config.setLocale(Locale("ar"))
        return base.createConfigurationContext(config)
    }

    private fun shot(
        name: String,
        arabic: Boolean = false,
        swipes: Int = 0,
        content: @Composable () -> Unit,
    ) {
        // The app's own files dir, not the shared external one: on API 30+ adb cannot read
        // another app's external directory, and a picture nobody can fetch is not a picture.
        val file = File(
            target.filesDir,
            "screenshots/${name}${if (arabic) "-ar" else ""}.png",
        )
        file.parentFile?.mkdirs()

        rule.setContent {
            val context = if (arabic) arabicContext() else target
            CompositionLocalProvider(
                LocalActivityResultRegistryOwner provides registryOwner,
                LocalContext provides context,
                LocalLayoutDirection provides if (arabic) LayoutDirection.Rtl else LayoutDirection.Ltr,
            ) {
                WikwokTheme(darkTheme = false) {
                    androidx.compose.foundation.layout.Box(
                        modifier = Modifier.fillMaxSize(),
                        contentAlignment = androidx.compose.ui.Alignment.Center,
                    ) {
                        content()
                    }
                }
            }
        }
        rule.waitForIdle()
        repeat(swipes) {
            rule.onRoot().performTouchInput { swipeUp() }
            rule.waitForIdle()
        }
        val bitmap = rule.onRoot().captureToImage().asAndroidBitmap()
        FileOutputStream(file).use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    // ---- sample data -------------------------------------------------------------------------

    private fun sticker(packId: String, index: Int, hasSound: Boolean = true): StickerEntity =
        StickerEntity(
            id = "s$index",
            packId = packId,
            imageFileName = "sticker_$index.webp",
            soundFileName = if (hasSound) "sticker_$index.opus" else null,
            emojis = "😀,🎉",
            accessibilityText = "Sticker $index",
            durationMs = 2_500,
            imageByteSize = 40_000,
            soundByteSize = if (hasSound) 12_000 else 0,
            hasSound = hasSound,
            isAnimated = true,
        )

    private fun pack(id: String, name: String, publisher: String, count: Int): PackWithStickers {
        // Real files behind the thumbnails, so the shelf is shown with art and not placeholders.
        val dir = File(target.filesDir, "packs/$id").apply { mkdirs() }
        val tray = Bitmap.createBitmap(96, 96, Bitmap.Config.ARGB_8888)
        Canvas(tray).apply {
            drawColor(Color.parseColor("#FFD95826"))
            drawCircle(48f, 48f, 30f, Paint().apply { color = Color.WHITE })
        }
        FileOutputStream(File(dir, "tray_icon.png")).use {
            tray.compress(Bitmap.CompressFormat.PNG, 100, it)
        }
        repeat(count) { i ->
            val bmp = Bitmap.createBitmap(128, 128, Bitmap.Config.ARGB_8888)
            Canvas(bmp).apply {
                drawColor(Color.parseColor(if (i % 2 == 0) "#FF0E4D3E" else "#FFD95826"))
                drawCircle(64f, 64f, 40f, Paint().apply { color = Color.WHITE })
            }
            FileOutputStream(File(dir, "sticker_$i.webp")).use {
                bmp.compress(Bitmap.CompressFormat.PNG, 100, it)
            }
        }
        return PackWithStickers(
            pack = StickerPackEntity(
                id = id,
                name = name,
                publisher = publisher,
                isAnimated = true,
                trayIconFileName = "tray_icon.png",
            ),
            stickers = List(count) { sticker(id, it) },
        )
    }

    private val installed = WhatsAppStatus(true, "com.whatsapp", "2.26.50.2", true)

    private fun previewBitmap(): Bitmap {
        val bmp = Bitmap.createBitmap(512, 512, Bitmap.Config.ARGB_8888)
        Canvas(bmp).apply {
            drawColor(Color.parseColor("#FF0E4D3E"))
            drawCircle(256f, 256f, 170f, Paint().apply { color = Color.parseColor("#FFD95826") })
            drawCircle(256f, 256f, 90f, Paint().apply { color = Color.WHITE })
        }
        return bmp
    }

    // ---- the screens -------------------------------------------------------------------------

    @Test fun studioEmpty() = shot("studio-empty") {
        StudioScreen(StudioUiState(), {}, {}, {}, {})
    }

    @Test fun studioEmptyAr() = shot("studio-empty", arabic = true) {
        StudioScreen(StudioUiState(), {}, {}, {}, {})
    }

    @Test fun studioActive() = shot("studio-active") {
        StudioScreen(
            StudioUiState(packName = "Reactions", stickerCount = 5, whatsAppVersion = "2.26.50.2"),
            {}, {}, {}, {},
        )
    }

    @Test fun studioActiveAr() = shot("studio-active", arabic = true) {
        StudioScreen(
            StudioUiState(packName = "Reactions", stickerCount = 5, whatsAppVersion = "2.26.50.2"),
            {}, {}, {}, {},
        )
    }

    @Test fun packsEmpty() = shot("packs-empty") {
        PacksScreen(emptyList(), installed, { _, _, _ -> }, {}, {}, {}, {}, {}, {})
    }

    @Test fun packsEmptyAr() = shot("packs-empty", arabic = true) {
        PacksScreen(emptyList(), installed, { _, _, _ -> }, {}, {}, {}, {}, {}, {})
    }

    @Test fun packsList() = shot("packs-list") {
        PacksScreen(
            packs = listOf(
                pack("p1", "Reactions", "Ziad Yahya", 5),
                pack("p2", "Cats", "Ziad Yahya", 2),
            ),
            whatsAppStatus = installed,
            onCreatePack = { _, _, _ -> },
            onDeletePack = {},
            onDeleteSticker = {},
            onPlayStickerSound = {},
            onExportPack = {},
            onLoadStarters = {},
            onAddStickerToPack = {},
        )
    }

    @Test fun packsListAr() = shot("packs-list", arabic = true) {
        PacksScreen(
            packs = listOf(
                pack("p1", "Reactions", "Ziad Yahya", 5),
                pack("p2", "Cats", "Ziad Yahya", 2),
            ),
            whatsAppStatus = installed,
            onCreatePack = { _, _, _ -> },
            onDeletePack = {},
            onDeleteSticker = {},
            onPlayStickerSound = {},
            onExportPack = {},
            onLoadStarters = {},
            onAddStickerToPack = {},
        )
    }

    @Test fun audioIdle() = shot("audio-idle") {
        AudioStudioScreen(AudioStudioState(), false, {}, {}, {}, {}, {}, { it }, {}, {}, {})
    }

    @Test fun audioIdleAr() = shot("audio-idle", arabic = true) {
        AudioStudioScreen(AudioStudioState(), false, {}, {}, {}, {}, {}, { it }, {}, {}, {})
    }

    @Test fun audioTrack() = shot("audio-track") {
        AudioStudioScreen(
            AudioStudioState(
                pcm48k = ShortArray(4800),
                waveform = List(64) { i -> 0.2f + 0.8f * kotlin.math.abs(kotlin.math.sin(i / 6.0)).toFloat() },
                durationMs = 2_500,
                startMs = 0,
                endMs = 2_500,
            ),
            false, {}, {}, {}, {}, {}, { it }, {}, {}, {},
        )
    }

    @Test fun audioTrackAr() = shot("audio-track", arabic = true) {
        AudioStudioScreen(
            AudioStudioState(
                pcm48k = ShortArray(4800),
                waveform = List(64) { i -> 0.2f + 0.8f * kotlin.math.abs(kotlin.math.sin(i / 6.0)).toFloat() },
                durationMs = 2_500,
                startMs = 0,
                endMs = 2_500,
            ),
            false, {}, {}, {}, {}, {}, { it }, {}, {}, {},
        )
    }

    @Test fun settings() = shot("settings") {
        SettingsScreen(
            settings = UserSettings(
                language = AppLanguage.ENGLISH,
                themeMode = AppThemeMode.SYSTEM,
            ),
            whatsAppStatus = installed,
            activeCodec = AudioCodecType.OPUS,
            onLanguageChange = {},
            onThemeChange = {},
            onDefaultWhiteStrokeChange = {},
            onDefaultNormalizeChange = {},
            onSweepCache = {},
        )
    }

    @Test fun settingsAr() = shot("settings", arabic = true) {
        SettingsScreen(
            settings = UserSettings(
                language = AppLanguage.ARABIC,
                themeMode = AppThemeMode.SYSTEM,
            ),
            whatsAppStatus = installed,
            activeCodec = AudioCodecType.OPUS,
            onLanguageChange = {},
            onThemeChange = {},
            onDefaultWhiteStrokeChange = {},
            onDefaultNormalizeChange = {},
            onSweepCache = {},
        )
    }

    private fun editorState(): EditorUiState {
        val bmp = previewBitmap()
        return EditorUiState(
            source = StickerMediaSource.Video(android.net.Uri.EMPTY, 3_000L),
            sourceDurationMs = 3_000L,
            sourcePreviewBitmap = bmp,
            filmstrip = List(8) { bmp },
            playheadMs = 1_200L,
            audioWaveform = List(48) { i -> 0.2f + 0.8f * kotlin.math.abs(kotlin.math.sin(i / 5.0)).toFloat() },
            current = EditorSnapshot(startMs = 0L, endMs = 3_000L),
            estimatedBytes = 90_000,
        )
    }

    @Test fun editor() = shot("editor") {
        StickerEditorScreen(
            state = editorState(),
            packs = listOf(pack("p1", "Reactions", "Ziad Yahya", 5)),
            onBack = {}, onPickVideo = {}, onPickImage = {}, onImportAudio = {},
            onOpenMicRecorder = {}, onUpdate = { _, _, _ -> }, onUndo = {}, onRedo = {},
            onJumpHistory = {}, onScrub = {}, onStepFrame = {}, onTogglePlay = {},
            onToggleLoop = {}, onEncodePreview = {}, onCancelEncoding = {},
            onDismissPreview = {}, onPlayPreviewAudio = {}, onSaveToPack = {},
        )
    }

    @Test fun editorAr() = shot("editor", arabic = true) {
        StickerEditorScreen(
            state = editorState(),
            packs = listOf(pack("p1", "Reactions", "Ziad Yahya", 5)),
            onBack = {}, onPickVideo = {}, onPickImage = {}, onImportAudio = {},
            onOpenMicRecorder = {}, onUpdate = { _, _, _ -> }, onUndo = {}, onRedo = {},
            onJumpHistory = {}, onScrub = {}, onStepFrame = {}, onTogglePlay = {},
            onToggleLoop = {}, onEncodePreview = {}, onCancelEncoding = {},
            onDismissPreview = {}, onPlayPreviewAudio = {}, onSaveToPack = {},
        )
    }

    private fun encodedSample(): EncodedStickerResult {
        val frames = List(6) { previewBitmap() }
        return EncodedStickerResult(
            imageBytes = ByteArray(41_000) { (it % 251).toByte() },
            imageFileName = "sticker.webp",
            isAnimated = true,
            audioResult = EncodedAudioResult(
                bytes = ByteArray(11_500) { (it % 241).toByte() },
                codec = AudioCodecType.OPUS,
                fileName = "sticker.opus",
                durationMs = 2_500L,
                sampleCount = 120_000,
            ),
            actualFps = 15,
            actualQuality = 82,
            durationMs = 2_500,
            tradeOffApplied = false,
            previewFrames = frames,
            previewFrameDurationsMs = List(frames.size) { 66 },
            validationReport = WhatsAppValidator.ValidationReport(emptyList()),
        )
    }

    @Test fun exportSheet() = shot("export-sheet") {
        RealEncodePreviewSheet(
            encoded = encodedSample(),
            packs = listOf(pack("p1", "Reactions", "Ziad Yahya", 5)),
            selectedPackId = "p1",
            onReplayAudio = {},
            onConfirmAdd = {},
            onDismiss = {},
        )
    }

    @Test fun exportSheetAr() = shot("export-sheet", arabic = true) {
        RealEncodePreviewSheet(
            encoded = encodedSample(),
            packs = listOf(pack("p1", "Reactions", "Ziad Yahya", 5)),
            selectedPackId = "p1",
            onReplayAudio = {},
            onConfirmAdd = {},
            onDismiss = {},
        )
    }

    @Test fun settingsAbout() = shot("settings-about", swipes = 3) {
        SettingsScreen(
            settings = UserSettings(language = AppLanguage.ENGLISH, themeMode = AppThemeMode.SYSTEM),
            whatsAppStatus = installed,
            activeCodec = AudioCodecType.OPUS,
            onLanguageChange = {},
            onThemeChange = {},
            onDefaultWhiteStrokeChange = {},
            onDefaultNormalizeChange = {},
            onSweepCache = {},
        )
    }

    @Test fun settingsAboutAr() = shot("settings-about", arabic = true, swipes = 3) {
        SettingsScreen(
            settings = UserSettings(language = AppLanguage.ARABIC, themeMode = AppThemeMode.SYSTEM),
            whatsAppStatus = installed,
            activeCodec = AudioCodecType.OPUS,
            onLanguageChange = {},
            onThemeChange = {},
            onDefaultWhiteStrokeChange = {},
            onDefaultNormalizeChange = {},
            onSweepCache = {},
        )
    }
}
