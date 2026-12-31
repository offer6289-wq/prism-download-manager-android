package com.prism.downloadmanager.ui.screens

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Category
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.DynamicFeed
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.Queue
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.prism.downloadmanager.data.BuiltinCategories
import com.prism.downloadmanager.data.CategoryItem
import com.prism.downloadmanager.data.DownloadManagerController
import com.prism.downloadmanager.data.DownloadQueue
import com.prism.downloadmanager.data.GrabbedLink
import com.prism.downloadmanager.data.ScheduleRule
import com.prism.downloadmanager.engine.BatchExpander
import com.prism.downloadmanager.engine.FileNameResolver
import com.prism.downloadmanager.engine.SiteGrabber
import com.prism.downloadmanager.ui.components.GlassCard
import com.prism.downloadmanager.ui.theme.LocalPrismColors
import com.prism.downloadmanager.util.Formatters
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale

@Composable
fun ToolsScreen(
    queues: List<DownloadQueue>,
    schedules: List<ScheduleRule>,
    categories: List<CategoryItem>,
    controller: DownloadManagerController,
    onOpenLinkPicker: (title: String, links: List<GrabbedLink>) -> Unit
) {
    val colors = LocalPrismColors.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var batchPattern by remember { mutableStateOf("") }
    var grabberUrl by remember { mutableStateOf("") }
    var grabbing by remember { mutableStateOf(false) }
    var newCatName by remember { mutableStateOf("") }
    var newCatExts by remember { mutableStateOf("") }
    var schedHour by remember { mutableStateOf("02") }
    var schedMin by remember { mutableStateOf("00") }

    // Prism v1.4.5 feature (#510 / #549): import links from a .txt file
    val txtPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            runCatching {
                withContext(Dispatchers.IO) {
                    context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }.orEmpty()
                }
            }.onSuccess { text ->
                val urls = BatchExpander.parseTextLinkList(text)
                if (urls.isEmpty()) {
                    controller.showToast("No valid HTTP/HTTPS links found in file")
                } else {
                    val links = urls.map { u ->
                        val label = FileNameResolver.parseFromUrl(u) ?: u.takeLast(40)
                        GrabbedLink(
                            url = u,
                            label = label,
                            categoryId = BuiltinCategories.classify(categories, label),
                            extension = BuiltinCategories.extensionOf(label)
                        )
                    }
                    onOpenLinkPicker("Import from .txt", links)
                }
            }.onFailure {
                controller.showToast("Failed to read .txt file")
            }
        }
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize().background(colors.bgCanvas),
        contentPadding = PaddingValues(14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Text("Tools", color = colors.textPrimary, fontSize = 20.sp, fontWeight = FontWeight.Bold)
            Text("Batch downloads, .txt import, site grabber, queues & scheduler", color = colors.textTertiary, fontSize = 12.sp)
        }

        // 1. Import .txt link list (Prism v1.4.5 highlight!)
        item {
            GlassCard {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Rounded.Description, null, tint = colors.accent, modifier = Modifier.size(20.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Import Links from .txt (v1.4.5)", color = colors.textPrimary, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                    }
                    Text(
                        "Pick a .txt file with one URL per line. Select which links to download (including Range Select).",
                        color = colors.textTertiary,
                        fontSize = 12.sp
                    )
                    Button(
                        onClick = { txtPicker.launch(arrayOf("text/plain", "text/*")) },
                        colors = ButtonDefaults.buttonColors(containerColor = colors.accentSolid, contentColor = colors.onAccent),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Choose .txt File")
                    }
                }
            }
        }

        // 2. Batch URL Pattern expander
        item {
            GlassCard {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Rounded.DynamicFeed, null, tint = colors.info, modifier = Modifier.size(20.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Batch URL Pattern", color = colors.textPrimary, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                    }
                    OutlinedTextField(
                        value = batchPattern,
                        onValueChange = { batchPattern = it },
                        placeholder = { Text("https://site.com/file[001-010].zip") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedButton(
                        onClick = {
                            val expanded = BatchExpander.expandPattern(batchPattern)
                            if (expanded.isEmpty()) {
                                controller.showToast("Use patterns like [001-010] or [a-z]")
                            } else {
                                onOpenLinkPicker(
                                    "Batch Links",
                                    expanded.map { u ->
                                        val lbl = FileNameResolver.parseFromUrl(u) ?: u.takeLast(32)
                                        GrabbedLink(u, lbl, BuiltinCategories.classify(categories, lbl), BuiltinCategories.extensionOf(lbl))
                                    }
                                )
                            }
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Expand & Pick Links")
                    }
                }
            }
        }

        // 3. Site / Page Link Grabber
        item {
            GlassCard {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Rounded.Public, null, tint = colors.success, modifier = Modifier.size(20.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Site Link Grabber", color = colors.textPrimary, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                    }
                    OutlinedTextField(
                        value = grabberUrl,
                        onValueChange = { grabberUrl = it },
                        placeholder = { Text("https://example.com/downloads") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Button(
                        onClick = {
                            val clean = grabberUrl.trim()
                            if (!Formatters.isValidHttpUrl(clean)) {
                                controller.showToast("Enter a valid webpage URL")
                                return@Button
                            }
                            grabbing = true
                            scope.launch {
                                runCatching {
                                    withContext(Dispatchers.IO) { SiteGrabber.grabLinks(clean) }
                                }.onSuccess { found ->
                                    if (found.isEmpty()) controller.showToast("No downloadable links found on page")
                                    else onOpenLinkPicker("Grabbed from Page", found)
                                }.onFailure {
                                    controller.showToast("Grabber failed: ${it.message}")
                                }
                                grabbing = false
                            }
                        },
                        enabled = !grabbing,
                        colors = ButtonDefaults.buttonColors(containerColor = colors.accentSolid, contentColor = colors.onAccent),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        if (grabbing) CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp, color = colors.onAccent)
                        else Text("Scan Page for Links")
                    }
                }
            }
        }

        // 4. Queues & Scheduler
        item {
            GlassCard {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Rounded.Queue, null, tint = colors.warning, modifier = Modifier.size(20.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Queues & Scheduler", color = colors.textPrimary, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                    }
                    queues.forEach { q ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .background(colors.surfaceSunken)
                                .padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(q.name, color = colors.textPrimary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                                Text("Max ${q.maxConcurrent} concurrent", color = colors.textTertiary, fontSize = 11.sp)
                            }
                            IconButton(onClick = { controller.startQueue(q.id); controller.showToast("Started ${q.name}") }) {
                                Icon(Icons.Rounded.PlayArrow, "Start", tint = colors.success)
                            }
                            IconButton(onClick = { controller.stopQueue(q.id); controller.showToast("Stopped ${q.name}") }) {
                                Icon(Icons.Rounded.Stop, "Stop", tint = colors.warning)
                            }
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        OutlinedTextField(
                            value = schedHour,
                            onValueChange = { if (it.length <= 2) schedHour = it.filter(Char::isDigit) },
                            label = { Text("Hour (0-23)") },
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                        OutlinedTextField(
                            value = schedMin,
                            onValueChange = { if (it.length <= 2) schedMin = it.filter(Char::isDigit) },
                            label = { Text("Min (0-59)") },
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                        Button(
                            onClick = {
                                val h = schedHour.toIntOrNull()?.coerceIn(0, 23) ?: 2
                                val m = schedMin.toIntOrNull()?.coerceIn(0, 59) ?: 0
                                controller.saveSchedule(
                                    ScheduleRule(queueId = "night", enabled = true, startHour = h, startMinute = m, wifiOnly = true)
                                )
                                controller.showToast("Scheduled Night Queue daily at ${String.format(Locale.US, "%02d:%02d", h, m)}")
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = colors.accentSolid, contentColor = colors.onAccent)
                        ) {
                            Icon(Icons.Rounded.Schedule, null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Set")
                        }
                    }

                    schedules.forEach { rule ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                                .background(colors.surfaceSunken)
                                .padding(horizontal = 10.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "Daily ${String.format(Locale.US, "%02d:%02d", rule.startHour, rule.startMinute)} • ${rule.queueId}${if (rule.wifiOnly) " (Wi-Fi)" else ""}",
                                color = colors.textSecondary,
                                fontSize = 12.sp,
                                modifier = Modifier.weight(1f)
                            )
                            Switch(
                                checked = rule.enabled,
                                onCheckedChange = { controller.saveSchedule(rule.copy(enabled = it)) }
                            )
                            IconButton(onClick = { controller.deleteSchedule(rule.id) }, modifier = Modifier.size(28.dp)) {
                                Icon(Icons.Rounded.Delete, "Delete", tint = colors.danger, modifier = Modifier.size(16.dp))
                            }
                        }
                    }
                }
            }
        }

        // 5. Custom Categories
        item {
            GlassCard {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Rounded.Category, null, tint = colors.typeVideo, modifier = Modifier.size(20.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Custom Categories", color = colors.textPrimary, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = newCatName,
                            onValueChange = { newCatName = it },
                            label = { Text("Name") },
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                        OutlinedTextField(
                            value = newCatExts,
                            onValueChange = { newCatExts = it },
                            label = { Text("Exts (iso,rom)") },
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                    }
                    OutlinedButton(
                        onClick = {
                            if (newCatName.isNotBlank()) {
                                controller.addCustomCategory(
                                    newCatName,
                                    newCatExts.split(','),
                                    null
                                )
                                newCatName = ""
                                newCatExts = ""
                                controller.showToast("Category added")
                            }
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Rounded.Add, null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Add Category")
                    }
                    categories.filter { !it.builtin }.forEach { cat ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text("${cat.name}: ${cat.extensions.joinToString(", ")}", color = colors.textSecondary, fontSize = 12.sp)
                            IconButton(onClick = { controller.deleteCategory(cat.id) }, modifier = Modifier.size(28.dp)) {
                                Icon(Icons.Rounded.Delete, "Delete", tint = colors.danger, modifier = Modifier.size(16.dp))
                            }
                        }
                    }
                }
            }
        }

        item { Spacer(Modifier.height(72.dp)) }
    }
}
