package com.prism.downloadmanager.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Android
import androidx.compose.material.icons.rounded.AudioFile
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.FolderZip
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.InsertDriveFile
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.prism.downloadmanager.data.DownloadStatus
import com.prism.downloadmanager.data.SegmentState
import com.prism.downloadmanager.data.SpeedSample
import com.prism.downloadmanager.ui.theme.LocalPrismColors
import com.prism.downloadmanager.util.Formatters

fun iconForCategory(categoryId: String): ImageVector = when (categoryId) {
    "video" -> Icons.Rounded.Movie
    "music" -> Icons.Rounded.AudioFile
    "documents" -> Icons.Rounded.Description
    "programs" -> Icons.Rounded.Android
    "compressed" -> Icons.Rounded.FolderZip
    "images" -> Icons.Rounded.Image
    else -> Icons.Rounded.InsertDriveFile
}

@Composable
fun CategoryIconTile(
    categoryId: String,
    size: Dp = 42.dp
) {
    val colors = LocalPrismColors.current
    val tint = colors.colorForCategory(categoryId)
    Box(
        modifier = Modifier
            .size(size)
            .clip(RoundedCornerShape(12.dp))
            .background(tint.copy(alpha = 0.14f))
            .border(1.dp, tint.copy(alpha = 0.25f), RoundedCornerShape(12.dp)),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = iconForCategory(categoryId),
            contentDescription = categoryId,
            tint = tint,
            modifier = Modifier.size(size * 0.52f)
        )
    }
}

@Composable
fun StatusBadge(status: DownloadStatus) {
    val colors = LocalPrismColors.current
    val (label, tint) = when (status) {
        DownloadStatus.DOWNLOADING -> "Downloading" to colors.accent
        DownloadStatus.PROBING -> "Connecting" to colors.info
        DownloadStatus.COMPLETED -> "Completed" to colors.success
        DownloadStatus.PAUSED -> "Paused" to colors.warning
        DownloadStatus.FAILED -> "Error" to colors.danger
        DownloadStatus.QUEUED -> "Queued" to colors.neutral
        DownloadStatus.SCHEDULED -> "Scheduled" to colors.info
    }
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(6.dp))
            .background(tint.copy(alpha = 0.14f))
            .border(0.5.dp, tint.copy(alpha = 0.3f), RoundedCornerShape(6.dp))
            .padding(horizontal = 7.dp, vertical = 2.dp)
    ) {
        Text(
            text = label,
            color = tint,
            fontSize = 10.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1
        )
    }
}

/**
 * Signature Prism gradient progress bar (one beam, many rays).
 */
@Composable
fun PrismProgressBar(
    progress: Float,
    status: DownloadStatus,
    modifier: Modifier = Modifier,
    height: Dp = 5.dp
) {
    val colors = LocalPrismColors.current
    val clamped = progress.coerceIn(0f, 1f)
    val brush = when (status) {
        DownloadStatus.COMPLETED -> Brush.horizontalGradient(listOf(colors.success, colors.success))
        DownloadStatus.FAILED -> Brush.horizontalGradient(listOf(colors.danger, colors.danger))
        DownloadStatus.PAUSED -> Brush.horizontalGradient(listOf(colors.warning, colors.warning))
        else -> Brush.horizontalGradient(listOf(colors.accentSolid, colors.accent, colors.accent2))
    }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(height)
            .clip(RoundedCornerShape(999.dp))
            .background(colors.trackBg)
    ) {
        if (clamped > 0f) {
            Box(
                modifier = Modifier
                    .fillMaxWidth(clamped)
                    .height(height)
                    .clip(RoundedCornerShape(999.dp))
                    .background(brush)
            )
        }
    }
}

/**
 * Live Prism-spectrum connection/segment map showing every worker's byte range.
 */
@Composable
fun SegmentMap(
    segments: List<SegmentState>,
    totalSize: Long,
    modifier: Modifier = Modifier,
    barHeight: Dp = 22.dp
) {
    val colors = LocalPrismColors.current
    val effectiveTotal = when {
        totalSize > 0L -> totalSize
        segments.isNotEmpty() -> segments.maxOf { it.end }.takeIf { it > 0L && it != Long.MAX_VALUE } ?: 0L
        else -> 0L
    }

    Column(modifier = modifier.fillMaxWidth()) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(barHeight)
                .clip(RoundedCornerShape(7.dp))
                .background(colors.surfaceSunken)
                .border(1.dp, colors.borderDefault, RoundedCornerShape(7.dp))
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                if (effectiveTotal <= 0L || segments.isEmpty()) return@Canvas
                val w = size.width
                val h = size.height
                segments.forEach { seg ->
                    if (seg.end <= seg.start || seg.end == Long.MAX_VALUE) return@forEach
                    val xStart = (seg.start.toFloat() / effectiveTotal.toFloat()) * w
                    val xDone = (seg.pos.coerceIn(seg.start, seg.end).toFloat() / effectiveTotal.toFloat()) * w
                    val xEnd = (seg.end.toFloat() / effectiveTotal.toFloat()) * w
                    val segColor = colors.spectrum[seg.index % colors.spectrum.size]

                    // Unfinished portion faint tint
                    drawRect(
                        color = segColor.copy(alpha = 0.14f),
                        topLeft = Offset(xStart, 0f),
                        size = Size((xEnd - xStart).coerceAtLeast(1f), h)
                    )
                    // Downloaded portion vibrant spectrum fill
                    val doneWidth = (xDone - xStart).coerceAtLeast(0f)
                    if (doneWidth > 0f) {
                        drawRoundRect(
                            color = segColor,
                            topLeft = Offset(xStart, 0f),
                            size = Size(doneWidth, h),
                            cornerRadius = CornerRadius(2f, 2f)
                        )
                    }
                    // Thin divider at segment start
                    if (xStart > 1f) {
                        drawLine(
                            color = colors.bgCanvas.copy(alpha = 0.65f),
                            start = Offset(xStart, 0f),
                            end = Offset(xStart, h),
                            strokeWidth = 1.5f
                        )
                    }
                }
            }
        }
        if (segments.isNotEmpty()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 6.dp),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = "${segments.size} segment(s) • ${segments.count { it.isDone }} done",
                    color = colors.textTertiary,
                    fontSize = 11.sp
                )
                Text(
                    text = if (effectiveTotal > 0L) Formatters.formatBytes(effectiveTotal) else "Stream",
                    color = colors.textTertiary,
                    fontSize = 11.sp,
                    fontFamily = FontFamily.Monospace
                )
            }
        }
    }
}

