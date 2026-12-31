package com.prism.downloadmanager.data

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import com.prism.downloadmanager.engine.DownloadHandle
import com.prism.downloadmanager.engine.EngineCallbacks
import com.prism.downloadmanager.engine.FileNameResolver
import com.prism.downloadmanager.engine.HashVerifier
import com.prism.downloadmanager.engine.HlsDownloader
import com.prism.downloadmanager.engine.PrismEngine
import com.prism.downloadmanager.engine.RateLimiter
import com.prism.downloadmanager.service.DownloadService
import com.prism.downloadmanager.service.ScheduleReceiver
import com.prism.downloadmanager.util.Formatters
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.File
import java.util.Calendar
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/**
 * Central application core controller (equivalent to crates/prism-core/src/manager).
 */
class DownloadManagerController(private val appContext: Context) {

    private val db = PrismDatabase(appContext)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    val engine = PrismEngine(
        globalLimiter = RateLimiter(0L),
        defaultUserAgent = "Prism/1.4.5 (Android)",
        maxRetries = 5
    )

    private val activeHandles = ConcurrentHashMap<String, DownloadHandle>()
    private val queueLimiters = ConcurrentHashMap<String, RateLimiter>()
    private val lastCheckpointAt = ConcurrentHashMap<String, Long>()

    private val _settings = MutableStateFlow(db.loadSettings())
    val settings: StateFlow<AppSettings> = _settings.asStateFlow()

    private val _categories = MutableStateFlow(db.getCategories())
    val categories: StateFlow<List<CategoryItem>> = _categories.asStateFlow()

    private val _queues = MutableStateFlow(db.getQueues())
    val queues: StateFlow<List<DownloadQueue>> = _queues.asStateFlow()

    private val _schedules = MutableStateFlow(db.getSchedules())
    val schedules: StateFlow<List<ScheduleRule>> = _schedules.asStateFlow()

    private val _downloads = MutableStateFlow(db.getAllDownloads())
    val downloads: StateFlow<List<DownloadItem>> = _downloads.asStateFlow()

    private val _speedHistory = MutableStateFlow<Map<String, List<SpeedSample>>>(emptyMap())
    val speedHistory: StateFlow<Map<String, List<SpeedSample>>> = _speedHistory.asStateFlow()

    private val _diagnostics = MutableStateFlow<Map<String, List<ConnectionDiag>>>(emptyMap())
    val diagnostics: StateFlow<Map<String, List<ConnectionDiag>>> = _diagnostics.asStateFlow()

    private val _toastMessage = MutableStateFlow<String?>(null)
    val toastMessage: StateFlow<String?> = _toastMessage.asStateFlow()

    init {
        applySettingsToEngine(_settings.value)
        _queues.value.forEach { q ->
            queueLimiters[q.id] = RateLimiter(q.speedLimitBps)
        }
    }

    fun clearToast() {
        _toastMessage.value = null
    }

    fun showToast(msg: String) {
        _toastMessage.value = msg
    }

    private fun applySettingsToEngine(s: AppSettings) {
        engine.globalLimiter.setLimit(s.globalSpeedLimitBps)
        engine.defaultUserAgent = s.userAgent
        engine.maxRetries = s.autoRetryCount
    }

    fun updateSettings(transform: (AppSettings) -> AppSettings) {
        val next = transform(_settings.value)
        _settings.value = next
        applySettingsToEngine(next)
        scope.launch { db.saveSettings(next) }
    }

