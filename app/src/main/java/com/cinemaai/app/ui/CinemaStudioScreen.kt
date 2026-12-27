package com.cinemaai.app.ui

import android.content.Intent
import android.net.Uri
import android.widget.Toast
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
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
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
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.media3.common.MediaItem
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import coil.compose.AsyncImage
import com.cinemaai.app.model.*
import com.cinemaai.app.ui.theme.*
import java.io.File

@Composable
fun CinemaStudioScreen(vm: MainViewModel) {
    val context = LocalContext.current
    val clips by vm.clips.collectAsState()
    val settings by vm.settings.collectAsState()
    val hasGeminiKey by vm.hasSavedGeminiKey.collectAsState()
    val pipelineState by vm.pipelineState.collectAsState()
    val lastPlanJson by vm.lastPlanJson.collectAsState()
    val toastMsg by vm.toastMessage.collectAsState()

    var previewUri by remember { mutableStateOf<Pair<String, String>?>(null) }
    var deleteCandidate by remember { mutableStateOf<ClipItem?>(null) }
    var replaceClipId by remember { mutableStateOf<String?>(null) }
    var keyDraft by remember { mutableStateOf("") }
    var showJsonPlan by remember { mutableStateOf(false) }

    LaunchedEffect(toastMsg) {
        toastMsg?.let {
            Toast.makeText(context, it, Toast.LENGTH_SHORT).show()
            vm.clearToast()
        }
    }

    val pickVideosLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickMultipleVisualMedia(30)
    ) { uris ->
        if (uris.isNotEmpty()) vm.addVideoUris(uris)
    }

    val replaceVideoLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        val id = replaceClipId
        if (uri != null && id != null) vm.replaceClip(id, uri)
        replaceClipId = null
    }

    val pickMusicLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetContent()
    ) { uri ->
        if (uri != null) vm.selectMusicUri(uri)
    }

    val totalRawMs = clips.sumOf { it.durationMs }

    Scaffold(
        containerColor = CinemaBg,
        topBar = {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(CinemaBg)
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Box(
                        modifier = Modifier
                            .size(40.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(CinemaSurfaceElev)
                            .border(1.dp, CinemaAccent.copy(alpha = 0.45f), RoundedCornerShape(10.dp)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(Icons.Rounded.MovieFilter, contentDescription = null, tint = CinemaAccent)
                    }
                    Column {
                        Text("CINEMA AI", fontWeight = FontWeight.ExtraBold, fontSize = 17.sp, color = CinemaText, letterSpacing = 1.sp)
                        Text("المونتير السينمائي v2.0 • إخراج محلي", fontSize = 11.sp, color = CinemaAccent)
                    }
                }
                TextButton(onClick = { vm.newProject() }) {
                    Text("مشروع جديد", color = CinemaMuted, fontSize = 13.sp)
                }
            }
        },
        bottomBar = {
            Surface(
                color = Color(0xEE0E1117),
                border = BorderStroke(1.dp, CinemaBorderStrong)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 12.dp)
                        .navigationBarsPadding(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            if (clips.isEmpty()) "اختر فيديو واحدًا على الأقل" else "${clips.size} مقطع جاهز بالترتيب المحدد",
                            color = CinemaText,
                            fontWeight = FontWeight.Bold,
                            fontSize = 13.sp
                        )
                        Text(
                            "طابع: ${settings.style.labelAr} • ${settings.quality.id}",
                            color = CinemaMuted,
                            fontSize = 11.sp
                        )
                    }
                    Button(
                        onClick = { vm.createVideo(false) },
                        enabled = clips.isNotEmpty() && pipelineState !is PipelineState.Running,
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = CinemaAccent,
                            contentColor = Color(0xFF111317),
                            disabledContainerColor = CinemaAccent.copy(alpha = 0.35f)
                        ),
                        contentPadding = PaddingValues(horizontal = 22.dp, vertical = 12.dp)
                    ) {
                        Text("اصنع الفيديو", fontWeight = FontWeight.ExtraBold, fontSize = 15.sp)
                    }
                }
            }
        }
    ) { padding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(horizontal = 14.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
            contentPadding = PaddingValues(top = 6.dp, bottom = 28.dp)
        ) {
            // Summary Strip
            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = CinemaSurface),
                    border = BorderStroke(1.dp, CinemaBorder),
                    shape = RoundedCornerShape(18.dp)
                ) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text(
                            "مونتاج سينمائي حقيقي مباشرةً من ذاكرة هاتفك",
                            fontWeight = FontWeight.Bold,
                            fontSize = 15.sp,
                            color = CinemaText
                        )
                        Text(
                            "لا رفع عبر الإنترنت ولا استهلاك باقة — يدعم 20 إلى 30 فيديو بمعالجة سريعة على معالج الهاتف مع حفظ النتيجة في المعرض.",
                            fontSize = 12.sp,
                            color = CinemaMuted,
                            lineHeight = 19.sp
                        )
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            StatBox("${clips.size} / 30", "مقطع", Modifier.weight(1f))
                            StatBox(formatDurationMs(totalRawMs), "المدة الخام", Modifier.weight(1f))
                            StatBox(if (settings.allowGeminiAnalysis && hasGeminiKey) "Gemini" else "محلي", "التحليل", Modifier.weight(1f))
                        }
                    }
                }
            }

            // Section 1: Local Video Selection & Ordering
            item {
                PanelCard(
                    title = "1. اختيار الفيديوهات وترتيبها",
                    subtitle = "اختر من معرض الهاتف مباشرةً واستخدم الأسهم لتحديد الترتيب بدقة",
                    action = {
                        OutlinedButton(
                            onClick = {
                                pickVideosLauncher.launch(
                                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly)
                                )
                            },
                            shape = RoundedCornerShape(10.dp),
                            border = BorderStroke(1.dp, CinemaAccent.copy(alpha = 0.55f)),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                        ) {
                            Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(16.dp), tint = CinemaAccentBright)
                            Spacer(Modifier.width(4.dp))
                            Text("إضافة", color = CinemaAccentBright, fontSize = 12.sp)
                        }
                    }
                ) {
                    if (clips.isEmpty()) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(14.dp))
                                .background(CinemaAccent.copy(alpha = 0.05f))
                                .border(1.dp, CinemaAccent.copy(alpha = 0.35f), RoundedCornerShape(14.dp))
                                .clickable {
                                    pickVideosLauncher.launch(
                                        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly)
                                    )
                                }
                                .padding(vertical = 26.dp, horizontal = 16.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Icon(Icons.Rounded.VideoLibrary, contentDescription = null, tint = CinemaAccentBright, modifier = Modifier.size(34.dp))
                                Text("اضغط لاختيار الفيديوهات من المعرض", fontWeight = FontWeight.Bold, color = CinemaText, fontSize = 14.sp)
                                Text("حتى 30 فيديو • بدون رفع أو استهلاك للإنترنت", color = CinemaMuted, fontSize = 11.sp)
                            }
                        }
                    } else {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            clips.forEachIndexed { idx, clip ->
                                ClipRowCard(
                                    clip = clip,
                                    isFirst = idx == 0,
                                    isLast = idx == clips.lastIndex,
                                    onPreview = { previewUri = clip.uriString to "#${clip.userOrder} ${clip.displayName}" },
                                    onMoveUp = { vm.moveClipUp(idx) },
                                    onMoveDown = { vm.moveClipDown(idx) },
                                    onReplace = {
                                        replaceClipId = clip.id
                                        replaceVideoLauncher.launch(
                                            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly)
                                        )
                                    },
                                    onDelete = { deleteCandidate = clip }
                                )
                            }
                        }
                    }
                }
            }

            // Section 2: Gemini Privacy & Optional Key + Music + Cinematic Style
            item {
                PanelCard(
                    title = "2. الذكاء الاصطناعي والموسيقى والطابع",
                    subtitle = "تحليل Gemini اختياري وبموافقتك فقط؛ التطبيق يعمل بالكامل بدون إنترنت أيضًا"
                ) {
                    // Gemini Opt-in Privacy Card
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .background(CinemaBg)
                            .border(1.dp, CinemaAccent.copy(alpha = 0.25f), RoundedCornerShape(14.dp))
                            .padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Text("الارتباط بـ Gemini AI (اختياري)", fontWeight = FontWeight.Bold, fontSize = 13.sp, color = CinemaText)
                            val active = settings.allowGeminiAnalysis && hasGeminiKey
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(99.dp))
                                    .background(if (active) CinemaSuccess.copy(alpha = 0.14f) else CinemaSurfaceElev)
                                    .padding(horizontal = 9.dp, vertical = 3.dp)
                            ) {
                                Text(
                                    if (active) "Gemini + محلي" else "محلي فقط",
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = if (active) CinemaSuccess else CinemaMuted
                                )
                            }
                        }

                        Row(
                            verticalAlignment = Alignment.Top,
                            modifier = Modifier.clickable { vm.setAllowGemini(!settings.allowGeminiAnalysis) }
                        ) {
                            Checkbox(
                                checked = settings.allowGeminiAnalysis,
                                onCheckedChange = { vm.setAllowGemini(it) },
                                colors = CheckboxDefaults.colors(checkedColor = CinemaAccent)
                            )
                            Text(
                                "أوافق على إرسال لقطات صور صغيرة فقط (إطارات ثابتة) إلى Gemini لتحسين القرارات الإخراجية. لا تُرسل فيديوهاتك الكاملة خارجيًا أبدًا.",
                                fontSize = 11.sp,
                                color = CinemaMuted,
                                lineHeight = 17.sp,
                                modifier = Modifier.padding(top = 10.dp)
                            )
                        }

                        if (settings.allowGeminiAnalysis) {
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                                OutlinedTextField(
                                    value = keyDraft,
                                    onValueChange = { keyDraft = it },
                                    placeholder = {
                                        Text(
                                            if (hasGeminiKey) "المفتاح محفوظ ومشفّر ✓" else "الصق مفتاح Gemini API",
                                            fontSize = 12.sp
                                        )
                                    },
                                    visualTransformation = PasswordVisualTransformation(),
                                    singleLine = true,
                                    modifier = Modifier.weight(1f),
                                    shape = RoundedCornerShape(10.dp)
                                )
                                Button(
                                    onClick = {
                                        vm.saveGeminiKey(keyDraft)
                                        keyDraft = ""
                                    },
                                    colors = ButtonDefaults.buttonColors(containerColor = CinemaSurfaceElev, contentColor = CinemaText),
                                    shape = RoundedCornerShape(10.dp)
                                ) {
                                    Text("حفظ", fontSize = 12.sp)
                                }
                                if (hasGeminiKey) {
                                    IconButton(onClick = { vm.clearGeminiKey() }) {
                                        Icon(Icons.Rounded.DeleteOutline, contentDescription = "مسح المفتاح", tint = CinemaDanger)
                                    }
                                }
                            }
                            Text(
                                "للحصول على المفتاح مجانًا: افتح aistudio.google.com/apikey ← Create API key ← انسخ والصق هنا (يُحفظ مشفّرًا على جهازك فقط).",
                                fontSize = 10.sp,
                                color = CinemaMuted,
                                lineHeight = 15.sp
                            )
                        }
                    }

                    Spacer(Modifier.height(14.dp))

                    // Built-in Offline Cinematic Soundtracks + Custom + None
                    Text("الموسيقى التصويرية (مدمجة أوفلاين أو من هاتفك)", fontWeight = FontWeight.Bold, fontSize = 13.sp, color = CinemaText)
                    Spacer(Modifier.height(6.dp))
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                        items(BuiltinMusicTrack.entries) { track ->
                            val isSelected = settings.musicTrack == track
                            FilterChip(
                                selected = isSelected,
                                onClick = {
                                    if (track == BuiltinMusicTrack.CUSTOM) {
                                        pickMusicLauncher.launch("audio/*")
                                    } else {
                                        vm.selectBuiltinMusic(track)
                                    }
                                },
                                label = {
                                    Text(
                                        if (track == BuiltinMusicTrack.CUSTOM && !settings.musicTitle.isNullOrBlank()) {
                                            settings.musicTitle!!
                                        } else track.labelAr,
                                        fontSize = 11.sp,
                                        maxLines = 1
                                    )
                                },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = CinemaAccent.copy(alpha = 0.24f),
                                    selectedLabelColor = CinemaAccentBright
                                )
                            )
                        }
                    }

                    Spacer(Modifier.height(14.dp))

                    // Cinematic Style Swatch Cards
                    Text("الطابع السينمائي والتلوين (GPU Shader حقيقي)", fontWeight = FontWeight.Bold, fontSize = 13.sp, color = CinemaText)
                    Spacer(Modifier.height(8.dp))
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                        items(CinematicStyle.entries) { style ->
                            val selected = settings.style == style
                            Column(
                                modifier = Modifier
                                    .width(136.dp)
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(if (selected) CinemaAccent.copy(alpha = 0.14f) else CinemaSurfaceElev)
                                    .border(
                                        1.dp,
                                        if (selected) CinemaAccent else CinemaBorder,
                                        RoundedCornerShape(12.dp)
                                    )
                                    .clickable { vm.setStyle(style) }
                                    .padding(10.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(22.dp)
                                        .clip(RoundedCornerShape(6.dp))
                                        .background(Brush.horizontalGradient(style.gradientColors.map { Color(it) }))
                                )
                                Text(style.labelAr, fontWeight = FontWeight.Bold, fontSize = 12.sp, color = CinemaText, maxLines = 1)
                                Text(style.descAr, fontSize = 10.sp, color = CinemaMuted, maxLines = 2, lineHeight = 14.sp)
                            }
                        }
                    }

                    Spacer(Modifier.height(14.dp))

                    // Quality, Aspect Ratio, Pacing chips
                    ChipGroupRow("دقة التصدير", ExportQuality.entries, settings.quality, { it.labelAr }, { vm.setQuality(it) })
                    Spacer(Modifier.height(8.dp))
                    ChipGroupRow("أبعاد الفيديو", AspectChoice.entries, settings.aspectChoice, { it.labelAr }, { vm.setAspect(it) })
                    Spacer(Modifier.height(8.dp))
                    ChipGroupRow("إيقاع المونتاج", EditPacing.entries, settings.pacing, { it.labelAr }, { vm.setPacing(it) })

                    Spacer(Modifier.height(10.dp))
                    Text("لمسات الإخراج السينمائي", fontSize = 11.sp, color = CinemaMuted)
                    Spacer(Modifier.height(4.dp))
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        item {
                            FilterChip(
                                selected = settings.enableCameraMotion,
                                onClick = { vm.setEnableCameraMotion(!settings.enableCameraMotion) },
                                label = { Text("حركة كاميرا Zoom", fontSize = 11.sp) }
                            )
                        }
                        item {
                            FilterChip(
                                selected = settings.enableTransitions,
                                onClick = { vm.setEnableTransitions(!settings.enableTransitions) },
                                label = { Text("انتقالات Dip/Flash", fontSize = 11.sp) }
                            )
                        }
                        item {
                            FilterChip(
                                selected = settings.enableFilmLook,
                                onClick = { vm.setEnableFilmLook(!settings.enableFilmLook) },
                                label = { Text("مظهر فيلمي Vignette", fontSize = 11.sp) }
                            )
                        }
                        item {
                            FilterChip(
                                selected = settings.enableCinemaBars,
                                onClick = { vm.setEnableCinemaBars(!settings.enableCinemaBars) },
                                label = { Text("أشرطة 2.35:1", fontSize = 11.sp) }
                            )
                        }
                        item {
                            FilterChip(
                                selected = settings.enableSpeedEffects,
                                onClick = { vm.setEnableSpeedEffects(!settings.enableSpeedEffects) },
                                label = { Text("سرعة Slow/Fast", fontSize = 11.sp) }
                            )
                        }
                        item {
                            FilterChip(
                                selected = settings.enableColorGrading,
                                onClick = { vm.setEnableColorGrading(!settings.enableColorGrading) },
                                label = { Text("التلوين", fontSize = 11.sp) }
                            )
                        }
                        item {
                            FilterChip(
                                selected = settings.keepOriginalAudio,
                                onClick = { vm.setKeepOriginalAudio(!settings.keepOriginalAudio) },
                                label = { Text("الصوت الأصلي", fontSize = 11.sp) }
                            )
                        }
                    }
                }
            }

            // Section 3: Pipeline Live Progress / Error / Export Result
            item {
                when (val s = pipelineState) {
                    is PipelineState.Idle -> Unit
                    is PipelineState.Running -> {
                        PanelCard(title = "جاري صناعة الفيديو...", subtitle = s.detailAr) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                Text("${s.progressPercent}%", fontSize = 32.sp, fontWeight = FontWeight.ExtraBold, color = CinemaAccentBright)
                                LinearProgressIndicator(
                                    progress = { (s.progressPercent / 100f).coerceIn(0f, 1f) },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(8.dp)
                                        .clip(RoundedCornerShape(99.dp)),
                                    color = CinemaAccent,
                                    trackColor = CinemaBg
                                )
                                Text(s.stageLabelAr, fontSize = 13.sp, color = CinemaText)
                                TextButton(onClick = { vm.cancelExport() }) {
                                    Text("إلغاء", color = CinemaDanger)
                                }
                            }
                        }
                    }
                    is PipelineState.Error -> {
                        Card(
                            colors = CardDefaults.cardColors(containerColor = CinemaDanger.copy(alpha = 0.10f)),
                            border = BorderStroke(1.dp, CinemaDanger.copy(alpha = 0.45f)),
                            shape = RoundedCornerShape(16.dp)
                        ) {
                            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                Text("تعذّر إتمام التصدير", fontWeight = FontWeight.Bold, color = CinemaDanger)
                                Text(s.messageAr, fontSize = 12.sp, color = CinemaText, lineHeight = 18.sp)
                                if (s.canRetryWithSavedPlan) {
                                    Button(
                                        onClick = { vm.createVideo(reuseCachedPlan = true) },
                                        colors = ButtonDefaults.buttonColors(containerColor = CinemaAccent, contentColor = Color.Black)
                                    ) {
                                        Text("إعادة التصدير بالخطة المحفوظة")
                                    }
                                }
                            }
                        }
                    }
                    is PipelineState.Success -> {
                        val res = s.result
                        PanelCard(
                            title = "فيديوك جاهز وتم حفظه في المعرض!",
                            subtitle = "Movies/CinemaAI/${res.fileName}"
                        ) {
                            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                InlineVideoPlayer(
                                    uriString = res.galleryUriString,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(260.dp)
                                        .clip(RoundedCornerShape(12.dp))
                                )
                                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    StatBox(formatDurationMs(res.durationMs), "المدة", Modifier.weight(1f))
                                    StatBox("${res.width}×${res.height}", "الدقة", Modifier.weight(1f))
                                    StatBox(formatBytes(res.sizeBytes), "الحجم", Modifier.weight(1f))
                                }
                                Text(res.plan.privacyNoteAr, fontSize = 11.sp, color = CinemaSuccess)
                                Text(res.plan.directorSummaryAr, fontSize = 12.sp, color = CinemaMuted)

                                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Button(
                                        onClick = {
                                            val shareIntent = Intent(Intent.ACTION_SEND).apply {
                                                type = "video/mp4"
                                                putExtra(Intent.EXTRA_STREAM, Uri.parse(res.galleryUriString))
                                                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                            }
                                            context.startActivity(Intent.createChooser(shareIntent, "مشاركة الفيديو"))
                                        },
                                        modifier = Modifier.weight(1f),
                                        colors = ButtonDefaults.buttonColors(containerColor = CinemaAccent, contentColor = Color.Black),
                                        shape = RoundedCornerShape(11.dp)
                                    ) {
                                        Icon(Icons.Rounded.Share, contentDescription = null, modifier = Modifier.size(18.dp))
                                        Spacer(Modifier.width(6.dp))
                                        Text("مشاركة الفيديو", fontWeight = FontWeight.Bold)
                                    }
                                    OutlinedButton(
                                        onClick = { showJsonPlan = !showJsonPlan },
                                        shape = RoundedCornerShape(11.dp)
                                    ) {
                                        Text(if (showJsonPlan) "إخفاء JSON" else "خطة JSON", fontSize = 12.sp)
                                    }
                                }

                                if (showJsonPlan && lastPlanJson.isNotBlank()) {
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clip(RoundedCornerShape(10.dp))
                                            .background(CinemaBg)
                                            .padding(10.dp)
                                    ) {
                                        Text(lastPlanJson, fontSize = 10.sp, color = CinemaMuted, lineHeight = 14.sp)
                                    }
                                }

                                res.plan.clips.forEach { d ->
                                    Column(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clip(RoundedCornerShape(10.dp))
                                            .background(CinemaBg)
                                            .padding(10.dp),
                                        verticalArrangement = Arrangement.spacedBy(3.dp)
                                    ) {
                                        Text(
                                            "لقطة ${d.shotIndex} • ${d.shotLabelAr} (${formatSec(d.trimStartMs)} → ${formatSec(d.trimEndMs)})",
                                            fontWeight = FontWeight.Bold,
                                            fontSize = 12.sp,
                                            color = CinemaText
                                        )
                                        Text(
                                            "السرعة: ${d.speed}× • ${d.zoomLabelAr} • انتقال: ${d.transitionKind.labelAr}",
                                            fontSize = 10.sp,
                                            color = CinemaAccentBright
                                        )
                                        Text(d.directorNoteAr, fontSize = 11.sp, color = CinemaMuted)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    // Preview Modal Dialog
    previewUri?.let { (uriStr, title) ->
        Dialog(onDismissRequest = { previewUri = null }) {
            Surface(shape = RoundedCornerShape(18.dp), color = CinemaSurface, border = BorderStroke(1.dp, CinemaBorderStrong)) {
                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text(title, fontWeight = FontWeight.Bold, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                        IconButton(onClick = { previewUri = null }) {
                            Icon(Icons.Rounded.Close, contentDescription = "إغلاق", tint = CinemaText)
                        }
                    }
                    InlineVideoPlayer(uriString = uriStr, modifier = Modifier.fillMaxWidth().height(260.dp).clip(RoundedCornerShape(10.dp)))
                }
            }
        }
    }

    // Confirm Delete Dialog (never drops any clip without user consent)
    deleteCandidate?.let { clip ->
        AlertDialog(
            onDismissRequest = { deleteCandidate = null },
            containerColor = CinemaSurfaceElev,
            title = { Text("تأكيد حذف المقطع", color = CinemaText) },
            text = { Text("هل أنت متأكد من إزالة المقطع #${clip.userOrder} (${clip.displayName}) من المشروع؟ لن يُحذف الملف الأصلي من معرض الهاتف.", color = CinemaMuted) },
            confirmButton = {
                Button(
                    onClick = {
                        vm.deleteClip(clip.id)
                        deleteCandidate = null
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = CinemaDanger)
                ) {
                    Text("إزالة")
                }
            },
            dismissButton = {
                TextButton(onClick = { deleteCandidate = null }) { Text("إلغاء", color = CinemaMuted) }
            }
        )
    }
}