/**
 * Real-time speed graph with MB/s axis labels (Prism v1.4.5 fix #524).
 */
@Composable
fun SpeedChart(
    samples: List<SpeedSample>,
    currentSpeedBps: Long,
    peakSpeedBps: Long,
    modifier: Modifier = Modifier
) {
    val colors = LocalPrismColors.current
    val maxVal = maxOf(
        peakSpeedBps,
        samples.maxOfOrNull { it.bytesPerSec } ?: 0L,
        128 * 1024L
    )

    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(colors.surfaceSunken)
            .border(1.dp, colors.borderDefault, RoundedCornerShape(12.dp))
            .padding(12.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "SPEED",
                color = colors.textTertiary,
                fontSize = 10.sp,
                fontWeight = FontWeight.SemiBold,
                letterSpacing = 1.sp
            )
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    text = "Now ${Formatters.formatSpeedAxisMb(currentSpeedBps)}",
                    color = colors.accent,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                    fontFamily = FontFamily.Monospace
                )
                Text(
                    text = "Peak ${Formatters.formatSpeedAxisMb(peakSpeedBps)}",
                    color = colors.textSecondary,
                    fontSize = 11.sp,
                    fontFamily = FontFamily.Monospace
                )
            }
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(104.dp)
                .padding(top = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            // Y-axis MB/s labels (v1.4.5 fix)
            Column(
                modifier = Modifier
                    .height(92.dp)
                    .padding(end = 8.dp),
                verticalArrangement = Arrangement.SpaceBetween,
                horizontalAlignment = Alignment.End
            ) {
                Text(Formatters.formatSpeedAxisMb(maxVal), color = colors.textTertiary, fontSize = 9.sp, fontFamily = FontFamily.Monospace)
                Text(Formatters.formatSpeedAxisMb(maxVal / 2), color = colors.textTertiary, fontSize = 9.sp, fontFamily = FontFamily.Monospace)
                Text("0 MB/s", color = colors.textTertiary, fontSize = 9.sp, fontFamily = FontFamily.Monospace)
            }

            Canvas(
                modifier = Modifier
                    .weight(1f)
                    .height(92.dp)
            ) {
                val w = size.width
                val h = size.height
                // Subtle horizontal grid lines
                listOf(0f, 0.5f, 1f).forEach { frac ->
                    drawLine(
                        color = colors.borderSubtle,
                        start = Offset(0f, h * frac),
                        end = Offset(w, h * frac),
                        strokeWidth = 1f
                    )
                }

                if (samples.size < 2) return@Canvas
                val linePath = Path()
                val fillPath = Path()
                val step = w / (samples.size - 1).coerceAtLeast(1)

                samples.forEachIndexed { idx, s ->
                    val x = idx * step
                    val ratio = (s.bytesPerSec.toFloat() / maxVal.toFloat()).coerceIn(0f, 1f)
                    val y = h - (ratio * (h - 6f)) - 3f
                    if (idx == 0) {
                        linePath.moveTo(x, y)
                        fillPath.moveTo(x, h)
                        fillPath.lineTo(x, y)
                    } else {
                        linePath.lineTo(x, y)
                        fillPath.lineTo(x, y)
                    }
                }
                fillPath.lineTo(w, h)
                fillPath.close()

                drawPath(
                    path = fillPath,
                    brush = Brush.verticalGradient(
                        listOf(colors.accent.copy(alpha = 0.30f), Color.Transparent)
                    )
                )
                drawPath(
                    path = linePath,
                    brush = Brush.horizontalGradient(listOf(colors.accentSolid, colors.accent, colors.accent2)),
                    style = Stroke(width = 3.5f, cap = StrokeCap.Round)
                )
            }
        }
    }
}

@Composable
fun GlassCard(
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit
) {
    val colors = LocalPrismColors.current
    Box(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(colors.surfaceRaised)
            .border(1.dp, colors.borderDefault, RoundedCornerShape(14.dp))
    ) {
        content()
    }
}
