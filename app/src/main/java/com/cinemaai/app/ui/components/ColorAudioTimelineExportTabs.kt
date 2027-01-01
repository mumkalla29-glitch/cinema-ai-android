package com.cinemaai.app.ui.components

import android.content.Intent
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.media3.common.MediaItem
import androidx.media3.exoplayer.ExoPlayer
import coil.compose.AsyncImage
import com.cinemaai.app.model.*
import com.cinemaai.app.ui.MainViewModel
import com.cinemaai.app.ui.theme.*
import java.io.File

@Composable
fun ColorAndAudioStudioTab(
    vm: MainViewModel,
    settings: ProjectSettings,
    clips: List<ClipItem>,
    musicAnalysis: MusicAnalysis?,
    onlineResults: List<OnlineMusicItem>,
    isSearchingMusic: Boolean,
    favorites: Set<String>,
    onPickMusic: () -> Unit,
    onPickCubeLut: () -> Unit
) {
    val context = LocalContext.current
    var musicQuery by remember { mutableStateOf("") }
    var onlineSource by remember { mutableStateOf("jamendo") }
    var selectedCategory by remember { mutableStateOf(MusicCategory.ALL) }
    var compareBeforeAfter by remember { mutableStateOf(false) }

    // Audio preview player (listen BEFORE choosing!)
    var previewingId by remember { mutableStateOf<String?>(null) }
    val audioPlayer = remember { ExoPlayer.Builder(context).build() }
    DisposableEffect(audioPlayer) {
        val listener = object : androidx.media3.common.Player.Listener {
            override fun onPlaybackStateChanged(playbackState: Int) {
                if (playbackState == androidx.media3.common.Player.STATE_ENDED) {
                    previewingId = null
                }
            }
            override fun onPlayerError(error: androidx.media3.common.PlaybackException) {
                previewingId = null
            }
        }
        audioPlayer.addListener(listener)
        onDispose {
            audioPlayer.removeListener(listener)
            audioPlayer.release()
        }
    }

    fun toggleAudioPreview(id: String, uri: Uri?) {
        if (uri == null) return
        try {
            if (previewingId == id) {
                audioPlayer.stop()
                previewingId = null
            } else {
                audioPlayer.stop()
                audioPlayer.setMediaItem(MediaItem.fromUri(uri))
                audioPlayer.prepare()
                audioPlayer.play()
                previewingId = id
            }
        } catch (_: Exception) {
            previewingId = null
        }
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize().padding(horizontal = 14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        contentPadding = PaddingValues(top = 6.dp, bottom = 24.dp)
    ) {
        // Section 8: Color Grading, 14+ Film Looks, Before/After & .cube LUT Import
        item {
            PanelCard(
                title = "الألوان والفلاتر السينمائية (LUT + GPU)",
                subtitle = "14+ طابع فيلمي مع توحيد الهوية اللونية وحماية ألوان البشرة",
                action = {
                    OutlinedButton(
                        onClick = onPickCubeLut,
                        shape = RoundedCornerShape(10.dp),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                    ) {
                        Text("استيراد .cube", fontSize = 11.sp, color = CinemaAccentBright)
                    }
                }
            ) {
                // REAL pixel-by-pixel Before / After 3D .cube LUT preview on first clip thumbnail!
                clips.firstOrNull()?.thumbnailPath?.let { path ->
                    val lutPreviewBmp by produceState<android.graphics.Bitmap?>(
                        initialValue = null,
                        key1 = path,
                        key2 = settings.style to settings.customLutUriString,
                        key3 = settings.lutStrength
                    ) {
                        value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                            runCatching {
                                val src = android.graphics.BitmapFactory.decodeFile(path) ?: return@runCatching null
                                val ref = if (settings.style == CinematicStyle.CUSTOM_LUT && !settings.customLutUriString.isNullOrBlank()) {
                                    settings.customLutUriString
                                } else {
                                    com.cinemaai.app.engine.LutLibraryEngine.defaultAssetLutRefForStyle(settings.style)
                                }
                                if (ref.isNullOrBlank()) return@runCatching null
                                val parsed = com.cinemaai.app.engine.LutLibraryEngine.parseLutFromRef(context, ref) ?: return@runCatching null
                                val graded = com.cinemaai.app.engine.LutLibraryEngine.applyLutToBitmapPreview(src, parsed, settings.lutStrength)
                                parsed.atlasBitmap.recycle()
                                src.recycle()
                                graded
                            }.getOrNull()
                        }
                    }
                    Box(
                        modifier = Modifier.fillMaxWidth().height(130.dp).clip(RoundedCornerShape(12.dp)).background(Color.Black)
                            .clickable { compareBeforeAfter = !compareBeforeAfter }
                    ) {
                        if (!compareBeforeAfter && lutPreviewBmp != null) {
                            androidx.compose.foundation.Image(
                                bitmap = lutPreviewBmp!!.asImageBitmap(),
                                contentDescription = "معاينة 3D LUT حقيقية",
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize()
                            )
                        } else {
                            AsyncImage(
                                model = File(path),
                                contentDescription = "معاينة قبل التلوين",
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize()
                            )
                        }
                        Box(
                            modifier = Modifier.align(Alignment.BottomStart).padding(8.dp).clip(RoundedCornerShape(99.dp))
                                .background(Color(0xCC000000)).padding(horizontal = 10.dp, vertical = 3.dp)
                        ) {
                            Text(
                                if (compareBeforeAfter) "قبل التلوين الأصلي (اضغط للمقارنة)"
                                else "بعد (3D .CUBE حقيقي): ${settings.style.labelAr} (${(settings.lutStrength * 100).toInt()}%)",
                                fontSize = 10.sp, color = CinemaAccentBright, fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }

                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(CinematicStyle.entries) { style ->
                        val selected = settings.style == style
                        Column(
                            modifier = Modifier
                                .width(134.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(if (selected) CinemaAccentDim else CinemaSurfaceElev)
                                .border(1.dp, if (selected) CinemaAccent else CinemaBorder, RoundedCornerShape(12.dp))
                                .clickable { vm.setStyle(style) }
                                .padding(9.dp),
                            verticalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            Box(
                                modifier = Modifier.fillMaxWidth().height(20.dp).clip(RoundedCornerShape(6.dp))
                                    .background(Brush.horizontalGradient(style.gradientColors.map { Color(it) }))
                            )
                            Text(
                                if (style == CinematicStyle.CUSTOM_LUT && !settings.customLutName.isNullOrBlank()) settings.customLutName!! else style.labelAr,
                                fontWeight = FontWeight.Bold, fontSize = 11.sp, color = CinemaText, maxLines = 1
                            )
                            Text(style.descAr, fontSize = 9.sp, color = CinemaMuted, maxLines = 2, lineHeight = 12.sp)
                        }
                    }
                }

                LabeledSlider(
                    label = "قوة الفلتر السينمائي / LUT",
                    valueText = "${(settings.lutStrength * 100).toInt()}%",
                    value = settings.lutStrength,
                    onValueChange = { vm.setLutStrength(it) }
                )

                Button(onClick={vm.applyProfessionalEnhancement()},modifier=Modifier.fillMaxWidth()){
                    Text("تحسين التصوير الاحترافي",fontWeight=FontWeight.Bold)
                }
                Text("تصحيح الألوان • تقليل التشويش • حدة لطيفة • تثبيت رقمي محدود",fontSize=10.sp,color=CinemaMuted)
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    item { FilterChip(selected=settings.enableStabilize,onClick={vm.setEnableStabilize(!settings.enableStabilize)},label={Text("تثبيت رقمي",fontSize=11.sp)}) }
                    item { FilterChip(selected = settings.enableColorGrading, onClick = { vm.setEnableColorGrading(!settings.enableColorGrading) }, label = { Text("تلوين تلقائي", fontSize = 11.sp) }) }
                    item { FilterChip(selected = settings.enableFilmLook, onClick = { vm.setEnableFilmLook(!settings.enableFilmLook) }, label = { Text("تظليل وحبيبات الفيلم", fontSize = 11.sp) }) }
                    item { FilterChip(selected = settings.enableCinemaBars, onClick = { vm.setEnableCinemaBars(!settings.enableCinemaBars) }, label = { Text("أشرطة 2.35:1", fontSize = 11.sp) }) }
                    item { FilterChip(selected = settings.enableSharpen, onClick = { vm.setEnableSharpen(!settings.enableSharpen) }, label = { Text("تحسين الحدة", fontSize = 11.sp) }) }
                    item { FilterChip(selected = settings.enableDenoise, onClick = { vm.setEnableDenoise(!settings.enableDenoise) }, label = { Text("تقليل الضوضاء", fontSize = 11.sp) }) }
                }
            }
        }

        // Section 5 & 6: Transitions & Smart Camera Motion
        item {
            PanelCard(
                title = "الانتقالات وحركة الكاميرا الذكية",
                subtitle = "يستخدم القطع المباشر الاحترافي ويدعم Whip Pan وLight Leak وSmooth Zoom عند الحاجة"
            ) {
                ChipGroupRow("كثافة الانتقالات", TransitionIntensity.entries, settings.transitionIntensity, { it.labelAr }, { vm.setTransitionIntensity(it) })
                LabeledSlider(
                    label = "قوة الزوم وحركة الكاميرا (مع حماية الوجوه)",
                    valueText = "${(settings.zoomIntensity * 100).toInt()}%",
                    value = settings.zoomIntensity,
                    onValueChange = { vm.setZoomIntensity(it) }
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(selected = settings.enableCameraMotion, onClick = { vm.setEnableCameraMotion(!settings.enableCameraMotion) }, label = { Text("حركة كاميرا ذكية", fontSize = 11.sp) })
                    FilterChip(selected = settings.enableBeatSync, onClick = { vm.setEnableBeatSync(!settings.enableBeatSync) }, label = { Text("مزامنة النبضات Beat Sync", fontSize = 11.sp) })
                }
            }
        }

        // Section 9 & 10: V12.2 Categorized Built-in Licensed Music Library (19 tracks in 6 sections!)
        item {
            val allBuiltIn = BuiltinMusicTrack.entries.filter { it != BuiltinMusicTrack.CUSTOM }
            val filteredTracks = when (selectedCategory) {
                MusicCategory.ALL -> allBuiltIn
                MusicCategory.FAVORITES -> allBuiltIn.filter { it.id in favorites }
                else -> allBuiltIn.filter { it.category == selectedCategory || it == BuiltinMusicTrack.NONE }
            }
            PanelCard(
                title = "مكتبة الموسيقى الداخلية الجاهزة (19 مقطعًا مرخّصًا)",
                subtitle = musicAnalysis?.let {
                    "الإيقاع المكتشف: ${it.bpm} نبضة/د • ${it.beatTimestampsMs.size} نبضة • ${if (it.analyzedRealPcm) "تحليل صوتي حقيقي" else "شبكة إيقاعية"}"
                } ?: "أقسام: زواجات، طبيعة، سفر، حماسي، هادئ، وموسيقى تركية — تعمل بدون إنترنت"
            ) {
                musicAnalysis?.let { ma ->
                    val dur = ma.durationMs.coerceAtLeast(1000L).toFloat()
                    WaveformBeatCanvas(
                        peaks = ma.waveformPeaks,
                        beatRatios = ma.downbeatTimestampsMs.map { it / dur },
                        modifier = Modifier.fillMaxWidth().height(46.dp).clip(RoundedCornerShape(10.dp)).background(CinemaSurfaceDeep).padding(horizontal = 6.dp, vertical = 4.dp)
                    )
                }

                // 6 Categories + All + Favorites
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(MusicCategory.entries.size) { ci ->
                        val cat = MusicCategory.entries[ci]
                        val count = when (cat) {
                            MusicCategory.ALL -> allBuiltIn.count { it != BuiltinMusicTrack.NONE }
                            MusicCategory.FAVORITES -> allBuiltIn.count { it.id in favorites }
                            else -> allBuiltIn.count { it.category == cat }
                        }
                        FilterChip(
                            selected = selectedCategory == cat,
                            onClick = { selectedCategory = cat },
                            label = { Text("${cat.labelAr} ($count)", fontSize = 11.sp, fontWeight = if (selectedCategory == cat) FontWeight.Bold else FontWeight.Normal) }
                        )
                    }
                }

                if (filteredTracks.isEmpty()) {
                    Text(
                        if (selectedCategory == MusicCategory.FAVORITES) "لا توجد مقاطع في المفضلة بعد — اضغط أيقونة القلب بجانب أي مقطع لحفظه." else "لا توجد مقاطع في هذا القسم.",
                        fontSize = 11.sp,
                        color = CinemaMuted
                    )
                }

                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    filteredTracks.forEach { track ->
                        val selected = settings.musicTrack == track
                        val isFav = track.id in favorites
                        val isPlaying = previewingId == track.id
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(11.dp))
                                .background(if (selected) CinemaAccentDim else CinemaSurfaceElev)
                                .border(1.dp, if (selected) CinemaAccent else CinemaBorder, RoundedCornerShape(11.dp))
                                .clickable { vm.selectBuiltinMusic(track) }
                                .padding(horizontal = 10.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            if (track.rawResName.isNotBlank()) {
                                val resId = context.resources.getIdentifier(track.rawResName, "raw", context.packageName)
                                IconButton(
                                    onClick = {
                                        if (resId != 0) toggleAudioPreview(track.id, Uri.parse("android.resource://${context.packageName}/$resId"))
                                    },
                                    modifier = Modifier.size(34.dp).clip(androidx.compose.foundation.shape.CircleShape).background(if (isPlaying) CinemaAccent else CinemaSurfaceDeep)
                                ) {
                                    Icon(
                                        if (isPlaying) Icons.Rounded.Stop else Icons.Rounded.PlayArrow,
                                        contentDescription = "معاينة",
                                        tint = if (isPlaying) Color(0xFF101216) else CinemaAccentBright,
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                            }
                            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Text(track.labelAr, modifier = Modifier.weight(1f, fill = false), fontSize = 12.sp, fontWeight = FontWeight.Bold, color = if (selected) CinemaAccentBright else CinemaText, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    if (track != BuiltinMusicTrack.NONE) {
                                        Box(modifier = Modifier.clip(RoundedCornerShape(5.dp)).background(CinemaSurfaceDeep).padding(horizontal = 5.dp, vertical = 1.dp)) {
                                            Text(track.category.labelAr, fontSize = 8.sp, color = CinemaAccentBright)
                                        }
                                    }
                                }
                                Text(
                                    buildString {
                                        append(track.moodAr)
                                        if (track.bpmHint > 0) append(" • ~${track.bpmHint} BPM")
                                        if (track.durationHintSec > 0) append(" • ${track.durationHintSec} ث")
                                    },
                                    fontSize = 9.sp,
                                    color = CinemaMuted
                                )
                                Text(track.licenseInfoAr, fontSize = 8.sp, color = CinemaSuccess.copy(alpha = 0.85f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            if (selected) {
                                Text("مُختار ✓", fontSize = 9.sp, fontWeight = FontWeight.ExtraBold, color = CinemaAccentBright)
                            }
                            IconButton(onClick = { vm.toggleFavoriteTrack(track.id) }, modifier = Modifier.size(28.dp)) {
                                Icon(
                                    if (isFav) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                                    contentDescription = "مفضلة", tint = if (isFav) CinemaDanger else CinemaMuted, modifier = Modifier.size(16.dp)
                                )
                            }
                        }
                    }
                }
            }
        }

        // V12.2: SEPARATE dedicated card that genuinely opens the Android Phone Files Picker!
        item {
            val isPhoneMusicSelected = settings.musicTrack == BuiltinMusicTrack.CUSTOM && !settings.musicUriString.isNullOrBlank()
            PanelCard(
                title = "اختيار ملف صوت من ملفات الهاتف",
                subtitle = "يفتح متصفح ملفات الهاتف فعليًا (MP3 / M4A / WAV / AAC / OGG) ويحفظ نسخة آمنة داخل المشروع مع مزامنة الإيقاع"
            ) {
                Button(
                    onClick = onPickMusic,
                    modifier = Modifier.fillMaxWidth().height(46.dp),
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = CinemaAccent, contentColor = Color(0xFF101216))
                ) {
                    Icon(Icons.Rounded.AudioFile, contentDescription = null, modifier = Modifier.size(19.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("فتح ملفات الهاتف لاختيار ملف صوت", fontWeight = FontWeight.ExtraBold, fontSize = 12.sp)
                }

                if (isPhoneMusicSelected) {
                    val customUri = remember(settings.musicUriString) { runCatching { Uri.parse(settings.musicUriString) }.getOrNull() }
                    val isPlayingCustom = previewingId == "phone_custom"
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(11.dp))
                            .background(CinemaAccentDim)
                            .border(1.dp, CinemaAccent, RoundedCornerShape(11.dp))
                            .padding(horizontal = 10.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        IconButton(
                            onClick = { toggleAudioPreview("phone_custom", customUri) },
                            modifier = Modifier.size(34.dp).clip(androidx.compose.foundation.shape.CircleShape).background(if (isPlayingCustom) CinemaAccent else CinemaSurfaceDeep)
                        ) {
                            Icon(
                                if (isPlayingCustom) Icons.Rounded.Stop else Icons.Rounded.PlayArrow,
                                contentDescription = "معاينة الملف المستورد",
                                tint = if (isPlayingCustom) Color(0xFF101216) else CinemaAccentBright,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(settings.musicTitle ?: "ملف صوت من الهاتف", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = CinemaAccentBright, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(settings.musicLicenseAr, fontSize = 9.sp, color = CinemaSuccess)
                        }
                        TextButton(onClick = {
                            if (previewingId == "phone_custom") {
                                audioPlayer.stop()
                                previewingId = null
                            }
                            vm.selectBuiltinMusic(BuiltinMusicTrack.EPIC_HORIZON)
                        }) {
                            Text("إزالة", fontSize = 10.sp, color = CinemaDanger)
                        }
                    }
                }

                HorizontalDivider(color = CinemaBorder)
                Text("بحث في مكتبات مرخّصة أونلاين (يتطلب مفتاح API مجاني)", fontSize = 11.sp, color = CinemaMuted)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    FilterChip(selected = onlineSource == "jamendo", onClick = { onlineSource = "jamendo" }, label = { Text("موسيقى مرخّصة (Jamendo)", fontSize = 10.sp) })
                    FilterChip(selected = onlineSource == "freesound", onClick = { onlineSource = "freesound" }, label = { Text("مؤثرات (Freesound)", fontSize = 10.sp) })
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(
                        value = musicQuery,
                        onValueChange = { musicQuery = it },
                        placeholder = { Text("سينمائي، أعراس، طبيعة، تركي...", fontSize = 11.sp) },
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(10.dp)
                    )
                    Button(
                        onClick = { vm.searchOnlineMusic(onlineSource, musicQuery) },
                        enabled = !isSearchingMusic,
                        shape = RoundedCornerShape(10.dp)
                    ) { Text(if (isSearchingMusic) "..." else "بحث", fontSize = 12.sp) }
                }
                onlineResults.forEach { item ->
                    Row(
                        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(CinemaSurfaceDeep).padding(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        IconButton(onClick = { toggleAudioPreview(item.id, Uri.parse(item.streamUrl)) }, modifier = Modifier.size(28.dp)) {
                            Icon(if (previewingId == item.id) Icons.Rounded.Stop else Icons.Rounded.PlayArrow, contentDescription = null, tint = CinemaAccentBright)
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text("${item.title} — ${item.artist}", fontSize = 11.sp, color = CinemaText, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text("${item.source} • ${item.licenseLabel}", fontSize = 9.sp, color = if (item.commercialAllowed) CinemaSuccess else CinemaWarning)
                        }
                        TextButton(onClick = { vm.selectOnlineMusic(item) }) { Text("اختيار", fontSize = 11.sp, color = CinemaAccentBright) }
                    }
                }
            }
        }

        // Section 11: Independent AI Sound Design Mixers
        item {
            PanelCard(
                title = "هندسة الصوت والمسارات المستقلة",
                subtitle = "DSP حقيقي: تقليل ضوضاء الرياح، وضوح الكلام، Ducking، ومحدد يمنع التشويش"
            ) {
                LabeledSlider("مسار الموسيقى", "${(settings.musicVolume * 100).toInt()}%", settings.musicVolume) { vm.setMusicVolume(it) }
                LabeledSlider("مسار الصوت الأصلي", "${(settings.originalVolume * 100).toInt()}%", settings.originalVolume) { vm.setOriginalVolume(it) }
                LabeledSlider("مسار المؤثرات (Whoosh/Riser/Impact)", "${(settings.sfxVolume * 100).toInt()}%", settings.sfxVolume) { vm.setSfxVolume(it) }
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    item { FilterChip(selected = !settings.keepOriginalAudio, onClick = { vm.setKeepOriginalAudio(false) }, label = { Text("كتم 100% (موسيقى فقط)", fontSize = 11.sp) }) }
                    item { FilterChip(selected = settings.keepOriginalAudio && settings.autoMuteNonDialogue, onClick = { vm.setKeepOriginalAudio(true); vm.setAutoMuteNonDialogue(true) }, label = { Text("ذكي (حوار فقط + كتم الطبيعة)", fontSize = 11.sp) }) }
                    item { FilterChip(selected = settings.keepOriginalAudio && !settings.autoMuteNonDialogue, onClick = { vm.setKeepOriginalAudio(true); vm.setAutoMuteNonDialogue(false) }, label = { Text("إبقاء كل الأصوات الأصلية", fontSize = 11.sp) }) }
                    item { FilterChip(selected = settings.enableAudioDucking, onClick = { vm.setEnableAudioDucking(!settings.enableAudioDucking) }, label = { Text("خفض الموسيقى أثناء الكلام", fontSize = 11.sp) }) }
                    item { FilterChip(selected = settings.enableWindReduction, onClick = { vm.setEnableWindReduction(!settings.enableWindReduction) }, label = { Text("تقليل الرياح", fontSize = 11.sp) }) }
                }
            }
        }
    }
}

@Composable
fun TimelineStudioTab(
    vm: MainViewModel,
    clips: List<ClipItem>,
    plan: EditPlan?,
    settings: ProjectSettings,
    musicAnalysis: MusicAnalysis?,
    canUndo: Boolean,
    canRedo: Boolean,
    onRequestProxyPreview: () -> Unit
) {
    var editingShot by remember { mutableStateOf<ClipEditDecision?>(null) }

    LazyColumn(
        modifier = Modifier.fillMaxSize().padding(horizontal = 14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        contentPadding = PaddingValues(top = 6.dp, bottom = 24.dp)
    ) {
        // Multi-Track Visual Timeline
        item {
            PanelCard(
                title = "محرر التايم لاين متعدد المسارات",
                subtitle = plan?.let { "إجمالي ${formatDurationMs(it.totalDurationMs)} • ${it.clips.size} لقطات • اضغط أي لقطة لتعديلها" } ?: "اضغط «تحليل وبناء القصة» أولًا لتجهيز التايم لاين",
                action = {
                    Row {
                        IconButton(onClick = { vm.undoTimelineEdit() }, enabled = canUndo, modifier = Modifier.size(32.dp)) {
                            Icon(Icons.Rounded.Undo, contentDescription = "تراجع", tint = if (canUndo) CinemaText else CinemaBorderStrong)
                        }
                        IconButton(onClick = { vm.redoTimelineEdit() }, enabled = canRedo, modifier = Modifier.size(32.dp)) {
                            Icon(Icons.Rounded.Redo, contentDescription = "إعادة", tint = if (canRedo) CinemaText else CinemaBorderStrong)
                        }
                    }
                }
            ) {
                if (plan == null) {
                    Button(
                        onClick = { vm.analyzeAndPlanOnly() },
                        enabled = clips.isNotEmpty(),
                        shape = RoundedCornerShape(11.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = CinemaAccent, contentColor = Color(0xFF101216))
                    ) { Text("بناء التايم لاين الآن", fontWeight = FontWeight.Bold) }
                } else {
                    // Track 1: Video Strip
                    Text("مسار الفيديو (${plan.clips.size} لقطات)", fontSize = 10.sp, color = CinemaMuted)
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(plan.clips) { shot ->
                            Column(
                                modifier = Modifier
                                    .width(104.dp)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(CinemaSurfaceElev)
                                    .border(1.dp, CinemaAccent.copy(alpha = 0.45f), RoundedCornerShape(10.dp))
                                    .clickable { editingShot = shot }
                                    .padding(4.dp),
                                verticalArrangement = Arrangement.spacedBy(3.dp)
                            ) {
                                Box(modifier = Modifier.fillMaxWidth().height(54.dp).clip(RoundedCornerShape(6.dp)).background(Color.Black)) {
                                    shot.thumbnailPath?.let { p ->
                                        AsyncImage(model = File(p), contentDescription = shot.shotLabelAr, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                                    }
                                    Text(
                                        "${shot.speed}×",
                                        fontSize = 8.sp, color = Color.White, fontWeight = FontWeight.Bold,
                                        modifier = Modifier.align(Alignment.TopEnd).background(Color(0xBB000000)).padding(horizontal = 3.dp)
                                    )
                                    Text(
                                        formatSec(shot.effectiveDurationMs),
                                        fontSize = 8.sp, color = CinemaAccentBright,
                                        modifier = Modifier.align(Alignment.BottomStart).background(Color(0xBB000000)).padding(horizontal = 3.dp)
                                    )
                                }
                                Text(shot.storyRole.labelAr, fontSize = 9.sp, color = CinemaText, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(shot.transitionKind.labelAr, fontSize = 8.sp, color = CinemaMuted, maxLines = 1)
                            }
                        }
                    }

                    // Track 2: Music Waveform + Beat Markers
                    Text("مسار الموسيقى + علامات النبض (${plan.musicBpm} BPM)", fontSize = 10.sp, color = CinemaMuted)
                    val peaks = musicAnalysis?.waveformPeaks ?: plan.waveformPeaks.ifEmpty { List(48) { 0.45f } }
                    val dur = (musicAnalysis?.durationMs ?: plan.totalDurationMs).coerceAtLeast(1000L).toFloat()
                    val beats = (musicAnalysis?.downbeatTimestampsMs ?: emptyList()).map { it / dur }
                    WaveformBeatCanvas(
                        peaks = peaks,
                        beatRatios = beats,
                        modifier = Modifier.fillMaxWidth().height(42.dp).clip(RoundedCornerShape(8.dp)).background(CinemaSurfaceDeep).padding(4.dp)
                    )

                    // Track 3: SFX Markers
                    if (plan.sfxCues.isNotEmpty()) {
                        Text("مسار المؤثرات الصوتية (${plan.sfxCues.size})", fontSize = 10.sp, color = CinemaMuted)
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            items(plan.sfxCues) { cue ->
                                Box(modifier = Modifier.clip(RoundedCornerShape(99.dp)).background(Color(0x2838BDF8)).padding(horizontal = 8.dp, vertical = 3.dp)) {
                                    Text("${cue.labelAr} @ ${formatSec(cue.timestampMs)}", fontSize = 9.sp, color = Color(0xFF7DD3FC))
                                }
                            }
                        }
                    }

                    Button(
                        onClick = onRequestProxyPreview,
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(11.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = CinemaSurfaceElev, contentColor = CinemaAccentBright)
                    ) {
                        Icon(Icons.Rounded.FastForward, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("معاينة سريعة للمونتاج (Proxy 480p)", fontWeight = FontWeight.Bold, fontSize = 12.sp)
                    }
                }
            }
        }

        // Section 17: Arabic RTL Titles, Intro, Outro & Photographer Watermark
        item {
            val t = settings.titleOverlay
            PanelCard(
                title = "النصوص والعناوين العربية (RTL)",
                subtitle = "تُدمج فعليًا داخل الفيديو بدقة عالية — لا نُنشئ أي أسماء أو تواريخ غير مؤكدة",
                action = {
                    Switch(checked = t.enabled, onCheckedChange = { vm.updateTitleOverlay(t.copy(enabled = it)) })
                }
            ) {
                if (t.enabled) {
                    OutlinedTextField(
                        value = t.introTitle,
                        onValueChange = { vm.updateTitleOverlay(t.copy(introTitle = it)) },
                        label = { Text("عنوان المقدمة (مثال: حفل زفاف أو اسم الرحلة)", fontSize = 11.sp) },
                        singleLine = true, modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(10.dp)
                    )
                    OutlinedTextField(
                        value = t.introSubtitle,
                        onValueChange = { vm.updateTitleOverlay(t.copy(introSubtitle = it)) },
                        label = { Text("عنوان فرعي (المكان / التاريخ / أسماء العروسين)", fontSize = 11.sp) },
                        singleLine = true, modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(10.dp)
                    )
                    OutlinedTextField(
                        value = t.outroText,
                        onValueChange = { vm.updateTitleOverlay(t.copy(outroText = it)) },
                        label = { Text("خاتمة سينمائية (اختياري)", fontSize = 11.sp) },
                        singleLine = true, modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(10.dp)
                    )
                    OutlinedTextField(
                        value = t.watermarkText,
                        onValueChange = { vm.updateTitleOverlay(t.copy(watermarkText = it)) },
                        label = { Text("توقيع / شعار المصور النصي (أعلى الشاشة)", fontSize = 11.sp) },
                        singleLine = true, modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(10.dp)
                    )
                }
            }
        }
    }

    // Shot Editor Modal
    editingShot?.let { shot ->
        var speed by remember(shot) { mutableStateOf(shot.speed) }
        var trans by remember(shot) { mutableStateOf(shot.transitionKind) }
        var zoomEnd by remember(shot) { mutableStateOf(shot.zoomEnd) }
        AlertDialog(
            onDismissRequest = { editingShot = null },
            containerColor = CinemaSurfaceElev,
            title = { Text("تعديل ${shot.shotLabelAr}", color = CinemaText, fontSize = 15.sp, fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("السبب: ${shot.selectionReasonAr}", fontSize = 11.sp, color = CinemaMuted)
                    LabeledSlider("سرعة اللقطة", "${"%.2f".format(speed)}×", speed, 0.5f..1.8f) { speed = it }
                    LabeledSlider("الزوم النهائي", "${"%.2f".format(zoomEnd)}×", zoomEnd, 1.0f..1.30f) { zoomEnd = it }
                    ChipGroupRow("الانتقال", TransitionKind.entries, trans, { it.labelAr }, { trans = it })
                }
            },
            confirmButton = {
                Button(onClick = {
                    vm.updateShotInTimeline(shot.shotIndex) { cur ->
                        cur.copy(speed = speed, speedRamp=emptyList(), zoomEnd = zoomEnd, transitionKind = trans, userLockedTrim = true)
                    }
                    editingShot = null
                }, colors = ButtonDefaults.buttonColors(containerColor = CinemaAccent, contentColor = Color.Black)) {
                    Text("حفظ التعديل")
                }
            },
            dismissButton = { TextButton(onClick = { editingShot = null }) { Text("إلغاء", color = CinemaMuted) } }
        )
    }
}

@Composable
fun ExportAndProfileStudioTab(
    vm: MainViewModel,
    settings: ProjectSettings,
    userStyle: UserEditingStyleProfile,
    hasGeminiKey: Boolean,
    hasJamendoKey: Boolean,
    hasFreesoundKey: Boolean,
    lastResult: ExportResult?,
    lastPlanJson: String
) {
    val context = LocalContext.current
    var showJson by remember { mutableStateOf(false) }
    var showAudit by remember { mutableStateOf(true) }
    var showOtio by remember { mutableStateOf(false) }
    var geminiDraft by remember { mutableStateOf("") }
    var jamendoDraft by remember { mutableStateOf("") }
    var freesoundDraft by remember { mutableStateOf("") }

    LazyColumn(
        modifier = Modifier.fillMaxSize().padding(horizontal = 14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        contentPadding = PaddingValues(top = 6.dp, bottom = 24.dp)
    ) {
        // Export Result Card
        lastResult?.let { res ->
            item {
                PanelCard(
                    title = if (res.isProxy) "معاينة سريعة Proxy جاهزة" else "تم حفظ الفيلم النهائي في المعرض!",
                    subtitle = "Movies/CinemaAI/${res.fileName}"
                ) {
                    InlineVideoPlayer(uriString = res.galleryUriString, modifier = Modifier.fillMaxWidth().height(230.dp).clip(RoundedCornerShape(12.dp)))
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        StatBox(formatDurationMs(res.durationMs), "المدة", Modifier.weight(1f))
                        StatBox("${res.width}×${res.height}", "الدقة", Modifier.weight(1f))
                        StatBox(formatBytes(res.sizeBytes), "الحجم", Modifier.weight(1f))
                    }
                    res.verificationReport?.let { ver ->
                        Box(
                            modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp))
                                .background((if (ver.verified) CinemaSuccess else CinemaWarning).copy(alpha = 0.14f))
                                .padding(9.dp)
                        ) {
                            Text(ver.summaryAr, fontSize = 10.sp, fontWeight = FontWeight.Bold, color = if (ver.verified) CinemaSuccess else CinemaWarning)
                        }
                        if (ver.musicTrackUsedAr.isNotBlank() || !ver.lutRefUsed.isNullOrBlank()) {
                            val rmsText = if (ver.exportAudioRmsStart >= 0f) {
                                "\nاستمرارية الموسيقى داخل MP4 (RMS 15%/50%/85%): ${"%.2f".format(ver.exportAudioRmsStart)} / ${"%.2f".format(ver.exportAudioRmsMid)} / ${"%.2f".format(ver.exportAudioRmsEnd)} ${if (ver.exportAudioContinuousVerified) "✓ متصلة" else "⚠ منخفضة"}"
                            } else ""
                            val origText = if (ver.originalAudioTrackRemoved) "\nالصوت الأصلي: محذوف كليًا من الملف النهائي 100% ✓" else "\nالصوت الأصلي: مكتوم ${ver.mutedShotsCount} / حوار ${ver.keptDialogueShotsCount}"
                            Text(
                                "الموسيقى: ${ver.musicTrackUsedAr}$origText$rmsText\nLUT الفعلي: ${ver.lutRefUsed ?: "GLSL"}${if (ver.colorDeltaMeasured >= 0f) " • قياس السطوع: ${"%.1f".format(ver.rawAvgLuma)}→${"%.1f".format(ver.exportAvgLuma)} | التشبع: ${"%.1f".format(ver.rawAvgSat)}→${"%.1f".format(ver.exportAvgSat)}" else ""}",
                                fontSize = 10.sp, color = CinemaMuted, lineHeight = 14.sp
                            )
                        }
                    }
                    Text(
                        "البصمة المنفَّذة: ${res.plan.appliedDnaLabelAr} • إعادة ترتيب ذكية: ${if (res.plan.reorderedFromImport) "نعم ✓" else "متسلسل"} • لقطات فرعية مستخرجة: +${res.plan.multiShotCount} • EDL: #${res.plan.edlHash}",
                        fontSize = 10.sp, color = CinemaAccentBright, lineHeight = 14.sp
                    )
                    if (res.plan.appliedAcademySourcesAr.isNotEmpty()) {
                        Text("مراجع المدرسة المطبَّقة: ${res.plan.appliedAcademySourcesAr.joinToString(" • ")}", fontSize = 10.sp, color = CinemaSuccess)
                    }
                    Text(res.plan.privacyNoteAr, fontSize = 11.sp, color = CinemaSuccess)
                    Text(res.plan.directorSummaryAr, fontSize = 11.sp, color = CinemaMuted)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                        Button(
                            onClick = {
                                val share = Intent(Intent.ACTION_SEND).apply {
                                    type = "video/mp4"
                                    putExtra(Intent.EXTRA_STREAM, Uri.parse(res.galleryUriString))
                                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                }
                                context.startActivity(Intent.createChooser(share, "مشاركة الفيديو"))
                            },
                            modifier = Modifier.weight(1f),
                            colors = ButtonDefaults.buttonColors(containerColor = CinemaAccent, contentColor = Color.Black)
                        ) {
                            Icon(Icons.Rounded.Share, contentDescription = null, modifier = Modifier.size(15.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("مشاركة", fontWeight = FontWeight.Bold, fontSize = 11.sp)
                        }
                        OutlinedButton(onClick = { showAudit = !showAudit }, contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)) {
                            Text(if (showAudit) "إخفاء السجل" else "سجل", fontSize = 10.sp)
                        }
                        OutlinedButton(onClick = { showOtio = !showOtio }, contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)) {
                            Text("جدول زمني", fontSize = 10.sp)
                        }
                        OutlinedButton(onClick = { showJson = !showJson }, contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)) {
                            Text("قرارات", fontSize = 10.sp)
                        }
                    }
                    if (showAudit && !res.verificationReport?.renderAuditLogAr.isNullOrBlank()) {
                        Box(modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(CinemaSurfaceDeep).padding(10.dp)) {
                            Text(res.verificationReport?.renderAuditLogAr.orEmpty(), fontSize = 9.sp, color = CinemaAccentBright, lineHeight = 13.sp)
                        }
                    }
                    if (showOtio) {
                        val otioText = remember(res.plan.edlHash) {
                            com.cinemaai.app.engine.OpenTimelineExporter.exportOtioJson(res.plan)
                        }
                        Box(modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(CinemaSurfaceDeep).padding(10.dp)) {
                            Text(otioText, fontSize = 9.sp, color = CinemaSuccess, lineHeight = 13.sp)
                        }
                    }
                    if (showJson && lastPlanJson.isNotBlank()) {
                        Box(modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(CinemaSurfaceDeep).padding(10.dp)) {
                            Text(lastPlanJson, fontSize = 9.sp, color = CinemaMuted, lineHeight = 13.sp)
                        }
                    }
                }
            }
        }

        // Export Settings & Multi-Version One-Tap Export
        item {
            PanelCard(
                title = "إعدادات التصدير النهائي",
                subtitle = "H.264 / AAC MP4 متوافق مع أندرويد وآيفون ويوتيوب وإنستغرام"
            ) {
                ChipGroupRow("الجودة", ExportQuality.entries, settings.quality, { it.labelAr }, { vm.setQuality(it) })
                ChipGroupRow("نسبة العرض", AspectChoice.entries, settings.aspectChoice, { it.labelAr }, { vm.setAspect(it) })
                ChipGroupRow("معدل الإطارات", ExportFpsChoice.entries, settings.fpsChoice, { it.labelAr }, { vm.setFpsChoice(it) })
                Spacer(Modifier.height(4.dp))
                Text("تصدير نسخة بديلة بنقرة واحدة:", fontSize = 11.sp, color = CinemaMuted)
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(ExportVersionPreset.entries) { preset ->
                        AssistChip(
                            onClick = { vm.createVideo(versionOverride = preset) },
                            label = { Text(preset.labelAr, fontSize = 10.sp) }
                        )
                    }
                }
            }
        }

        // Section 18: My Editing Style (Learned Photographer Taste)
        item {
            PanelCard(
                title = "أسلوبي الشخصي (My Editing Style)",
                subtitle = "يتعلّم التطبيق ذوقك تدريجيًا من مشاريعك السابقة بموافقتك فقط",
                action = {
                    Switch(checked = userStyle.learningEnabled, onCheckedChange = { vm.setStyleLearningEnabled(it) })
                }
            ) {
                Text(
                    "عدد المشاريع المتعلَّم منها: ${userStyle.sampleCount} • النمط المفضل: ${ProductionMode.fromId(userStyle.preferredModeId).labelAr} • الألوان: ${CinematicStyle.fromId(userStyle.preferredStyleId).labelAr} • متوسط اللقطة: ${"%.1f".format(userStyle.avgShotLengthSec)}ث",
                    fontSize = 11.sp, color = CinemaMuted, lineHeight = 16.sp
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = { vm.applyUserStyleProfile() },
                        colors = ButtonDefaults.buttonColors(containerColor = CinemaSurfaceElev, contentColor = CinemaAccentBright)
                    ) { Text("تطبيق أسلوبي الآن", fontSize = 11.sp) }
                    TextButton(onClick = { vm.resetUserStyleProfile() }) { Text("إعادة ضبط", fontSize = 11.sp, color = CinemaDanger) }
                }
            }
        }

        // Privacy & Encrypted Optional External API Keys Vault
        item {
            PanelCard(
                title = "الخصوصية ومفاتيح الذكاء الاصطناعي (مشفّرة)",
                subtitle = "تُحفظ المفاتيح محليًا مشفّرةً بـ Android Keystore ولا تُرفع فيديوهاتك الكاملة أبدًا"
            ) {
                Row(verticalAlignment = Alignment.Top, modifier = Modifier.clickable { vm.setAllowGemini(!settings.allowGeminiAnalysis) }) {
                    Checkbox(checked = settings.allowGeminiAnalysis, onCheckedChange = { vm.setAllowGemini(it) })
                    Text(
                        "السماح لـ Gemini بتحليل صور مصغّرة فقط (320px) لتحسين الإخراج. بدون موافقتك يعمل التطبيق 100% محليًا ومجانًا.",
                        fontSize = 11.sp, color = CinemaMuted, lineHeight = 16.sp, modifier = Modifier.padding(top = 10.dp)
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(
                        value = geminiDraft, onValueChange = { geminiDraft = it },
                        placeholder = { Text(if (hasGeminiKey) "مفتاح Gemini محفوظ ✓" else "Gemini API Key", fontSize = 11.sp) },
                        visualTransformation = PasswordVisualTransformation(), singleLine = true, modifier = Modifier.weight(1f), shape = RoundedCornerShape(10.dp)
                    )
                    Button(onClick = { vm.saveGeminiKey(geminiDraft); geminiDraft = "" }) { Text("حفظ", fontSize = 11.sp) }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(
                        value = jamendoDraft, onValueChange = { jamendoDraft = it },
                        placeholder = { Text(if (hasJamendoKey) "Jamendo محفوظ ✓" else "Jamendo Client ID (اختياري)", fontSize = 11.sp) },
                        visualTransformation = PasswordVisualTransformation(), singleLine = true, modifier = Modifier.weight(1f), shape = RoundedCornerShape(10.dp)
                    )
                    Button(onClick = { vm.saveServiceKey("jamendo", jamendoDraft); jamendoDraft = "" }) { Text("حفظ", fontSize = 11.sp) }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(
                        value = freesoundDraft, onValueChange = { freesoundDraft = it },
                        placeholder = { Text(if (hasFreesoundKey) "Freesound محفوظ ✓" else "Freesound Token (اختياري)", fontSize = 11.sp) },
                        visualTransformation = PasswordVisualTransformation(), singleLine = true, modifier = Modifier.weight(1f), shape = RoundedCornerShape(10.dp)
                    )
                    Button(onClick = { vm.saveServiceKey("freesound", freesoundDraft); freesoundDraft = "" }) { Text("حفظ", fontSize = 11.sp) }
                }
            }
        }
    }
}
