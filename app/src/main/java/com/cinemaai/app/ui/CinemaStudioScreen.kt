package com.cinemaai.app.ui

import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.cinemaai.app.model.*
import com.cinemaai.app.ui.components.*
import com.cinemaai.app.ui.theme.*

@Composable
fun CinemaStudioScreen(vm: MainViewModel) {
    val context = LocalContext.current
    val activeTab by vm.activeTab.collectAsState()
    val projects by vm.projects.collectAsState()
    val activeProjectId by vm.activeProjectId.collectAsState()
    val clips by vm.clips.collectAsState()
    val settings by vm.settings.collectAsState()
    val analyses by vm.analyses.collectAsState()
    val currentPlan by vm.currentPlan.collectAsState()
    val musicAnalysis by vm.musicAnalysis.collectAsState()
    val onlineResults by vm.onlineResults.collectAsState()
    val isSearchingMusic by vm.isSearchingMusic.collectAsState()
    val favorites by vm.favorites.collectAsState()
    val userStyle by vm.userStyleProfile.collectAsState()
    val dnaProfiles by vm.dnaProfiles.collectAsState()
    val references by vm.references.collectAsState()
    val brainRules by vm.brainRules.collectAsState()
    val brainStats by vm.brainStats.collectAsState()
    val readinessReport by vm.readinessReport.collectAsState()
    val presets by vm.presets.collectAsState()
    val brainSearchQuery by vm.brainSearchQuery.collectAsState()
    val brainSearchResults by vm.brainSearchResults.collectAsState()
    val styleMix by vm.styleMix.collectAsState()
    val mixPreview by vm.mixPreview.collectAsState()
    val isStudyingQueue by vm.isStudyingQueue.collectAsState()
    val userLuts by vm.userLuts.collectAsState()
    val favLutIds by vm.favLutIds.collectAsState()
    val hasGeminiKey by vm.hasSavedGeminiKey.collectAsState()
    val hasJamendoKey by vm.hasJamendoKey.collectAsState()
    val hasFreesoundKey by vm.hasFreesoundKey.collectAsState()
    val pipelineState by vm.pipelineState.collectAsState()
    val lastPlanJson by vm.lastPlanJson.collectAsState()
    val lastExportResult by vm.lastExportResult.collectAsState()
    val commandHistory by vm.commandHistory.collectAsState()
    val pendingCommandProposal by vm.pendingCommandProposal.collectAsState()
    val canRedoCommand by vm.canRedoCommand.collectAsState()
    val canUndo by vm.canUndo.collectAsState()
    val canRedo by vm.canRedo.collectAsState()
    val toastMsg by vm.toastMessage.collectAsState()
    val cameraSessionClips by vm.cameraSessionClips.collectAsState()
    val cameraShootingProfiles by vm.cameraShootingProfiles.collectAsState()
    val favCameraFilterIds by vm.favCameraFilterIds.collectAsState()

    var previewUri by remember { mutableStateOf<Pair<String, String>?>(null) }
    var deleteCandidate by remember { mutableStateOf<ClipItem?>(null) }
    var replaceClipId by remember { mutableStateOf<String?>(null) }
    var showProjectsDialog by remember { mutableStateOf(false) }

    LaunchedEffect(toastMsg) {
        toastMsg?.let {
            Toast.makeText(context, it, Toast.LENGTH_SHORT).show()
            vm.clearToast()
        }
    }

    val pickVideosLauncher = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(30)) { uris ->
        if (uris.isNotEmpty()) vm.addVideoUris(uris)
    }
    val replaceVideoLauncher = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        val id = replaceClipId
        if (uri != null && id != null) vm.replaceClip(id, uri)
        replaceClipId = null
    }
    val pickReferenceLauncher = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) vm.analyzeReferenceVideo(uri)
    }
    val pickMusicFallbackLauncher = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) vm.selectMusicUri(uri)
    }
    val pickMusicLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            runCatching {
                context.contentResolver.takePersistableUriPermission(
                    uri,
                    android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
            }
            vm.selectMusicUri(uri)
        }
    }
    val launchPhoneAudioPicker: () -> Unit = {
        try {
            pickMusicLauncher.launch(arrayOf("audio/*"))
        } catch (_: android.content.ActivityNotFoundException) {
            try {
                pickMusicFallbackLauncher.launch("audio/*")
            } catch (_: Exception) {
                Toast.makeText(context, "تعذّر فتح متصفح الملفات على هذا الهاتف.", Toast.LENGTH_LONG).show()
            }
        }
    }
    val pickCubeLutLauncher = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) vm.importCubeLut(uri)
    }

    // Full-bleed Blackmagic-style Cinema Camera Pro mode (hides Studio chrome!)
    if (activeTab == StudioTab.CAMERA) {
        CinemaCameraProTab(
            vm = vm,
            sessionClips = cameraSessionClips,
            shootingProfiles = cameraShootingProfiles,
            favFilterIds = favCameraFilterIds,
            onExitCamera = { vm.selectTab(StudioTab.PROJECT) }
        )
        return
    }

    Scaffold(
        containerColor = CinemaBg,
        topBar = {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(CinemaBg)
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                    Box(
                        modifier = Modifier
                            .size(36.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(CinemaSurfaceElev)
                            .border(1.dp, CinemaAccent.copy(alpha = 0.55f), RoundedCornerShape(10.dp)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(Icons.Rounded.MovieFilter, contentDescription = null, tint = CinemaAccent, modifier = Modifier.size(20.dp))
                    }
                    Column {
                        Text("سينما AI", fontWeight = FontWeight.ExtraBold, fontSize = 16.sp, color = CinemaText)
                        Text(settings.productionMode.labelAr, fontSize = 10.sp, color = CinemaAccentBright)
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    OutlinedButton(
                        onClick = { showProjectsDialog = true },
                        shape = RoundedCornerShape(10.dp),
                        border = BorderStroke(1.dp, CinemaBorderStrong),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                        modifier = Modifier.height(34.dp)
                    ) {
                        Icon(Icons.Rounded.FolderOpen, contentDescription = null, tint = CinemaText, modifier = Modifier.size(15.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("المشاريع", fontSize = 11.sp, color = CinemaText)
                    }
                    Button(
                        onClick = { vm.createVideo(false) },
                        enabled = clips.isNotEmpty() && pipelineState !is PipelineState.Running,
                        shape = RoundedCornerShape(10.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = CinemaAccent,
                            contentColor = Color(0xFF101216),
                            disabledContainerColor = CinemaAccent.copy(alpha = 0.35f)
                        ),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                        modifier = Modifier.height(34.dp)
                    ) {
                        Icon(Icons.Rounded.AutoAwesome, contentDescription = null, modifier = Modifier.size(14.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("إنتاج ذكي", fontSize = 11.sp, fontWeight = FontWeight.ExtraBold)
                    }
                }
            }
        },
        bottomBar = {
            Column(modifier = Modifier.background(Color(0xF00C0F14))) {
                if ((activeTab == StudioTab.PROJECT || activeTab == StudioTab.DIRECTOR || activeTab == StudioTab.HOLLYWOOD) && clips.isNotEmpty() && pipelineState !is PipelineState.Running) {
                    Button(
                        onClick = { vm.createVideo(false) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 6.dp)
                            .height(44.dp),
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = CinemaAccent, contentColor = Color(0xFF101216))
                    ) {
                        Icon(Icons.Rounded.MovieCreation, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("ابدأ الإنتاج بالذكاء الاصطناعي (${clips.size} مقاطع)", fontWeight = FontWeight.ExtraBold, fontSize = 13.sp)
                    }
                }
                androidx.compose.foundation.lazy.LazyRow(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(Color(0xF00C0F14))
                        .padding(horizontal = 8.dp, vertical = 8.dp)
                        .navigationBarsPadding(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    items(StudioTab.entries.size) { i ->
                        val tab = StudioTab.entries[i]
                        val selected = activeTab == tab
                        val icon = when (tab) {
                            StudioTab.PROJECT -> Icons.Rounded.VideoLibrary
                            StudioTab.CAMERA -> Icons.Rounded.Videocam
                            StudioTab.DIRECTOR -> Icons.Rounded.AutoAwesome
                            StudioTab.HOLLYWOOD -> Icons.Rounded.Stars
                            StudioTab.ACADEMY -> Icons.Rounded.School
                            StudioTab.COLOR_AUDIO -> Icons.Rounded.Palette
                            StudioTab.TIMELINE -> Icons.Rounded.ViewTimeline
                            StudioTab.EXPORT -> Icons.Rounded.DownloadDone
                        }
                        Column(
                            modifier = Modifier
                                .clip(RoundedCornerShape(12.dp))
                                .background(if (selected) CinemaAccentDim else Color.Transparent)
                                .clickable { vm.selectTab(tab) }
                                .padding(horizontal = 12.dp, vertical = 6.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            Icon(icon, contentDescription = tab.labelAr, tint = if (selected) CinemaAccentBright else CinemaMuted, modifier = Modifier.size(20.dp))
                            Text(tab.labelAr, fontSize = 10.sp, fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal, color = if (selected) CinemaAccentBright else CinemaMuted, maxLines = 1)
                        }
                    }
                }
            }
        }
    ) { padding ->
        Box(modifier = Modifier.fillMaxSize().padding(padding)) {
            when (activeTab) {
                StudioTab.CAMERA -> Unit
                StudioTab.PROJECT -> ProjectStudioTab(
                    vm = vm,
                    clips = clips,
                    settings = settings,
                    analyses = analyses,
                    hasGeminiKey = hasGeminiKey,
                    onPickVideos = { pickVideosLauncher.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly)) },
                    onReplaceClip = { id ->
                        replaceClipId = id
                        replaceVideoLauncher.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly))
                    },
                    onPreviewClip = { uri, title -> previewUri = uri to title },
                    onConfirmDelete = { deleteCandidate = it },
                    onPickReference = { pickReferenceLauncher.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly)) }
                )
                StudioTab.DIRECTOR -> DirectorStudioTab(
                    vm = vm,
                    settings = settings,
                    clips = clips,
                    analyses = analyses,
                    plan = currentPlan,
                    commandHistory = commandHistory,
                    pendingProposal = pendingCommandProposal,
                    canRedoCommand = canRedoCommand
                )
                StudioTab.HOLLYWOOD -> HollywoodStudioTab(
                    vm = vm,
                    settings = settings,
                    plan = currentPlan,
                    dnaProfiles = dnaProfiles
                )
                StudioTab.ACADEMY -> AcademyAndLutTab(
                    vm = vm,
                    settings = settings,
                    clips = clips,
                    references = references,
                    brainRules = brainRules,
                    brainStats = brainStats,
                    readinessReport = readinessReport,
                    presets = presets,
                    brainSearchQuery = brainSearchQuery,
                    brainSearchResults = brainSearchResults,
                    styleMix = styleMix,
                    mixPreview = mixPreview,
                    isStudyingQueue = isStudyingQueue,
                    userLuts = userLuts,
                    favLutIds = favLutIds
                )
                StudioTab.COLOR_AUDIO -> ColorAndAudioStudioTab(
                    vm = vm,
                    settings = settings,
                    clips = clips,
                    musicAnalysis = musicAnalysis,
                    onlineResults = onlineResults,
                    isSearchingMusic = isSearchingMusic,
                    favorites = favorites,
                    onPickMusic = launchPhoneAudioPicker,
                    onPickCubeLut = { pickCubeLutLauncher.launch("*/*") }
                )
                StudioTab.TIMELINE -> TimelineStudioTab(
                    vm = vm,
                    clips = clips,
                    plan = currentPlan,
                    settings = settings,
                    musicAnalysis = musicAnalysis,
                    canUndo = canUndo,
                    canRedo = canRedo,
                    onRequestProxyPreview = { vm.createVideo(reuseCachedPlan = true, proxyMode = true) }
                )
                StudioTab.EXPORT -> ExportAndProfileStudioTab(
                    vm = vm,
                    settings = settings,
                    userStyle = userStyle,
                    hasGeminiKey = hasGeminiKey,
                    hasJamendoKey = hasJamendoKey,
                    hasFreesoundKey = hasFreesoundKey,
                    lastResult = lastExportResult,
                    lastPlanJson = lastPlanJson
                )
            }
        }
    }

    // Live 10-Stage Production Progress Modal
    when (val s = pipelineState) {
        is PipelineState.Running -> {
            Dialog(onDismissRequest = {}) {
                Surface(
                    shape = RoundedCornerShape(20.dp),
                    color = CinemaSurfaceElev,
                    border = BorderStroke(1.dp, CinemaAccent.copy(alpha = 0.45f))
                ) {
                    Column(
                        modifier = Modifier.padding(20.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Text("المرحلة ${s.stageIndex} من ${s.totalStages}", fontSize = 11.sp, color = CinemaAccentBright, fontWeight = FontWeight.Bold)
                        Text("${s.progressPercent}%", fontSize = 36.sp, fontWeight = FontWeight.ExtraBold, color = CinemaText)
                        LinearProgressIndicator(
                            progress = { (s.progressPercent / 100f).coerceIn(0f, 1f) },
                            modifier = Modifier.fillMaxWidth().height(8.dp).clip(RoundedCornerShape(99.dp)),
                            color = CinemaAccent,
                            trackColor = CinemaBg
                        )
                        Text(s.stageLabelAr, fontSize = 13.sp, color = CinemaText, fontWeight = FontWeight.Medium)
                        if (s.detailAr.isNotBlank()) Text(s.detailAr, fontSize = 11.sp, color = CinemaMuted)
                        TextButton(onClick = { vm.cancelExport() }) {
                            Text("إلغاء العملية", color = CinemaDanger)
                        }
                    }
                }
            }
        }
        is PipelineState.Error -> {
            AlertDialog(
                onDismissRequest = { vm.cancelExport() },
                containerColor = CinemaSurfaceElev,
                title = { Text("تعذّر إتمام الإنتاج", color = CinemaDanger) },
                text = { Text(s.messageAr, fontSize = 12.sp, color = CinemaText) },
                confirmButton = {
                    if (s.canRetryWithSavedPlan) {
                        Button(onClick = { vm.createVideo(reuseCachedPlan = true) }) { Text("إعادة المحاولة بالخطة المحفوظة") }
                    } else {
                        Button(onClick = { vm.cancelExport() }) { Text("حسنًا") }
                    }
                },
                dismissButton = { TextButton(onClick = { vm.cancelExport() }) { Text("إغلاق", color = CinemaMuted) } }
            )
        }
        else -> Unit
    }

    // Video Preview Modal
    previewUri?.let { (uriStr, title) ->
        Dialog(onDismissRequest = { previewUri = null }) {
            Surface(shape = RoundedCornerShape(18.dp), color = CinemaSurface, border = BorderStroke(1.dp, CinemaBorderStrong)) {
                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text(title, fontWeight = FontWeight.Bold, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f), color = CinemaText)
                        IconButton(onClick = { previewUri = null }) { Icon(Icons.Rounded.Close, contentDescription = "إغلاق", tint = CinemaText) }
                    }
                    InlineVideoPlayer(uriString = uriStr, modifier = Modifier.fillMaxWidth().height(260.dp).clip(RoundedCornerShape(10.dp)))
                }
            }
        }
    }

    // Multi-Project Manager Dialog
    if (showProjectsDialog) {
        var newName by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showProjectsDialog = false },
            containerColor = CinemaSurfaceElev,
            title = { Text("مشاريع الاستوديو", color = CinemaText, fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                        OutlinedTextField(
                            value = newName, onValueChange = { newName = it },
                            placeholder = { Text("اسم المشروع الجديد", fontSize = 11.sp) },
                            singleLine = true, modifier = Modifier.weight(1f)
                        )
                        Button(onClick = {
                            vm.createProject(newName)
                            newName = ""
                            showProjectsDialog = false
                        }) { Text("إنشاء", fontSize = 11.sp) }
                    }
                    projects.forEach { p ->
                        val active = p.id == activeProjectId
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .background(if (active) CinemaAccentDim else CinemaSurface)
                                .clickable { vm.switchProject(p.id); showProjectsDialog = false }
                                .padding(horizontal = 10.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(p.name, fontSize = 12.sp, fontWeight = FontWeight.Bold, color = CinemaText)
                                Text("${p.clipCount} مقاطع • ${p.modeLabelAr}", fontSize = 10.sp, color = CinemaMuted)
                            }
                            if (!active) {
                                IconButton(onClick = { vm.deleteProject(p.id) }, modifier = Modifier.size(28.dp)) {
                                    Icon(Icons.Rounded.DeleteOutline, contentDescription = null, tint = CinemaDanger, modifier = Modifier.size(16.dp))
                                }
                            } else {
                                Text("نشط", fontSize = 10.sp, color = CinemaAccentBright, fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showProjectsDialog = false }) { Text("إغلاق", color = CinemaAccentBright) }
            }
        )
    }

    // Confirm Delete Dialog (never drops any raw clip without user approval)
    deleteCandidate?.let { clip ->
        AlertDialog(
            onDismissRequest = { deleteCandidate = null },
            containerColor = CinemaSurfaceElev,
            title = { Text("تأكيد إزالة المقطع", color = CinemaText) },
            text = { Text("هل تريد إزالة المقطع #${clip.userOrder} (${clip.displayName}) من المشروع؟ لن يُحذف الفيديو الأصلي من معرض هاتفك.", color = CinemaMuted) },
            confirmButton = {
                Button(onClick = { vm.deleteClip(clip.id); deleteCandidate = null }, colors = ButtonDefaults.buttonColors(containerColor = CinemaDanger)) {
                    Text("إزالة")
                }
            },
            dismissButton = { TextButton(onClick = { deleteCandidate = null }) { Text("إلغاء", color = CinemaMuted) } }
        )
    }
}
