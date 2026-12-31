package com.prism.downloadmanager

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Build
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.prism.downloadmanager.data.BuiltinCategories
import com.prism.downloadmanager.data.GrabbedLink
import com.prism.downloadmanager.engine.BatchExpander
import com.prism.downloadmanager.engine.FileNameResolver
import com.prism.downloadmanager.ui.screens.AddDownloadDialog
import com.prism.downloadmanager.ui.screens.BrowserSnifferScreen
import com.prism.downloadmanager.ui.screens.DetailsScreen
import com.prism.downloadmanager.ui.screens.DownloadsScreen
import com.prism.downloadmanager.ui.screens.LinkPickerDialog
import com.prism.downloadmanager.ui.screens.SettingsScreen
import com.prism.downloadmanager.ui.screens.ToolsScreen
import com.prism.downloadmanager.ui.theme.LocalPrismColors
import com.prism.downloadmanager.ui.theme.PrismTheme
import com.prism.downloadmanager.util.FileActions
import com.prism.downloadmanager.util.Formatters

private data class AddDialogPayload(
    val url: String = "",
    val fileName: String? = null,
    val referrer: String? = null,
    val cookies: String? = null,
    val userAgent: String? = null
)

private data class PickerPayload(
    val title: String,
    val links: List<GrabbedLink>
)

class MainActivity : ComponentActivity() {

    private var pendingAddPayload = mutableStateOf<AddDialogPayload?>(null)
    private var pendingPickerPayload = mutableStateOf<PickerPayload?>(null)
    private var clipboardDetectedUrl = mutableStateOf<String?>(null)
    private var lastIgnoredClipboard: String? = null

    private val notificationPermissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        requestRuntimePermissions()
        handleIncomingIntent(intent)

        setContent {
            val controller = PrismApp.instance.controller
            val settings by controller.settings.collectAsState()
            val downloads by controller.downloads.collectAsState()
            val categories by controller.categories.collectAsState()
            val queues by controller.queues.collectAsState()
            val schedules by controller.schedules.collectAsState()
            val speedHistory by controller.speedHistory.collectAsState()
            val diagnostics by controller.diagnostics.collectAsState()
            val toastMsg by controller.toastMessage.collectAsState()

            var currentTab by remember { mutableIntStateOf(0) }
            var openedDetailId by remember { mutableStateOf<String?>(null) }

            LaunchedEffect(toastMsg) {
                toastMsg?.let { msg ->
                    Toast.makeText(this@MainActivity, msg, Toast.LENGTH_SHORT).show()
                    controller.clearToast()
                }
            }

            PrismTheme(themeMode = settings.themeMode, accentColor = settings.accentColor) {
                val colors = LocalPrismColors.current
                val detailItem = openedDetailId?.let { id -> downloads.firstOrNull { it.id == id } }

                // Prevent phone back button from exiting the app when on Details or another tab
                // (BrowserSnifferScreen's own BackHandler takes priority while WebView can go back)
                BackHandler(enabled = detailItem != null) {
                    openedDetailId = null
                }
                BackHandler(enabled = detailItem == null && currentTab != 0) {
                    currentTab = 0
                }

                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(colors.bgCanvas)
                        .windowInsetsPadding(WindowInsets.statusBars)
                        .windowInsetsPadding(WindowInsets.navigationBars)
                ) {
                    if (detailItem != null) {
                        DetailsScreen(
                            item = detailItem,
                            speedSamples = speedHistory[detailItem.id].orEmpty(),
                            diagnostics = diagnostics[detailItem.id].orEmpty(),
                            controller = controller,
                            onBack = { openedDetailId = null }
                        )
                    } else {
                        Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                            when (currentTab) {
                                0 -> DownloadsScreen(
                                    downloads = downloads,
                                    categories = categories,
                                    settings = settings,
                                    clipboardUrl = clipboardDetectedUrl.value,
                                    controller = controller,
                                    onDismissClipboard = {
                                        lastIgnoredClipboard = clipboardDetectedUrl.value
                                        clipboardDetectedUrl.value = null
                                    },
                                    onAddClick = { url -> pendingAddPayload.value = AddDialogPayload(url = url) },
                                    onOpenDetails = { openedDetailId = it.id }
                                )
                                1 -> BrowserSnifferScreen(
                                    settings = settings,
                                    controller = controller,
                                    onDownloadIntercepted = { url, name, ref, cookies, ua ->
                                        pendingAddPayload.value = AddDialogPayload(url, name, ref, cookies, ua)
                                    }
                                )
                                2 -> ToolsScreen(
                                    queues = queues,
                                    schedules = schedules,
                                    categories = categories,
                                    controller = controller,
                                    onOpenLinkPicker = { title, links ->
                                        pendingPickerPayload.value = PickerPayload(title, links)
                                    }
                                )
                                3 -> SettingsScreen(
                                    settings = settings,
                                    controller = controller
                                )
                            }
                        }

                        PrismBottomNav(
                            currentTab = currentTab,
                            onSelectTab = { currentTab = it }
                        )
                    }
                }

