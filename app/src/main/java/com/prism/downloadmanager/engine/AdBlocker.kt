package com.prism.downloadmanager.engine

import android.webkit.WebResourceResponse
import java.io.ByteArrayInputStream
import java.net.URI
import java.util.Locale

/**
 * Built-in ad, tracker, popunder, and redirect blocker for Prism's Web Sniffer Browser.
 * Fast O(subdomain depth) domain suffix lookup + safe path heuristics so video/media
 * streams (.mp4, .m3u8, .webm, .mp3, .ts) are never accidentally broken.
 */
object AdBlocker {

    private val blockedHosts: HashSet<String> = hashSetOf(
        // Google Ads & Tracking
        "doubleclick.net",
        "googlesyndication.com",
        "googleadservices.com",
        "googletagmanager.com",
        "googletagservices.com",
        "google-analytics.com",
        "pagead2.googlesyndication.com",
        "adservice.google.com",
        "adservice.google.co.in",
        "imasdk.googleapis.com",
        // Major Ad Networks & Exchanges
        "adnxs.com",
        "adsrvr.org",
        "advertising.com",
        "adform.net",
        "adroll.com",
        "adsafeprotected.com",
        "amazon-adsystem.com",
        "applovin.com",
        "applvn.com",
        "criteo.com",
        "criteo.net",
        "demdex.net",
        "exponential.com",
        "inmobi.com",
        "ironsrc.com",
        "media.net",
        "moatads.com",
        "mopub.com",
        "openx.net",
        "pubmatic.com",
        "quantserve.com",
        "rubiconproject.com",
        "scorecardresearch.com",
        "serving-sys.com",
        "smartadserver.com",
        "unityads.unity3d.com",
        "vungle.com",
        "yieldmo.com",
        "zedo.com",
        // Native / Content Recommendation Ads
        "taboola.com",
        "outbrain.com",
        "mgid.com",
        "revcontent.com",
        "zergnet.com",
        "content.ad",
        "ligatus.com",
        "teads.tv",
        // Popunder / Redirect / Push Spam Networks
        "popads.net",
        "popcash.net",
        "propellerads.com",
        "propellerclick.com",
        "adsterra.com",
        "highperformanceformat.com",
        "highcpmgate.com",
        "effectivegatecpm.com",
        "profitabledisplaynetwork.com",
        "exoclick.com",
        "exosrv.com",
        "juicyads.com",
        "trafficjunky.net",
        "trafficfactory.biz",
        "hilltopads.net",
        "hilltopads.com",
        "adcash.com",
        "clickadu.com",
        "clickaine.com",
        "bidvertiser.com",
        "yllix.com",
        "a-ads.com",
        "coinzilla.com",
        "richads.com",
        "evadav.com",
        "galaksion.com",
        "monetag.com",
        "alwingulla.com",
        "oarders.com",
        "onclickads.net",
        "onclickmax.com",
        "realsrv.com",
        "syndication.realsrv.com",
        "magsrv.com",
        "pemsrv.com",
        "acint.net",
        "betterbanners.net",
        "shorte.st",
        "adf.ly",
        "ouo.press",
        "linkvertise.com",
        // Analytics / Trackers / Session Recorders
        "hotjar.com",
        "clarity.ms",
        "mouseflow.com",
        "fullstory.com",
        "mixpanel.com",
        "segment.io",
        "appsflyer.com",
        "adjust.com",
        "branch.io",
        "chartbeat.com",
        "newrelic.com",
        "nr-data.net",
        "an.yandex.ru",
        "mc.yandex.ru",
        "connect.facebook.net",
        "pixel.facebook.com",
        "ads-twitter.com",
        "analytics.twitter.com",
        "ads.tiktok.com",
        "analytics.tiktok.com",
        // Crypto miners
        "coinhive.com",
        "coin-hive.com",
        "jsecoin.com",
        "cryptoloot.pro",
        "minero.cc"
    )

