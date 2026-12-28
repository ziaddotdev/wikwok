package com.ziadev.wikwok

import android.Manifest
import android.content.res.Configuration
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Collections
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Collections
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.Alignment
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import kotlinx.coroutines.delay
import com.ziadev.wikwok.data.AppLanguage
import com.ziadev.wikwok.data.AppThemeMode
import com.ziadev.wikwok.media.WhatsAppHelper
import com.ziadev.wikwok.app.AudioStudioScreen
import com.ziadev.wikwok.app.StudioScreen
import com.ziadev.wikwok.app.StudioUiState
import com.ziadev.wikwok.app.PacksScreen
import com.ziadev.wikwok.app.SettingsScreen
import com.ziadev.wikwok.app.SplitScreen
import com.ziadev.wikwok.ui.screens.StickerEditorScreen
import com.ziadev.wikwok.ui.state.UiEvent
import com.ziadev.wikwok.ui.state.WikwokViewModel
import com.ziadev.wikwok.ui.theme.WikwokTheme
import java.util.Locale

private object Routes {
    const val STUDIO = "studio"
    const val PACKS = "packs"
    const val AUDIO = "audio"
    const val SETTINGS = "settings"
    const val EDITOR = "editor"
    const val SPLIT = "split"
}

private data class NavTab(
    val route: String,
    val labelRes: Int,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector,
)

class MainActivity : ComponentActivity() {

    private val viewModel: WikwokViewModel by viewModels {
        object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T {
                val app = application as WikwokApp
                return WikwokViewModel(app, app.container) as T
            }
        }
    }

    private var attachStudioAudioOnNextImage = false

    private var videoPickStartMs = 0L

    private val videoPicker = registerForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        android.util.Log.i(
            "WIKWOK_T",
            "picker_return t=${android.os.SystemClock.elapsedRealtime()} " +
                "dt=${android.os.SystemClock.elapsedRealtime() - videoPickStartMs} " +
                "picked=${uri != null}",
        )
        if (uri != null) viewModel.loadVideo(uri)
    }

    private val imagePicker = registerForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) {
            val attach = attachStudioAudioOnNextImage
            attachStudioAudioOnNextImage = false
            viewModel.loadImageOrGif(uri, attachAudioFromStudio = attach)
        }
    }

    private val editorAudioPicker = registerForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) viewModel.importAudioIntoEditor(uri)
    }

    private val micPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) viewModel.startMicRecordingWithCountdown()
    }

    private val studioAudioPicker = registerForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) viewModel.loadAudioIntoStudio(uri)
    }

    private val waExportLauncher = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        // Return cleanly from WhatsApp add-pack prompt
    }

    override fun onResume() {
        super.onResume()
        viewModel.refreshWhatsAppStatus()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        setContent {
            val settings by viewModel.settings.collectAsStateWithLifecycle()
            val darkTheme = when (settings.themeMode) {
                AppThemeMode.SYSTEM -> isSystemInDarkTheme()
                AppThemeMode.LIGHT -> false
                AppThemeMode.DARK -> true
            }

            // Live Locale + RTL / LTR switching
            val baseContext = LocalContext.current
            val baseConfig = LocalConfiguration.current
            val localizedContext = remember(settings.language, baseConfig) {
                when (settings.language) {
                    AppLanguage.SYSTEM -> baseContext
                    AppLanguage.ENGLISH -> {
                        val cfg = Configuration(baseConfig)
                        cfg.setLocale(Locale.ENGLISH)
                        baseContext.createConfigurationContext(cfg)
                    }
                    AppLanguage.ARABIC -> {
                        val cfg = Configuration(baseConfig)
                        cfg.setLocale(Locale("ar"))
                        baseContext.createConfigurationContext(cfg)
                    }
                }
            }
            val layoutDirection = when (settings.language) {
                AppLanguage.ARABIC -> LayoutDirection.Rtl
                AppLanguage.ENGLISH -> LayoutDirection.Ltr
                AppLanguage.SYSTEM -> LocalLayoutDirection.current
            }

            CompositionLocalProvider(
                LocalContext provides localizedContext,
                LocalLayoutDirection provides layoutDirection,
            ) {
                WikwokTheme(darkTheme = darkTheme) {
                    Box(modifier = Modifier.fillMaxSize()) {
                    WikwokRoot(
                        viewModel = viewModel,
                        onPickVideo = {
                            videoPickStartMs = android.os.SystemClock.elapsedRealtime()
                            android.util.Log.i("WIKWOK_T", "tap t=$videoPickStartMs")
                            videoPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly))
                        },
                        onPickImage = { attachStudioAudio ->
                            attachStudioAudioOnNextImage = attachStudioAudio
                            imagePicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                        },
                        onPickEditorAudio = { editorAudioPicker.launch("audio/*") },
                        onPickStudioAudio = { studioAudioPicker.launch("audio/*") },
                        onRequestMicPermission = {
                            micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                        },
                        onLaunchWhatsApp = { packId, packName, pkg ->
                            runCatching {
                                waExportLauncher.launch(
                                    WhatsAppHelper.buildEnableStickerPackIntent(this@MainActivity, packId, packName, pkg)
                                )
                            }
                        },
                    )
                        if (savedInstanceState == null) {
                            WordmarkVeil()
                        }
                    }
                }
            }
        }
    }
}

