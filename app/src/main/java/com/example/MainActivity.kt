package com.example

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.lifecycle.ViewModelProvider
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.example.ui.components.VoiceCommandDialog
import com.example.ui.screens.AiModeScreen
import com.example.ui.screens.ExportScreen
import com.example.ui.screens.HomeScreen
import com.example.ui.screens.ManualEditorScreen
import com.example.ui.screens.PreviewScreen
import com.example.ui.screens.ReviewScreen
import com.example.ui.theme.GolpokarTheme
import com.example.viewmodel.StudioViewModel

object Routes {
    const val HOME = "home"
    const val AI_MODE = "ai_mode"
    const val REVIEW = "review"
    const val MANUAL_EDITOR = "manual_editor"
    const val PREVIEW = "preview"
    const val EXPORT = "export"
}

class MainActivity : ComponentActivity() {

    private lateinit var viewModel: StudioViewModel

    private val importJsonLauncher = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null && ::viewModel.isInitialized) {
            viewModel.importProjectJson(uri)
        }
    }

    private val pickRefVideoLauncher = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null && ::viewModel.isInitialized) {
            viewModel.importReferenceVideo(uri)
        }
    }

    private val pickStyleImageLauncher = registerForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null && ::viewModel.isInitialized) {
            viewModel.importStyleImage(uri)
        }
    }

    private val pickFontLauncher = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null && ::viewModel.isInitialized) {
            viewModel.importCustomFont(uri)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // CRITICAL: Initialize Firebase App Check BEFORE setContent, ViewModels, or any Firebase.ai call.
        configureAppCheck(this, intent)

        enableEdgeToEdge()
        viewModel = ViewModelProvider(this)[StudioViewModel::class.java]

        setContent {
            val darkOverride by viewModel.darkThemeOverride.collectAsState()
            GolpokarTheme(
                darkTheme = darkOverride ?: androidx.compose.foundation.isSystemInDarkTheme()
            ) {
                GolpokarApp(
                    vm = viewModel,
                    onPickImportJson = {
                        importJsonLauncher.launch(arrayOf("application/json", "text/plain", "*/*"))
                    },
                    onPickRefVideo = {
                        pickRefVideoLauncher.launch(arrayOf("video/mp4", "video/*"))
                    },
                    onPickStyleImage = {
                        pickStyleImageLauncher.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                    },
                    onPickCustomFont = {
                        pickFontLauncher.launch(arrayOf("font/ttf", "font/otf", "application/x-font-ttf", "application/x-font-opentype", "*/*"))
                    }
                )
            }
        }
    }

    override fun onStop() {
        super.onStop()
        if (::viewModel.isInitialized) {
            viewModel.flushAutoSave()
            viewModel.pausePlayback()
        }
    }
}