@Composable
private fun PanelCard(
    title: String,
    subtitle: String,
    action: (@Composable () -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit
) {
    Card(
        colors = CardDefaults.cardColors(containerColor = CinemaSurface),
        border = BorderStroke(1.dp, CinemaBorder),
        shape = RoundedCornerShape(18.dp)
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(title, fontWeight = FontWeight.Bold, fontSize = 14.sp, color = CinemaText)
                    if (subtitle.isNotBlank()) Text(subtitle, fontSize = 11.sp, color = CinemaMuted, lineHeight = 16.sp)
                }
                action?.invoke()
            }
            content()
        }
    }
}

@Composable
private fun StatBox(value: String, label: String, modifier: Modifier = Modifier) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .background(CinemaBg)
            .border(1.dp, CinemaBorder, RoundedCornerShape(12.dp))
            .padding(vertical = 8.dp, horizontal = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(value, fontWeight = FontWeight.Bold, fontSize = 13.sp, color = CinemaAccentBright)
        Text(label, fontSize = 10.sp, color = CinemaMuted)
    }
}

@Composable
private fun ClipRowCard(
    clip: ClipItem,
    isFirst: Boolean,
    isLast: Boolean,
    onPreview: () -> Unit,
    onMoveUp: () -> Unit,
    onMoveDown: () -> Unit,
    onReplace: () -> Unit,
    onDelete: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(CinemaSurfaceElev)
            .border(1.dp, CinemaBorder, RoundedCornerShape(14.dp))
            .padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Box(
                modifier = Modifier
                    .size(28.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(CinemaAccent),
                contentAlignment = Alignment.Center
            ) {
                Text("${clip.userOrder}", color = Color(0xFF111317), fontWeight = FontWeight.ExtraBold, fontSize = 13.sp)
            }
            Box(
                modifier = Modifier
                    .size(width = 72.dp, height = 54.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(Color.Black)
                    .clickable(onClick = onPreview)
            ) {
                val thumbModel: Any? = clip.thumbnailPath?.let { File(it) } ?: Uri.parse(clip.uriString)
                AsyncImage(
                    model = thumbModel,
                    contentDescription = clip.displayName,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
                Text(
                    formatDurationMs(clip.durationMs),
                    color = Color.White,
                    fontSize = 9.sp,
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .background(Color(0xBB000000))
                        .padding(horizontal = 4.dp, vertical = 1.dp)
                )
            }
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(clip.displayName, fontWeight = FontWeight.SemiBold, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, color = CinemaText)
                Text(
                    "${clip.resolutionLabel} • ${clip.orientationAr} • ${clip.fps} fps • ${formatBytes(clip.sizeBytes)}",
                    fontSize = 10.sp,
                    color = CinemaMuted
                )
            }
        }
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            IconButton(onClick = onMoveUp, enabled = !isFirst, modifier = Modifier.size(34.dp)) {
                Icon(Icons.Rounded.ArrowUpward, contentDescription = "تقديم", tint = if (isFirst) CinemaBorderStrong else CinemaText, modifier = Modifier.size(18.dp))
            }
            IconButton(onClick = onMoveDown, enabled = !isLast, modifier = Modifier.size(34.dp)) {
                Icon(Icons.Rounded.ArrowDownward, contentDescription = "تأخير", tint = if (isLast) CinemaBorderStrong else CinemaText, modifier = Modifier.size(18.dp))
            }
            IconButton(onClick = onPreview, modifier = Modifier.size(34.dp)) {
                Icon(Icons.Rounded.PlayArrow, contentDescription = "معاينة", tint = CinemaAccentBright, modifier = Modifier.size(20.dp))
            }
            IconButton(onClick = onReplace, modifier = Modifier.size(34.dp)) {
                Icon(Icons.Rounded.SwapHoriz, contentDescription = "استبدال", tint = CinemaText, modifier = Modifier.size(18.dp))
            }
            IconButton(onClick = onDelete, modifier = Modifier.size(34.dp)) {
                Icon(Icons.Rounded.DeleteOutline, contentDescription = "إزالة", tint = CinemaDanger, modifier = Modifier.size(18.dp))
            }
        }
    }
}