/**
 * The wordmark, for a cold start only. It sits over the first frame for a moment so the app
 * arrives with a name instead of a flash of half-built UI, then gets out of the way. A
 * configuration change rebuilds the activity but keeps the saved state, so it never replays.
 */
@Composable
private fun WordmarkVeil() {
    var visible by remember { mutableStateOf(true) }
    LaunchedEffect(Unit) {
        delay(700)
        visible = false
    }
    AnimatedVisibility(visible = visible, enter = fadeIn(), exit = fadeOut()) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.background),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = stringResource(R.string.app_name),
                style = MaterialTheme.typography.displaySmall,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.primary,
            )
        }
    }
}

@Composable
private fun WikwokRoot(
    viewModel: WikwokViewModel,
    onPickVideo: () -> Unit,
    onPickImage: (attachStudioAudio: Boolean) -> Unit,
    onPickEditorAudio: () -> Unit,
    onPickStudioAudio: () -> Unit,
    onRequestMicPermission: () -> Unit,
    onLaunchWhatsApp: (packId: String, packName: String, targetPackage: String?) -> Unit,
) {
    val navController = rememberNavController()
    val backStack by navController.currentBackStackEntryAsState()
    val currentRoute = backStack?.destination?.route ?: Routes.STUDIO
    val snackbarHostState = remember { SnackbarHostState() }

    val packs by viewModel.packs.collectAsStateWithLifecycle()
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val waStatus by viewModel.whatsAppStatus.collectAsStateWithLifecycle()
    val editorState by viewModel.editorState.collectAsStateWithLifecycle()
    val audioState by viewModel.audioState.collectAsStateWithLifecycle()
    val splitPlan by viewModel.splitPlan.collectAsStateWithLifecycle()

    var oldWaConfirm by remember { mutableStateOf<UiEvent.ConfirmOldWhatsApp?>(null) }

    LaunchedEffect(viewModel) {
        viewModel.events.collect { event ->
            when (event) {
                is UiEvent.Toast -> snackbarHostState.showSnackbar(event.message)
                is UiEvent.LaunchWhatsAppPack -> {
                    onLaunchWhatsApp(event.packId, event.packName, event.targetPackage)
                }
                is UiEvent.ConfirmOldWhatsApp -> oldWaConfirm = event
                UiEvent.OpenEditor -> {
                    navController.navigate(Routes.EDITOR) {
                        launchSingleTop = true
                    }
                }
                UiEvent.OpenSplit -> {
                    navController.navigate(Routes.SPLIT) {
                        launchSingleTop = true
                    }
                }
                UiEvent.SplitDone -> {
                    navController.navigate(Routes.PACKS) {
                        popUpTo(Routes.STUDIO) { saveState = true }
                        launchSingleTop = true
                        restoreState = true
                    }
                }
            }
        }
    }

    val tabs = remember {
        listOf(
            NavTab(Routes.STUDIO, R.string.nav_studio, Icons.Rounded.AutoAwesome, Icons.Outlined.AutoAwesome),
            NavTab(Routes.PACKS, R.string.nav_packs, Icons.Rounded.Collections, Icons.Outlined.Collections),
            NavTab(Routes.AUDIO, R.string.nav_audio, Icons.Rounded.Mic, Icons.Outlined.Mic),
            NavTab(Routes.SETTINGS, R.string.nav_settings, Icons.Rounded.Settings, Icons.Outlined.Settings),
        )
    }

    Scaffold(
        modifier = Modifier.fillMaxSize(),
        snackbarHost = { SnackbarHost(snackbarHostState) },
        bottomBar = {
            if (currentRoute != Routes.EDITOR) {
                NavigationBar(tonalElevation = 3.dp) {
                    tabs.forEach { tab ->
                        val selected = currentRoute == tab.route
                        NavigationBarItem(
                            selected = selected,
                            onClick = {
                                if (!selected) {
                                    navController.navigate(tab.route) {
                                        popUpTo(Routes.STUDIO) { saveState = true }
                                        launchSingleTop = true
                                        restoreState = true
                                    }
                                }
                            },
                            icon = {
                                Icon(
                                    if (selected) tab.selectedIcon else tab.unselectedIcon,
                                    contentDescription = stringResource(tab.labelRes),
                                )
                            },
                            label = { Text(stringResource(tab.labelRes)) },
                        )
                    }
                }
            }
        },
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(bottom = innerPadding.calculateBottomPadding(), top = innerPadding.calculateTopPadding()),
        ) {
            NavHost(navController = navController, startDestination = Routes.STUDIO) {
                composable(Routes.STUDIO) {
                    val activePack = packs.firstOrNull()
                    StudioScreen(
                        state = StudioUiState(
                            packName = activePack?.pack?.name.orEmpty(),
                            stickerCount = activePack?.stickers?.size ?: 0,
                            minStickers = 3,
                            whatsAppInstalled = waStatus.isInstalled,
                            whatsAppVersion = waStatus.versionName.orEmpty(),
                            whatsAppSupportsSound = waStatus.supportsSoundStickers,
                        ),
                        onPickVideo = onPickVideo,
                        onPickImage = { onPickImage(false) },
                        onRecordAudio = { navController.navigate(Routes.AUDIO) },
                        onOpenPacks = { navController.navigate(Routes.PACKS) },
                    )
                }
                composable(Routes.PACKS) {
                    PacksScreen(
                        packs = packs,
                        whatsAppStatus = waStatus,
                        onCreatePack = viewModel::createPack,
                        onDeletePack = viewModel::deletePack,
                        onDeleteSticker = viewModel::deleteSticker,
                        onPlayStickerSound = viewModel::playSavedStickerAudio,
                        onExportPack = { packId -> viewModel.exportPackToWhatsApp(packId) },
                        onLoadStarters = viewModel::loadStarterPack,
                        onAddStickerToPack = { packId ->
                            viewModel.selectTargetPack(packId)
                            onPickVideo()
                        },
                    )
                }
                composable(Routes.AUDIO) {
                    AudioStudioScreen(
                        state = audioState,
                        hasActiveEditorSource = editorState.source != null,
                        onStartRecording = viewModel::startMicRecordingWithCountdown,
                        onStopRecording = viewModel::stopMicRecording,
                        onImportAudio = onPickStudioAudio,
                        onLoadTestChime = viewModel::loadTestChimeIntoStudio,
                        onPreview = viewModel::previewAudioStudio,
                        onUpdate = viewModel::updateAudioStudio,
                        onUseWithNewImage = { onPickImage(true) },
                        onAttachToEditor = viewModel::attachStudioAudioToEditor,
                        onRequestMicPermission = onRequestMicPermission,
                    )
                }
                composable(Routes.SETTINGS) {
                    SettingsScreen(
                        settings = settings,
                        whatsAppStatus = waStatus,
                        activeCodec = editorState.activeCodec,
                        onLanguageChange = viewModel::setLanguage,
                        onThemeChange = viewModel::setThemeMode,
                        onDefaultWhiteStrokeChange = viewModel::setDefaultWhiteStroke,
                        onDefaultNormalizeChange = viewModel::setDefaultNormalizeAudio,
                        onSweepCache = viewModel::sweepCacheNow,
                    )
                }
                composable(Routes.SPLIT) {
                    val plan = splitPlan
                    if (plan != null) {
                        SplitScreen(
                            plan = plan,
                            onToggleSegment = viewModel::toggleSplitSegment,
                            onCommit = viewModel::commitSplit,
                            onCancel = {
                                viewModel.cancelSplit()
                                navController.popBackStack()
                            },
                        )
                    }
                }
                composable(Routes.EDITOR) {
                    StickerEditorScreen(
                        state = editorState,
                        packs = packs,
                        onBack = {
                            viewModel.stopPlayback()
                            navController.popBackStack()
                        },
                        onPickVideo = onPickVideo,
                        onPickImage = { onPickImage(false) },
                        onImportAudio = onPickEditorAudio,
                        onOpenMicRecorder = { navController.navigate(Routes.AUDIO) },
                        onUpdate = viewModel::updateEditor,
                        onUndo = viewModel::undo,
                        onRedo = viewModel::redo,
                        onJumpHistory = viewModel::jumpToHistory,
                        onScrub = viewModel::scrubTo,
                        onStepFrame = viewModel::stepFrame,
                        onTogglePlay = viewModel::toggleEditorPlayback,
                        onToggleLoop = viewModel::toggleLoop,
                        onEncodePreview = viewModel::encodeForPreview,
                        onCancelEncoding = viewModel::cancelEncoding,
                        onDismissPreview = viewModel::dismissPreview,
                        onPlayPreviewAudio = viewModel::playEncodedPreviewAudio,
                        onSaveToPack = viewModel::savePreviewToPack,
                    )
                }
            }
        }
    }

    oldWaConfirm?.let { warn ->
        AlertDialog(
            onDismissRequest = { oldWaConfirm = null },
            title = { Text(stringResource(R.string.packs_export_old_wa_title)) },
            text = { Text(stringResource(R.string.packs_export_old_wa_body, warn.versionName)) },
            confirmButton = {
                Button(onClick = {
                    val id = warn.packId
                    oldWaConfirm = null
                    viewModel.exportPackToWhatsApp(id, ignoreOldVersionWarning = true)
                }) { Text(stringResource(R.string.packs_export_anyway)) }
            },
            dismissButton = {
                TextButton(onClick = { oldWaConfirm = null }) { Text(stringResource(R.string.cancel)) }
            },
        )
    }
}
