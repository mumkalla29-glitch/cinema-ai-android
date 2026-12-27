package com.cinemaai.app.ui.components

import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil.compose.AsyncImage
import com.cinemaai.app.engine.LutLibraryEngine
import com.cinemaai.app.model.*
import com.cinemaai.app.ui.MainViewModel
import com.cinemaai.app.ui.theme.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

@Composable
fun AcademyAndLutTab(
    vm: MainViewModel,
    settings: ProjectSettings,
    clips: List<ClipItem>,
    references: List<ReferenceFilmItem>,
    brainRules: List<ExtractedCinemaRule>,
    brainStats: DirectorsBrainStats,
    readinessReport: AcademyReadinessReport,
    presets: List<CinematicPreset>,
    brainSearchQuery: String,
    brainSearchResults: List<ExtractedCinemaRule>,
    styleMix: StyleMixConfig,
    mixPreview: MixPreviewSummary?,
    isStudyingQueue: Boolean,
    userLuts: List<LutLibraryItem>,
    favLutIds: Set<String>
) {
    val context = LocalContext.current
    var sectionMode by remember { mutableStateOf("academy") } // "academy" | "mix" | "luts"
    var selectedSchoolFilter by remember { mutableStateOf<CinemaSchool?>(null) }
    var selectedLutCat by remember { mutableStateOf<LutCategory?>(null) }
    var compareBeforeAfter by remember { mutableStateOf(false) }
    var activePreviewLut by remember { mutableStateOf<LutLibraryItem?>(null) }

    // Detail & comparison modals
    var detailRefId by remember { mutableStateOf<String?>(null) }
    var detailSchool by remember { mutableStateOf<CinemaSchool?>(null) }
    var showCompareMixDialog by remember { mutableStateOf(false) }
    var showSavePresetDialog by remember { mutableStateOf(false) }
    var presetNameDraft by remember { mutableStateOf("") }
    var presetDescDraft by remember { mutableStateOf("") }
    var aiOptimizeMix by remember { mutableStateOf(true) }
    var deleteRefConfirm by remember { mutableStateOf<ReferenceFilmItem?>(null) }
    var showReadinessExpanded by remember { mutableStateOf(false) }

    // Add Reference Dialog State
    var pendingRefUri by remember { mutableStateOf<Uri?>(null) }
    var refTitleDraft by remember { mutableStateOf("") }
    var refDescDraft by remember { mutableStateOf("") }
    var refNotesDraft by remember { mutableStateOf("") }
    var refSchoolDraft by remember { mutableStateOf(CinemaSchool.WEDDING) }

    // Import LUT Dialog State
    var pendingLutUri by remember { mutableStateOf<Uri?>(null) }
    var lutCatDraft by remember { mutableStateOf(LutCategory.CINEMATIC) }
    var lutSourceDraft by remember { mutableStateOf("") }
    var lutLicenseDraft by remember { mutableStateOf("") }
    var lutCommDraft by remember { mutableStateOf(false) }

    // Custom LUT Generator State
    var customLutName by remember { mutableStateOf("") }
    var customLutPrompt by remember { mutableStateOf("") }

    // Real pixel-level Before/After LUT preview bitmap
    val previewSourcePath = clips.firstOrNull()?.thumbnailPath ?: references.firstOrNull()?.thumbnailPath
    val selectedLutRefForPreview = remember(activePreviewLut, settings.customLutUriString, settings.style) {
        activePreviewLut?.localFilePath
            ?: settings.customLutUriString
            ?: LutLibraryEngine.builtInCatalog().firstOrNull { it.mappedStyleId == settings.style.id }?.localFilePath
            ?: LutLibraryEngine.builtInCatalog().firstOrNull()?.localFilePath
    }
    var gradedPreviewBmp by remember { mutableStateOf<Bitmap?>(null) }
    var originalPreviewBmp by remember { mutableStateOf<Bitmap?>(null) }
    var isRenderingLutPreview by remember { mutableStateOf(false) }

    LaunchedEffect(sectionMode, previewSourcePath, selectedLutRefForPreview, settings.lutStrength) {
        if (sectionMode != "luts" || previewSourcePath.isNullOrBlank() || selectedLutRefForPreview.isNullOrBlank()) return@LaunchedEffect
        isRenderingLutPreview = true
        val (orig, graded) = withContext(Dispatchers.IO) {
            val file = File(previewSourcePath)
            if (!file.exists()) return@withContext (null to null)
            val src = BitmapFactory.decodeFile(file.absolutePath) ?: return@withContext (null to null)
            val parsed = LutLibraryEngine.parseLutFromRef(context, selectedLutRefForPreview)
            if (parsed == null) {
                return@withContext (src to null)
            }
            val out = LutLibraryEngine.applyLutToBitmapPreview(src, parsed, settings.lutStrength)
            parsed.atlasBitmap.recycle()
            src to out
        }
        val oldOrig = originalPreviewBmp
        val oldGrad = gradedPreviewBmp
        originalPreviewBmp = orig
        gradedPreviewBmp = graded
        isRenderingLutPreview = false
        if (oldOrig != null && oldOrig !== orig) oldOrig.recycle()
        if (oldGrad != null && oldGrad !== graded) oldGrad.recycle()
    }

    DisposableEffect(Unit) {
        onDispose {
            originalPreviewBmp?.recycle()
            gradedPreviewBmp?.recycle()
        }
    }

    val pickRefVideoLauncher = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) pendingRefUri = uri
    }
    val pickLutFileLauncher = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) pendingLutUri = uri
    }

    val builtInLuts = remember { LutLibraryEngine.builtInCatalog() }
    val allLuts = remember(userLuts, builtInLuts) { userLuts + builtInLuts }
    val filteredRefs = remember(references, selectedSchoolFilter) {
        if (selectedSchoolFilter == null) references else references.filter { it.school == selectedSchoolFilter }
    }
    val filteredLuts = remember(allLuts, selectedLutCat) {
        if (selectedLutCat == null) allLuts else allLuts.filter { it.category == selectedLutCat }
    }
    val studiedRefs = remember(references) { references.filter { it.status == StudyStatus.COMPLETED && it.profile != null } }
    val activeDetailRef = remember(references, detailRefId) { references.firstOrNull { it.id == detailRefId } }

    LaunchedEffect(styleMix, aiOptimizeMix, studiedRefs.size) {
        if (studiedRefs.isNotEmpty()) {
            vm.refreshMixPreview(aiOptimizeMix)
        }
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize().padding(horizontal = 14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        contentPadding = PaddingValues(top = 6.dp, bottom = 28.dp)
    ) {
        // Mode Switcher: Academy | Mix 7-Slot | LUT Library
        item {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                FilterChip(
                    selected = sectionMode == "academy",
                    onClick = { sectionMode = "academy" },
                    label = { Text("المدرسة والذاكرة", fontSize = 10.sp, fontWeight = FontWeight.Bold, maxLines = 1) },
                    modifier = Modifier.weight(1f),
                    colors = FilterChipDefaults.filterChipColors(selectedContainerColor = CinemaAccentDim, selectedLabelColor = CinemaAccentBright)
                )
                FilterChip(
                    selected = sectionMode == "mix",
                    onClick = { sectionMode = "mix" },
                    label = { Text("دمج الأساليب", fontSize = 10.sp, fontWeight = FontWeight.Bold, maxLines = 1) },
                    modifier = Modifier.weight(1f),
                    colors = FilterChipDefaults.filterChipColors(selectedContainerColor = CinemaAccentDim, selectedLabelColor = CinemaAccentBright)
                )
                FilterChip(
                    selected = sectionMode == "luts",
                    onClick = { sectionMode = "luts" },
                    label = { Text("فلاتر LUT", fontSize = 10.sp, fontWeight = FontWeight.Bold, maxLines = 1) },
                    modifier = Modifier.weight(1f),
                    colors = FilterChipDefaults.filterChipColors(selectedContainerColor = CinemaAccentDim, selectedLabelColor = CinemaAccentBright)
                )
            }
        }

        // MY DIRECTOR'S BRAIN — 100% REAL SQLite Counters + Readiness + Searchable Knowledge Base
        item {
            Card(
                colors = CardDefaults.cardColors(containerColor = CinemaSurface),
                border = BorderStroke(1.dp, CinemaSuccess.copy(alpha = 0.35f)),
                shape = RoundedCornerShape(18.dp)
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Icon(Icons.Rounded.Psychology, contentDescription = null, tint = CinemaSuccess, modifier = Modifier.size(20.dp))
                            Text("MY DIRECTOR'S BRAIN", fontWeight = FontWeight.ExtraBold, fontSize = 13.sp, color = CinemaText)
                        }
                        Box(modifier = Modifier.clip(RoundedCornerShape(99.dp)).background(CinemaSuccess.copy(alpha = 0.16f)).padding(horizontal = 8.dp, vertical = 2.dp)) {
                            Text("SQLite فعلي", fontSize = 9.sp, color = CinemaSuccess, fontWeight = FontWeight.Bold)
                        }
                    }

                    // Strict REAL counters (zero fake or inflated stats!)
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        StatBox("${brainStats.studiedFilmsCount}", "فيلم مدروس", Modifier.weight(1f))
                        StatBox("${brainStats.editingStylesCount}", "بصمات أسلوب", Modifier.weight(1f))
                        StatBox("${brainStats.colorFingerprintsCount}", "أنماط ألوان", Modifier.weight(1f))
                        StatBox("${brainStats.totalRulesCount}", "قاعدة معرفة", Modifier.weight(1f))
                    }
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        StatBox("${brainStats.transitionRulesCount}", "انتقالات", Modifier.weight(1f))
                        StatBox("${brainStats.storyPatternsCount}", "أنماط قصة", Modifier.weight(1f))
                        StatBox("${brainStats.builtInLutsCount}+${brainStats.userImportedLutsCount}", "CUBE مدمج+مستورد", Modifier.weight(1f))
                        StatBox("${brainStats.presetsCount}", "قوالب مدمجة", Modifier.weight(1f))
                    }
                    Text(
                        "مدارس نشطة: ${brainStats.schoolsWithRefsCount}/10 • يزيد عداد الأفلام المدروسة فقط بعد اكتمال التحليل وحفظ البصمة والقواعد داخل قاعدة البيانات.",
                        fontSize = 9.sp, color = CinemaMuted, lineHeight = 13.sp
                    )

                    // Point 14: Readiness & Learning Gaps Report (expandable)
                    Column(
                        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(CinemaSurfaceDeep)
                            .clickable { showReadinessExpanded = !showReadinessExpanded }.padding(10.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Text("تقرير جاهزية المخرج وما يحتاجه للتطور", fontSize = 10.sp, color = CinemaAccentBright, fontWeight = FontWeight.Bold)
                            Icon(if (showReadinessExpanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore, contentDescription = null, tint = CinemaAccentBright, modifier = Modifier.size(16.dp))
                        }
                        Text(readinessReport.recommendationAr, fontSize = 10.sp, color = CinemaText, lineHeight = 15.sp)
                        if (showReadinessExpanded) {
                            if (readinessReport.learnedAreasAr.isNotEmpty()) {
                                Spacer(Modifier.height(2.dp))
                                Text("ما تعلّمه المخرج فعليًا:", fontSize = 9.sp, color = CinemaSuccess, fontWeight = FontWeight.Bold)
                                readinessReport.learnedAreasAr.forEach { Text("• $it", fontSize = 9.sp, color = CinemaText) }
                            }
                            if (readinessReport.missingAreasAr.isNotEmpty()) {
                                Spacer(Modifier.height(2.dp))
                                Text("ما يحتاج مراجع إضافية:", fontSize = 9.sp, color = CinemaWarning, fontWeight = FontWeight.Bold)
                                readinessReport.missingAreasAr.forEach { Text("• $it", fontSize = 9.sp, color = CinemaMuted) }
                            }
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.padding(top = 4.dp)) {
                                items(readinessReport.schoolRows) { row ->
                                    val c = when (row.statusAr) {
                                        "قوية" -> CinemaSuccess
                                        "بداية" -> CinemaAccentBright
                                        else -> CinemaMuted
                                    }
                                    Box(
                                        modifier = Modifier.clip(RoundedCornerShape(8.dp))
                                            .background(c.copy(alpha = 0.14f))
                                            .clickable { detailSchool = row.school }
                                            .padding(horizontal = 8.dp, vertical = 4.dp)
                                    ) {
                                        Text("${row.school.shortLabelAr}: ${row.studiedCount} (${row.statusAr})", fontSize = 9.sp, color = c, fontWeight = FontWeight.Bold)
                                    }
                                }
                            }
                        }
                    }

                    if (sectionMode == "academy") {
                        // Point 5 & 11: Real SQLite LIKE Search inside MY DIRECTOR'S BRAIN!
                        OutlinedTextField(
                            value = brainSearchQuery,
                            onValueChange = { vm.searchBrain(it) },
                            placeholder = { Text("ابحث في الذاكرة: انتقالات ناعمة، ألوان الطبيعة، الأعراس...", fontSize = 10.sp) },
                            leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null, tint = CinemaAccentBright, modifier = Modifier.size(18.dp)) },
                            trailingIcon = {
                                if (brainSearchQuery.isNotBlank()) {
                                    IconButton(onClick = { vm.searchBrain("") }) {
                                        Icon(Icons.Rounded.Close, contentDescription = "مسح", tint = CinemaMuted, modifier = Modifier.size(16.dp))
                                    }
                                }
                            },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(10.dp)
                        )
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            val quick = listOf("انتقالات ناعمة", "ألوان", "الأعراس", "الطبيعة", "قصة", "BPM")
                            items(quick) { kw ->
                                AssistChip(
                                    onClick = { vm.searchBrain(kw) },
                                    label = { Text(kw, fontSize = 9.sp) }
                                )
                            }
                        }
                        if (brainSearchResults.isNotEmpty()) {
                            Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                                brainSearchResults.take(if (brainSearchQuery.isBlank()) 2 else 8).forEach { rule ->
                                    Column(
                                        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(9.dp))
                                            .background(CinemaSurfaceDeep)
                                            .clickable { detailRefId = rule.sourceRefId }
                                            .padding(8.dp),
                                        verticalArrangement = Arrangement.spacedBy(2.dp)
                                    ) {
                                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                            Text("${rule.categoryAr} • ${rule.school.shortLabelAr}", fontSize = 9.sp, color = CinemaAccentBright, fontWeight = FontWeight.Bold)
                                            Text("المصدر: ${rule.sourceRefTitle}", fontSize = 9.sp, color = CinemaSuccess, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        }
                                        Text(rule.ruleTextAr, fontSize = 10.sp, color = CinemaText, lineHeight = 14.sp)
                                    }
                                }
                            }
                        } else if (brainSearchQuery.isNotBlank()) {
                            Text("لا توجد قواعد مطابقة لـ «$brainSearchQuery» بعد.", fontSize = 10.sp, color = CinemaMuted)
                        }
                    }
                }
            }
        }

        when (sectionMode) {
            // ================= 1. AI FILM ACADEMY & SCHOOLS =================
            "academy" -> {
                item {
                    PanelCard(
                        title = "مساحة الأفلام المرجعية (${references.size}/60)",
                        subtitle = "اضغط على أي فيلم لفتح تفاصيله والفيديو ومراحل التحليل الستة، أو افتح أي مدرسة",
                        action = {
                            Button(
                                onClick = { pickRefVideoLauncher.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly)) },
                                colors = ButtonDefaults.buttonColors(containerColor = CinemaAccent, contentColor = Color(0xFF101216)),
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                shape = RoundedCornerShape(10.dp)
                            ) {
                                Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(3.dp))
                                Text("إضافة مرجع", fontSize = 11.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                    ) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            if (isStudyingQueue) {
                                OutlinedButton(onClick = { vm.pauseStudyQueue() }, shape = RoundedCornerShape(10.dp)) {
                                    Icon(Icons.Rounded.Pause, contentDescription = null, modifier = Modifier.size(15.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("إيقاف مؤقت", fontSize = 11.sp)
                                }
                            } else if (references.any { it.status == StudyStatus.QUEUED || it.status == StudyStatus.PAUSED }) {
                                OutlinedButton(onClick = { vm.startStudyQueue() }, shape = RoundedCornerShape(10.dp)) {
                                    Icon(Icons.Rounded.PlayArrow, contentDescription = null, modifier = Modifier.size(15.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("استكمال الدراسة", fontSize = 11.sp)
                                }
                            }
                        }

                        // Point 13: ZERO TRUNCATION horizontal school chips using crisp shortLabelAr!
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            item {
                                FilterChip(
                                    selected = selectedSchoolFilter == null,
                                    onClick = { selectedSchoolFilter = null },
                                    label = { Text("الكل", fontSize = 10.sp, maxLines = 1) }
                                )
                            }
                            items(CinemaSchool.entries) { sch ->
                                val count = references.count { it.school == sch && it.status == StudyStatus.COMPLETED }
                                FilterChip(
                                    selected = selectedSchoolFilter == sch,
                                    onClick = { selectedSchoolFilter = sch },
                                    label = {
                                        Text(
                                            if (count > 0) "${sch.shortLabelAr} ($count)" else sch.shortLabelAr,
                                            fontSize = 10.sp,
                                            maxLines = 1,
                                            softWrap = false
                                        )
                                    }
                                )
                            }
                        }

                        // Point 10: Open dedicated School Page button!
                        selectedSchoolFilter?.let { sch ->
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                OutlinedButton(
                                    onClick = { detailSchool = sch },
                                    modifier = Modifier.weight(1f),
                                    shape = RoundedCornerShape(10.dp)
                                ) {
                                    Text("فتح مدرسة ${sch.shortLabelAr}", fontSize = 10.sp, color = CinemaAccentBright, maxLines = 1)
                                }
                                Button(
                                    onClick = { vm.applyAcademySchoolBest(sch) },
                                    modifier = Modifier.weight(1f),
                                    colors = ButtonDefaults.buttonColors(containerColor = CinemaAccent, contentColor = Color(0xFF101216)),
                                    shape = RoundedCornerShape(10.dp)
                                ) {
                                    Text("تطبيق الأفضل", fontSize = 10.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                                }
                            }
                        }

                        if (filteredRefs.isEmpty()) {
                            Text("لا توجد أفلام مرجعية في هذا القسم بعد.", fontSize = 11.sp, color = CinemaMuted)
                        } else {
                            filteredRefs.forEach { ref ->
                                ReferenceFilmCard(
                                    ref = ref,
                                    rulesCount = brainRules.count { it.sourceRefId == ref.id },
                                    onOpenDetail = { detailRefId = ref.id },
                                    onApply = { vm.applyReferenceStyleToProject(ref) },
                                    onReanalyze = { vm.reanalyzeReference(ref.id) },
                                    onToggleFav = { vm.toggleFavoriteReference(ref.id) },
                                    onDelete = { deleteRefConfirm = ref }
                                )
                            }
                        }
                    }
                }
            }

            // ================= 2. PRO 7-SLOT MIX CINEMATIC STYLES BUILDER =================
            "mix" -> {
                item {
                    PanelCard(
                        title = "دمج الأساليب السينمائية (7 عناصر مستقلة)",
                        subtitle = "ابنِ بصمتك الخاصة: اختر مرجعًا مختلفًا ونسبة تأثير 0–100% لكل عنصر، أو اتركه تلقائيًا"
                    ) {
                        if (studiedRefs.isEmpty()) {
                            Text(
                                "ادرس فيلمًا مرجعيًا واحدًا على الأقل (أو فيلمَين للدمج) من تبويب «المدرسة والذاكرة» لتفعيل بناء البصمة المخصصة.",
                                fontSize = 11.sp, color = CinemaMuted, lineHeight = 16.sp
                            )
                        } else {
                            // 7 Independent Reference Slots with clean title + thumbnail + school + 0..100% weight slider!
                            MixSlotCard("1. الألوان والتلوين", Icons.Rounded.Palette, studiedRefs, styleMix.colorRefId, styleMix.colorWeight,
                                onPick = { vm.updateStyleMix(styleMix.copy(colorRefId = it)) },
                                onWeight = { vm.updateStyleMix(styleMix.copy(colorWeight = it)) })
                            MixSlotCard("2. الانتقالات", Icons.Rounded.SwapHoriz, studiedRefs, styleMix.transitionRefId, styleMix.transitionWeight,
                                onPick = { vm.updateStyleMix(styleMix.copy(transitionRefId = it)) },
                                onWeight = { vm.updateStyleMix(styleMix.copy(transitionWeight = it)) })
                            MixSlotCard("3. سرعة المونتاج والإيقاع", Icons.Rounded.Speed, studiedRefs, styleMix.pacingRefId, styleMix.pacingWeight,
                                onPick = { vm.updateStyleMix(styleMix.copy(pacingRefId = it)) },
                                onWeight = { vm.updateStyleMix(styleMix.copy(pacingWeight = it)) })
                            MixSlotCard("4. بناء القصة", Icons.Rounded.AutoStories, studiedRefs, styleMix.storyRefId, styleMix.storyWeight,
                                onPick = { vm.updateStyleMix(styleMix.copy(storyRefId = it)) },
                                onWeight = { vm.updateStyleMix(styleMix.copy(storyWeight = it)) })
                            MixSlotCard("5. الموسيقى والصوت", Icons.Rounded.MusicNote, studiedRefs, styleMix.audioRefId, styleMix.audioWeight,
                                onPick = { vm.updateStyleMix(styleMix.copy(audioRefId = it)) },
                                onWeight = { vm.updateStyleMix(styleMix.copy(audioWeight = it)) })
                            MixSlotCard("6. حركة الكاميرا والزوم", Icons.Rounded.Videocam, studiedRefs, styleMix.motionRefId, styleMix.motionWeight,
                                onPick = { vm.updateStyleMix(styleMix.copy(motionRefId = it)) },
                                onWeight = { vm.updateStyleMix(styleMix.copy(motionWeight = it)) })
                            MixSlotCard("7. المؤثرات السينمائية", Icons.Rounded.Flare, studiedRefs, styleMix.fxRefId, styleMix.fxWeight,
                                onPick = { vm.updateStyleMix(styleMix.copy(fxRefId = it)) },
                                onWeight = { vm.updateStyleMix(styleMix.copy(fxWeight = it)) })

                            // Point 7 & 8: AI Director Optimization + Conflict Detection
                            Row(
                                modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(CinemaSurfaceDeep).padding(horizontal = 10.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text("AI Director Optimization", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = CinemaAccentBright)
                                    Text("يكتشف التعارضات الفنية بين المراجع ويوازنها تلقائيًا", fontSize = 9.sp, color = CinemaMuted)
                                }
                                Switch(checked = aiOptimizeMix, onCheckedChange = { aiOptimizeMix = it })
                            }

                            // Point 5: Live Preview Before Applying
                            mixPreview?.let { prev ->
                                Column(
                                    modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(CinemaSurfaceDeep)
                                        .border(1.dp, CinemaAccent.copy(alpha = 0.4f), RoundedCornerShape(12.dp)).padding(10.dp),
                                    verticalArrangement = Arrangement.spacedBy(5.dp)
                                ) {
                                    Text("معاينة الأسلوب المدمج قبل التطبيق", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = CinemaAccentBright)
                                    Text(prev.summaryAr, fontSize = 10.sp, color = CinemaText, lineHeight = 15.sp)
                                    Text(
                                        "Halation ${(prev.halationAmount * 100).toInt()}% • Bloom ${(prev.bloomAmount * 100).toInt()}% • أشرطة سينما: ${if (prev.cinemaBars) "نعم" else "لا"} • Hook: ${if (prev.smartHook) "مفعّل" else "طبيعي"}",
                                        fontSize = 9.sp, color = CinemaMuted
                                    )
                                    prev.conflicts.forEach { note ->
                                        val col = when (note.severity) {
                                            "conflict" -> CinemaDanger
                                            "tip" -> CinemaWarning
                                            else -> CinemaSuccess
                                        }
                                        Column(modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).background(col.copy(alpha = 0.12f)).padding(7.dp)) {
                                            Text(note.messageAr, fontSize = 9.sp, color = col, fontWeight = FontWeight.Bold)
                                            Text(note.suggestionAr, fontSize = 9.sp, color = CinemaText)
                                        }
                                    }
                                }
                            }

                            // Action Row: Compare 3-Way + Save Preset + Apply!
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                OutlinedButton(
                                    onClick = { showCompareMixDialog = true },
                                    enabled = studiedRefs.size >= 2,
                                    modifier = Modifier.weight(1f),
                                    shape = RoundedCornerShape(10.dp)
                                ) {
                                    Icon(Icons.Rounded.Compare, contentDescription = null, modifier = Modifier.size(15.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("مقارنة 3 طرق", fontSize = 10.sp, maxLines = 1)
                                }
                                OutlinedButton(
                                    onClick = { showSavePresetDialog = true },
                                    modifier = Modifier.weight(1f),
                                    shape = RoundedCornerShape(10.dp)
                                ) {
                                    Icon(Icons.Rounded.BookmarkAdd, contentDescription = null, modifier = Modifier.size(15.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("حفظ كـ Preset", fontSize = 10.sp, maxLines = 1)
                                }
                            }
                            Button(
                                onClick = { vm.applyMixedStyles(aiOptimizeMix) },
                                modifier = Modifier.fillMaxWidth(),
                                colors = ButtonDefaults.buttonColors(containerColor = CinemaAccent, contentColor = Color(0xFF101216)),
                                shape = RoundedCornerShape(10.dp)
                            ) {
                                Text(
                                    if (aiOptimizeMix) "تحسين وتطبيق البصمة المدمجة في المحرك" else "تطبيق البصمة المدمجة كما هي",
                                    fontWeight = FontWeight.Bold, fontSize = 12.sp
                                )
                            }
                        }
                    }
                }

                // Point 9: Saved Cinematic Presets (persisted in SQLite!)
                item {
                    PanelCard(
                        title = "القوالب المحفوظة (Cinematic Presets: ${presets.size})",
                        subtitle = "تركيبات ناجحة محفوظة في SQLite لاستخدامها في أي مشروع جديد"
                    ) {
                        if (presets.isEmpty()) {
                            Text("لم تحفظ أي Cinematic Preset بعد.", fontSize = 11.sp, color = CinemaMuted)
                        } else {
                            presets.forEach { pr ->
                                Row(
                                    modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(CinemaSurfaceElev)
                                        .border(1.dp, CinemaBorder, RoundedCornerShape(10.dp)).padding(10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Icon(Icons.Rounded.Bookmarks, contentDescription = null, tint = CinemaAccentBright, modifier = Modifier.size(18.dp))
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(pr.name, fontSize = 11.sp, fontWeight = FontWeight.Bold, color = CinemaText)
                                        Text(pr.descAr, fontSize = 9.sp, color = CinemaMuted, maxLines = 2)
                                    }
                                    TextButton(onClick = { vm.applyPreset(pr) }) {
                                        Text("تطبيق", fontSize = 10.sp, color = CinemaSuccess, fontWeight = FontWeight.Bold)
                                    }
                                    IconButton(onClick = { vm.deletePreset(pr.id) }, modifier = Modifier.size(28.dp)) {
                                        Icon(Icons.Rounded.DeleteOutline, contentDescription = "حذف", tint = CinemaDanger, modifier = Modifier.size(16.dp))
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // ================= 3. GLOBAL CINEMATIC LUT LIBRARY (REAL .CUBE 17³) =================
            else -> {
                item {
                    PanelCard(
                        title = "مكتبة الفلاتر العالمية (.CUBE / .3DL)",
                        subtitle = "${brainStats.builtInLutsCount} ملف .CUBE حقيقي مدمج + ${brainStats.userImportedLutsCount} مستورد • معاينة بكسلية حقيقية قبل/بعد",
                        action = {
                            Button(
                                onClick = { pickLutFileLauncher.launch("*/*") },
                                colors = ButtonDefaults.buttonColors(containerColor = CinemaAccent, contentColor = Color(0xFF101216)),
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                shape = RoundedCornerShape(10.dp)
                            ) {
                                Icon(Icons.Rounded.FileUpload, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(3.dp))
                                Text("استيراد", fontSize = 11.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                    ) {
                        // Point 9: REAL Pixel-by-Pixel Before/After LUT Preview!
                        Box(
                            modifier = Modifier.fillMaxWidth().height(145.dp).clip(RoundedCornerShape(12.dp)).background(Color.Black)
                                .clickable { compareBeforeAfter = !compareBeforeAfter }
                        ) {
                            val shownBmp = if (compareBeforeAfter) originalPreviewBmp else (gradedPreviewBmp ?: originalPreviewBmp)
                            if (shownBmp != null) {
                                Image(
                                    bitmap = shownBmp.asImageBitmap(),
                                    contentDescription = "معاينة LUT حقيقية",
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.fillMaxSize()
                                )
                            } else {
                                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                    Text("أضف مقطعًا أو مرجعًا لمعاينة ملفات .CUBE الحقيقية قبل وبعد", fontSize = 10.sp, color = CinemaMuted)
                                }
                            }
                            if (isRenderingLutPreview) {
                                CircularProgressIndicator(color = CinemaAccent, modifier = Modifier.size(22.dp).align(Alignment.Center))
                            }
                            Box(
                                modifier = Modifier.align(Alignment.BottomStart).padding(8.dp)
                                    .clip(RoundedCornerShape(99.dp)).background(Color(0xCC000000))
                                    .padding(horizontal = 10.dp, vertical = 3.dp)
                            ) {
                                Text(
                                    if (compareBeforeAfter) "قبل الفلتر (اضغط للتبديل)"
                                    else "بعد .CUBE: ${activePreviewLut?.name ?: settings.customLutName ?: settings.style.labelAr} (${(settings.lutStrength * 100).toInt()}%)",
                                    fontSize = 9.sp, color = CinemaAccentBright, fontWeight = FontWeight.Bold
                                )
                            }
                        }
                        LabeledSlider("شدة الفلتر (0–100%)", "${(settings.lutStrength * 100).toInt()}%", settings.lutStrength) { vm.setLutStrength(it) }

                        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            item { FilterChip(selected = selectedLutCat == null, onClick = { selectedLutCat = null }, label = { Text("الكل (${allLuts.size})", fontSize = 10.sp) }) }
                            items(LutCategory.entries) { cat ->
                                FilterChip(selected = selectedLutCat == cat, onClick = { selectedLutCat = cat }, label = { Text(cat.labelAr, fontSize = 10.sp) })
                            }
                        }

                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            filteredLuts.forEach { lut ->
                                val isFav = lut.id in favLutIds
                                val isActive = activePreviewLut?.id == lut.id || settings.customLutName == lut.name
                                Row(
                                    modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(11.dp))
                                        .background(if (isActive) CinemaAccentDim else CinemaSurfaceElev)
                                        .border(1.dp, if (isActive) CinemaAccent else CinemaBorder, RoundedCornerShape(11.dp))
                                        .clickable {
                                            activePreviewLut = lut
                                            vm.applyLibraryLut(lut)
                                        }
                                        .padding(horizontal = 10.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Box(modifier = Modifier.size(width = 38.dp, height = 26.dp).clip(RoundedCornerShape(6.dp)).background(Brush.horizontalGradient(lut.previewColors.map { Color(it) })))
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text("${lut.name} (${lut.format.ext.uppercase()})", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = CinemaText, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        Text("${lut.category.labelAr} • ${lut.license.licenseType}", fontSize = 9.sp, color = if (lut.license.commercialAllowed) CinemaSuccess else CinemaMuted, maxLines = 1)
                                    }
                                    IconButton(onClick = { vm.toggleFavoriteLut(lut.id) }, modifier = Modifier.size(28.dp)) {
                                        Icon(if (isFav) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder, contentDescription = null, tint = if (isFav) CinemaDanger else CinemaMuted, modifier = Modifier.size(16.dp))
                                    }
                                    if (lut.isImportedByUser) {
                                        IconButton(onClick = { vm.deleteUserLut(lut.id) }, modifier = Modifier.size(28.dp)) {
                                            Icon(Icons.Rounded.DeleteOutline, contentDescription = null, tint = CinemaDanger, modifier = Modifier.size(16.dp))
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                // My Custom LUT Generator
                item {
                    PanelCard(
                        title = "صناعة فلتر خاص (My Custom LUT — ملف .CUBE حقيقي)",
                        subtitle = "اكتب وصفك بالعربية وسينشئ التطبيق ملف 3D LUT قياسي قابل للتطبيق والتصدير"
                    ) {
                        OutlinedTextField(
                            value = customLutName, onValueChange = { customLutName = it },
                            placeholder = { Text("اسم الفلتر (مثال: Yemen Golden)", fontSize = 11.sp) },
                            singleLine = true, modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(10.dp)
                        )
                        OutlinedTextField(
                            value = customLutPrompt, onValueChange = { customLutPrompt = it },
                            placeholder = { Text("مثال: ألوان سينمائية دافئة، خضرة طبيعية، سماء زرقاء هادئة وظلال ناعمة وبشرة واقعية", fontSize = 11.sp) },
                            minLines = 2, modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(10.dp)
                        )
                        Button(
                            onClick = {
                                vm.generateAndSaveCustomLut(customLutName, customLutPrompt)
                                customLutName = ""; customLutPrompt = ""
                            },
                            modifier = Modifier.fillMaxWidth(),
                            colors = ButtonDefaults.buttonColors(containerColor = CinemaAccent, contentColor = Color(0xFF101216)),
                            shape = RoundedCornerShape(10.dp)
                        ) { Text("توليد وحفظ ملف .CUBE الآن", fontWeight = FontWeight.Bold, fontSize = 12.sp) }
                    }
                }

                // Official Legal LUT Sources Directory
                item {
                    PanelCard(
                        title = "مصادر LUT العالمية الرسمية (بدون كشط مواقع)",
                        subtitle = "نزّل الملفات المسموح بها رسميًا ثم استوردها مباشرةً من زر «استيراد» بالأعلى"
                    ) {
                        LutLibraryEngine.trustedSources.forEach { src ->
                            Row(
                                modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(CinemaSurfaceDeep).padding(9.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text("${src.name} • ${src.supportedFormats}", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = CinemaAccentBright)
                                    Text(src.descAr, fontSize = 9.sp, color = CinemaText, lineHeight = 13.sp)
                                    Text(src.licenseSummaryAr, fontSize = 9.sp, color = CinemaMuted)
                                }
                                TextButton(onClick = {
                                    runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(src.url))) }
                                }) { Text("فتح", fontSize = 11.sp, color = CinemaSuccess) }
                            }
                        }
                    }
                }
            }
        }
    }

    // ---- Modal 1: Reference Film Detail Page (Point 3, 4, 6, 7) ----
    activeDetailRef?.let { ref ->
        val linkedRules = brainRules.filter { it.sourceRefId == ref.id }
        Dialog(onDismissRequest = { detailRefId = null }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
            Column(
                modifier = Modifier.fillMaxWidth(0.94f).fillMaxHeight(0.88f)
                    .clip(RoundedCornerShape(20.dp)).background(CinemaSurface)
                    .border(1.dp, CinemaAccent.copy(alpha = 0.4f), RoundedCornerShape(20.dp))
                    .verticalScroll(rememberScrollState()).padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(ref.cleanTitleAr, fontSize = 15.sp, fontWeight = FontWeight.ExtraBold, color = CinemaText, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text("${ref.school.labelAr} • ${formatDurationMs(ref.durationMs)} • ${ref.width}×${ref.height} • ${ref.fps}fps", fontSize = 10.sp, color = CinemaAccentBright)
                    }
                    IconButton(onClick = { detailRefId = null }) { Icon(Icons.Rounded.Close, contentDescription = "إغلاق", tint = CinemaText) }
                }

                // Playable video player (or cover thumbnail if link)
                if (!ref.isExternalLink && ref.uriString.isNotBlank()) {
                    InlineVideoPlayer(uriString = ref.uriString, modifier = Modifier.fillMaxWidth().height(190.dp).clip(RoundedCornerShape(12.dp)))
                } else {
                    ref.thumbnailPath?.let { AsyncImage(model = File(it), contentDescription = ref.cleanTitleAr, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxWidth().height(160.dp).clip(RoundedCornerShape(12.dp))) }
                }

                // 6 Independent Analysis Stages
                Column(modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(CinemaSurfaceDeep).padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("مراحل التحليل الستة (محفوظة في SQLite)", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = CinemaAccentBright)
                    val stageList = if (ref.stages.isNotEmpty()) ref.stages else StudyStageId.entries.map { StudyStageProgress(it, if (ref.status == StudyStatus.COMPLETED) "done" else "pending", if (ref.status == StudyStatus.COMPLETED) 100 else 0) }
                    stageList.sortedBy { it.stage.order }.forEach { st ->
                        val color = when (st.status) { "done" -> CinemaSuccess; "running" -> CinemaAccentBright; "error" -> CinemaDanger; else -> CinemaMuted }
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text("${st.stage.order}. ${st.stage.labelAr}", fontSize = 10.sp, color = CinemaText, fontWeight = FontWeight.Bold)
                                Text("${st.progressPct}%", fontSize = 10.sp, color = color, fontWeight = FontWeight.Bold)
                            }
                            LinearProgressIndicator(progress = { (st.progressPct / 100f).coerceIn(0f, 1f) }, modifier = Modifier.fillMaxWidth().height(4.dp).clip(RoundedCornerShape(99.dp)), color = color)
                            if (st.detailAr.isNotBlank()) Text(st.detailAr, fontSize = 9.sp, color = CinemaMuted)
                        }
                    }
                }

                // 5-Pillar Study Report
                ref.profile?.let { p ->
                    Column(modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(CinemaSurfaceElev).padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text("تقرير البصمة السينمائية المستخلصة", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = CinemaSuccess)
                        Text("• المونتاج: متوسط اللقطة ${"%.1f".format(p.avgShotLengthSec)}ث • ${p.cutRatePerMin.toInt()} قطع/دقيقة • انتقال مفضّل: ${TransitionKind.fromId(p.preferredTransitionId).labelAr}", fontSize = 10.sp, color = CinemaText)
                        Text("• التصوير: ${p.dominantShotSizeAr} • حركة: ${p.cameraMotionStyleAr} • تكوين ${p.avgCompositionScore}/100", fontSize = 10.sp, color = CinemaText)
                        Text("• الألوان: ${CinematicStyle.fromId(p.recommendedStyleId).labelAr} • ${p.shadowToneAr} • ${p.highlightToneAr} • تشبع ${p.avgSaturation}%", fontSize = 10.sp, color = CinemaText)
                        Text("• الصوت: ${p.audioSummaryAr}", fontSize = 10.sp, color = CinemaText)
                        Text("• القصة: ${p.introStyleAr} → ${p.emotionalArcSummaryAr} → ${p.outroStyleAr}", fontSize = 10.sp, color = CinemaText)
                    }
                }

                // Linked Rules from this exact film
                Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    Text("القواعد المستخرجة من هذا الفيلم (${linkedRules.size})", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = CinemaAccentBright)
                    if (linkedRules.isEmpty()) Text("لا توجد قواعد محفوظة بعد.", fontSize = 10.sp, color = CinemaMuted)
                    linkedRules.forEach { r ->
                        Column(modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).background(CinemaSurfaceDeep).padding(8.dp)) {
                            Text("${r.categoryAr} (ثقة ${r.confidencePct}%)", fontSize = 9.sp, color = CinemaSuccess, fontWeight = FontWeight.Bold)
                            Text(r.ruleTextAr, fontSize = 10.sp, color = CinemaText, lineHeight = 14.sp)
                        }
                    }
                }

                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (ref.profile != null) {
                        Button(onClick = { vm.applyReferenceStyleToProject(ref); detailRefId = null }, modifier = Modifier.weight(1f), colors = ButtonDefaults.buttonColors(containerColor = CinemaAccent, contentColor = Color.Black), shape = RoundedCornerShape(10.dp)) {
                            Text("تطبيق الأسلوب", fontSize = 11.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                    OutlinedButton(onClick = { vm.reanalyzeReference(ref.id) }, shape = RoundedCornerShape(10.dp)) {
                        Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(3.dp))
                        Text("إعادة دراسة", fontSize = 10.sp)
                    }
                    OutlinedButton(onClick = { detailRefId = null; deleteRefConfirm = ref }, shape = RoundedCornerShape(10.dp)) {
                        Icon(Icons.Rounded.DeleteOutline, contentDescription = null, tint = CinemaDanger, modifier = Modifier.size(16.dp))
                    }
                }
            }
        }
    }

    // ---- Modal 2: Dedicated Cinema School Page (Point 10) ----
    detailSchool?.let { sch ->
        val schRefs = references.filter { it.school == sch }
        val schRules = brainRules.filter { it.school == sch }
        Dialog(onDismissRequest = { detailSchool = null }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
            Column(
                modifier = Modifier.fillMaxWidth(0.92f).fillMaxHeight(0.80f)
                    .clip(RoundedCornerShape(20.dp)).background(CinemaSurface)
                    .border(1.dp, CinemaAccent.copy(alpha = 0.4f), RoundedCornerShape(20.dp))
                    .verticalScroll(rememberScrollState()).padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(sch.labelAr, fontSize = 15.sp, fontWeight = FontWeight.ExtraBold, color = CinemaAccentBright)
                        Text(sch.descAr, fontSize = 10.sp, color = CinemaMuted)
                    }
                    IconButton(onClick = { detailSchool = null }) { Icon(Icons.Rounded.Close, contentDescription = "إغلاق", tint = CinemaText) }
                }
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    StatBox("${schRefs.count { it.status == StudyStatus.COMPLETED }}", "مراجع مدروسة", Modifier.weight(1f))
                    StatBox("${schRules.size}", "قواعد متعلَّمة", Modifier.weight(1f))
                }
                if (schRefs.isEmpty()) {
                    Text("لا توجد مراجع بعد في هذه المدرسة. أضف مرجعًا لتبدأ المدرسة بالتعلم!", fontSize = 11.sp, color = CinemaMuted)
                } else {
                    schRefs.forEach { ref ->
                        ReferenceFilmCard(
                            ref = ref,
                            rulesCount = brainRules.count { it.sourceRefId == ref.id },
                            onOpenDetail = { detailSchool = null; detailRefId = ref.id },
                            onApply = { vm.applyReferenceStyleToProject(ref); detailSchool = null },
                            onReanalyze = { vm.reanalyzeReference(ref.id) },
                            onToggleFav = { vm.toggleFavoriteReference(ref.id) },
                            onDelete = { deleteRefConfirm = ref }
                        )
                    }
                }
                if (schRules.isNotEmpty()) {
                    Text("الأساليب والقواعد المتعلَّمة من هذه المدرسة", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = CinemaSuccess)
                    schRules.take(8).forEach { r ->
                        Column(modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).background(CinemaSurfaceDeep).padding(8.dp)) {
                            Text("${r.categoryAr} • من ${r.sourceRefTitle}", fontSize = 9.sp, color = CinemaAccentBright, fontWeight = FontWeight.Bold)
                            Text(r.ruleTextAr, fontSize = 10.sp, color = CinemaText)
                        }
                    }
                }
                Button(onClick = { vm.applyAcademySchoolBest(sch); detailSchool = null }, modifier = Modifier.fillMaxWidth(), colors = ButtonDefaults.buttonColors(containerColor = CinemaAccent, contentColor = Color.Black), shape = RoundedCornerShape(10.dp)) {
                    Text("تطبيق أفضل أسلوب في ${sch.shortLabelAr}", fontWeight = FontWeight.Bold, fontSize = 11.sp)
                }
            }
        }
    }

    // ---- Modal 3: 3-Way Comparison (Ref 1 vs Ref 2 vs Mixed!) ----
    if (showCompareMixDialog && studiedRefs.size >= 2) {
        val r1 = studiedRefs.firstOrNull { it.id == styleMix.colorRefId } ?: studiedRefs[0]
        val r2 = studiedRefs.firstOrNull { it.id == styleMix.pacingRefId && it.id != r1.id }
            ?: studiedRefs.firstOrNull { it.id != r1.id } ?: studiedRefs[1]
        val p1 = r1.profile!!
        val p2 = r2.profile!!
        Dialog(onDismissRequest = { showCompareMixDialog = false }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
            Column(
                modifier = Modifier.fillMaxWidth(0.94f).clip(RoundedCornerShape(20.dp)).background(CinemaSurface)
                    .border(1.dp, CinemaAccent.copy(alpha = 0.5f), RoundedCornerShape(20.dp)).padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text("مقارنة: المرجع 1 vs المرجع 2 vs المدمج", fontSize = 13.sp, fontWeight = FontWeight.ExtraBold, color = CinemaAccentBright)
                    IconButton(onClick = { showCompareMixDialog = false }) { Icon(Icons.Rounded.Close, contentDescription = "إغلاق", tint = CinemaText) }
                }
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    CompareColumnCard(
                        title = "مرجع 1", subtitle = r1.cleanTitleAr,
                        lines = listOf(
                            "المدرسة: ${r1.school.shortLabelAr}",
                            "اللون: ${CinematicStyle.fromId(p1.recommendedStyleId).labelAr}",
                            "القص: ${"%.1f".format(p1.avgShotLengthSec)}ث",
                            "BPM: ${p1.estimatedBpm}",
                            "زوم: ${(p1.zoomTendency * 100).toInt()}%"
                        ),
                        borderColor = CinemaBorder, modifier = Modifier.weight(1f)
                    )
                    CompareColumnCard(
                        title = "مرجع 2", subtitle = r2.cleanTitleAr,
                        lines = listOf(
                            "المدرسة: ${r2.school.shortLabelAr}",
                            "اللون: ${CinematicStyle.fromId(p2.recommendedStyleId).labelAr}",
                            "القص: ${"%.1f".format(p2.avgShotLengthSec)}ث",
                            "BPM: ${p2.estimatedBpm}",
                            "زوم: ${(p2.zoomTendency * 100).toInt()}%"
                        ),
                        borderColor = CinemaBorder, modifier = Modifier.weight(1f)
                    )
                    CompareColumnCard(
                        title = "المدمج الجديد", subtitle = if (aiOptimizeMix) "محسّن بالذكاء" else "مباشر",
                        lines = listOf(
                            "اللون: ${mixPreview?.style?.labelAr ?: "تلقائي"}",
                            "الإيقاع: ${mixPreview?.pacing?.labelAr ?: "متوازن"}",
                            "انتقال: ${mixPreview?.transitionIntensity?.labelAr ?: "تلقائي"}",
                            "الموسيقى: ${mixPreview?.musicTrack?.labelAr ?: "تلقائي"}",
                            "زوم: ${((mixPreview?.zoomIntensity ?: 0.3f) * 100).toInt()}%"
                        ),
                        borderColor = CinemaAccent, modifier = Modifier.weight(1f)
                    )
                }
                Button(onClick = { vm.applyMixedStyles(aiOptimizeMix); showCompareMixDialog = false }, modifier = Modifier.fillMaxWidth(), colors = ButtonDefaults.buttonColors(containerColor = CinemaAccent, contentColor = Color.Black), shape = RoundedCornerShape(10.dp)) {
                    Text("اعتماد الأسلوب المدمج الجديد", fontWeight = FontWeight.Bold, fontSize = 11.sp)
                }
            }
        }
    }

    // ---- Modal 4: Save Cinematic Preset ----
    if (showSavePresetDialog) {
        AlertDialog(
            onDismissRequest = { showSavePresetDialog = false },
            containerColor = CinemaSurfaceElev,
            title = { Text("حفظ كـ Cinematic Preset", color = CinemaText, fontSize = 15.sp, fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = presetNameDraft, onValueChange = { presetNameDraft = it }, label = { Text("اسم القالب (مثال: بصمتي للأعراس)", fontSize = 11.sp) }, singleLine = true)
                    OutlinedTextField(value = presetDescDraft, onValueChange = { presetDescDraft = it }, label = { Text("وصف مختصر (اختياري)", fontSize = 11.sp) }, maxLines = 2)
                }
            },
            confirmButton = {
                Button(onClick = {
                    vm.saveMixAsPreset(presetNameDraft, presetDescDraft)
                    presetNameDraft = ""; presetDescDraft = ""; showSavePresetDialog = false
                }, colors = ButtonDefaults.buttonColors(containerColor = CinemaAccent, contentColor = Color.Black)) {
                    Text("حفظ في SQLite")
                }
            },
            dismissButton = { TextButton(onClick = { showSavePresetDialog = false }) { Text("إلغاء", color = CinemaMuted) } }
        )
    }

    // ---- Modal 5: Confirm Isolated Reference Delete ----
    deleteRefConfirm?.let { target ->
        AlertDialog(
            onDismissRequest = { deleteRefConfirm = null },
            containerColor = CinemaSurfaceElev,
            title = { Text("حذف المرجع نهائيًا؟", color = CinemaText, fontSize = 15.sp, fontWeight = FontWeight.Bold) },
            text = { Text("سيتم حذف «${target.cleanTitleAr}» وقواعده المرتبطة فقط دون التأثير على أي مرجع آخر.", color = CinemaMuted, fontSize = 11.sp) },
            confirmButton = {
                Button(onClick = { vm.deleteReference(target.id); deleteRefConfirm = null }, colors = ButtonDefaults.buttonColors(containerColor = CinemaDanger, contentColor = Color.White)) {
                    Text("حذف")
                }
            },
            dismissButton = { TextButton(onClick = { deleteRefConfirm = null }) { Text("إلغاء", color = CinemaMuted) } }
        )
    }

    // Add Reference Metadata Dialog (uses crisp shortLabelAr!)
    pendingRefUri?.let { uri ->
        AlertDialog(
            onDismissRequest = { pendingRefUri = null },
            containerColor = CinemaSurfaceElev,
            title = { Text("إضافة فيلم مرجعي للمدرسة", color = CinemaText, fontSize = 15.sp, fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = refTitleDraft, onValueChange = { refTitleDraft = it }, label = { Text("اسم الفيلم المرجعي (واضح بدون mp4)", fontSize = 11.sp) }, singleLine = true)
                    OutlinedTextField(value = refNotesDraft, onValueChange = { refNotesDraft = it }, label = { Text("ما الذي أعجبك فيه؟ (الألوان / القص / القصة)", fontSize = 11.sp) }, maxLines = 2)
                    ChipGroupRow("المدرسة السينمائية", CinemaSchool.entries, refSchoolDraft, { it.shortLabelAr }, { refSchoolDraft = it })
                }
            },
            confirmButton = {
                Button(onClick = {
                    vm.addReferenceFilm(uri, refSchoolDraft, refTitleDraft, refDescDraft, refNotesDraft)
                    pendingRefUri = null; refTitleDraft = ""; refDescDraft = ""; refNotesDraft = ""
                }, colors = ButtonDefaults.buttonColors(containerColor = CinemaAccent, contentColor = Color.Black)) {
                    Text("إضافة ودراسة")
                }
            },
            dismissButton = { TextButton(onClick = { pendingRefUri = null }) { Text("إلغاء", color = CinemaMuted) } }
        )
    }

    // Import LUT License Metadata Dialog
    pendingLutUri?.let { uri ->
        AlertDialog(
            onDismissRequest = { pendingLutUri = null },
            containerColor = CinemaSurfaceElev,
            title = { Text("بيانات ترخيص الفلتر المستورد", color = CinemaText, fontSize = 15.sp, fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    ChipGroupRow("التصنيف", LutCategory.entries, lutCatDraft, { it.labelAr }, { lutCatDraft = it })
                    OutlinedTextField(value = lutSourceDraft, onValueChange = { lutSourceDraft = it }, label = { Text("المصدر (مثال: RocketStock / IWLTBAP)", fontSize = 11.sp) }, singleLine = true)
                    OutlinedTextField(value = lutLicenseDraft, onValueChange = { lutLicenseDraft = it }, label = { Text("نوع الترخيص", fontSize = 11.sp) }, singleLine = true)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(checked = lutCommDraft, onCheckedChange = { lutCommDraft = it })
                        Text("يسمح بالاستخدام التجاري", fontSize = 11.sp, color = CinemaText)
                    }
                }
            },
            confirmButton = {
                Button(onClick = {
                    vm.importGlobalLutFile(uri, lutCatDraft, lutSourceDraft, lutLicenseDraft, lutCommDraft)
                    pendingLutUri = null; lutSourceDraft = ""; lutLicenseDraft = ""; lutCommDraft = false
                }, colors = ButtonDefaults.buttonColors(containerColor = CinemaAccent, contentColor = Color.Black)) {
                    Text("استيراد وحفظ")
                }
            },
            dismissButton = { TextButton(onClick = { pendingLutUri = null }) { Text("إلغاء", color = CinemaMuted) } }
        )
    }
}

