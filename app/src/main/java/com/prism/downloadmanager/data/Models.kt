package com.prism.downloadmanager.data

import java.util.UUID

enum class DownloadStatus {
    QUEUED,
    PROBING,
    DOWNLOADING,
    PAUSED,
    COMPLETED,
    FAILED,
    SCHEDULED;

    val isActive: Boolean get() = this == PROBING || this == DOWNLOADING
    val isFinished: Boolean get() = this == COMPLETED
}

enum class DownloadKind {
    HTTP,
    HLS,
    VIDEO
}

enum class ThemeMode {
    DARK,
    LIGHT,
    SYSTEM
}

enum class AccentColor(
    val id: String,
    val label: String,
    val darkAccent: Long,
    val darkSolid: Long,
    val darkAccent2: Long,
    val lightAccent: Long,
    val lightSolid: Long,
    val lightAccent2: Long
) {
    PRISM(
        "prism", "Prism",
        0xFF8E8CFF, 0xFF6461F2, 0xFF5FB4FF,
        0xFF4F4BE0, 0xFF5653EA, 0xFF2F8FF0
    ),
    CYAN(
        "cyan", "Cyan",
        0xFF4FD3EE, 0xFF36C5E6, 0xFF6A8CFF,
        0xFF0A7899, 0xFF0B7FA0, 0xFF4F6FF0
    ),
    EMERALD(
        "emerald", "Emerald",
        0xFF46D99C, 0xFF2FC489, 0xFF2FCBE6,
        0xFF087F53, 0xFF087F53, 0xFF0B8FB0
    ),
    AMBER(
        "amber", "Amber",
        0xFFF5BD55, 0xFFF2B54A, 0xFFFF8F6B,
        0xFFA35F00, 0xFFA86200, 0xFFD0503A
    ),
    ROSE(
        "rose", "Rose",
        0xFFFF8AA5, 0xFFD03A64, 0xFFB37BFF,
        0xFFC42D58, 0xFFCF3760, 0xFF8B5CF6
    ),
    GRAPHITE(
        "graphite", "Graphite",
        0xFFD6D9E2, 0xFFE6E8EE, 0xFF9AA0B0,
        0xFF2B2F38, 0xFF1F2229, 0xFF5B6070
    );

    companion object {
        fun fromId(id: String): AccentColor = entries.firstOrNull { it.id == id } ?: PRISM
    }
}

enum class SortOrder(val label: String) {
    DATE_DESC("Newest first"),
    DATE_ASC("Oldest first"),
    NAME_ASC("Name (A–Z)"),
    SIZE_DESC("Largest first"),
    STATUS("Status")
}

data class SegmentState(
    val index: Int,
    val start: Long,
    val pos: Long,
    val end: Long, // inclusive-exclusive: bytes [start, end)
    val workerStatus: String = "Idle",
    val speedBps: Long = 0L,
    val retries: Int = 0,
    val lastError: String? = null
) {
    val total: Long get() = if (end > start) end - start else 0L
    val downloaded: Long get() = (pos - start).coerceAtLeast(0L)
    val isDone: Boolean get() = end > 0 && pos >= end
}

data class ConnectionDiag(
    val timestampMs: Long,
    val workerId: Int,
    val event: String,
    val detail: String,
    val isError: Boolean = false
)

data class SpeedSample(
    val timestampMs: Long,
    val bytesPerSec: Long
)

data class RequestOptions(
    val referrer: String? = null,
    val cookies: String? = null,
    val userAgent: String? = null,
    val headers: Map<String, String> = emptyMap(),
    val basicAuthUser: String? = null,
    val basicAuthPass: String? = null,
    val mirrors: List<String> = emptyList(),
    val expectedHash: String? = null, // e.g. "sha256:..." or raw hex
    val proxyHost: String? = null,
    val proxyPort: Int = 0,
    val proxyType: String = "none" // none | http | socks
)

data class ResumeState(
    val finalUrl: String,
    val totalSize: Long,
    val etag: String?,
    val lastModified: String?,
    val resumable: Boolean,
    val segments: List<SegmentState>,
    val hlsCompletedSegments: Int = 0,
    val hlsTotalSegments: Int = 0
)

