package com.cinemaai.app.ui

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.cinemaai.app.data.LocalMediaInspector
import com.cinemaai.app.data.ProjectRepository
import com.cinemaai.app.engine.*
import com.cinemaai.app.model.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class MainViewModel(application: Application) : AndroidViewModel(application) {

    private val repo = ProjectRepository(application)
    private val academyRepo = com.cinemaai.app.data.AcademyLutRepository(application)
    private val academyEngine = AcademyStudyEngine(application)
    private val inspector = LocalMediaInspector(application)
    private val localAnalyzer = LocalVideoAnalyzer()
    private val geminiClient = GeminiDirectorClient()
    private val musicAnalyzer = MusicBeatAnalyzer(application)
    private val musicClient = MusicLibraryClient()
    private val exporter = Media3ExportEngine(application)

    private val _references = MutableStateFlow(academyRepo.loadReferences())
    val references: StateFlow<List<ReferenceFilmItem>> = _references.asStateFlow()

    private val _brainRules = MutableStateFlow(academyRepo.loadBrainRules())
    val brainRules: StateFlow<List<ExtractedCinemaRule>> = _brainRules.asStateFlow()

    private val _userLuts = MutableStateFlow(academyRepo.loadUserLuts())
    val userLuts: StateFlow<List<LutLibraryItem>> = _userLuts.asStateFlow()

    private val _favLutIds = MutableStateFlow(academyRepo.getFavoriteLutIds())
    val favLutIds: StateFlow<Set<String>> = _favLutIds.asStateFlow()

    private val _brainStats = MutableStateFlow(academyRepo.computeBrainStats())
    val brainStats: StateFlow<DirectorsBrainStats> = _brainStats.asStateFlow()

    private val _readinessReport = MutableStateFlow(academyRepo.computeReadinessReport(_references.value))
    val readinessReport: StateFlow<AcademyReadinessReport> = _readinessReport.asStateFlow()

    private val _presets = MutableStateFlow(academyRepo.loadPresets())
    val presets: StateFlow<List<CinematicPreset>> = _presets.asStateFlow()

    private val _brainSearchQuery = MutableStateFlow("")
    val brainSearchQuery: StateFlow<String> = _brainSearchQuery.asStateFlow()

    private val _brainSearchSchool = MutableStateFlow<CinemaSchool?>(null)
    val brainSearchSchool: StateFlow<CinemaSchool?> = _brainSearchSchool.asStateFlow()

    private val _brainSearchResults = MutableStateFlow<List<ExtractedCinemaRule>>(academyRepo.loadBrainRules())
    val brainSearchResults: StateFlow<List<ExtractedCinemaRule>> = _brainSearchResults.asStateFlow()

    private val _styleMix = MutableStateFlow(StyleMixConfig())
    val styleMix: StateFlow<StyleMixConfig> = _styleMix.asStateFlow()

    private val _mixPreview = MutableStateFlow<MixPreviewSummary?>(null)
    val mixPreview: StateFlow<MixPreviewSummary?> = _mixPreview.asStateFlow()

    private val _isStudyingQueue = MutableStateFlow(false)
    val isStudyingQueue: StateFlow<Boolean> = _isStudyingQueue.asStateFlow()

    private var studyJob: Job? = null

    private val _activeTab = MutableStateFlow(StudioTab.PROJECT)
    val activeTab: StateFlow<StudioTab> = _activeTab.asStateFlow()

    private val _projects = MutableStateFlow(repo.listProjects())
    val projects: StateFlow<List<ProjectMeta>> = _projects.asStateFlow()

    private val _activeProjectId = MutableStateFlow(repo.getActiveProjectId())
    val activeProjectId: StateFlow<String> = _activeProjectId.asStateFlow()

    private val _clips = MutableStateFlow(repo.loadClips())
    val clips: StateFlow<List<ClipItem>> = _clips.asStateFlow()

    private val _settings = MutableStateFlow(repo.loadSettings())
    val settings: StateFlow<ProjectSettings> = _settings.asStateFlow()

    private val _analyses = MutableStateFlow<List<ClipAnalysis>>(emptyList())
    val analyses: StateFlow<List<ClipAnalysis>> = _analyses.asStateFlow()

    private val _currentPlan = MutableStateFlow<EditPlan?>(null)
    val currentPlan: StateFlow<EditPlan?> = _currentPlan.asStateFlow()

    private val _musicAnalysis = MutableStateFlow<MusicAnalysis?>(null)
    val musicAnalysis: StateFlow<MusicAnalysis?> = _musicAnalysis.asStateFlow()

    private val _onlineResults = MutableStateFlow<List<OnlineMusicItem>>(emptyList())
    val onlineResults: StateFlow<List<OnlineMusicItem>> = _onlineResults.asStateFlow()

    private val _isSearchingMusic = MutableStateFlow(false)
    val isSearchingMusic: StateFlow<Boolean> = _isSearchingMusic.asStateFlow()

    private val _favorites = MutableStateFlow(repo.getFavoriteTrackIds())
    val favorites: StateFlow<Set<String>> = _favorites.asStateFlow()

    private val _userStyleProfile = MutableStateFlow(repo.loadUserStyleProfile())
    val userStyleProfile: StateFlow<UserEditingStyleProfile> = _userStyleProfile.asStateFlow()

    private val _dnaProfiles = MutableStateFlow(repo.loadAllDnaProfiles())
    val dnaProfiles: StateFlow<List<CinematicDnaProfile>> = _dnaProfiles.asStateFlow()

    private val _hasSavedGeminiKey = MutableStateFlow(repo.getGeminiApiKey().isNotBlank())
    val hasSavedGeminiKey: StateFlow<Boolean> = _hasSavedGeminiKey.asStateFlow()

    private val _hasJamendoKey = MutableStateFlow(repo.getApiKey("jamendo").isNotBlank())
    val hasJamendoKey: StateFlow<Boolean> = _hasJamendoKey.asStateFlow()

    private val _hasFreesoundKey = MutableStateFlow(repo.getApiKey("freesound").isNotBlank())
    val hasFreesoundKey: StateFlow<Boolean> = _hasFreesoundKey.asStateFlow()

    // V12.0 Cinema Camera Pro state
    private val _cameraSessionClips = MutableStateFlow<List<CameraSessionClip>>(emptyList())
    val cameraSessionClips: StateFlow<List<CameraSessionClip>> = _cameraSessionClips.asStateFlow()

    private val _cameraShootingProfiles = MutableStateFlow(repo.loadCameraShootingProfiles())
    val cameraShootingProfiles: StateFlow<List<CinemaShootingProfile>> = _cameraShootingProfiles.asStateFlow()

    private val _favCameraFilterIds = MutableStateFlow(repo.getFavoriteCameraFilterIds())
    val favCameraFilterIds: StateFlow<Set<String>> = _favCameraFilterIds.asStateFlow()

    private val _pipelineState = MutableStateFlow<PipelineState>(PipelineState.Idle)
    val pipelineState: StateFlow<PipelineState> = _pipelineState.asStateFlow()

    private val _lastPlanJson = MutableStateFlow(repo.getLastPlanJson())
    val lastPlanJson: StateFlow<String> = _lastPlanJson.asStateFlow()

    private val _lastExportResult = MutableStateFlow<ExportResult?>(null)
    val lastExportResult: StateFlow<ExportResult?> = _lastExportResult.asStateFlow()

    private val _commandHistory = MutableStateFlow<List<CommandHistoryEntry>>(emptyList())
    val commandHistory: StateFlow<List<CommandHistoryEntry>> = _commandHistory.asStateFlow()

    private val _pendingCommandProposal = MutableStateFlow<PendingCommandProposal?>(null)
    val pendingCommandProposal: StateFlow<PendingCommandProposal?> = _pendingCommandProposal.asStateFlow()

    private val commandRedoStack = ArrayDeque<Pair<CommandHistoryEntry, ProjectSettings>>()
    private val _canRedoCommand = MutableStateFlow(false)
    val canRedoCommand: StateFlow<Boolean> = _canRedoCommand.asStateFlow()

    private var lastColorSnapshot: Pair<CinematicStyle, Float>? = null
    private var lastMusicSnapshot: BuiltinMusicTrack? = null

    private val _toastMessage = MutableStateFlow<String?>(null)
    val toastMessage: StateFlow<String?> = _toastMessage.asStateFlow()

    // Undo / Redo stacks for Timeline manual shot edits
    private val undoStack = ArrayDeque<EditPlan>()
    private val redoStack = ArrayDeque<EditPlan>()
    private val _canUndo = MutableStateFlow(false)
    val canUndo: StateFlow<Boolean> = _canUndo.asStateFlow()
    private val _canRedo = MutableStateFlow(false)
    val canRedo: StateFlow<Boolean> = _canRedo.asStateFlow()

    private var activeJob: Job? = null

    init {
        analyzeSelectedMusicInBackground(_settings.value.musicTrack, _settings.value.musicUriString)
    }

    fun selectTab(tab: StudioTab) {
        _activeTab.value = tab
    }

    fun clearToast() {
        _toastMessage.value = null
    }

    // ---- Multi-Project Operations ----
    fun createProject(name: String) {
        activeJob?.cancel()
        val meta = repo.createNewProject(name.ifBlank { "مشروع ${_projects.value.size + 1}" })
        reloadActiveProject()
        _toastMessage.value = "تم إنشاء «${meta.name}»."
    }

    fun switchProject(projectId: String) {
        activeJob?.cancel()
        repo.switchProject(projectId)
        reloadActiveProject()
        _toastMessage.value = "تم التبديل للمشروع."
    }

    fun deleteProject(projectId: String) {
        activeJob?.cancel()
        repo.deleteProject(projectId)
        reloadActiveProject()
    }

    private fun reloadActiveProject() {
        _activeProjectId.value = repo.getActiveProjectId()
        _projects.value = repo.listProjects()
        _clips.value = repo.loadClips()
        _settings.value = repo.loadSettings()
        _lastPlanJson.value = repo.getLastPlanJson()
        _analyses.value = emptyList()
        _currentPlan.value = null
        _lastExportResult.value = null
        _pipelineState.value = PipelineState.Idle
        undoStack.clear()
        redoStack.clear()
        refreshUndoFlags()
    }

    // ---- Video Clip Management ----
    fun addVideoUris(uris: List<Uri>) {
        if (uris.isEmpty()) return
        val remainingSlots = (MAX_CLIPS - _clips.value.size).coerceAtLeast(0)
        if (remainingSlots == 0) {
            _toastMessage.value = "الحد الأقصى هو $MAX_CLIPS فيديو في المشروع الواحد."
            return
        }
        val toAdd = uris.take(remainingSlots)
        viewModelScope.launch {
            val current = _clips.value.toMutableList()
            var addedCount = 0
            for (uri in toAdd) {
                val uriStr = uri.toString()
                if (current.any { it.uriString == uriStr }) continue
                try {
                    val item = withContext(Dispatchers.IO) {
                        inspector.inspectVideo(uri, current.size + 1)
                    }
                    current.add(item)
                    addedCount++
                } catch (e: Exception) {
                    _toastMessage.value = e.message ?: "تعذّرت قراءة أحد مقاطع الفيديو."
                }
            }
            if (addedCount > 0) {
                commitClips(current)
                _toastMessage.value = "تمت إضافة $addedCount ${if (addedCount == 1) "مقطع" else "مقاطع"} بنجاح."
            }
        }
    }

    fun replaceClip(clipId: String, uri: Uri) {
        viewModelScope.launch {
            val current = _clips.value.toMutableList()
            val idx = current.indexOfFirst { it.id == clipId }
            if (idx < 0) return@launch
            try {
                val old = current[idx]
                val updated = withContext(Dispatchers.IO) {
                    inspector.inspectVideo(uri, idx + 1, existingId = old.id)
                }
                withContext(Dispatchers.IO) { inspector.cleanupThumbnail(old.thumbnailPath) }
                current[idx] = updated
                commitClips(current)
                _analyses.value = _analyses.value.filterNot { it.clipId == clipId }
                _toastMessage.value = "تم استبدال المقطع #${idx + 1}."
            } catch (e: Exception) {
                _toastMessage.value = e.message ?: "تعذّر استبدال المقطع."
            }
        }
    }

    fun setClipKeepPriority(clipId: String, priority: ClipKeepPriority) {
        val next = _clips.value.map { if (it.id == clipId) it.copy(keepPriority = priority) else it }
        commitClips(next)
        rebuildPlanIfAnalyzed()
    }

    fun moveClipUp(index: Int) {
        val current = _clips.value.toMutableList()
        if (index <= 0 || index >= current.size) return
        val item = current.removeAt(index)
        current.add(index - 1, item)
        commitClips(current)
        rebuildPlanIfAnalyzed()
    }

    fun moveClipDown(index: Int) {
        val current = _clips.value.toMutableList()
        if (index < 0 || index >= current.size - 1) return
        val item = current.removeAt(index)
        current.add(index + 1, item)
        commitClips(current)
        rebuildPlanIfAnalyzed()
    }

    fun deleteClip(clipId: String) {
        val current = _clips.value.toMutableList()
        val idx = current.indexOfFirst { it.id == clipId }
        if (idx < 0) return
        val removed = current.removeAt(idx)
        viewModelScope.launch(Dispatchers.IO) { inspector.cleanupThumbnail(removed.thumbnailPath) }
        commitClips(current)
        _analyses.value = _analyses.value.filterNot { it.clipId == clipId }
        rebuildPlanIfAnalyzed()
        _toastMessage.value = "تمت إزالة المقطع من المشروع."
    }

    // ---- Section 19: Reference Video Style Import ----
    fun analyzeReferenceVideo(uri: Uri) {
        viewModelScope.launch {
            _toastMessage.value = "جاري تحليل أسلوب الفيديو المرجعي..."
            try {
                val profile = withContext(Dispatchers.IO) {
                    val info = inspector.inspectVideo(uri, 0, existingId = "ref_temp")
                    val frames = inspector.sampleFramesForAnalysis(uri, info.durationMs, count = 8, maxEdge = 240)
                    try {
                        localAnalyzer.analyzeReferenceVideo(info.displayName, info.durationMs, frames)
                    } finally {
                        frames.forEach { it.bitmap.recycle() }
                        inspector.cleanupThumbnail(info.thumbnailPath)
                    }
                }
                val inferredStyle = CinematicStyle.fromId(profile.inferredStyleId)
                val inferredPacing = EditPacing.entries.firstOrNull { it.id == profile.pacingId } ?: EditPacing.BALANCED
                val inferredTrans = TransitionIntensity.fromId(profile.inferredTransitionIntensity)
                updateSettings(
                    _settings.value.copy(
                        referenceProfile = profile,
                        style = inferredStyle,
                        pacing = inferredPacing,
                        transitionIntensity = inferredTrans
                    )
                )
                rebuildPlanIfAnalyzed()
                _toastMessage.value = "تم تطبيق أسلوب الفيديو المرجعي بنجاح!"
            } catch (e: Exception) {
                _toastMessage.value = e.message ?: "تعذّر تحليل الفيديو المرجعي."
            }
        }
    }

    fun clearReferenceVideo() {
        updateSettings(_settings.value.copy(referenceProfile = null))
    }

    // ---- Section 8: Import .cube 3D LUT ----
    fun importCubeLut(uri: Uri) {
        viewModelScope.launch {
            try {
                inspector.tryPersistReadPermission(uri)
                val parsed = withContext(Dispatchers.IO) {
                    CubeLutParser.parseCubeFromUri(getApplication(), uri)
                }
                parsed.atlasBitmap.recycle()
                updateSettings(
                    _settings.value.copy(
                        style = CinematicStyle.CUSTOM_LUT,
                        customLutUriString = uri.toString(),
                        customLutName = parsed.title,
                        enableColorGrading = true
                    )
                )
                rebuildPlanIfAnalyzed()
                _toastMessage.value = "تم استيراد ملف LUT: ${parsed.title}"
            } catch (e: Exception) {
                _toastMessage.value = e.message ?: "ملف .cube غير صالح."
            }
        }
    }

    // ---- Section 4: Production Modes & Settings ----
    fun applyProductionMode(mode: ProductionMode) {
        val pacing = EditPacing.entries.firstOrNull { it.id == mode.defaultPacingId } ?: EditPacing.BALANCED
        val music = BuiltinMusicTrack.fromId(mode.defaultMusicId)
        val style = CinematicStyle.fromId(mode.defaultStyleId)
        updateSettings(
            _settings.value.copy(
                productionMode = mode,
                style = style,
                pacing = pacing,
                musicTrack = music,
                musicVolume = mode.defaultMusicVol,
                originalVolume = mode.defaultOriginalVol,
                sfxVolume = mode.defaultSfxVol,
                preserveChronology = mode.preserveChronology,
                smartHook = mode.smartHookDefault,
                zoomIntensity = mode.zoomIntensity,
                enableCinemaBars = mode.enableCinemaBars
            )
        )
        analyzeSelectedMusicInBackground(music, _settings.value.musicUriString)
        rebuildPlanIfAnalyzed()
        _toastMessage.value = "تم تفعيل نمط «${mode.labelAr}»."
    }

    fun applyUserStyleProfile() {
        val p = _userStyleProfile.value
        updateSettings(
            _settings.value.copy(
                productionMode = ProductionMode.fromId(p.preferredModeId),
                style = CinematicStyle.fromId(p.preferredStyleId),
                transitionIntensity = TransitionIntensity.fromId(p.preferredTransitionIntensity),
                pacing = EditPacing.entries.firstOrNull { it.id == p.preferredPacingId } ?: EditPacing.BALANCED,
                zoomIntensity = p.preferredZoomIntensity,
                enableCinemaBars = p.preferredCinemaBars,
                musicTrack = BuiltinMusicTrack.fromId(p.preferredMusicId),
                lutStrength = p.preferredLutStrength
            )
        )
        rebuildPlanIfAnalyzed()
        _toastMessage.value = "تم تطبيق بصمتك الخاصة كمصور!"
    }

    fun setStyleLearningEnabled(enabled: Boolean) {
        val updated = _userStyleProfile.value.copy(learningEnabled = enabled)
        _userStyleProfile.value = updated
        repo.saveUserStyleProfile(updated)
    }

    fun resetUserStyleProfile() {
        repo.resetUserStyleProfile()
        _userStyleProfile.value = repo.loadUserStyleProfile()
        _toastMessage.value = "تم مسح ملف أسلوبي الشخصي."
    }

    fun setControlLevel(level: ControlLevel) = updateSettings(_settings.value.copy(controlLevel = level))
    fun setStyle(style: CinematicStyle) { updateSettings(_settings.value.copy(style = style)); rebuildPlanIfAnalyzed() }
    fun setLutStrength(v: Float) { updateSettings(_settings.value.copy(lutStrength = v.coerceIn(0f, 1f))); rebuildPlanIfAnalyzed() }
    fun setQuality(quality: ExportQuality) = updateSettings(_settings.value.copy(quality = quality))
    fun setFpsChoice(fps: ExportFpsChoice) = updateSettings(_settings.value.copy(fpsChoice = fps))
    fun setAspect(aspect: AspectChoice) { updateSettings(_settings.value.copy(aspectChoice = aspect)); rebuildPlanIfAnalyzed() }
    fun setPacing(pacing: EditPacing) { updateSettings(_settings.value.copy(pacing = pacing)); rebuildPlanIfAnalyzed() }
    fun setRetentionPercent(pct: Int) { updateSettings(_settings.value.copy(retentionPercent = pct.coerceIn(40, 100))); rebuildPlanIfAnalyzed() }
    fun setTargetDurationSec(sec: Int) { updateSettings(_settings.value.copy(targetDurationSec = sec.coerceIn(0, 600))); rebuildPlanIfAnalyzed() }
    fun setSmartHook(v: Boolean) { updateSettings(_settings.value.copy(smartHook = v)); rebuildPlanIfAnalyzed() }
    fun setPreserveChronology(v: Boolean) { updateSettings(_settings.value.copy(preserveChronology = v)); rebuildPlanIfAnalyzed() }
    fun setMusicVolume(v: Float) { updateSettings(_settings.value.copy(musicVolume = v.coerceIn(0f, 1f))); rebuildPlanIfAnalyzed() }
    fun setOriginalVolume(v: Float) { updateSettings(_settings.value.copy(originalVolume = v.coerceIn(0f, 1f))); rebuildPlanIfAnalyzed() }
    fun setSfxVolume(v: Float) { updateSettings(_settings.value.copy(sfxVolume = v.coerceIn(0f, 1f))); rebuildPlanIfAnalyzed() }
    fun setKeepOriginalAudio(v: Boolean) { updateSettings(_settings.value.copy(keepOriginalAudio = v)); rebuildPlanIfAnalyzed() }
    fun setAutoMuteNonDialogue(v: Boolean) { updateSettings(_settings.value.copy(autoMuteNonDialogue = v)); rebuildPlanIfAnalyzed() }
    fun setEnableBeatSync(v: Boolean) { updateSettings(_settings.value.copy(enableBeatSync = v)); rebuildPlanIfAnalyzed() }
    fun setEnableAudioEnhance(v: Boolean) = updateSettings(_settings.value.copy(enableAudioEnhance = v))
    fun setEnableAudioDucking(v: Boolean) = updateSettings(_settings.value.copy(enableAudioDucking = v))
    fun setEnableWindReduction(v: Boolean) = updateSettings(_settings.value.copy(enableWindReduction = v))
    fun setEnableSpeedEffects(v: Boolean) { updateSettings(_settings.value.copy(enableSpeedEffects = v)); rebuildPlanIfAnalyzed() }
    fun setEnableColorGrading(v: Boolean) { updateSettings(_settings.value.copy(enableColorGrading = v)); rebuildPlanIfAnalyzed() }
    fun setEnableCameraMotion(v: Boolean) { updateSettings(_settings.value.copy(enableCameraMotion = v)); rebuildPlanIfAnalyzed() }
    fun setZoomIntensity(v: Float) { updateSettings(_settings.value.copy(zoomIntensity = v.coerceIn(0f, 1f))); rebuildPlanIfAnalyzed() }
    fun setEnableTransitions(v: Boolean) { updateSettings(_settings.value.copy(enableTransitions = v)); rebuildPlanIfAnalyzed() }
    fun setTransitionIntensity(ti: TransitionIntensity) {
        updateSettings(_settings.value.copy(transitionIntensity = ti, enableTransitions = ti != TransitionIntensity.NONE))
        rebuildPlanIfAnalyzed()
    }
    fun setEnableFilmLook(v: Boolean) { updateSettings(_settings.value.copy(enableFilmLook = v)); rebuildPlanIfAnalyzed() }
    fun setEnableCinemaBars(v: Boolean) { updateSettings(_settings.value.copy(enableCinemaBars = v)); rebuildPlanIfAnalyzed() }
    fun setEnableStabilize(v: Boolean) { updateSettings(_settings.value.copy(enableStabilize = v)); rebuildPlanIfAnalyzed() }
    fun setEnableDenoise(v: Boolean) { updateSettings(_settings.value.copy(enableDenoise = v)); rebuildPlanIfAnalyzed() }
    fun setEnableSharpen(v: Boolean) { updateSettings(_settings.value.copy(enableSharpen = v)); rebuildPlanIfAnalyzed() }
    fun applyProfessionalEnhancement(){
        updateSettings(_settings.value.copy(enableColorGrading=true,enableDenoise=true,enableSharpen=true,enableStabilize=true))
        rebuildPlanIfAnalyzed()
        _toastMessage.value="تم تفعيل التحسين الاحترافي؛ أنشئ معاينة لمقارنة النتيجة."
    }
    fun setAllowGemini(v: Boolean) = updateSettings(_settings.value.copy(allowGeminiAnalysis = v))
    fun setVersionPreset(preset: ExportVersionPreset) { updateSettings(_settings.value.copy(versionPreset = preset)); rebuildPlanIfAnalyzed() }
    fun updateTitleOverlay(config: TitleOverlayConfig) { updateSettings(_settings.value.copy(titleOverlay = config)); rebuildPlanIfAnalyzed() }

    // ---- Music Library & Real Persistent Phone Audio File Picker ----
    fun selectMusicUri(uri: Uri) {
        viewModelScope.launch {
            try {
                val (name, durMs, stableUri, analyzed) = withContext(Dispatchers.IO) {
                    val app = getApplication<Application>()
                    val cr = app.contentResolver
                    val displayName = cr.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                        if (c.moveToFirst()) c.getString(0) else null
                    }?.takeIf { it.isNotBlank() } ?: uri.lastPathSegment?.substringAfterLast('/') ?: "ملف_صوت.mp3"

                    val ext = displayName.substringAfterLast('.', "").lowercase()
                        .takeIf { it in setOf("mp3", "m4a", "aac", "wav", "ogg", "flac", "opus", "amr", "3gp") } ?: "m4a"
                    val dir = java.io.File(app.filesDir, "imported_music").apply { mkdirs() }
                    val safeFile = java.io.File(dir, "phone_music_${System.currentTimeMillis()}.$ext")
                    cr.openInputStream(uri)?.use { inp ->
                        java.io.FileOutputStream(safeFile).use { out ->
                            val buf = ByteArray(16 * 1024)
                            var total = 0L
                            while (true) {
                                val r = inp.read(buf)
                                if (r <= 0) break
                                total += r
                                if (total > 80L * 1024L * 1024L) {
                                    throw IllegalArgumentException("حجم الملف الصوتي كبير جدًا (الحد الأقصى 80 ميجابايت).")
                                }
                                out.write(buf, 0, r)
                            }
                        }
                    } ?: throw IllegalStateException("تعذّرت قراءة ملف الصوت المختار من الهاتف.")

                    if (safeFile.length() < 1024L) {
                        safeFile.delete()
                        throw IllegalArgumentException("الملف المختار فارغ أو تالف.")
                    }

                    // Validate real decodable audio duration with MediaMetadataRetriever
                    val mmr = android.media.MediaMetadataRetriever()
                    val realDurMs = try {
                        mmr.setDataSource(safeFile.absolutePath)
                        val hasAudio = mmr.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_HAS_AUDIO)
                        if (hasAudio == "no") {
                            safeFile.delete()
                            throw IllegalArgumentException("الملف المختار لا يحتوي على مسار صوتي.")
                        }
                        mmr.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
                    } catch (e: IllegalArgumentException) {
                        throw e
                    } catch (_: Exception) {
                        inspector.inspectAudioDuration(Uri.fromFile(safeFile)).second
                    } finally {
                        try { mmr.release() } catch (_: Exception) {}
                    }

                    if (realDurMs < 500L) {
                        safeFile.delete()
                        throw IllegalArgumentException("الملف الصوتي قصير جدًا أو بصيغة غير مدعومة.")
                    }

                    val localUri = Uri.fromFile(safeFile)
                    val ma = musicAnalyzer.analyzeTrack(localUri, localUri.toString(), 100)
                    QuadResult(displayName, realDurMs, localUri, ma)
                }

                _musicAnalysis.value = analyzed
                updateSettings(
                    _settings.value.copy(
                        musicTrack = BuiltinMusicTrack.CUSTOM,
                        musicUriString = stableUri.toString(),
                        musicTitle = name,
                        musicLicenseAr = "ملف صوتي من الهاتف (${durMs / 1000} ث)",
                        musicExplicitlyPinned = true
                    )
                )
                rebuildPlanIfAnalyzed()
                _toastMessage.value = "تم استيراد «$name» (${durMs / 1000} ث • ${analyzed.bpm} BPM) وحفظه محليًا!"
            } catch (e: Exception) {
                _toastMessage.value = e.message ?: "تعذّر استيراد ملف الصوت من الهاتف."
            }
        }
    }

    private data class QuadResult<A, B, C, D>(val a: A, val b: B, val c: C, val d: D)

    fun selectOnlineMusic(item: OnlineMusicItem) {
        updateSettings(
            _settings.value.copy(
                musicTrack = BuiltinMusicTrack.CUSTOM,
                musicUriString = item.streamUrl,
                musicTitle = "${item.title} — ${item.artist}",
                musicLicenseAr = "${item.source}: ${item.licenseLabel}",
                musicExplicitlyPinned = true
            )
        )
        _toastMessage.value = "تم اختيار «${item.title}» (${item.licenseLabel})"
    }

    fun selectBuiltinMusic(track: BuiltinMusicTrack) {
        updateSettings(
            _settings.value.copy(
                musicTrack = track,
                musicUriString = null,
                musicTitle = track.labelAr,
                musicLicenseAr = track.licenseInfoAr,
                musicExplicitlyPinned = true
            )
        )
        analyzeSelectedMusicInBackground(track, null, rebuildOnFinish = true)
    }

    fun toggleFavoriteTrack(trackId: String) {
        _favorites.value = repo.toggleFavoriteTrack(trackId)
    }

    fun searchOnlineMusic(source: String, query: String) {
        viewModelScope.launch {
            _isSearchingMusic.value = true
            val res = withContext(Dispatchers.IO) {
                if (source == "freesound") {
                    musicClient.searchFreesoundSfx(repo.getApiKey("freesound"), query)
                } else {
                    musicClient.searchJamendo(repo.getApiKey("jamendo"), query)
                }
            }
            _isSearchingMusic.value = false
            res.onSuccess { list ->
                _onlineResults.value = list
                if (list.isEmpty()) _toastMessage.value = "لم يتم العثور على نتائج مطابقة."
            }.onFailure { err ->
                _toastMessage.value = err.message ?: "تعذّر البحث."
            }
        }
    }

    private fun analyzeSelectedMusicInBackground(track: BuiltinMusicTrack, customUri: String?, rebuildOnFinish: Boolean = false) {
        if (track == BuiltinMusicTrack.NONE) {
            _musicAnalysis.value = null
            if (rebuildOnFinish) rebuildPlanIfAnalyzed()
            return
        }
        viewModelScope.launch {
            val ma = withContext(Dispatchers.IO) {
                val uri: Uri? = if (track == BuiltinMusicTrack.CUSTOM) {
                    customUri?.takeIf { it.startsWith("content://") || it.startsWith("file://") }?.let { Uri.parse(it) }
                } else {
                    val resId = getApplication<Application>().resources.getIdentifier(track.rawResName, "raw", getApplication<Application>().packageName)
                    if (resId != 0) Uri.parse("android.resource://${getApplication<Application>().packageName}/$resId") else null
                }
                uri?.let { musicAnalyzer.analyzeTrack(it, it.toString(), track.bpmHint.ifZero(100)) }
            }
            if (ma != null) {
                _musicAnalysis.value = ma
                if (rebuildOnFinish) rebuildPlanIfAnalyzed()
            }
        }
    }

    private fun Int.ifZero(fallback: Int): Int = if (this <= 0) fallback else this

    // ---- Encrypted Keys ----
    fun saveGeminiKey(rawKey: String) {
        if (rawKey.isBlank()) return
        repo.saveGeminiApiKey(rawKey)
        _hasSavedGeminiKey.value = true
        _toastMessage.value = "تم حفظ مفتاح Gemini مشفّرًا داخل جهازك."
    }

    fun clearGeminiKey() {
        repo.clearGeminiApiKey()
        _hasSavedGeminiKey.value = false
        _toastMessage.value = "تم مسح مفتاح Gemini."
    }

    fun saveServiceKey(slot: String, rawKey: String) {
        if (rawKey.isBlank()) return
        repo.saveApiKey(slot, rawKey)
        if (slot == "jamendo") _hasJamendoKey.value = true
        if (slot == "freesound") _hasFreesoundKey.value = true
        _toastMessage.value = "تم حفظ المفتاح مشفّرًا على جهازك."
    }

    // ---- Section 15: Conversational AI Director Assistant (v6.0) ----
    fun runArabicCommand(commandText: String) {
        val text = commandText.trim()
        if (text.isBlank()) return
        viewModelScope.launch {
            val prev = _settings.value
            val result = withContext(Dispatchers.IO) {
                geminiClient.parseArabicCommand(
                    command = text,
                    current = prev,
                    clipCount = _clips.value.size,
                    allowGemini = prev.allowGeminiAnalysis,
                    apiKey = repo.getGeminiApiKey(),
                    recentHistory = _commandHistory.value,
                    previousStyle = lastColorSnapshot?.first,
                    previousLutStrength = lastColorSnapshot?.second,
                    previousMusic = lastMusicSnapshot
                )
            }
            when (result.action) {
                CommandIntentAction.UNDO -> { undoLastCommand(); return@launch }
                CommandIntentAction.REDO -> { redoLastCommand(); return@launch }
                CommandIntentAction.APPLY_SAVED_DNA -> {
                    val firstDna = _dnaProfiles.value.firstOrNull()
                    if (firstDna != null) applyDnaProfile(firstDna) else applyUserStyleProfile()
                    return@launch
                }
                CommandIntentAction.CLARIFY -> {
                    _pendingCommandProposal.value = PendingCommandProposal(
                        commandText = text,
                        summaryAr = result.summaryAr,
                        changesAr = emptyList(),
                        proposedSettings = prev,
                        appliedBy = result.appliedBy,
                        isClarificationOnly = true,
                        clarificationOptions = result.clarificationOptions
                    )
                    _commandHistory.value = listOf(
                        CommandHistoryEntry(
                            commandText = text,
                            summaryAr = result.summaryAr,
                            timestampMs = System.currentTimeMillis(),
                            previousSettings = prev,
                            appliedBy = result.appliedBy,
                            isClarification = true
                        )
                    ) + _commandHistory.value.take(24)
                    return@launch
                }
                else -> {
                    if (result.requiresPreview) {
                        _pendingCommandProposal.value = PendingCommandProposal(
                            commandText = text,
                            summaryAr = result.summaryAr,
                            changesAr = result.changesAr,
                            proposedSettings = result.updatedSettings,
                            appliedBy = result.appliedBy,
                            isClarificationOnly = false,
                            targetSlowMoClipOrder = result.targetSlowMoClipOrder,
                            targetExcludeClipOrder = result.targetExcludeClipOrder,
                            isMajorChange = true
                        )
                    } else {
                        commitCommandEdit(
                            commandText = text,
                            summaryAr = result.summaryAr,
                            changesAr = result.changesAr,
                            proposedSettings = result.updatedSettings,
                            appliedBy = result.appliedBy,
                            targetSlowMoClipOrder = result.targetSlowMoClipOrder,
                            targetExcludeClipOrder = result.targetExcludeClipOrder
                        )
                    }
                }
            }
        }
    }

    fun confirmPendingCommand() {
        val prop = _pendingCommandProposal.value ?: return
        _pendingCommandProposal.value = null
        if (prop.isClarificationOnly) return
        commitCommandEdit(
            commandText = prop.commandText,
            summaryAr = "تم اعتماد: " + prop.changesAr.joinToString(" • ").ifBlank { prop.summaryAr },
            changesAr = prop.changesAr,
            proposedSettings = prop.proposedSettings,
            appliedBy = prop.appliedBy,
            targetSlowMoClipOrder = prop.targetSlowMoClipOrder,
            targetExcludeClipOrder = prop.targetExcludeClipOrder
        )
    }

    fun dismissPendingCommand() {
        _pendingCommandProposal.value = null
        _toastMessage.value = "تم إلغاء التعديل المقترح دون المساس بالمشروع."
    }

    private fun commitCommandEdit(
        commandText: String,
        summaryAr: String,
        changesAr: List<String>,
        proposedSettings: ProjectSettings,
        appliedBy: String,
        targetSlowMoClipOrder: Int?,
        targetExcludeClipOrder: Int?
    ) {
        val prev = _settings.value
        val prevPlan = _currentPlan.value
        val prevPlanJson = prevPlan?.let { CinemaDirectorPlanner.serializePlanJson(it) }

        // Save previous color / music snapshots so "ارجع للألوان السابقة" works deterministically!
        if (proposedSettings.style != prev.style || proposedSettings.lutStrength != prev.lutStrength) {
            lastColorSnapshot = prev.style to prev.lutStrength
        }
        if (proposedSettings.musicTrack != prev.musicTrack) {
            lastMusicSnapshot = prev.musicTrack
        }

        // Record history & clear redo stack on fresh edit
        val entry = CommandHistoryEntry(
            commandText = commandText,
            summaryAr = summaryAr,
            timestampMs = System.currentTimeMillis(),
            previousSettings = prev,
            changesAr = changesAr,
            appliedBy = appliedBy,
            previousPlanJson = prevPlanJson
        )
        _commandHistory.value = listOf(entry) + _commandHistory.value.take(24)
        commandRedoStack.clear()
        _canRedoCommand.value = false
        _pendingCommandProposal.value = null

        // Auto-save settings inside ProjectRepository
        updateSettings(proposedSettings)

        // Apply clip exclusions if requested
        targetExcludeClipOrder?.let { ord ->
            _clips.value.firstOrNull { it.userOrder == ord }?.let { clip ->
                val next = _clips.value.map { if (it.id == clip.id) it.copy(keepPriority = ClipKeepPriority.EXCLUDED) else it }
                commitClips(next)
            }
        }

        // Requirement #4: Targeted patch on existing EditPlan WITHOUT re-analyzing or re-rendering full video!
        val needsStructuralRebuild = targetExcludeClipOrder != null ||
            proposedSettings.productionMode != prev.productionMode ||
            proposedSettings.pacing != prev.pacing ||
            proposedSettings.targetDurationSec != prev.targetDurationSec ||
            proposedSettings.smartHook != prev.smartHook ||
            proposedSettings.transitionIntensity != prev.transitionIntensity

        if (prevPlan != null) {
            if (needsStructuralRebuild) {
                rebuildPlanIfAnalyzed()
            } else {
                // Fast in-place EditPlan patch preserving every prior shot trim/order!
                val patchedClips = prevPlan.clips.map { d ->
                    var nd = d
                    if (targetSlowMoClipOrder != null && d.userOrder == targetSlowMoClipOrder) {
                        nd = nd.copy(speed = 0.65f, speedRamp=emptyList(), speedRampLabelAr = "حركة بطيئة بطلبك 0.65×")
                    }
                    if (proposedSettings.style != prev.style) {
                        nd = nd.copy(styleId = proposedSettings.style.id)
                    }
                    if (proposedSettings.lutStrength != prev.lutStrength) {
                        nd = nd.copy(lutStrength = proposedSettings.lutStrength)
                    }
                    if (proposedSettings.zoomIntensity != prev.zoomIntensity && d.zoomJustified) {
                        val delta = proposedSettings.zoomIntensity - prev.zoomIntensity
                        nd = nd.copy(zoomEnd = (d.zoomEnd + delta * 0.14f).coerceIn(1.0f, 1.24f))
                    }
                    nd
                }
                val patchedPlan = prevPlan.copy(
                    style = proposedSettings.style,
                    lutStrength = proposedSettings.lutStrength,
                    musicTrack = proposedSettings.musicTrack,
                    musicTitle = proposedSettings.musicTitle ?: proposedSettings.musicTrack.labelAr,
                    musicVolume = proposedSettings.musicVolume,
                    originalVolume = proposedSettings.originalVolume,
                    keepOriginalAudio = proposedSettings.keepOriginalAudio,
                    enableCameraMotion = proposedSettings.enableCameraMotion,
                    enableCinemaBars = proposedSettings.enableCinemaBars,
                    shaderFx = proposedSettings.shaderFx,
                    clips = patchedClips
                )
                pushUndo(prevPlan)
                _currentPlan.value = patchedPlan
                val json = CinemaDirectorPlanner.serializePlanJson(patchedPlan)
                _lastPlanJson.value = json
                repo.saveLastPlanJson(json)
            }
        }
        if (proposedSettings.musicTrack != prev.musicTrack) {
            analyzeSelectedMusicInBackground(proposedSettings.musicTrack, proposedSettings.musicUriString)
        }
        _toastMessage.value = summaryAr
    }

    fun undoLastCommand() {
        val list = _commandHistory.value
        val latest = list.firstOrNull { !it.isClarification } ?: run {
            _toastMessage.value = "لا يوجد تعديل سابق للتراجع عنه."
            return
        }
        val currentBeforeUndo = _settings.value
        commandRedoStack.addLast(latest to currentBeforeUndo)
        _canRedoCommand.value = commandRedoStack.isNotEmpty()
        updateSettings(latest.previousSettings)
        _commandHistory.value = list.filterNot { it === latest }
        if (undoStack.isNotEmpty()) {
            _currentPlan.value?.let { redoStack.addLast(it) }
            val restored = undoStack.removeLast()
            _currentPlan.value = restored
            val json = CinemaDirectorPlanner.serializePlanJson(restored)
            _lastPlanJson.value = json
            repo.saveLastPlanJson(json)
            refreshUndoFlags()
        } else {
            rebuildPlanIfAnalyzed()
        }
        _toastMessage.value = "تم التراجع عن «${latest.commandText}» وحفظ المشروع."
    }

    fun redoLastCommand() {
        if (commandRedoStack.isEmpty()) {
            _toastMessage.value = "لا يوجد تعديل لإعادته."
            return
        }
        val (entry, nextSettings) = commandRedoStack.removeLast()
        _canRedoCommand.value = commandRedoStack.isNotEmpty()
        _commandHistory.value = listOf(entry) + _commandHistory.value.take(24)
        updateSettings(nextSettings)
        if (redoStack.isNotEmpty()) {
            _currentPlan.value?.let { undoStack.addLast(it) }
            val restored = redoStack.removeLast()
            _currentPlan.value = restored
            val json = CinemaDirectorPlanner.serializePlanJson(restored)
            _lastPlanJson.value = json
            repo.saveLastPlanJson(json)
            refreshUndoFlags()
        } else {
            rebuildPlanIfAnalyzed()
        }
        _toastMessage.value = "تمت إعادة تطبيق «${entry.commandText}»."
    }

    // ---- Section 16: Timeline Shot Editing + Undo/Redo ----
    fun updateShotInTimeline(shotIndex: Int, updater: (ClipEditDecision) -> ClipEditDecision) {
        val plan = _currentPlan.value ?: return
        pushUndo(plan)
        val nextClips = plan.clips.map { if (it.shotIndex == shotIndex) updater(it) else it }
        val updated = plan.copy(clips = nextClips)
        _currentPlan.value = updated
        val json = CinemaDirectorPlanner.serializePlanJson(updated)
        _lastPlanJson.value = json
        repo.saveLastPlanJson(json)
    }

    fun undoTimelineEdit() {
        if (undoStack.isEmpty()) return
        _currentPlan.value?.let { redoStack.addLast(it) }
        _currentPlan.value = undoStack.removeLast()
        refreshUndoFlags()
    }

    fun redoTimelineEdit() {
        if (redoStack.isEmpty()) return
        _currentPlan.value?.let { undoStack.addLast(it) }
        _currentPlan.value = redoStack.removeLast()
        refreshUndoFlags()
    }

    private fun pushUndo(plan: EditPlan) {
        undoStack.addLast(plan)
        if (undoStack.size > 20) undoStack.removeFirst()
        redoStack.clear()
        refreshUndoFlags()
    }

    private fun refreshUndoFlags() {
        _canUndo.value = undoStack.isNotEmpty()
        _canRedo.value = redoStack.isNotEmpty()
    }

    // ---- Section 20: Auto-Fix Quality Issues ----
    fun autoFixQualityIssues() {
        val plan = _currentPlan.value ?: return
        pushUndo(plan)
        val fixed = CinemaDirectorPlanner.autoFixQualityIssues(plan, _clips.value, _analyses.value)
        _currentPlan.value = fixed
        val json = CinemaDirectorPlanner.serializePlanJson(fixed)
        _lastPlanJson.value = json
        repo.saveLastPlanJson(json)
        _toastMessage.value = "تم إصلاح ملاحظات الجودة تلقائيًا!"
    }

    // ---- Analyze Only (populate Director & Timeline without exporting yet!) ----
    fun analyzeAndPlanOnly() {
        val currentClips = _clips.value
        if (currentClips.isEmpty()) {
            _toastMessage.value = "أضف فيديو واحدًا على الأقل أولًا."
            return
        }
        activeJob?.cancel()
        activeJob = viewModelScope.launch {
            try {
                buildFullAnalysisAndPlan(currentClips, _settings.value, _settings.value.versionPreset)
                _pipelineState.value = PipelineState.Idle
                _activeTab.value = StudioTab.DIRECTOR
                _toastMessage.value = "اكتمل التحليل! راجع قرارات المخرج الذكي والتايم لاين."
            } catch (e: kotlinx.coroutines.CancellationException) {
                _pipelineState.value = PipelineState.Idle
            } catch (e: Exception) {
                _pipelineState.value = PipelineState.Error(e.message ?: "تعذّر تحليل المقاطع.")
            }
        }
    }

    // ---- Full 10-Stage AI Production Pipeline (Final MP4 or Fast 480p Proxy Preview) ----
    fun createVideo(
        reuseCachedPlan: Boolean = false,
        proxyMode: Boolean = false,
        versionOverride: ExportVersionPreset? = null
    ) {
        val currentClips = _clips.value
        if (currentClips.isEmpty()) {
            _toastMessage.value = "يرجى إضافة فيديو واحد على الأقل أولًا."
            return
        }
        val currentSettings = _settings.value
        val preset = versionOverride ?: currentSettings.versionPreset
        activeJob?.cancel()
        activeJob = viewModelScope.launch {
            try {
                val plan: EditPlan = if (reuseCachedPlan && versionOverride == null && _currentPlan.value != null && _currentPlan.value!!.rawClipCount == currentClips.size) {
                    _currentPlan.value!!
                } else {
                    buildFullAnalysisAndPlan(currentClips, currentSettings, preset)
                }

                // Stage 9: QC & Stage 10: Real GPU Export
                _pipelineState.value = PipelineState.Running(
                    stageIndex = 9,
                    totalStages = 10,
                    stageLabelAr = "مراجعة الجودة النهائية قبل التصدير...",
                    progressPercent = 34,
                    detailAr = plan.qualityReport?.summaryAr ?: ""
                )

                val result = exporter.exportVideo(
                    clips = currentClips,
                    plan = plan,
                    proxyMode = proxyMode,
                    onProgress = { pct, msg ->
                        val mapped = 36 + (pct * 0.64f).toInt().coerceAtMost(64)
                        _pipelineState.value = PipelineState.Running(
                            stageIndex = 10,
                            totalStages = 10,
                            stageLabelAr = msg,
                            progressPercent = mapped,
                            detailAr = "${plan.targetWidth}×${plan.targetHeight} • ${plan.productionMode.labelAr}"
                        )
                    }
                )
                _lastExportResult.value = result
                _pipelineState.value = PipelineState.Success(result)
                if (!proxyMode) {
                    // Opt-in learning of photographer's editing taste!
                    val avgShotSec = if (plan.clips.isNotEmpty()) (plan.totalDurationMs / 1000f) / plan.clips.size else 3.5f
                    repo.recordLearnedChoice(currentSettings, avgShotSec)
                    _userStyleProfile.value = repo.loadUserStyleProfile()
                    _activeTab.value = StudioTab.EXPORT
                    _toastMessage.value = "اكتمل الإخراج وحُفظ في معرض الهاتف (Movies/CinemaAI)!"
                } else {
                    _toastMessage.value = "المعاينة السريعة جاهزة!"
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                _pipelineState.value = PipelineState.Idle
            } catch (e: Exception) {
                _pipelineState.value = PipelineState.Error(
                    messageAr = e.message ?: "حدث خطأ غير متوقع أثناء التصدير.",
                    canRetryWithSavedPlan = _currentPlan.value != null
                )
            }
        }
    }

    private suspend fun buildFullAnalysisAndPlan(
        currentClips: List<ClipItem>,
        currentSettings: ProjectSettings,
        preset: ExportVersionPreset
    ): EditPlan {
        val apiKey = repo.getGeminiApiKey()
        val canCallGemini = currentSettings.allowGeminiAnalysis && apiKey.isNotBlank()
        val signatures = mutableListOf<Pair<Int, IntArray>>()
        val analysesList = mutableListOf<ClipAnalysis>()
        var geminiCount = 0

        // Reuse cached analysis if clip set hasn't changed and Gemini isn't newly requested
        val existingByClip = emptyMap<String,ClipAnalysis>()

        for ((idx, clip) in currentClips.withIndex()) {
            val pct = 4 + ((idx.toFloat() / currentClips.size) * 18f).toInt()
            _pipelineState.value = PipelineState.Running(
                stageIndex = 1,
                totalStages = 10,
                stageLabelAr = "تحليل الفيديوهات واكتشاف المشاهد والوجوه (${idx + 1}/${currentClips.size})",
                progressPercent = pct,
                detailAr = clip.displayName
            )

            val cached = existingByClip[clip.id]
            val analysis = if (cached != null && (!canCallGemini || cached.analyzedBy.contains("gemini"))) {
                cached
            } else {
                withContext(Dispatchers.IO) {
                    val sampleCount = com.cinemaai.app.engine.MomentRanker.sampleCount(clip.durationMs)
                    val frames = inspector.sampleFramesForAnalysis(
                        Uri.parse(clip.uriString),
                        clip.durationMs,
                        count = sampleCount,
                        maxEdge = 320
                    )
                    check(frames.isNotEmpty()){"تعذّر فك إطارات ${clip.displayName}"}
                    val audioProfile = inspector.analyzeClipAudio(
                        Uri.parse(clip.uriString),
                        clip.hasAudio
                    )
                    try {
                        val local = localAnalyzer.analyzeClip(
                            clip = clip,
                            frames = frames,
                            pacing = currentSettings.pacing,
                            productionMode = currentSettings.productionMode,
                            previousSignatures = signatures,
                            audioProfile = audioProfile
                        )
                        if (canCallGemini) {
                            val enhanced = geminiClient.enhanceClipAnalysis(apiKey, clip, local, frames.filterIndexed{index,_->index%((frames.size+15)/16).coerceAtLeast(1)==0}, currentClips.size,currentSettings.productionMode)
                            if (enhanced != null) { geminiCount++; enhanced } else local
                        } else local
                    } finally {
                        frames.forEach { it.bitmap.recycle() }
                    }
                }
            }
            analysesList.add(analysis)
        }
        _analyses.value = analysesList

        _pipelineState.value = PipelineState.Running(2, 10, "اختيار اللقطات الذهبية وبناء القصة...", 25)

        _pipelineState.value = PipelineState.Running(4, 10, "مزامنة الإيقاع وتوحيد الألوان وتصميم الصوت...", 30)

        val privacyNote = when {
            !currentSettings.allowGeminiAnalysis -> "تحليل محلي كامل داخل الهاتف (لم يُرسل أي إطار خارجيًا)."
            apiKey.isBlank() -> "تم استخدام التحليل المحلي داخل الهاتف (لم يُدخل مفتاح Gemini)."
            geminiCount == 0 -> "تعذّر الاتصال بـ Gemini — تم استخدام التحليل المحلي تلقائيًا."
            else -> "تم تعزيز التحليل بـ Gemini ($geminiCount/${currentClips.size}) باستخدام إطارات صغيرة فقط."
        }

        val studiedProfiles = _references.value.mapNotNull { if (it.status == StudyStatus.COMPLETED) it.profile else null }
        fun makePlan(musicA:MusicAnalysis?, planSettings:ProjectSettings=currentSettings) = if(planSettings.enableHollywoodEngine) {
            HollywoodAiDirectorEngine.directAndValidate(
                clips = currentClips,
                analyses = analysesList,
                settings = planSettings,
                musicAnalysis = musicA,
                geminiUsedCount = geminiCount,
                privacyNoteAr = privacyNote,
                versionPreset = preset,
                lutFilePath = currentSettings.customLutUriString,
                learnedProfiles = studiedProfiles,
                learnedRules = _brainRules.value
            )
        } else {
            CinemaDirectorPlanner.buildAndValidatePlan(
                clips = currentClips,
                analyses = analysesList,
                settings = planSettings,
                musicAnalysis = musicA,
                geminiUsedCount = geminiCount,
                privacyNoteAr = privacyNote,
                versionPreset = preset,
                lutFilePath = currentSettings.customLutUriString
            )
        }
        var planSettings=currentSettings
        var preliminary=makePlan(null,planSettings).first
        if(!currentSettings.musicExplicitlyPinned && preliminary.musicTrack !in listOf(BuiltinMusicTrack.NONE,BuiltinMusicTrack.CUSTOM) && preliminary.musicTrack.durationHintSec*1000L<preliminary.totalDurationMs){
            val old=preliminary.musicTrack
            val longer=BuiltinMusicTrack.entries.filter{it.category==old.category&&it.durationHintSec*1000L>=preliminary.totalDurationMs}.minByOrNull{kotlin.math.abs(it.bpmHint-old.bpmHint)}
            if(longer!=null){planSettings=currentSettings.copy(musicTrack=longer,musicExplicitlyPinned=true);preliminary=makePlan(null,planSettings).first}
        }
        val track=preliminary.musicTrack
        val audioUri=withContext(Dispatchers.IO){exporter.resolveMusicUri(preliminary)}
        val musicA=if(track==BuiltinMusicTrack.NONE||audioUri==null)null else _musicAnalysis.value?.takeIf{it.uriKey==audioUri.toString()}?:withContext(Dispatchers.IO){musicAnalyzer.analyzeTrack(audioUri,audioUri.toString(),track.bpmHint.ifZero(100))}
        _musicAnalysis.value=musicA
        val planned=makePlan(musicA,planSettings).first
        val covers=track!=BuiltinMusicTrack.NONE&&(musicA?.durationMs?:0L)>=planned.totalDurationMs
        val built=planned.copy(musicContinuous=covers,musicLoopModeAr=when{track==BuiltinMusicTrack.NONE->"بدون موسيقى";covers->"مسار واحد متصل بدون تكرار";else->"المسار أقصر من الفيلم؛ ينتهي تدريجيًا"})
        val json=CinemaDirectorPlanner.serializePlanJson(built)
        _currentPlan.value = built
        _lastPlanJson.value = json
        repo.saveLastPlanJson(json)
        return built
    }

    private fun rebuildPlanIfAnalyzed() {
        val currentAnalyses = _analyses.value
        val currentClips = _clips.value
        if(currentClips.isEmpty()||currentAnalyses.map{it.clipId}.toSet()!=currentClips.map{it.id}.toSet())return
        val s = _settings.value
        val studiedProfiles = _references.value.mapNotNull { if (it.status == StudyStatus.COMPLETED) it.profile else null }
        val (built, json) = if (s.enableHollywoodEngine) {
            HollywoodAiDirectorEngine.directAndValidate(
                clips = currentClips,
                analyses = currentAnalyses,
                settings = s,
                musicAnalysis = _musicAnalysis.value,
                geminiUsedCount = currentAnalyses.count { it.analyzedBy.contains("gemini") },
                privacyNoteAr = _currentPlan.value?.privacyNoteAr ?: "تحليل محلي داخل الهاتف.",
                versionPreset = s.versionPreset,
                lutFilePath = s.customLutUriString,
                learnedProfiles = studiedProfiles,
                learnedRules = _brainRules.value
            )
        } else {
            CinemaDirectorPlanner.buildAndValidatePlan(
                clips = currentClips,
                analyses = currentAnalyses,
                settings = s,
                musicAnalysis = _musicAnalysis.value,
                geminiUsedCount = currentAnalyses.count { it.analyzedBy.contains("gemini") },
                privacyNoteAr = _currentPlan.value?.privacyNoteAr ?: "تحليل محلي داخل الهاتف.",
                versionPreset = s.versionPreset,
                lutFilePath = s.customLutUriString
            )
        }
        _currentPlan.value = built
        _lastPlanJson.value = json
        repo.saveLastPlanJson(json)
    }

    // ---- Hollywood AI Director Engine v4.0 Controls ----
    fun setHollywoodEngineEnabled(enabled: Boolean) {
        updateSettings(_settings.value.copy(enableHollywoodEngine = enabled))
        rebuildPlanIfAnalyzed()
    }

    fun applyGlobalTemplate(template: GlobalFilmTemplate) {
        val music = BuiltinMusicTrack.fromId(template.musicId)
        updateSettings(
            _settings.value.copy(
                enableHollywoodEngine = true,
                globalTemplateId = template.id,
                preferredVisionId = template.vision.id,
                style = CinematicStyle.fromId(template.styleId),
                musicTrack = music,
                musicExplicitlyPinned = false,
                pacing = template.pacing,
                enableCinemaBars = template.bars,
                surpriseSeed = 0,
                activeDnaLabel = "قالب: ${template.labelAr}",
                activeMixAvgShotSec = 0f,
                activeMixTransitionDensity = template.transitionDensity,
                activeMixPreferredTransId = null,
                activeMixZoomTendency = -1f,
                activeMixMusicId = music.id
            )
        )
        analyzeSelectedMusicInBackground(music, null)
        rebuildPlanIfAnalyzed()
        _toastMessage.value = "تم تفعيل فلسفة «${template.labelAr}»."
    }

    fun selectCreativeVision(vision: CreativeVisionType) {
        val music = BuiltinMusicTrack.fromId(vision.musicId)
        updateSettings(
            _settings.value.copy(
                enableHollywoodEngine = true,
                preferredVisionId = vision.id,
                style = CinematicStyle.fromId(vision.styleId),
                musicTrack = music,
                pacing = EditPacing.entries.firstOrNull { it.id == vision.pacingId } ?: EditPacing.BALANCED,
                enableCinemaBars = vision.bars,
                surpriseSeed = 0
            )
        )
        analyzeSelectedMusicInBackground(music, null)
        rebuildPlanIfAnalyzed()
        _toastMessage.value = "تم اختيار «${vision.labelAr}»."
    }

    fun setTrailerDuration(choice: TrailerDurationChoice) {
        updateSettings(_settings.value.copy(enableHollywoodEngine = true, trailerDuration = choice))
        rebuildPlanIfAnalyzed()
        if (choice != TrailerDurationChoice.OFF) _toastMessage.value = "وضع التريلر السينمائي: ${choice.labelAr}"
    }

    fun setQualityTier(tier: HollywoodQualityTier) {
        updateSettings(_settings.value.copy(qualityTier = tier))
        rebuildPlanIfAnalyzed()
    }

    fun setCreativeScript(script: String) {
        updateSettings(_settings.value.copy(creativeScriptAr = script))
    }

    fun applyCreativeScript() {
        if (_clips.value.isEmpty()) {
            _toastMessage.value = "أضف مقاطع فيديو أولًا لمطابقة الوصف."
            return
        }
        rebuildPlanIfAnalyzed()
        if (_analyses.value.isEmpty()) analyzeAndPlanOnly()
        else _toastMessage.value = "تمت مطابقة الوصف الإبداعي مع اللقطات المتاحة."
    }

    fun updateShaderFx(fx: AdvancedShaderFxConfig) {
        updateSettings(_settings.value.copy(shaderFx = fx))
        rebuildPlanIfAnalyzed()
    }

    fun surpriseMe() {
        val nextSeed = _settings.value.surpriseSeed + 1
        val allVisions = CreativeVisionType.entries
        val vision = allVisions[nextSeed % allVisions.size]
        val music = BuiltinMusicTrack.fromId(vision.musicId)
        updateSettings(
            _settings.value.copy(
                enableHollywoodEngine = true,
                surpriseSeed = nextSeed,
                preferredVisionId = vision.id,
                style = CinematicStyle.fromId(vision.styleId),
                musicTrack = music,
                pacing = EditPacing.entries.firstOrNull { it.id == vision.pacingId } ?: EditPacing.BALANCED,
                enableCinemaBars = vision.bars
            )
        )
        analyzeSelectedMusicInBackground(music, null)
        rebuildPlanIfAnalyzed()
        _toastMessage.value = "فاجأك المخرج برؤية «${vision.labelAr}»!"
    }

    fun saveCurrentAsDna(category: DnaCategory) {
        val s = _settings.value
        val existingCount = _dnaProfiles.value.firstOrNull { it.category == category }?.savedCount ?: 0
        val dna = CinematicDnaProfile(
            category = category,
            templateId = s.globalTemplateId ?: GlobalFilmTemplate.HOLLYWOOD_EPIC.id,
            visionId = s.preferredVisionId ?: CreativeVisionType.EPIC.id,
            styleId = s.style.id,
            musicId = s.musicTrack.id,
            pacingId = s.pacing.id,
            zoomIntensity = s.zoomIntensity,
            transitionIntensity = s.transitionIntensity.id,
            cinemaBars = s.enableCinemaBars,
            halation = s.shaderFx.halationAmount,
            bloom = s.shaderFx.bloomAmount,
            savedCount = existingCount + 1
        )
        repo.saveDnaProfile(dna)
        _dnaProfiles.value = repo.loadAllDnaProfiles()
        _toastMessage.value = "تم حفظ «${category.labelAr}»!"
    }

    fun applyDnaProfile(dna: CinematicDnaProfile) {
        val music = BuiltinMusicTrack.fromId(dna.musicId)
        val ti = TransitionIntensity.fromId(dna.transitionIntensity)
        updateSettings(
            _settings.value.copy(
                enableHollywoodEngine = true,
                globalTemplateId = dna.templateId,
                preferredVisionId = dna.visionId,
                style = CinematicStyle.fromId(dna.styleId),
                musicTrack = music,
                musicExplicitlyPinned = false,
                pacing = EditPacing.entries.firstOrNull { it.id == dna.pacingId } ?: EditPacing.BALANCED,
                zoomIntensity = dna.zoomIntensity,
                transitionIntensity = ti,
                enableCinemaBars = dna.cinemaBars,
                shaderFx = _settings.value.shaderFx.copy(halationAmount = dna.halation, bloomAmount = dna.bloom),
                activeDnaLabel = "بصمة: ${dna.category.labelAr}",
                activeMixAvgShotSec = 0f,
                activeMixTransitionDensity = if (ti == TransitionIntensity.AUTO) -1f else ti.factor,
                activeMixZoomTendency = dna.zoomIntensity,
                activeMixMusicId = music.id
            )
        )
        analyzeSelectedMusicInBackground(music, null)
        rebuildPlanIfAnalyzed()
        _toastMessage.value = "تم تطبيق «${dna.category.labelAr}» فعليًا على المحرك!"
    }

    fun deleteDnaProfile(category: DnaCategory) {
        repo.deleteDnaProfile(category)
        _dnaProfiles.value = repo.loadAllDnaProfiles()
        _toastMessage.value = "تم حذف البصمة."
    }

    fun cancelExport() {
        activeJob?.cancel()
        activeJob = null
        _pipelineState.value = PipelineState.Idle
        _toastMessage.value = "تم إلغاء العملية."
    }

    fun clearActiveProjectClips() {
        activeJob?.cancel()
        val old = _clips.value
        viewModelScope.launch(Dispatchers.IO) { old.forEach { inspector.cleanupThumbnail(it.thumbnailPath) } }
        _clips.value = emptyList()
        _analyses.value = emptyList()
        _currentPlan.value = null
        _lastPlanJson.value = ""
        _lastExportResult.value = null
        _pipelineState.value = PipelineState.Idle
        repo.clearProject()
        _projects.value = repo.listProjects()
    }

    private fun updateSettings(updated: ProjectSettings) {
        _settings.value = updated
        repo.saveSettings(updated)
        _projects.value = repo.listProjects()
    }

    private fun commitClips(list: List<ClipItem>) {
        val reindexed = list.mapIndexed { idx, c -> c.copy(userOrder = idx + 1) }
        if(_clips.value!=reindexed){
            activeJob?.cancel()
            _currentPlan.value=null
            _lastExportResult.value=null
            undoStack.clear();redoStack.clear();refreshUndoFlags()
            val valid=reindexed.filter{new->_clips.value.any{old->old.id==new.id&&old.uriString==new.uriString&&old.durationMs==new.durationMs&&old.sizeBytes==new.sizeBytes&&old.userOrder==new.userOrder}}.map{it.id}.toSet()
            _analyses.value=_analyses.value.filter{it.clipId in valid}
        }
        _clips.value = reindexed
        repo.saveClips(reindexed)
        _projects.value = repo.listProjects()
    }

    // =========================================================================
    // AI FILM ACADEMY + MY DIRECTOR'S BRAIN (SQLite v6.0) + GLOBAL LUT LIBRARY
    // =========================================================================
    fun addReferenceFilm(uri: Uri, school: CinemaSchool, title: String, description: String, notes: String) {
        if (_references.value.size >= 60) {
            _toastMessage.value = "الحد الأقصى للمكتبة حاليًا 60 فيلمًا مرجعيًا."
            return
        }
        viewModelScope.launch {
            val uriStr = uri.toString()
            if (_references.value.any { it.uriString == uriStr }) {
                _toastMessage.value = "هذا الفيديو المرجعي مضاف مسبقًا."
                return@launch
            }
            try {
                inspector.tryPersistReadPermission(uri)
                val info = withContext(Dispatchers.IO) {
                    inspector.inspectVideo(uri, 1, existingId = "ref_${System.currentTimeMillis().toString().takeLast(6)}")
                }
                val cleanDisplay = title.trim().ifBlank { info.displayName }
                val initialStages = StudyStageId.entries.map { StudyStageProgress(it, "pending", 0, "") }
                val item = ReferenceFilmItem(
                    id = info.id,
                    uriString = uriStr,
                    isExternalLink = false,
                    fileName = info.displayName,
                    displayTitle = cleanDisplay,
                    description = description.trim(),
                    userLikedNotes = notes.trim(),
                    school = school,
                    durationMs = info.durationMs,
                    sizeBytes = info.sizeBytes,
                    width = info.width,
                    height = info.height,
                    fps = info.fps,
                    thumbnailPath = info.thumbnailPath,
                    status = StudyStatus.QUEUED,
                    stages = initialStages
                )
                withContext(Dispatchers.IO) { academyRepo.upsertReference(item) }
                refreshAcademyFromDb()
                _toastMessage.value = "أُضيف المرجع «${item.cleanTitleAr}» إلى قائمة الدراسة."
                startStudyQueue()
            } catch (e: Exception) {
                _toastMessage.value = e.message ?: "تعذّرت إضافة الفيديو المرجعي."
            }
        }
    }

    fun startStudyQueue() {
        if (_isStudyingQueue.value) return
        val pending = _references.value.filter { it.status == StudyStatus.QUEUED || it.status == StudyStatus.PAUSED }
        if (pending.isEmpty()) {
            _toastMessage.value = "لا توجد مراجع منتظرة في قائمة الدراسة."
            return
        }
        studyJob = viewModelScope.launch {
            _isStudyingQueue.value = true
            try {
                for (target in pending) {
                    val studying = target.copy(status = StudyStatus.STUDYING, progressPct = 5, errorMsg = null)
                    withContext(Dispatchers.IO) { academyRepo.upsertReference(studying) }
                    _references.value = _references.value.map { if (it.id == target.id) studying else it }
                    try {
                        val (profile, rules) = withContext(Dispatchers.IO) {
                            academyEngine.studyReferenceFilm(studying) { stages, overallPct ->
                                academyRepo.saveStages(target.id, stages)
                                val live = _references.value.map {
                                    if (it.id == target.id) it.copy(status = StudyStatus.STUDYING, progressPct = overallPct, stages = stages) else it
                                }
                                _references.value = live
                            }
                        }
                        val similar = academyEngine.findSimilarReferenceTitle(profile, _references.value)
                        // Atomic SQLite commit: studiedFilmsCount ONLY increments if profile & rules commit!
                        withContext(Dispatchers.IO) {
                            academyRepo.commitCompletedStudy(target.id, profile, rules, similar)
                        }
                        refreshAcademyFromDb()
                    } catch (e: kotlinx.coroutines.CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        val failed = studying.copy(status = StudyStatus.ERROR, errorMsg = e.message)
                        withContext(Dispatchers.IO) { academyRepo.upsertReference(failed) }
                        refreshAcademyFromDb()
                    }
                }
                _toastMessage.value = "اكتملت دراسة المراجع وتحديث ذاكرة المخرج في SQLite!"
            } finally {
                _isStudyingQueue.value = false
            }
        }
    }

    fun pauseStudyQueue() {
        studyJob?.cancel()
        studyJob = null
        _isStudyingQueue.value = false
        viewModelScope.launch(Dispatchers.IO) {
            _references.value.filter { it.status == StudyStatus.STUDYING }.forEach {
                academyRepo.upsertReference(it.copy(status = StudyStatus.PAUSED))
            }
            refreshAcademyFromDb()
        }
        _toastMessage.value = "تم إيقاف الدراسة مؤقتًا — يمكنك الاستكمال بأي وقت."
    }

    fun reanalyzeReference(refId: String) {
        viewModelScope.launch {
            withContext(Dispatchers.IO) { academyRepo.resetReferenceForReanalysis(refId) }
            refreshAcademyFromDb()
            startStudyQueue()
        }
    }

    fun toggleFavoriteReference(refId: String) {
        val cur = _references.value.firstOrNull { it.id == refId } ?: return
        viewModelScope.launch {
            withContext(Dispatchers.IO) { academyRepo.upsertReference(cur.copy(isFavorite = !cur.isFavorite)) }
            refreshAcademyFromDb()
        }
    }

    fun deleteReference(refId: String) {
        val target = _references.value.firstOrNull { it.id == refId } ?: return
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                inspector.cleanupThumbnail(target.thumbnailPath)
                academyRepo.deleteReferenceIsolated(refId)
            }
            // Clear deleted ref from active styleMix slots safely
            val m = _styleMix.value
            val cleaned = m.copy(
                colorRefId = m.colorRefId?.takeIf { it != refId },
                transitionRefId = m.transitionRefId?.takeIf { it != refId },
                pacingRefId = m.pacingRefId?.takeIf { it != refId },
                storyRefId = m.storyRefId?.takeIf { it != refId },
                audioRefId = m.audioRefId?.takeIf { it != refId },
                motionRefId = m.motionRefId?.takeIf { it != refId },
                fxRefId = m.fxRefId?.takeIf { it != refId }
            )
            if (cleaned != m) updateStyleMix(cleaned)
            refreshAcademyFromDb()
            _toastMessage.value = "تم حذف المرجع وقواعده المرتبطة فقط دون التأثير على غيره."
        }
    }

    // Searchable SQLite Cinematic Knowledge Base
    fun searchBrain(query: String, school: CinemaSchool? = _brainSearchSchool.value) {
        _brainSearchQuery.value = query
        _brainSearchSchool.value = school
        _brainSearchResults.value = academyRepo.searchBrainRules(query, school)
    }

    fun applyReferenceStyleToProject(ref: ReferenceFilmItem) {
        val p = ref.profile ?: run {
            _toastMessage.value = "انتظر اكتمال دراسة هذا المرجع أولًا."
            return
        }
        val pacing = EditPacing.entries.firstOrNull { it.id == p.pacingId } ?: EditPacing.BALANCED
        val style = CinematicStyle.fromId(p.recommendedStyleId)
        val ti = when {
            p.transitionDensity <= 0.15f -> TransitionIntensity.LIGHT
            p.transitionDensity <= 0.35f -> TransitionIntensity.MEDIUM
            else -> TransitionIntensity.STRONG
        }
        val recMusic = when {
            p.estimatedBpm >= 118 -> BuiltinMusicTrack.ADVENTURE_DRIVE
            p.school == CinemaSchool.WEDDING -> BuiltinMusicTrack.WEDDING_ROMANCE
            p.school == CinemaSchool.NATURE || p.school == CinemaSchool.TRAVEL -> BuiltinMusicTrack.NATURE_SERENE
            p.estimatedBpm <= 82 -> BuiltinMusicTrack.GOLDEN_DRAMA
            else -> BuiltinMusicTrack.EPIC_HORIZON
        }
        updateSettings(
            _settings.value.copy(
                enableHollywoodEngine = true,
                style = style,
                pacing = pacing,
                transitionIntensity = ti,
                zoomIntensity = p.zoomTendency.coerceIn(0f, 0.85f),
                smartHook = p.hookStrength >= 75,
                musicTrack = recMusic,
                musicExplicitlyPinned = false,
                activeDnaLabel = "مرجع ${ref.school.shortLabelAr}: ${ref.cleanTitleAr}",
                activeSchoolId = ref.school.id,
                activeMixAvgShotSec = p.avgShotLengthSec,
                activeMixTransitionDensity = p.transitionDensity,
                activeMixPreferredTransId = p.preferredTransitionId,
                activeMixZoomTendency = p.zoomTendency,
                activeMixMusicId = recMusic.id,
                activeMixSilenceBreath = p.usesSilenceBreath
            )
        )
        analyzeSelectedMusicInBackground(recMusic, null)
        rebuildPlanIfAnalyzed()
        _toastMessage.value = "تم استدعاء بصمة «${ref.cleanTitleAr}» وتطبيقها بالكامل على المحرك!"
    }

    fun applyAcademySchoolBest(school: CinemaSchool) {
        val matches = _references.value.filter { it.school == school && it.profile != null }
        if (matches.isEmpty()) {
            _toastMessage.value = "لا توجد مراجع مدروسة بعد في ${school.labelAr}."
            return
        }
        val best = matches.maxByOrNull { it.profile?.hookStrength ?: 0 } ?: matches.first()
        applyReferenceStyleToProject(best)
    }

    // Pro 7-Slot Mix Cinematic Styles Builder + AI Director Optimization + Presets
    fun updateStyleMix(config: StyleMixConfig) {
        _styleMix.value = config
        refreshMixPreview(applyAiOptimize = false)
    }

    fun refreshMixPreview(applyAiOptimize: Boolean = false) {
        val (_, summary) = academyEngine.buildMixPreview(_settings.value, _styleMix.value, _references.value, applyAiOptimize)
        _mixPreview.value = summary
    }

    fun applyMixedStyles(applyAiOptimize: Boolean = false) {
        val (next, summary) = academyEngine.buildMixPreview(_settings.value, _styleMix.value, _references.value, applyAiOptimize)
        _mixPreview.value = summary
        updateSettings(next)
        analyzeSelectedMusicInBackground(next.musicTrack, next.musicUriString)
        rebuildPlanIfAnalyzed()
        _toastMessage.value = if (applyAiOptimize) {
            "تم تحسين التوازن الفني وتطبيق البصمة المدمجة على المخرج الذكي!"
        } else {
            "تم دمج العناصر السبعة وتطبيقها على المخرج الذكي!"
        }
    }

    fun saveMixAsPreset(name: String, descAr: String = "") {
        val cleanName = name.trim().ifBlank { "بصمتي السينمائية #${_presets.value.size + 1}" }
        val summary = _mixPreview.value?.summaryAr ?: "تركيبة مخصصة من مدرسة المخرج"
        val preset = CinematicPreset(
            id = "preset_${System.currentTimeMillis().toString().takeLast(6)}",
            name = cleanName,
            descAr = descAr.trim().ifBlank { summary },
            mix = _styleMix.value
        )
        viewModelScope.launch {
            withContext(Dispatchers.IO) { academyRepo.savePreset(preset) }
            refreshAcademyFromDb()
            _toastMessage.value = "تم حفظ «$cleanName» كـ Cinematic Preset!"
        }
    }

    fun applyPreset(preset: CinematicPreset) {
        _styleMix.value = preset.mix
        applyMixedStyles(applyAiOptimize = true)
        _toastMessage.value = "تم تطبيق القالب «${preset.name}»!"
    }

    fun deletePreset(presetId: String) {
        viewModelScope.launch {
            withContext(Dispatchers.IO) { academyRepo.deletePreset(presetId) }
            refreshAcademyFromDb()
            _toastMessage.value = "تم حذف القالب."
        }
    }

    // ---- GLOBAL CINEMATIC LUT LIBRARY ----
    fun importGlobalLutFile(
        uri: Uri,
        category: LutCategory,
        sourceName: String,
        licenseType: String,
        commercialAllowed: Boolean
    ) {
        viewModelScope.launch {
            try {
                inspector.tryPersistReadPermission(uri)
                val (copiedFile, title) = withContext(Dispatchers.IO) {
                    LutLibraryEngine.validateAndCopyLutUri(getApplication(), uri, academyRepo.lutsDir)
                }
                val fmt = if (copiedFile.extension.equals("3dl", true)) LutFormat.THREEDL else LutFormat.CUBE
                val item = LutLibraryItem(
                    id = "ulut_${System.currentTimeMillis().toString().takeLast(6)}",
                    name = title,
                    category = category,
                    format = fmt,
                    descriptionAr = "فلتر ${fmt.ext.uppercase()} مستورد ومتحقق منه محليًا",
                    previewColors = listOf(0xFF1E293B, 0xFFE8A838, 0xFF7C4DFF),
                    mappedStyleId = CinematicStyle.CUSTOM_LUT.id,
                    localFilePath = copiedFile.absolutePath,
                    isImportedByUser = true,
                    license = LutLicenseInfo(
                        sourceName = sourceName.ifBlank { "مستورد بواسطة المستخدم" },
                        sourceUrl = "",
                        author = "حسب المصدر",
                        licenseType = licenseType.ifBlank { "حسب رخصة الملف" },
                        commercialAllowed = commercialAllowed,
                        redistributionAllowed = false,
                        priceLabel = "مستورد محليًا",
                        importedAtMs = System.currentTimeMillis()
                    )
                )
                withContext(Dispatchers.IO) { academyRepo.saveUserLut(item) }
                refreshAcademyFromDb()
                _toastMessage.value = "تم استيراد الفلتر «$title» (${fmt.ext.uppercase()})!"
            } catch (e: Exception) {
                _toastMessage.value = e.message ?: "تعذّر استيراد ملف LUT."
            }
        }
    }

    fun applyLibraryLut(item: LutLibraryItem) {
        val rawPath = item.localFilePath
        if (!rawPath.isNullOrBlank()) {
            val resolvedRef = when {
                rawPath.startsWith("asset://") || rawPath.startsWith("file://") || rawPath.startsWith("content://") -> rawPath
                else -> "file://$rawPath"
            }
            updateSettings(
                _settings.value.copy(
                    style = CinematicStyle.CUSTOM_LUT,
                    customLutUriString = resolvedRef,
                    customLutName = item.name,
                    enableColorGrading = true
                )
            )
        } else {
            updateSettings(
                _settings.value.copy(
                    style = CinematicStyle.fromId(item.mappedStyleId),
                    customLutUriString = null,
                    customLutName = item.name,
                    enableColorGrading = true
                )
            )
        }
        rebuildPlanIfAnalyzed()
        _toastMessage.value = "تم تطبيق الفلتر «${item.name}»!"
    }

    fun generateAndSaveCustomLut(name: String, promptAr: String, category: LutCategory = LutCategory.CUSTOM) {
        if (promptAr.isBlank() && name.isBlank()) {
            _toastMessage.value = "اكتب اسم الفلتر أو وصفه بالعربية أولًا."
            return
        }
        viewModelScope.launch {
            try {
                val spec = LutLibraryEngine.specFromArabicPrompt(name.ifBlank { "My Custom LUT" }, promptAr)
                val fileName = "custom_${System.currentTimeMillis().toString().takeLast(6)}.cube"
                val outFile = java.io.File(academyRepo.lutsDir, fileName)
                withContext(Dispatchers.IO) {
                    LutLibraryEngine.exportCustomCubeLutFile(spec, outFile)
                }
                val item = LutLibraryItem(
                    id = "clut_${System.currentTimeMillis().toString().takeLast(6)}",
                    name = spec.name,
                    category = category,
                    format = LutFormat.CUBE,
                    descriptionAr = "مولَّد من وصفك: ${promptAr.take(60)}",
                    previewColors = listOf(0xFF2B211A, 0xFFB8783A, 0xFFF2CFA0),
                    mappedStyleId = CinematicStyle.CUSTOM_LUT.id,
                    localFilePath = outFile.absolutePath,
                    isImportedByUser = true,
                    isGeneratedCustom = true,
                    license = LutLicenseInfo(
                        sourceName = "CINEMA AI Custom Generator",
                        sourceUrl = "",
                        author = "المستخدم",
                        licenseType = "ملكية خاصة للمستخدم (ملف .cube قياسي)",
                        commercialAllowed = true,
                        redistributionAllowed = true,
                        priceLabel = "مولَّد محليًا مجانًا",
                        importedAtMs = System.currentTimeMillis()
                    )
                )
                withContext(Dispatchers.IO) { academyRepo.saveUserLut(item) }
                refreshAcademyFromDb()
                applyLibraryLut(item)
                _toastMessage.value = "تم توليد وحفظ ملف «${spec.name}.cube» (17³) وتطبيقه!"
            } catch (e: Exception) {
                _toastMessage.value = e.message ?: "تعذّر توليد ملف LUT."
            }
        }
    }

    fun deleteUserLut(lutId: String) {
        val target = _userLuts.value.firstOrNull { it.id == lutId } ?: return
        viewModelScope.launch {
            withContext(Dispatchers.IO) { academyRepo.deleteUserLut(lutId, target.localFilePath) }
            refreshAcademyFromDb()
            _toastMessage.value = "تم حذف الفلتر وملفه نهائيًا."
        }
    }

    fun toggleFavoriteLut(lutId: String) {
        _favLutIds.value = academyRepo.toggleFavoriteLut(lutId)
    }

    // ---- V12.0 Cinema Camera Pro: Session Clips, Profiles & One-Tap Film Workflow ----
    fun recordCameraSessionClip(uri: Uri, displayName: String, durationMs: Long, meta: CameraCaptureMetadata) {
        viewModelScope.launch {
            val size = withContext(Dispatchers.IO) {
                runCatching {
                    getApplication<Application>().contentResolver.openAssetFileDescriptor(uri, "r")?.use { it.length } ?: 0L
                }.getOrDefault(0L)
            }
            val sessionClip = CameraSessionClip(
                uriString = uri.toString(),
                displayName = displayName,
                durationMs = durationMs,
                sizeBytes = size,
                metadata = meta
            )
            _cameraSessionClips.value = _cameraSessionClips.value + sessionClip
            _toastMessage.value = "تم حفظ اللقطة #${_cameraSessionClips.value.size} مع بيانات التصوير ✓"
        }
    }

    fun removeCameraSessionClip(uriString: String) {
        _cameraSessionClips.value = _cameraSessionClips.value.filterNot { it.uriString == uriString }
    }

    fun saveCameraShootingProfile(profile: CinemaShootingProfile) {
        _cameraShootingProfiles.value = repo.saveCameraShootingProfile(profile)
        _toastMessage.value = "تم حفظ «${profile.nameAr}» ✓"
    }

    fun toggleFavoriteCameraFilter(filterId: String) {
        _favCameraFilterIds.value = repo.toggleFavoriteCameraFilter(filterId)
    }

    fun importCameraSessionAndCreateFilm() {
        val session = _cameraSessionClips.value
        if (session.isEmpty()) {
            _toastMessage.value = "صوّر مقطعًا واحدًا على الأقل أولًا."
            return
        }
        viewModelScope.launch {
            val current = _clips.value.toMutableList()
            var added = 0
            for (sc in session) {
                if (current.size >= MAX_CLIPS) break
                if (current.any { it.uriString == sc.uriString }) continue
                try {
                    val uri = Uri.parse(sc.uriString)
                    val inspected = withContext(Dispatchers.IO) {
                        inspector.inspectVideo(uri, current.size + 1)
                    }
                    current.add(inspected.copy(cameraMeta = sc.metadata))
                    added++
                } catch (e: Exception) {
                    _toastMessage.value = "تعذّر استيراد ${sc.displayName}: ${e.message ?: ""}"
                }
            }
            if (current.isNotEmpty()) {
                commitClips(current)
                // Infer initial production mode from the majority shooting profile when user is on Auto
                val topProfileId = session.groupingBy { it.metadata.shootingProfileId }.eachCount().maxByOrNull { it.value }?.key
                val matchedProfile = _cameraShootingProfiles.value.firstOrNull { it.id == topProfileId }
                if (matchedProfile != null && _settings.value.productionMode == ProductionMode.AUTO_DIRECTOR) {
                    val inferredMode = ProductionMode.fromId(matchedProfile.mappedProductionModeId)
                    updateSettings(_settings.value.copy(productionMode = inferredMode, enableColorGrading = true))
                }
                _toastMessage.value = "تم استيراد $added لقطات مع بيانات الكاميرا — جاري الإخراج السينمائي..."
                _activeTab.value = StudioTab.DIRECTOR
                createVideo(reuseCachedPlan = false)
            }
        }
    }

    private fun refreshAcademyFromDb() {
        val refs = academyRepo.loadReferences()
        _references.value = refs
        _brainRules.value = academyRepo.loadBrainRules()
        _brainSearchResults.value = academyRepo.searchBrainRules(_brainSearchQuery.value, _brainSearchSchool.value)
        _userLuts.value = academyRepo.loadUserLuts()
        _presets.value = academyRepo.loadPresets()
        _brainStats.value = academyRepo.computeBrainStats()
        _readinessReport.value = academyRepo.computeReadinessReport(refs)
    }

    companion object {
        const val MAX_CLIPS = 30
    }
}
