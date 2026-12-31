package com.prism.downloadmanager.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.FolderZip
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.prism.downloadmanager.data.ConnectionDiag
import com.prism.downloadmanager.data.DownloadItem
import com.prism.downloadmanager.data.DownloadManagerController
import com.prism.downloadmanager.data.DownloadStatus
import com.prism.downloadmanager.data.SpeedSample
import com.prism.downloadmanager.ui.components.CategoryIconTile
import com.prism.downloadmanager.ui.components.GlassCard
import com.prism.downloadmanager.ui.components.PrismProgressBar
import com.prism.downloadmanager.ui.components.SegmentMap
import com.prism.downloadmanager.ui.components.SpeedChart
import com.prism.downloadmanager.ui.components.StatusBadge
import com.prism.downloadmanager.ui.theme.LocalPrismColors
import com.prism.downloadmanager.util.FileActions
import com.prism.downloadmanager.util.Formatters
import com.prism.downloadmanager.util.ZipEntryPreview
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

@Composable
fun DetailsScreen(
    item: DownloadItem,
    speedSamples: List<SpeedSample>,
    diagnostics: List<ConnectionDiag>,
    controller: DownloadManagerController,
    onBack: () -> Unit
) {
    val colors = LocalPrismColors.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var selectedTab by remember { mutableIntStateOf(0) }
    var showRefreshDialog by remember { mutableStateOf(false) }
    var showDeleteDialog by remember { mutableStateOf(false) }
    var newUrl by remember { mutableStateOf(item.url) }
    var deleteFilesCheck by remember { mutableStateOf(false) }
    var expectedHashInput by remember { mutableStateOf(item.request.expectedHash.orEmpty()) }
    var zipEntries by remember { mutableStateOf<List<ZipEntryPreview>>(emptyList()) }
    var zipLoaded by remember { mutableStateOf(false) }

    val isZip = item.fileName.endsWith(".zip", true) && item.status == DownloadStatus.COMPLETED

    LaunchedEffect(item.id, selectedTab) {
        if (selectedTab == 2 && isZip && !zipLoaded) {
            zipEntries = withContext(Dispatchers.IO) { FileActions.listZipEntries(File(item.fullFinalPath)) }
            zipLoaded = true
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.bgCanvas)
    ) {
        // Top header bar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(colors.surfaceBase)
                .border(0.5.dp, colors.borderSubtle)
                .padding(horizontal = 8.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back", tint = colors.textPrimary)
            }
            CategoryIconTile(item.categoryId, size = 36.dp)
            Spacer(Modifier.width(10.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = item.fileName,
                    color = colors.textPrimary,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 14.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    StatusBadge(item.status)
                    Text(
                        text = "${(item.progress * 100).toInt()}% • ${Formatters.formatBytes(item.downloaded)} / ${Formatters.formatBytes(item.totalSize)}",
                        color = colors.textTertiary,
                        fontSize = 11.sp,
                        maxLines = 1
                    )
                }
            }
        }

        // Action strip
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            if (item.status == DownloadStatus.COMPLETED) {
                Button(
                    onClick = { FileActions.openFile(context, item) },
                    colors = ButtonDefaults.buttonColors(containerColor = colors.accentSolid, contentColor = colors.onAccent),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(Icons.Rounded.OpenInNew, null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Open")
                }
                OutlinedButton(onClick = { FileActions.shareFile(context, item) }) {
                    Icon(Icons.Rounded.Share, null, modifier = Modifier.size(16.dp))
                }
                OutlinedButton(onClick = { controller.downloadAgain(item.id) }) {
                    Icon(Icons.Rounded.Refresh, null, modifier = Modifier.size(16.dp))
                }
            } else {
                Button(
                    onClick = {
                        if (item.status.isActive || item.status == DownloadStatus.QUEUED) controller.pauseDownload(item.id)
                        else controller.resumeDownload(item.id)
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = colors.accentSolid, contentColor = colors.onAccent),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(
                        if (item.status.isActive || item.status == DownloadStatus.QUEUED) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                        null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(if (item.status.isActive || item.status == DownloadStatus.QUEUED) "Pause" else "Resume")
                }
                OutlinedButton(onClick = { newUrl = item.url; showRefreshDialog = true }) {
                    Icon(Icons.Rounded.Link, null, modifier = Modifier.size(16.dp))
                }
            }
            OutlinedButton(onClick = { showDeleteDialog = true }) {
                Icon(Icons.Rounded.Delete, null, tint = colors.danger, modifier = Modifier.size(16.dp))
            }
        }

        // Progress + Spectrum map + Live MB/s Speed Chart
        Column(modifier = Modifier.padding(horizontal = 14.dp)) {
            PrismProgressBar(progress = item.progress, status = item.status, height = 7.dp)
            Spacer(Modifier.height(10.dp))
            SegmentMap(segments = item.segments, totalSize = item.totalSize, barHeight = 26.dp)
            Spacer(Modifier.height(10.dp))
            SpeedChart(
                samples = speedSamples,
                currentSpeedBps = item.speedBps,
                peakSpeedBps = item.peakSpeedBps
            )
            item.errorMessage?.let { err ->
                Spacer(Modifier.height(8.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(colors.danger.copy(alpha = 0.12f))
                        .border(1.dp, colors.danger.copy(alpha = 0.35f), RoundedCornerShape(10.dp))
                        .padding(10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(Icons.Rounded.ErrorOutline, null, tint = colors.danger, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(err, color = colors.danger, fontSize = 12.sp)
                }
            }
        }

        Spacer(Modifier.height(12.dp))

        // Tab switcher
        val tabs = listOf("Connections", "Info", if (isZip) "Hash & ZIP" else "Verify", "Diagnostics")
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            tabs.forEachIndexed { idx, label ->
                val selected = selectedTab == idx
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(8.dp))
                        .background(if (selected) colors.accentSoft else colors.surfaceRaised)
                        .border(1.dp, if (selected) colors.accent.copy(alpha = 0.5f) else colors.borderSubtle, RoundedCornerShape(8.dp))
                        .clickable { selectedTab = idx }
                        .padding(vertical = 8.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = label,
                        color = if (selected) colors.accent else colors.textSecondary,
                        fontSize = 11.sp,
                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                        maxLines = 1
                    )
                }
            }
        }

        Spacer(Modifier.height(10.dp))

        // Tab content
        LazyColumn(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .padding(horizontal = 14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            when (selectedTab) {
                0 -> {
                    if (item.segments.isEmpty()) {
                        item {
                            Text(
                                "No active segment telemetry yet. Start or resume the download to inspect parallel connections.",
                                color = colors.textTertiary,
                                fontSize = 12.sp,
                                modifier = Modifier.padding(12.dp)
                            )
                        }
                    } else {
                        items(item.segments, key = { it.index }) { seg ->
                            val segColor = colors.spectrum[seg.index % colors.spectrum.size]
                            GlassCard {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(10.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(10.dp)
                                            .clip(RoundedCornerShape(5.dp))
                                            .background(segColor)
                                    )
                                    Spacer(Modifier.width(10.dp))
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            "Connection #${seg.index + 1} • ${seg.workerStatus}",
                                            color = colors.textPrimary,
                                            fontSize = 12.sp,
                                            fontWeight = FontWeight.SemiBold
                                        )
                                        Text(
                                            "${Formatters.formatBytes(seg.downloaded)} / ${if (seg.end == Long.MAX_VALUE) "Stream" else Formatters.formatBytes(seg.total)}",
                                            color = colors.textTertiary,
                                            fontSize = 11.sp,
                                            fontFamily = FontFamily.Monospace
                                        )
                                        seg.lastError?.let {
                                            Text(it, color = colors.warning, fontSize = 10.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        }
                                    }
                                    Text(
                                        text = if (seg.speedBps > 0) Formatters.formatSpeed(seg.speedBps) else if (seg.isDone) "Done" else "—",
                                        color = if (seg.isDone) colors.success else colors.accent,
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        fontFamily = FontFamily.Monospace
                                    )
                                }
                            }
                        }
                    }
                }

                1 -> {
                    item {
                        GlassCard {
                            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                InfoRow("Source URL", item.url, onCopy = { FileActions.copyToClipboard(context, "URL", item.url) })
                                InfoRow("Save path", item.fullFinalPath)
                                InfoRow("Size", Formatters.formatBytes(item.totalSize))
                                InfoRow("Resumable", if (item.resumable) "Yes (HTTP 206 Byte-Ranges)" else "No (Single-piece stream)")
                                InfoRow("MIME type", item.mimeType ?: "Unknown")
                                InfoRow("ETag", item.etag ?: "—")
                                InfoRow("Added", Formatters.formatDateTime(item.addedAt))
                                item.finishedAt?.let { InfoRow("Finished", Formatters.formatDateTime(it)) }
                            }
                        }
                    }
                    if (!item.status.isFinished) {
                        item {
                            GlassCard {
                                Column(modifier = Modifier.padding(12.dp)) {
                                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                        Text("Parallel connections", color = colors.textSecondary, fontSize = 12.sp)
                                        Text("${item.connections}", color = colors.accent, fontWeight = FontWeight.Bold)
                                    }
                                    Slider(
                                        value = item.connections.toFloat(),
                                        onValueChange = { controller.setDownloadConnections(item.id, it.toInt()) },
                                        valueRange = 1f..32f,
                                        colors = SliderDefaults.colors(thumbColor = colors.accent, activeTrackColor = colors.accentSolid)
                                    )
                                }
                            }
                        }
                    }
                }

                2 -> {
                    item {
                        GlassCard {
                            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Icon(Icons.Rounded.VerifiedUser, null, tint = colors.accent, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(8.dp))
                                    Text("Integrity Checksum", color = colors.textPrimary, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                                }
                                OutlinedTextField(
                                    value = expectedHashInput,
                                    onValueChange = { expectedHashInput = it },
                                    label = { Text("Expected hash (optional)") },
                                    singleLine = true,
                                    modifier = Modifier.fillMaxWidth()
                                )
                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    listOf("MD5", "SHA-1", "SHA-256").forEach { algo ->
                                        OutlinedButton(
                                            onClick = { controller.verifyHash(item.id, algo, expectedHashInput.ifBlank { null }) },
                                            enabled = item.status == DownloadStatus.COMPLETED,
                                            modifier = Modifier.weight(1f)
                                        ) {
                                            Text(algo, fontSize = 11.sp)
                                        }
                                    }
                                }
                                item.verifiedHash?.let { hex ->
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clip(RoundedCornerShape(8.dp))
                                            .background(colors.surfaceSunken)
                                            .padding(8.dp)
                                    ) {
                                        Icon(
                                            when (item.hashMatches) {
                                                true -> Icons.Rounded.CheckCircle
                                                false -> Icons.Rounded.ErrorOutline
                                                null -> Icons.Rounded.VerifiedUser
                                            },
                                            null,
                                            tint = when (item.hashMatches) {
                                                true -> colors.success
                                                false -> colors.danger
                                                null -> colors.accent
                                            },
                                            modifier = Modifier.size(16.dp)
                                        )
                                        Spacer(Modifier.width(6.dp))
                                        Text(
                                            "${item.hashAlgo}: $hex",
                                            color = colors.textSecondary,
                                            fontSize = 10.sp,
                                            fontFamily = FontFamily.Monospace,
                                            modifier = Modifier.weight(1f)
                                        )
                                        IconButton(onClick = { FileActions.copyToClipboard(context, "Checksum", hex) }, modifier = Modifier.size(28.dp)) {
                                            Icon(Icons.Rounded.ContentCopy, null, tint = colors.textTertiary, modifier = Modifier.size(14.dp))
                                        }
                                    }
                                }
                            }
                        }
                    }

                    if (isZip) {
                        item {
                            GlassCard {
                                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Row(
                                        Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            Icon(Icons.Rounded.FolderZip, null, tint = colors.typeArchive, modifier = Modifier.size(18.dp))
                                            Spacer(Modifier.width(8.dp))
                                            Text("ZIP Archive (${zipEntries.size} entries)", color = colors.textPrimary, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                                        }
                                        Button(
                                            onClick = {
                                                scope.launch {
                                                    val zipFile = File(item.fullFinalPath)
                                                    val target = File(item.saveDir, zipFile.nameWithoutExtension)
                                                    runCatching {
                                                        withContext(Dispatchers.IO) { FileActions.extractZip(zipFile, target) }
                                                    }.onSuccess { cnt ->
                                                        controller.showToast("Extracted $cnt files to ${target.name}")
                                                    }.onFailure { e ->
                                                        controller.showToast("Extract error: ${e.message}")
                                                    }
                                                }
                                            },
                                            colors = ButtonDefaults.buttonColors(containerColor = colors.accentSolid, contentColor = colors.onAccent)
                                        ) {
                                            Text("Extract", fontSize = 11.sp)
                                        }
                                    }
                                    zipEntries.take(25).forEach { e ->
                                        Text(
                                            text = "${if (e.isDirectory) "📁" else "📄"} ${e.name}${if (!e.isDirectory && e.size > 0) " (${Formatters.formatBytes(e.size)})" else ""}",
                                            color = colors.textSecondary,
                                            fontSize = 11.sp,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                3 -> {
                    if (diagnostics.isEmpty()) {
                        item {
                            Text(
                                "No connection events logged yet. Connection drops, HTTP limits, retries, and segment splits appear here (Prism v1.4.5 diagnostics).",
                                color = colors.textTertiary,
                                fontSize = 12.sp,
                                modifier = Modifier.padding(12.dp)
                            )
                        }
                    } else {
                        items(diagnostics.asReversed()) { d ->
                            GlassCard {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(10.dp),
                                    verticalAlignment = Alignment.Top
                                ) {
                                    Text(
                                        text = Formatters.formatTime(d.timestampMs),
                                        color = colors.textTertiary,
                                        fontSize = 10.sp,
                                        fontFamily = FontFamily.Monospace
                                    )
                                    Spacer(Modifier.width(8.dp))
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = "[W${d.workerId}] ${d.event}",
                                            color = if (d.isError) colors.danger else colors.info,
                                            fontSize = 11.sp,
                                            fontWeight = FontWeight.SemiBold
                                        )
                                        Text(d.detail, color = colors.textSecondary, fontSize = 11.sp)
                                    }
                                }
                            }
                        }
                    }
                }
            }
            item { Spacer(Modifier.height(24.dp)) }
        }
    }

    if (showRefreshDialog) {
        AlertDialog(
            onDismissRequest = { showRefreshDialog = false },
            title = { Text("Refresh Download Address") },
            text = {
                OutlinedTextField(
                    value = newUrl,
                    onValueChange = { newUrl = it },
                    label = { Text("New URL (keeps progress)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                Button(onClick = {
                    controller.refreshUrl(item.id, newUrl)
                    showRefreshDialog = false
                }) { Text("Update") }
            },
            dismissButton = {
                TextButton(onClick = { showRefreshDialog = false }) { Text("Cancel") }
            }
        )
    }

    if (showDeleteDialog) {
        AlertDialog(
            onDismissRequest = { showDeleteDialog = false },
            title = { Text("Delete download?") },
            text = {
                Column {
                    Text(item.fileName, fontWeight = FontWeight.SemiBold)
                    Spacer(Modifier.height(8.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(checked = deleteFilesCheck, onCheckedChange = { deleteFilesCheck = it })
                        Text("Also delete Prism's downloaded file(s) from storage", fontSize = 12.sp)
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        controller.deleteDownload(item.id, deleteFilesCheck)
                        showDeleteDialog = false
                        onBack()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = colors.danger)
                ) { Text("Delete") }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteDialog = false }) { Text("Cancel") }
            }
        )
    }
}

@Composable
private fun InfoRow(label: String, value: String, onCopy: (() -> Unit)? = null) {
    val colors = LocalPrismColors.current
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.Top
    ) {
        Text(
            text = label,
            color = colors.textTertiary,
            fontSize = 11.sp,
            modifier = Modifier.width(86.dp)
        )
        Text(
            text = value,
            color = colors.textPrimary,
            fontSize = 11.sp,
            fontFamily = FontFamily.Monospace,
            modifier = Modifier.weight(1f)
        )
        if (onCopy != null) {
            IconButton(onClick = onCopy, modifier = Modifier.size(22.dp)) {
                Icon(Icons.Rounded.ContentCopy, "Copy", tint = colors.textTertiary, modifier = Modifier.size(13.dp))
            }
        }
    }
}