data class DownloadItem(
    val id: String = UUID.randomUUID().toString(),
    val url: String,
    val finalUrl: String? = null,
    val fileName: String,
    val saveDir: String,
    val totalSize: Long = -1L,
    val downloaded: Long = 0L,
    val speedBps: Long = 0L,
    val peakSpeedBps: Long = 0L,
    val etaSeconds: Long = -1L,
    val status: DownloadStatus = DownloadStatus.QUEUED,
    val kind: DownloadKind = DownloadKind.HTTP,
    val categoryId: String = "other",
    val queueId: String = "main",
    val mimeType: String? = null,
    val resumable: Boolean = false,
    val connections: Int = 8,
    val speedLimitBps: Long = 0L,
    val etag: String? = null,
    val lastModified: String? = null,
    val description: String? = null,
    val errorMessage: String? = null,
    val addedAt: Long = System.currentTimeMillis(),
    val finishedAt: Long? = null,
    val partFilePath: String? = null,
    val finalFileOwned: Boolean = false, // v1.4.5 safe delete: only delete Prism's own file
    val partFileOwned: Boolean = false,
    val request: RequestOptions = RequestOptions(),
    val segments: List<SegmentState> = emptyList(),
    val verifiedHash: String? = null,
    val hashAlgo: String? = null,
    val hashMatches: Boolean? = null,
    val hlsCompletedSegments: Int = 0,
    val hlsTotalSegments: Int = 0
) {
    val progress: Float
        get() = when {
            status == DownloadStatus.COMPLETED -> 1f
            totalSize > 0 -> (downloaded.toFloat() / totalSize.toFloat()).coerceIn(0f, 1f)
            hlsTotalSegments > 0 -> (hlsCompletedSegments.toFloat() / hlsTotalSegments.toFloat()).coerceIn(0f, 1f)
            else -> 0f
        }

    val fullFinalPath: String get() = "$saveDir/$fileName"
    val fullPartPath: String get() = partFilePath ?: "$fullFinalPath.prismpart"
}

data class CategoryItem(
    val id: String,
    val name: String,
    val iconKey: String,
    val extensions: List<String>,
    val customSaveDir: String? = null,
    val builtin: Boolean = true,
    val position: Int = 0
)

data class DownloadQueue(
    val id: String,
    val name: String,
    val maxConcurrent: Int = 3,
    val speedLimitBps: Long = 0L,
    val position: Int = 0
)

data class ScheduleRule(
    val id: String = UUID.randomUUID().toString(),
    val queueId: String = "main",
    val enabled: Boolean = false,
    val startHour: Int = 2,
    val startMinute: Int = 0,
    val stopEnabled: Boolean = false,
    val stopHour: Int = 6,
    val stopMinute: Int = 0,
    val daysOfWeek: Set<Int> = setOf(1, 2, 3, 4, 5, 6, 7), // 1=Mon .. 7=Sun
    val wifiOnly: Boolean = false
)

data class AppSettings(
    val themeMode: ThemeMode = ThemeMode.DARK,
    val accentColor: AccentColor = AccentColor.PRISM,
    val defaultSaveDir: String = "",
    val useCategorySubfolders: Boolean = true,
    val defaultConnections: Int = 8,
    val maxConcurrentDownloads: Int = 3,
    val globalSpeedLimitBps: Long = 0L, // 0 = unlimited
    val wifiOnly: Boolean = false,
    val clipboardMonitor: Boolean = true,
    val askBeforeDownload: Boolean = true,
    val autoRetryCount: Int = 5,
    val userAgent: String = "Prism/1.4.5 (Android)",
    val proxyType: String = "none", // none | http | socks
    val proxyHost: String = "",
    val proxyPort: Int = 0,
    val showNotifications: Boolean = true,
    val autoCheckHash: Boolean = false,
    val compactRows: Boolean = false,
    val browserBlockAds: Boolean = false,
    val browserDesktopMode: Boolean = false,
    val sortOrder: SortOrder = SortOrder.DATE_DESC
)

