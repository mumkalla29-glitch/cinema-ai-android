package com.cinemaai.app.ui

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.cinemaai.app.data.LocalMediaInspector
import com.cinemaai.app.data.ProjectRepository
import com.cinemaai.app.engine.EditPlanner
import com.cinemaai.app.engine.GeminiDirectorClient
import com.cinemaai.app.engine.LocalVideoAnalyzer
import com.cinemaai.app.engine.Media3ExportEngine
import com.cinemaai.app.model.AspectChoice
import com.cinemaai.app.model.BuiltinMusicTrack
import com.cinemaai.app.model.CinematicStyle
import com.cinemaai.app.model.ClipItem
import com.cinemaai.app.model.EditPacing
import com.cinemaai.app.model.EditPlan
import com.cinemaai.app.model.ExportQuality
import com.cinemaai.app.model.PipelineState
import com.cinemaai.app.model.ProjectSettings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class MainViewModel(application: Application) : AndroidViewModel(application) {

    private val repo = ProjectRepository(application)
    private val inspector = LocalMediaInspector(application)
    private val localAnalyzer = LocalVideoAnalyzer()
    private val geminiClient = GeminiDirectorClient()
    private val exporter = Media3ExportEngine(application)

    private val _clips = MutableStateFlow(repo.loadClips())
    val clips: StateFlow<List<ClipItem>> = _clips.asStateFlow()

    private val _settings = MutableStateFlow(repo.loadSettings())
    val settings: StateFlow<ProjectSettings> = _settings.asStateFlow()

    private val _hasSavedGeminiKey = MutableStateFlow(repo.getGeminiApiKey().isNotBlank())
    val hasSavedGeminiKey: StateFlow<Boolean> = _hasSavedGeminiKey.asStateFlow()

    private val _pipelineState = MutableStateFlow<PipelineState>(PipelineState.Idle)
    val pipelineState: StateFlow<PipelineState> = _pipelineState.asStateFlow()

    private val _lastPlanJson = MutableStateFlow(repo.getLastPlanJson())
    val lastPlanJson: StateFlow<String> = _lastPlanJson.asStateFlow()

    private val _toastMessage = MutableStateFlow<String?>(null)
    val toastMessage: StateFlow<String?> = _toastMessage.asStateFlow()

    private var lastBuiltPlan: EditPlan? = null
    private var activeJob: Job? = null

    fun clearToast() {
        _toastMessage.value = null
    }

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
                if (current.any { it.uriString == uriStr }) {
                    _toastMessage.value = "هذا الفيديو مضاف مسبقًا في المشروع."
                    continue
                }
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
                _toastMessage.value = "تمت إضافة $addedCount ${if (addedCount == 1) "مقطع" else "مقاطع"} من ذاكرة الهاتف."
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
                _toastMessage.value = "تم استبدال المقطع #${idx + 1} في نفس ترتيبه."
            } catch (e: Exception) {
                _toastMessage.value = e.message ?: "تعذّر استبدال المقطع."
            }
        }
    }

    fun moveClipUp(index: Int) {
        val current = _clips.value.toMutableList()
        if (index <= 0 || index >= current.size) return
        val item = current.removeAt(index)
        current.add(index - 1, item)
        commitClips(current)
    }

    fun moveClipDown(index: Int) {
        val current = _clips.value.toMutableList()
        if (index < 0 || index >= current.size - 1) return
        val item = current.removeAt(index)
        current.add(index + 1, item)
        commitClips(current)
    }

    fun deleteClip(clipId: String) {
        val current = _clips.value.toMutableList()
        val idx = current.indexOfFirst { it.id == clipId }
        if (idx < 0) return
        val removed = current.removeAt(idx)
        viewModelScope.launch(Dispatchers.IO) { inspector.cleanupThumbnail(removed.thumbnailPath) }
        commitClips(current)
        _toastMessage.value = "تم حذف المقطع وتحديث الترتيب."
    }

    fun selectMusicUri(uri: Uri) {
        viewModelScope.launch {
            val (name, _) = withContext(Dispatchers.IO) { inspector.inspectAudioDuration(uri) }
            updateSettings(
                _settings.value.copy(
                    musicTrack = BuiltinMusicTrack.CUSTOM,
                    musicUriString = uri.toString(),
                    musicTitle = name
                )
            )
            _toastMessage.value = "تم اختيار الموسيقى: $name"
        }
    }

    fun selectBuiltinMusic(track: BuiltinMusicTrack) {
        updateSettings(
            _settings.value.copy(
                musicTrack = track,
                musicUriString = if (track == BuiltinMusicTrack.CUSTOM) _settings.value.musicUriString else null,
                musicTitle = if (track == BuiltinMusicTrack.CUSTOM) _settings.value.musicTitle else null
            )
        )
    }

    fun clearMusic() {
        updateSettings(_settings.value.copy(musicTrack = BuiltinMusicTrack.NONE, musicUriString = null, musicTitle = null))
    }

    fun setStyle(style: CinematicStyle) = updateSettings(_settings.value.copy(style = style))
    fun setQuality(quality: ExportQuality) = updateSettings(_settings.value.copy(quality = quality))
    fun setAspect(aspect: AspectChoice) = updateSettings(_settings.value.copy(aspectChoice = aspect))
    fun setPacing(pacing: EditPacing) = updateSettings(_settings.value.copy(pacing = pacing))
    fun setKeepOriginalAudio(v: Boolean) = updateSettings(_settings.value.copy(keepOriginalAudio = v))
    fun setEnableSpeedEffects(v: Boolean) = updateSettings(_settings.value.copy(enableSpeedEffects = v))
    fun setEnableColorGrading(v: Boolean) = updateSettings(_settings.value.copy(enableColorGrading = v))
    fun setEnableCameraMotion(v: Boolean) = updateSettings(_settings.value.copy(enableCameraMotion = v))
    fun setEnableTransitions(v: Boolean) = updateSettings(_settings.value.copy(enableTransitions = v))
    fun setEnableFilmLook(v: Boolean) = updateSettings(_settings.value.copy(enableFilmLook = v))
    fun setEnableCinemaBars(v: Boolean) = updateSettings(_settings.value.copy(enableCinemaBars = v))
    fun setAllowGemini(v: Boolean) = updateSettings(_settings.value.copy(allowGeminiAnalysis = v))

    fun saveGeminiKey(rawKey: String) {
        if (rawKey.isBlank()) {
            _toastMessage.value = "يرجى لصق مفتاح Gemini API أولًا."
            return
        }
        repo.saveGeminiApiKey(rawKey)
        _hasSavedGeminiKey.value = true
        _toastMessage.value = "تم حفظ مفتاح Gemini مشفّرًا داخل جهازك فقط."
    }

    fun clearGeminiKey() {
        repo.clearGeminiApiKey()
        _hasSavedGeminiKey.value = false
        _toastMessage.value = "تم مسح مفتاح Gemini من الجهاز."
    }

    fun newProject() {
        activeJob?.cancel()
        val old = _clips.value
        viewModelScope.launch(Dispatchers.IO) {
            old.forEach { inspector.cleanupThumbnail(it.thumbnailPath) }
        }
        _clips.value = emptyList()
        lastBuiltPlan = null
        _lastPlanJson.value = ""
        _pipelineState.value = PipelineState.Idle
        repo.clearProject()
        _toastMessage.value = "تم بدء مشروع جديد."
    }

    fun cancelExport() {
        activeJob?.cancel()
        activeJob = null
        _pipelineState.value = PipelineState.Idle
        _toastMessage.value = "تم إلغاء التصدير."
    }

    fun createVideo(reuseCachedPlan: Boolean = false) {
        val currentClips = _clips.value
        if (currentClips.isEmpty()) {
            _toastMessage.value = "يرجى اختيار فيديو واحد على الأقل أولًا."
            return
        }
        val currentSettings = _settings.value
        activeJob?.cancel()
        activeJob = viewModelScope.launch {
            try {
                val plan: EditPlan = if (reuseCachedPlan && lastBuiltPlan != null && lastBuiltPlan!!.rawClipCount == currentClips.size) {
                    lastBuiltPlan!!
                } else {
                    val apiKey = repo.getGeminiApiKey()
                    val canCallGemini = currentSettings.allowGeminiAnalysis && apiKey.isNotBlank()
                    val signatures = mutableListOf<Pair<Int, IntArray>>()
                    val analyses = mutableListOf<com.cinemaai.app.model.ClipAnalysis>()
                    var geminiCount = 0

                    for ((idx, clip) in currentClips.withIndex()) {
                        val pct = 5 + ((idx.toFloat() / currentClips.size) * 25f).toInt()
                        _pipelineState.value = PipelineState.Running(
                            stageLabelAr = if (canCallGemini) {
                                "تحليل المقطع #${idx + 1} بـ Gemini + محرك الهاتف..."
                            } else {
                                "تحليل المقطع #${idx + 1} محليًا داخل الهاتف..."
                            },
                            progressPercent = pct,
                            detailAr = clip.displayName
                        )

                        val analysis = withContext(Dispatchers.IO) {
                            val frames = inspector.sampleFramesForAnalysis(
                                Uri.parse(clip.uriString),
                                clip.durationMs,
                                count = 5,
                                maxEdge = 320
                            )
                            try {
                                val local = localAnalyzer.analyzeClip(clip, frames, currentSettings.pacing, signatures)
                                if (canCallGemini) {
                                    val enhanced = geminiClient.enhanceClipAnalysis(
                                        apiKey = apiKey,
                                        clip = clip,
                                        local = local,
                                        frames = frames,
                                        totalClips = currentClips.size
                                    )
                                    if (enhanced != null) {
                                        geminiCount++
                                        enhanced
                                    } else local
                                } else local
                            } finally {
                                frames.forEach { it.bitmap.recycle() }
                            }
                        }
                        analyses.add(analysis)
                    }

                    val privacyNote = when {
                        !currentSettings.allowGeminiAnalysis ->
                            "تم التحليل بالكامل محليًا داخل هاتفك (لم يُرسل أي إطار خارجيًا)."
                        apiKey.isBlank() ->
                            "لم يُدخل مفتاح Gemini — تم استخدام التحليل المحلي داخل الهاتف بنجاح."
                        geminiCount == 0 ->
                            "تعذّر الاتصال بـ Gemini — تم التحويل تلقائيًا للتحليل المحلي داخل الهاتف."
                        else ->
                            "تم تعزيز التحليل بـ Gemini ($geminiCount من ${currentClips.size} مقاطع) بإطارات صغيرة فقط."
                    }

                    _pipelineState.value = PipelineState.Running(
                        stageLabelAr = "بناء خطة المونتاج والتحقق من التوقيتات...",
                        progressPercent = 32
                    )
                    val (built, json) = EditPlanner.buildAndValidatePlan(
                        clips = currentClips,
                        analyses = analyses,
                        settings = currentSettings,
                        geminiUsedCount = geminiCount,
                        privacyNoteAr = privacyNote
                    )
                    lastBuiltPlan = built
                    _lastPlanJson.value = json
                    repo.saveLastPlanJson(json)
                    built
                }

                // Real hardware-accelerated Media3 Transformer export straight into Gallery!
                val result = exporter.exportVideo(
                    clips = currentClips,
                    plan = plan,
                    onProgress = { pct, msg ->
                        val mapped = 34 + (pct * 0.66f).toInt().coerceAtMost(66)
                        _pipelineState.value = PipelineState.Running(
                            stageLabelAr = msg,
                            progressPercent = mapped,
                            detailAr = "${plan.targetWidth}×${plan.targetHeight} • حفظ في المعرض"
                        )
                    }
                )
                _pipelineState.value = PipelineState.Success(result)
                _toastMessage.value = "تم حفظ الفيديو النهائي في معرض الهاتف (Movies/CinemaAI)!"
            } catch (e: kotlinx.coroutines.CancellationException) {
                _pipelineState.value = PipelineState.Idle
            } catch (e: Exception) {
                _pipelineState.value = PipelineState.Error(
                    messageAr = e.message ?: "حدث خطأ غير متوقع أثناء التصدير.",
                    canRetryWithSavedPlan = lastBuiltPlan != null
                )
            }
        }
    }

    private fun updateSettings(updated: ProjectSettings) {
        _settings.value = updated
        repo.saveSettings(updated)
    }

    private fun commitClips(list: List<ClipItem>) {
        val reindexed = list.mapIndexed { idx, c -> c.copy(userOrder = idx + 1) }
        _clips.value = reindexed
        repo.saveClips(reindexed)
    }

    companion object {
        const val MAX_CLIPS = 30
    }
}
