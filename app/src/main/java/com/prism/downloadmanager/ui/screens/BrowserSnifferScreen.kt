package com.prism.downloadmanager.ui.screens

import android.annotation.SuppressLint
import android.os.Message
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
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
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DesktopWindows
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.VideoLibrary
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import com.prism.downloadmanager.data.AppSettings
import com.prism.downloadmanager.data.DownloadManagerController
import com.prism.downloadmanager.data.GrabbedLink
import com.prism.downloadmanager.engine.AdBlocker
import com.prism.downloadmanager.engine.FileNameResolver
import com.prism.downloadmanager.ui.components.CategoryIconTile
import com.prism.downloadmanager.ui.theme.LocalPrismColors
import com.prism.downloadmanager.util.Formatters

/**
 * Built-in Web Sniffer Browser (Android replacement for Prism's desktop MV3 browser extension).
 * - Built-in Ad Blocker (network request blocking, popup/redirect blocking, cosmetic CSS hiding).
 * - Proper Android Back Button handling (closes media sheet or navigates WebView back before leaving tab).
 * - Intercepts file downloads directly into Prism (with cookies, Referer, User-Agent).
 * - Sniffs direct video/audio/HLS (.m3u8) URLs loaded by the page.
 * - Leaves Google Photos "Download all" to the browser (Prism v1.4.5 fix #553).
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun BrowserSnifferScreen(
    settings: AppSettings,
    controller: DownloadManagerController,
    onDownloadIntercepted: (url: String, fileName: String?, referrer: String?, cookies: String?, ua: String?) -> Unit
) {
    val colors = LocalPrismColors.current
    var urlInput by remember { mutableStateOf("https://prismdl.site") }
    var progress by remember { mutableIntStateOf(0) }
    var webViewRef by remember { mutableStateOf<WebView?>(null) }
    var canGoBack by remember { mutableStateOf(false) }
    var canGoForward by remember { mutableStateOf(false) }
    var showMediaSheet by remember { mutableStateOf(false) }
    var blockedAdsCount by remember { mutableIntStateOf(0) }
    val sniffedMedia = remember { mutableStateListOf<GrabbedLink>() }

    val adBlockEnabled by rememberUpdatedState(settings.browserBlockAds)

    // Fix: Phone back button navigates WebView back (or closes media sheet) instead of exiting app!
    BackHandler(enabled = showMediaSheet || canGoBack) {
        if (showMediaSheet) {
            showMediaSheet = false
        } else if (webViewRef?.canGoBack() == true) {
            webViewRef?.goBack()
        } else {
            canGoBack = false
        }
    }

    fun syncHistory(view: WebView?) {
        canGoBack = view?.canGoBack() == true
        canGoForward = view?.canGoForward() == true
    }

    fun navigate(raw: String) {
        val trimmed = raw.trim()
        val target = when {
            trimmed.startsWith("http://", true) || trimmed.startsWith("https://", true) -> trimmed
            trimmed.contains('.') && !trimmed.contains(' ') -> "https://$trimmed"
            else -> "https://duckduckgo.com/?q=${java.net.URLEncoder.encode(trimmed, "UTF-8")}"
        }
        urlInput = target
        sniffedMedia.clear()
        blockedAdsCount = 0
        webViewRef?.loadUrl(target)
    }

    Box(modifier = Modifier.fillMaxSize().background(colors.bgCanvas)) {
        Column(modifier = Modifier.fillMaxSize()) {
            // Address bar + navigation + ad blocker shield
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(colors.surfaceBase)
                    .border(0.5.dp, colors.borderSubtle)
                    .padding(horizontal = 4.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(
                    onClick = { webViewRef?.goBack(); syncHistory(webViewRef) },
                    enabled = canGoBack,
                    modifier = Modifier.size(32.dp)
                ) {
                    Icon(
                        Icons.AutoMirrored.Rounded.ArrowBack,
                        "Back",
                        tint = if (canGoBack) colors.textPrimary else colors.textTertiary.copy(alpha = 0.4f),
                        modifier = Modifier.size(18.dp)
                    )
                }
                IconButton(
                    onClick = { webViewRef?.goForward(); syncHistory(webViewRef) },
                    enabled = canGoForward,
                    modifier = Modifier.size(32.dp)
                ) {
                    Icon(
                        Icons.AutoMirrored.Rounded.ArrowForward,
                        "Forward",
                        tint = if (canGoForward) colors.textPrimary else colors.textTertiary.copy(alpha = 0.4f),
                        modifier = Modifier.size(18.dp)
                    )
                }
                OutlinedTextField(
                    value = urlInput,
                    onValueChange = { urlInput = it },
                    singleLine = true,
                    placeholder = { Text("Enter URL or search") },
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Go),
                    keyboardActions = KeyboardActions(onGo = { navigate(urlInput) }),
                    modifier = Modifier.weight(1f)
                )
                IconButton(
                    onClick = {
                        val next = !settings.browserBlockAds
                        controller.updateSettings { it.copy(browserBlockAds = next) }
                        controller.showToast(
                            if (next) "Ad blocker ON ($blockedAdsCount blocked)" else "Ad blocker OFF"
                        )
                        webViewRef?.reload()
                    },
                    modifier = Modifier.size(34.dp)
                ) {
                    BadgedBox(
                        badge = {
                            if (settings.browserBlockAds && blockedAdsCount > 0) {
                                Badge(containerColor = colors.success) {
                                    Text(
                                        text = if (blockedAdsCount > 99) "99+" else "$blockedAdsCount",
                                        fontSize = 8.sp
                                    )
                                }
                            }
                        }
                    ) {
                        Icon(
                            Icons.Rounded.Shield,
                            "Ad Blocker",
                            tint = if (settings.browserBlockAds) colors.success else colors.textTertiary,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
                IconButton(onClick = { webViewRef?.reload() }, modifier = Modifier.size(32.dp)) {
                    Icon(Icons.Rounded.Refresh, "Reload", tint = colors.textSecondary, modifier = Modifier.size(18.dp))
                }
                IconButton(
                    onClick = {
                        val next = !settings.browserDesktopMode
                        controller.updateSettings { it.copy(browserDesktopMode = next) }
                        webViewRef?.settings?.userAgentString = if (next) {
                            "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/128.0.0.0 Safari/537.36"
                        } else null
                        webViewRef?.reload()
                    },
                    modifier = Modifier.size(32.dp)
                ) {
                    Icon(
                        Icons.Rounded.DesktopWindows,
                        "Desktop mode",
                        tint = if (settings.browserDesktopMode) colors.accent else colors.textTertiary,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }

            if (progress in 1..99) {
                LinearProgressIndicator(
                    progress = { progress / 100f },
                    color = colors.accent,
                    trackColor = colors.trackBg,
                    modifier = Modifier.fillMaxWidth().height(2.dp)
                )
            }

            AndroidView(
                modifier = Modifier.weight(1f).fillMaxWidth(),
                factory = { ctx ->
                    WebView(ctx).apply {
                        this.settings.javaScriptEnabled = true
                        this.settings.domStorageEnabled = true
                        this.settings.loadWithOverviewMode = true
                        this.settings.useWideViewPort = true
                        this.settings.builtInZoomControls = true
                        this.settings.displayZoomControls = false
                        // Block automatic popup windows (popunders / ad tabs)
                        this.settings.javaScriptCanOpenWindowsAutomatically = false
                        this.settings.setSupportMultipleWindows(true)
                        CookieManager.getInstance().setAcceptCookie(true)
                        CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)

                        webChromeClient = object : WebChromeClient() {
                            override fun onProgressChanged(view: WebView?, newProgress: Int) {
                                progress = newProgress
                                if (newProgress == 100) {
                                    syncHistory(view)
                                }
                            }

                            override fun onCreateWindow(
                                view: WebView?,
                                isDialog: Boolean,
                                isUserGesture: Boolean,
                                resultMsg: Message?
                            ): Boolean {
                                val hit = view?.hitTestResult
                                val targetUrl = hit?.extra
                                if (adBlockEnabled) {
                                    if (targetUrl.isNullOrBlank() || AdBlocker.isBlockedNavigation(targetUrl)) {
                                        view?.post { blockedAdsCount++ }
                                        return false
                                    }
                                }
                                // Open legitimate new-tab links inside the same WebView so Back button works cleanly
                                if (!targetUrl.isNullOrBlank() && Formatters.isValidHttpUrl(targetUrl)) {
                                    view?.loadUrl(targetUrl)
                                }
                                return false
                            }
                        }

                        webViewClient = object : WebViewClient() {
                            override fun onPageStarted(view: WebView?, url: String?, favicon: android.graphics.Bitmap?) {
                                if (!url.isNullOrBlank()) urlInput = url
                                syncHistory(view)
                            }

                            override fun onPageFinished(view: WebView?, url: String?) {
                                if (!url.isNullOrBlank()) urlInput = url
                                syncHistory(view)
                                if (adBlockEnabled) {
                                    view?.evaluateJavascript(AdBlocker.COSMETIC_FILTER_JS, null)
                                }
                            }

                            override fun doUpdateVisitedHistory(view: WebView?, url: String?, isReload: Boolean) {
                                super.doUpdateVisitedHistory(view, url, isReload)
                                if (!url.isNullOrBlank()) urlInput = url
                                syncHistory(view)
                            }

                            override fun shouldOverrideUrlLoading(
                                view: WebView?,
                                request: WebResourceRequest?
                            ): Boolean {
                                val targetUrl = request?.url?.toString() ?: return false
                                if (adBlockEnabled && AdBlocker.isBlockedNavigation(targetUrl)) {
                                    view?.post { blockedAdsCount++ }
                                    return true // block redirect / ad spam scheme
                                }
                                return false
                            }

                            override fun shouldInterceptRequest(
                                view: WebView?,
                                request: WebResourceRequest?
                            ): WebResourceResponse? {
                                val reqUrl = request?.url?.toString() ?: return null

                                // Built-in Ad Blocker: block ads, trackers, and popunders before loading
                                if (adBlockEnabled && AdBlocker.isBlockedUrl(reqUrl)) {
                                    view?.post { blockedAdsCount++ }
                                    return AdBlocker.emptyResponse()
                                }

                                val lower = reqUrl.substringBefore('?').lowercase()
                                val isMedia = lower.endsWith(".m3u8") || lower.endsWith(".mp4") ||
                                    lower.endsWith(".webm") || lower.endsWith(".mp3") || lower.endsWith(".m4a")
                                if (isMedia) {
                                    val label = FileNameResolver.parseFromUrl(reqUrl) ?: reqUrl.takeLast(32)
                                    val headers = request.requestHeaders ?: emptyMap()
                                    view?.post {
                                        if (sniffedMedia.none { it.url == reqUrl }) {
                                            sniffedMedia.add(
                                                GrabbedLink(
                                                    url = reqUrl,
                                                    label = label,
                                                    categoryId = if (lower.endsWith(".mp3") || lower.endsWith(".m4a")) "music" else "video",
                                                    extension = label.substringAfterLast('.', ""),
                                                    isMediaStream = lower.endsWith(".m3u8"),
                                                    headers = headers
                                                )
                                            )
                                        }
                                    }
                                }
                                return super.shouldInterceptRequest(view, request)
                            }
                        }

                        setDownloadListener { dlUrl, userAgent, contentDisposition, mimeType, _ ->
                            // Prism v1.4.5 fix (#553): leave Google Photos "Download all" to the browser
                            if (Formatters.isGooglePhotosDownloadAll(dlUrl)) {
                                controller.showToast("Google Photos Download All requires browser session")
                                return@setDownloadListener
                            }
                            val cookies = CookieManager.getInstance().getCookie(dlUrl)
                            val name = FileNameResolver.resolve(dlUrl, contentDisposition, mimeType)
                            onDownloadIntercepted(dlUrl, name, this.url, cookies, userAgent)
                        }

                        loadUrl(urlInput)
                        webViewRef = this
                    }
                }
            )
        }

        // Floating sniffed media button
        if (sniffedMedia.isNotEmpty()) {
            FloatingActionButton(
                onClick = { showMediaSheet = true },
                containerColor = colors.accentSolid,
                contentColor = colors.onAccent,
                modifier = Modifier.align(Alignment.BottomEnd).padding(16.dp)
            ) {
                BadgedBox(badge = { Badge { Text("${sniffedMedia.size}") } }) {
                    Icon(Icons.Rounded.VideoLibrary, "Sniffed media")
                }
            }
        }
    }

    if (showMediaSheet) {
        Dialog(onDismissRequest = { showMediaSheet = false }) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(18.dp))
                    .background(colors.surfaceRaised)
                    .border(1.dp, colors.borderStrong, RoundedCornerShape(18.dp))
                    .padding(16.dp)
            ) {
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Sniffed Media (${sniffedMedia.size})", color = colors.textPrimary, fontWeight = FontWeight.Bold, fontSize = 16.sp)
                    IconButton(onClick = { showMediaSheet = false }) {
                        Icon(Icons.Rounded.Close, "Close", tint = colors.textSecondary)
                    }
                }
                Spacer(Modifier.height(8.dp))
                LazyColumn(
                    modifier = Modifier.fillMaxWidth().height(320.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(sniffedMedia) { media ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .background(colors.surfaceSunken)
                                .clickable {
                                    val cookies = CookieManager.getInstance().getCookie(media.url)
                                    onDownloadIntercepted(media.url, media.label, urlInput, cookies, null)
                                    showMediaSheet = false
                                }
                                .padding(10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            CategoryIconTile(media.categoryId, size = 34.dp)
                            Spacer(Modifier.width(10.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(media.label, color = colors.textPrimary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(
                                    if (media.isMediaStream) "HLS Stream (.m3u8)" else media.url,
                                    color = if (media.isMediaStream) colors.accent else colors.textTertiary,
                                    fontSize = 10.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Icon(Icons.Rounded.Download, "Grab", tint = colors.accent)
                        }
                    }
                }
            }
        }
    }
}