    private val adPathHints = listOf(
        "/pagead/",
        "/pagead2/",
        "/ads/ga-audiences",
        "/adserver/",
        "/adservice/",
        "/popunder",
        "/popads",
        "/prebid",
        "/adsbygoogle.js",
        "/gpt.js",
        "/show_ads.js",
        "/ads.js",
        "/adframe",
        "/advert.js",
        "/vast.xml",
        "/vmap.xml"
    )

    private val mediaExtensions = listOf(".m3u8", ".mp4", ".webm", ".mp3", ".m4a", ".ts", ".mkv")

    private val spamSchemes = setOf("intent", "market", "itms", "itms-apps", "tel", "sms", "tg", "whatsapp")

    /**
     * Checks if the given URL belongs to a known ad/tracker host or obvious ad script path.
     */
    fun isBlockedUrl(url: String): Boolean {
        if (url.isBlank()) return false
        val lower = url.lowercase(Locale.US)
        if (!lower.startsWith("http://") && !lower.startsWith("https://")) {
            return false
        }

        // Never block direct media/video streams from legitimate CDNs unless the host itself is an ad network
        val host = extractHost(lower) ?: return false
        if (isBlockedHost(host)) return true

        val pathPart = lower.substringAfter("://").substringAfter('/', "").substringBefore('?')
        if (mediaExtensions.any { pathPart.endsWith(it) }) {
            return false
        }

        return adPathHints.any { lower.contains(it) }
    }

    /**
     * Blocks spam/popup redirect schemes (like intent:// or ad-network redirects) when navigating.
     */
    fun isBlockedNavigation(url: String): Boolean {
        val lower = url.lowercase(Locale.US).trim()
        val scheme = lower.substringBefore(':', "")
        if (scheme in spamSchemes) return true
        return isBlockedUrl(url)
    }

    fun isBlockedHost(rawHost: String): Boolean {
        var host = rawHost.lowercase(Locale.US).trim().removePrefix("www.")
        while (host.isNotEmpty()) {
            if (host in blockedHosts) return true
            val dot = host.indexOf('.')
            if (dot < 0) break
            host = host.substring(dot + 1)
        }
        return false
    }

    private fun extractHost(url: String): String? {
        return runCatching { URI(url).host?.lowercase(Locale.US) }.getOrNull()
    }

    /**
     * Empty 204-style response returned by WebViewClient.shouldInterceptRequest for blocked ads.
     */
    fun emptyResponse(): WebResourceResponse {
        return WebResourceResponse(
            "text/plain",
            "utf-8",
            204,
            "Blocked",
            emptyMap(),
            ByteArrayInputStream(ByteArray(0))
        )
    }

    /**
     * Lightweight cosmetic filter JS that hides common ad slots, sticky banners,
     * and full-screen clickjacking overlays without breaking video players.
     */
    const val COSMETIC_FILTER_JS: String = """
        (function() {
            try {
                if (document.getElementById('prism-adblock-style')) return;
                var style = document.createElement('style');
                style.id = 'prism-adblock-style';
                style.textContent = [
                    'ins.adsbygoogle',
                    '[id^="google_ads_"]',
                    '[id^="div-gpt-ad"]',
                    '[class*="adsbygoogle"]',
                    '[class*="taboola"]',
                    '[id*="taboola"]',
                    '[class*="outbrain"]',
                    '[id*="outbrain"]',
                    '[class*="mgid"]',
                    '.ad-banner',
                    '.ad-container',
                    '.ad-slot',
                    '.ad-wrapper',
                    '.adsbox',
                    '.sponsored-content',
                    '.popunder-overlay',
                    'iframe[src*="doubleclick"]',
                    'iframe[src*="googlesyndication"]',
                    'iframe[src*="adsterra"]',
                    'iframe[src*="exoclick"]',
                    'iframe[src*="propellerads"]',
                    'iframe[src*="popads"]',
                    'iframe[id^="aswift_"]'
                ].join(',') + ' { display: none !important; visibility: hidden !important; height: 0 !important; min-height: 0 !important; pointer-events: none !important; }';
                (document.head || document.documentElement).appendChild(style);
            } catch (e) {}
        })();
    """
}
