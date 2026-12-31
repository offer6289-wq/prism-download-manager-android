package com.prism.downloadmanager.util

import android.webkit.MimeTypeMap
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs

object Formatters {

    fun formatBytes(bytes: Long): String {
        if (bytes < 0L) return "Unknown"
        if (bytes == 0L) return "0 B"
        val units = arrayOf("B", "KB", "MB", "GB", "TB")
        var value = bytes.toDouble()
        var idx = 0
        while (value >= 1024.0 && idx < units.lastIndex) {
            value /= 1024.0
            idx++
        }
        return if (idx == 0) {
            "$bytes B"
        } else {
            String.format(Locale.US, "%.2f %s", value, units[idx])
        }
    }

    fun formatSpeed(bytesPerSec: Long): String {
        if (bytesPerSec <= 0L) return "0 B/s"
        return "${formatBytes(bytesPerSec)}/s"
    }

    fun formatSpeedAxisMb(bytesPerSec: Long): String {
        val mb = bytesPerSec.toDouble() / (1024.0 * 1024.0)
        return when {
            mb >= 10.0 -> String.format(Locale.US, "%.0f MB/s", mb)
            mb >= 1.0 -> String.format(Locale.US, "%.1f MB/s", mb)
            mb >= 0.01 -> String.format(Locale.US, "%.2f MB/s", mb)
            bytesPerSec > 0 -> String.format(Locale.US, "%d KB/s", (bytesPerSec / 1024).coerceAtLeast(1))
            else -> "0 MB/s"
        }
    }

    fun formatEta(seconds: Long): String {
        if (seconds < 0L) return "—"
        if (seconds == 0L) return "Done"
        val h = seconds / 3600
        val m = (seconds % 3600) / 60
        val s = seconds % 60
        return when {
            h > 0 -> "${h}h ${m}m"
            m > 0 -> "${m}m ${s}s"
            else -> "${s}s"
        }
    }

    fun formatDateTime(millis: Long): String {
        val sdf = SimpleDateFormat("dd MMM, HH:mm", Locale.getDefault())
        return sdf.format(Date(millis))
    }

    fun formatTime(millis: Long): String {
        val sdf = SimpleDateFormat("HH:mm:ss", Locale.getDefault())
        return sdf.format(Date(millis))
    }

    fun formatDuration(millis: Long): String {
        val totalSec = abs(millis) / 1000
        return formatEta(totalSec)
    }

    fun guessMimeType(fileName: String, fallback: String? = null): String {
        val ext = fileName.substringAfterLast('.', "").lowercase(Locale.US)
        if (ext.isNotEmpty()) {
            when (ext) {
                "apk" -> return "application/vnd.android.package-archive"
                "mkv" -> return "video/x-matroska"
                "m3u8" -> return "application/vnd.apple.mpegurl"
                "flac" -> return "audio/flac"
                "7z" -> return "application/x-7z-compressed"
                "rar" -> return "application/x-rar-compressed"
                "zip" -> return "application/zip"
            }
            MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext)?.let { return it }
        }
        return fallback ?: "*/*"
    }

    /**
     * Prism v1.4.5 fix (#553): Leave Google Photos album "Download all" to the browser
     * because Google serves the ZIP only to the requesting browser session.
     */
    fun isGooglePhotosDownloadAll(url: String): Boolean {
        val lower = url.lowercase(Locale.US)
        return lower.contains("photos.google.com") &&
            (lower.contains("/download") || lower.contains("batchdownload"))
    }

    fun isValidHttpUrl(text: String): Boolean {
        val trimmed = text.trim()
        return (trimmed.startsWith("http://", ignoreCase = true) ||
            trimmed.startsWith("https://", ignoreCase = true)) &&
            !trimmed.contains(' ') &&
            trimmed.length > 10
    }

    fun isHlsUrl(url: String, mime: String? = null): Boolean {
        val clean = url.substringBefore('?').substringBefore('#').lowercase(Locale.US)
        if (clean.endsWith(".m3u8") || clean.endsWith(".m3u")) return true
        val m = mime?.lowercase(Locale.US) ?: return false
        return m.contains("mpegurl") || m.contains("vnd.apple.mpegurl")
    }

    fun isDownloadableMime(mime: String?): Boolean {
        if (mime == null) return false
        val m = mime.lowercase(Locale.US).substringBefore(';').trim()
        if (m.startsWith("text/html") || m.startsWith("text/css") || m.contains("javascript")) return false
        return m.startsWith("application/") ||
            m.startsWith("video/") ||
            m.startsWith("audio/") ||
            m.startsWith("image/") ||
            m == "text/plain" ||
            m == "text/csv"
    }

    fun extractUrlsFromText(raw: String): List<String> {
        val regex = Regex("""https?://[^\s"'<>()\[\]{}]+""", RegexOption.IGNORE_CASE)
        return regex.findAll(raw)
            .map { it.value.trimEnd('.', ',', ';', ')') }
            .filter { isValidHttpUrl(it) }
            .distinct()
            .toList()
    }
}
