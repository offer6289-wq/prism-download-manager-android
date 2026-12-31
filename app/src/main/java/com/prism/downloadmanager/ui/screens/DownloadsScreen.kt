package com.prism.downloadmanager.ui.screens

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Sort
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.prism.downloadmanager.R
import com.prism.downloadmanager.data.AppSettings
import com.prism.downloadmanager.data.CategoryItem
import com.prism.downloadmanager.data.DownloadItem
import com.prism.downloadmanager.data.DownloadManagerController
import com.prism.downloadmanager.data.DownloadStatus
import com.prism.downloadmanager.data.SortOrder
import com.prism.downloadmanager.ui.components.CategoryIconTile
import com.prism.downloadmanager.ui.components.GlassCard
import com.prism.downloadmanager.ui.components.PrismProgressBar
import com.prism.downloadmanager.ui.components.StatusBadge
import com.prism.downloadmanager.ui.theme.LocalPrismColors
import com.prism.downloadmanager.util.FileActions
import com.prism.downloadmanager.util.Formatters

@Composable
fun DownloadsScreen(
    downloads: List<DownloadItem>,
    categories: List<CategoryItem>,
    settings: AppSettings,
    clipboardUrl: String?,
    controller: DownloadManagerController,
    onDismissClipboard: () -> Unit,
    onAddClick: (String) -> Unit,
    onOpenDetails: (DownloadItem) -> Unit
) {
    val colors = LocalPrismColors.current
    val context = LocalContext.current

    var searchQuery by remember { mutableStateOf("") }
    var searchExpanded by remember { mutableStateOf(false) }
    var statusFilter by remember { mutableStateOf("ALL") } // ALL | ACTIVE | PAUSED | DONE | ERROR
    var categoryFilter by remember { mutableStateOf("ALL") }
    var sortMenuOpen by remember { mutableStateOf(false) }
    var pendingDelete by remember { mutableStateOf<DownloadItem?>(null) }
    var deleteFilesToo by remember { mutableStateOf(false) }

    val activeItems = remember(downloads) { downloads.filter { it.status.isActive } }
    val totalSpeed = remember(activeItems) { activeItems.sumOf { it.speedBps } }

    val filtered = remember(downloads, searchQuery, statusFilter, categoryFilter, settings.sortOrder) {
        val base = downloads.filter { item ->
            val matchQuery = searchQuery.isBlank() ||
                item.fileName.contains(searchQuery, true) ||
                item.url.contains(searchQuery, true)
            val matchStatus = when (statusFilter) {
                "ACTIVE" -> item.status.isActive || item.status == DownloadStatus.QUEUED
                "PAUSED" -> item.status == DownloadStatus.PAUSED || item.status == DownloadStatus.SCHEDULED
                "DONE" -> item.status == DownloadStatus.COMPLETED
                "ERROR" -> item.status == DownloadStatus.FAILED
                else -> true
            }
            val matchCat = categoryFilter == "ALL" || item.categoryId == categoryFilter
            matchQuery && matchStatus && matchCat
        }
        when (settings.sortOrder) {
            SortOrder.DATE_DESC -> base.sortedByDescending { it.addedAt }
            SortOrder.DATE_ASC -> base.sortedBy { it.addedAt }
            SortOrder.NAME_ASC -> base.sortedBy { it.fileName.lowercase() }
            SortOrder.SIZE_DESC -> base.sortedByDescending { it.totalSize }
            SortOrder.STATUS -> base.sortedBy { it.status.ordinal }
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.bgCanvas)
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            // Header — responsive layout so title and controls never overlap on narrow screens (v1.4.5 fix #556)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(colors.surfaceBase)
                    .border(0.5.dp, colors.borderSubtle)
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Image(
                    painter = painterResource(R.drawable.prism_logo),
                    contentDescription = "Prism",
                    modifier = Modifier
                        .size(28.dp)
                        .clip(RoundedCornerShape(8.dp))
                )
                Spacer(Modifier.width(10.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Prism",
                        color = colors.textPrimary,
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1
                    )
                    Text(
                        text = if (activeItems.isNotEmpty()) {
                            "${activeItems.size} active • ${Formatters.formatSpeed(totalSpeed)}"
                        } else {
                            "${downloads.size} download(s)"
                        },
                        color = if (activeItems.isNotEmpty()) colors.accent else colors.textTertiary,
                        fontSize = 11.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                IconButton(onClick = { searchExpanded = !searchExpanded }, modifier = Modifier.size(36.dp)) {
                    Icon(if (searchExpanded) Icons.Rounded.Close else Icons.Rounded.Search, "Search", tint = colors.textSecondary)
                }
                if (activeItems.isNotEmpty()) {
                    IconButton(onClick = { controller.pauseAll() }, modifier = Modifier.size(36.dp)) {
                        Icon(Icons.Rounded.Pause, "Pause all", tint = colors.warning)
                    }
                } else if (downloads.any { it.status == DownloadStatus.PAUSED || it.status == DownloadStatus.FAILED }) {
                    IconButton(onClick = { controller.resumeAll() }, modifier = Modifier.size(36.dp)) {
                        Icon(Icons.Rounded.PlayArrow, "Resume all", tint = colors.success)
                    }
                }
                Box {
                    IconButton(onClick = { sortMenuOpen = true }, modifier = Modifier.size(36.dp)) {
                        Icon(Icons.Rounded.Sort, "Sort", tint = colors.textSecondary)
                    }
                    DropdownMenu(expanded = sortMenuOpen, onDismissRequest = { sortMenuOpen = false }) {
                        SortOrder.entries.forEach { order ->
                            DropdownMenuItem(
                                text = {
                                    Text(
                                        order.label,
                                        color = if (settings.sortOrder == order) colors.accent else colors.textPrimary
                                    )
                                },
                                onClick = {
                                    controller.updateSettings { it.copy(sortOrder = order) }
                                    sortMenuOpen = false
                                }
                            )
                        }
                    }
                }
            }

            if (searchExpanded) {
                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = { searchQuery = it },
                    placeholder = { Text("Search file name or URL…") },
                    singleLine = true,
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = colors.accent,
                        unfocusedBorderColor = colors.borderDefault
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 6.dp)
                )
            }

            // Clipboard quick-download banner (Android 10+ compliant: read on foreground resume)
            if (clipboardUrl != null && settings.clipboardMonitor) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 6.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(colors.accentSoft)
                        .border(1.dp, colors.accent.copy(alpha = 0.4f), RoundedCornerShape(12.dp))
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(Icons.Rounded.ContentPaste, null, tint = colors.accent, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Copied link detected", color = colors.accent, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                        Text(clipboardUrl, color = colors.textSecondary, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    TextButton(onClick = { onAddClick(clipboardUrl); onDismissClipboard() }) {
                        Text("Add", fontWeight = FontWeight.Bold, color = colors.accent)
                    }
                    IconButton(onClick = onDismissClipboard, modifier = Modifier.size(26.dp)) {
                        Icon(Icons.Rounded.Close, "Dismiss", tint = colors.textTertiary, modifier = Modifier.size(16.dp))
                    }
                }
            }

            // Status filter chips (horizontally scrollable so narrow phones never overlap)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 14.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                val statuses = listOf(
                    "ALL" to "All (${downloads.size})",
                    "ACTIVE" to "Active (${downloads.count { it.status.isActive || it.status == DownloadStatus.QUEUED }})",
                    "PAUSED" to "Paused (${downloads.count { it.status == DownloadStatus.PAUSED }})",
                    "DONE" to "Done (${downloads.count { it.status == DownloadStatus.COMPLETED }})",
                    "ERROR" to "Errors (${downloads.count { it.status == DownloadStatus.FAILED }})"
                )
                statuses.forEach { (key, label) ->
                    val selected = statusFilter == key
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(999.dp))
                            .background(if (selected) colors.accentSolid else colors.surfaceRaised)
                            .border(1.dp, if (selected) colors.accentSolid else colors.borderDefault, RoundedCornerShape(999.dp))
                            .clickable { statusFilter = key }
                            .padding(horizontal = 12.dp, vertical = 6.dp)
                    ) {
                        Text(
                            text = label,
                            color = if (selected) colors.onAccent else colors.textSecondary,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1
                        )
                    }
                }
            }

            // Category filter pills
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(start = 14.dp, end = 14.dp, bottom = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                val allSelected = categoryFilter == "ALL"
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .background(if (allSelected) colors.accentSoft else colors.surfaceSunken)
                        .border(0.5.dp, if (allSelected) colors.accent.copy(alpha = 0.5f) else colors.borderSubtle, RoundedCornerShape(8.dp))
                        .clickable { categoryFilter = "ALL" }
                        .padding(horizontal = 9.dp, vertical = 4.dp)
                ) {
                    Text("All Types", color = if (allSelected) colors.accent else colors.textTertiary, fontSize = 11.sp)
                }
                categories.forEach { cat ->
                    val selected = categoryFilter == cat.id
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .background(if (selected) colors.accentSoft else colors.surfaceSunken)
                            .border(0.5.dp, if (selected) colors.accent.copy(alpha = 0.5f) else colors.borderSubtle, RoundedCornerShape(8.dp))
                            .clickable { categoryFilter = cat.id }
                            .padding(horizontal = 9.dp, vertical = 4.dp)
                    ) {
                        Text(cat.name, color = if (selected) colors.accent else colors.textTertiary, fontSize = 11.sp, maxLines = 1)
                    }
                }
            }

            // Speed cap badge when active
            if (settings.globalSpeedLimitBps > 0L) {
                Row(
                    modifier = Modifier
                        .padding(horizontal = 14.dp, vertical = 2.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(colors.warning.copy(alpha = 0.12f))
                        .padding(horizontal = 10.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(Icons.Rounded.Speed, null, tint = colors.warning, modifier = Modifier.size(14.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Speed limit: ${Formatters.formatSpeed(settings.globalSpeedLimitBps)}", color = colors.warning, fontSize = 11.sp)
                }
            }

            if (filtered.isEmpty()) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                        .padding(32.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    Box(
                        modifier = Modifier
                            .size(64.dp)
                            .clip(CircleShape)
                            .background(colors.accentSoft),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(Icons.Rounded.Download, null, tint = colors.accent, modifier = Modifier.size(32.dp))
                    }
                    Spacer(Modifier.height(14.dp))
                    Text("One beam. Many rays.", color = colors.textPrimary, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.height(6.dp))
                    Text(
                        "Tap + to add a URL, import a .txt link list from Tools, or browse media inside the Browser tab.",
                        color = colors.textTertiary,
                        fontSize = 12.sp
                    )
                    Spacer(Modifier.height(16.dp))
                    Button(
                        onClick = { onAddClick("") },
                        colors = ButtonDefaults.buttonColors(containerColor = colors.accentSolid, contentColor = colors.onAccent)
                    ) {
                        Icon(Icons.Rounded.Add, null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Add Download")
                    }
                }
            } else {
                LazyColumn(
                    modifier = Modifier.weight(1f),
                    contentPadding = PaddingValues(start = 14.dp, end = 14.dp, top = 4.dp, bottom = 92.dp),
                    verticalArrangement = Arrangement.spacedBy(if (settings.compactRows) 6.dp else 10.dp)
                ) {
                    items(filtered, key = { it.id }) { item ->
                        DownloadCard(
                            item = item,
                            compact = settings.compactRows,
                            onClick = { onOpenDetails(item) },
                            onPrimaryAction = {
                                when (item.status) {
                                    DownloadStatus.COMPLETED -> FileActions.openFile(context, item)
                                    DownloadStatus.DOWNLOADING, DownloadStatus.PROBING, DownloadStatus.QUEUED ->
                                        controller.pauseDownload(item.id)
                                    DownloadStatus.PAUSED, DownloadStatus.SCHEDULED, DownloadStatus.FAILED ->
                                        controller.resumeDownload(item.id)
                                }
                            },
                            onDeleteClick = { deleteFilesToo = false; pendingDelete = item }
                        )
                    }
                }
            }
        }

        FloatingActionButton(
            onClick = { onAddClick("") },
            containerColor = colors.accentSolid,
            contentColor = colors.onAccent,
            shape = CircleShape,
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(18.dp)
        ) {
            Icon(Icons.Rounded.Add, "Add download")
        }
    }

    pendingDelete?.let { item ->
        AlertDialog(
            onDismissRequest = { pendingDelete = null },
            title = { Text("Delete download?") },
            text = {
                Column {
                    Text(item.fileName, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Spacer(Modifier.height(8.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(checked = deleteFilesToo, onCheckedChange = { deleteFilesToo = it })
                        Text("Also delete Prism's own file(s)", fontSize = 12.sp)
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        controller.deleteDownload(item.id, deleteFilesToo)
                        pendingDelete = null
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = colors.danger)
                ) { Text("Delete") }
            },
            dismissButton = {
                TextButton(onClick = { pendingDelete = null }) { Text("Cancel") }
            }
        )
    }
}

@Composable
private fun DownloadCard(
    item: DownloadItem,
    compact: Boolean,
    onClick: () -> Unit,
    onPrimaryAction: () -> Unit,
    onDeleteClick: () -> Unit
) {
    val colors = LocalPrismColors.current
    GlassCard(modifier = Modifier.clickable(onClick = onClick)) {
        Column(modifier = Modifier.padding(if (compact) 10.dp else 12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                CategoryIconTile(item.categoryId, size = if (compact) 34.dp else 42.dp)
                Spacer(Modifier.width(10.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = item.fileName,
                        color = colors.textPrimary,
                        fontSize = if (compact) 12.sp else 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(Modifier.height(3.dp))
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        StatusBadge(item.status)
                        Text(
                            text = if (item.totalSize > 0) {
                                "${Formatters.formatBytes(item.downloaded)} / ${Formatters.formatBytes(item.totalSize)}"
                            } else if (item.hlsTotalSegments > 0) {
                                "${item.hlsCompletedSegments}/${item.hlsTotalSegments} segs"
                            } else {
                                Formatters.formatBytes(item.downloaded)
                            },
                            color = colors.textTertiary,
                            fontSize = 11.sp,
                            fontFamily = FontFamily.Monospace,
                            maxLines = 1
                        )
                    }
                }
                IconButton(onClick = onPrimaryAction, modifier = Modifier.size(34.dp)) {
                    Icon(
                        imageVector = when (item.status) {
                            DownloadStatus.COMPLETED -> Icons.Rounded.OpenInNew
                            DownloadStatus.DOWNLOADING, DownloadStatus.PROBING, DownloadStatus.QUEUED -> Icons.Rounded.Pause
                            DownloadStatus.FAILED -> Icons.Rounded.Refresh
                            else -> Icons.Rounded.PlayArrow
                        },
                        contentDescription = "Action",
                        tint = when (item.status) {
                            DownloadStatus.COMPLETED -> colors.success
                            DownloadStatus.FAILED -> colors.danger
                            else -> colors.accent
                        },
                        modifier = Modifier.size(20.dp)
                    )
                }
                IconButton(onClick = onDeleteClick, modifier = Modifier.size(30.dp)) {
                    Icon(Icons.Rounded.Delete, "Delete", tint = colors.textTertiary, modifier = Modifier.size(17.dp))
                }
            }

            if (!item.status.isFinished || !compact) {
                Spacer(Modifier.height(if (compact) 6.dp else 9.dp))
                PrismProgressBar(progress = item.progress, status = item.status, height = if (compact) 4.dp else 5.dp)
            }

            if (item.status.isActive || item.errorMessage != null) {
                Spacer(Modifier.height(5.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = item.errorMessage ?: "${item.segments.size.coerceAtLeast(1)} conn • ${Formatters.formatSpeed(item.speedBps)}",
                        color = if (item.errorMessage != null) colors.danger else colors.accent,
                        fontSize = 11.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    if (item.status.isActive) {
                        Text(
                            text = "${(item.progress * 100).toInt()}% • ETA ${Formatters.formatEta(item.etaSeconds)}",
                            color = colors.textTertiary,
                            fontSize = 11.sp,
                            fontFamily = FontFamily.Monospace
                        )
                    }
                }
            }
        }
    }
}