                pendingAddPayload.value?.let { payload ->
                    AddDownloadDialog(
                        initialUrl = payload.url,
                        initialFileName = payload.fileName,
                        initialReferrer = payload.referrer,
                        initialCookies = payload.cookies,
                        initialUserAgent = payload.userAgent,
                        controller = controller,
                        categories = categories,
                        queues = queues,
                        defaultConnections = settings.defaultConnections,
                        onDismiss = { pendingAddPayload.value = null }
                    )
                }

                pendingPickerPayload.value?.let { picker ->
                    LinkPickerDialog(
                        title = picker.title,
                        links = picker.links,
                        onConfirm = { selected ->
                            controller.addBatchDownloads(selected.map { it.url })
                            pendingPickerPayload.value = null
                            currentTab = 0
                        },
                        onDismiss = { pendingPickerPayload.value = null }
                    )
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        val controller = PrismApp.instance.controller
        if (controller.settings.value.clipboardMonitor) {
            val url = FileActions.readClipboardUrl(this)
            if (url != null && url != lastIgnoredClipboard) {
                clipboardDetectedUrl.value = url
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIncomingIntent(intent)
    }

    private fun handleIncomingIntent(intent: Intent?) {
        if (intent == null) return
        when (intent.action) {
            Intent.ACTION_SEND -> {
                val sharedText = intent.getStringExtra(Intent.EXTRA_TEXT) ?: return
                val urls = Formatters.extractUrlsFromText(sharedText)
                if (urls.size == 1) {
                    pendingAddPayload.value = AddDialogPayload(url = urls.first())
                } else if (urls.size > 1) {
                    val links = urls.map { u ->
                        val lbl = FileNameResolver.parseFromUrl(u) ?: u.takeLast(32)
                        GrabbedLink(u, lbl, BuiltinCategories.classify(BuiltinCategories.list, lbl), BuiltinCategories.extensionOf(lbl))
                    }
                    pendingPickerPayload.value = PickerPayload("Shared Links", links)
                }
            }
            Intent.ACTION_VIEW -> {
                val data = intent.data ?: return
                if (data.scheme == "http" || data.scheme == "https") {
                    pendingAddPayload.value = AddDialogPayload(url = data.toString())
                } else if (data.scheme == "content" || data.scheme == "file") {
                    runCatching {
                        contentResolver.openInputStream(data)?.bufferedReader()?.use { it.readText() }.orEmpty()
                    }.onSuccess { text ->
                        val urls = BatchExpander.parseTextLinkList(text)
                        if (urls.isNotEmpty()) {
                            val links = urls.map { u ->
                                val lbl = FileNameResolver.parseFromUrl(u) ?: u.takeLast(32)
                                GrabbedLink(u, lbl, BuiltinCategories.classify(BuiltinCategories.list, lbl), BuiltinCategories.extensionOf(lbl))
                            }
                            pendingPickerPayload.value = PickerPayload("Links from .txt", links)
                        }
                    }
                }
            }
        }
    }

    private fun requestRuntimePermissions() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
    }
}

@Composable
private fun PrismBottomNav(
    currentTab: Int,
    onSelectTab: (Int) -> Unit
) {
    val colors = LocalPrismColors.current
    val items = listOf(
        Triple(0, "Downloads", Icons.Rounded.Download),
        Triple(1, "Browser", Icons.Rounded.Public),
        Triple(2, "Tools", Icons.Rounded.Build),
        Triple(3, "Settings", Icons.Rounded.Settings)
    )

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(colors.surfaceBase)
            .border(0.5.dp, colors.borderSubtle)
            .padding(horizontal = 8.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.SpaceAround,
        verticalAlignment = Alignment.CenterVertically
    ) {
        items.forEach { (idx, label, icon: ImageVector) ->
            val selected = currentTab == idx
            Column(
                modifier = Modifier
                    .clip(RoundedCornerShape(12.dp))
                    .background(if (selected) colors.accentSoft else androidx.compose.ui.graphics.Color.Transparent)
                    .clickable { onSelectTab(idx) }
                    .padding(horizontal = 16.dp, vertical = 6.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = label,
                    tint = if (selected) colors.accent else colors.textTertiary,
                    modifier = Modifier.size(21.dp)
                )
                Spacer(Modifier.size(2.dp))
                Text(
                    text = label,
                    color = if (selected) colors.accent else colors.textTertiary,
                    fontSize = 10.sp,
                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium
                )
            }
        }
    }
}