data class GrabbedLink(
    val url: String,
    val label: String,
    val categoryId: String,
    val extension: String?,
    val mimeHint: String? = null,
    val isMediaStream: Boolean = false,
    val headers: Map<String, String> = emptyMap(),
    val selected: Boolean = false
)

data class HlsVariant(
    val url: String,
    val bandwidth: Long,
    val resolution: String?,
    val label: String
)

data class ProbeResult(
    val finalUrl: String,
    val fileName: String,
    val totalSize: Long,
    val mimeType: String?,
    val resumable: Boolean,
    val etag: String?,
    val lastModified: String?,
    val statusCode: Int,
    val isHtmlForBinary: Boolean = false
)

object BuiltinCategories {
    const val OTHER = "other"

    val list: List<CategoryItem> = listOf(
        CategoryItem(
            id = "video", name = "Video", iconKey = "video",
            extensions = listOf(
                "3gp", "asf", "avi", "flv", "m2ts", "m4v", "mkv", "mov", "mp4",
                "mpe", "mpeg", "mpg", "ogv", "qt", "rm", "rmvb", "ts", "vob", "webm", "wmv", "m3u8"
            ),
            position = 0
        ),
        CategoryItem(
            id = "music", name = "Music", iconKey = "music",
            extensions = listOf(
                "aac", "aif", "aiff", "alac", "ape", "flac", "m4a", "mid", "mp3",
                "mpa", "oga", "ogg", "opus", "ra", "wav", "wma"
            ),
            position = 1
        ),
        CategoryItem(
            id = "documents", name = "Documents", iconKey = "documents",
            extensions = listOf(
                "csv", "doc", "docx", "epub", "md", "odp", "ods", "odt", "pdf",
                "pps", "ppt", "pptx", "rtf", "txt", "xls", "xlsx", "xps"
            ),
            position = 2
        ),
        CategoryItem(
            id = "programs", name = "Apps & Files", iconKey = "programs",
            extensions = listOf(
                "apk", "apks", "xapk", "appimage", "bin", "deb", "dmg", "exe",
                "flatpak", "jar", "msi", "msix", "msu", "pkg", "rpm", "run", "snap"
            ),
            position = 3
        ),
        CategoryItem(
            id = "compressed", name = "Compressed", iconKey = "compressed",
            extensions = listOf(
                "7z", "ace", "arj", "bz2", "cab", "gz", "gzip", "img", "iso",
                "lz", "lzh", "lzma", "r00", "r01", "rar", "sit", "sitx", "tar",
                "tbz", "tgz", "txz", "xz", "z", "zip", "zst"
            ),
            position = 4
        ),
        CategoryItem(
            id = "images", name = "Images", iconKey = "images",
            extensions = listOf(
                "avif", "bmp", "gif", "heic", "ico", "jpeg", "jpg", "png",
                "psd", "raw", "svg", "tif", "tiff", "webp"
            ),
            position = 5
        ),
        CategoryItem(
            id = "other", name = "Other", iconKey = "other",
            extensions = emptyList(),
            position = 6
        )
    )

    private val textExtensions = setOf("csv", "md", "rtf", "svg", "txt")

    fun extensionOf(fileName: String): String? {
        val clean = fileName.substringBefore('?').substringBefore('#')
        val dot = clean.lastIndexOf('.')
        if (dot <= 0 || dot == clean.length - 1) return null
        return clean.substring(dot + 1).lowercase()
    }

    fun isBinaryFileName(fileName: String): Boolean {
        val ext = extensionOf(fileName) ?: return false
        if (ext in textExtensions) return false
        return list.any { it.id != OTHER && ext in it.extensions }
    }

    fun classify(categories: List<CategoryItem>, fileName: String): String {
        val ext = extensionOf(fileName) ?: return OTHER
        categories.firstOrNull { !it.builtin && it.extensions.any { e -> e.equals(ext, true) } }
            ?.let { return it.id }
        categories.firstOrNull { it.builtin && it.extensions.any { e -> e.equals(ext, true) } }
            ?.let { return it.id }
        return OTHER
    }
}
