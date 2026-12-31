package com.prism.downloadmanager.ui.screens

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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Save
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.prism.downloadmanager.data.AccentColor
import com.prism.downloadmanager.data.AppSettings
import com.prism.downloadmanager.data.DownloadManagerController
import com.prism.downloadmanager.data.ThemeMode
import com.prism.downloadmanager.ui.components.GlassCard
import com.prism.downloadmanager.ui.theme.LocalPrismColors
import com.prism.downloadmanager.util.FileActions
import com.prism.downloadmanager.util.Formatters

@Composable
fun SettingsScreen(
    settings: AppSettings,
    controller: DownloadManagerController
) {
    val colors = LocalPrismColors.current
    val context = LocalContext.current

    var proxyHost by remember(settings.proxyHost) { mutableStateOf(settings.proxyHost) }
    var proxyPort by remember(settings.proxyPort) { mutableStateOf(if (settings.proxyPort > 0) settings.proxyPort.toString() else "") }
    var customSpeedKb by remember { mutableStateOf(if (settings.globalSpeedLimitBps > 0) (settings.globalSpeedLimitBps / 1024).toString() else "") }
    var userAgent by remember(settings.userAgent) { mutableStateOf(settings.userAgent) }

    LazyColumn(
        modifier = Modifier.fillMaxSize().background(colors.bgCanvas),
        contentPadding = PaddingValues(14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Text("Settings", color = colors.textPrimary, fontSize = 20.sp, fontWeight = FontWeight.Bold)
            Text("Customize appearance, multi-connection engine & Android behavior", color = colors.textTertiary, fontSize = 12.sp)
        }

        // Appearance (Theme + 6 Prism accents)
        item {
            GlassCard {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Appearance", color = colors.textPrimary, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        ThemeMode.entries.forEach { mode ->
                            val selected = settings.themeMode == mode
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(if (selected) colors.accentSolid else colors.surfaceSunken)
                                    .border(1.dp, if (selected) colors.accentSolid else colors.borderDefault, RoundedCornerShape(8.dp))
                                    .clickable { controller.updateSettings { it.copy(themeMode = mode) } }
                                    .padding(vertical = 8.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    mode.name.lowercase().replaceFirstChar { it.uppercase() },
                                    color = if (selected) colors.onAccent else colors.textSecondary,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                        }
                    }

                    Text("Accent color", color = colors.textTertiary, fontSize = 11.sp)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        AccentColor.entries.forEach { ac ->
                            val selected = settings.accentColor == ac
                            val swatch = Color(if (colors.isDark) ac.darkSolid else ac.lightSolid)
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                modifier = Modifier.clickable { controller.updateSettings { it.copy(accentColor = ac) } }
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(34.dp)
                                        .clip(CircleShape)
                                        .background(swatch)
                                        .border(if (selected) 2.5.dp else 1.dp, if (selected) colors.textPrimary else colors.borderDefault, CircleShape),
                                    contentAlignment = Alignment.Center
                                ) {
                                    if (selected) {
                                        Icon(Icons.Rounded.Check, null, tint = Color.White, modifier = Modifier.size(16.dp))
                                    }
                                }
                                Spacer(Modifier.height(3.dp))
                                Text(ac.label, color = colors.textTertiary, fontSize = 9.sp)
                            }
                        }
                    }

                    ToggleRow("Compact rows", "Show denser download cards", settings.compactRows) {
                        controller.updateSettings { s -> s.copy(compactRows = it) }
                    }
                }
            }
        }

        // Engine settings
        item {
            GlassCard {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Download Engine", color = colors.textPrimary, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                    Text("Save folder: ${settings.defaultSaveDir}", color = colors.textTertiary, fontSize = 11.sp)

                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("Default parallel connections", color = colors.textSecondary, fontSize = 12.sp)
                        Text("${settings.defaultConnections}", color = colors.accent, fontWeight = FontWeight.Bold)
                    }
                    Slider(
                        value = settings.defaultConnections.toFloat(),
                        onValueChange = { v -> controller.updateSettings { it.copy(defaultConnections = v.toInt()) } },
                        valueRange = 1f..32f,
                        colors = SliderDefaults.colors(thumbColor = colors.accent, activeTrackColor = colors.accentSolid)
                    )

                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("Max concurrent downloads", color = colors.textSecondary, fontSize = 12.sp)
                        Text("${settings.maxConcurrentDownloads}", color = colors.accent, fontWeight = FontWeight.Bold)
                    }
                    Slider(
                        value = settings.maxConcurrentDownloads.toFloat(),
                        onValueChange = { v -> controller.updateSettings { it.copy(maxConcurrentDownloads = v.toInt()) } },
                        valueRange = 1f..10f,
                        colors = SliderDefaults.colors(thumbColor = colors.accent, activeTrackColor = colors.accentSolid)
                    )

                    Text("Global speed limit (${if (settings.globalSpeedLimitBps > 0) Formatters.formatSpeed(settings.globalSpeedLimitBps) else "Unlimited"})", color = colors.textSecondary, fontSize = 12.sp)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf(0L to "Max", 512_000L to "500K", 2 * 1024 * 1024L to "2M", 10 * 1024 * 1024L to "10M").forEach { (bps, lbl) ->
                            val selected = settings.globalSpeedLimitBps == bps
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(if (selected) colors.accentSolid else colors.surfaceSunken)
                                    .clickable {
                                        controller.updateSettings { it.copy(globalSpeedLimitBps = bps) }
                                        customSpeedKb = if (bps > 0) (bps / 1024).toString() else ""
                                    }
                                    .padding(vertical = 6.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(lbl, color = if (selected) colors.onAccent else colors.textSecondary, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                            }
                        }
                    }
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = customSpeedKb,
                            onValueChange = { customSpeedKb = it.filter(Char::isDigit) },
                            label = { Text("Custom KB/s (0 = max)") },
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                        Button(
                            onClick = {
                                val kb = customSpeedKb.toLongOrNull() ?: 0L
                                controller.updateSettings { it.copy(globalSpeedLimitBps = kb * 1024L) }
                                controller.showToast("Speed limit updated")
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = colors.accentSolid, contentColor = colors.onAccent)
                        ) { Text("Set") }
                    }

                    ToggleRow("Use category subfolders", "Save Video/, Music/, Apps & Files/ separately", settings.useCategorySubfolders) {
                        controller.updateSettings { s -> s.copy(useCategorySubfolders = it) }
                    }
                    ToggleRow("Wi-Fi only downloads", "Pause queue automatically on mobile data", settings.wifiOnly) {
                        controller.updateSettings { s -> s.copy(wifiOnly = it) }
                    }
                    ToggleRow("Auto-verify SHA-256", "Calculate checksum after completion", settings.autoCheckHash) {
                        controller.updateSettings { s -> s.copy(autoCheckHash = it) }
                    }
                }
            }
        }

        // Capture & Network
        item {
            GlassCard {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Capture & Network", color = colors.textPrimary, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                    ToggleRow("Browser ad blocker", "Block ads, trackers, popups & redirect spam in Browser", settings.browserBlockAds) {
                        controller.updateSettings { s -> s.copy(browserBlockAds = it) }
                    }
                    ToggleRow("Clipboard URL monitor", "Offer quick-add chip when returning to app", settings.clipboardMonitor) {
                        controller.updateSettings { s -> s.copy(clipboardMonitor = it) }
                    }
                    ToggleRow("Notifications", "Show live progress & completion alerts", settings.showNotifications) {
                        controller.updateSettings { s -> s.copy(showNotifications = it) }
                    }
                    OutlinedTextField(
                        value = userAgent,
                        onValueChange = { userAgent = it },
                        label = { Text("Default User-Agent") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf("none", "http", "socks").forEach { pt ->
                            val selected = settings.proxyType == pt
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(if (selected) colors.accentSolid else colors.surfaceSunken)
                                    .clickable { controller.updateSettings { it.copy(proxyType = pt) } }
                                    .padding(vertical = 6.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(pt.uppercase(), color = if (selected) colors.onAccent else colors.textSecondary, fontSize = 11.sp)
                            }
                        }
                    }
                    if (settings.proxyType != "none") {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedTextField(
                                value = proxyHost,
                                onValueChange = { proxyHost = it },
                                label = { Text("Proxy host") },
                                singleLine = true,
                                modifier = Modifier.weight(2f)
                            )
                            OutlinedTextField(
                                value = proxyPort,
                                onValueChange = { proxyPort = it.filter(Char::isDigit) },
                                label = { Text("Port") },
                                singleLine = true,
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                    OutlinedButton(
                        onClick = {
                            controller.updateSettings {
                                it.copy(
                                    userAgent = userAgent.ifBlank { "Prism/1.4.5 (Android)" },
                                    proxyHost = proxyHost.trim(),
                                    proxyPort = proxyPort.toIntOrNull() ?: 0
                                )
                            }
                            controller.showToast("Network settings saved")
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Rounded.Save, null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Save Network Settings")
                    }
                }
            }
        }

        // Data & About
        item {
            GlassCard {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Backup & Maintenance", color = colors.textPrimary, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(
                            onClick = {
                                val json = controller.exportBackupJson()
                                FileActions.copyToClipboard(context, "Prism JSON Backup", json)
                            },
                            modifier = Modifier.weight(1f)
                        ) { Text("Copy Backup JSON", fontSize = 11.sp) }
                        OutlinedButton(
                            onClick = { controller.clearCompletedHistory() },
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Rounded.DeleteSweep, null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Clear Done", fontSize = 11.sp)
                        }
                    }
                }
            }
        }

        item {
            GlassCard {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Rounded.Info, null, tint = colors.accent, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Prism Download Manager for Android v1.4.5", color = colors.textPrimary, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                    }
                    Text(
                        "Adapted from FortoGraphy/prism-download-manager v1.4.5 (MIT License). Includes multi-connection dynamic segmentation (up to 32 threads), work-stealing, crash-safe resume, HLS (.m3u8) AES-128 streaming, .txt import, batch patterns, site grabber, built-in Web Sniffer browser, live MB/s speed graph, SHA-256 verification, ZIP extract, queues & scheduler, and connection diagnostics.",
                        color = colors.textTertiary,
                        fontSize = 11.sp
                    )
                    Text(
                        "Desktop-only features omitted on Android: MV3 desktop native-messaging host (replaced by built-in Browser + Share intent), desktop yt-dlp/ffmpeg binaries, embedded BitTorrent daemon, MCP/CLI server, AV CLI scanner, and PC shutdown/sleep actions.",
                        color = colors.textTertiary,
                        fontSize = 10.sp
                    )
                }
            }
        }

        item { Spacer(Modifier.height(72.dp)) }
    }
}

@Composable
private fun ToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    val colors = LocalPrismColors.current
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(title, color = colors.textPrimary, fontSize = 13.sp, fontWeight = FontWeight.Medium)
            Text(subtitle, color = colors.textTertiary, fontSize = 11.sp)
        }
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}