    fun isOnWifi(): Boolean {
        val cm = appContext.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val network = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(network) ?: return false
        return caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ||
            caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)
    }

    fun resolveSaveDirForCategory(categoryId: String, customBaseDir: String? = null): String {
        val s = _settings.value
        val base = (customBaseDir?.takeIf { it.isNotBlank() } ?: s.defaultSaveDir)
        val cat = _categories.value.firstOrNull { it.id == categoryId }
        return when {
            cat?.customSaveDir != null && cat.customSaveDir.isNotBlank() -> cat.customSaveDir
            s.useCategorySubfolders && cat != null && cat.id != BuiltinCategories.OTHER ->
                File(base, cat.name).absolutePath
            else -> base
        }
    }

    suspend fun probeUrl(url: String, options: RequestOptions = RequestOptions()): ProbeResult {
        val s = _settings.value
        return engine.probe(url, options, s.proxyType, s.proxyHost, s.proxyPort)
    }

    fun addDownload(
        url: String,
        fileName: String? = null,
        categoryId: String? = null,
        saveDir: String? = null,
        queueId: String = "main",
        connections: Int? = null,
        speedLimitBps: Long = 0L,
        expectedHash: String? = null,
        description: String? = null,
        request: RequestOptions = RequestOptions(),
        startImmediately: Boolean = true,
        kindOverride: DownloadKind? = null,
        initialSize: Long = -1L,
        initialMime: String? = null,
        initialResumable: Boolean = false,
        initialEtag: String? = null,
        initialLastModified: String? = null
    ): DownloadItem {
        val s = _settings.value
        val cleanUrl = url.trim()
        val isHls = Formatters.isHlsUrl(cleanUrl)
        val kind = kindOverride ?: if (isHls) DownloadKind.HLS else DownloadKind.HTTP
        val guessedName = fileName?.takeIf { it.isNotBlank() }
            ?: FileNameResolver.parseFromUrl(cleanUrl)
            ?: if (isHls) "stream_${System.currentTimeMillis() % 10000}.ts" else "download"
        val finalName = FileNameResolver.sanitize(guessedName)
        val resolvedCat = categoryId ?: if (isHls) "video" else BuiltinCategories.classify(_categories.value, finalName)
        val resolvedDir = saveDir?.takeIf { it.isNotBlank() } ?: resolveSaveDirForCategory(resolvedCat)

        val item = DownloadItem(
            id = UUID.randomUUID().toString(),
            url = cleanUrl,
            fileName = finalName,
            saveDir = resolvedDir,
            totalSize = initialSize,
            mimeType = initialMime,
            resumable = initialResumable,
            etag = initialEtag,
            lastModified = initialLastModified,
            status = if (startImmediately) DownloadStatus.QUEUED else DownloadStatus.PAUSED,
            kind = kind,
            categoryId = resolvedCat,
            queueId = queueId,
            connections = (connections ?: s.defaultConnections).coerceIn(1, 32),
            speedLimitBps = speedLimitBps,
            description = description,
            request = request.copy(expectedHash = expectedHash?.takeIf { it.isNotBlank() } ?: request.expectedHash)
        )

        _downloads.update { listOf(item) + it }
        scope.launch { db.upsertDownload(item) }

        if (startImmediately) {
            scheduleQueueDispatch()
        } else {
            showToast("Added to Download Later")
        }
        return item
    }

    fun addBatchDownloads(
        urls: List<String>,
        categoryId: String? = null,
        saveDir: String? = null,
        queueId: String = "main",
        startImmediately: Boolean = true
    ) {
        val s = _settings.value
        val created = urls.distinct().mapNotNull { raw ->
            val u = raw.trim()
            if (!Formatters.isValidHttpUrl(u)) return@mapNotNull null
            val isHls = Formatters.isHlsUrl(u)
            val name = FileNameResolver.sanitize(
                FileNameResolver.parseFromUrl(u) ?: if (isHls) "stream.ts" else "download"
            )
            val cat = categoryId ?: if (isHls) "video" else BuiltinCategories.classify(_categories.value, name)
            val dir = saveDir?.takeIf { it.isNotBlank() } ?: resolveSaveDirForCategory(cat)
            DownloadItem(
                id = UUID.randomUUID().toString(),
                url = u,
                fileName = name,
                saveDir = dir,
                status = if (startImmediately) DownloadStatus.QUEUED else DownloadStatus.PAUSED,
                kind = if (isHls) DownloadKind.HLS else DownloadKind.HTTP,
                categoryId = cat,
                queueId = queueId,
                connections = s.defaultConnections
            )
        }
        if (created.isEmpty()) return
        _downloads.update { created + it }
        scope.launch { created.forEach { db.upsertDownload(it) } }
        if (startImmediately) scheduleQueueDispatch()
        showToast("Added ${created.size} download(s)")
    }

    fun pauseDownload(id: String) {
        val handle = activeHandles[id]
        if (handle != null) {
            handle.pause()
        } else {
            mutateItem(id) { it.copy(status = DownloadStatus.PAUSED, speedBps = 0L, etaSeconds = -1L) }
        }
    }

    fun resumeDownload(id: String) {
        val item = _downloads.value.firstOrNull { it.id == id } ?: return
        if (item.status == DownloadStatus.COMPLETED) return
        mutateItem(id) { it.copy(status = DownloadStatus.QUEUED, errorMessage = null) }
        scheduleQueueDispatch()
    }

    fun pauseAll() {
        activeHandles.values.forEach { it.pause() }
        _downloads.update { list ->
            list.map { item ->
                if (item.status == DownloadStatus.QUEUED || item.status.isActive) {
                    val paused = item.copy(status = DownloadStatus.PAUSED, speedBps = 0L, etaSeconds = -1L)
                    scope.launch { db.upsertDownload(paused) }
                    paused
                } else item
            }
        }
    }

    fun resumeAll() {
        _downloads.update { list ->
            list.map { item ->
                if (item.status == DownloadStatus.PAUSED || item.status == DownloadStatus.FAILED) {
                    val queued = item.copy(status = DownloadStatus.QUEUED, errorMessage = null)
                    scope.launch { db.upsertDownload(queued) }
                    queued
                } else item
            }
        }
        scheduleQueueDispatch()
    }

    /**
     * Prism v1.4.5 fix: Delete with files only deletes Prism's own file(s),
     * never an unrelated file of the same name for an unstarted download.
     */
    fun deleteDownload(id: String, deleteFiles: Boolean) {
        val item = _downloads.value.firstOrNull { it.id == id } ?: return
        activeHandles.remove(id)?.cancel()

        if (deleteFiles) {
            if (item.partFileOwned) {
                runCatching { File(item.fullPartPath).delete() }
            }
            if (item.finalFileOwned) {
                runCatching { File(item.fullFinalPath).delete() }
            }
            // Cleanup HLS temp folder if any
            runCatching { File(item.saveDir, ".prism_hls_${item.id}").deleteRecursively() }
        }

        _downloads.update { list -> list.filterNot { it.id == id } }
        _speedHistory.update { it - id }
        _diagnostics.update { it - id }
        scope.launch { db.deleteDownload(id) }
        scheduleQueueDispatch()
    }

    fun downloadAgain(id: String) {
        val item = _downloads.value.firstOrNull { it.id == id } ?: return
        activeHandles.remove(id)?.cancel()
        // v1.4.5 fix: only delete part/final files owned by Prism
        if (item.partFileOwned) runCatching { File(item.fullPartPath).delete() }
        if (item.finalFileOwned) runCatching { File(item.fullFinalPath).delete() }

        mutateItem(id) {
            it.copy(
                downloaded = 0L,
                speedBps = 0L,
                etaSeconds = -1L,
                status = DownloadStatus.QUEUED,
                errorMessage = null,
                finishedAt = null,
                segments = emptyList(),
                partFileOwned = false,
                finalFileOwned = false,
                verifiedHash = null,
                hashMatches = null,
                hlsCompletedSegments = 0,
                hlsTotalSegments = 0
            )
        }
        _speedHistory.update { it - id }
        scheduleQueueDispatch()
    }

    fun refreshUrl(id: String, newUrl: String) {
        val clean = newUrl.trim()
        if (!Formatters.isValidHttpUrl(clean)) return
        activeHandles[id]?.changeUrl(clean)
        mutateItem(id) { it.copy(url = clean, finalUrl = clean, errorMessage = null) }
        showToast("Download address updated")
    }

    fun setDownloadConnections(id: String, n: Int) {
        val clamped = n.coerceIn(1, 32)
        activeHandles[id]?.setConnections(clamped)
        mutateItem(id) { it.copy(connections = clamped) }
    }

    fun setDownloadSpeedLimit(id: String, bytesPerSec: Long) {
        val safe = bytesPerSec.coerceAtLeast(0L)
        activeHandles[id]?.setSpeedLimit(safe)
        mutateItem(id) { it.copy(speedLimitBps = safe) }
    }

    fun verifyHash(id: String, algo: String = "SHA-256", expected: String? = null) {
        val item = _downloads.value.firstOrNull { it.id == id } ?: return
        val file = File(item.fullFinalPath)
        if (!file.exists()) {
            showToast("File not found on storage")
            return
        }
        showToast("Computing $algo checksum…")
        scope.launch {
            runCatching {
                val res = HashVerifier.compute(file, algo, expected ?: item.request.expectedHash)
                mutateItem(id) {
                    it.copy(
                        verifiedHash = res.hex,
                        hashAlgo = res.algo,
                        hashMatches = res.matches
                    )
                }
                val msg = when (res.matches) {
                    true -> "${res.algo} matches expected hash"
                    false -> "${res.algo} MISMATCH!"
                    null -> "${res.algo} calculated"
                }
                showToast(msg)
            }.onFailure {
                showToast("Checksum error: ${it.message}")
            }
        }
    }

    fun clearCompletedHistory() {
        val finishedIds = _downloads.value.filter { it.status == DownloadStatus.COMPLETED }.map { it.id }
        _downloads.update { list -> list.filterNot { it.status == DownloadStatus.COMPLETED } }
        scope.launch { finishedIds.forEach { db.deleteDownload(it) } }
        showToast("Cleared ${finishedIds.size} completed record(s)")
    }

    // ---- Categories / Queues / Schedules ----

    fun addCustomCategory(name: String, extensions: List<String>, saveDir: String?) {
        val cleanName = name.trim()
        if (cleanName.isBlank()) return
        val id = cleanName.lowercase().replace(Regex("[^a-z0-9]+"), "_")
        val cat = CategoryItem(
            id = id,
            name = cleanName,
            iconKey = "folder",
            extensions = extensions.map { it.trim().trimStart('.').lowercase() }.filter { it.isNotEmpty() },
            customSaveDir = saveDir?.takeIf { it.isNotBlank() },
            builtin = false,
            position = _categories.value.size
        )
        _categories.update { it + cat }
        scope.launch { db.upsertCategory(cat) }
    }

    fun deleteCategory(id: String) {
        _categories.update { list -> list.filterNot { it.id == id && !it.builtin } }
        scope.launch { db.deleteCategory(id) }
    }

    fun upsertQueue(queue: DownloadQueue) {
        queueLimiters.getOrPut(queue.id) { RateLimiter(queue.speedLimitBps) }.setLimit(queue.speedLimitBps)
        _queues.update { list ->
            val idx = list.indexOfFirst { it.id == queue.id }
            if (idx >= 0) list.toMutableList().also { it[idx] = queue } else list + queue
        }
        scope.launch { db.upsertQueue(queue) }
    }

    fun startQueue(queueId: String) {
        _downloads.update { list ->
            list.map { item ->
                if (item.queueId == queueId &&
                    (item.status == DownloadStatus.PAUSED || item.status == DownloadStatus.SCHEDULED)
                ) {
                    item.copy(status = DownloadStatus.QUEUED).also { scope.launch { db.upsertDownload(it) } }
                } else item
            }
        }
        scheduleQueueDispatch()
    }

    fun stopQueue(queueId: String) {
        _downloads.value.filter { it.queueId == queueId && it.status.isActive }.forEach {
            pauseDownload(it.id)
        }
    }

    fun saveSchedule(rule: ScheduleRule) {
        _schedules.update { list ->
            val idx = list.indexOfFirst { it.id == rule.id }
            if (idx >= 0) list.toMutableList().also { it[idx] = rule } else list + rule
        }
        scope.launch { db.upsertSchedule(rule) }
        registerAlarmForSchedule(rule)
    }

    fun deleteSchedule(id: String) {
        _schedules.update { list -> list.filterNot { it.id == id } }
        scope.launch { db.deleteSchedule(id) }
    }

    fun restoreAllSchedules() {
        _schedules.value.filter { it.enabled }.forEach { registerAlarmForSchedule(it) }
    }

    private fun registerAlarmForSchedule(rule: ScheduleRule) {
        val am = appContext.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val intent = Intent(appContext, ScheduleReceiver::class.java).apply {
            action = ScheduleReceiver.ACTION_START_QUEUE
            putExtra("queue_id", rule.queueId)
            putExtra("wifi_only", rule.wifiOnly)
        }
        val pi = PendingIntent.getBroadcast(
            appContext,
            rule.id.hashCode(),
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        if (!rule.enabled) {
            am.cancel(pi)
            return
        }
        val cal = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, rule.startHour)
            set(Calendar.MINUTE, rule.startMinute)
            set(Calendar.SECOND, 0)
            if (timeInMillis <= System.currentTimeMillis()) {
                add(Calendar.DAY_OF_YEAR, 1)
            }
        }
        am.setInexactRepeating(
            AlarmManager.RTC_WAKEUP,
            cal.timeInMillis,
            AlarmManager.INTERVAL_DAY,
            pi
        )
    }

    fun exportBackupJson(): String = db.exportBackupJson()

    // ---- Queue Admission & Execution ----

    @Synchronized
    fun scheduleQueueDispatch() {
        val s = _settings.value
        if (s.wifiOnly && !isOnWifi()) {
            return
        }
        val currentActive = activeHandles.size
        val maxGlobal = s.maxConcurrentDownloads.coerceIn(1, 10)
        if (currentActive >= maxGlobal) return

        val queued = _downloads.value
            .filter { it.status == DownloadStatus.QUEUED && !activeHandles.containsKey(it.id) }
            .sortedBy { it.addedAt }

        var slotsLeft = maxGlobal - currentActive
        for (item in queued) {
            if (slotsLeft <= 0) break
            val q = _queues.value.firstOrNull { it.id == item.queueId }
            val qActive = _downloads.value.count { it.queueId == item.queueId && it.status.isActive }
            if (q != null && qActive >= q.maxConcurrent) continue

            startDownloadWorker(item)
            slotsLeft--
        }

        if (activeHandles.isNotEmpty()) {
            DownloadService.start(appContext)
        }
    }

    private fun startDownloadWorker(item: DownloadItem) {
        val handle = DownloadHandle(item.id, item.connections, item.speedLimitBps)
        activeHandles[item.id] = handle
        val s = _settings.value
        val qLimiter = queueLimiters.getOrPut(item.queueId) { RateLimiter(0L) }

        val callbacks = object : EngineCallbacks {
            override fun onProbed(
                finalUrl: String,
                fileName: String,
                totalSize: Long,
                mimeType: String?,
                resumable: Boolean,
                etag: String?,
                lastModified: String?,
                partFilePath: String,
                partFileOwned: Boolean
            ) {
                val cat = if (item.kind == DownloadKind.HLS) "video"
                else BuiltinCategories.classify(_categories.value, fileName)
                mutateItem(item.id) {
                    it.copy(
                        finalUrl = finalUrl,
                        fileName = fileName,
                        totalSize = totalSize,
                        mimeType = mimeType,
                        resumable = resumable,
                        etag = etag,
                        lastModified = lastModified,
                        categoryId = cat,
                        partFilePath = partFilePath,
                        partFileOwned = partFileOwned
                    )
                }
            }

            override fun onProgress(
                downloaded: Long,
                totalSize: Long,
                speedBps: Long,
                peakSpeedBps: Long,
                etaSeconds: Long,
                segments: List<SegmentState>,
                diagnostics: List<ConnectionDiag>
            ) {
                val now = System.currentTimeMillis()
                _downloads.update { list ->
                    list.map { cur ->
                        if (cur.id == item.id) {
                            cur.copy(
                                downloaded = downloaded,
                                totalSize = if (totalSize > 0) totalSize else cur.totalSize,
                                speedBps = speedBps,
                                peakSpeedBps = peakSpeedBps,
                                etaSeconds = etaSeconds,
                                segments = segments,
                                hlsCompletedSegments = if (cur.kind == DownloadKind.HLS) segments.firstOrNull()?.pos?.toInt() ?: 0 else 0,
                                hlsTotalSegments = if (cur.kind == DownloadKind.HLS) segments.firstOrNull()?.end?.toInt() ?: 0 else 0
                            )
                        } else cur
                    }
                }
                _speedHistory.update { map ->
                    val existing = map[item.id].orEmpty()
                    val next = (existing + SpeedSample(now, speedBps)).takeLast(60)
                    map + (item.id to next)
                }
                _diagnostics.update { it + (item.id to diagnostics) }

                // Checkpoint resume state to SQLite every 2 seconds (crash-safe)
                val last = lastCheckpointAt[item.id] ?: 0L
                if (now - last >= 2000L) {
                    lastCheckpointAt[item.id] = now
                    _downloads.value.firstOrNull { it.id == item.id }?.let { snap ->
                        scope.launch { db.upsertDownload(snap) }
                    }
                }
            }

            override fun onStatus(status: DownloadStatus, message: String?) {
                mutateItem(item.id) { it.copy(status = status, errorMessage = message) }
            }

            override fun onCompleted(finalPath: String, finalSize: Long, finalFileOwned: Boolean) {
                activeHandles.remove(item.id)
                val file = File(finalPath)
                mutateItem(item.id) { cur ->
                    // Prism v1.4.5 fix (PR #552): clear cookies of finished video/media downloads from DB
                    val cleanedReq = if (cur.kind == DownloadKind.HLS || cur.kind == DownloadKind.VIDEO || cur.categoryId == "video") {
                        cur.request.copy(cookies = null)
                    } else {
                        cur.request.copy(cookies = null)
                    }
                    cur.copy(
                        fileName = file.name,
                        saveDir = file.parent ?: cur.saveDir,
                        totalSize = finalSize,
                        downloaded = finalSize,
                        speedBps = 0L,
                        etaSeconds = 0L,
                        status = DownloadStatus.COMPLETED,
                        finishedAt = System.currentTimeMillis(),
                        finalFileOwned = finalFileOwned,
                        partFileOwned = false,
                        errorMessage = null,
                        request = cleanedReq
                    )
                }
                if (_settings.value.autoCheckHash) {
                    verifyHash(item.id, "SHA-256")
                }
                _downloads.value.firstOrNull { it.id == item.id }?.let { finished ->
                    if (_settings.value.showNotifications) {
                        DownloadService.notifyCompleted(appContext, finished)
                    }
                }
                scheduleQueueDispatch()
            }

            override fun onPaused(downloaded: Long, segments: List<SegmentState>) {
                activeHandles.remove(item.id)
                mutateItem(item.id) {
                    it.copy(
                        status = DownloadStatus.PAUSED,
                        downloaded = downloaded,
                        speedBps = 0L,
                        etaSeconds = -1L,
                        segments = segments.ifEmpty { it.segments }
                    )
                }
                scheduleQueueDispatch()
            }

            override fun onFailed(message: String, canRetry: Boolean, downloaded: Long, segments: List<SegmentState>) {
                activeHandles.remove(item.id)
                mutateItem(item.id) {
                    it.copy(
                        status = DownloadStatus.FAILED,
                        speedBps = 0L,
                        etaSeconds = -1L,
                        downloaded = downloaded,
                        errorMessage = message,
                        segments = segments.ifEmpty { it.segments }
                    )
                }
                if (_settings.value.showNotifications) {
                    DownloadService.notifyError(appContext, item.fileName, message)
                }
                scheduleQueueDispatch()
            }
        }

        val worker = Thread({
            if (item.kind == DownloadKind.HLS) {
                HlsDownloader.runHlsDownload(item, handle, engine.globalLimiter, callbacks)
            } else {
                engine.runDownload(
                    item = item,
                    handle = handle,
                    queueLimiter = qLimiter,
                    globalProxyType = s.proxyType,
                    globalProxyHost = s.proxyHost,
                    globalProxyPort = s.proxyPort,
                    callbacks = callbacks
                )
            }
        }, "prism-dl-${item.id.take(6)}")
        handle.thread = worker
        worker.start()
    }

    private fun mutateItem(id: String, transform: (DownloadItem) -> DownloadItem) {
        var updated: DownloadItem? = null
        _downloads.update { list ->
            list.map { cur ->
                if (cur.id == id) {
                    val next = transform(cur)
                    updated = next
                    next
                } else cur
            }
        }
        updated?.let { snap -> scope.launch { db.upsertDownload(snap) } }
    }

    fun activeCount(): Int = activeHandles.size
}
