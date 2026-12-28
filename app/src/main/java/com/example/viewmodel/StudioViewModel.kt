package com.example.viewmodel

import android.app.Application
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Typeface
import android.net.Uri
import androidx.core.content.res.ResourcesCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.R
import com.example.ai.AiOrchestrator
import com.example.ai.FirebaseAiStoryProvider
import com.example.ai.StoryAiProvider
import com.example.ai.VideoRenderEngine
import com.example.ai.VoiceProvider
import com.example.ai.VoiceStatus
import com.example.data.ProjectCodec
import com.example.data.ProjectVersionEntity
import com.example.data.ScriptParser
import com.example.data.StudioRepository
import com.example.domain.AiGenerationState
import com.example.domain.AiModeConfig
import com.example.domain.CartoonProject
import com.example.domain.CartoonScene
import com.example.domain.Catalogs
import com.example.domain.CharacterProfile
import com.example.domain.DialogueLine
import com.example.domain.ExportState
import com.example.domain.ProjectSettings
import com.example.domain.StickerItem
import com.example.domain.newId
import com.example.engine.AudioRecorderHelper
import com.example.engine.AudioSessionManager
import com.example.engine.AudioSessionSnapshot
import com.example.engine.AudioTimelinePlayer
import com.example.engine.AudioWaveformEngine
import com.example.engine.BgRemover
import com.example.engine.CartoonCanvasRenderer
import com.example.engine.CompoundVoiceSplitter
import com.example.engine.CreativeDiversityDirector
import com.example.engine.FocusPurpose
import com.example.engine.MoodBgmPreviewPlayer
import com.example.engine.Mp4VideoExporter
import com.example.engine.NaturalStoryPromptParser
import com.example.engine.QualityCheckEngine
import com.example.engine.QualityReport
import com.example.engine.SeriesContinuityBuilder
import com.example.engine.SynthSfxPlayer
import com.example.engine.TtsVoiceProvider
import com.example.engine.UnifiedPipelineStages
import com.example.engine.VoiceCommand
import com.example.engine.VoiceCommandOutcome
import com.example.engine.VoiceCommandParser
import com.example.engine.VoiceHistoryEntry
import com.example.engine.VoicePipelineTrace
import com.example.engine.VoiceProfileResolver
import com.example.engine.VoiceRecognitionResult
import com.example.engine.VoiceSessionState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.cancel
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean

class StudioViewModel(
    application: Application,
    private val repository: StudioRepository,
    private val aiProvider: StoryAiProvider = FirebaseAiStoryProvider(application),
    private val voiceProvider: VoiceProvider = TtsVoiceProvider(application),
    private val videoEngine: VideoRenderEngine? = null
) : AndroidViewModel(application) {

    /**
     * Required by ViewModelProvider.AndroidViewModelFactory reflection on app launch.
     * Without this explicit 1-arg constructor, launching MainActivity throws NoSuchMethodException.
     */
    constructor(application: Application) : this(
        application = application,
        repository = StudioRepository(application),
        aiProvider = FirebaseAiStoryProvider(application),
        voiceProvider = TtsVoiceProvider(application),
        videoEngine = null
    )

    val bengaliTypeface: Typeface? = try {
        ResourcesCompat.getFont(application, R.font.noto_sans_bengali)
    } catch (_: Exception) {
        null
    }

    val audioSessionManager = AudioSessionManager(application)
    val audioSessionState: StateFlow<AudioSessionSnapshot> = audioSessionManager.snapshot

    private val aiOrchestrator: AiOrchestrator = (aiProvider as? AiOrchestrator)
        ?: AiOrchestrator(primaryStoryProvider = aiProvider, defaultMaxRetriesPerProvider = 0)
    private val activeAi: StoryAiProvider = aiOrchestrator
    private val activeVideoEngine: VideoRenderEngine = videoEngine ?: Mp4VideoExporter(bengaliTypeface)
    private val recorder = AudioRecorderHelper(application, audioSessionManager)
    private val bgmPlayer = AudioTimelinePlayer()
    private val moodBgmPlayer = MoodBgmPreviewPlayer()
    private val voicePlayer = AudioTimelinePlayer()

    val projects: StateFlow<List<CartoonProject>> = repository.projectsFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val savedCharacters: StateFlow<List<CharacterProfile>> = repository.savedCharactersFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private val _projectVersions = MutableStateFlow<List<ProjectVersionEntity>>(emptyList())
    val projectVersions: StateFlow<List<ProjectVersionEntity>> = _projectVersions.asStateFlow()
    private var versionsObserveJob: Job? = null
    private var lastVersionJob: Job? = null

    val voiceStatus: StateFlow<VoiceStatus> = voiceProvider.status

    private val _currentProject = MutableStateFlow(ProjectCodec.createStarterProject())
    val currentProject: StateFlow<CartoonProject> = _currentProject.asStateFlow()

    private val _selectedSceneIndex = MutableStateFlow(0)
    val selectedSceneIndex: StateFlow<Int> = _selectedSceneIndex.asStateFlow()

    private val _playbackTimeSec = MutableStateFlow(0f)
    val playbackTimeSec: StateFlow<Float> = _playbackTimeSec.asStateFlow()

    private val _isPlaying = MutableStateFlow(false)
    val isPlaying: StateFlow<Boolean> = _isPlaying.asStateFlow()

    private val _aiState = MutableStateFlow<AiGenerationState>(AiGenerationState.Idle)
    val aiState: StateFlow<AiGenerationState> = _aiState.asStateFlow()

    private val _exportState = MutableStateFlow<ExportState>(ExportState.Idle)
    val exportState: StateFlow<ExportState> = _exportState.asStateFlow()

    private val _aiHelperLoading = MutableStateFlow(false)
    val aiHelperLoading: StateFlow<Boolean> = _aiHelperLoading.asStateFlow()

    private val _referenceAnalyzing = MutableStateFlow(false)
    val referenceAnalyzing: StateFlow<Boolean> = _referenceAnalyzing.asStateFlow()

    private val _youtubeMetadata = MutableStateFlow("")
    val youtubeMetadata: StateFlow<String> = _youtubeMetadata.asStateFlow()

    private val _hasH264Encoder = MutableStateFlow<Boolean?>(null)
    val hasH264Encoder: StateFlow<Boolean?> = _hasH264Encoder.asStateFlow()

    private val _qualityReport = MutableStateFlow<QualityReport?>(null)
    val qualityReport: StateFlow<QualityReport?> = _qualityReport.asStateFlow()

    private val _lastDirectorSummary = MutableStateFlow("")
    val lastDirectorSummary: StateFlow<String> = _lastDirectorSummary.asStateFlow()

    private val _lastFailedStage = MutableStateFlow<String?>(null)
    val lastFailedStage: StateFlow<String?> = _lastFailedStage.asStateFlow()

    private val _historyIntegrity = MutableStateFlow(com.example.data.HistoryIntegrityReport())
    val historyIntegrity: StateFlow<com.example.data.HistoryIntegrityReport> = _historyIntegrity.asStateFlow()

    private val _openHistoryNonce = MutableStateFlow(0)
    val openHistoryNonce: StateFlow<Int> = _openHistoryNonce.asStateFlow()

    private val _openSettingsNonce = MutableStateFlow(0)
    val openSettingsNonce: StateFlow<Int> = _openSettingsNonce.asStateFlow()

    private val _aiSessionNonce = MutableStateFlow(0)
    val aiSessionNonce: StateFlow<Int> = _aiSessionNonce.asStateFlow()

    fun requestOpenHistory() {
        _openHistoryNonce.value += 1
    }

    fun requestOpenSettings() {
        _openSettingsNonce.value += 1
    }

    private var lastRetryAction: (() -> Unit)? = null

    init {
        (voiceProvider as? TtsVoiceProvider)?.attachAudioSessionManager(audioSessionManager)
        configureAudioSessionCallbacks()
        observeVersionsForProject(_currentProject.value.id)
        viewModelScope.launch(Dispatchers.Default) {
            val found = try {
                android.media.MediaCodecList(android.media.MediaCodecList.REGULAR_CODECS)
                    .codecInfos.any { it.isEncoder && it.supportedTypes.any { t -> t.equals("video/avc", true) } }
            } catch (_: Exception) {
                false
            }
            _hasH264Encoder.value = found
        }
        viewModelScope.launch {
            projects
                .catch { e ->
                    val isClosed = !repository.isDatabaseOpen() ||
                        e.message?.contains("closed", ignoreCase = true) == true
                    if (!isClosed) throw e
                }
                .collect { list ->
                    if (repository.isDatabaseOpen()) {
                        _historyIntegrity.value = repository.scanHistoryIntegrity(list)
                    }
                }
        }
    }

    fun scanHistoryIntegrity() {
        viewModelScope.launch {
            runCatching {
                _historyIntegrity.value = repository.scanHistoryIntegrity(projects.value)
            }
        }
    }

    fun continueNextEpisodeFromProject(
        previous: CartoonProject,
        onStartAiStory: (AiModeConfig) -> Unit
    ) {
        val nextConfig = SeriesContinuityBuilder.buildNextEpisodeAiConfig(previous, "")
        onStartAiStory(nextConfig)
    }

    private fun configureAudioSessionCallbacks() {
        val ctrl = audioSessionManager.controller
        ctrl.onConflictStopTts = {
            voiceProvider.stop()
        }
        ctrl.onFocusLostPause = { permanent ->
            if (_isPlaying.value) pausePlayback()
            if (permanent && _isRecording.value) {
                cancelRecording()
            }
            voiceProvider.stop()
        }
        ctrl.onFocusDuck = { ducked ->
            val settings = _currentProject.value.settings
            val customVol = if (ducked) settings.musicFileVolume * 0.3f else settings.musicFileVolume
            bgmPlayer.setVolume(customVol)
            val scene = _currentProject.value.scenes.getOrNull(_selectedSceneIndex.value)
            val effMood = scene?.bgmMood?.takeIf { it != "none" } ?: settings.bgmMood
            moodBgmPlayer.updateMix(
                mood = effMood,
                ambientId = scene?.ambientSound ?: "none",
                bgmVolume = settings.bgmVolume,
                ambientVolume = settings.ambientVolume,
                isDucked = ducked,
                isMuted = settings.bgmVolume <= 0.01f && settings.ambientVolume <= 0.01f
            )
        }
        ctrl.onCallInterruptStopAll = { callState ->
            voiceProvider.stop()
            if (_isPlaying.value) pausePlayback()
            if (_isRecording.value) {
                recorder.cancelRecording()
                _isRecording.value = false
                _recordingTarget.value = null
            }
            showToast("ফোন কল (${callState.labelBn}) — অডিও ও মাইক নিরাপদে স্থগিত করা হয়েছে")
        }
        ctrl.onRouteChanged = { newRoute, duringActive ->
            if (duringActive) {
                showToast("অডিও রুট পরিবর্তিত: ${newRoute.labelBn}")
            }
        }
    }

    private fun observeVersionsForProject(projectId: String) {
        versionsObserveJob?.cancel()
        versionsObserveJob = viewModelScope.launch {
            repository.observeProjectVersions(projectId)
                .catch { e ->
                    if (e is CancellationException) throw e
                    val isClosed = !repository.isDatabaseOpen() ||
                        e.message?.contains("closed", ignoreCase = true) == true
                    if (!(e is IllegalStateException && isClosed)) throw e
                }
                .collect { versions ->
                    _projectVersions.value = versions
                }
        }
    }

    private fun recordVersionSnapshotAsync(project: CartoonProject, operation: String) {
        if (project.id in deletedProjectIds) return
        lastVersionJob = viewModelScope.launch {
            runCatching {
                dbMutex.withLock {
                    if (project.id !in deletedProjectIds && repository.isDatabaseOpen()) {
                        repository.recordProjectVersion(project, operation)
                    }
                }
            }
        }
    }

    fun restoreProjectVersion(versionId: String) {
        lastDbJob = viewModelScope.launch {
            val res = runCatching {
                dbMutex.withLock {
                    repository.restoreProjectVersion(versionId).getOrThrow()
                }
            }
            res.fold(
                onSuccess = { restored ->
                    undoStack.clear()
                    redoStack.clear()
                    _undoCount.value = 0
                    _redoCount.value = 0
                    _currentProject.value = restored
                    _selectedSceneIndex.value = 0
                    _playbackTimeSec.value = 0f
                    observeVersionsForProject(restored.id)
                    showToast("পূর্ববর্তী ভার্সন পুনরুদ্ধার হয়েছে")
                },
                onFailure = { e ->
                    showToast("ভার্সন পুনরুদ্ধার ব্যর্থ: ${e.message ?: "ত্রুটি"}")
                }
            )
        }
    }

    fun activeTypeface(): Typeface? =
        CartoonCanvasRenderer.resolveProjectFont(_currentProject.value.references.customFontPath, bengaliTypeface)

    private val _isRecording = MutableStateFlow(false)
    val isRecording: StateFlow<Boolean> = _isRecording.asStateFlow()

    private val _recordingTarget = MutableStateFlow<Pair<Int, String>?>(null) // sceneIdx, dialogueId
    val recordingTarget: StateFlow<Pair<Int, String>?> = _recordingTarget.asStateFlow()
    private var recordingTargetSceneId: String? = null

    private val _toastMessage = MutableStateFlow<String?>(null)
    val toastMessage: StateFlow<String?> = _toastMessage.asStateFlow()

    private val _undoCount = MutableStateFlow(0)
    val undoCount: StateFlow<Int> = _undoCount.asStateFlow()

    private val _redoCount = MutableStateFlow(0)
    val redoCount: StateFlow<Int> = _redoCount.asStateFlow()

    private val _voiceCommandHistory = MutableStateFlow<List<VoiceHistoryEntry>>(emptyList())
    val voiceCommandHistory: StateFlow<List<VoiceHistoryEntry>> = _voiceCommandHistory.asStateFlow()

    private val _lastVoiceTrace = MutableStateFlow<VoicePipelineTrace?>(null)
    val lastVoiceTrace: StateFlow<VoicePipelineTrace?> = _lastVoiceTrace.asStateFlow()

    private val _voiceResponseTtsEnabled = MutableStateFlow(true)
    val voiceResponseTtsEnabled: StateFlow<Boolean> = _voiceResponseTtsEnabled.asStateFlow()

    private val _darkThemeOverride = MutableStateFlow<Boolean?>(null) // null = system
    val darkThemeOverride: StateFlow<Boolean?> = _darkThemeOverride.asStateFlow()

    private var lastNonZeroMusicVolume: Float = 0.35f

    fun isVoiceSpeaking(): Boolean = (voiceProvider as? TtsVoiceProvider)?.isSpeaking?.value == true

    fun setVoiceResponseTtsEnabled(enabled: Boolean) {
        _voiceResponseTtsEnabled.value = enabled
    }

    fun cycleThemeMode() {
        _darkThemeOverride.value = when (_darkThemeOverride.value) {
            null -> true
            true -> false
            false -> null
        }
    }

    private val undoStack = ArrayDeque<CartoonProject>()
    private val redoStack = ArrayDeque<CartoonProject>()
    private val maxUndo = 40

    private var saveJob: Job? = null
    private var lastDbJob: Job? = null
    private var pendingSaveProject: CartoonProject? = null
    private val dbMutex = Mutex()
    private val deletedProjectIds = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()
    private val aiGenToken = java.util.concurrent.atomic.AtomicInteger(0)
    private val isSynthesizingTts = AtomicBoolean(false)
    private var playbackJob: Job? = null
    private var aiJob: Job? = null
    private var helperJob: Job? = null
    private var exportJob: Job? = null
    private var activeExportCancelToken: AtomicBoolean? = null
    private var lastPlayedSceneIdx = -1
    private var lastPlayedDialogueId: String? = null
    private var activeVoiceTrimEndMs: Int = 0

    fun clearToast() {
        _toastMessage.value = null
    }

    fun showPermissionDeniedMessage(message: String = "মাইক্রোফোন অনুমতি দেওয়া হয়নি। Settings থেকে অনুমোদন দিন অথবা অডিও ফাইল আমদানি করুন।") {
        showToast(message)
    }

    private fun showToast(msg: String) {
        _toastMessage.value = msg
    }

    private fun updateProject(recordUndo: Boolean = true, transform: (CartoonProject) -> CartoonProject) {
        val old = _currentProject.value
        val updated = ProjectCodec.normalize(transform(old).copy(updatedAt = System.currentTimeMillis()))
        if (recordUndo && updated != old) {
            if (undoStack.size >= maxUndo) undoStack.removeFirst()
            undoStack.addLast(old)
            redoStack.clear()
            _undoCount.value = undoStack.size
            _redoCount.value = 0
        }
        _currentProject.value = updated
        if (_selectedSceneIndex.value >= updated.scenes.size) {
            _selectedSceneIndex.value = (updated.scenes.size - 1).coerceAtLeast(0)
        }
        scheduleAutoSave(updated)
    }

    private fun scheduleAutoSave(project: CartoonProject) {
        if (project.id in deletedProjectIds) return
        pendingSaveProject = project
        saveJob?.cancel()
        saveJob = viewModelScope.launch {
            delay(450)
            try {
                dbMutex.withLock {
                    if (project.id !in deletedProjectIds && repository.isDatabaseOpen()) {
                        repository.saveProject(project)
                    }
                    if (pendingSaveProject?.id == project.id) pendingSaveProject = null
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: IllegalStateException) {
                val isClosed = !repository.isDatabaseOpen() ||
                    e.message?.contains("closed", ignoreCase = true) == true
                if (!isClosed) throw e
            }
        }
    }

    fun flushAutoSave() {
        val pending = pendingSaveProject ?: return
        if (pending.id in deletedProjectIds) {
            pendingSaveProject = null
            saveJob?.cancel()
            return
        }
        pendingSaveProject = null
        saveJob?.cancel()
        lastDbJob = viewModelScope.launch {
            try {
                dbMutex.withLock {
                    if (pending.id !in deletedProjectIds && repository.isDatabaseOpen()) {
                        repository.saveProject(pending)
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: IllegalStateException) {
                val isClosed = !repository.isDatabaseOpen() ||
                    e.message?.contains("closed", ignoreCase = true) == true
                if (!isClosed) throw e
            }
        }
    }

    internal suspend fun awaitPendingSave() {
        helperJob?.join()
        saveJob?.join()
        lastDbJob?.join()
        lastVersionJob?.join()
    }

    fun saveCurrentProjectNow() {
        val current = ProjectCodec.normalize(_currentProject.value.copy(updatedAt = System.currentTimeMillis()))
        if (current.id in deletedProjectIds) {
            showToast("মুছে ফেলা প্রজেক্ট সেভ করা যায় না।")
            return
        }
        pendingSaveProject = null
        saveJob?.cancel()
        _currentProject.value = current
        lastDbJob = viewModelScope.launch {
            val res = runCatching {
                dbMutex.withLock {
                    if (current.id !in deletedProjectIds) {
                        val saved = repository.saveProject(current)
                        repository.recordProjectVersion(saved, "সংরক্ষণ")
                    }
                }
            }
            res.fold(
                onSuccess = { showToast("প্রজেক্ট '${current.name}' সংরক্ষিত হয়েছে।") },
                onFailure = { e -> showToast("সংরক্ষণ ব্যর্থ: ${e.message ?: "ডাটাবেস ত্রুটি"}") }
            )
        }
    }

    fun undo() {
        if (undoStack.isEmpty()) return
        val prev = undoStack.removeLast()
        redoStack.addLast(_currentProject.value)
        _currentProject.value = prev
        _selectedSceneIndex.value = _selectedSceneIndex.value.coerceIn(0, prev.scenes.lastIndex.coerceAtLeast(0))
        _playbackTimeSec.value = _playbackTimeSec.value.coerceIn(0f, prev.totalDurationSec)
        _undoCount.value = undoStack.size
        _redoCount.value = redoStack.size
        scheduleAutoSave(prev)
        showToast("পূর্বের অবস্থায় ফিরে গেছে")
    }

    fun redo() {
        if (redoStack.isEmpty()) return
        val next = redoStack.removeLast()
        undoStack.addLast(_currentProject.value)
        _currentProject.value = next
        _selectedSceneIndex.value = _selectedSceneIndex.value.coerceIn(0, next.scenes.lastIndex.coerceAtLeast(0))
        _playbackTimeSec.value = _playbackTimeSec.value.coerceIn(0f, next.totalDurationSec)
        _undoCount.value = undoStack.size
        _redoCount.value = redoStack.size
        scheduleAutoSave(next)
        showToast("পুনরায় প্রয়োগ করা হয়েছে")
    }

    // --- Home / Project Management ---

    fun createNewManualProject() {
        flushAutoSave()
        stopPlayback()
        val p = ProjectCodec.createStarterProject()
        undoStack.clear()
        redoStack.clear()
        _undoCount.value = 0
        _redoCount.value = 0
        _selectedSceneIndex.value = 0
        _playbackTimeSec.value = 0f
        _currentProject.value = p
        observeVersionsForProject(p.id)
        lastDbJob = viewModelScope.launch {
            dbMutex.withLock {
                try {
                    if (p.id !in deletedProjectIds && repository.isDatabaseOpen()) {
                        val saved = repository.saveProject(p)
                        if (repository.isDatabaseOpen()) {
                            repository.recordProjectVersion(saved, "নতুন প্রজেক্ট তৈরি")
                        }
                    }
                } catch (e: IllegalStateException) {
                    val isClosed = !repository.isDatabaseOpen() ||
                        e.message?.contains("already-closed", ignoreCase = true) == true
                    if (!isClosed) throw e
                }
            }
        }
    }

    fun openProject(project: CartoonProject) {
        flushAutoSave()
        stopPlayback()
        bgmPlayer.stop()
        moodBgmPlayer.stop()
        voicePlayer.stop()
        undoStack.clear()
        redoStack.clear()
        _undoCount.value = 0
        _redoCount.value = 0
        _selectedSceneIndex.value = 0
        _playbackTimeSec.value = 0f
        val norm = ProjectCodec.normalize(project)
        _currentProject.value = norm
        observeVersionsForProject(norm.id)
    }

    fun renameProject(projectId: String, newName: String) {
        val clean = newName.trim()
        if (clean.isBlank()) {
            showToast("প্রজেক্টের নাম খালি রাখা যাবে না")
            return
        }
        if (pendingSaveProject?.id == projectId) {
            pendingSaveProject = null
            saveJob?.cancel()
        }
        val immediateTarget = if (_currentProject.value.id == projectId && projectId !in deletedProjectIds) {
            val renamed = _currentProject.value.copy(
                name = clean,
                title = _currentProject.value.title.ifBlank { clean },
                updatedAt = System.currentTimeMillis()
            )
            _currentProject.value = renamed
            renamed
        } else null
        lastDbJob = viewModelScope.launch {
            val res = runCatching {
                dbMutex.withLock {
                    if (projectId in deletedProjectIds) return@withLock false
                    val target = immediateTarget ?: repository.loadProject(projectId) ?: return@withLock false
                    val renamed = if (immediateTarget != null) {
                        target
                    } else {
                        target.copy(name = clean, title = target.title.ifBlank { clean }, updatedAt = System.currentTimeMillis())
                    }
                    repository.saveProject(renamed)
                    true
                }
            }
            res.fold(
                onSuccess = { saved -> if (saved) showToast("প্রজেক্টের নাম পরিবর্তন হয়েছে") },
                onFailure = { e -> showToast("নাম পরিবর্তন ব্যর্থ: ${e.message ?: "ডাটাবেস ত্রুটি"}") }
            )
        }
    }

    fun duplicateProject(project: CartoonProject) {
        lastDbJob = viewModelScope.launch {
            val baseName = project.name.trim().replace(Regex("(?:\\s*\\(কপি\\))+$"), "").trim().ifBlank { "প্রজেক্ট" }
            val copy = project.copy(
                id = newId("proj"),
                name = "$baseName (কপি)",
                createdAt = System.currentTimeMillis(),
                updatedAt = System.currentTimeMillis(),
                scenes = project.scenes.mapIndexed { i, sc -> ProjectCodec.deepCopyScene(sc, i + 1) },
                lastExportedVideoPath = "",
                lastExportedAtMs = 0L,
                lastThumbnailPath = "",
                lastQualityScore = -1,
                exportStatus = "draft"
            )
            val res = runCatching {
                dbMutex.withLock {
                    repository.saveProject(copy)
                }
            }
            res.fold(
                onSuccess = { showToast("প্রজেক্টের কপি তৈরি হয়েছে") },
                onFailure = { e -> showToast("কপি তৈরি ব্যর্থ: ${e.message ?: "ডাটাবেস ত্রুটি"}") }
            )
        }
    }

    fun deleteProject(projectId: String) {
        deletedProjectIds.add(projectId)
        if (pendingSaveProject?.id == projectId) {
            pendingSaveProject = null
            saveJob?.cancel()
        }
        if (_currentProject.value.id == projectId) {
            stopPlayback()
            undoStack.clear()
            redoStack.clear()
            _undoCount.value = 0
            _redoCount.value = 0
            _selectedSceneIndex.value = 0
            _playbackTimeSec.value = 0f
            _currentProject.value = ProjectCodec.createStarterProject()
        }
        lastDbJob = viewModelScope.launch {
            val res = runCatching {
                dbMutex.withLock {
                    repository.deleteProject(projectId)
                }
            }
            res.fold(
                onSuccess = { showToast("প্রজেক্ট মুছে ফেলা হয়েছে") },
                onFailure = { e -> showToast("মুছে ফেলা ব্যর্থ: ${e.message ?: "ডাটাবেস ত্রুটি"}") }
            )
        }
    }

    fun importProjectJson(uri: Uri) {
        viewModelScope.launch {
            try {
                val text = withContext(Dispatchers.IO) {
                    val maxBytes = 5 * 1024 * 1024
                    getApplication<Application>().contentResolver.openInputStream(uri)?.use { stream ->
                        val buffer = ByteArray(8192)
                        val out = java.io.ByteArrayOutputStream()
                        var total = 0
                        while (true) {
                            val read = stream.read(buffer)
                            if (read <= 0) break
                            total += read
                            if (total > maxBytes) {
                                throw IllegalArgumentException("JSON ফাইলটি খুব বড় (সর্বোচ্চ ৫ MB)।")
                            }
                            out.write(buffer, 0, read)
                        }
                        out.toString(Charsets.UTF_8.name())
                    } ?: throw IllegalStateException("ফাইলটি পড়া যায়নি।")
                }
                val parsed = ProjectCodec.fromJson(text).getOrThrow()
                val imported = parsed.copy(id = newId("proj"), updatedAt = System.currentTimeMillis())
                dbMutex.withLock {
                    repository.saveProject(imported)
                }
                openProject(imported)
                showToast("প্রজেক্ট সফলভাবে ইমপোর্ট হয়েছে")
            } catch (e: Exception) {
                showToast("ইমপোর্ট ব্যর্থ: ${e.message ?: "অবৈধ JSON ফাইল"}")
            }
        }
    }

    // --- AI Mode ---

    fun resetAiState() {
        _aiState.value = AiGenerationState.Idle
    }

    fun startNewAiStorySession() {
        aiJob?.cancel()
        aiGenToken.incrementAndGet()
        _lastFailedStage.value = null
        lastRetryAction = null
        _aiState.value = AiGenerationState.Idle
        _aiSessionNonce.value += 1
    }

    fun cancelAiGeneration() {
        aiJob?.cancel()
        _aiState.value = AiGenerationState.Idle
    }

    fun generateAiStory(config: AiModeConfig, onSuccess: () -> Unit) {
        if (config.storyIdea.isBlank()) {
            _aiState.value = AiGenerationState.Error(
                title = "গল্পের ধারণা প্রয়োজন",
                reason = "আপনি কোনো গল্পের আইডিয়া বা বিষয় লেখেননি।",
                actionHint = "এক-দুই লাইনে গল্পের মূল ভাবনা লিখে আবার চেষ্টা করুন।"
            )
            return
        }
        val baseTrimmed = config.copy(
            storyIdea = config.storyIdea.trim().take(3000),
            mainCharacterName = config.mainCharacterName.trim().take(60),
            customStoryType = config.customStoryType.trim().take(80)
        )
        val parsedBrief = NaturalStoryPromptParser.parse(baseTrimmed.storyIdea, baseTrimmed)
        val safeConfig = baseTrimmed.copy(
            requestedCastSpecs = if (baseTrimmed.requestedCastSpecs.isNotEmpty()) baseTrimmed.requestedCastSpecs else parsedBrief.config.requestedCastSpecs,
            episodeNumber = if (baseTrimmed.episodeNumber > 1) baseTrimmed.episodeNumber else parsedBrief.config.episodeNumber
        )
        aiJob?.cancel()
        val myGenToken = aiGenToken.incrementAndGet()
        aiJob = viewModelScope.launch {
            _aiState.value = AiGenerationState.Running(0, UnifiedPipelineStages.labelBn(0), "", "গল্পকার AI")
            val activeRefs = _currentProject.value.references
            val styleBitmap = if (activeRefs.styleImagePath.isNullOrBlank()) {
                null
            } else {
                withContext(Dispatchers.IO) {
                    loadSafeStyleBitmap(activeRefs.styleImagePath)
                }
            }
            val activeProject = _currentProject.value
            val explicitPrevEp = safeConfig.continueSeriesId?.takeIf { it.isNotBlank() }?.let { sid ->
                if (activeProject.series?.seriesId == sid || activeProject.id == sid) {
                    activeProject
                } else {
                    projects.value.firstOrNull { it.series?.seriesId == sid || it.id == sid }
                }
            }
            // Auto-link latest story when user naturally asks for "Episode 2" / "আগের গল্পের পর্ব ২" without manual History click!
            val previousEp = explicitPrevEp ?: if (parsedBrief.isEpisodeContinuationRequest) {
                activeProject.takeIf { it.scenes.isNotEmpty() }
                    ?: projects.value.firstOrNull { it.scenes.isNotEmpty() }
            } else null
            val nextSeriesContext = previousEp?.let { SeriesContinuityBuilder.buildNextEpisodeInfo(it) }
            val blueprint = CreativeDiversityDirector.buildBlueprint(
                config = safeConfig,
                recentProjects = projects.value,
                seed = System.currentTimeMillis()
            )
            val result = try {
                aiOrchestrator.clearCircuitBreakers()
                aiOrchestrator.generateFullProductionWithReference(
                    config = safeConfig,
                    referenceProfile = activeRefs.styleProfile,
                    styleImage = styleBitmap,
                    seriesContext = nextSeriesContext,
                    diversityBlueprint = blueprint,
                    previousEpisode = previousEp
                ) { stageIdx, labelBn, partial, _ ->
                    if (aiGenToken.get() == myGenToken) {
                        val unifiedIdx = UnifiedPipelineStages.mapGeneratorStage(stageIdx)
                        val displayLabel = labelBn.ifBlank { UnifiedPipelineStages.labelBn(unifiedIdx) }
                        _aiState.value = AiGenerationState.Running(unifiedIdx, displayLabel, partial, "গল্পকার AI")
                    }
                }
            } finally {
                if (styleBitmap != null && !styleBitmap.isRecycled) styleBitmap.recycle()
            }
            if (aiGenToken.get() != myGenToken) return@launch
            result.fold(
                onSuccess = { generated ->
                    _lastFailedStage.value = null
                    lastRetryAction = null
                    _aiState.value = AiGenerationState.Running(6, "মান পরীক্ষা ও অটো-ডিরেকশন চলছে...", "", "গল্পকার AI")
                    // Run full Story Director + Episode 2 character/voice ID remapping (prevents orphan speakers!)
                    val firstDirect = com.example.engine.AiStoryDirector.directAndRepair(
                        project = generated.copy(references = activeRefs),
                        previousEpisode = previousEp
                    )
                    var merged = firstDirect.project
                    var directorDecisions = firstDirect.decisions

                    // Automatic Quality-Check -> targeted regeneration loop (max 2 blocking scenes)
                    val preAudit = com.example.engine.StoryConsistencyAuditor.audit(merged)
                    if (preAudit.isBlocked) {
                        val badSceneNums = preAudit.sceneRows.filter { r ->
                            r.issues.any { code -> code in setOf("ORPHAN_SPEAKER", "UNMATCHED_SPEAKER", "EMPTY_DIALOGUE_TEXT", "MISSING_VOICE_ID", "MISSING_DIALOGUE_VOICE_ID") }
                        }.map { it.sceneNumber }.take(2)
                        if (badSceneNums.isNotEmpty()) {
                            var updatedScenes = merged.scenes.toMutableList()
                            for (scNum in badSceneNums) {
                                val idx = scNum - 1
                                if (idx in updatedScenes.indices) {
                                    val regenRes = aiOrchestrator.regenerateSingleScene(
                                        merged, idx,
                                        "Fix dialogue attribution, keep exact existing character names, and ensure natural spoken dialogue matches scene location and action."
                                    )
                                    regenRes.getOrNull()?.let { fixedScene ->
                                        updatedScenes[idx] = fixedScene.copy(id = updatedScenes[idx].id, sceneNumber = scNum)
                                    }
                                }
                            }
                            val reDirected = com.example.engine.AiStoryDirector.directAndRepair(
                                project = merged.copy(scenes = updatedScenes),
                                previousEpisode = previousEp
                            )
                            merged = reDirected.project
                            directorDecisions = reDirected.decisions
                        }
                    }

                    val attachedSeries = if (previousEp != null) {
                        SeriesContinuityBuilder.buildNextEpisodeInfo(previousEp).copy(
                            lockedCharacterIds = merged.characters.map { it.id },
                            locationsVisited = (previousEp.series?.locationsVisited.orEmpty() + merged.scenes.map { it.locationId }).distinct().take(20),
                            importantObjects = (previousEp.series?.importantObjects.orEmpty() + merged.scenes.flatMap { it.props }).distinct().take(16)
                        )
                    } else {
                        SeriesContinuityBuilder.initializeEpisode1Series(merged)
                    }
                    merged = merged.copy(series = attachedSeries)
                    _lastDirectorSummary.value = com.example.engine.AiStoryDirector.summarizeDecisionsBn(directorDecisions)

                    flushAutoSave()
                    stopPlayback()
                    undoStack.clear()
                    redoStack.clear()
                    _undoCount.value = 0
                    _redoCount.value = 0
                    _currentProject.value = merged
                    _qualityReport.value = QualityCheckEngine.inspectProject(merged)
                    _selectedSceneIndex.value = 0
                    _playbackTimeSec.value = 0f
                    observeVersionsForProject(merged.id)
                    dbMutex.withLock {
                        if (repository.isDatabaseOpen()) {
                            val saved = repository.saveProject(merged)
                            repository.recordProjectVersion(saved, "AI গল্প তৈরি (Auto Director)")
                        }
                    }
                    val consistency = com.example.engine.StoryConsistencyAuditor.audit(merged)
                    val warnSuffix = if (consistency.isBlocked) {
                        " (সতর্কতা: ${consistency.blockingReasons.size}টি সামঞ্জস্য সমস্যা শনাক্ত — Review/Export-এ দেখুন)"
                    } else ""
                    _aiState.value = AiGenerationState.Success("সফলভাবে ${merged.scenes.size} টি দৃশ্য তৈরি ও ডিরেক্ট হয়েছে!$warnSuffix")
                    onSuccess()
                },
                onFailure = { err ->
                    if (err is CancellationException) throw err
                    android.util.Log.e("StudioViewModel", "AI story generation failed", err)
                    _lastFailedStage.value = "গল্প তৈরি"
                    lastRetryAction = { generateAiStory(safeConfig, onSuccess) }
                    _aiState.value = AiGenerationState.Error(
                        title = "গল্প তৈরি ব্যর্থ হয়েছে",
                        reason = FirebaseAiStoryProvider.mapUserFacingAiError(err),
                        actionHint = "ইন্টারনেট সংযোগ পরীক্ষা করে আবার চেষ্টা করুন অথবা 'নতুন গল্প' চাপুন — আপনার আগের প্রজেক্ট অক্ষুণ্ণ আছে।"
                    )
                }
            )
        }
    }

    fun runQualityCheck(exportedFile: File? = null, expectMp4: Boolean = true): QualityReport {
        val lastErr = (_exportState.value as? ExportState.Error)?.reason
        val report = if (exportedFile != null) {
            QualityCheckEngine.inspectExportedFile(_currentProject.value, exportedFile, expectMp4, lastErr)
        } else {
            QualityCheckEngine.inspectProject(_currentProject.value, lastErr)
        }
        _qualityReport.value = report
        return report
    }

    fun retryLastFailedStage(): Boolean {
        val action = lastRetryAction ?: return false
        _lastFailedStage.value = null
        action()
        return true
    }

    private fun loadSafeStyleBitmap(path: String?): Bitmap? {
        if (path.isNullOrBlank() || !ProjectCodec.isAllowedLocalPath(path)) return null
        val file = File(path)
        if (!file.exists() || !file.isFile || file.length() !in 1L..(12L * 1024L * 1024L)) return null
        return try {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(path, bounds)
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
            var sample = 1
            while (maxOf(bounds.outWidth, bounds.outHeight) / sample > 640) sample *= 2
            BitmapFactory.decodeFile(path, BitmapFactory.Options().apply { inSampleSize = sample })
        } catch (_: Exception) {
            null
        }
    }

    // --- Voice-First Command Execution ---

    fun stopPlaybackForVoiceInput() {
        // Barge-in: immediately stop active TTS & playback so mic never competes with speaker output
        voiceProvider.stop()
        voicePlayer.stop()
        bgmPlayer.pause()
        moodBgmPlayer.pause()
        audioSessionManager.abandonFocus(FocusPurpose.PLAYBACK)
        if (_isPlaying.value) {
            _isPlaying.value = false
            playbackJob?.cancel()
        }
    }

    fun executeVoiceCommand(
        rawText: String,
        onNavigate: (String) -> Unit = {},
        onStartAiStory: (AiModeConfig) -> Unit = {}
    ): String = executeVoiceCommandOutcome(
        rawText = rawText,
        confirmed = true,
        onNavigate = onNavigate,
        onStartAiStory = onStartAiStory
    ).message

    fun executeVoiceCommandResult(
        result: VoiceRecognitionResult,
        confirmed: Boolean = false,
        onNavigate: (String) -> Unit = {},
        onStartAiStory: (AiModeConfig) -> Unit = {},
        onImportProject: () -> Unit = {},
        onExportProject: () -> Unit = {}
    ): VoiceCommandOutcome {
        val rawText = result.topTranscript
        // Safe multi-intent compound command execution (only when every sub-clause is a valid command and no speech rejection applies)
        val conf = result.topConfidence
        if (result.speechDetected && (conf == null || conf >= VoiceCommandParser.MIN_CONFIDENCE_NORMAL)) {
            val subClauses = CompoundVoiceSplitter.splitIfMultiIntent(rawText)
            if (subClauses.size >= 2) {
                // Pre-parse all sub-clauses before executing any mutation so confirmation prompts never partially apply clause 1
                val preEvaluations = subClauses.map { clause ->
                    clause to VoiceCommandParser.evaluateRecognition(
                        result.copy(matches = listOf(clause), confidences = null)
                    )
                }
                if (!confirmed) {
                    val confirmingIdx = preEvaluations.indexOfFirst { (_, eval) ->
                        val cmd = eval.first.getOrNull()
                        cmd != null && VoiceCommandParser.requiresConfirmation(cmd)
                    }
                    if (confirmingIdx >= 0) {
                        val (confirmClause, confirmEval) = preEvaluations[confirmingIdx]
                        val allValid = preEvaluations.all { it.first.isNotBlank() && it.second.first.isSuccess }
                        if (allValid) {
                            val promptMsg = "এই ${subClauses.size}টি কাজ একসাথে চালাতে চান (${subClauses.joinToString(" • ")})? নিশ্চিত করতে নিচের বোতামে চাপুন।"
                            val trace = confirmEval.second.copy(
                                rawTranscript = rawText,
                                safetyStatus = "NEEDS_CONFIRMATION",
                                executed = false,
                                outcomeMessage = promptMsg
                            )
                            _lastVoiceTrace.value = trace
                            return VoiceCommandOutcome(
                                success = false,
                                message = promptMsg,
                                requiresConfirmation = true,
                                trace = trace
                            )
                        } else {
                            // Still block executing earlier clause if a later valid clause needs confirmation
                            val (clauseText, evalPair) = confirmClause to confirmEval
                            val cmd = evalPair.first.getOrNull()!!
                            return executeParsedVoiceCommand(
                                rawText = clauseText,
                                cmd = cmd,
                                baseTrace = evalPair.second.copy(rawTranscript = rawText),
                                confirmed = false,
                                onNavigate = onNavigate,
                                onStartAiStory = onStartAiStory,
                                onImportProject = onImportProject,
                                onExportProject = onExportProject
                            )
                        }
                    }
                }
                val outcomes = mutableListOf<VoiceCommandOutcome>()
                for ((clause, _) in preEvaluations) {
                    val subOutcome = executeVoiceCommandResult(
                        result = result.copy(matches = listOf(clause), confidences = null),
                        confirmed = confirmed,
                        onNavigate = onNavigate,
                        onStartAiStory = onStartAiStory,
                        onImportProject = onImportProject,
                        onExportProject = onExportProject
                    )
                    outcomes += subOutcome
                    if (subOutcome.requiresConfirmation || !subOutcome.success) {
                        return subOutcome.copy(
                            message = outcomes.joinToString(" • ") { it.message }
                        )
                    }
                }
                val combinedMsg = "${outcomes.size}টি কাজ সম্পন্ন: " + outcomes.joinToString(" • ") { it.message }
                return VoiceCommandOutcome(
                    success = true,
                    message = combinedMsg,
                    trace = outcomes.last().trace?.copy(rawTranscript = rawText, outcomeMessage = combinedMsg),
                    stopsAutoLoop = outcomes.any { it.stopsAutoLoop }
                )
            }
        }
        val (parsed, baseTrace) = VoiceCommandParser.evaluateRecognition(result)
        val cmd = parsed.getOrElse { err ->
            val msg = err.message ?: "কমান্ডটি বোঝা যায়নি।"
            val finalTrace = baseTrace.copy(executed = false, outcomeMessage = msg)
            _lastVoiceTrace.value = finalTrace
            recordVoiceHistory(rawText, false, msg)
            showToast(msg)
            return VoiceCommandOutcome(success = false, message = msg, trace = finalTrace)
        }
        return executeParsedVoiceCommand(
            rawText = rawText,
            cmd = cmd,
            baseTrace = baseTrace,
            confirmed = confirmed,
            onNavigate = onNavigate,
            onStartAiStory = onStartAiStory,
            onImportProject = onImportProject,
            onExportProject = onExportProject
        )
    }

    fun executeVoiceCommandOutcome(
        rawText: String,
        confirmed: Boolean = false,
        onNavigate: (String) -> Unit = {},
        onStartAiStory: (AiModeConfig) -> Unit = {},
        onImportProject: () -> Unit = {},
        onExportProject: () -> Unit = {}
    ): VoiceCommandOutcome = executeVoiceCommandResult(
        result = VoiceRecognitionResult(
            matches = listOf(rawText),
            confidences = null,
            speechDetected = true,
            peakRmsDb = 4f
        ),
        confirmed = confirmed,
        onNavigate = onNavigate,
        onStartAiStory = onStartAiStory,
        onImportProject = onImportProject,
        onExportProject = onExportProject
    )

    private fun executeParsedVoiceCommand(
        rawText: String,
        cmd: VoiceCommand,
        baseTrace: VoicePipelineTrace,
        confirmed: Boolean,
        onNavigate: (String) -> Unit,
        onStartAiStory: (AiModeConfig) -> Unit,
        onImportProject: () -> Unit,
        onExportProject: () -> Unit
    ): VoiceCommandOutcome {
        if (VoiceCommandParser.requiresConfirmation(cmd) && !confirmed) {
            val promptMsg = when (cmd) {
                is VoiceCommand.RegenerateScene -> "দৃশ্যটি নতুন করে রিজেনারেট করতে চান? নিশ্চিত করতে নিচের বোতামে চাপুন।"
                is VoiceCommand.RegenerateStory -> "পুরো গল্পটি নতুন করে AI দিয়ে বানাতে চান? নিশ্চিত করতে নিচের বোতামে চাপুন।"
                is VoiceCommand.CreateStoryFromPrompt -> {
                    val baseDefaults = (_currentProject.value.aiConfig ?: AiModeConfig()).copy(
                        storyLengthMinutes = cmd.durationMinutes,
                        characterCount = 0,
                        worldPreference = "ai_decide"
                    )
                    val strippedIdea = cmd.idea.lowercase()
                        .replace(Regex("(?:একটা|একটি|গল্প|তৈরি|বানাও|বানা|করো|কর|create|make|story|golpo|banao|toiri|koro|\\b(?:a|an|the)\\b|[।.,!?;:\\s])"), "")
                    val previewBrief = NaturalStoryPromptParser.parse(cmd.idea, baseDefaults)
                    val existingIdea = _currentProject.value.aiConfig?.storyIdea?.trim().orEmpty()
                    if (strippedIdea.length < 3 && previewBrief.detectedHintsBn.isEmpty() && existingIdea.length < 3) {
                        val askMsg = "কোন গল্প তৈরি করবেন তা বলেননি। যেমন: 'একটা গ্রামের রহস্য গল্প বানাও' বা 'দুইজন চরিত্র দিয়ে ৫ মিনিটের গল্প বানাও'।"
                        val trace = baseTrace.copy(
                            safetyStatus = "NEEDS_STORY_IDEA",
                            executed = false,
                            outcomeMessage = askMsg
                        )
                        _lastVoiceTrace.value = trace
                        return VoiceCommandOutcome(false, askMsg, requiresConfirmation = false, trace = trace)
                    }
                    val effectiveBrief = if (strippedIdea.length < 3 && previewBrief.detectedHintsBn.isEmpty() && existingIdea.length >= 3) {
                        NaturalStoryPromptParser.parse(existingIdea, baseDefaults)
                    } else previewBrief
                    val durLabel = if (effectiveBrief.config.storyLengthMinutes < 1f) {
                        "${(effectiveBrief.config.storyLengthMinutes * 60f).toInt()} সেকেন্ড"
                    } else {
                        "${if (effectiveBrief.config.storyLengthMinutes % 1f == 0f) effectiveBrief.config.storyLengthMinutes.toInt() else effectiveBrief.config.storyLengthMinutes} মিনিট"
                    }
                    val styleLabel = Catalogs.visualStyleLabel(effectiveBrief.config.visualStyle)
                    val hints = (listOf("দৈর্ঘ্য: $durLabel", "ভাষা: ${effectiveBrief.config.language}", "স্টাইল: $styleLabel") + effectiveBrief.detectedHintsBn.filterNot { it.startsWith("দৈর্ঘ্য:") || it.startsWith("স্টাইল:") }).joinToString(" • ")
                    "নতুন AI গল্প তৈরি শুরু করতে চান? [$hints] — ঠিক থাকলে নিচের বোতামে চাপুন।"
                }
                is VoiceCommand.ContinueNextEpisode -> "গত পর্বের ধারাবাহিকতায় পরের পর্ব তৈরি করতে চান? নিশ্চিত করতে নিচের বোতামে চাপুন।"
                is VoiceCommand.DeleteProject -> "বর্তমান প্রজেক্টটি স্থায়ীভাবে মুছে ফেলতে চান? নিশ্চিত করতে নিচের বোতামে চাপুন।"
                is VoiceCommand.DeleteScene -> "বর্তমান দৃশ্যটি মুছে ফেলতে চান? নিশ্চিত করতে নিচের বোতামে চাপুন।"
                is VoiceCommand.DeleteCharacter -> "বর্তমান চরিত্রটি মুছে ফেলতে চান? নিশ্চিত করতে নিচের বোতামে চাপুন।"
                else -> "এই কমান্ডটি চালাতে নিশ্চিত করুন।"
            }
            val trace = baseTrace.copy(
                safetyStatus = "NEEDS_CONFIRMATION",
                executed = false,
                outcomeMessage = promptMsg
            )
            _lastVoiceTrace.value = trace
            return VoiceCommandOutcome(
                success = false,
                message = promptMsg,
                requiresConfirmation = true,
                trace = trace
            )
        }
        val scenes = _currentProject.value.scenes
        val sceneIdx = _selectedSceneIndex.value.coerceIn(0, (scenes.size - 1).coerceAtLeast(0))
        val outcome = when (cmd) {
            // --- Editing ---
            is VoiceCommand.Undo -> {
                if (undoStack.isEmpty()) {
                    VoiceCommandOutcome(false, "ফিরে যাওয়ার কোনো পূর্ববর্তী অবস্থা নেই।")
                } else {
                    undo()
                    VoiceCommandOutcome(true, "পূর্বের অবস্থায় ফিরে গেছে।")
                }
            }
            is VoiceCommand.Redo -> {
                if (redoStack.isEmpty()) {
                    VoiceCommandOutcome(false, "পুনরায় প্রয়োগ করার মতো কিছু নেই।")
                } else {
                    redo()
                    VoiceCommandOutcome(true, "পুনরায় প্রয়োগ করা হয়েছে।")
                }
            }
            // --- Project ---
            is VoiceCommand.NewProject -> {
                createNewManualProject()
                VoiceCommandOutcome(true, "নতুন প্রজেক্ট তৈরি হয়েছে।")
            }
            is VoiceCommand.SaveProject -> {
                saveCurrentProjectNow()
                VoiceCommandOutcome(true, "প্রজেক্ট সংরক্ষণ করা হয়েছে।")
            }
            is VoiceCommand.RenameProject -> {
                renameProject(_currentProject.value.id, cmd.newName)
                VoiceCommandOutcome(true, "প্রজেক্টের নাম পরিবর্তন: ${cmd.newName}।")
            }
            is VoiceCommand.DuplicateProject -> {
                duplicateProject(_currentProject.value)
                VoiceCommandOutcome(true, "প্রজেক্টের কপি তৈরি করা হয়েছে।")
            }
            is VoiceCommand.DeleteProject -> {
                val doomed = _currentProject.value.id
                deleteProject(doomed)
                VoiceCommandOutcome(true, "প্রজেক্ট মুছে ফেলা হয়েছে।")
            }
            is VoiceCommand.OpenProject -> {
                val match = if (cmd.query.isNotBlank()) {
                    projects.value.firstOrNull {
                        it.name.contains(cmd.query, ignoreCase = true) ||
                            it.title.contains(cmd.query, ignoreCase = true)
                    }
                } else null
                if (match != null) {
                    openProject(match)
                    onNavigate(if (match.sourceMode == "ai") "review" else "manual_editor")
                    VoiceCommandOutcome(true, "'${match.name}' প্রজেক্ট খোলা হয়েছে।")
                } else if (cmd.query.isBlank()) {
                    onNavigate("home")
                    VoiceCommandOutcome(true, "প্রজেক্ট তালিকার জন্য হোমে যাওয়া হয়েছে।")
                } else {
                    VoiceCommandOutcome(false, "'${cmd.query}' নামে কোনো সংরক্ষিত প্রজেক্ট পাওয়া যায়নি।")
                }
            }
            is VoiceCommand.ImportProject -> {
                onImportProject()
                VoiceCommandOutcome(true, "প্রজেক্ট ফাইল ইমপোর্ট পিকার খোলা হয়েছে।")
            }
            is VoiceCommand.ExportProject -> {
                onExportProject()
                onNavigate("export")
                VoiceCommandOutcome(true, "এক্সপোর্ট স্ক্রিনে যাওয়া হয়েছে।")
            }
            // --- Story ---
            is VoiceCommand.CreateStoryFromPrompt -> {
                val baseDefaults = (_currentProject.value.aiConfig ?: AiModeConfig()).copy(
                    storyLengthMinutes = cmd.durationMinutes,
                    characterCount = 0,
                    worldPreference = "ai_decide"
                )
                val strippedIdea = cmd.idea.lowercase()
                    .replace(Regex("(?:একটা|একটি|গল্প|তৈরি|বানাও|বানা|করো|কর|create|make|story|golpo|banao|toiri|koro|\\b(?:a|an|the)\\b|[।.,!?;:\\s])"), "")
                val parsedBrief = NaturalStoryPromptParser.parse(cmd.idea, baseDefaults)
                val existingIdea = _currentProject.value.aiConfig?.storyIdea?.trim().orEmpty()
                if (strippedIdea.length < 3 && parsedBrief.detectedHintsBn.isEmpty() && existingIdea.length < 3) {
                    VoiceCommandOutcome(
                        false,
                        "কোন গল্প তৈরি করবেন তা বলেননি। যেমন: 'একটা গ্রামের রহস্য গল্প বানাও' বা 'দুইজন চরিত্র দিয়ে ৫ মিনিটের গল্প বানাও'।"
                    )
                } else {
                    val effectiveBrief = if (strippedIdea.length < 3 && parsedBrief.detectedHintsBn.isEmpty() && existingIdea.length >= 3) {
                        NaturalStoryPromptParser.parse(existingIdea, baseDefaults)
                    } else parsedBrief
                    onStartAiStory(effectiveBrief.config)
                    val hintText = if (effectiveBrief.detectedHintsBn.isNotEmpty()) {
                        " (${effectiveBrief.detectedHintsBn.joinToString(", ")})"
                    } else ""
                    VoiceCommandOutcome(true, "গল্পকার AI গল্প তৈরি শুরু করছে$hintText।")
                }
            }
            is VoiceCommand.ContinueNextEpisode -> {
                val prev = _currentProject.value.takeIf { it.scenes.isNotEmpty() }
                    ?: projects.value.firstOrNull { it.series != null }
                    ?: projects.value.firstOrNull()
                if (prev == null) {
                    VoiceCommandOutcome(false, "ধারাবাহিক গল্প শুরু করার জন্য কোনো আগের পর্ব পাওয়া যায়নি।")
                } else {
                    val nextConfig = SeriesContinuityBuilder.buildNextEpisodeAiConfig(prev, cmd.extraHint)
                    onStartAiStory(nextConfig)
                    VoiceCommandOutcome(
                        true,
                        "'${prev.series?.seriesTitle?.ifBlank { prev.title } ?: prev.name}'-এর পর্ব ${nextConfig.episodeNumber} তৈরি শুরু হচ্ছে।"
                    )
                }
            }
            is VoiceCommand.EditStory -> {
                updateProject { it.copy(fullStory = cmd.text) }
                VoiceCommandOutcome(true, "গল্পের বিবরণ আপডেট করা হয়েছে।")
            }
            is VoiceCommand.ShortenStory -> {
                val cur = _currentProject.value.fullStory
                if (cur.isBlank()) {
                    VoiceCommandOutcome(false, "সংক্ষিপ্ত করার জন্য কোনো গল্প লেখা নেই।")
                } else {
                    val sentences = cur.split(Regex("(?<=[।.!?])\\s+")).filter { it.isNotBlank() }
                    val shorter = if (sentences.size > 1) sentences.take((sentences.size / 2).coerceAtLeast(1)).joinToString(" ") else cur.take(cur.length / 2).trim()
                    updateProject { it.copy(fullStory = shorter) }
                    VoiceCommandOutcome(true, "গল্পটি সংক্ষিপ্ত করা হয়েছে।")
                }
            }
            is VoiceCommand.ExpandStory -> {
                val cur = _currentProject.value
                val combined = cur.scenes.joinToString(" ") { it.combinedText }.trim()
                if (combined.isBlank() && cur.fullStory.isBlank()) {
                    VoiceCommandOutcome(false, "বিস্তারিত করার জন্য কোনো গল্প বা সংলাপ নেই।")
                } else {
                    val expanded = listOf(cur.fullStory.trim(), combined).filter { it.isNotBlank() }.distinct().joinToString("\n\n")
                    updateProject { it.copy(fullStory = expanded) }
                    VoiceCommandOutcome(true, "দৃশ্যের সংলাপ যুক্ত করে গল্পটি বিস্তারিত করা হয়েছে।")
                }
            }
            is VoiceCommand.RegenerateStory -> {
                val idea = _currentProject.value.concept.ifBlank { _currentProject.value.fullStory }.ifBlank { _currentProject.value.name }
                val cfg = AiModeConfig(storyIdea = idea.take(1000))
                onStartAiStory(cfg)
                VoiceCommandOutcome(true, "AI দিয়ে পুরো গল্প আবার তৈরি শুরু হয়েছে।")
            }
            // --- Scene ---
            is VoiceCommand.AddScene -> {
                addScene()
                VoiceCommandOutcome(true, "নতুন দৃশ্য যুক্ত হয়েছে (মোট ${_currentProject.value.scenes.size} টি)।")
            }
            is VoiceCommand.DeleteScene -> {
                if (scenes.size <= 1) {
                    VoiceCommandOutcome(false, "অন্তত ১টি দৃশ্য থাকতে হবে, তাই শেষ দৃশ্যটি মুছে ফেলা যায়নি।")
                } else {
                    deleteScene(sceneIdx)
                    VoiceCommandOutcome(true, "দৃশ্য ${sceneIdx + 1} মুছে ফেলা হয়েছে।")
                }
            }
            is VoiceCommand.DuplicateScene -> {
                if (scenes.isEmpty()) {
                    VoiceCommandOutcome(false, "কপি করার জন্য কোনো দৃশ্য নেই।")
                } else {
                    duplicateScene(sceneIdx)
                    VoiceCommandOutcome(true, "দৃশ্য ${sceneIdx + 1} কপি করা হয়েছে।")
                }
            }
            is VoiceCommand.MoveScene -> {
                val target = sceneIdx + cmd.delta
                if (target !in scenes.indices) {
                    VoiceCommandOutcome(false, "দৃশ্যটি আর ওই দিকে সরানো যাবে না।")
                } else {
                    moveScene(sceneIdx, target)
                    VoiceCommandOutcome(true, "দৃশ্যটি অবস্থানে ${target + 1}-এ সরানো হয়েছে।")
                }
            }
            is VoiceCommand.RegenerateScene -> {
                if (scenes.isEmpty()) {
                    VoiceCommandOutcome(false, "রিজেনারেট করার জন্য কোনো দৃশ্য নেই।")
                } else if (_aiHelperLoading.value) {
                    VoiceCommandOutcome(false, "আরেকটি AI কাজ চলছে। শেষ হলে আবার চেষ্টা করুন।")
                } else {
                    val targetIdx = cmd.sceneNumber?.let { it - 1 } ?: sceneIdx
                    if (targetIdx !in scenes.indices) {
                        VoiceCommandOutcome(false, "দৃশ্য ${cmd.sceneNumber} পাওয়া যায়নি (মোট ${scenes.size} টি দৃশ্য আছে)।")
                    } else {
                        _selectedSceneIndex.value = targetIdx
                        regenerateScene(targetIdx, cmd.instruction)
                        VoiceCommandOutcome(true, "দৃশ্য ${targetIdx + 1} পরিবর্তন/রিজেনারেট শুরু হয়েছে...")
                    }
                }
            }
            is VoiceCommand.SelectScene -> {
                if (cmd.sceneNumber in 1..scenes.size) {
                    _selectedSceneIndex.value = cmd.sceneNumber - 1
                    VoiceCommandOutcome(true, "দৃশ্য ${cmd.sceneNumber} খোলা হয়েছে।")
                } else {
                    VoiceCommandOutcome(false, "দৃশ্য ${cmd.sceneNumber} পাওয়া যায়নি (মোট ${scenes.size} টি দৃশ্য আছে)।")
                }
            }
            is VoiceCommand.SetSceneDuration -> {
                if (scenes.isEmpty()) {
                    VoiceCommandOutcome(false, "দৈর্ঘ্য পরিবর্তনের জন্য কোনো দৃশ্য নেই।")
                } else {
                    updateScene(sceneIdx) { it.copy(durationOverrideSec = cmd.seconds) }
                    VoiceCommandOutcome(true, "দৃশ্য ${sceneIdx + 1}-এর দৈর্ঘ্য ${cmd.seconds.toInt()} সেকেন্ড করা হয়েছে।")
                }
            }
            is VoiceCommand.SetVideoDuration -> {
                if (scenes.isEmpty()) {
                    VoiceCommandOutcome(false, "দৈর্ঘ্য পরিবর্তনের জন্য অন্তত ১টি দৃশ্য প্রয়োজন।")
                } else {
                    val perScene = (cmd.targetTotalSeconds / scenes.size).coerceIn(1.5f, 60f)
                    updateProject { p ->
                        p.copy(scenes = p.scenes.map { it.copy(durationOverrideSec = perScene) })
                    }
                    VoiceCommandOutcome(true, "ভিডিওর মোট দৈর্ঘ্য ~${cmd.targetTotalSeconds.toInt()} সেকেন্ড করা হয়েছে।")
                }
            }
            is VoiceCommand.SetTransition -> {
                if (scenes.isEmpty()) {
                    VoiceCommandOutcome(false, "ট্রানজিশন পরিবর্তনের জন্য কোনো দৃশ্য নেই।")
                } else {
                    updateScene(sceneIdx) { it.copy(transition = cmd.transition) }
                    VoiceCommandOutcome(true, "দৃশ্য ${sceneIdx + 1}-এ ট্রানজিশন '${cmd.transition}' দেওয়া হয়েছে।")
                }
            }
            is VoiceCommand.SetLanguage -> {
                updateProject { p ->
                    val nextAiCfg = (p.aiConfig ?: AiModeConfig()).copy(language = cmd.language)
                    p.copy(language = cmd.language, aiConfig = nextAiCfg)
                }
                val labelBn = when (cmd.language) {
                    "English" -> "English"
                    "Banglish" -> "Banglish"
                    else -> "বাংলা"
                }
                VoiceCommandOutcome(true, "গল্পের ভাষা পরিবর্তন করা হয়েছে: $labelBn।")
            }
            is VoiceCommand.SetStoryEnding -> {
                if (scenes.isEmpty()) {
                    VoiceCommandOutcome(false, "সমাপ্তি নির্ধারণ করার জন্য অন্তত ১টি দৃশ্য প্রয়োজন।")
                } else {
                    val lastIdx = scenes.lastIndex
                    val mappedEmotion = when (cmd.ending) {
                        "happy" -> "happy"
                        "sad" -> "sad"
                        "surprise" -> "surprise"
                        "funny" -> "funny"
                        else -> "calm"
                    }
                    val mappedAction = when (cmd.ending) {
                        "happy" -> "clap"
                        "sad" -> "cry"
                        "surprise" -> "surprise"
                        "funny" -> "smile"
                        else -> "wave"
                    }
                    val endingLabelBn = when (cmd.ending) {
                        "happy" -> "আনন্দের সমাপ্তি (Happy Ending)"
                        "sad" -> "আবেগঘন সমাপ্তি"
                        "surprise" -> "অবাক করা সমাপ্তি (Twist Ending)"
                        "funny" -> "মজার সমাপ্তি"
                        "moral" -> "শিক্ষামূলক সমাপ্তি"
                        "cliffhanger" -> "রহস্যময় সমাপ্তি (পরের পর্বের ইঙ্গিত)"
                        else -> cmd.ending
                    }
                    updateProject { p ->
                        val nextAiCfg = (p.aiConfig ?: AiModeConfig()).copy(storyEnding = cmd.ending)
                        p.copy(
                            moralOrEnding = endingLabelBn,
                            aiConfig = nextAiCfg,
                            scenes = p.scenes.mapIndexed { i, sc ->
                                if (i == lastIdx) {
                                    val updatedDl = if (sc.dialogues.isNotEmpty()) {
                                        sc.dialogues.mapIndexed { di, dl ->
                                            if (di == sc.dialogues.lastIndex) dl.copy(emotion = mappedEmotion) else dl
                                        }
                                    } else sc.dialogues
                                    sc.copy(
                                        primaryAction = mappedAction,
                                        dialogues = updatedDl,
                                        sceneRole = if (cmd.ending == "cliffhanger") "cliffhanger" else sc.sceneRole
                                    )
                                } else sc
                            }
                        )
                    }
                    VoiceCommandOutcome(true, "গল্পের সমাপ্তি নির্ধারণ করা হয়েছে: $endingLabelBn।")
                }
            }
            // --- Character ---
            is VoiceCommand.CreateCharacter -> {
                val chName = cmd.name.ifBlank { "নতুন চরিত্র ${_currentProject.value.characters.size + 1}" }
                val ch = CharacterProfile(id = newId("ch"), name = chName)
                addOrUpdateCharacter(ch)
                VoiceCommandOutcome(true, "নতুন চরিত্র '$chName' যুক্ত হয়েছে।")
            }
            is VoiceCommand.RenameCharacter -> {
                val targetId = scenes.getOrNull(sceneIdx)?.primarySpeakerId?.ifBlank { null }
                    ?: _currentProject.value.characters.firstOrNull()?.id
                if (targetId == null) {
                    VoiceCommandOutcome(false, "নাম পরিবর্তনের জন্য কোনো চরিত্র নেই।")
                } else {
                    updateProject { p ->
                        p.copy(characters = p.characters.map { if (it.id == targetId) it.copy(name = cmd.newName) else it })
                    }
                    VoiceCommandOutcome(true, "চরিত্রের নতুন নাম: '${cmd.newName}'।")
                }
            }
            is VoiceCommand.DeleteCharacter -> {
                val chars = _currentProject.value.characters
                if (chars.size <= 1) {
                    VoiceCommandOutcome(false, "অন্তত ১টি চরিত্র থাকতে হবে।")
                } else {
                    val targetId = scenes.getOrNull(sceneIdx)?.primarySpeakerId?.ifBlank { null } ?: chars.last().id
                    deleteCharacter(targetId)
                    VoiceCommandOutcome(true, "চরিত্রটি মুছে ফেলা হয়েছে।")
                }
            }
            is VoiceCommand.ChangeCharacterAppearance -> {
                val targetId = scenes.getOrNull(sceneIdx)?.primarySpeakerId?.ifBlank { null }
                    ?: _currentProject.value.characters.firstOrNull()?.id
                if (targetId == null) {
                    VoiceCommandOutcome(false, "কোনো চরিত্র পাওয়া যায়নি।")
                } else {
                    updateProject { p ->
                        p.copy(characters = p.characters.map { ch ->
                            if (ch.id == targetId) {
                                ch.copy(
                                    outfitType = cmd.outfitType ?: ch.outfitType,
                                    hairStyle = cmd.hairStyle ?: ch.hairStyle,
                                    shirtColorHex = cmd.colorHex ?: ch.shirtColorHex
                                )
                            } else ch
                        })
                    }
                    VoiceCommandOutcome(true, "চরিত্রের পোশাক/চুল/রং আপডেট করা হয়েছে।")
                }
            }
            is VoiceCommand.LockCharacterConsistency -> {
                val targetId = scenes.getOrNull(sceneIdx)?.primarySpeakerId?.ifBlank { null }
                    ?: _currentProject.value.characters.firstOrNull()?.id
                if (targetId == null) {
                    VoiceCommandOutcome(false, "কোনো চরিত্র পাওয়া যায়নি।")
                } else {
                    var charName = ""
                    updateProject { p ->
                        p.copy(characters = p.characters.map { ch ->
                            if (ch.id == targetId) {
                                charName = ch.name
                                ch.copy(isReusable = cmd.keepSame)
                            } else ch
                        })
                    }
                    VoiceCommandOutcome(true, "'$charName' চরিত্রের চেহারা ও পোশাক সব দৃশ্যে একই রাখা হয়েছে।")
                }
            }
            is VoiceCommand.ShortenScene -> {
                if (scenes.isEmpty()) {
                    VoiceCommandOutcome(false, "দৈর্ঘ্য পরিবর্তনের জন্য কোনো দৃশ্য নেই।")
                } else {
                    val idx = if (cmd.sceneNumber != null) cmd.sceneNumber - 1 else sceneIdx
                    if (idx !in scenes.indices) {
                        VoiceCommandOutcome(false, "দৃশ্য ${cmd.sceneNumber} পাওয়া যায়নি (মোট ${scenes.size} টি দৃশ্য আছে)।")
                    } else {
                        val prev = scenes[idx].effectiveDurationSec(_currentProject.value.settings.secondsPerChar)
                        val next = (prev * cmd.scale.coerceIn(0.4f, 0.95f)).coerceAtLeast(1.8f)
                        _selectedSceneIndex.value = idx
                        updateScene(idx) { it.copy(durationOverrideSec = next) }
                        VoiceCommandOutcome(true, "দৃশ্য ${idx + 1} ছোট করা হয়েছে (${"%.1f".format(prev)}s → ${"%.1f".format(next)}s)।")
                    }
                }
            }
            is VoiceCommand.AddEndingAction -> {
                if (scenes.isEmpty()) {
                    VoiceCommandOutcome(false, "সমাপ্তি যুক্ত করার জন্য অন্তত ১টি দৃশ্য প্রয়োজন।")
                } else {
                    val lastIdx = scenes.lastIndex
                    val lowerTxt = cmd.text.lowercase(java.util.Locale.ROOT)
                    val isCake = lowerTxt.contains("cake") || lowerTxt.contains("কেক")
                    updateProject { p ->
                        p.copy(
                            moralOrEnding = cmd.text,
                            scenes = p.scenes.mapIndexed { i, sc ->
                                if (i == lastIdx) {
                                    val newProps = buildList {
                                        addAll(sc.props)
                                        if (isCake) {
                                            if (!contains("cake")) add("cake")
                                            if (!contains("balloon")) add("balloon")
                                        }
                                    }
                                    val updatedDl = if (sc.dialogues.isNotEmpty()) {
                                        sc.dialogues.mapIndexed { di, dl ->
                                            if (di == sc.dialogues.lastIndex) dl.copy(emotion = "happy") else dl
                                        }
                                    } else {
                                        val spk = sc.primarySpeakerId.ifBlank { p.characters.firstOrNull()?.id.orEmpty() }
                                        if (spk.isNotBlank()) listOf(DialogueLine(speakerId = spk, text = cmd.text, emotion = "happy")) else emptyList()
                                    }
                                    sc.copy(
                                        props = newProps,
                                        primaryAction = "clap",
                                        dialogues = updatedDl
                                    )
                                } else sc
                            }
                        )
                    }
                    VoiceCommandOutcome(true, "শেষ দৃশ্যে সমাপ্তির নির্দেশনা যুক্ত হয়েছে${if (isCake) " (কেক ও বেলুন সহ)" else ""}।")
                }
            }
            is VoiceCommand.ChangeCharacterVoice -> {
                if (_currentProject.value.characters.isEmpty()) {
                    VoiceCommandOutcome(false, "ভয়েস পরিবর্তনের জন্য কোনো চরিত্র নেই।")
                } else {
                    val scene = scenes.getOrNull(sceneIdx)
                    val targetCharId = cmd.targetGender?.let { tg ->
                        _currentProject.value.characters.firstOrNull {
                            it.gender.equals(tg, ignoreCase = true) || it.voiceType.equals(tg, ignoreCase = true)
                        }?.id
                    } ?: scene?.primarySpeakerId?.ifBlank { _currentProject.value.characters.firstOrNull()?.id }
                        ?: _currentProject.value.characters.firstOrNull()?.id
                    val voiceCycle = listOf("male", "female", "child", "elder", "funny", "dramatic")
                    var chosen = "male"
                    var chosenName = ""
                    updateProject { p ->
                        p.copy(
                            characters = p.characters.map { ch ->
                                if (ch.id == targetCharId) {
                                    chosenName = ch.name
                                    val nextVoice = cmd.voiceType ?: if (cmd.cycleNext) {
                                        voiceCycle[(voiceCycle.indexOf(ch.voiceType) + 1) % voiceCycle.size]
                                    } else ch.voiceType
                                    chosen = nextVoice
                                    ch.copy(
                                        voiceType = nextVoice,
                                        voicePitch = cmd.pitch ?: when (nextVoice) {
                                            "child" -> 1.3f
                                            "female" -> 1.12f
                                            "elder" -> 0.82f
                                            "funny" -> 1.24f
                                            "dramatic" -> 0.88f
                                            "male" -> 0.96f
                                            else -> 1.0f
                                        },
                                        voiceSpeed = cmd.speed ?: when (nextVoice) {
                                            "child" -> 1.04f
                                            "elder" -> 0.90f
                                            "funny" -> 1.08f
                                            "dramatic" -> 0.92f
                                            else -> ch.voiceSpeed
                                        },
                                        speakingStyle = if (cmd.softTone) "নরম ও কোমল" else ch.speakingStyle
                                    )
                                } else ch
                            }
                        )
                    }
                    val toneNote = if (cmd.softTone) " (নরম সুর)" else ""
                    VoiceCommandOutcome(true, "'$chosenName' চরিত্রের ভয়েস পরিবর্তন: $chosen$toneNote।")
                }
            }
            // --- Visual ---
            is VoiceCommand.ChangeBackground -> {
                if (scenes.isEmpty()) {
                    VoiceCommandOutcome(false, "পটভূমি পরিবর্তনের জন্য কোনো দৃশ্য নেই।")
                } else {
                    val allLocs = Catalogs.locations.map { it.id }
                    updateScene(sceneIdx) { sc ->
                        val nextLoc = cmd.locationId ?: if (cmd.cycleNext) {
                            val curIdx = allLocs.indexOf(sc.locationId)
                            allLocs[(curIdx + 1) % allLocs.size]
                        } else sc.locationId
                        sc.copy(locationId = nextLoc, moodId = cmd.moodId ?: sc.moodId)
                    }
                    val newLoc = _currentProject.value.scenes.getOrNull(sceneIdx)?.locationId ?: "village"
                    VoiceCommandOutcome(true, "দৃশ্য ${sceneIdx + 1}-এর পটভূমি পরিবর্তন: ${Catalogs.locationLabel(newLoc)}।")
                }
            }
            is VoiceCommand.SetWeather -> {
                if (scenes.isEmpty()) {
                    VoiceCommandOutcome(false, "আবহাওয়া পরিবর্তনের জন্য কোনো দৃশ্য নেই।")
                } else {
                    val targetIdx = cmd.sceneNumber?.let { it - 1 } ?: sceneIdx
                    if (targetIdx !in scenes.indices) {
                        VoiceCommandOutcome(false, "দৃশ্য ${cmd.sceneNumber} পাওয়া যায়নি (মোট ${scenes.size} টি দৃশ্য আছে)।")
                    } else {
                        _selectedSceneIndex.value = targetIdx
                        val autoAmbient = when (cmd.moodId) {
                            "rain" -> "rain"
                            "fog" -> "wind"
                            else -> scenes[targetIdx].ambientSound
                        }
                        updateScene(targetIdx) { it.copy(moodId = cmd.moodId, ambientSound = autoAmbient) }
                        VoiceCommandOutcome(true, "দৃশ্য ${targetIdx + 1}-এর আবহাওয়া/সময় পরিবর্তন: ${Catalogs.moodLabel(cmd.moodId)}।")
                    }
                }
            }
            is VoiceCommand.SetLighting -> {
                if (scenes.isEmpty()) {
                    VoiceCommandOutcome(false, "আলো পরিবর্তনের জন্য কোনো দৃশ্য নেই।")
                } else {
                    updateScene(sceneIdx) { it.copy(lighting = cmd.lighting) }
                    VoiceCommandOutcome(true, "দৃশ্য ${sceneIdx + 1}-এর আলো পরিবর্তন: ${Catalogs.lightingLabel(cmd.lighting)}।")
                }
            }
            is VoiceCommand.SetVisualStyle -> {
                updateSettings { it.copy(visualStyle = cmd.visualStyle) }
                VoiceCommandOutcome(true, "ভিজ্যুয়াল স্টাইল পরিবর্তন: ${Catalogs.visualStyleLabel(cmd.visualStyle)}।")
            }
            is VoiceCommand.AddProp -> {
                if (scenes.isEmpty()) {
                    VoiceCommandOutcome(false, "প্রপস যোগ করার জন্য কোনো দৃশ্য নেই।")
                } else {
                    toggleSceneProp(sceneIdx, cmd.propId)
                    VoiceCommandOutcome(true, "প্রপস '${cmd.propId}' আপডেট করা হয়েছে।")
                }
            }
            is VoiceCommand.AddSticker -> {
                if (scenes.isEmpty()) {
                    VoiceCommandOutcome(false, "স্টিকার যোগ করার জন্য কোনো দৃশ্য নেই।")
                } else {
                    addSticker(sceneIdx, cmd.emoji)
                    VoiceCommandOutcome(true, "স্টিকার ${cmd.emoji} যোগ করা হয়েছে।")
                }
            }
            is VoiceCommand.ToggleCaption -> {
                val next = cmd.enabled ?: !_currentProject.value.settings.captionOn
                updateSettings { it.copy(captionOn = next) }
                VoiceCommandOutcome(true, if (next) "ক্যাপশন চালু করা হয়েছে।" else "ক্যাপশন বন্ধ করা হয়েছে।")
            }
            // --- Animation & Camera ---
            is VoiceCommand.SetCamera -> {
                if (scenes.isEmpty()) {
                    VoiceCommandOutcome(false, "ক্যামেরা পরিবর্তনের জন্য কোনো দৃশ্য নেই।")
                } else {
                    updateScene(sceneIdx) { sc ->
                        sc.copy(
                            cameraAngle = cmd.angle ?: sc.cameraAngle,
                            cameraMovement = cmd.movement ?: sc.cameraMovement
                        )
                    }
                    VoiceCommandOutcome(true, "ক্যামেরা আপডেট করা হয়েছে (${Catalogs.cameraAngleLabel(_currentProject.value.scenes.getOrNull(sceneIdx)?.cameraAngle ?: "wide")})।")
                }
            }
            is VoiceCommand.SetEmotion -> {
                if (scenes.isEmpty()) {
                    VoiceCommandOutcome(false, "ইমোশন পরিবর্তনের জন্য কোনো দৃশ্য নেই।")
                } else {
                    updateScene(sceneIdx) { sc ->
                        val updatedDl = if (sc.dialogues.isNotEmpty()) {
                            sc.dialogues.mapIndexed { idx, d -> if (idx == 0) d.copy(emotion = cmd.emotion) else d }
                        } else sc.dialogues
                        val mappedAction = when (cmd.emotion) {
                            "happy", "funny" -> "smile"
                            "sad" -> "cry"
                            "angry" -> "angry"
                            "surprise" -> "surprise"
                            else -> sc.primaryAction
                        }
                        sc.copy(dialogues = updatedDl, primaryAction = mappedAction)
                    }
                    VoiceCommandOutcome(true, "দৃশ্য ${sceneIdx + 1}-এ ইমোশন '${cmd.emotion}' প্রয়োগ করা হয়েছে।")
                }
            }
            is VoiceCommand.SetAction -> {
                if (scenes.isEmpty()) {
                    VoiceCommandOutcome(false, "অ্যাকশন পরিবর্তনের জন্য কোনো দৃশ্য নেই।")
                } else {
                    updateScene(sceneIdx) { it.copy(primaryAction = cmd.action) }
                    VoiceCommandOutcome(true, "অ্যাকশন পরিবর্তন: ${Catalogs.animationLabel(cmd.action)}।")
                }
            }
            // --- Audio ---
            is VoiceCommand.AddDialogue -> {
                val speakerId = scenes.getOrNull(sceneIdx)?.primarySpeakerId?.ifBlank { null }
                    ?: _currentProject.value.characters.firstOrNull()?.id
                if (scenes.isEmpty() || speakerId == null) {
                    VoiceCommandOutcome(false, "সংলাপ যোগ করার জন্য অন্তত ১টি দৃশ্য ও চরিত্র প্রয়োজন।")
                } else {
                    addDialogue(sceneIdx, speakerId, cmd.text)
                    VoiceCommandOutcome(true, "দৃশ্য ${sceneIdx + 1}-এ নতুন সংলাপ যোগ হয়েছে।")
                }
            }
            is VoiceCommand.PreviewTts -> {
                val firstDl = scenes.getOrNull(sceneIdx)?.dialogues?.firstOrNull()
                val sample = firstDl?.text.orEmpty()
                val detectedLang = VoiceCommandParser.detectLanguage(sample)
                val status = voiceStatus.value
                if (sample.isBlank()) {
                    VoiceCommandOutcome(false, "পড়ে শোনানোর জন্য কোনো সংলাপ নেই।")
                } else if (!status.isReady) {
                    VoiceCommandOutcome(false, "ডিভাইসের TTS ইঞ্জিন প্রস্তুত নয়।")
                } else if (detectedLang == "Bangla" && !status.hasBanglaVoice) {
                    VoiceCommandOutcome(false, "ডিভাইসে বাংলা TTS ভয়েস প্যাক নেই। Settings থেকে বাংলা ডাউনলোড করুন।")
                } else if (detectedLang == "English" && !status.hasEnglishVoice) {
                    VoiceCommandOutcome(false, "ডিভাইসে ইংরেজি TTS ভয়েস প্যাক নেই।")
                } else {
                    if (firstDl != null) {
                        previewVoiceForDialogue(sceneIdx, firstDl)
                    } else {
                        previewVoice(sample, 1f, 1f)
                    }
                    VoiceCommandOutcome(true, "সংলাপ পড়ে শোনানো হচ্ছে।")
                }
            }
            is VoiceCommand.PolishDialogues -> {
                var polishedCount = 0
                updateProject { p ->
                    p.copy(
                        scenes = p.scenes.map { sc ->
                            sc.copy(
                                dialogues = sc.dialogues.map { dl ->
                                    val cleaned = dl.text.trim().replace(Regex("\\s+"), " ")
                                    val punctuated = if (cleaned.isNotEmpty() && cleaned.last() !in setOf('।', '.', '!', '?')) {
                                        if (cleaned.any { it in '\u0980'..'\u09FF' }) "$cleaned।" else "$cleaned."
                                    } else cleaned
                                    val naturalPause = dl.pauseAfterSec.coerceIn(0.28f, 0.75f)
                                    if (punctuated != dl.text || naturalPause != dl.pauseAfterSec) polishedCount++
                                    dl.copy(text = punctuated, pauseAfterSec = naturalPause)
                                }
                            )
                        }
                    )
                }
                if (polishedCount > 0) {
                    VoiceCommandOutcome(true, "$polishedCount টি সংলাপ আরও স্বাভাবিক ও স্পষ্ট করা হয়েছে।")
                } else {
                    VoiceCommandOutcome(true, "সব সংলাপ ইতিমধ্যেই সুন্দরভাবে সাজানো আছে।")
                }
            }
            is VoiceCommand.SetBgm -> {
                if (cmd.targetLastScene && scenes.isNotEmpty()) {
                    val lastIdx = scenes.lastIndex
                    updateScene(lastIdx) { it.copy(bgmMood = cmd.bgmMood) }
                    VoiceCommandOutcome(true, "শেষ দৃশ্যের (দৃশ্য ${lastIdx + 1}) মিউজিক মুড: ${cmd.bgmMood}।")
                } else {
                    updateSettings { it.copy(bgmMood = cmd.bgmMood) }
                    VoiceCommandOutcome(true, "ব্যাকগ্রাউন্ড মিউজিক মুড: ${cmd.bgmMood}।")
                }
            }
            is VoiceCommand.SetSfx -> {
                if (scenes.isEmpty()) {
                    VoiceCommandOutcome(false, "SFX যোগ করার জন্য কোনো দৃশ্য নেই।")
                } else {
                    updateScene(sceneIdx) { it.copy(sfxId = cmd.sfxId) }
                    previewSfx(cmd.sfxId)
                    VoiceCommandOutcome(true, "দৃশ্য ${sceneIdx + 1}-এ SFX '${cmd.sfxId}' যুক্ত হয়েছে।")
                }
            }
            is VoiceCommand.AdjustVolume -> {
                val curVol = _currentProject.value.settings.musicFileVolume
                val nextVol = (cmd.absolute ?: (curVol + (cmd.delta ?: 0f))).coerceIn(0f, 1f)
                if (nextVol > 0.01f) lastNonZeroMusicVolume = nextVol
                updateSettings { it.copy(musicFileVolume = nextVol, bgmVolume = nextVol) }
                bgmPlayer.setVolume(nextVol)
                syncMoodBgmState(isDucked = false)
                VoiceCommandOutcome(true, "মিউজিক ভলিউম ${(nextVol * 100).toInt()}% করা হয়েছে।")
            }
            is VoiceCommand.AdjustSpeed -> {
                if (scenes.isEmpty()) {
                    VoiceCommandOutcome(false, "গতি পরিবর্তনের জন্য কোনো দৃশ্য নেই।")
                } else {
                    val curSpeed = scenes[sceneIdx].dialogues.firstOrNull()?.speed ?: 1f
                    val nextSpeed = (cmd.absolute ?: (curSpeed + (cmd.delta ?: 0f))).coerceIn(0.5f, 2.0f)
                    updateScene(sceneIdx) { sc ->
                        sc.copy(dialogues = sc.dialogues.map { it.copy(speed = nextSpeed) })
                    }
                    VoiceCommandOutcome(true, "দৃশ্য ${sceneIdx + 1}-এর গতি ${"%.2f".format(nextSpeed)}x করা হয়েছে।")
                }
            }
            is VoiceCommand.ToggleMute -> {
                val curVol = _currentProject.value.settings.musicFileVolume
                val curMuted = curVol <= 0.01f
                val targetMuted = cmd.muted ?: !curMuted
                if (targetMuted && !curMuted) {
                    lastNonZeroMusicVolume = curVol.coerceIn(0.05f, 1f)
                }
                val nextVol = if (targetMuted) 0f else lastNonZeroMusicVolume.coerceIn(0.05f, 1f)
                updateSettings { it.copy(musicFileVolume = nextVol, bgmVolume = nextVol) }
                bgmPlayer.setVolume(nextVol)
                syncMoodBgmState(isDucked = false)
                VoiceCommandOutcome(true, if (targetMuted) "মিউজিক মিউট করা হয়েছে।" else "মিউট খোলা হয়েছে (${(nextVol * 100).toInt()}%)।")
            }
            // --- Playback Controls ---
            is VoiceCommand.PlayPlayback -> {
                if (scenes.isEmpty()) {
                    VoiceCommandOutcome(false, "প্লেব্যাক করার জন্য কোনো দৃশ্য নেই।")
                } else {
                    startPlayback()
                    if (_isPlaying.value) {
                        onNavigate("preview")
                        VoiceCommandOutcome(true, "প্লেব্যাক চালু করা হয়েছে।")
                    } else {
                        VoiceCommandOutcome(false, "কল বা অন্য অডিওর কারণে প্লেব্যাক চালু করা যায়নি।")
                    }
                }
            }
            is VoiceCommand.PausePlayback -> {
                val wasPlaying = _isPlaying.value
                pausePlayback()
                VoiceCommandOutcome(
                    true,
                    if (wasPlaying) "প্লেব্যাক বিরতি দেওয়া হয়েছে।" else "প্লেব্যাক ইতিমধ্যেই বিরতিতে আছে।"
                )
            }
            is VoiceCommand.StopPlayback -> {
                val wasPlaying = _isPlaying.value
                stopPlayback()
                when {
                    wasPlaying -> VoiceCommandOutcome(true, "প্লেব্যাক বন্ধ করা হয়েছে।")
                    _aiState.value is AiGenerationState.Running -> {
                        cancelAiGeneration()
                        VoiceCommandOutcome(true, "AI গল্প তৈরি বন্ধ করা হয়েছে।")
                    }
                    _exportState.value is ExportState.Running -> {
                        cancelExport()
                        VoiceCommandOutcome(true, "ভিডিও এক্সপোর্ট বন্ধ করা হয়েছে।")
                    }
                    else -> VoiceCommandOutcome(true, "প্লেব্যাক বন্ধ করা হয়েছে।")
                }
            }
            // --- Navigation ---
            is VoiceCommand.Navigate -> {
                val msg = when (cmd.route) {
                    "history" -> {
                        requestOpenHistory()
                        "প্রজেক্ট হিস্টোরি খোলা হচ্ছে।"
                    }
                    "settings" -> {
                        requestOpenSettings()
                        "সেটিংস ও ডায়াগনস্টিকস খোলা হচ্ছে।"
                    }
                    else -> "স্ক্রিনে যাওয়া হচ্ছে: ${cmd.route}।"
                }
                onNavigate(cmd.route)
                VoiceCommandOutcome(true, msg)
            }
        }
        val stopsAutoLoop = outcome.success && when (cmd) {
            is VoiceCommand.Navigate,
            is VoiceCommand.PlayPlayback,
            is VoiceCommand.StopPlayback,
            is VoiceCommand.ExportProject,
            is VoiceCommand.ImportProject,
            is VoiceCommand.OpenProject,
            is VoiceCommand.CreateStoryFromPrompt,
            is VoiceCommand.ContinueNextEpisode,
            is VoiceCommand.RegenerateStory -> true
            else -> false
        }
        val finalTrace = baseTrace.copy(
            voiceState = if (outcome.success) VoiceSessionState.RESPONDING else VoiceSessionState.ERROR,
            target = VoiceCommandParser.extractTarget(cmd),
            safetyStatus = if (outcome.success) "EXECUTED" else "EXECUTION_FAILED",
            executed = outcome.success,
            outcomeMessage = outcome.message,
            errorDetail = if (outcome.success) "" else outcome.message
        )
        val tracedOutcome = outcome.copy(trace = finalTrace, stopsAutoLoop = stopsAutoLoop)
        _lastVoiceTrace.value = finalTrace
        recordVoiceHistory(rawText, tracedOutcome.success, tracedOutcome.message)
        showToast(tracedOutcome.message)
        // Spoken TTS confirmation for Voice-First UX (skip PlayPlayback/StopPlayback so TTS never steals video focus or breaks silence!)
        val ttsStatus = voiceStatus.value
        val skipFeedbackTts = cmd is VoiceCommand.PreviewTts ||
            (cmd is VoiceCommand.PlayPlayback && tracedOutcome.success) ||
            cmd is VoiceCommand.StopPlayback
        if (_voiceResponseTtsEnabled.value && !skipFeedbackTts && ttsStatus.isReady) {
            val lang = VoiceCommandParser.detectLanguage(tracedOutcome.message)
            val packAvailable = if (lang == "Bangla") ttsStatus.hasBanglaVoice else ttsStatus.hasEnglishVoice
            if (packAvailable) {
                voiceProvider.speakPreview(tracedOutcome.message, lang, 1.05f, 1.0f)
            }
        }
        return tracedOutcome
    }

    private fun recordVoiceHistory(rawText: String, success: Boolean, message: String) {
        val entry = VoiceHistoryEntry(rawText.trim().take(100), success, message.take(140))
        _voiceCommandHistory.value = (listOf(entry) + _voiceCommandHistory.value).take(20)
    }

    // --- Reference Inputs (Video, Style Image, Custom Font) ---

    private fun resolveDisplayName(uri: Uri, fallback: String): String {
        return try {
            getApplication<Application>().contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) c.getString(0)?.takeIf { it.isNotBlank() } else null
            } ?: fallback
        } catch (_: Exception) {
            fallback
        }
    }

    private fun isValidImageFile(file: File): Boolean {
        return try {
            if (!file.exists() || file.length() < 12L) return false
            val header = ByteArray(12)
            val read = file.inputStream().use { it.read(header) }
            if (read < 12) return false
            val isPng = header[0] == 0x89.toByte() && header[1] == 0x50.toByte() &&
                header[2] == 0x4E.toByte() && header[3] == 0x47.toByte()
            val isJpeg = header[0] == 0xFF.toByte() && header[1] == 0xD8.toByte() && header[2] == 0xFF.toByte()
            val isGif = header[0] == 'G'.code.toByte() && header[1] == 'I'.code.toByte() &&
                header[2] == 'F'.code.toByte() && header[3] == '8'.code.toByte()
            val isWebp = header[0] == 'R'.code.toByte() && header[1] == 'I'.code.toByte() &&
                header[2] == 'F'.code.toByte() && header[3] == 'F'.code.toByte() &&
                header[8] == 'W'.code.toByte() && header[9] == 'E'.code.toByte() &&
                header[10] == 'B'.code.toByte() && header[11] == 'P'.code.toByte()
            val isBmp = header[0] == 'B'.code.toByte() && header[1] == 'M'.code.toByte()
            if (!isPng && !isJpeg && !isGif && !isWebp && !isBmp) return false

            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(file.absolutePath, bounds)
            bounds.outWidth > 0 && bounds.outHeight > 0
        } catch (_: Exception) {
            false
        }
    }

    private fun isValidVideoFile(file: File): Boolean {
        val mmr = android.media.MediaMetadataRetriever()
        return try {
            mmr.setDataSource(file.absolutePath)
            val hasVideo = mmr.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_HAS_VIDEO)
            val durMs = mmr.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
            (hasVideo == "yes" || durMs > 0L)
        } catch (_: Exception) {
            false
        } finally {
            try { mmr.release() } catch (_: Exception) {}
        }
    }

    fun importReferenceVideo(uri: Uri) {
        viewModelScope.launch {
            val displayName = resolveDisplayName(uri, "reference_video.mp4")
            repository.copyUriToMedia(uri, "refvid", "mp4", maxBytes = 80L * 1024L * 1024L).fold(
                onSuccess = { file ->
                    val valid = withContext(Dispatchers.IO) { isValidVideoFile(file) }
                    if (!valid) {
                        file.delete()
                        showToast("অবৈধ বা নষ্ট ভিডিও ফাইল। সঠিক MP4 ভিডিও নির্বাচন করুন।")
                        return@fold
                    }
                    updateProject { p ->
                        p.copy(
                            references = p.references.copy(
                                referenceVideoPath = file.absolutePath,
                                referenceVideoName = displayName.take(120),
                                styleProfile = null
                            )
                        )
                    }
                    showToast("রেফারেন্স ভিডিও যুক্ত হয়েছে: $displayName")
                },
                onFailure = { e -> showToast("ভিডিও ইমপোর্ট ব্যর্থ: ${e.message}") }
            )
        }
    }

    fun importStyleImage(uri: Uri) {
        viewModelScope.launch {
            val displayName = resolveDisplayName(uri, "style_ref.png")
            repository.copyUriToMedia(uri, "refimg", "png", maxBytes = 12L * 1024L * 1024L).fold(
                onSuccess = { file ->
                    val valid = withContext(Dispatchers.IO) { isValidImageFile(file) }
                    if (!valid) {
                        file.delete()
                        showToast("অবৈধ বা নষ্ট ছবি ফাইল। সঠিক PNG/JPG ছবি নির্বাচন করুন।")
                        return@fold
                    }
                    updateProject { p ->
                        p.copy(
                            references = p.references.copy(
                                styleImagePath = file.absolutePath,
                                styleImageName = displayName.take(120)
                            )
                        )
                    }
                    showToast("স্টাইল রেফারেন্স ছবি যুক্ত হয়েছে")
                },
                onFailure = { e -> showToast("ছবি ইমপোর্ট ব্যর্থ: ${e.message}") }
            )
        }
    }

    fun importCustomFont(uri: Uri) {
        viewModelScope.launch {
            val displayName = resolveDisplayName(uri, "custom_font.ttf")
            val ext = displayName.substringAfterLast('.', "ttf").lowercase().takeIf { it in setOf("ttf", "otf") } ?: "ttf"
            repository.copyUriToMedia(uri, "font", ext, maxBytes = 15L * 1024L * 1024L).fold(
                onSuccess = { file ->
                    if (file.length() > 15L * 1024L * 1024L) {
                        file.delete()
                        showToast("ফন্ট ফাইল সর্বোচ্চ ১৫ MB হতে পারবে।")
                        return@fold
                    }
                    val validFont = try {
                        Typeface.createFromFile(file) != null
                    } catch (_: Exception) {
                        false
                    }
                    if (!validFont) {
                        file.delete()
                        showToast("অবৈধ ফন্ট ফাইল (.ttf বা .otf নির্বাচন করুন)।")
                        return@fold
                    }
                    updateProject { p ->
                        p.copy(
                            references = p.references.copy(
                                customFontPath = file.absolutePath,
                                customFontName = displayName.take(120)
                            )
                        )
                    }
                    showToast("কাস্টম ফন্ট যুক্ত হয়েছে: $displayName")
                },
                onFailure = { e -> showToast("ফন্ট ইমপোর্ট ব্যর্থ: ${e.message}") }
            )
        }
    }

    fun clearReference(kind: String) {
        updateProject { p ->
            val r = p.references
            p.copy(
                references = when (kind) {
                    "video" -> r.copy(referenceVideoPath = null, referenceVideoName = "", styleProfile = null)
                    "style" -> r.copy(styleImagePath = null, styleImageName = "")
                    "font" -> r.copy(customFontPath = null, customFontName = "")
                    else -> r
                }
            )
        }
        showToast("রেফারেন্স মুছে ফেলা হয়েছে")
    }

    fun analyzeCurrentReferenceVideo() {
        if (_referenceAnalyzing.value) return
        val refs = _currentProject.value.references
        val path = refs.referenceVideoPath
        if (path.isNullOrBlank() || !File(path).exists()) {
            showToast("প্রথমে একটি রেফারেন্স ভিডিও (MP4) নির্বাচন করুন।")
            return
        }
        viewModelScope.launch {
            _referenceAnalyzing.value = true
            try {
                val frames = withContext(Dispatchers.IO) { extractReferenceKeyframes(path, maxFrames = 5) }
                if (frames.isEmpty()) {
                    showToast("ভিডিও থেকে ফ্রেম পড়া যায়নি। অন্য MP4 ভিডিও চেষ্টা করুন।")
                    return@launch
                }
                val res = try {
                    activeAi.analyzeReferenceVideo(frames, refs.referenceVideoName.ifBlank { "reference.mp4" })
                } finally {
                    frames.forEach { if (!it.isRecycled) it.recycle() }
                }
                res.fold(
                    onSuccess = { profile ->
                        updateProject { p ->
                            p.copy(references = p.references.copy(styleProfile = profile))
                        }
                        showToast("রেফারেন্স ভিডিও বিশ্লেষণ সম্পন্ন হয়েছে!")
                    },
                    onFailure = { e ->
                        if (e is CancellationException) throw e
                        showToast("ভিডিও বিশ্লেষণ ব্যর্থ: ${e.message ?: "ইন্টারনেট সংযোগ পরীক্ষা করুন"}")
                    }
                )
            } finally {
                _referenceAnalyzing.value = false
            }
        }
    }

    private fun extractReferenceKeyframes(videoPath: String, maxFrames: Int): List<Bitmap> {
        val mmr = android.media.MediaMetadataRetriever()
        val result = mutableListOf<Bitmap>()
        return try {
            mmr.setDataSource(videoPath)
            val durationMs = mmr.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 4000L
            val step = (durationMs.coerceAtLeast(1000L) / (maxFrames + 1)).coerceAtLeast(200L)
            for (i in 1..maxFrames) {
                val timeUs = (step * i) * 1000L
                val raw = mmr.getFrameAtTime(timeUs, android.media.MediaMetadataRetriever.OPTION_CLOSEST_SYNC) ?: continue
                val maxSide = maxOf(raw.width, raw.height).coerceAtLeast(1)
                val targetMax = 512f
                val scaled = if (maxSide > targetMax) {
                    val ratio = targetMax / maxSide
                    Bitmap.createScaledBitmap(
                        raw,
                        (raw.width * ratio).toInt().coerceAtLeast(1),
                        (raw.height * ratio).toInt().coerceAtLeast(1),
                        true
                    ).also { if (it !== raw) raw.recycle() }
                } else raw
                result.add(scaled)
            }
            result
        } catch (_: Exception) {
            result
        } finally {
            try { mmr.release() } catch (_: Exception) {}
        }
    }

    fun regenerateScene(sceneIndex: Int, instruction: String) {
        if (_aiHelperLoading.value) return
        val current = _currentProject.value
        val existingScene = current.scenes.getOrNull(sceneIndex) ?: return
        helperJob?.cancel()
        helperJob = viewModelScope.launch {
            _aiHelperLoading.value = true
            try {
                val res = activeAi.regenerateSingleScene(current, sceneIndex, instruction.trim().take(500))
                res.fold(
                    onSuccess = { newScene ->
                        val driftIssues = com.example.engine.StoryConsistencyAuditor.validateRegeneratedScene(
                            plan = current.storyPlan,
                            sceneIndex = sceneIndex,
                            candidate = newScene
                        )
                        if (driftIssues.isNotEmpty() && instruction.isBlank()) {
                            showToast("দৃশ্য ${sceneIndex + 1} রিজেনারেট বাতিল: ${driftIssues.first()}")
                            return@fold
                        }
                        var appliedIndex = -1
                        var droppedAudioCount = 0
                        updateProject { p ->
                            val targetIdx = p.scenes.indexOfFirst { it.id == existingScene.id }
                            if (targetIdx < 0) return@updateProject p
                            appliedIndex = targetIdx
                            val updatedScenes = p.scenes.toMutableList()
                            val currentTarget = updatedScenes[targetIdx]
                            droppedAudioCount = currentTarget.dialogues.count { !it.audioPath.isNullOrBlank() }
                            val keepCast = newScene.castIds.toSet()
                            val mergedStartX = currentTarget.charStartX.filterKeys { it in keepCast }
                            val mergedEndX = currentTarget.charEndX.filterKeys { it in keepCast }
                            val mergedDepthY = currentTarget.charDepthY.filterKeys { it in keepCast }
                            val mergedPoses = currentTarget.charPoses.filterKeys { it in keepCast }
                            // Preserve user's custom visuals/stickers/caption/duration/layout styling on this scene
                            updatedScenes[targetIdx] = newScene.copy(
                                id = existingScene.id,
                                sceneNumber = targetIdx + 1,
                                durationOverrideSec = currentTarget.durationOverrideSec,
                                customBgImagePath = currentTarget.customBgImagePath,
                                props = currentTarget.props,
                                stickers = currentTarget.stickers,
                                charStartX = mergedStartX.ifEmpty { newScene.charStartX },
                                charEndX = mergedEndX.ifEmpty { newScene.charEndX },
                                charDepthY = mergedDepthY.ifEmpty { newScene.charDepthY },
                                charPoses = mergedPoses.ifEmpty { newScene.charPoses },
                                captionOffsetY = currentTarget.captionOffsetY,
                                captionColorHex = currentTarget.captionColorHex
                            )
                            p.copy(scenes = updatedScenes)
                        }
                        if (appliedIndex >= 0) {
                            recordVersionSnapshotAsync(_currentProject.value, "দৃশ্য ${appliedIndex + 1} রিজেনারেট")
                            val audioWarn = if (droppedAudioCount > 0) {
                                " (সতর্কতা: আগের ${droppedAudioCount}টি রেকর্ড করা সংলাপ প্রতিস্থাপিত হয়েছে — চাইলে Undo করুন)"
                            } else ""
                            val driftWarn = if (driftIssues.isNotEmpty()) {
                                " (সামঞ্জস্য সতর্কতা: ${driftIssues.first()})"
                            } else ""
                            showToast("দৃশ্য ${appliedIndex + 1} নতুন করে তৈরি হয়েছে$audioWarn$driftWarn")
                        } else {
                            showToast("রিজেনারেট চলাকালে দৃশ্যটি মুছে ফেলা হয়েছে")
                        }
                    },
                    onFailure = { e ->
                        if (e is CancellationException) throw e
                        _lastFailedStage.value = "দৃশ্য ${sceneIndex + 1} রিজেনারেট"
                        lastRetryAction = { regenerateScene(sceneIndex, instruction) }
                        showToast("রিজেনারেট ব্যর্থ: ${e.message ?: "আবার চেষ্টা করুন"}")
                    }
                )
            } finally {
                _aiHelperLoading.value = false
            }
        }
    }

    /** Regenerates ONLY the background of a single scene, preserving dialogue, characters, voice, camera, and audio. */
    fun regenerateSceneBackground(sceneIndex: Int) {
        if (_aiHelperLoading.value) return
        val scene = _currentProject.value.scenes.getOrNull(sceneIndex) ?: return
        val targetId = scene.id
        helperJob = viewModelScope.launch {
            _aiHelperLoading.value = true
            try {
                val contextText = "${scene.title} ${scene.combinedText}".trim().ifBlank { _currentProject.value.title }
                val res = activeAi.suggestBackgroundId(contextText)
                val nextLoc = res.getOrNull()?.takeIf { id -> Catalogs.locations.any { it.id == id } && id != scene.locationId }
                    ?: run {
                        val ids = Catalogs.locations.map { it.id }
                        val idx = ids.indexOf(scene.locationId)
                        ids[(idx + 1).coerceAtLeast(0) % ids.size]
                    }
                updateProject { p ->
                    val idx = p.scenes.indexOfFirst { it.id == targetId }
                    if (idx < 0) return@updateProject p
                    val list = p.scenes.toMutableList()
                    list[idx] = list[idx].copy(locationId = nextLoc)
                    val updated = p.copy(scenes = list)
                    if (p.storyPlan != null) com.example.engine.StoryPlanBuilder.lockProject(updated) else updated
                }
                recordVersionSnapshotAsync(_currentProject.value, "দৃশ্য ${sceneIndex + 1} ব্যাকগ্রাউন্ড পরিবর্তন")
                showToast("দৃশ্য ${sceneIndex + 1}-এর ব্যাকগ্রাউন্ড পরিবর্তন: ${Catalogs.locationLabel(nextLoc)}")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _lastFailedStage.value = "ব্যাকগ্রাউন্ড পরিবর্তন"
                lastRetryAction = { regenerateSceneBackground(sceneIndex) }
                showToast("ব্যাকগ্রাউন্ড পরিবর্তন ব্যর্থ: ${e.message ?: "আবার চেষ্টা করুন"}")
            } finally {
                _aiHelperLoading.value = false
            }
        }
    }

    /** Cycles ONLY a character's voice profile and updates their dialogue lines, keeping face/story/scenes intact. */
    fun regenerateCharacterVoice(characterId: String) {
        val current = _currentProject.value
        val ch = current.characters.firstOrNull { it.id == characterId } ?: return
        val voicePresets = listOf(
            Triple("male", 0.96f, 1.0f),
            Triple("female", 1.12f, 0.98f),
            Triple("child", 1.3f, 1.05f),
            Triple("elder", 0.82f, 0.90f),
            Triple("funny", 1.22f, 1.08f),
            Triple("dramatic", 0.88f, 0.92f)
        )
        val curIdx = voicePresets.indexOfFirst { it.first == ch.voiceType }
        val (nextType, nextPitch, nextSpeed) = voicePresets[(curIdx + 1) % voicePresets.size]
        updateProject { p ->
            val updated = p.copy(
                characters = p.characters.map {
                    if (it.id == characterId) it.copy(voiceType = nextType, voicePitch = nextPitch, voiceSpeed = nextSpeed)
                    else it
                },
                scenes = p.scenes.map { sc ->
                    sc.copy(
                        dialogues = sc.dialogues.map { dl ->
                            if (dl.speakerId == characterId) {
                                dl.copy(voiceType = nextType, pitch = nextPitch, speed = nextSpeed)
                            } else dl
                        }
                    )
                }
            )
            if (p.storyPlan != null) com.example.engine.StoryPlanBuilder.lockProject(updated) else updated
        }
        recordVersionSnapshotAsync(_currentProject.value, "${ch.name}-এর ভয়েস পরিবর্তন")
        val label = Catalogs.voiceStyles.firstOrNull { it.id == nextType }?.labelBn ?: nextType
        showToast("${ch.name}-এর ভয়েস পরিবর্তন হয়েছে: $label")
    }

    /** Regenerates ONLY a character's visual look via AI, strictly preserving ID, name, voice, and scene references. */
    fun regenerateCharacterLook(characterId: String) {
        if (_aiHelperLoading.value) return
        val current = _currentProject.value
        val ch = current.characters.firstOrNull { it.id == characterId } ?: return
        helperJob = viewModelScope.launch {
            _aiHelperLoading.value = true
            try {
                val hint = "Refresh visual look (hair, outfit, colors) for existing character '${ch.name}' (${ch.age}y ${ch.gender} ${ch.species}) while keeping personality '${ch.personality}'."
                val res = activeAi.suggestCharacter(current, hint)
                res.fold(
                    onSuccess = { fresh ->
                        updateProject { p ->
                            val updated = p.copy(
                                characters = p.characters.map { existing ->
                                    if (existing.id == characterId) {
                                        existing.copy(
                                            hairStyle = fresh.hairStyle,
                                            hairColorHex = fresh.hairColorHex,
                                            outfitType = fresh.outfitType,
                                            shirtColorHex = fresh.shirtColorHex,
                                            pantsColorHex = fresh.pantsColorHex,
                                            accessories = fresh.accessories,
                                            handItem = fresh.handItem,
                                            description = fresh.description.ifBlank { existing.description }
                                        )
                                    } else existing
                                }
                            )
                            if (p.storyPlan != null) com.example.engine.StoryPlanBuilder.lockProject(updated) else updated
                        }
                        recordVersionSnapshotAsync(_currentProject.value, "${ch.name}-এর লুক পরিবর্তন")
                        showToast("${ch.name}-এর নতুন লুক তৈরি হয়েছে (নাম ও ভয়েস অপরিবর্তিত)")
                    },
                    onFailure = { e ->
                        if (e is CancellationException) throw e
                        _lastFailedStage.value = "${ch.name}-এর লুক পরিবর্তন"
                        lastRetryAction = { regenerateCharacterLook(characterId) }
                        showToast("লুক পরিবর্তন ব্যর্থ: ${e.message ?: "ইন্টারনেট পরীক্ষা করুন"}")
                    }
                )
            } finally {
                _aiHelperLoading.value = false
            }
        }
    }

    fun aiSuggestDialogue(sceneIndex: Int, hint: String) {
        if (_aiHelperLoading.value) return
        val scene = _currentProject.value.scenes.getOrNull(sceneIndex) ?: return
        val targetSceneId = scene.id
        helperJob = viewModelScope.launch {
            _aiHelperLoading.value = true
            try {
                val res = activeAi.suggestDialogue(_currentProject.value, scene, hint.trim().take(400))
                res.fold(
                    onSuccess = { lineText ->
                        val curIdx = _currentProject.value.scenes.indexOfFirst { it.id == targetSceneId }
                        if (curIdx < 0) {
                            showToast("সংলাপ সাজেশন চলাকালে দৃশ্যটি মুছে ফেলা হয়েছে")
                            return@fold
                        }
                        val speaker = scene.primarySpeakerId.ifBlank { _currentProject.value.characters.firstOrNull()?.id.orEmpty() }
                        if (speaker.isBlank()) {
                            showToast("সংলাপ যোগ করার জন্য কোনো চরিত্র পাওয়া যায়নি")
                            return@fold
                        }
                        addDialogue(curIdx, speaker, lineText)
                        showToast("AI সংলাপ যোগ করা হয়েছে")
                    },
                    onFailure = { e ->
                        if (e is CancellationException) throw e
                        showToast("সংলাপ সাজেশন ব্যর্থ: ${e.message ?: "আবার চেষ্টা করুন"}")
                    }
                )
            } finally {
                _aiHelperLoading.value = false
            }
        }
    }

    fun aiSuggestCharacter(hint: String, onReady: (CharacterProfile) -> Unit) {
        if (_aiHelperLoading.value) return
        helperJob = viewModelScope.launch {
            _aiHelperLoading.value = true
            try {
                val res = activeAi.suggestCharacter(_currentProject.value, hint.trim().take(400))
                res.fold(
                    onSuccess = { ch ->
                        addOrUpdateCharacter(ch)
                        onReady(ch)
                        showToast("AI চরিত্র '${ch.name}' যুক্ত হয়েছে")
                    },
                    onFailure = { e ->
                        if (e is CancellationException) throw e
                        showToast("চরিত্র সাজেশন ব্যর্থ: ${e.message ?: "আবার চেষ্টা করুন"}")
                    }
                )
            } finally {
                _aiHelperLoading.value = false
            }
        }
    }

    fun aiSuggestBackground(sceneIndex: Int) {
        if (_aiHelperLoading.value) return
        val scene = _currentProject.value.scenes.getOrNull(sceneIndex) ?: return
        val ctx = "${scene.title}: ${scene.combinedText}".ifBlank { _currentProject.value.concept }
        helperJob = viewModelScope.launch {
            _aiHelperLoading.value = true
            try {
                val res = activeAi.suggestBackgroundId(ctx)
                res.fold(
                    onSuccess = { locId ->
                        updateScene(sceneIndex) { it.copy(locationId = locId) }
                        showToast("পটভূমি নির্বাচিত: ${Catalogs.locationLabel(locId)}")
                    },
                    onFailure = { e ->
                        if (e is CancellationException) throw e
                        showToast("পটভূমি সাজেশন ব্যর্থ: ${e.message ?: "আবার চেষ্টা করুন"}")
                    }
                )
            } finally {
                _aiHelperLoading.value = false
            }
        }
    }

    fun generateYoutubeMetadata() {
        if (_aiHelperLoading.value) return
        helperJob = viewModelScope.launch {
            _aiHelperLoading.value = true
            try {
                val res = activeAi.generateYoutubeMetadata(_currentProject.value)
                res.fold(
                    onSuccess = { meta ->
                        _youtubeMetadata.value = meta
                        showToast("ইউটিউব টাইটেল ও ট্যাগ তৈরি হয়েছে")
                    },
                    onFailure = { e ->
                        if (e is CancellationException) throw e
                        showToast("মেটাডেটা তৈরি ব্যর্থ: ${e.message ?: "আবার চেষ্টা করুন"}")
                    }
                )
            } finally {
                _aiHelperLoading.value = false
            }
        }
    }

    // --- Manual Mode: Story & Settings ---

    fun updateStoryMeta(name: String, title: String, concept: String, fullStory: String, moral: String) {
        updateProject { p ->
            p.copy(name = name, title = title, concept = concept, fullStory = fullStory, moralOrEnding = moral)
        }
    }

    fun updateRawScript(script: String) {
        updateProject(recordUndo = false) { it.copy(rawScript = script) }
    }

    fun parseScriptIntoScenes(script: String) {
        if (script.isBlank()) {
            showToast("স্ক্রিপ্ট খালি! কিছু সংলাপ লিখুন।")
            return
        }
        updateProject { p -> ScriptParser.parseIntoProject(p, script) }
        _selectedSceneIndex.value = 0
        recordVersionSnapshotAsync(_currentProject.value, "স্ক্রিপ্ট পার্স")
        showToast("স্ক্রিপ্ট থেকে ${_currentProject.value.scenes.size} টি দৃশ্য তৈরি হয়েছে")
    }

    fun updateSettings(transform: (ProjectSettings) -> ProjectSettings) {
        updateProject { p -> p.copy(settings = transform(p.settings)) }
    }

    // --- Characters ---

    fun addOrUpdateCharacter(character: CharacterProfile) {
        val clean = ProjectCodec.normalizeCharacter(character)
        updateProject { p ->
            val exists = p.characters.any { it.id == clean.id }
            val newChars = if (exists) {
                p.characters.map { if (it.id == clean.id) clean else it }
            } else {
                p.characters + clean
            }
            p.copy(characters = newChars)
        }
    }

    fun deleteCharacter(charId: String) {
        val p = _currentProject.value
        if (p.characters.size <= 1) {
            showToast("অন্তত ১টি চরিত্র থাকতে হবে")
            return
        }
        val affectedLines = p.scenes.sumOf { sc -> sc.dialogues.count { it.speakerId == charId } }
        updateProject { cur -> cur.copy(characters = cur.characters.filterNot { it.id == charId }) }
        recordVersionSnapshotAsync(_currentProject.value, "চরিত্র মুছে ফেলা")
        if (affectedLines > 0) {
            showToast("চরিত্র মুছে ফেলা হয়েছে — $affectedLines টি সংলাপের বক্তা আবার নির্বাচন করুন")
        } else {
            showToast("চরিত্র মুছে ফেলা হয়েছে")
        }
    }

    fun saveCharacterToLibrary(character: CharacterProfile) {
        viewModelScope.launch {
            repository.saveReusableCharacter(character)
            showToast("'${character.name}' লাইব্রেরিতে সংরক্ষিত হয়েছে")
        }
    }

    fun deleteCharacterFromLibrary(charId: String) {
        viewModelScope.launch {
            repository.deleteReusableCharacter(charId)
            showToast("লাইব্রেরি থেকে চরিত্র মুছে ফেলা হয়েছে")
        }
    }

    fun addCharacterFromLibrary(preset: CharacterProfile) {
        val clone = preset.copy(id = newId("ch"), isReusable = false)
        addOrUpdateCharacter(clone)
        showToast("'${clone.name}' প্রজেক্টে যোগ হয়েছে")
    }

    fun importCharacterImage(characterId: String, uri: Uri, removeBg: Boolean) {
        viewModelScope.launch {
            try {
                val res = withContext(Dispatchers.IO) {
                    val copied = repository.copyUriToMedia(uri, "char", "png", maxBytes = 12L * 1024L * 1024L).getOrThrow()
                    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                    BitmapFactory.decodeFile(copied.absolutePath, bounds)
                    if (bounds.outWidth <= 0 || bounds.outHeight <= 0) {
                        copied.delete()
                        throw IllegalStateException("ছবিটি ডিকোড করা যায়নি।")
                    }
                    if (removeBg) {
                        var sample = 1
                        while (maxOf(bounds.outWidth, bounds.outHeight) / sample > 1280) {
                            sample *= 2
                        }
                        val opts = BitmapFactory.Options().apply { inSampleSize = sample }
                        val bmp = BitmapFactory.decodeFile(copied.absolutePath, opts)
                            ?: run {
                                copied.delete()
                                throw IllegalStateException("ছবিটি ডিকোড করা যায়নি।")
                            }
                        val cleaned = BgRemover.removeSolidBackground(bmp, tolerance = 44)
                        copied.outputStream().use { out -> cleaned.compress(Bitmap.CompressFormat.PNG, 95, out) }
                        if (!bmp.isRecycled) bmp.recycle()
                        if (!cleaned.isRecycled) cleaned.recycle()
                    }
                    copied.absolutePath
                }
                val exists = _currentProject.value.characters.any { it.id == characterId }
                if (!exists) {
                    runCatching { File(res).delete() }
                    showToast("চরিত্রটি মুছে ফেলা হওয়ায় ছবি সংরক্ষিত হয়নি")
                    return@launch
                }
                CartoonCanvasRenderer.clearImageCache()
                updateProject { p ->
                    p.copy(characters = p.characters.map { if (it.id == characterId) it.copy(customImagePath = res) else it })
                }
                showToast(if (removeBg) "ছবি যুক্ত হয়েছে ও ব্যাকগ্রাউন্ড সরানো হয়েছে" else "চরিত্রের ছবি যুক্ত হয়েছে")
            } catch (e: Exception) {
                showToast("ছবি ইমপোর্ট ব্যর্থ: ${e.message ?: "অবৈধ ছবি"}")
            }
        }
    }

    // --- Scenes ---

    fun selectScene(index: Int) {
        val clamped = index.coerceIn(0, (_currentProject.value.scenes.size - 1).coerceAtLeast(0))
        _selectedSceneIndex.value = clamped
        _playbackTimeSec.value = sceneStartTimeSec(clamped)
    }

    fun updateScene(index: Int, transform: (CartoonScene) -> CartoonScene) {
        updateProject { p ->
            val list = p.scenes.toMutableList()
            if (index !in list.indices) return@updateProject p
            list[index] = transform(list[index])
            p.copy(scenes = list)
        }
    }

    fun addScene() {
        val p = _currentProject.value
        val newScene = CartoonScene(
            sceneNumber = p.scenes.size + 1,
            title = "দৃশ্য ${p.scenes.size + 1}",
            locationId = p.defaultLocationId,
            moodId = p.defaultMoodId,
            castIds = p.characters.take(2).map { it.id },
            primarySpeakerId = p.characters.firstOrNull()?.id.orEmpty()
        )
        updateProject { cur -> cur.copy(scenes = cur.scenes + newScene) }
        _selectedSceneIndex.value = _currentProject.value.scenes.lastIndex
        showToast("নতুন দৃশ্য যুক্ত হয়েছে")
    }

    fun duplicateScene(index: Int) {
        updateProject { p ->
            val target = p.scenes.getOrNull(index) ?: return@updateProject p
            val copy = ProjectCodec.deepCopyScene(target, index + 2)
            val list = p.scenes.toMutableList()
            list.add(index + 1, copy)
            p.copy(scenes = list)
        }
        _selectedSceneIndex.value = (index + 1).coerceAtMost(_currentProject.value.scenes.lastIndex)
        showToast("দৃশ্য কপি করা হয়েছে")
    }

    fun deleteScene(index: Int) {
        if (_currentProject.value.scenes.size <= 1) {
            showToast("অন্তত ১টি দৃশ্য থাকতে হবে")
            return
        }
        updateProject { p -> p.copy(scenes = p.scenes.filterIndexed { i, _ -> i != index }) }
        _selectedSceneIndex.value = _selectedSceneIndex.value.coerceIn(0, _currentProject.value.scenes.lastIndex)
        recordVersionSnapshotAsync(_currentProject.value, "দৃশ্য ${index + 1} মুছে ফেলা")
        showToast("দৃশ্য মুছে ফেলা হয়েছে")
    }

    fun moveScene(fromIndex: Int, toIndex: Int) {
        updateProject { p ->
            if (fromIndex !in p.scenes.indices || toIndex !in p.scenes.indices) return@updateProject p
            val list = p.scenes.toMutableList()
            val item = list.removeAt(fromIndex)
            list.add(toIndex, item)
            p.copy(scenes = list)
        }
        _selectedSceneIndex.value = toIndex
    }

    fun splitScene(index: Int) {
        val target = _currentProject.value.scenes.getOrNull(index) ?: return
        if (target.dialogues.size < 2) {
            showToast("দৃশ্য ভাগ করতে অন্তত ২টি সংলাপ থাকতে হবে")
            return
        }
        val mid = target.dialogues.size / 2
        val totalCount = target.dialogues.size.toFloat().coerceAtLeast(1f)
        val rawOverride = if (target.durationOverrideSec.isFinite() && target.durationOverrideSec >= 0.5f) target.durationOverrideSec else 0f
        val d1 = if (rawOverride > 0f) (rawOverride * (mid / totalCount)).let { if (it >= 0.5f) it else 0f } else 0f
        val d2 = if (rawOverride > 0f) (rawOverride - d1).let { if (it >= 0.5f) it else 0f } else 0f
        val part1 = target.copy(
            durationOverrideSec = d1,
            dialogues = target.dialogues.take(mid)
        )
        val part2 = ProjectCodec.deepCopyScene(target, index + 2).copy(
            title = "${target.title} (পর্ব ২)",
            durationOverrideSec = d2,
            dialogues = target.dialogues.drop(mid).map { it.copy(id = newId("dl")) }
        )
        updateProject { p ->
            val list = p.scenes.toMutableList()
            list[index] = part1
            list.add(index + 1, part2)
            p.copy(scenes = list)
        }
        recordVersionSnapshotAsync(_currentProject.value, "দৃশ্য ${index + 1} বিভাজন")
        showToast("দৃশ্য দুটি ভাগে বিভক্ত হয়েছে")
    }

    fun toggleSceneProp(sceneIndex: Int, propId: String) {
        updateScene(sceneIndex) { sc ->
            val next = if (propId in sc.props) sc.props - propId else sc.props + propId
            sc.copy(props = next)
        }
    }

    fun addSticker(sceneIndex: Int, emoji: String) {
        updateScene(sceneIndex) { sc ->
            val item = StickerItem(emoji = emoji, x = 0.25f + (sc.stickers.size % 4) * 0.16f, y = 0.24f)
            sc.copy(stickers = sc.stickers + item)
        }
    }

    fun removeSticker(sceneIndex: Int, stickerId: String) {
        updateScene(sceneIndex) { sc -> sc.copy(stickers = sc.stickers.filterNot { it.id == stickerId }) }
    }

    fun updateStickerPosition(sceneIndex: Int, stickerId: String, x: Float, y: Float, size: Float) {
        updateScene(sceneIndex) { sc ->
            sc.copy(
                stickers = sc.stickers.map {
                    if (it.id == stickerId) {
                        it.copy(
                            x = x.coerceIn(0.05f, 0.95f),
                            y = y.coerceIn(0.05f, 0.92f),
                            size = size.coerceIn(20f, 120f)
                        )
                    } else it
                }
            )
        }
    }

    fun importSceneBackground(sceneIndex: Int, uri: Uri) {
        val targetSceneId = _currentProject.value.scenes.getOrNull(sceneIndex)?.id ?: return
        viewModelScope.launch {
            repository.copyUriToMedia(uri, "bg", "jpg", maxBytes = 12L * 1024L * 1024L).fold(
                onSuccess = { f ->
                    val valid = withContext(Dispatchers.IO) { isValidImageFile(f) }
                    if (!valid) {
                        f.delete()
                        showToast("অবৈধ বা নষ্ট ব্যাকগ্রাউন্ড ছবি। সঠিক JPG/PNG ছবি দিন।")
                        return@fold
                    }
                    val curIdx = _currentProject.value.scenes.indexOfFirst { it.id == targetSceneId }
                    if (curIdx < 0) {
                        f.delete()
                        showToast("দৃশ্যটি মুছে ফেলা হওয়ায় ব্যাকগ্রাউন্ড সংরক্ষিত হয়নি")
                        return@fold
                    }
                    CartoonCanvasRenderer.clearImageCache()
                    updateScene(curIdx) { it.copy(customBgImagePath = f.absolutePath) }
                    showToast("কাস্টম ব্যাকগ্রাউন্ড যুক্ত হয়েছে")
                },
                onFailure = { e -> showToast("ব্যাকগ্রাউন্ড ইমপোর্ট ব্যর্থ: ${e.message}") }
            )
        }
    }

    // --- Dialogues & Voice ---

    fun addDialogue(sceneIndex: Int, speakerId: String, text: String) {
        val cleanText = text.trim()
        if (cleanText.isBlank()) {
            showToast("খালি সংলাপ যুক্ত করা যাবে না।")
            return
        }
        val ch = _currentProject.value.characters.firstOrNull { it.id == speakerId }
        val dl = DialogueLine(
            speakerId = speakerId,
            text = cleanText,
            speed = ch?.voiceSpeed ?: 1.0f,
            pitch = ch?.voicePitch ?: 1.0f
        )
        updateScene(sceneIndex) { sc ->
            val cast = if (speakerId in sc.castIds) sc.castIds else sc.castIds + speakerId
            sc.copy(castIds = cast, dialogues = sc.dialogues + dl)
        }
    }

    fun updateDialogue(sceneIndex: Int, dialogueId: String, transform: (DialogueLine) -> DialogueLine) {
        updateScene(sceneIndex) { sc ->
            sc.copy(dialogues = sc.dialogues.map { if (it.id == dialogueId) transform(it) else it })
        }
    }

    fun clearDialogueAudio(sceneIndex: Int, dialogueId: String) {
        updateDialogue(sceneIndex, dialogueId) {
            it.copy(audioPath = null, audioDurationSec = 0f, trimStartSec = 0f, trimEndSec = 0f)
        }
        showToast("সংযুক্ত অডিও সরানো হয়েছে")
    }

    fun deleteDialogue(sceneIndex: Int, dialogueId: String) {
        updateScene(sceneIndex) { sc ->
            sc.copy(dialogues = sc.dialogues.filterNot { it.id == dialogueId })
        }
    }

    private fun resolveDialogueLanguage(text: String): String {
        val detected = VoiceCommandParser.detectLanguage(text)
        return when (detected) {
            "Bangla", "English", "Banglish" -> detected
            else -> _currentProject.value.aiConfig?.language ?: _currentProject.value.language
        }
    }

    fun previewVoice(text: String, speed: Float, pitch: Float) {
        if (audioSessionManager.isCallActive()) {
            showToast("ফোন কল চলাকালীন ভয়েস প্রিভিউ বন্ধ রাখা হয়েছে।")
            return
        }
        if (!voiceStatus.value.isReady) {
            showToast(voiceStatus.value.messageBn.ifBlank { "TTS ইঞ্জিন প্রস্তুত নয়।" })
            return
        }
        val lang = resolveDialogueLanguage(text)
        if (lang.equals("Bangla", true) && !voiceStatus.value.hasBanglaVoice) {
            showToast("ডিভাইসে বাংলা TTS ভয়েস প্যাক নেই — ভয়েস রেকর্ড বা অডিও আপলোড করুন।")
            return
        }
        // TtsVoiceProvider.speakPreview owns FocusPurpose.TTS request/abandon to prevent focus leaks on early return.
        voiceProvider.speakPreview(text, lang, speed, pitch)
    }

    fun previewVoiceForDialogue(sceneIndex: Int, dialogue: DialogueLine) {
        if (audioSessionManager.isCallActive()) {
            showToast("ফোন কল চলাকালীন ভয়েস প্রিভিউ বন্ধ রাখা হয়েছে।")
            return
        }
        if (!voiceStatus.value.isReady) {
            showToast(voiceStatus.value.messageBn.ifBlank { "TTS ইঞ্জিন প্রস্তুত নয়।" })
            return
        }
        val project = _currentProject.value
        val scene = project.scenes.getOrNull(sceneIndex)
        val speaker = project.characters.firstOrNull { it.id == dialogue.speakerId }
        val lang = resolveDialogueLanguage(dialogue.text)
        if (lang.equals("Bangla", true) && !voiceStatus.value.hasBanglaVoice) {
            showToast("ডিভাইসে বাংলা TTS ভয়েস প্যাক নেই — ভয়েস রেকর্ড বা অডিও আপলোড করুন।")
            return
        }
        if (speaker != null && scene != null) {
            val plan = VoiceProfileResolver.buildDeliveryPlan(
                character = speaker,
                emotionRaw = dialogue.emotion,
                locationId = scene.locationId,
                narrationMode = scene.narrationMode,
                deliveryContextRaw = dialogue.deliveryContext
            )
            voiceProvider.speakPreviewForPlan(dialogue.text, lang, plan)
        } else {
            voiceProvider.speakPreview(dialogue.text, lang, dialogue.speed, dialogue.pitch)
        }
    }

    fun synthesizeDialogueWav(sceneIndex: Int, dialogue: DialogueLine) {
        if (!isSynthesizingTts.compareAndSet(false, true)) {
            showToast("একটি ভয়েস তৈরি ইতিমধ্যেই চলছে।")
            return
        }
        val projectSnapshot = _currentProject.value
        val targetScene = projectSnapshot.scenes.getOrNull(sceneIndex)
        val targetSceneId = targetScene?.id
        if (targetSceneId == null) {
            isSynthesizingTts.set(false)
            return
        }
        val speaker = projectSnapshot.characters.firstOrNull { it.id == dialogue.speakerId }
        val oldAudioPath = dialogue.audioPath
        viewModelScope.launch {
            val file = File(repository.mediaDir(), "tts_${UUID.randomUUID().toString().take(8)}.wav")
            try {
                val lang = resolveDialogueLanguage(dialogue.text)
                val result = if (speaker != null) {
                    val plan = VoiceProfileResolver.buildDeliveryPlan(
                        character = speaker,
                        emotionRaw = dialogue.emotion,
                        locationId = targetScene.locationId,
                        narrationMode = targetScene.narrationMode,
                        deliveryContextRaw = dialogue.deliveryContext
                    )
                    voiceProvider.synthesizeToWavForPlan(dialogue.text, lang, plan, file)
                } else {
                    voiceProvider.synthesizeToWav(dialogue.text, lang, dialogue.speed, dialogue.pitch, file)
                }
                result.fold(
                    onSuccess = { dur ->
                        val resolvedIdx = _currentProject.value.scenes.indexOfFirst { it.id == targetSceneId }
                        val stillExists = resolvedIdx >= 0 &&
                            _currentProject.value.scenes[resolvedIdx].dialogues.any { it.id == dialogue.id }
                        if (stillExists) {
                            updateDialogue(resolvedIdx, dialogue.id) {
                                it.copy(
                                    audioPath = file.absolutePath,
                                    audioDurationSec = dur,
                                    voiceId = speaker?.voiceId ?: it.voiceId,
                                    audioHasBakedVoice = true
                                )
                            }
                            if (!oldAudioPath.isNullOrBlank() && oldAudioPath != file.absolutePath &&
                                File(oldAudioPath).name.startsWith("tts_")
                            ) {
                                try { File(oldAudioPath).delete() } catch (_: Exception) {}
                            }
                            showToast("ভয়েস WAV তৈরি হয়েছে (${"%.1f".format(dur)} সে.)")
                        } else {
                            file.delete()
                        }
                    },
                    onFailure = { e ->
                        file.delete()
                        showToast(e.message ?: "ভয়েস তৈরি করা যায়নি")
                    }
                )
            } finally {
                isSynthesizingTts.set(false)
            }
        }
    }

    fun toggleRecording(sceneIndex: Int, dialogueId: String) {
        if (_isRecording.value) {
            val target = _recordingTarget.value
            val savedSceneId = recordingTargetSceneId
            val res = recorder.stopRecording()
            _isRecording.value = false
            _recordingTarget.value = null
            recordingTargetSceneId = null
            res.fold(
                onSuccess = { (file, dur) ->
                    val resolvedIdx = if (savedSceneId != null) {
                        _currentProject.value.scenes.indexOfFirst { it.id == savedSceneId }
                    } else {
                        target?.first ?: -1
                    }
                    val targetStillExists = target != null && resolvedIdx >= 0 &&
                        _currentProject.value.scenes[resolvedIdx].dialogues.any { it.id == target.second }
                    if (targetStillExists && target != null) {
                        updateDialogue(resolvedIdx, target.second) {
                            it.copy(audioPath = file.absolutePath, audioDurationSec = dur)
                        }
                        showToast("ভয়েস রেকর্ড সংরক্ষিত হয়েছে (${"%.1f".format(dur)} সে.)")
                    } else {
                        runCatching { file.delete() }
                        showToast("সংলাপটি মুছে ফেলা হওয়ায় রেকর্ডিং বাতিল করা হয়েছে")
                    }
                },
                onFailure = { e -> showToast("রেকর্ডিং ব্যর্থ: ${e.message}") }
            )
        } else {
            // Stop active playback and TTS before claiming microphone so audio does not bleed into recording
            if (_isPlaying.value) pausePlayback()
            voiceProvider.stop()
            val out = File(repository.mediaDir(), "rec_${UUID.randomUUID().toString().take(8)}.m4a")
            val targetSceneId = _currentProject.value.scenes.getOrNull(sceneIndex)?.id
            recorder.startRecording(out).fold(
                onSuccess = {
                    _isRecording.value = true
                    recordingTargetSceneId = targetSceneId
                    _recordingTarget.value = sceneIndex to dialogueId
                },
                onFailure = { e ->
                    showToast("মাইক্রোফোন চালু করা যায়নি: ${e.message ?: "অনুমতি পরীক্ষা করুন"}")
                }
            )
        }
    }

    fun cancelRecording() {
        recorder.cancelRecording()
        _isRecording.value = false
        _recordingTarget.value = null
        recordingTargetSceneId = null
        showToast("রেকর্ডিং বাতিল করা হয়েছে")
    }

    fun importDialogueAudio(sceneIndex: Int, dialogueId: String, uri: Uri) {
        val targetSceneId = _currentProject.value.scenes.getOrNull(sceneIndex)?.id ?: return
        viewModelScope.launch {
            repository.copyUriToMedia(uri, "voice", "m4a", maxBytes = 20L * 1024L * 1024L).fold(
                onSuccess = { f ->
                    val dur = withContext(Dispatchers.IO) { readAudioDurationSecOrNull(f) }
                    if (dur == null || dur <= 0f) {
                        f.delete()
                        showToast("অবৈধ বা নষ্ট অডিও ফাইল। সঠিক MP3/M4A/WAV ফাইল দিন।")
                        return@fold
                    }
                    val curIdx = _currentProject.value.scenes.indexOfFirst { it.id == targetSceneId }
                    val exists = curIdx >= 0 && _currentProject.value.scenes[curIdx].dialogues.any { it.id == dialogueId }
                    if (!exists) {
                        f.delete()
                        showToast("সংলাপটি মুছে ফেলা হওয়ায় অডিও সংরক্ষিত হয়নি")
                        return@fold
                    }
                    updateDialogue(curIdx, dialogueId) {
                        it.copy(audioPath = f.absolutePath, audioDurationSec = dur)
                    }
                    showToast("অডিও যুক্ত হয়েছে (${"%.1f".format(dur)} সে.)")
                },
                onFailure = { e -> showToast("অডিও ইমপোর্ট ব্যর্থ: ${e.message}") }
            )
        }
    }

    fun importBgmAudio(uri: Uri) {
        viewModelScope.launch {
            repository.copyUriToMedia(uri, "bgm", "mp3", maxBytes = 24L * 1024L * 1024L).fold(
                onSuccess = { f ->
                    val dur = withContext(Dispatchers.IO) { readAudioDurationSecOrNull(f) }
                    if (dur == null || dur <= 0f) {
                        f.delete()
                        showToast("অবৈধ বা নষ্ট মিউজিক ফাইল। সঠিক MP3/M4A/WAV ফাইল দিন।")
                        return@fold
                    }
                    updateSettings { it.copy(musicFilePath = f.absolutePath) }
                    showToast("ব্যাকগ্রাউন্ড মিউজিক যুক্ত হয়েছে (${"%.1f".format(dur)} সে.)")
                },
                onFailure = { e -> showToast("মিউজিক ইমপোর্ট ব্যর্থ: ${e.message}") }
            )
        }
    }

    fun previewSfx(sfxId: String) {
        viewModelScope.launch { SynthSfxPlayer.playSfx(sfxId, 0.7f) }
    }

    private fun readAudioDurationSecOrNull(file: File): Float? {
        if (!file.exists() || file.length() < 44L) return null
        val mmr = android.media.MediaMetadataRetriever()
        return try {
            mmr.setDataSource(file.absolutePath)
            val ms = mmr.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: return null
            if (ms <= 0L) null else (ms / 1000f).coerceAtLeast(0.4f)
        } catch (_: Exception) {
            // Fallback check for valid RIFF/WAVE PCM files on JVM/devices where MMR rejects raw PCM headers
            com.example.engine.AudioMixRenderer.decodeWavToMonoFloat(file, 8000)?.let { samples ->
                (samples.size / 8000f).coerceAtLeast(0.4f)
            }
        } finally {
            try {
                mmr.release()
            } catch (_: Exception) {}
        }
    }

    // --- Playback & Timeline ---

    fun sceneStartTimeSec(sceneIndex: Int): Float {
        val p = _currentProject.value
        var sum = 0f
        for (i in 0 until sceneIndex.coerceAtMost(p.scenes.size)) {
            sum += p.scenes[i].effectiveDurationSec(p.settings.secondsPerChar)
        }
        return sum
    }

    fun resolveSceneAtTime(timeSec: Float): Triple<Int, CartoonScene, Float> {
        val p = _currentProject.value
        if (p.scenes.isEmpty()) return Triple(0, CartoonScene(), 0f)
        var cursor = 0f
        for (i in p.scenes.indices) {
            val dur = p.scenes[i].effectiveDurationSec(p.settings.secondsPerChar)
            if (timeSec < cursor + dur || i == p.scenes.lastIndex) {
                return Triple(i, p.scenes[i], (timeSec - cursor).coerceIn(0f, dur))
            }
            cursor += dur
        }
        return Triple(0, p.scenes.first(), 0f)
    }

    fun togglePlayPause() {
        if (_isPlaying.value) {
            pausePlayback()
        } else {
            startPlayback()
        }
    }

    internal fun resolveDialogueAtTime(scene: CartoonScene, localSec: Float, totalDur: Float): DialogueLine? =
        scene.resolveActiveDialogueWindow(localSec, totalDur)?.line

    private fun syncMoodBgmState(isDucked: Boolean) {
        val p = _currentProject.value
        val s = p.settings
        val scene = p.scenes.getOrNull(_selectedSceneIndex.value)
        val effMood = scene?.bgmMood?.takeIf { it != "none" } ?: s.bgmMood
        val ambId = scene?.ambientSound ?: "none"
        val hasCustomFile = !s.musicFilePath.isNullOrBlank() && File(s.musicFilePath).exists()
        val effectiveBgmVol = if (hasCustomFile) 0f else s.bgmVolume
        val muted = (effectiveBgmVol <= 0.01f && s.ambientVolume <= 0.01f)
        moodBgmPlayer.updateMix(
            mood = effMood,
            ambientId = ambId,
            bgmVolume = effectiveBgmVol,
            ambientVolume = s.ambientVolume,
            isDucked = isDucked && s.duckBgmOnSpeech,
            isMuted = muted
        )
    }

    private fun startPlayback() {
        if (audioSessionManager.isCallActive()) {
            showToast("ফোন কল চলাকালীন প্রিভিউ চালু করা যাবে না।")
            return
        }
        if (!audioSessionManager.requestFocus(FocusPurpose.PLAYBACK)) {
            showToast("অন্য অডিও বা রেকর্ডিং চলায় প্রিভিউ চালু করা হয়নি।")
            return
        }
        val total = _currentProject.value.totalDurationSec
        if (_playbackTimeSec.value >= total - 0.1f) {
            _playbackTimeSec.value = 0f
            lastPlayedSceneIdx = -1
            lastPlayedDialogueId = null
            activeVoiceTrimEndMs = 0
        } else {
            // Resume paused dialogue audio cleanly when resuming mid-dialogue
            val (_, resumeScene, resumeLocal) = resolveSceneAtTime(_playbackTimeSec.value)
            val resumeSceneDur = resumeScene.effectiveDurationSec(_currentProject.value.settings.secondsPerChar)
            val resumeDl = resolveDialogueAtTime(resumeScene, resumeLocal, resumeSceneDur)
            if (resumeDl != null && resumeDl.id == lastPlayedDialogueId) {
                if (!resumeDl.audioPath.isNullOrBlank()) {
                    voicePlayer.resume()
                } else {
                    lastPlayedDialogueId = null
                }
            }
        }
        _isPlaying.value = true
        val musicPath = _currentProject.value.settings.musicFilePath
        if (!musicPath.isNullOrBlank() && File(musicPath).exists()) {
            bgmPlayer.play(
                musicPath,
                _currentProject.value.settings.musicFileVolume,
                loop = true,
                seekMs = (_playbackTimeSec.value * 1000f).toInt()
            )
        }
        syncMoodBgmState(isDucked = false)
        moodBgmPlayer.seekToSec(_playbackTimeSec.value)
        moodBgmPlayer.start()

        playbackJob?.cancel()
        playbackJob = viewModelScope.launch {
            var lastMs = System.currentTimeMillis()
            while (_isPlaying.value) {
                delay(33L)
                val now = System.currentTimeMillis()
                val dt = ((now - lastMs) / 1000f).coerceIn(0f, 0.2f)
                lastMs = now

                val next = _playbackTimeSec.value + dt
                val totalDur = _currentProject.value.totalDurationSec
                if (next >= totalDur) {
                    _playbackTimeSec.value = totalDur
                    lastPlayedSceneIdx = -1
                    lastPlayedDialogueId = null
                    activeVoiceTrimEndMs = 0
                    pausePlayback()
                    break
                }
                _playbackTimeSec.value = next
                val (sIdx, scene, localSec) = resolveSceneAtTime(next)
                _selectedSceneIndex.value = sIdx
                val sceneDur = scene.effectiveDurationSec(_currentProject.value.settings.secondsPerChar)
                if (sIdx != lastPlayedSceneIdx) {
                    lastPlayedSceneIdx = sIdx
                    if (scene.sfxId != "none") {
                        launch { SynthSfxPlayer.playSfx(scene.sfxId, 0.55f) }
                    }
                }

                // Multi-dialogue audio/TTS trigger + trimEnd enforcement
                val activeDl = resolveDialogueAtTime(scene, localSec, sceneDur)
                if (activeDl != null && activeDl.id != lastPlayedDialogueId) {
                    lastPlayedDialogueId = activeDl.id
                    voicePlayer.stop()
                    voiceProvider.stop()
                    activeVoiceTrimEndMs = if (activeDl.trimEndSec > 0f) (activeDl.trimEndSec * 1000f).toInt() else 0
                    if (!activeDl.audioPath.isNullOrBlank() && File(activeDl.audioPath).exists()) {
                        voicePlayer.play(
                            activeDl.audioPath,
                            activeDl.volume,
                            loop = false,
                            seekMs = (activeDl.trimStartSec * 1000f).toInt()
                        )
                    } else if (_currentProject.value.settings.useTtsPreview) {
                        val speaker = _currentProject.value.characters.firstOrNull { it.id == activeDl.speakerId }
                        val lang = resolveDialogueLanguage(activeDl.text)
                        if (speaker != null) {
                            val plan = VoiceProfileResolver.buildDeliveryPlan(
                                character = speaker,
                                emotionRaw = activeDl.emotion,
                                locationId = scene.locationId,
                                narrationMode = scene.narrationMode,
                                deliveryContextRaw = activeDl.deliveryContext
                            )
                            voiceProvider.speakPreviewForPlan(activeDl.text, lang, plan)
                        } else {
                            voiceProvider.speakPreview(activeDl.text, lang, activeDl.speed, activeDl.pitch)
                        }
                    }
                } else if (activeVoiceTrimEndMs > 0 && voicePlayer.currentPositionMs() >= activeVoiceTrimEndMs) {
                    voicePlayer.stop()
                    activeVoiceTrimEndMs = 0
                }

                // Duck custom BGM + procedural Mood BGM + Ambient dynamically based on active speech
                val isSpeechActive = activeDl != null
                val targetVol = if (isSpeechActive && _currentProject.value.settings.duckBgmOnSpeech) {
                    _currentProject.value.settings.musicFileVolume * 0.5f
                } else _currentProject.value.settings.musicFileVolume
                bgmPlayer.setVolume(targetVol)
                syncMoodBgmState(isDucked = isSpeechActive)
            }
        }
    }

    fun pausePlayback() {
        _isPlaying.value = false
        playbackJob?.cancel()
        bgmPlayer.pause() // Preserves music position on Pause!
        moodBgmPlayer.pause()
        voicePlayer.pause()
        voiceProvider.stop()
        audioSessionManager.abandonFocus(FocusPurpose.PLAYBACK)
    }

    fun stopPlayback() {
        _isPlaying.value = false
        playbackJob?.cancel()
        _playbackTimeSec.value = 0f
        lastPlayedSceneIdx = -1
        lastPlayedDialogueId = null
        activeVoiceTrimEndMs = 0
        bgmPlayer.stop()
        moodBgmPlayer.stop()
        voicePlayer.stop()
        voiceProvider.stop()
        audioSessionManager.abandonFocus(FocusPurpose.PLAYBACK)
    }

    fun seekTo(timeSec: Float) {
        val total = _currentProject.value.totalDurationSec
        val clamped = timeSec.coerceIn(0f, total)
        _playbackTimeSec.value = clamped
        val (sIdx, _, _) = resolveSceneAtTime(clamped)
        _selectedSceneIndex.value = sIdx
        lastPlayedSceneIdx = -1
        lastPlayedDialogueId = null
        activeVoiceTrimEndMs = 0
        voicePlayer.stop()
        voiceProvider.stop()
        bgmPlayer.seekTo((clamped * 1000f).toInt())
        moodBgmPlayer.seekToSec(clamped)
        syncMoodBgmState(isDucked = false)
    }

    fun stepScene(delta: Int) {
        val target = (_selectedSceneIndex.value + delta).coerceIn(0, (_currentProject.value.scenes.size - 1).coerceAtLeast(0))
        selectScene(target)
    }

    // --- Exports ---

    fun resetExportState() {
        _exportState.value = ExportState.Idle
    }

    fun cancelExport() {
        activeExportCancelToken?.set(true)
        exportJob?.cancel()
        _exportState.value = ExportState.Idle
    }

    fun exportMp4() {
        val p = _currentProject.value
        if (p.scenes.isEmpty()) {
            _exportState.value = ExportState.Error(
                title = "কোনো দৃশ্য নেই",
                reason = "ভিডিও তৈরি করার জন্য প্রজেক্টে অন্তত ১টি দৃশ্য থাকতে হবে।",
                actionHint = "Manual Mode থেকে একটি দৃশ্য যোগ করে আবার চেষ্টা করুন।"
            )
            return
        }
        val fileName = ProjectCodec.safeFileName(p.title.ifBlank { p.name }, "mp4")
        val outFile = File(repository.exportsDir(), fileName)
        activeExportCancelToken?.set(true)
        val runToken = AtomicBoolean(false)
        activeExportCancelToken = runToken
        val prevJob = exportJob
        prevJob?.cancel()
        exportJob = viewModelScope.launch {
            prevJob?.join()
            if (runToken.get()) return@launch
            _exportState.value = ExportState.Running(0.05f, "${UnifiedPipelineStages.labelBn(6)} (প্রাক-রেন্ডার যাচাই)...")
            val preCheck = QualityCheckEngine.inspectProject(p)
            _qualityReport.value = preCheck
            if (!preCheck.isExportReady) {
                val firstBlocker = preCheck.checks.firstOrNull { it.severity == com.example.engine.QualitySeverity.BLOCKING }
                _exportState.value = ExportState.Error(
                    title = "রেন্ডারের আগে মান পরীক্ষায় সমস্যা",
                    reason = firstBlocker?.detailBn ?: preCheck.summaryBn,
                    actionHint = "সমস্যাটি সমাধান করে আবার এক্সপোর্ট করুন।"
                )
                return@launch
            }
            _exportState.value = ExportState.Running(0.1f, "${UnifiedPipelineStages.labelBn(5)}...")
            val res = activeVideoEngine.renderProjectToMp4(
                project = p,
                outputFile = outFile,
                onProgress = { prog, status ->
                    if (!runToken.get()) _exportState.value = ExportState.Running(prog, status)
                },
                isCancelled = { runToken.get() }
            )
            if (runToken.get()) {
                if (activeExportCancelToken === runToken) _exportState.value = ExportState.Idle
                return@launch
            }
            res.fold(
                onSuccess = { note ->
                    val postCheck = QualityCheckEngine.inspectExportedFile(p, outFile, expectMp4 = true)
                    _qualityReport.value = postCheck
                    if (!outFile.exists() || outFile.length() <= 0L) {
                        updateProject(recordUndo = false) { cur ->
                            cur.copy(exportStatus = "failed", lastQualityScore = postCheck.score)
                        }
                        flushAutoSave()
                        _exportState.value = ExportState.Error(
                            title = "MP4 এক্সপোর্ট ব্যর্থ হয়েছে",
                            reason = "আউটপুট ফাইলটি তৈরি হয়নি বা খালি।",
                            actionHint = "স্টোরেজ পরীক্ষা করে আবার চেষ্টা করুন।"
                        )
                    } else {
                        val exportedAt = System.currentTimeMillis()
                        updateProject(recordUndo = false) { cur ->
                            cur.copy(
                                lastExportedVideoPath = outFile.absolutePath,
                                lastExportedAtMs = exportedAt,
                                lastQualityScore = postCheck.score,
                                exportStatus = "exported"
                            )
                        }
                        flushAutoSave()
                        _exportState.value = ExportState.Success(fileName, outFile.absolutePath, "video/mp4", note)
                    }
                },
                onFailure = { e ->
                    if (e is CancellationException) throw e
                    _lastFailedStage.value = "MP4 রেন্ডার"
                    lastRetryAction = { exportMp4() }
                    val failReport = QualityCheckEngine.inspectProject(p, e.message ?: "এনকোডিং ত্রুটি")
                    _qualityReport.value = failReport
                    updateProject(recordUndo = false) { cur ->
                        cur.copy(exportStatus = "failed", lastQualityScore = failReport.score)
                    }
                    flushAutoSave()
                    _exportState.value = ExportState.Error(
                        title = "MP4 এক্সপোর্ট ব্যর্থ হয়েছে",
                        reason = e.message ?: "অজানা এনকোডিং ত্রুটি।",
                        actionHint = "Fast মান নির্বাচন করে আবার চেষ্টা করুন — আপনার প্রজেক্ট অক্ষুণ্ণ আছে।"
                    )
                }
            )
        }
    }

    fun exportThumbnail(youtube16x9: Boolean) {
        viewModelScope.launch {
            try {
                val p = _currentProject.value
                val suffix = if (youtube16x9) "yt_thumb" else "thumb"
                val fileName = ProjectCodec.safeFileName("${p.name}_$suffix", "png")
                val outFile = File(repository.exportsDir(), fileName)
                val tmpFile = File(repository.exportsDir(), "$fileName.tmp")
                withContext(Dispatchers.IO) {
                    val activeTf = activeTypeface()
                    val bmp = if (youtube16x9) {
                        CartoonCanvasRenderer.renderYoutubeThumbnail(p, _selectedSceneIndex.value, activeTf)
                    } else {
                        CartoonCanvasRenderer.renderThumbnail(p, _selectedSceneIndex.value, activeTf)
                    }
                    try {
                        val compressed = tmpFile.outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 95, it) }
                        if (!compressed || !tmpFile.exists() || tmpFile.length() <= 0L) {
                            throw IllegalStateException("PNG থাম্বনেইল কম্প্রেস করা যায়নি।")
                        }
                        if (outFile.exists()) outFile.delete()
                        if (!tmpFile.renameTo(outFile)) {
                            tmpFile.copyTo(outFile, overwrite = true)
                            tmpFile.delete()
                        }
                        "${bmp.width}×${bmp.height}"
                    } catch (e: Exception) {
                        runCatching { tmpFile.delete() }
                        throw e
                    } finally {
                        if (!bmp.isRecycled) bmp.recycle()
                    }
                }.let { sizeLabel ->
                    updateProject(recordUndo = false) { cur ->
                        cur.copy(lastThumbnailPath = outFile.absolutePath)
                    }
                    flushAutoSave()
                    _exportState.value = ExportState.Success(
                        fileName = fileName,
                        filePath = outFile.absolutePath,
                        mimeType = "image/png",
                        note = "PNG থাম্বনেইল সংরক্ষিত হয়েছে ($sizeLabel)।"
                    )
                }
            } catch (e: Exception) {
                _exportState.value = ExportState.Error(
                    title = "থাম্বনেইল তৈরি ব্যর্থ",
                    reason = e.message ?: "অজানা ত্রুটি",
                    actionHint = "আবার চেষ্টা করুন।"
                )
            }
        }
    }

    fun exportTextArtifact(kind: String) {
        viewModelScope.launch {
            try {
                val p = _currentProject.value
                val (fileName, content, mime, note) = when (kind) {
                    "srt" -> Quad4(
                        ProjectCodec.safeFileName("${p.name}_captions", "srt"),
                        ProjectCodec.buildSrt(p),
                        "text/plain",
                        "SRT সাবটাইটেল ফাইল তৈরি হয়েছে।"
                    )
                    "txt" -> Quad4(
                        ProjectCodec.safeFileName("${p.name}_story", "txt"),
                        ProjectCodec.buildStoryText(p),
                        "text/plain",
                        "পূর্ণাঙ্গ গল্প ও স্ক্রিপ্ট (TXT) সংরক্ষিত হয়েছে।"
                    )
                    "characters" -> Quad4(
                        ProjectCodec.safeFileName("${p.name}_characters", "json"),
                        ProjectCodec.charactersSheetJson(p),
                        "application/json",
                        "চরিত্রের সামঞ্জস্য শিট (JSON) সংরক্ষিত হয়েছে।"
                    )
                    "scenes" -> Quad4(
                        ProjectCodec.safeFileName("${p.name}_scenes", "json"),
                        ProjectCodec.scenesPlanJson(p),
                        "application/json",
                        "দৃশ্য পরিকল্পনা (JSON) সংরক্ষিত হয়েছে।"
                    )
                    else -> Quad4(
                        ProjectCodec.safeFileName("${p.name}_project", "json"),
                        ProjectCodec.toJson(p),
                        "application/json",
                        "সম্পূর্ণ প্রজেক্ট ফাইল (JSON) সংরক্ষিত হয়েছে।"
                    )
                }
                val file = repository.writeExportText(fileName, content)
                _exportState.value = ExportState.Success(fileName, file.absolutePath, mime, note)
            } catch (e: Exception) {
                _exportState.value = ExportState.Error(
                    title = "এক্সপোর্ট ব্যর্থ",
                    reason = e.message ?: "ফাইল লেখা যায়নি।",
                    actionHint = "স্টোরেজ পরীক্ষা করে আবার চেষ্টা করুন।"
                )
            }
        }
    }

    fun diagnosticsReport(): String {
        val vs = voiceStatus.value
        val h264Status = when (_hasH264Encoder.value) {
            true -> "উপলব্ধ"
            false -> "পাওয়া যায়নি"
            null -> "পরীক্ষা হচ্ছে..."
        }
        return buildString {
            appendLine("• Android SDK: API ${android.os.Build.VERSION.SDK_INT} (${android.os.Build.MODEL})")
            appendLine("• TTS প্রস্তুত: ${if (vs.isReady) "হ্যাঁ" else "না"}")
            appendLine("• বাংলা TTS ভয়েস প্যাক: ${if (vs.hasBanglaVoice) "উপলব্ধ" else "ইনস্টল নেই"}")
            appendLine("• ইংরেজি TTS ভয়েস প্যাক: ${if (vs.hasEnglishVoice) "উপলব্ধ" else "নেই"}")
            appendLine("• H.264 MP4 এনকোডার: $h264Status")
            appendLine("• বর্তমান প্রজেক্ট: ${_currentProject.value.name} (${_currentProject.value.scenes.size} দৃশ্য, ${_currentProject.value.characters.size} চরিত্র)")
            appendLine("• সেভ করা প্রজেক্ট: ${projects.value.size} টি")
            val corruptProj = repository.corruptedProjectCount.value
            val corruptChar = repository.corruptedCharacterCount.value
            if (corruptProj > 0 || corruptChar > 0) {
                appendLine("• ত্রুটিপূর্ণ/এড়িয়ে যাওয়া রেকর্ড: $corruptProj টি প্রজেক্ট, $corruptChar টি চরিত্র")
            }
            appendLine("• অডিও সেশন: রুট=${audioSessionState.value.activeRoute.labelBn}, ফোকাস=${audioSessionState.value.focusState.name}, কল=${audioSessionState.value.callState.labelBn}")
            appendLine("• স্থায়ী ভার্সন হিস্টোরি (DB): ${_projectVersions.value.size} টি স্ন্যাপশট")
            val qc = _qualityReport.value
            if (qc != null) {
                appendLine("• মান পরীক্ষা: ${qc.score}/100 (${qc.warningCount} সতর্কতা, ${qc.blockingCount} ব্লকিং)")
            }
            appendLine("• গল্পকার AI ইঞ্জিন: ${aiOrchestrator.statusSummaryBn()}")
            appendLine("• ডেটা প্রাইভেসি: লোকাল ডিভাইসে সংরক্ষিত (Cloud backup বন্ধ)")
            appendLine("• অফলাইন সমর্থন: প্রজেক্ট এডিটিং, সেভ, প্রিভিউ, SFX ও MP4 রেন্ডার অফলাইনে সক্রিয়")
        }
    }

    override fun onCleared() {
        val pending = pendingSaveProject
        if (pending != null) {
            pendingSaveProject = null
            saveJob?.cancel()
            if (pending.id !in deletedProjectIds) {
                CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
                    try {
                        dbMutex.withLock {
                            if (pending.id !in deletedProjectIds) {
                                repository.saveProject(pending)
                            }
                        }
                    } catch (_: Exception) {}
                }
            }
        }
        versionsObserveJob?.cancel()
        super.onCleared()
        pausePlayback()
        bgmPlayer.stop()
        moodBgmPlayer.stop()
        voicePlayer.stop()
        recorder.stopAndReleaseQuietly()
        voiceProvider.release()
        audioSessionManager.release()
        AudioWaveformEngine.clearCache()
        CartoonCanvasRenderer.clearImageCache()
    }

    /**
     * Deterministic test teardown hook: cancels all active ViewModel coroutines (including Room observers)
     * WITHOUT spawning an untracked background DB flush so in-memory DBs can close safely.
     */
    internal fun releaseForTest() {
        pendingSaveProject = null
        saveJob?.cancel()
        lastDbJob?.cancel()
        versionsObserveJob?.cancel()
        lastVersionJob?.cancel()
        playbackJob?.cancel()
        aiJob?.cancel()
        helperJob?.cancel()
        exportJob?.cancel()
        onCleared()
        viewModelScope.cancel()
    }

    private data class Quad4(val a: String, val b: String, val c: String, val d: String)
}
