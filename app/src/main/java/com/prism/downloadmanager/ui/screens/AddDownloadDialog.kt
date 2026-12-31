package com.prism.downloadmanager.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Radar
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.prism.downloadmanager.data.BuiltinCategories
import com.prism.downloadmanager.data.CategoryItem
import com.prism.downloadmanager.data.DownloadManagerController
import com.prism.downloadmanager.data.DownloadQueue
import com.prism.downloadmanager.data.ProbeResult
import com.prism.downloadmanager.data.RequestOptions
import com.prism.downloadmanager.engine.FileNameResolver
import com.prism.downloadmanager.ui.theme.LocalPrismColors
import com.prism.downloadmanager.util.Formatters
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun AddDownloadDialog(
    initialUrl: String = "",
    initialFileName: String? = null,
    initialReferrer: String? = null,
    initialCookies: String? = null,
    initialUserAgent: String? = null,
    controller: DownloadManagerController,
    categories: List<CategoryItem>,
    queues: List<DownloadQueue>,
    defaultConnections: Int,
    onDismiss: () -> Unit
) {
    val colors = LocalPrismColors.current
    val scope = rememberCoroutineScope()

    var url by remember { mutableStateOf(initialUrl) }
    var fileName by remember { mutableStateOf(initialFileName.orEmpty()) }
    var selectedCategory by remember { mutableStateOf("other") }
    var selectedQueue by remember { mutableStateOf(queues.firstOrNull()?.id ?: "main") }
    var connections by remember { mutableFloatStateOf(defaultConnections.toFloat()) }
    var expectedHash by remember { mutableStateOf("") }
    var referrer by remember { mutableStateOf(initialReferrer.orEmpty()) }
    var cookies by remember { mutableStateOf(initialCookies.orEmpty()) }
    var userAgent by remember { mutableStateOf(initialUserAgent.orEmpty()) }
    var basicUser by remember { mutableStateOf("") }
    var basicPass by remember { mutableStateOf("") }
    var showAdvanced by remember { mutableStateOf(false) }

    var probing by remember { mutableStateOf(false) }
    var probeResult by remember { mutableStateOf<ProbeResult?>(null) }
    var probeError by remember { mutableStateOf<String?>(null) }
    var catMenuOpen by remember { mutableStateOf(false) }
    var queueMenuOpen by remember { mutableStateOf(false) }

    fun runProbe() {
        val clean = url.trim()
        if (!Formatters.isValidHttpUrl(clean)) {
            probeError = "Enter a valid http:// or https:// URL"
            return
        }
        probing = true
        probeError = null
        scope.launch {
            runCatching {
                withContext(Dispatchers.IO) {
                    controller.probeUrl(
                        clean,
                        RequestOptions(
                            referrer = referrer.takeIf { it.isNotBlank() },
                            cookies = cookies.takeIf { it.isNotBlank() },
                            userAgent = userAgent.takeIf { it.isNotBlank() },
                            basicAuthUser = basicUser.takeIf { it.isNotBlank() },
                            basicAuthPass = basicPass.takeIf { it.isNotBlank() }
                        )
                    )
                }
            }.onSuccess { res ->
                probeResult = res
                if (fileName.isBlank()) fileName = res.fileName
                selectedCategory = BuiltinCategories.classify(categories, res.fileName)
                if (res.isHtmlForBinary) {
                    probeError = "Warning: server returned HTML instead of a binary file (may require login/cookies)."
                }
            }.onFailure { e ->
                probeError = e.message ?: "Probe failed"
            }
            probing = false
        }
    }

    LaunchedEffect(initialUrl) {
        if (Formatters.isValidHttpUrl(initialUrl)) {
            val guessed = initialFileName?.takeIf { it.isNotBlank() } ?: FileNameResolver.parseFromUrl(initialUrl).orEmpty()
            if (fileName.isBlank()) fileName = guessed
            selectedCategory = BuiltinCategories.classify(categories, guessed)
            if (!Formatters.isHlsUrl(initialUrl)) {
                runProbe()
            }
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth(0.94f)
                .clip(RoundedCornerShape(20.dp))
                .background(colors.surfaceRaised)
                .border(1.dp, colors.borderStrong, RoundedCornerShape(20.dp))
                .padding(18.dp)
                .verticalScroll(rememberScrollState())
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "New Download",
                    color = colors.textPrimary,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold
                )
                IconButton(onClick = onDismiss, modifier = Modifier.size(32.dp)) {
                    Icon(Icons.Rounded.Close, "Close", tint = colors.textSecondary)
                }
            }

            Spacer(Modifier.height(10.dp))

            OutlinedTextField(
                value = url,
                onValueChange = {
                    url = it
                    probeError = null
                    val parsed = FileNameResolver.parseFromUrl(it.trim())
                    if (!parsed.isNullOrBlank()) {
                        selectedCategory = BuiltinCategories.classify(categories, parsed)
                    }
                },
                label = { Text("Download URL") },
                placeholder = { Text("https://example.com/file.zip") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )

            Spacer(Modifier.height(8.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedButton(
                    onClick = { runProbe() },
                    enabled = !probing && Formatters.isValidHttpUrl(url)
                ) {
                    if (probing) {
                        CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp, color = colors.accent)
                    } else {
                        Icon(Icons.Rounded.Radar, null, modifier = Modifier.size(16.dp))
                    }
                    Spacer(Modifier.width(6.dp))
                    Text("Probe Info")
                }

                probeResult?.let { info ->
                    val summary = buildString {
                        append(Formatters.formatBytes(info.totalSize))
                        append(if (info.resumable) " • Resumable" else " • 1 conn")
                    }
                    Text(
                        text = summary,
                        color = if (info.resumable) colors.success else colors.warning,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium
                    )
                }
            }

            probeError?.let { err ->
                Text(
                    text = err,
                    color = colors.danger,
                    fontSize = 12.sp,
                    modifier = Modifier.padding(top = 6.dp)
                )
            }

            Spacer(Modifier.height(10.dp))

            OutlinedTextField(
                value = fileName,
                onValueChange = { fileName = it },
                label = { Text("File name (optional)") },
                placeholder = { Text("Auto-detected from server") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )

            Spacer(Modifier.height(10.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                // Category selector
                Box(modifier = Modifier.weight(1f)) {
                    val catName = categories.firstOrNull { it.id == selectedCategory }?.name ?: "Other"
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(colors.surfaceSunken)
                            .border(1.dp, colors.borderDefault, RoundedCornerShape(10.dp))
                            .clickable { catMenuOpen = true }
                            .padding(10.dp)
                    ) {
                        Text("Category", color = colors.textTertiary, fontSize = 10.sp)
                        Text(catName, color = colors.textPrimary, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                    }
                    DropdownMenu(expanded = catMenuOpen, onDismissRequest = { catMenuOpen = false }) {
                        categories.forEach { cat ->
                            DropdownMenuItem(
                                text = { Text(cat.name) },
                                onClick = { selectedCategory = cat.id; catMenuOpen = false }
                            )
                        }
                    }
                }

                // Queue selector
                Box(modifier = Modifier.weight(1f)) {
                    val qName = queues.firstOrNull { it.id == selectedQueue }?.name ?: "Main Queue"
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(colors.surfaceSunken)
                            .border(1.dp, colors.borderDefault, RoundedCornerShape(10.dp))
                            .clickable { queueMenuOpen = true }
                            .padding(10.dp)
                    ) {
                        Text("Queue", color = colors.textTertiary, fontSize = 10.sp)
                        Text(qName, color = colors.textPrimary, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                    }
                    DropdownMenu(expanded = queueMenuOpen, onDismissRequest = { queueMenuOpen = false }) {
                        queues.forEach { q ->
                            DropdownMenuItem(
                                text = { Text(q.name) },
                                onClick = { selectedQueue = q.id; queueMenuOpen = false }
                            )
                        }
                    }
                }
            }

            Spacer(Modifier.height(10.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text("Connections", color = colors.textSecondary, fontSize = 12.sp)
                Text("${connections.toInt()} parallel", color = colors.accent, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
            }
            Slider(
                value = connections,
                onValueChange = { connections = it },
                valueRange = 1f..32f,
                colors = SliderDefaults.colors(thumbColor = colors.accent, activeTrackColor = colors.accentSolid)
            )

            // Expandable Advanced options (Headers, Cookies, Auth, Checksum)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(8.dp))
                    .clickable { showAdvanced = !showAdvanced }
                    .padding(vertical = 6.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Advanced (Hash, Referer, Cookies, Auth)", color = colors.textSecondary, fontSize = 12.sp, fontWeight = FontWeight.Medium)
                Icon(
                    if (showAdvanced) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                    null,
                    tint = colors.textSecondary
                )
            }

            if (showAdvanced) {
                OutlinedTextField(
                    value = expectedHash,
                    onValueChange = { expectedHash = it },
                    label = { Text("Expected SHA-256 / MD5 (optional)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(6.dp))
                OutlinedTextField(
                    value = referrer,
                    onValueChange = { referrer = it },
                    label = { Text("Referer URL") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(6.dp))
                OutlinedTextField(
                    value = cookies,
                    onValueChange = { cookies = it },
                    label = { Text("Cookies header") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(6.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = basicUser,
                        onValueChange = { basicUser = it },
                        label = { Text("Auth User") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = basicPass,
                        onValueChange = { basicPass = it },
                        label = { Text("Auth Pass") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                }
            }

            Spacer(Modifier.height(14.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedButton(
                    onClick = {
                        if (!Formatters.isValidHttpUrl(url)) {
                            probeError = "Enter a valid URL"
                            return@OutlinedButton
                        }
                        controller.addDownload(
                            url = probeResult?.finalUrl ?: url,
                            fileName = fileName.ifBlank { probeResult?.fileName },
                            categoryId = selectedCategory,
                            queueId = selectedQueue,
                            connections = connections.toInt(),
                            expectedHash = expectedHash,
                            request = RequestOptions(
                                referrer = referrer.takeIf { it.isNotBlank() },
                                cookies = cookies.takeIf { it.isNotBlank() },
                                userAgent = userAgent.takeIf { it.isNotBlank() },
                                basicAuthUser = basicUser.takeIf { it.isNotBlank() },
                                basicAuthPass = basicPass.takeIf { it.isNotBlank() }
                            ),
                            startImmediately = false,
                            initialSize = probeResult?.totalSize ?: -1L,
                            initialMime = probeResult?.mimeType,
                            initialResumable = probeResult?.resumable ?: false,
                            initialEtag = probeResult?.etag,
                            initialLastModified = probeResult?.lastModified
                        )
                        onDismiss()
                    },
                    modifier = Modifier.weight(1f)
                ) {
                    Text("Download Later")
                }

                Button(
                    onClick = {
                        if (!Formatters.isValidHttpUrl(url)) {
                            probeError = "Enter a valid URL"
                            return@Button
                        }
                        controller.addDownload(
                            url = probeResult?.finalUrl ?: url,
                            fileName = fileName.ifBlank { probeResult?.fileName },
                            categoryId = selectedCategory,
                            queueId = selectedQueue,
                            connections = connections.toInt(),
                            expectedHash = expectedHash,
                            request = RequestOptions(
                                referrer = referrer.takeIf { it.isNotBlank() },
                                cookies = cookies.takeIf { it.isNotBlank() },
                                userAgent = userAgent.takeIf { it.isNotBlank() },
                                basicAuthUser = basicUser.takeIf { it.isNotBlank() },
                                basicAuthPass = basicPass.takeIf { it.isNotBlank() }
                            ),
                            startImmediately = true,
                            initialSize = probeResult?.totalSize ?: -1L,
                            initialMime = probeResult?.mimeType,
                            initialResumable = probeResult?.resumable ?: false,
                            initialEtag = probeResult?.etag,
                            initialLastModified = probeResult?.lastModified
                        )
                        onDismiss()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = colors.accentSolid, contentColor = colors.onAccent),
                    modifier = Modifier.weight(1f)
                ) {
                    Text("Download Now", fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }
}
