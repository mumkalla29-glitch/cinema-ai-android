package com.cinemaai.app.ui.components

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.cinemaai.app.engine.LutLibraryEngine
import com.cinemaai.app.model.*
import com.cinemaai.app.ui.MainViewModel
import com.cinemaai.app.ui.theme.*
import java.io.File

@Composable
fun AcademyAndLutTab(
    vm: MainViewModel,
    settings: ProjectSettings,
    clips: List<ClipItem>,
    references: List<ReferenceFilmItem>,
    brainStats: DirectorsBrainStats,
    styleMix: StyleMixConfig,
    isStudyingQueue: Boolean,
    userLuts: List<LutLibraryItem>,
    favLutIds: Set<String>
) {
    val context = LocalContext.current
    var sectionMode by remember { mutableStateOf("academy") } // "academy" | "luts"
    var selectedSchoolFilter by remember { mutableStateOf<CinemaSchool?>(null) }
    var selectedLutCat by remember { mutableStateOf<LutCategory?>(null) }
    var compareBeforeAfter by remember { mutableStateOf(false) }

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

    val pickRefVideoLauncher = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) pendingRefUri = uri
    }
    val pickLutFileLauncher = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) pendingLutUri = uri
    }

    val allLuts = remember(userLuts) { userLuts + LutLibraryEngine.builtInCatalog() }
    val filteredRefs = remember(references, selectedSchoolFilter) {
        if (selectedSchoolFilter == null) references else references.filter { it.school == selectedSchoolFilter }
    }
    val filteredLuts = remember(allLuts, selectedLutCat) {
        if (selectedLutCat == null) allLuts else allLuts.filter { it.category == selectedLutCat }
    }
    val studiedRefs = remember(references) { references.filter { it.status == StudyStatus.COMPLETED && it.profile != null } }

    LazyColumn(
        modifier = Modifier.fillMaxSize().padding(horizontal = 14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        contentPadding = PaddingValues(top = 6.dp, bottom = 26.dp)
    ) {
        // Mode Switcher: AI FILM ACADEMY vs GLOBAL LUT LIBRARY
        item {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(
                    selected = sectionMode == "academy",
                    onClick = { sectionMode = "academy" },
                    label = { Text("AI Film Academy", fontSize = 11.sp, fontWeight = FontWeight.Bold) },
                    modifier = Modifier.weight(1f),
                    colors = FilterChipDefaults.filterChipColors(selectedContainerColor = CinemaAccentDim, selectedLabelColor = CinemaAccentBright)
                )
                FilterChip(
                    selected = sectionMode == "luts",
                    onClick = { sectionMode = "luts" },
                    label = { Text("Global LUT Library", fontSize = 11.sp, fontWeight = FontWeight.Bold) },
                    modifier = Modifier.weight(1f),
                    colors = FilterChipDefaults.filterChipColors(selectedContainerColor = CinemaAccentDim, selectedLabelColor = CinemaAccentBright)
                )
            }
        }

        // CINEMATIC KNOWLEDGE CENTER & MY DIRECTOR'S BRAIN (100% REAL counters — matches user screenshot!)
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
                            Text("ذاكرة فعلية", fontSize = 9.sp, color = CinemaSuccess, fontWeight = FontWeight.Bold)
                        }
                    }
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        StatBox("${brainStats.studiedFilmsCount}", "فيلم مدروس", Modifier.weight(1f))
                        StatBox("${brainStats.editingStylesCount}", "أساليب مونتاج", Modifier.weight(1f))
                        StatBox("${brainStats.colorFingerprintsCount}", "بصمات ألوان", Modifier.weight(1f))
                        StatBox("${brainStats.importedLutsCount}", "فلاتر LUT", Modifier.weight(1f))
                    }
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        StatBox("${brainStats.transitionRulesCount}", "قواعد انتقال", Modifier.weight(1f))
                        StatBox("${brainStats.storyPatternsCount}", "أنماط قصة", Modifier.weight(1f))
                        StatBox("${brainStats.schoolsWithRefsCount}/10", "مدارس نشطة", Modifier.weight(1f))
                    }
                    brainStats.recentRules.firstOrNull()?.let { latest ->
                        Column(
                            modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(CinemaSurfaceDeep).padding(10.dp),
                            verticalArrangement = Arrangement.spacedBy(3.dp)
                        ) {
                            Text("أحدث قاعدة مستخلصة • ${latest.school.labelAr}", fontSize = 10.sp, color = CinemaAccentBright, fontWeight = FontWeight.Bold)
                            Text(latest.ruleTextAr, fontSize = 11.sp, color = CinemaText, lineHeight = 16.sp)
                        }
                    } ?: Text(
                        "أضف فيديوهات مرجعية في المدرسة لتبدأ ذاكرة المخرج بتخزين القواعد الفعلية المستخلصة (لا توجد بيانات وهمية).",
                        fontSize = 10.sp, color = CinemaMuted, lineHeight = 15.sp
                    )
                }
            }
        }

        if (sectionMode == "academy") {
            // Study Queue Actions
            item {
                PanelCard(
                    title = "مساحة الأفلام المرجعية (${references.size}/60)",
                    subtitle = "أضف مراجع ليتعلم المخرج منها أسلوب القص والألوان والموسيقى دون نسخ المحتوى",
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

                    // 10 Cinema Schools Filter Row
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        item {
                            FilterChip(selected = selectedSchoolFilter == null, onClick = { selectedSchoolFilter = null }, label = { Text("الكل", fontSize = 10.sp) })
                        }
                        items(CinemaSchool.entries) { sch ->
                            FilterChip(
                                selected = selectedSchoolFilter == sch,
                                onClick = { selectedSchoolFilter = sch },
                                label = { Text(sch.labelAr.removeSuffix(" School"), fontSize = 10.sp) }
                            )
                        }
                    }

                    selectedSchoolFilter?.let { sch ->
                        OutlinedButton(onClick = { vm.applyAcademySchoolBest(sch) }, modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(10.dp)) {
                            Text("تطبيق أفضل أسلوب مدروس من ${sch.labelAr}", fontSize = 11.sp, color = CinemaAccentBright)
                        }
                    }

                    if (filteredRefs.isEmpty()) {
                        Text("لا توجد أفلام مرجعية في هذا القسم بعد.", fontSize = 11.sp, color = CinemaMuted)
                    } else {
                        filteredRefs.forEach { ref ->
                            ReferenceFilmCard(
                                ref = ref,
                                onApply = { vm.applyReferenceStyleToProject(ref) },
                                onReanalyze = { vm.reanalyzeReference(ref.id) },
                                onToggleFav = { vm.toggleFavoriteReference(ref.id) },
                                onDelete = { vm.deleteReference(ref.id) }
                            )
                        }
                    }
                }
            }

            // Mix Cinematic Styles (Section 6)
            if (studiedRefs.size >= 2) {
                item {
                    PanelCard(
                        title = "دمج الأساليب (Mix Cinematic Styles)",
                        subtitle = "خذ الألوان من مرجع، والانتقالات من ثانٍ، والإيقاع من ثالث، والقصة من رابع"
                    ) {
                        val refNames = studiedRefs.map { it.id to it.displayTitle }
                        MixPickerRow("الألوان من:", refNames, styleMix.colorRefId) { vm.updateStyleMix(styleMix.copy(colorRefId = it)) }
                        MixPickerRow("الانتقالات من:", refNames, styleMix.transitionRefId) { vm.updateStyleMix(styleMix.copy(transitionRefId = it)) }
                        MixPickerRow("السرعة والإيقاع:", refNames, styleMix.pacingRefId) { vm.updateStyleMix(styleMix.copy(pacingRefId = it)) }
                        MixPickerRow("بناء القصة:", refNames, styleMix.storyRefId) { vm.updateStyleMix(styleMix.copy(storyRefId = it)) }
                        Button(
                            onClick = { vm.applyMixedStyles() },
                            modifier = Modifier.fillMaxWidth(),
                            colors = ButtonDefaults.buttonColors(containerColor = CinemaAccent, contentColor = Color(0xFF101216)),
                            shape = RoundedCornerShape(10.dp)
                        ) { Text("تطبيق الدمج السينمائي الآن", fontWeight = FontWeight.Bold, fontSize = 12.sp) }
                    }
                }
            }
        } else {
            // ================= GLOBAL CINEMATIC LUT LIBRARY =================
            item {
                PanelCard(
                    title = "مكتبة الفلاتر العالمية (.CUBE / .3DL)",
                    subtitle = "تضم ${allLuts.size} فلترًا مصنّفًا — استيراد قانوني كامل مع حفظ بيانات الترخيص",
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
                    // Before / After Preview on user's first clip
                    clips.firstOrNull()?.thumbnailPath?.let { p ->
                        Box(
                            modifier = Modifier.fillMaxWidth().height(110.dp).clip(RoundedCornerShape(12.dp)).background(Color.Black)
                                .clickable { compareBeforeAfter = !compareBeforeAfter }
                        ) {
                            AsyncImage(model = File(p), contentDescription = "معاينة LUT", contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                            if (!compareBeforeAfter) {
                                Box(modifier = Modifier.fillMaxSize().background(Brush.horizontalGradient(settings.style.gradientColors.map { Color(it).copy(alpha = 0.35f * settings.lutStrength) })))
                            }
                            Box(modifier = Modifier.align(Alignment.BottomStart).padding(8.dp).clip(RoundedCornerShape(99.dp)).background(Color(0xBB000000)).padding(horizontal = 10.dp, vertical = 3.dp)) {
                                Text(if (compareBeforeAfter) "قبل الفلتر" else "بعد: ${settings.customLutName ?: settings.style.labelAr} (${(settings.lutStrength * 100).toInt()}%)", fontSize = 10.sp, color = CinemaAccentBright, fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                    LabeledSlider("شدة الفلتر (0–100%)", "${(settings.lutStrength * 100).toInt()}%", settings.lutStrength) { vm.setLutStrength(it) }

                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        item { FilterChip(selected = selectedLutCat == null, onClick = { selectedLutCat = null }, label = { Text("الكل", fontSize = 10.sp) }) }
                        items(LutCategory.entries) { cat ->
                            FilterChip(selected = selectedLutCat == cat, onClick = { selectedLutCat = cat }, label = { Text(cat.labelAr, fontSize = 10.sp) })
                        }
                    }

                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        filteredLuts.take(18).forEach { lut ->
                            val isFav = lut.id in favLutIds
                            Row(
                                modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(11.dp)).background(CinemaSurfaceElev)
                                    .border(1.dp, CinemaBorder, RoundedCornerShape(11.dp)).clickable { vm.applyLibraryLut(lut) }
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

            // Section 14: My Custom LUT Generator (creates REAL .cube 17x17x17 file!)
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

            // Section 8 & 11: Official Legal LUT Sources Directory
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

    // Add Reference Metadata Dialog
    pendingRefUri?.let { uri ->
        AlertDialog(
            onDismissRequest = { pendingRefUri = null },
            containerColor = CinemaSurfaceElev,
            title = { Text("إضافة فيلم مرجعي للمدرسة", color = CinemaText, fontSize = 15.sp, fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = refTitleDraft, onValueChange = { refTitleDraft = it }, label = { Text("اسم المرجع", fontSize = 11.sp) }, singleLine = true)
                    OutlinedTextField(value = refNotesDraft, onValueChange = { refNotesDraft = it }, label = { Text("ما الذي أعجبك فيه؟ (الألوان / القص / القصة)", fontSize = 11.sp) }, maxLines = 2)
                    ChipGroupRow("المدرسة السينمائية", CinemaSchool.entries, refSchoolDraft, { it.labelAr.removeSuffix(" School") }, { refSchoolDraft = it })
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
    onApply: () -> Unit,
    onReanalyze: () -> Unit,
    onToggleFav: () -> Unit,
    onDelete: () -> Unit
) {
    Column(
        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(CinemaSurfaceElev)
            .border(1.dp, CinemaBorder, RoundedCornerShape(12.dp)).padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(9.dp)) {
            Box(modifier = Modifier.size(width = 64.dp, height = 46.dp).clip(RoundedCornerShape(7.dp)).background(Color.Black)) {
                ref.thumbnailPath?.let { AsyncImage(model = File(it), contentDescription = ref.displayTitle, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize()) }
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(ref.displayTitle, fontSize = 12.sp, fontWeight = FontWeight.Bold, color = CinemaText, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text("${ref.school.labelAr.removeSuffix(" School")} • ${formatDurationMs(ref.durationMs)} • ${ref.status.labelAr}", fontSize = 9.sp, color = CinemaAccentBright)
                ref.profile?.let { Text(it.reportSummaryAr, fontSize = 9.sp, color = CinemaMuted, maxLines = 2, lineHeight = 13.sp) }
                ref.similarToRefTitle?.let { Text("متشابه مع: $it", fontSize = 9.sp, color = CinemaWarning) }
                ref.errorMsg?.let { Text(it, fontSize = 9.sp, color = CinemaDanger) }
            }
        }
        if (ref.status == StudyStatus.STUDYING) {
            LinearProgressIndicator(progress = { (ref.progressPct / 100f).coerceIn(0f, 1f) }, modifier = Modifier.fillMaxWidth().height(5.dp).clip(RoundedCornerShape(99.dp)), color = CinemaAccent)
        }
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            if (ref.profile != null) {
                TextButton(onClick = onApply, contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)) {
                    Text("استخدام الأسلوب", fontSize = 11.sp, color = CinemaSuccess, fontWeight = FontWeight.Bold)
                }
            } else Spacer(Modifier.width(1.dp))
            Row {
                IconButton(onClick = onToggleFav, modifier = Modifier.size(30.dp)) {
                    Icon(if (ref.isFavorite) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder, contentDescription = null, tint = if (ref.isFavorite) CinemaDanger else CinemaMuted, modifier = Modifier.size(16.dp))
                }
                IconButton(onClick = onReanalyze, modifier = Modifier.size(30.dp)) {
                    Icon(Icons.Rounded.Refresh, contentDescription = "إعادة دراسة", tint = CinemaText, modifier = Modifier.size(16.dp))
                }
                IconButton(onClick = onDelete, modifier = Modifier.size(30.dp)) {
                    Icon(Icons.Rounded.DeleteOutline, contentDescription = "حذف", tint = CinemaDanger, modifier = Modifier.size(16.dp))
                }
            }
        }
    }
}

@Composable
private fun MixPickerRow(label: String, options: List<Pair<String, String>>, selectedId: String?, onPick: (String?) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(label, fontSize = 10.sp, color = CinemaMuted)
        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            item { FilterChip(selected = selectedId == null, onClick = { onPick(null) }, label = { Text("تلقائي", fontSize = 9.sp) }) }
            items(options) { (id, name) ->
                FilterChip(selected = selectedId == id, onClick = { onPick(id) }, label = { Text(name.take(14), fontSize = 9.sp) })
            }
        }
    }
}