@Composable
private fun ReferenceFilmCard(
    ref: ReferenceFilmItem,
    rulesCount: Int,
    onOpenDetail: () -> Unit,
    onApply: () -> Unit,
    onReanalyze: () -> Unit,
    onToggleFav: () -> Unit,
    onDelete: () -> Unit
) {
    Column(
        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(CinemaSurfaceElev)
            .border(1.dp, CinemaBorder, RoundedCornerShape(12.dp))
            .clickable(onClick = onOpenDetail)
            .padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(9.dp)) {
            Box(modifier = Modifier.size(width = 64.dp, height = 46.dp).clip(RoundedCornerShape(7.dp)).background(Color.Black)) {
                ref.thumbnailPath?.let { AsyncImage(model = File(it), contentDescription = ref.cleanTitleAr, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize()) }
                Box(modifier = Modifier.align(Alignment.Center).size(20.dp).clip(CircleShape).background(Color(0x99000000)), contentAlignment = Alignment.Center) {
                    Icon(Icons.Rounded.PlayArrow, contentDescription = null, tint = CinemaAccentBright, modifier = Modifier.size(14.dp))
                }
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(ref.cleanTitleAr, fontSize = 12.sp, fontWeight = FontWeight.Bold, color = CinemaText, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text("${ref.school.shortLabelAr} • ${formatDurationMs(ref.durationMs)} • ${ref.status.labelAr}${if (rulesCount > 0) " • $rulesCount قواعد" else ""}", fontSize = 9.sp, color = CinemaAccentBright)
                ref.profile?.let { Text(it.reportSummaryAr, fontSize = 9.sp, color = CinemaMuted, maxLines = 2, lineHeight = 13.sp) }
                ref.similarToRefTitle?.let { Text("متشابه مع: $it", fontSize = 9.sp, color = CinemaWarning) }
                ref.errorMsg?.let { Text(it, fontSize = 9.sp, color = CinemaDanger) }
            }
        }
        if (ref.status == StudyStatus.STUDYING) {
            LinearProgressIndicator(progress = { (ref.progressPct / 100f).coerceIn(0f, 1f) }, modifier = Modifier.fillMaxWidth().height(5.dp).clip(RoundedCornerShape(99.dp)), color = CinemaAccent)
        }
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                TextButton(onClick = onOpenDetail, contentPadding = PaddingValues(horizontal = 6.dp, vertical = 2.dp)) {
                    Text("التفاصيل", fontSize = 10.sp, color = CinemaAccentBright, fontWeight = FontWeight.Bold)
                }
                if (ref.profile != null) {
                    TextButton(onClick = onApply, contentPadding = PaddingValues(horizontal = 6.dp, vertical = 2.dp)) {
                        Text("استخدام", fontSize = 10.sp, color = CinemaSuccess, fontWeight = FontWeight.Bold)
                    }
                }
            }
            Row {
                IconButton(onClick = onToggleFav, modifier = Modifier.size(28.dp)) {
                    Icon(if (ref.isFavorite) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder, contentDescription = null, tint = if (ref.isFavorite) CinemaDanger else CinemaMuted, modifier = Modifier.size(16.dp))
                }
                IconButton(onClick = onReanalyze, modifier = Modifier.size(28.dp)) {
                    Icon(Icons.Rounded.Refresh, contentDescription = "إعادة دراسة", tint = CinemaText, modifier = Modifier.size(16.dp))
                }
                IconButton(onClick = onDelete, modifier = Modifier.size(28.dp)) {
                    Icon(Icons.Rounded.DeleteOutline, contentDescription = "حذف", tint = CinemaDanger, modifier = Modifier.size(16.dp))
                }
            }
        }
    }
}

