package com.cinemaai.app.ui.components

import android.net.Uri
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.MediaItem
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import com.cinemaai.app.ui.theme.*
import kotlin.math.roundToInt

@Composable
fun PanelCard(
    title: String,
    subtitle: String = "",
    action: (@Composable () -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit
) {
    Card(
        colors = CardDefaults.cardColors(containerColor = CinemaSurface),
        border = BorderStroke(1.dp, CinemaBorder),
        shape = RoundedCornerShape(18.dp)
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(title, fontWeight = FontWeight.Bold, fontSize = 14.sp, color = CinemaText)
                    if (subtitle.isNotBlank()) {
                        Text(subtitle, fontSize = 11.sp, color = CinemaMuted, lineHeight = 16.sp)
                    }
                }
                action?.invoke()
            }
            content()
        }
    }
}

@Composable
fun StatBox(value: String, label: String, modifier: Modifier = Modifier) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .background(CinemaSurfaceDeep)
            .border(1.dp, CinemaBorder, RoundedCornerShape(12.dp))
            .padding(vertical = 8.dp, horizontal = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(value, fontWeight = FontWeight.Bold, fontSize = 12.sp, color = CinemaAccentBright, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(label, fontSize = 10.sp, color = CinemaMuted, maxLines = 1)
    }
}

@Composable
fun <T> ChipGroupRow(
    label: String,
    items: List<T>,
    selected: T,
    itemLabel: (T) -> String,
    onSelect: (T) -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        if (label.isNotBlank()) Text(label, fontSize = 11.sp, color = CinemaMuted, fontWeight = FontWeight.Medium)
        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            items(items) { item ->
                val isSelected = item == selected
                FilterChip(
                    selected = isSelected,
                    onClick = { onSelect(item) },
                    label = { Text(itemLabel(item), fontSize = 11.sp, maxLines = 1) },
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = CinemaAccent.copy(alpha = 0.24f),
                        selectedLabelColor = CinemaAccentBright,
                        containerColor = CinemaSurfaceElev,
                        labelColor = CinemaText
                    ),
                    border = FilterChipDefaults.filterChipBorder(
                        enabled = true,
                        selected = isSelected,
                        borderColor = CinemaBorder,
                        selectedBorderColor = CinemaAccent.copy(alpha = 0.6f)
                    )
                )
            }
        }
    }
}

@Composable
fun LabeledSlider(
    label: String,
    valueText: String,
    value: Float,
    range: ClosedFloatingPointRange<Float> = 0f..1f,
    onValueChange: (Float) -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(label, fontSize = 12.sp, color = CinemaText)
            Text(valueText, fontSize = 11.sp, color = CinemaAccentBright, fontWeight = FontWeight.Bold)
        }
        Slider(
            value = value.coerceIn(range.start, range.endInclusive),
            onValueChange = onValueChange,
            valueRange = range,
            colors = SliderDefaults.colors(
                thumbColor = CinemaAccentBright,
                activeTrackColor = CinemaAccent,
                inactiveTrackColor = CinemaSurfaceElev
            ),
            modifier = Modifier.height(28.dp)
        )
    }
}

@Composable
fun WaveformBeatCanvas(
    peaks: List<Float>,
    beatRatios: List<Float>,
    modifier: Modifier = Modifier,
    barColor: Color = CinemaAccent,
    beatColor: Color = Color(0xFF38BDF8)
) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val count = peaks.size.coerceAtLeast(1)
        val step = w / count
        val barW = (step * 0.56f).coerceAtLeast(2f)

        peaks.forEachIndexed { idx, rawAmp ->
            val amp = rawAmp.coerceIn(0.12f, 1f)
            val bh = h * 0.78f * amp
            val x = idx * step + (step - barW) / 2f
            val y = (h - bh) / 2f
            drawRoundRect(
                color = barColor.copy(alpha = 0.35f + amp * 0.55f),
                topLeft = Offset(x, y),
                size = Size(barW, bh),
                cornerRadius = CornerRadius(barW / 2f, barW / 2f)
            )
        }

        // Beat markers overlaid cleanly on the waveform
        beatRatios.forEach { ratio ->
            val rx = (ratio.coerceIn(0f, 1f)) * w
            drawLine(
                color = beatColor.copy(alpha = 0.85f),
                start = Offset(rx, 0f),
                end = Offset(rx, h),
                strokeWidth = 2f
            )
        }
    }
}

@Composable
fun InlineVideoPlayer(uriString: String, modifier: Modifier = Modifier) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val player = remember(uriString) {
        ExoPlayer.Builder(context).build().apply {
            setMediaItem(MediaItem.fromUri(Uri.parse(uriString)))
            prepare()
            playWhenReady = false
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
        update = { it.player = player },
        modifier = modifier
    )
}

@Composable
fun ScoreBadge(score: Int) {
    val color = when {
        score >= 82 -> CinemaSuccess
        score >= 62 -> CinemaAccentBright
        else -> CinemaWarning
    }
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(99.dp))
            .background(color.copy(alpha = 0.16f))
            .border(1.dp, color.copy(alpha = 0.45f), RoundedCornerShape(99.dp))
            .padding(horizontal = 8.dp, vertical = 2.dp)
    ) {
        Text("$score/100", fontSize = 10.sp, fontWeight = FontWeight.Bold, color = color)
    }
}

fun formatDurationMs(ms: Long): String {
    val totalSec = (ms / 1000L).coerceAtLeast(0L)
    val m = totalSec / 60L
    val s = totalSec % 60L
    return if (m > 0) "${m}د ${s}ث" else "${s}ث"
}

fun formatSec(ms: Long): String = "${"%.1f".format(ms / 1000.0)}ث"

fun formatBytes(bytes: Long): String = when {
    bytes <= 0L -> "—"
    bytes >= 1024L * 1024L -> "${((bytes / (1024.0 * 1024.0)) * 10).roundToInt() / 10.0} MB"
    else -> "${(bytes / 1024L)} KB"
}
