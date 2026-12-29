package com.cinemaai.app.ui.components

import android.net.Uri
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.cinemaai.app.model.*
import com.cinemaai.app.ui.MainViewModel
import com.cinemaai.app.ui.theme.*
import java.io.File

@Composable
fun ProjectStudioTab(
    vm: MainViewModel,
    clips: List<ClipItem>,
    settings: ProjectSettings,
    analyses: List<ClipAnalysis>,
    hasGeminiKey: Boolean,
    onPickVideos: () -> Unit,
    onReplaceClip: (String) -> Unit,
    onPreviewClip: (String, String) -> Unit,
    onConfirmDelete: (ClipItem) -> Unit,
    onPickReference: () -> Unit
) {
    val totalRawMs = clips.sumOf { it.durationMs }
    val avgScore = if (analyses.isNotEmpty()) analyses.map { it.scoreOutOf100 }.average().toInt() else 0

    LazyColumn(
        modifier = Modifier.fillMaxSize().padding(horizontal = 14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        contentPadding = PaddingValues(top = 6.dp, bottom = 24.dp)
    ) {
        // Hero Studio Summary
        item {
            Card(
                colors = CardDefaults.cardColors(containerColor = CinemaSurface),
                border = BorderStroke(1.dp, CinemaAccent.copy(alpha = 0.28f)),
                shape = RoundedCornerShape(18.dp)
            ) {
                Column(modifier = Modifier.padding(15.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("استوديو المخرج السينمائي الذكي", fontWeight = FontWeight.ExtraBold, fontSize = 15.sp, color = CinemaText)
                            Text("يعالج محليًا داخل هاتفك بدون رفع فيديوهات الأعراس أو استهلاك الإنترنت", fontSize = 11.sp, color = CinemaMuted)
                        }
                        Box(
                            modifier = Modifier.clip(RoundedCornerShape(99.dp)).background(CinemaAccentDim).padding(horizontal = 10.dp, vertical = 4.dp)
                        ) {
                            Text("استوديو احترافي", fontSize = 10.sp, fontWeight = FontWeight.Bold, color = CinemaAccentBright)
                        }
                    }
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        StatBox("${clips.size}/30", "مقطع خام", Modifier.weight(1f))
                        StatBox(formatDurationMs(totalRawMs), "المدة الخام", Modifier.weight(1f))
                        StatBox(if (avgScore > 0) "$avgScore/100" else "—", "تقييم الجودة", Modifier.weight(1f))
                        StatBox(if (settings.allowGeminiAnalysis && hasGeminiKey) "Gemini" else "محلي", "المحرّك", Modifier.weight(1f))
                    }
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(
                            onClick = { vm.analyzeAndPlanOnly() },
                            enabled = clips.isNotEmpty(),
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(11.dp),
                            border = BorderStroke(1.dp, CinemaAccent.copy(alpha = 0.55f))
                        ) {
                            Icon(Icons.Rounded.AutoAwesome, contentDescription = null, tint = CinemaAccentBright, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(5.dp))
                            Text("تحليل وبناء القصة", fontSize = 12.sp, color = CinemaAccentBright)
                        }
                        OutlinedButton(
                            onClick = onPickReference,
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(11.dp),
                            border = BorderStroke(1.dp, CinemaBorderStrong)
                        ) {
                            Icon(Icons.Rounded.Style, contentDescription = null, tint = CinemaText, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(5.dp))
                            Text("فيديو مرجعي", fontSize = 12.sp, color = CinemaText)
                        }
                    }
                }
            }
        }

        // Reference Video Active Banner
        settings.referenceProfile?.let { ref ->
            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = CinemaSurfaceElev),
                    border = BorderStroke(1.dp, CinemaSuccess.copy(alpha = 0.45f)),
                    shape = RoundedCornerShape(14.dp)
                ) {
                    Row(modifier = Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Rounded.CheckCircle, contentDescription = null, tint = CinemaSuccess, modifier = Modifier.size(20.dp))
                        Spacer(Modifier.width(8.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text("أسلوب مرجعي مفعّل: ${ref.fileName}", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = CinemaText)
                            Text(ref.summaryAr, fontSize = 10.sp, color = CinemaMuted, lineHeight = 14.sp)
                        }
                        IconButton(onClick = { vm.clearReferenceVideo() }) {
                            Icon(Icons.Rounded.Close, contentDescription = "إزالة", tint = CinemaMuted, modifier = Modifier.size(18.dp))
                        }
                    }
                }
            }
        }

        // Raw Videos List & Ordering
        item {
            PanelCard(
                title = "مقاطع المشروع (${clips.size}/30)",
                subtitle = "رتّب، ثبّت اللحظات المهمة (حتى لا تُحذف أبدًا)، أو استبدل أي مقطع",
                action = {
                    Button(
                        onClick = onPickVideos,
                        shape = RoundedCornerShape(10.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = CinemaAccent, contentColor = Color(0xFF101216)),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                    ) {
                        Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("استيراد", fontSize = 12.sp, fontWeight = FontWeight.Bold)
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
                            .clickable(onClick = onPickVideos)
                            .padding(vertical = 30.dp, horizontal = 16.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Icon(Icons.Rounded.VideoLibrary, contentDescription = null, tint = CinemaAccentBright, modifier = Modifier.size(38.dp))
                            Text("اضغط لاستيراد فيديوهاتك من المعرض", fontWeight = FontWeight.Bold, color = CinemaText, fontSize = 14.sp)
                            Text("يدعم MP4 / MOV / WebM / HEVC • 720p و1080p و4K • حتى 120fps", color = CinemaMuted, fontSize = 11.sp)
                        }
                    }
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        clips.forEachIndexed { idx, clip ->
                            val analysis = analyses.firstOrNull { it.clipId == clip.id }
                            StudioClipRow(
                                clip = clip,
                                analysis = analysis,
                                isFirst = idx == 0,
                                isLast = idx == clips.lastIndex,
                                onPreview = { onPreviewClip(clip.uriString, "#${clip.userOrder} ${clip.displayName}") },
                                onMoveUp = { vm.moveClipUp(idx) },
                                onMoveDown = { vm.moveClipDown(idx) },
                                onTogglePriority = {
                                    val next = when (clip.keepPriority) {
                                        ClipKeepPriority.AUTO -> ClipKeepPriority.MUST_KEEP
                                        ClipKeepPriority.MUST_KEEP -> ClipKeepPriority.EXCLUDED
                                        ClipKeepPriority.EXCLUDED -> ClipKeepPriority.AUTO
                                    }
                                    vm.setClipKeepPriority(clip.id, next)
                                },
                                onReplace = { onReplaceClip(clip.id) },
                                onDelete = { onConfirmDelete(clip) }
                            )
                        }
                    }
                }
            }
        }

        // Section 14: Quick Multi-Version Production Selector
        item {
            PanelCard(
                title = "إنتاج عدة نسخ من نفس المقاطع",
                subtitle = "كل نسخة تغيّر الترتيب والإيقاع والموسيقى والقصة — وليس الفلتر فقط"
            ) {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(ExportVersionPreset.entries) { preset ->
                        val selected = settings.versionPreset == preset
                        Column(
                            modifier = Modifier
                                .width(146.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(if (selected) CinemaAccentDim else CinemaSurfaceElev)
                                .border(1.dp, if (selected) CinemaAccent else CinemaBorder, RoundedCornerShape(12.dp))
                                .clickable { vm.setVersionPreset(preset) }
                                .padding(10.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Text(preset.labelAr, fontSize = 12.sp, fontWeight = FontWeight.Bold, color = if (selected) CinemaAccentBright else CinemaText, maxLines = 1)
                            Text(preset.descAr, fontSize = 10.sp, color = CinemaMuted, maxLines = 2, lineHeight = 13.sp)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun StudioClipRow(
    clip: ClipItem,
    analysis: ClipAnalysis?,
    isFirst: Boolean,
    isLast: Boolean,
    onPreview: () -> Unit,
    onMoveUp: () -> Unit,
    onMoveDown: () -> Unit,
    onTogglePriority: () -> Unit,
    onReplace: () -> Unit,
    onDelete: () -> Unit
) {
    val prioColor = when (clip.keepPriority) {
        ClipKeepPriority.MUST_KEEP -> CinemaSuccess
        ClipKeepPriority.EXCLUDED -> CinemaDanger
        ClipKeepPriority.AUTO -> CinemaMuted
    }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(if (clip.keepPriority == ClipKeepPriority.EXCLUDED) CinemaDanger.copy(alpha = 0.06f) else CinemaSurfaceElev)
            .border(1.dp, if (clip.keepPriority == ClipKeepPriority.MUST_KEEP) CinemaSuccess.copy(alpha = 0.5f) else CinemaBorder, RoundedCornerShape(14.dp))
            .padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Box(
                modifier = Modifier.size(26.dp).clip(RoundedCornerShape(8.dp)).background(CinemaAccent),
                contentAlignment = Alignment.Center
            ) {
                Text("${clip.userOrder}", color = Color(0xFF101216), fontWeight = FontWeight.ExtraBold, fontSize = 12.sp)
            }
            Box(
                modifier = Modifier.size(width = 72.dp, height = 52.dp).clip(RoundedCornerShape(8.dp)).background(Color.Black).clickable(onClick = onPreview)
            ) {
                val thumbModel: Any? = clip.thumbnailPath?.let { File(it) } ?: Uri.parse(clip.uriString)
                AsyncImage(model = thumbModel, contentDescription = clip.displayName, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                Text(
                    formatDurationMs(clip.durationMs),
                    color = Color.White,
                    fontSize = 9.sp,
                    modifier = Modifier.align(Alignment.BottomStart).background(Color(0xBB000000)).padding(horizontal = 4.dp, vertical = 1.dp)
                )
            }
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(clip.displayName, fontWeight = FontWeight.SemiBold, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, color = CinemaText, modifier = Modifier.weight(1f))
                    analysis?.let { ScoreBadge(it.scoreOutOf100) }
                }
                Text("${clip.resolutionLabel} • ${clip.orientationAr} • ${clip.fps}fps • ${formatBytes(clip.sizeBytes)}", fontSize = 10.sp, color = CinemaMuted)
                analysis?.let {
                    Text("${it.sceneTypeAr} • ${it.shotTypeAr}", fontSize = 10.sp, color = CinemaAccentBright, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(99.dp))
                    .background(prioColor.copy(alpha = 0.14f))
                    .clickable(onClick = onTogglePriority)
                    .padding(horizontal = 9.dp, vertical = 4.dp)
            ) {
                Text(clip.keepPriority.labelAr, fontSize = 10.sp, color = prioColor, fontWeight = FontWeight.Bold)
            }
            Row {
                IconButton(onClick = onMoveUp, enabled = !isFirst, modifier = Modifier.size(32.dp)) {
                    Icon(Icons.Rounded.ArrowUpward, contentDescription = "تقديم", tint = if (isFirst) CinemaBorderStrong else CinemaText, modifier = Modifier.size(17.dp))
                }
                IconButton(onClick = onMoveDown, enabled = !isLast, modifier = Modifier.size(32.dp)) {
                    Icon(Icons.Rounded.ArrowDownward, contentDescription = "تأخير", tint = if (isLast) CinemaBorderStrong else CinemaText, modifier = Modifier.size(17.dp))
                }
                IconButton(onClick = onPreview, modifier = Modifier.size(32.dp)) {
                    Icon(Icons.Rounded.PlayArrow, contentDescription = "معاينة", tint = CinemaAccentBright, modifier = Modifier.size(19.dp))
                }
                IconButton(onClick = onReplace, modifier = Modifier.size(32.dp)) {
                    Icon(Icons.Rounded.SwapHoriz, contentDescription = "استبدال", tint = CinemaText, modifier = Modifier.size(17.dp))
                }
                IconButton(onClick = onDelete, modifier = Modifier.size(32.dp)) {
                    Icon(Icons.Rounded.DeleteOutline, contentDescription = "حذف", tint = CinemaDanger, modifier = Modifier.size(17.dp))
                }
            }
        }
    }
}

@Composable
fun DirectorStudioTab(
    vm: MainViewModel,
    settings: ProjectSettings,
    clips: List<ClipItem>,
    analyses: List<ClipAnalysis>,
    plan: EditPlan?,
    commandHistory: List<CommandHistoryEntry>,
    pendingProposal: PendingCommandProposal? = null,
    canRedoCommand: Boolean = false
) {
    var cmdInput by remember { mutableStateOf("") }

    LazyColumn(
        modifier = Modifier.fillMaxSize().padding(horizontal = 14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        contentPadding = PaddingValues(top = 6.dp, bottom = 24.dp)
    ) {
        // Conversational AI Director Assistant (v6.0)
        item {
            PanelCard(
                title = "مساعد المخرج العربي (AI Director Assistant)",
                subtitle = "يفهم سياق المشروع وتعديلاتك السابقة، يعدّل خطة المونتاج مباشرةً ويحفظ تلقائيًا",
                action = {
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        IconButton(
                            onClick = { vm.undoLastCommand() },
                            enabled = commandHistory.any { !it.isClarification },
                            modifier = Modifier.size(30.dp)
                        ) {
                            Icon(Icons.Rounded.Undo, contentDescription = "تراجع", tint = if (commandHistory.any { !it.isClarification }) CinemaAccentBright else CinemaMuted, modifier = Modifier.size(18.dp))
                        }
                        IconButton(
                            onClick = { vm.redoLastCommand() },
                            enabled = canRedoCommand,
                            modifier = Modifier.size(30.dp)
                        ) {
                            Icon(Icons.Rounded.Redo, contentDescription = "إعادة", tint = if (canRedoCommand) CinemaAccentBright else CinemaMuted, modifier = Modifier.size(18.dp))
                        }
                    }
                }
            ) {
                // Live Project Context Strip (proves the Assistant reads real state before acting!)
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    item { ContextMiniPill("النمط: ${settings.productionMode.labelAr}") }
                    item { ContextMiniPill("اللون: ${settings.style.labelAr} ${(settings.lutStrength * 100).toInt()}%") }
                    item { ContextMiniPill("الزوم: ${(settings.zoomIntensity * 100).toInt()}%") }
                    item { ContextMiniPill("الموسيقى: ${settings.musicTrack.labelAr}") }
                    item { ContextMiniPill("${clips.size} مقاطع") }
                }

                // Pending Preview OR Clarification Interactive Card!
                pendingProposal?.let { prop ->
                    Column(
                        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
                            .background(if (prop.isClarificationOnly) CinemaSurfaceDeep else CinemaAccentDim)
                            .border(1.dp, if (prop.isClarificationOnly) CinemaWarning else CinemaAccent, RoundedCornerShape(12.dp))
                            .padding(10.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Icon(
                                if (prop.isClarificationOnly) Icons.Rounded.HelpOutline else Icons.Rounded.Preview,
                                contentDescription = null,
                                tint = if (prop.isClarificationOnly) CinemaWarning else CinemaAccentBright,
                                modifier = Modifier.size(16.dp)
                            )
                            Text(
                                if (prop.isClarificationOnly) "يحتاج توضيح قبل التعديل" else "معاينة قبل اعتماد تعديل كبير",
                                fontSize = 11.sp, fontWeight = FontWeight.Bold,
                                color = if (prop.isClarificationOnly) CinemaWarning else CinemaAccentBright
                            )
                        }
                        Text(prop.summaryAr, fontSize = 11.sp, color = CinemaText, lineHeight = 16.sp)
                        if (prop.changesAr.isNotEmpty()) {
                            Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                prop.changesAr.forEach { ch ->
                                    Text("• $ch", fontSize = 10.sp, color = CinemaSuccess, fontWeight = FontWeight.Medium)
                                }
                            }
                        }
                        if (prop.isClarificationOnly && prop.clarificationOptions.isNotEmpty()) {
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                items(prop.clarificationOptions) { opt ->
                                    SuggestionChip(onClick = { vm.runArabicCommand(opt) }, label = { Text(opt, fontSize = 10.sp) })
                                }
                            }
                        } else if (!prop.isClarificationOnly) {
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                                Button(
                                    onClick = { vm.confirmPendingCommand() },
                                    modifier = Modifier.weight(1f),
                                    colors = ButtonDefaults.buttonColors(containerColor = CinemaAccent, contentColor = Color(0xFF101216)),
                                    shape = RoundedCornerShape(10.dp)
                                ) { Text("اعتماد التعديل", fontSize = 11.sp, fontWeight = FontWeight.Bold) }
                                OutlinedButton(
                                    onClick = { vm.dismissPendingCommand() },
                                    shape = RoundedCornerShape(10.dp)
                                ) { Text("إلغاء", fontSize = 11.sp, color = CinemaMuted) }
                            }
                        }
                    }
                }

                // Conversational Command Input
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(
                        value = cmdInput,
                        onValueChange = { cmdInput = it },
                        placeholder = { Text("مثال: خفف التأثير، زد الزوم، استبدل الموسيقى، تراجع...", fontSize = 11.sp) },
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(12.dp)
                    )
                    Button(
                        onClick = {
                            if (cmdInput.isNotBlank()) {
                                vm.runArabicCommand(cmdInput)
                                cmdInput = ""
                            }
                        },
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = CinemaAccent, contentColor = Color(0xFF101216))
                    ) {
                        Text("نفّذ", fontWeight = FontWeight.Bold)
                    }
                }

                // Quick conversational command chips
                val quickCmds = listOf(
                    "خفف التأثير", "زد الزوم", "استبدل الموسيقى", "ارجع للألوان السابقة",
                    "قلل الانتقالات", "اجعل الفيديو أكثر سينمائية", "اختصر إلى 30 ثانية",
                    "حافظ على صوت الشباب والضحكات", "تراجع", "أعد التعديل"
                )
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(quickCmds) { sample ->
                        SuggestionChip(
                            onClick = { vm.runArabicCommand(sample) },
                            label = { Text(sample, fontSize = 10.sp) }
                        )
                    }
                }

                // Scrollable Command History Log with Diff Badges
                if (commandHistory.isNotEmpty()) {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                        Text("سجل الأوامر السابقة (${commandHistory.size})", fontSize = 10.sp, color = CinemaMuted, fontWeight = FontWeight.Bold)
                        commandHistory.take(6).forEach { entry ->
                            Column(
                                modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp))
                                    .background(CinemaSurfaceDeep)
                                    .border(1.dp, if (entry.isClarification) CinemaWarning.copy(alpha = 0.35f) else CinemaBorder, RoundedCornerShape(10.dp))
                                    .padding(8.dp),
                                verticalArrangement = Arrangement.spacedBy(3.dp)
                            ) {
                                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                    Text("أنت: «${entry.commandText}»", fontSize = 10.sp, fontWeight = FontWeight.Bold, color = CinemaAccentBright, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text(if (entry.appliedBy == "gemini") "Gemini" else "محلي", fontSize = 8.sp, color = CinemaMuted)
                                }
                                Text(entry.summaryAr, fontSize = 10.sp, color = if (entry.isClarification) CinemaWarning else CinemaSuccess, lineHeight = 14.sp)
                                if (entry.changesAr.isNotEmpty()) {
                                    LazyRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                        items(entry.changesAr) { diff ->
                                            Box(modifier = Modifier.clip(RoundedCornerShape(6.dp)).background(CinemaSuccess.copy(alpha = 0.12f)).padding(horizontal = 6.dp, vertical = 2.dp)) {
                                                Text(diff, fontSize = 8.5.sp, color = CinemaSuccess)
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        // Section 4: 10 Production Modes
        item {
            PanelCard(
                title = "أنماط الإنتاج الذكي",
                subtitle = "اختر طبيعة التصوير أو اتركه على «تلقائي AI Director»"
            ) {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(ProductionMode.entries) { mode ->
                        val selected = settings.productionMode == mode
                        Column(
                            modifier = Modifier
                                .width(156.dp)
                                .clip(RoundedCornerShape(13.dp))
                                .background(if (selected) CinemaAccentDim else CinemaSurfaceElev)
                                .border(1.dp, if (selected) CinemaAccent else CinemaBorder, RoundedCornerShape(13.dp))
                                .clickable { vm.applyProductionMode(mode) }
                                .padding(11.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Text(mode.labelAr, fontSize = 12.sp, fontWeight = FontWeight.Bold, color = if (selected) CinemaAccentBright else CinemaText, maxLines = 1)
                            Text(mode.descAr, fontSize = 10.sp, color = CinemaMuted, maxLines = 3, lineHeight = 14.sp)
                        }
                    }
                }
            }
        }

        // Section 13: Control Level + Smart Highlights & Story Arc settings
        item {
            PanelCard(
                title = "مستوى التحكم والقص الذكي",
                subtitle = "وازن بين سرعة الأتمتة الكاملة ودقة التحكم اليدوي"
            ) {
                ChipGroupRow("مستوى التحكم", ControlLevel.entries, settings.controlLevel, { it.labelAr }, { vm.setControlLevel(it) })
                ChipGroupRow("إيقاع المونتاج", EditPacing.entries, settings.pacing, { it.labelAr }, { vm.setPacing(it) })
                LabeledSlider(
                    label = "نسبة الاحتفاظ باللقطات الذهبية (Highlights)",
                    valueText = "${settings.retentionPercent}%",
                    value = settings.retentionPercent / 100f,
                    range = 0.4f..1.0f,
                    onValueChange = { vm.setRetentionPercent((it * 100).toInt()) }
                )
                LabeledSlider(
                    label = "المدة المستهدفة (0 = تلقائي حسب المقاطع)",
                    valueText = if (settings.targetDurationSec == 0) "تلقائي" else "${settings.targetDurationSec}ث",
                    value = settings.targetDurationSec.toFloat(),
                    range = 0f..180f,
                    onValueChange = { vm.setTargetDurationSec(it.toInt()) }
                )
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    item {
                        FilterChip(
                            selected = settings.smartHook,
                            onClick = { vm.setSmartHook(!settings.smartHook) },
                            label = { Text("افتتاحية خاطفة (أول 3ث)", fontSize = 11.sp) }
                        )
                    }
                    item {
                        FilterChip(
                            selected = settings.preserveChronology,
                            onClick = { vm.setPreserveChronology(!settings.preserveChronology) },
                            label = { Text("حفظ التسلسل الزمني", fontSize = 11.sp) }
                        )
                    }
                    item {
                        FilterChip(
                            selected = settings.enableSpeedEffects,
                            onClick = { vm.setEnableSpeedEffects(!settings.enableSpeedEffects) },
                            label = { Text("تبطيء/تسريع ذكي", fontSize = 11.sp) }
                        )
                    }
                }
            }
        }

        // Section 20: Pre-Export AI Quality Control Report
        plan?.qualityReport?.let { qc ->
            item {
                PanelCard(
                    title = "مراجعة الجودة الذكية (QC)",
                    subtitle = qc.summaryAr,
                    action = {
                        if (!qc.passed) {
                            Button(
                                onClick = { vm.autoFixQualityIssues() },
                                colors = ButtonDefaults.buttonColors(containerColor = CinemaSuccess, contentColor = Color(0xFF0A1410)),
                                shape = RoundedCornerShape(10.dp),
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                            ) {
                                Text("إصلاح تلقائي", fontSize = 11.sp, fontWeight = FontWeight.Bold)
                            }
                        } else {
                            ScoreBadge(qc.scoreOutOf100)
                        }
                    }
                ) {
                    if (qc.issues.isEmpty()) {
                        Text("لا توجد مشاكل — التوقيتات والألوان والصوت جاهزة للإخراج السينمائي.", fontSize = 12.sp, color = CinemaSuccess)
                    } else {
                        qc.issues.forEach { issue ->
                            val tint = when (issue.severity) {
                                "warning" -> CinemaWarning
                                "fixed" -> CinemaSuccess
                                else -> CinemaMuted
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(CinemaSurfaceDeep).padding(9.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(
                                    if (issue.severity == "fixed") Icons.Rounded.CheckCircle else Icons.Rounded.Info,
                                    contentDescription = null, tint = tint, modifier = Modifier.size(16.dp)
                                )
                                Text("[${issue.categoryAr}] ${issue.messageAr}", fontSize = 11.sp, color = CinemaText, lineHeight = 16.sp)
                            }
                        }
                    }
                }
            }
        }

        // Section 1 & 2: Per-Clip AI Director Analysis Breakdown
        item {
            PanelCard(
                title = "تحليل المخرج الذكي لكل لقطة",
                subtitle = if (analyses.isEmpty()) "اضغط «تحليل وبناء القصة» أو «ابدأ الإنتاج» لعرض درجات اللقطات وأسباب اختيارها" else "تم تحليل ${analyses.size} مقاطع محليًا${if (analyses.any { it.analyzedBy.contains("gemini") }) " + Gemini" else ""}"
            ) {
                if (analyses.isEmpty()) {
                    Button(
                        onClick = { vm.analyzeAndPlanOnly() },
                        enabled = clips.isNotEmpty(),
                        shape = RoundedCornerShape(11.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = CinemaSurfaceElev, contentColor = CinemaAccentBright)
                    ) {
                        Icon(Icons.Rounded.AutoAwesome, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("حلّل اللقطات الآن")
                    }
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        analyses.forEach { a ->
                            Column(
                                modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(CinemaSurfaceDeep).border(1.dp, CinemaBorder, RoundedCornerShape(12.dp)).padding(10.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                    Text("#${a.userOrder} • ${a.sceneTypeAr}", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = CinemaText)
                                    ScoreBadge(a.scoreOutOf100)
                                }
                                Text("${a.shotTypeAr} • ${a.cameraMotionDirAr} • وجوه: ${a.faceCount} • ${a.emotionLabelAr}", fontSize = 10.sp, color = CinemaAccentBright)
                                Text("سبب الاختيار: ${a.selectionReasonAr}", fontSize = 10.sp, color = CinemaMuted, lineHeight = 14.sp)
                                Text("الإضاءة: ${a.lightingLabelAr} • الحدة: ${a.sharpnessScore} • الثبات: ${a.stabilityScore} • دور القصة: ${a.storyRole.labelAr}", fontSize = 10.sp, color = CinemaMuted)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ContextMiniPill(text: String) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(99.dp))
            .background(CinemaSurfaceElev)
            .border(1.dp, CinemaBorder, RoundedCornerShape(99.dp))
            .padding(horizontal = 8.dp, vertical = 3.dp)
    ) {
        Text(text, fontSize = 9.sp, color = CinemaAccentBright, maxLines = 1)
    }
}

