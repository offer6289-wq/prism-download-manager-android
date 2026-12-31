package com.prism.downloadmanager.engine

import com.prism.downloadmanager.data.BuiltinCategories
import com.prism.downloadmanager.data.GrabbedLink
import com.prism.downloadmanager.util.Formatters
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.net.URI
import java.util.concurrent.TimeUnit

/**
 * Lightweight Site/Page Link Grabber that extracts downloadable resources from any webpage.
 */
object SiteGrabber {

    private val attrUrlRegex = Regex(
        """(?:href|src|data-src|poster)\s*=\s*["']([^"'#]+)["']""",
        RegexOption.IGNORE_CASE
    )
    private val rawMediaRegex = Regex(
        """https?://[^\s"'<>()]+\.(?:mp4|mkv|webm|mp3|m4a|flac|wav|m3u8|zip|rar|7z|tar\.gz|pdf|apk|jpg|jpeg|png|webp|gif)(?:\?[^\s"'<>()]*)?""",
        RegexOption.IGNORE_CASE
    )

    private val downloadableExts: Set<String> by lazy {
        BuiltinCategories.list.flatMap { it.extensions }.toSet()
    }

    fun grabLinks(pageUrl: String, userAgent: String = "Prism/1.4.5 (Android)"): List<GrabbedLink> {
        val client = OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(20, TimeUnit.SECONDS)
            .followRedirects(true)
            .build()

        val req = Request.Builder()
            .url(pageUrl)
            .header("User-Agent", userAgent)
            .header("Accept", "text/html,application/xhtml+xml,*/*")
            .build()

        val html: String
        val finalBase: String
        client.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) throw IOException("HTTP ${resp.code} ${resp.message}")
            finalBase = resp.request.url.toString()
            html = resp.body?.string().orEmpty()
        }

        val found = linkedMapOf<String, GrabbedLink>()
        val baseUri = runCatching { URI(finalBase) }.getOrNull()

        fun addCandidate(raw: String) {
            val cleaned = raw.replace("&amp;", "&").trim()
            if (cleaned.startsWith("javascript:", true) ||
                cleaned.startsWith("mailto:", true) ||
                cleaned.startsWith("data:", true)
            ) return

            val absUrl = runCatching {
                if (cleaned.startsWith("http://", true) || cleaned.startsWith("https://", true)) cleaned
                else baseUri?.resolve(cleaned)?.toString() ?: return
            }.getOrNull() ?: return

            if (!Formatters.isValidHttpUrl(absUrl)) return
            val label = FileNameResolver.parseFromUrl(absUrl) ?: absUrl.substringAfterLast('/').take(48)
            val ext = BuiltinCategories.extensionOf(label)
            val isM3u8 = Formatters.isHlsUrl(absUrl)
            if (ext == null || (ext !in downloadableExts && !isM3u8)) return

            val cat = if (isM3u8) "video" else BuiltinCategories.classify(BuiltinCategories.list, label)
            found.putIfAbsent(
                absUrl,
                GrabbedLink(
                    url = absUrl,
                    label = label.ifBlank { absUrl },
                    categoryId = cat,
                    extension = ext,
                    isMediaStream = isM3u8
                )
            )
        }

        attrUrlRegex.findAll(html).forEach { addCandidate(it.groupValues[1]) }
        rawMediaRegex.findAll(html).forEach { addCandidate(it.value) }
        return found.values.toList()
    }
}