@Composable
private fun MixSlotCard(
    title: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    studiedRefs: List<ReferenceFilmItem>,
    selectedId: String?,
    weight: Float,
    onPick: (String?) -> Unit,
    onWeight: (Float) -> Unit
) {
    val selectedRef = studiedRefs.firstOrNull { it.id == selectedId }
    Column(
        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(CinemaSurfaceElev)
            .border(1.dp, if (selectedRef != null) CinemaAccent.copy(alpha = 0.5f) else CinemaBorder, RoundedCornerShape(12.dp))
            .padding(9.dp),
        verticalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Icon(icon, contentDescription = null, tint = CinemaAccentBright, modifier = Modifier.size(16.dp))
                Text(title, fontSize = 11.sp, fontWeight = FontWeight.Bold, color = CinemaText)
            }
            Text(
                if (selectedRef != null) "${(weight * 100).toInt()}%" else "تلقائي",
                fontSize = 10.sp, color = if (selectedRef != null) CinemaAccentBright else CinemaMuted, fontWeight = FontWeight.Bold
            )
        }
        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            item {
                FilterChip(
                    selected = selectedId == null,
                    onClick = { onPick(null) },
                    label = { Text("تلقائي", fontSize = 9.sp, maxLines = 1) }
                )
            }
            items(studiedRefs) { ref ->
                val isSel = selectedId == ref.id
                Row(
                    modifier = Modifier.clip(RoundedCornerShape(10.dp))
                        .background(if (isSel) CinemaAccentDim else CinemaSurfaceDeep)
                        .border(1.dp, if (isSel) CinemaAccent else CinemaBorder, RoundedCornerShape(10.dp))
                        .clickable { onPick(ref.id) }
                        .padding(horizontal = 6.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Box(modifier = Modifier.size(width = 28.dp, height = 22.dp).clip(RoundedCornerShape(4.dp)).background(Color.Black)) {
                        ref.thumbnailPath?.let { AsyncImage(model = File(it), contentDescription = ref.cleanTitleAr, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize()) }
                    }
                    Column {
                        Text(ref.cleanTitleAr.take(16), fontSize = 9.sp, fontWeight = FontWeight.Bold, color = if (isSel) CinemaAccentBright else CinemaText, maxLines = 1)
                        Text(ref.school.shortLabelAr, fontSize = 8.sp, color = CinemaMuted, maxLines = 1)
                    }
                }
            }
        }
        if (selectedRef != null) {
            Slider(
                value = weight.coerceIn(0f, 1f),
                onValueChange = onWeight,
                valueRange = 0f..1f,
                colors = SliderDefaults.colors(thumbColor = CinemaAccent, activeTrackColor = CinemaAccent)
            )
        }
    }
}

@Composable
private fun CompareColumnCard(
    title: String,
    subtitle: String,
    lines: List<String>,
    borderColor: Color,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier.clip(RoundedCornerShape(12.dp)).background(CinemaSurfaceDeep)
            .border(1.dp, borderColor, RoundedCornerShape(12.dp)).padding(8.dp),
        verticalArrangement = Arrangement.spacedBy(3.dp)
    ) {
        Text(title, fontSize = 10.sp, fontWeight = FontWeight.ExtraBold, color = if (borderColor == CinemaAccent) CinemaAccentBright else CinemaText)
        Text(subtitle, fontSize = 9.sp, color = CinemaMuted, maxLines = 1, overflow = TextOverflow.Ellipsis)
        HorizontalDivider(color = CinemaBorder, modifier = Modifier.padding(vertical = 2.dp))
        lines.forEach { Text(it, fontSize = 8.5.sp, color = CinemaText, lineHeight = 12.sp) }
    }
}
