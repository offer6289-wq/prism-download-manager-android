package com.prism.downloadmanager.engine

import android.webkit.MimeTypeMap
import java.io.File
import java.net.URI
import java.net.URLDecoder
import java.nio.charset.StandardCharsets
import java.util.Locale

object FileNameResolver {

    private val unsafeChars = Regex("""[\\/:*?"<>|\u0000-\u001F]""")
    private val rfc5987Regex = Regex("""filename\*\s*=\s*([^']+)''([^;\s]+)""", RegexOption.IGNORE_CASE)
    private val plainFilenameRegex = Regex("""filename\s*=\s*"?([^";]+)"?""", RegexOption.IGNORE_CASE)

    fun resolve(
        url: String,
        contentDisposition: String?,
        mimeType: String?,
        overrideName: String? = null
    ): String {
        val candidate = listOfNotNull(
            overrideName?.takeIf { it.isNotBlank() },
            parseContentDisposition(contentDisposition),
            parseFromUrl(url)
        ).firstOrNull() ?: "download"

        var safe = sanitize(candidate)
        if (!safe.contains('.') && !mimeType.isNullOrBlank()) {
            val cleanMime = mimeType.substringBefore(';').trim().lowercase(Locale.US)
            val ext = extensionForMime(cleanMime)
            if (!ext.isNullOrBlank()) {
                safe = "$safe.$ext"
            }
        }
        return safe.ifBlank { "download" }
    }

    fun parseContentDisposition(header: String?): String? {
        if (header.isNullOrBlank()) return null
        rfc5987Regex.find(header)?.let { match ->
            val encoded = match.groupValues[2]
            return runCatching { URLDecoder.decode(encoded, StandardCharsets.UTF_8.name()) }
                .getOrDefault(encoded)
                .trim()
        }
        plainFilenameRegex.find(header)?.let { match ->
            val raw = match.groupValues[1].trim().trim('"')
            if (raw.isNotBlank()) return raw
        }
        return null
    }

    fun parseFromUrl(url: String): String? {
        return runCatching {
            val path = URI(url).path ?: return null
            val last = path.substringAfterLast('/').trim()
            if (last.isBlank()) null
            else URLDecoder.decode(last, StandardCharsets.UTF_8.name())
        }.getOrNull()
    }

    fun sanitize(raw: String): String {
        var name = raw.replace(unsafeChars, "_").trim()
        // Prevent path traversal
        name = name.replace("..", "_")
        while (name.endsWith(".") || name.endsWith(" ")) {
            name = name.dropLast(1)
        }
        if (name.length > 180) {
            val ext = name.substringAfterLast('.', "")
            val base = name.substringBeforeLast('.')
            name = if (ext.isNotEmpty() && ext.length <= 16) {
                "${base.take(160)}.$ext"
            } else {
                name.take(180)
            }
        }
        return name.ifBlank { "download" }
    }

    /**
     * Generates a unique file name inside [saveDir] if an unrelated file already exists.
     */
    fun uniqueFileName(saveDir: File, desired: String): String {
        val safe = sanitize(desired)
        if (!File(saveDir, safe).exists() && !File(saveDir, "$safe.prismpart").exists()) {
            return safe
        }
        val dot = safe.lastIndexOf('.')
        val base = if (dot > 0) safe.substring(0, dot) else safe
        val ext = if (dot > 0) safe.substring(dot) else ""
        var counter = 1
        while (counter < 10_000) {
            val candidate = "$base ($counter)$ext"
            if (!File(saveDir, candidate).exists() && !File(saveDir, "$candidate.prismpart").exists()) {
                return candidate
            }
            counter++
        }
        return "${base}_${System.currentTimeMillis()}$ext"
    }

    private fun extensionForMime(mime: String): String? {
        return when (mime) {
            "application/vnd.android.package-archive" -> "apk"
            "application/x-7z-compressed" -> "7z"
            "application/x-rar-compressed" -> "rar"
            "application/zip" -> "zip"
            "application/pdf" -> "pdf"
            "video/mp4" -> "mp4"
            "video/webm" -> "webm"
            "video/x-matroska" -> "mkv"
            "audio/mpeg" -> "mp3"
            "audio/mp4" -> "m4a"
            "audio/flac" -> "flac"
            "application/vnd.apple.mpegurl", "application/x-mpegurl" -> "m3u8"
            else -> MimeTypeMap.getSingleton().getExtensionFromMimeType(mime)
        }
    }
}