@Composable
fun GolpokarApp(
    vm: StudioViewModel,
    onPickImportJson: () -> Unit,
    onPickRefVideo: () -> Unit = {},
    onPickStyleImage: () -> Unit = {},
    onPickCustomFont: () -> Unit = {}
) {
    val navController = rememberNavController()
    val snackbarHostState = remember { SnackbarHostState() }
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = backStackEntry?.destination?.route
    var showVoiceDialog by rememberSaveable { mutableStateOf(false) }

    val projects by vm.projects.collectAsState()
    val savedCharacters by vm.savedCharacters.collectAsState()
    val currentProject by vm.currentProject.collectAsState()
    val selectedSceneIndex by vm.selectedSceneIndex.collectAsState()
    val playbackTimeSec by vm.playbackTimeSec.collectAsState()
    val isPlaying by vm.isPlaying.collectAsState()
    val aiState by vm.aiState.collectAsState()
    val exportState by vm.exportState.collectAsState()
    val voiceStatus by vm.voiceStatus.collectAsState()
    val aiHelperLoading by vm.aiHelperLoading.collectAsState()
    val referenceAnalyzing by vm.referenceAnalyzing.collectAsState()
    val youtubeMetadata by vm.youtubeMetadata.collectAsState()
    val isRecording by vm.isRecording.collectAsState()
    val recordingTarget by vm.recordingTarget.collectAsState()
    val undoCount by vm.undoCount.collectAsState()
    val redoCount by vm.redoCount.collectAsState()
    val toastMessage by vm.toastMessage.collectAsState()
    val hasH264Encoder by vm.hasH264Encoder.collectAsState()
    val voiceCommandHistory by vm.voiceCommandHistory.collectAsState()
    val lastVoiceTrace by vm.lastVoiceTrace.collectAsState()
    val voiceResponseTtsEnabled by vm.voiceResponseTtsEnabled.collectAsState()
    val darkThemeOverride by vm.darkThemeOverride.collectAsState()
    val qualityReport by vm.qualityReport.collectAsState()
    val historyIntegrity by vm.historyIntegrity.collectAsState()
    val openHistoryNonce by vm.openHistoryNonce.collectAsState()
    val openSettingsNonce by vm.openSettingsNonce.collectAsState()
    val aiSessionNonce by vm.aiSessionNonce.collectAsState()
    val lastDirectorSummary by vm.lastDirectorSummary.collectAsState()
    val latestSeriesTitle = remember(currentProject.id, currentProject.scenes.size, projects) {
        currentProject.takeIf { it.scenes.isNotEmpty() }?.let { it.series?.seriesTitle?.ifBlank { null } ?: it.title.ifBlank { it.name } }
            ?: projects.firstOrNull { it.scenes.isNotEmpty() }?.let { it.series?.seriesTitle?.ifBlank { null } ?: it.title.ifBlank { it.name } }
            ?: ""
    }

    val diagnosticsText = remember(
        voiceStatus,
        hasH264Encoder,
        currentProject.id,
        currentProject.name,
        currentProject.scenes.size,
        currentProject.characters.size,
        projects.size,
        qualityReport?.score
    ) {
        vm.diagnosticsReport()
    }

    LaunchedEffect(toastMessage) {
        toastMessage?.let { msg ->
            snackbarHostState.showSnackbar(msg)
            vm.clearToast()
        }
    }

    Scaffold(
        snackbarHost = {
            SnackbarHost(
                hostState = snackbarHostState,
                modifier = Modifier.navigationBarsPadding()
            )
        },
        floatingActionButton = {
            if (currentRoute in setOf(Routes.HOME, Routes.AI_MODE, Routes.REVIEW, Routes.MANUAL_EDITOR, Routes.EXPORT)) {
                FloatingActionButton(
                    onClick = { showVoiceDialog = true },
                    modifier = Modifier
                        .navigationBarsPadding()
                        .testTag("voice_command_fab")
                ) {
                    Icon(Icons.Filled.Mic, contentDescription = "ভয়েস কমান্ড")
                }
            }
        }
    ) { innerPadding ->
        if (showVoiceDialog) {
            VoiceCommandDialog(
                onDismiss = { showVoiceDialog = false },
                onBeforeListen = { vm.stopPlaybackForVoiceInput() },
                commandHistory = voiceCommandHistory,
                lastTrace = lastVoiceTrace,
                ttsResponseEnabled = voiceResponseTtsEnabled,
                onToggleTtsResponse = vm::setVoiceResponseTtsEnabled,
                isTtsSpeaking = { vm.isVoiceSpeaking() },
                audioSessionManager = vm.audioSessionManager,
                onExecuteRecognition = { rec, confirmed ->
                    vm.executeVoiceCommandResult(
                        result = rec,
                        confirmed = confirmed,
                        onNavigate = { route ->
                            showVoiceDialog = false
                            when (route) {
                                "history" -> {
                                    vm.requestOpenHistory()
                                    navController.navigate(Routes.HOME) { launchSingleTop = true }
                                }
                                "settings" -> {
                                    vm.requestOpenSettings()
                                    navController.navigate(Routes.HOME) { launchSingleTop = true }
                                }
                                else -> navController.navigate(route) { launchSingleTop = true }
                            }
                        },
                        onStartAiStory = { cfg ->
                            showVoiceDialog = false
                            navController.navigate(Routes.AI_MODE)
                            vm.generateAiStory(cfg) {
                                navController.navigate(Routes.REVIEW) {
                                    popUpTo(Routes.AI_MODE) { inclusive = true }
                                }
                            }
                        },
                        onImportProject = {
                            showVoiceDialog = false
                            onPickImportJson()
                        },
                        onExportProject = {
                            showVoiceDialog = false
                        }
                    )
                },
                onExecuteCommand = { text, confirmed ->
                    vm.executeVoiceCommandOutcome(
                        rawText = text,
                        confirmed = confirmed,
                        onNavigate = { route ->
                            showVoiceDialog = false
                            when (route) {
                                "history" -> {
                                    vm.requestOpenHistory()
                                    navController.navigate(Routes.HOME) { launchSingleTop = true }
                                }
                                "settings" -> {
                                    vm.requestOpenSettings()
                                    navController.navigate(Routes.HOME) { launchSingleTop = true }
                                }
                                else -> navController.navigate(route) { launchSingleTop = true }
                            }
                        },
                        onStartAiStory = { cfg ->
                            showVoiceDialog = false
                            navController.navigate(Routes.AI_MODE)
                            vm.generateAiStory(cfg) {
                                navController.navigate(Routes.REVIEW) {
                                    popUpTo(Routes.AI_MODE) { inclusive = true }
                                }
                            }
                        },
                        onImportProject = {
                            showVoiceDialog = false
                            onPickImportJson()
                        },
                        onExportProject = {
                            showVoiceDialog = false
                        }
                    )
                }
            )
        }
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(bottom = innerPadding.calculateBottomPadding())
        ) {
            NavHost(
                navController = navController,
                startDestination = Routes.HOME
            ) {
                composable(Routes.HOME) {
                    HomeScreen(
                        projects = projects,
                        diagnosticsText = diagnosticsText,
                        onOpenAiMode = {
                            vm.startNewAiStorySession()
                            navController.navigate(Routes.AI_MODE)
                        },
                        onOpenManualMode = {
                            navController.navigate(Routes.MANUAL_EDITOR)
                        },
                        onCreateNewProject = {
                            vm.createNewManualProject()
                            navController.navigate(Routes.MANUAL_EDITOR)
                        },
                        onOpenProject = { proj ->
                            vm.openProject(proj)
                            navController.navigate(if (proj.sourceMode == "ai") Routes.REVIEW else Routes.MANUAL_EDITOR)
                        },
                        onRenameProject = vm::renameProject,
                        onDuplicateProject = vm::duplicateProject,
                        onDeleteProject = vm::deleteProject,
                        onImportJson = onPickImportJson,
                        onOpenVoiceCommand = { showVoiceDialog = true },
                        themeModeLabel = when (darkThemeOverride) {
                            true -> "ডার্ক"
                            false -> "লাইট"
                            null -> "সিস্টেম"
                        },
                        onCycleTheme = vm::cycleThemeMode,
                        historyIntegrity = historyIntegrity,
                        onPreviewProject = { proj ->
                            vm.openProject(proj)
                            navController.navigate(Routes.PREVIEW)
                        },
                        onExportProject = { proj ->
                            vm.openProject(proj)
                            navController.navigate(Routes.EXPORT)
                        },
                        onContinueNextEpisode = { proj ->
                            vm.continueNextEpisodeFromProject(proj) { nextCfg ->
                                navController.navigate(Routes.AI_MODE)
                                vm.generateAiStory(nextCfg) {
                                    navController.navigate(Routes.REVIEW) {
                                        popUpTo(Routes.AI_MODE) { inclusive = true }
                                    }
                                }
                            }
                        },
                        onRescanIntegrity = vm::scanHistoryIntegrity,
                        openHistoryNonce = openHistoryNonce,
                        openSettingsNonce = openSettingsNonce,
                        ttsResponseEnabled = voiceResponseTtsEnabled,
                        onToggleTtsResponse = vm::setVoiceResponseTtsEnabled,
                        visualStyle = currentProject.settings.visualStyle,
                        onChangeVisualStyle = { st -> vm.updateSettings { it.copy(visualStyle = st) } },
                        renderQuality = currentProject.settings.renderQuality,
                        onChangeRenderQuality = { q -> vm.updateSettings { it.copy(renderQuality = q) } },
                        aspectRatio = currentProject.settings.aspectRatio,
                        onChangeAspectRatio = { r -> vm.updateSettings { it.copy(aspectRatio = r) } }
                    )
                }

                composable(Routes.AI_MODE) {
                    AiModeScreen(
                        aiState = aiState,
                        referenceAssets = currentProject.references,
                        referenceAnalyzing = referenceAnalyzing,
                        onBack = { navController.popBackStack() },
                        onGenerate = { config ->
                            vm.generateAiStory(config) {
                                navController.navigate(Routes.REVIEW) {
                                    popUpTo(Routes.AI_MODE) { inclusive = true }
                                }
                            }
                        },
                        onCancel = vm::cancelAiGeneration,
                        onRetryReset = vm::resetAiState,
                        onPickReferenceVideo = onPickRefVideo,
                        onPickStyleImage = onPickStyleImage,
                        onPickCustomFont = onPickCustomFont,
                        onAnalyzeReferenceVideo = vm::analyzeCurrentReferenceVideo,
                        onClearReference = vm::clearReference,
                        sessionNonce = aiSessionNonce,
                        onNewStory = vm::startNewAiStorySession,
                        latestSeriesTitle = latestSeriesTitle
                    )
                }

                composable(Routes.REVIEW) {
                    ReviewScreen(
                        project = currentProject,
                        isLoading = aiHelperLoading,
                        bengaliTypeface = vm.activeTypeface(),
                        onBack = { navController.popBackStack() },
                        onEditManual = { navController.navigate(Routes.MANUAL_EDITOR) },
                        onPreview = { navController.navigate(Routes.PREVIEW) },
                        onExport = { navController.navigate(Routes.EXPORT) },
                        onRegenerateAll = {
                            vm.startNewAiStorySession()
                            navController.navigate(Routes.AI_MODE)
                        },
                        onRegenerateScene = vm::regenerateScene,
                        qualityReport = qualityReport,
                        onRunQualityCheck = { vm.runQualityCheck() },
                        onRegenerateBackground = vm::regenerateSceneBackground,
                        onRegenerateCharacterLook = vm::regenerateCharacterLook,
                        onRegenerateCharacterVoice = vm::regenerateCharacterVoice,
                        directorSummary = lastDirectorSummary,
                        onSaveStory = vm::saveCurrentProjectNow
                    )
                }

                composable(Routes.MANUAL_EDITOR) {
                    ManualEditorScreen(
                        project = currentProject,
                        savedCharacters = savedCharacters,
                        selectedSceneIndex = selectedSceneIndex,
                        voiceStatus = voiceStatus,
                        aiHelperLoading = aiHelperLoading,
                        isRecording = isRecording,
                        recordingTarget = recordingTarget,
                        undoCount = undoCount,
                        redoCount = redoCount,
                        vm = vm,
                        onBack = { navController.popBackStack() },
                        onOpenPreview = { navController.navigate(Routes.PREVIEW) },
                        onOpenExport = { navController.navigate(Routes.EXPORT) }
                    )
                }

                composable(Routes.PREVIEW) {
                    val sceneAtTime = vm.resolveSceneAtTime(playbackTimeSec)
                    PreviewScreen(
                        project = currentProject,
                        playbackTimeSec = playbackTimeSec,
                        isPlaying = isPlaying,
                        sceneAtTime = sceneAtTime,
                        bengaliTypeface = vm.activeTypeface(),
                        onTogglePlay = vm::togglePlayPause,
                        onStop = vm::stopPlayback,
                        onSeek = vm::seekTo,
                        onStepScene = vm::stepScene,
                        onToggleAspectRatio = {
                            vm.updateSettings { s ->
                                s.copy(aspectRatio = if (s.aspectRatio == "9:16") "16:9" else "9:16")
                            }
                        },
                        onToggleCaptions = {
                            vm.updateSettings { s -> s.copy(captionOn = !s.captionOn) }
                        },
                        onBack = { navController.popBackStack() },
                        onEdit = { navController.navigate(Routes.MANUAL_EDITOR) },
                        onExport = { navController.navigate(Routes.EXPORT) },
                        onOpenVoiceCommand = { showVoiceDialog = true }
                    )
                }

                composable(Routes.EXPORT) {
                    ExportScreen(
                        project = currentProject,
                        exportState = exportState,
                        youtubeMetadata = youtubeMetadata,
                        aiHelperLoading = aiHelperLoading,
                        diagnosticsText = diagnosticsText,
                        onBack = { navController.popBackStack() },
                        onChangeQuality = { q -> vm.updateSettings { it.copy(renderQuality = q) } },
                        onChangeAspect = { r -> vm.updateSettings { it.copy(aspectRatio = r) } },
                        onExportMp4 = vm::exportMp4,
                        onCancelExport = vm::cancelExport,
                        onExportThumb = vm::exportThumbnail,
                        onExportText = vm::exportTextArtifact,
                        onGenerateYoutubeMeta = vm::generateYoutubeMetadata,
                        qualityReport = qualityReport,
                        onRunQualityCheck = { vm.runQualityCheck() }
                    )
                }
            }
        }
    }
}
