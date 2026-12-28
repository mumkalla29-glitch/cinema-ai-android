package com.cinemaai.app.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.cinemaai.app.model.*
import com.cinemaai.app.ui.MainViewModel
import com.cinemaai.app.ui.theme.*

@Composable
fun HollywoodStudioTab(
    vm: MainViewModel,
    settings: ProjectSettings,
    plan: EditPlan?,
    dnaProfiles: List<CinematicDnaProfile>
) {
    val report = plan?.hollywoodReport
    val comparison = plan?.comparisonReport
    var selectedAgent by remember { mutableStateOf<AgentReport?>(null) }

    LazyColumn(
        modifier = Modifier.fillMaxSize().padding(horizontal = 14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        contentPadding = PaddingValues(top = 6.dp, bottom = 26.dp)
    ) {
        // Header Switch + Surprise Me + Trailer Quick Bar
        item {
            Card(
                colors = CardDefaults.cardColors(containerColor = CinemaSurface),
                border = BorderStroke(1.dp, CinemaAccent.copy(alpha = 0.4f)),
                shape = RoundedCornerShape(18.dp)
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Hollywood AI Director Engine", fontWeight = FontWeight.ExtraBold, fontSize = 15.sp, color = CinemaText)
                            Text("القاعدة الذهبية: أحيانًا أفضل قرار سينمائي هو عدم إضافة أي مؤثر.", fontSize = 10.sp, color = CinemaAccentBright)
                        }
                        Switch(checked = settings.enableHollywoodEngine, onCheckedChange = { vm.setHollywoodEngineEnabled(it) })
                    }
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = { vm.surpriseMe() },
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(11.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = CinemaAccent, contentColor = Color(0xFF101216))
                        ) {
                            Icon(Icons.Rounded.AutoAwesome, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(5.dp))
                            Text("فاجئني يا مخرج", fontSize = 12.sp, fontWeight = FontWeight.ExtraBold)
                        }
                        OutlinedButton(
                            onClick = { vm.analyzeAndPlanOnly() },
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(11.dp),
                            border = BorderStroke(1.dp, CinemaBorderStrong)
                        ) {
                            Text("تحليل ومقارنة الآن", fontSize = 12.sp, color = CinemaText)
                        }
                    }
                    ChipGroupRow("وضع التريلر السينمائي", TrailerDurationChoice.entries, settings.trailerDuration, { it.labelAr }, { vm.setTrailerDuration(it) })
                    ChipGroupRow("مستوى الإنتاج", HollywoodQualityTier.entries, settings.qualityTier, { it.labelAr }, { vm.setQualityTier(it) })
                    Text("الزمن التقديري: ${settings.qualityTier.estTimeAr} • ${settings.qualityTier.costNoteAr}", fontSize = 10.sp, color = CinemaMuted)
                }
            }
        }

        // REAL Quantitative Before vs After Comparison (v3 Baseline vs v4 Director!)
        comparison?.let { comp ->
            item {
                PanelCard(
                    title = "مقارنة فعلية: النسخة السابقة v3 مقابل v4 المخرج",
                    subtitle = comp.summaryAr,
                    action = { ScoreBadge(comp.overallScoreV4) }
                ) {
                    Row(modifier = Modifier.fillMaxWidth().padding(bottom = 2.dp)) {
                        Text("المعيار", fontSize = 10.sp, color = CinemaMuted, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1.7f))
                        Text("v3", fontSize = 10.sp, color = CinemaMuted, fontWeight = FontWeight.Bold, modifier = Modifier.weight(0.7f))
                        Text("v4", fontSize = 10.sp, color = CinemaAccentBright, fontWeight = FontWeight.Bold, modifier = Modifier.weight(0.7f))
                    }
                    comp.rows.forEach { row ->
                        Row(
                            modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).background(CinemaSurfaceDeep).padding(horizontal = 8.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(row.labelAr, fontSize = 10.sp, color = CinemaText, modifier = Modifier.weight(1.7f))
                            Text(row.v3BaselineValue, fontSize = 10.sp, color = CinemaMuted, modifier = Modifier.weight(0.7f))
                            Text(row.v4DirectorValue, fontSize = 10.sp, fontWeight = FontWeight.Bold, color = if (row.improved) CinemaSuccess else CinemaWarning, modifier = Modifier.weight(0.7f))
                        }
                    }
                }
            }
        }

        // Virtual Film Production Crew Hierarchy (matches user's diagram!)
        item {
            PanelCard(
                title = "هيكل فريق الإنتاج السينمائي الافتراضي",
                subtitle = "اضغط على أي عضو لمعرفة قراره الفني الفعلي على مشروعك"
            ) {
                val agents = report?.agentReports ?: AgentRole.entries.map {
                    AgentReport(it, "بانتظار تحليل اللقطات", it.dutyAr, 0, "جاهز")
                }
                val lead = agents.firstOrNull { it.role == AgentRole.LEAD_DIRECTOR }
                lead?.let { ld ->
                    Column(
                        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(CinemaAccentDim)
                            .border(1.dp, CinemaAccent.copy(alpha = 0.55f), RoundedCornerShape(14.dp))
                            .clickable { selectedAgent = ld }.padding(12.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(3.dp)
                    ) {
                        Icon(Icons.Rounded.MovieFilter, contentDescription = null, tint = CinemaAccentBright, modifier = Modifier.size(22.dp))
                        Text("المخرج السينمائي الرئيسي", fontWeight = FontWeight.ExtraBold, fontSize = 13.sp, color = CinemaText)
                        Text(ld.decisionAr, fontSize = 11.sp, color = CinemaAccentBright)
                    }
                }
                val others = agents.filterNot { it.role == AgentRole.LEAD_DIRECTOR }
                others.chunked(3).forEach { rowAgents ->
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        rowAgents.forEach { ag ->
                            Column(
                                modifier = Modifier.weight(1f).clip(RoundedCornerShape(11.dp)).background(CinemaSurfaceElev)
                                    .border(1.dp, if (selectedAgent?.role == ag.role) CinemaAccent else CinemaBorder, RoundedCornerShape(11.dp))
                                    .clickable { selectedAgent = ag }.padding(8.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(2.dp)
                            ) {
                                Text(ag.role.labelAr, fontSize = 10.sp, fontWeight = FontWeight.Bold, color = CinemaText, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(ag.metricBadge.ifBlank { ag.decisionAr }, fontSize = 9.sp, color = CinemaAccentBright, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                        repeat(3 - rowAgents.size) { Spacer(Modifier.weight(1f)) }
                    }
                }
                selectedAgent?.let { ag ->
                    Column(modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(CinemaSurfaceDeep).padding(10.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Text("${ag.role.labelAr} — ${ag.decisionAr}", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = CinemaAccentBright)
                        Text(ag.rationaleAr, fontSize = 11.sp, color = CinemaText, lineHeight = 16.sp)
                    }
                }
            }
        }

        // Proposed Creative Visions (3+ options)
        report?.let { hr ->
            item {
                PanelCard(
                    title = "الرؤى الفنية المقترحة لمشروعك",
                    subtitle = "اختر الرؤية التي تناسب إحساس الفيديو"
                ) {
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(hr.proposedVisions) { vp ->
                            val selected = hr.activeVision == vp.type
                            Column(
                                modifier = Modifier.width(168.dp).clip(RoundedCornerShape(13.dp))
                                    .background(if (selected) CinemaAccentDim else CinemaSurfaceElev)
                                    .border(1.dp, if (selected) CinemaAccent else CinemaBorder, RoundedCornerShape(13.dp))
                                    .clickable { vm.selectCreativeVision(vp.type) }.padding(10.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                    Text(vp.type.labelAr, fontSize = 12.sp, fontWeight = FontWeight.Bold, color = CinemaText)
                                    Text("${vp.matchScore}%", fontSize = 10.sp, color = CinemaAccentBright, fontWeight = FontWeight.Bold)
                                }
                                Text(vp.pitchAr, fontSize = 9.sp, color = CinemaMuted, maxLines = 2, lineHeight = 13.sp)
                                Text("${vp.musicLabelAr} • ${vp.colorLabelAr}", fontSize = 9.sp, color = CinemaAccentBright)
                            }
                        }
                    }
                }
            }

            // Emotional Arc Visual Curve
            item {
                PanelCard(
                    title = "منحنى المشاعر (Emotional Arc)",
                    subtitle = "تدرج الطاقة والموسيقى من البداية وحتى النهاية المؤثرة"
                ) {
                    Canvas(modifier = Modifier.fillMaxWidth().height(72.dp).clip(RoundedCornerShape(10.dp)).background(CinemaSurfaceDeep).padding(8.dp)) {
                        val pts = hr.emotionalArc
                        if (pts.size >= 2) {
                            val path = Path()
                            pts.forEachIndexed { i, p ->
                                val x = (i.toFloat() / (pts.size - 1)) * size.width
                                val y = size.height * (1f - p.intensity.coerceIn(0.1f, 0.98f))
                                if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
                                drawCircle(color = Color(0xFFE8A838), radius = 5f, center = Offset(x, y))
                            }
                            drawPath(path = path, color = Color(0xFFE8A838), style = Stroke(width = 3.5f))
                        }
                    }
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(hr.emotionalArc) { pt ->
                            Box(modifier = Modifier.clip(RoundedCornerShape(99.dp)).background(CinemaSurfaceElev).padding(horizontal = 8.dp, vertical = 3.dp)) {
                                Text(pt.labelAr, fontSize = 9.sp, color = CinemaText)
                            }
                        }
                    }
                }
            }
        }

        // 16 Global Film Production Templates
        item {
            PanelCard(
                title = "مكتبة أساليب الإنتاج العالمية (16 أسلوبًا)",
                subtitle = "كل أسلوب يغيّر القصة والألوان والموسيقى والانتقالات والسرعة"
            ) {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(GlobalFilmTemplate.entries) { tpl ->
                        val selected = settings.globalTemplateId == tpl.id
                        Column(
                            modifier = Modifier.width(148.dp).clip(RoundedCornerShape(12.dp))
                                .background(if (selected) CinemaAccentDim else CinemaSurfaceElev)
                                .border(1.dp, if (selected) CinemaAccent else CinemaBorder, RoundedCornerShape(12.dp))
                                .clickable { vm.applyGlobalTemplate(tpl) }.padding(10.dp),
                            verticalArrangement = Arrangement.spacedBy(3.dp)
                        ) {
                            Text(tpl.labelAr, fontSize = 11.sp, fontWeight = FontWeight.Bold, color = if (selected) CinemaAccentBright else CinemaText, maxLines = 1)
                            Text(tpl.philosophyAr, fontSize = 9.sp, color = CinemaMuted, maxLines = 2, lineHeight = 13.sp)
                        }
                    }
                }
            }
        }

        // Section 19: Arabic Creative Script Input
        item {
            PanelCard(
                title = "الإنتاج من وصف إبداعي بالعربية",
                subtitle = "اكتب رؤيتك وسيطابقها المخرج مع مقاطعك الفعلية ويخبرك إن نقصت لقطة"
            ) {
                OutlinedTextField(
                    value = settings.creativeScriptAr,
                    onValueChange = { vm.setCreativeScript(it) },
                    placeholder = { Text("مثال: يبدأ بهدوء مع البحر ثم لقطات الشباب ثم حركة سريعة وفي النهاية غروب دافئ", fontSize = 11.sp) },
                    minLines = 2,
                    maxLines = 4,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(10.dp)
                )
                Button(
                    onClick = { vm.applyCreativeScript() },
                    colors = ButtonDefaults.buttonColors(containerColor = CinemaSurfaceElev, contentColor = CinemaAccentBright)
                ) { Text("مطابقة الوصف مع اللقطات", fontSize = 11.sp, fontWeight = FontWeight.Bold) }
                report?.scriptMatches?.forEach { m ->
                    Text(
                        if (m.matchedClipOrder != null) "✓ «${m.clauseAr}» ← المقطع #${m.matchedClipOrder}" else "⚠ «${m.clauseAr}» — ${m.missingNoteAr}",
                        fontSize = 10.sp,
                        color = if (m.matchedClipOrder != null) CinemaSuccess else CinemaWarning
                    )
                }
            }
        }

        // Visual Links & Applied Film Rules
        report?.let { hr ->
            if (hr.visualLinks.isNotEmpty()) {
                item {
                    PanelCard(
                        title = "العلاقات البصرية وقواعد المونتاج المطبّقة",
                        subtitle = "انتقالات مبنية على تشابه الألوان واتجاه الحركة — لا مؤثرات عشوائية"
                    ) {
                        hr.visualLinks.forEach { lk ->
                            Row(
                                modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(9.dp)).background(CinemaSurfaceDeep).padding(8.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text("#${lk.fromOrder} → #${lk.toOrder} • ${lk.relationLabelAr}", fontSize = 10.sp, color = CinemaText, modifier = Modifier.weight(1f))
                                Box(modifier = Modifier.clip(RoundedCornerShape(99.dp)).background(CinemaAccentDim).padding(horizontal = 7.dp, vertical = 2.dp)) {
                                    Text(lk.rule.labelAr, fontSize = 9.sp, color = CinemaAccentBright, fontWeight = FontWeight.Bold)
                                }
                            }
                        }
                    }
                }
            }

            // 13-Question Self-Critic Report
            item {
                val cr = hr.criticReport
                PanelCard(
                    title = "تقرير الناقد السينمائي والمراجعة الذاتية",
                    subtitle = "${cr.verdictAr} • ${cr.stoppedReasonAr}",
                    action = { ScoreBadge(cr.finalScore) }
                ) {
                    Text(cr.pacingDiversityNoteAr, fontSize = 10.sp, color = CinemaAccentBright)
                    cr.iterations.forEach { itLog ->
                        Text("دورة #${itLog.round}: ${itLog.scoreBefore} → ${itLog.scoreAfter} (${itLog.fixSummaryAr})", fontSize = 10.sp, color = CinemaSuccess)
                    }
                    cr.questions.forEach { q ->
                        Row(verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(if (q.passed) "✓" else "⚠", fontSize = 11.sp, color = if (q.passed) CinemaSuccess else CinemaWarning)
                            Column {
                                Text(q.questionAr, fontSize = 11.sp, fontWeight = FontWeight.Bold, color = CinemaText)
                                Text(q.noteAr, fontSize = 10.sp, color = CinemaMuted)
                            }
                        }
                    }
                }
            }
        }

        // Controllable Optical FX (wired directly to GLSL shaders!)
        item {
            val fx = settings.shaderFx
            PanelCard(
                title = "المؤثرات البصرية السينمائية (قابلة للتحكم أو الإيقاف)",
                subtitle = "تعمل على GPU بلطف دون تشويه الوجوه"
            ) {
                LabeledSlider("Halation (توهج الفيلم الدافئ)", "${(fx.halationAmount * 100).toInt()}%", fx.halationAmount, 0f..0.45f) { vm.updateShaderFx(fx.copy(halationAmount = it)) }
                LabeledSlider("Bloom (نعومة الإضاءة)", "${(fx.bloomAmount * 100).toInt()}%", fx.bloomAmount, 0f..0.45f) { vm.updateShaderFx(fx.copy(bloomAmount = it)) }
                LabeledSlider("Lens Flare (للقطات البطلة)", "${(fx.lensFlareAmount * 100).toInt()}%", fx.lensFlareAmount, 0f..0.40f) { vm.updateShaderFx(fx.copy(lensFlareAmount = it)) }
                LabeledSlider("Depth of Field (عزل لطيف للأطراف)", "${(fx.dofSoftness * 100).toInt()}%", fx.dofSoftness, 0f..0.45f) { vm.updateShaderFx(fx.copy(dofSoftness = it)) }
                LabeledSlider("Selective Color (إبراز الألوان الغنية)", "${(fx.selectiveColorBoost * 100).toInt()}%", fx.selectiveColorBoost, 0f..0.45f) { vm.updateShaderFx(fx.copy(selectiveColorBoost = it)) }
                LabeledSlider("Highlight Roll-Off (تدرّج سينمائي للسطوع والظلال)", "${(fx.highlightRollOff * 100).toInt()}%", fx.highlightRollOff, 0f..0.85f) { vm.updateShaderFx(fx.copy(highlightRollOff = it)) }
            }
        }

        // Section 18: Multi-Slot Cinematic DNA
        item {
            PanelCard(
                title = "الهوية السينمائية الخاصة بك (Cinematic DNA)",
                subtitle = "احفظ بصمتك الخاصة لكل نوع تصوير وطبّقها بنقرة واحدة"
            ) {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(DnaCategory.entries) { cat ->
                        val saved = dnaProfiles.firstOrNull { it.category == cat }
                        Column(
                            modifier = Modifier.width(142.dp).clip(RoundedCornerShape(12.dp)).background(CinemaSurfaceElev)
                                .border(1.dp, if (saved != null) CinemaSuccess.copy(alpha = 0.5f) else CinemaBorder, RoundedCornerShape(12.dp))
                                .padding(9.dp),
                            verticalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            Text(cat.labelAr, fontSize = 11.sp, fontWeight = FontWeight.Bold, color = CinemaText)
                            Text(if (saved != null) "محفوظة (${saved.savedCount}×)" else "غير محفوظة بعد", fontSize = 9.sp, color = if (saved != null) CinemaSuccess else CinemaMuted)
                            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                TextButton(onClick = { vm.saveCurrentAsDna(cat) }, contentPadding = PaddingValues(horizontal = 6.dp, vertical = 2.dp)) {
                                    Text("حفظ", fontSize = 10.sp, color = CinemaAccentBright)
                                }
                                if (saved != null) {
                                    TextButton(onClick = { vm.applyDnaProfile(saved) }, contentPadding = PaddingValues(horizontal = 6.dp, vertical = 2.dp)) {
                                        Text("تطبيق", fontSize = 10.sp, color = CinemaSuccess)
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