@Composable
private fun <T> ChipGroupRow(
    label: String,
    items: List<T>,
    selected: T,
    labelOf: (T) -> String,
    onSelect: (T) -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(label, fontSize = 11.sp, color = CinemaMuted)
        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            items(items) { item ->
                val isSelected = item == selected
                FilterChip(
                    selected = isSelected,
                    onClick = { onSelect(item) },
                    label = { Text(labelOf(item), fontSize = 11.sp) },
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = CinemaAccent.copy(alpha = 0.22f),
                        selectedLabelColor = CinemaAccentBright
                    )
                )
            }
        }
    }
}

@Composable
private fun InlineVideoPlayer(uriString: String, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val player = remember(uriString) {
        ExoPlayer.Builder(context).build().apply {
            setMediaItem(MediaItem.fromUri(Uri.parse(uriString)))
            prepare()
        }
    }
    DisposableEffect(player) {
        onDispose { player.release() }
    }
    AndroidView(
        factory = { ctx ->
            PlayerView(ctx).apply {
                this.player = player
                useController = true
            }
        },
        modifier = modifier
    )
}

private fun formatDurationMs(ms: Long): String {
    val totalSec = (ms / 1000L).coerceAtLeast(0L)
    val m = totalSec / 60L
    val s = totalSec % 60L
    return "%02d:%02d".format(m, s)
}

private fun formatSec(ms: Long): String = "%.1fث".format(ms / 1000.0)

private fun formatBytes(bytes: Long): String = when {
    bytes >= 1024L * 1024L * 1024L -> "%.2f GB".format(bytes / (1024.0 * 1024.0 * 1024.0))
    bytes >= 1024L * 1024L -> "%.1f MB".format(bytes / (1024.0 * 1024.0))
    bytes >= 1024L -> "${bytes / 1024L} KB"
    else -> "$bytes B"
}
