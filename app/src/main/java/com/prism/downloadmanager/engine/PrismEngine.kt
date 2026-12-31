package com.prism.downloadmanager.engine

import com.prism.downloadmanager.data.BuiltinCategories
import com.prism.downloadmanager.data.ConnectionDiag
import com.prism.downloadmanager.data.DownloadItem
import com.prism.downloadmanager.data.DownloadStatus
import com.prism.downloadmanager.data.ProbeResult
import com.prism.downloadmanager.data.RequestOptions
import com.prism.downloadmanager.data.SegmentState
import okhttp3.Authenticator
import okhttp3.Credentials
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.Route
import java.io.File
import java.io.IOException
import java.io.InterruptedIOException
import java.io.RandomAccessFile
import java.net.InetSocketAddress
import java.net.Proxy
import java.net.SocketException
import java.net.SocketTimeoutException
import java.nio.ByteBuffer
import java.nio.channels.FileChannel
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import javax.net.ssl.SSLException
import kotlin.math.min
import kotlin.math.pow
import kotlin.random.Random

/**
 * Callback interface emitted by an active download job (~4 Hz ticks).
 */
interface EngineCallbacks {
    fun onProbed(
        finalUrl: String,
        fileName: String,
        totalSize: Long,
        mimeType: String?,
        resumable: Boolean,
        etag: String?,
        lastModified: String?,
        partFilePath: String,
        partFileOwned: Boolean
    )

    fun onProgress(
        downloaded: Long,
        totalSize: Long,
        speedBps: Long,
        peakSpeedBps: Long,
        etaSeconds: Long,
        segments: List<SegmentState>,
        diagnostics: List<ConnectionDiag>
    )

    fun onStatus(status: DownloadStatus, message: String? = null)
    fun onCompleted(finalPath: String, finalSize: Long, finalFileOwned: Boolean)
    fun onPaused(downloaded: Long, segments: List<SegmentState>)
    fun onFailed(message: String, canRetry: Boolean, downloaded: Long, segments: List<SegmentState>)
}

/**
 * Mutable segment used by Prism's IDM-style dynamic work stealing algorithm.
 * Another worker may atomically shrink [end] to steal the second half of a slow segment.
 */
internal class ActiveSegment(
    val index: Int,
    val start: Long,
    initialPos: Long,
    initialEnd: Long
) {
    val pos = AtomicLong(initialPos)
    val end = AtomicLong(initialEnd)
    @Volatile var status: String = "Connecting"
    @Volatile var speedBps: Long = 0L
    val retries = AtomicInteger(0)
    @Volatile var lastError: String? = null
    val bytesThisWindow = AtomicLong(0L)
    val assigned = AtomicBoolean(false)

    fun remaining(): Long = (end.get() - pos.get()).coerceAtLeast(0L)

    fun toSnapshot(): SegmentState = SegmentState(
        index = index,
        start = start,
        pos = pos.get(),
        end = end.get(),
        workerStatus = status,
        speedBps = speedBps,
        retries = retries.get(),
        lastError = lastError
    )
}

/**
 * Active control handle for one running download.
 */
class DownloadHandle(
    val id: String,
    initialConnections: Int,
    initialSpeedLimit: Long
) {
    internal val paused = AtomicBoolean(false)
    internal val cancelled = AtomicBoolean(false)
    internal val targetConnections = AtomicInteger(initialConnections.coerceIn(1, 32))
    internal val downloadLimiter = RateLimiter(initialSpeedLimit)
    internal val diagnostics = CopyOnWriteArrayList<ConnectionDiag>()
    internal val activeClients = CopyOnWriteArrayList<OkHttpClient>()
    @Volatile internal var overrideUrl: String? = null
    @Volatile internal var thread: Thread? = null

    fun pause() {
        paused.set(true)
        activeClients.forEach { it.dispatcher.cancelAll() }
    }

    fun cancel() {
        cancelled.set(true)
        paused.set(true)
        activeClients.forEach { it.dispatcher.cancelAll() }
    }

    fun setConnections(n: Int) {
        targetConnections.set(n.coerceIn(1, 32))
    }

    fun setSpeedLimit(bytesPerSec: Long) {
        downloadLimiter.setLimit(bytesPerSec)
    }

    fun changeUrl(newUrl: String) {
        overrideUrl = newUrl.trim()
    }

    fun isStopped(): Boolean = paused.get() || cancelled.get()

    internal fun logDiag(workerId: Int, event: String, detail: String, isError: Boolean = false) {
        diagnostics.add(
            ConnectionDiag(
                timestampMs = System.currentTimeMillis(),
                workerId = workerId,
                event = event,
                detail = detail,
                isError = isError
            )
        )
        while (diagnostics.size > 150) {
            diagnostics.removeAt(0)
        }
    }
}

/**
 * Multi-connection dynamic-segmentation download engine ported from crates/prism-engine.
 */
class PrismEngine(
    val globalLimiter: RateLimiter = RateLimiter(0L),
    @Volatile var defaultUserAgent: String = "Prism/1.4.5 (Android)",
    @Volatile var maxRetries: Int = 5
) {
    companion object {
        private const val MIN_SPLIT_BYTES = 512L * 1024L // 512 KiB
        private const val ALIGN_BYTES = 4096L            // 4 KiB
        private const val BUFFER_SIZE = 64 * 1024        // 64 KiB read buffer
        private const val MAX_REDIRECTS = 10
        private const val CONTENT_RANGE_PATTERN = """bytes\s+(\d+)-(\d+)/(\d+|\*)"""
    }

    private val contentRangeRegex = Regex(CONTENT_RANGE_PATTERN, RegexOption.IGNORE_CASE)

    fun buildClient(
        request: RequestOptions,
        globalProxyType: String = "none",
        globalProxyHost: String = "",
        globalProxyPort: Int = 0,
        followRedirects: Boolean = true
    ): OkHttpClient {
        val builder = OkHttpClient.Builder()
            .connectTimeout(25, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .writeTimeout(30, TimeUnit.SECONDS)
            .retryOnConnectionFailure(true)
            .followRedirects(followRedirects)
            .followSslRedirects(followRedirects)
            // Separate protocol pool per worker keeps distinct TCP sockets for bulk speed
            .protocols(listOf(okhttp3.Protocol.HTTP_1_1))

        val pType = if (request.proxyType != "none") request.proxyType else globalProxyType
        val pHost = if (request.proxyType != "none") request.proxyHost else globalProxyHost
        val pPort = if (request.proxyType != "none") request.proxyPort else globalProxyPort
        if (!pHost.isNullOrBlank() && pPort in 1..65535 && pType != "none") {
            val type = if (pType.equals("socks", true)) Proxy.Type.SOCKS else Proxy.Type.HTTP
            builder.proxy(Proxy(type, InetSocketAddress(pHost, pPort)))
        }

        if (!request.basicAuthUser.isNullOrBlank()) {
            val creds = Credentials.basic(request.basicAuthUser, request.basicAuthPass.orEmpty())
            builder.authenticator(object : Authenticator {
                override fun authenticate(route: Route?, response: Response): Request? {
                    if (response.request.header("Authorization") != null) return null
                    return response.request.newBuilder()
                        .header("Authorization", creds)
                        .build()
                }
            })
        }

        return builder.build()
    }

    private fun buildHttpRequest(
        url: String,
        opts: RequestOptions,
        rangeStart: Long? = null,
        rangeEndInclusive: Long? = null,
        ifRange: String? = null
    ): Request {
        val builder = Request.Builder().url(url).get()
        builder.header("User-Agent", opts.userAgent?.takeIf { it.isNotBlank() } ?: defaultUserAgent)
        builder.header("Accept", "*/*")
        builder.header("Accept-Encoding", "identity") // accurate byte offsets for range requests
        opts.referrer?.takeIf { it.isNotBlank() }?.let { builder.header("Referer", it) }
        opts.cookies?.takeIf { it.isNotBlank() }?.let { builder.header("Cookie", it) }
        opts.headers.forEach { (k, v) ->
            if (k.isNotBlank() && v.isNotBlank()) builder.header(k, v)
        }
        if (rangeStart != null) {
            val rangeValue = if (rangeEndInclusive != null && rangeEndInclusive >= rangeStart) {
                "bytes=$rangeStart-$rangeEndInclusive"
            } else {
                "bytes=$rangeStart-"
            }
            builder.header("Range", rangeValue)
            if (!ifRange.isNullOrBlank()) {
                builder.header("If-Range", ifRange)
            }
        }
        return builder.build()
    }

    fun probe(
        url: String,
        opts: RequestOptions,
        globalProxyType: String = "none",
        globalProxyHost: String = "",
        globalProxyPort: Int = 0
    ): ProbeResult {
        val client = buildClient(opts, globalProxyType, globalProxyHost, globalProxyPort)
        val req = buildHttpRequest(url, opts, rangeStart = 0L)
        client.newCall(req).execute().use { resp ->
            val code = resp.code
            if (code !in 200..299 && code != 206) {
                throw IOException("Server returned HTTP $code ${resp.message}")
            }
            val finalUrl = resp.request.url.toString()
            val contentRange = resp.header("Content-Range")
            val contentLengthHeader = resp.header("Content-Length")?.toLongOrNull() ?: -1L
            val acceptRanges = resp.header("Accept-Ranges")
            val etag = resp.header("ETag")
            val lastModified = resp.header("Last-Modified")
            val mime = resp.header("Content-Type")?.substringBefore(';')?.trim()
            val disposition = resp.header("Content-Disposition")

            var totalSize = contentLengthHeader
            var resumable = false
            if (code == 206 && contentRange != null) {
                resumable = true
                parseTotalFromContentRange(contentRange)?.let { totalSize = it }
            } else if (acceptRanges?.contains("bytes", ignoreCase = true) == true && totalSize > 0) {
                resumable = true
            }

            val fileName = FileNameResolver.resolve(finalUrl, disposition, mime)
            val isHtmlForBinary = mime?.lowercase()?.startsWith("text/html") == true &&
                BuiltinCategories.isBinaryFileName(fileName)

            return ProbeResult(
                finalUrl = finalUrl,
                fileName = fileName,
                totalSize = totalSize,
                mimeType = mime,
                resumable = resumable,
                etag = etag,
                lastModified = lastModified,
                statusCode = code,
                isHtmlForBinary = isHtmlForBinary
            )
        }
    }

    private fun parseTotalFromContentRange(header: String): Long? {
        val match = contentRangeRegex.find(header) ?: return null
        val totalStr = match.groupValues[3]
        return if (totalStr == "*") null else totalStr.toLongOrNull()
    }

    private fun classifyException(t: Throwable): String {
        return when (t) {
            is SocketTimeoutException -> "Connection timed out (${t.message ?: "no data"})"
            is SSLException -> "TLS/SSL error: ${t.message ?: t.javaClass.simpleName}"
            is SocketException -> "Socket reset/dropped: ${t.message ?: t.javaClass.simpleName}"
            is InterruptedIOException -> "I/O interrupted/cancelled"
            is IOException -> t.message ?: "Network I/O error"
            else -> t.message ?: t.javaClass.simpleName
        }
    }

    /**
     * Runs a download synchronously on the calling background thread until completed,
     * paused, cancelled, or fatally failed.
     */
    fun runDownload(
        item: DownloadItem,
        handle: DownloadHandle,
        queueLimiter: RateLimiter,
        globalProxyType: String,
        globalProxyHost: String,
        globalProxyPort: Int,
        callbacks: EngineCallbacks
    ) {
        val saveDir = File(item.saveDir)
        if (!saveDir.exists() && !saveDir.mkdirs()) {
            callbacks.onFailed("Cannot create folder: ${item.saveDir}", canRetry = false, item.downloaded, item.segments)
            return
        }

        val hasResume = item.segments.isNotEmpty() && item.totalSize > 0 && item.resumable &&
            File(item.fullPartPath).exists()

        val probeClient = buildClient(item.request, globalProxyType, globalProxyHost, globalProxyPort)
        handle.activeClients.add(probeClient)

        var targetUrl = handle.overrideUrl ?: item.finalUrl ?: item.url
        var finalUrl = targetUrl
        var totalSize = item.totalSize
        var resumable = item.resumable
        var etag = item.etag
        var lastModified = item.lastModified
        var mimeType = item.mimeType
        var resolvedName = item.fileName
        val partFile = File(item.fullPartPath)
        var partFileOwned = item.partFileOwned

        val segments = CopyOnWriteArrayList<ActiveSegment>()
        val fileWriteLock = Any()
        var raf: RandomAccessFile? = null
        var channel: FileChannel? = null

        var initialResponse: Response? = null

        try {
            callbacks.onStatus(DownloadStatus.PROBING)
            handle.logDiag(0, "Probe", "Connecting to $targetUrl")

            // Single-round-trip probe: GET Range: bytes=0- (or If-Range when resuming)
            val ifRangeValue = if (hasResume) {
                if (!etag.isNullOrBlank() && !etag.startsWith("W/")) etag
                else lastModified
            } else null

            val probeReq = buildHttpRequest(
                url = targetUrl,
                opts = item.request,
                rangeStart = 0L,
                ifRange = ifRangeValue
            )

            val resp = try {
                probeClient.newCall(probeReq).execute()
            } catch (e: Exception) {
                if (handle.isStopped()) {
                    callbacks.onPaused(item.downloaded, item.segments)
                    return
                }
                val reason = classifyException(e)
                handle.logDiag(0, "Probe Failed", reason, isError = true)
                callbacks.onFailed(reason, canRetry = true, item.downloaded, item.segments)
                return
            }

            initialResponse = resp
            val code = resp.code
            if (code == 416 && hasResume) {
                // Range not satisfiable: check if server already has file or restart
                resp.close()
                initialResponse = null
                handle.logDiag(0, "Range 416", "Restarting probe without Range header", isError = true)
                val fallbackReq = buildHttpRequest(targetUrl, item.request, rangeStart = null)
                val fbResp = probeClient.newCall(fallbackReq).execute()
                initialResponse = fbResp
            }

            val activeResp = initialResponse!!
            val activeCode = activeResp.code

            if (activeCode !in 200..299 && activeCode != 206) {
                val msg = "HTTP $activeCode ${activeResp.message}"
                handle.logDiag(0, "HTTP Error", msg, isError = true)
                activeResp.close()
                val fatal = activeCode == 404 || activeCode == 410 || activeCode == 401
                callbacks.onFailed(msg, canRetry = !fatal, item.downloaded, item.segments)
                return
            }

            finalUrl = activeResp.request.url.toString()
            mimeType = activeResp.header("Content-Type")?.substringBefore(';')?.trim() ?: mimeType
            val disposition = activeResp.header("Content-Disposition")
            val newEtag = activeResp.header("ETag")
            val newLastMod = activeResp.header("Last-Modified")
            val contentRange = activeResp.header("Content-Range")
            val contentLen = activeResp.header("Content-Length")?.toLongOrNull() ?: -1L

            if (resolvedName.isBlank() || resolvedName == "download") {
                resolvedName = FileNameResolver.resolve(finalUrl, disposition, mimeType)
            }

            var serverAllowsRange = false
            var probedSize = contentLen
            if (activeCode == 206 && contentRange != null) {
                serverAllowsRange = true
                parseTotalFromContentRange(contentRange)?.let { probedSize = it }
            }

            // Prism v1.4.5 fix: servers refusing partial requests (HTTP 200) cleanly download in one piece
            val canResumeExisting = hasResume &&
                serverAllowsRange &&
                probedSize > 0 &&
                probedSize == item.totalSize &&
                (etag.isNullOrBlank() || newEtag.isNullOrBlank() || etag == newEtag) &&
                (lastModified.isNullOrBlank() || newLastMod.isNullOrBlank() || lastModified == newLastMod)

            if (hasResume && !canResumeExisting) {
                handle.logDiag(
                    0,
                    "Validator Changed",
                    "Server file changed or refused partial range (HTTP $activeCode). Restarting from 0.",
                    isError = true
                )
            }

            resumable = serverAllowsRange && probedSize > 0
            totalSize = probedSize
            etag = newEtag
            lastModified = newLastMod

            // Keep partFile ownership tracked explicitly (v1.4.5 safe delete)
            if (!partFile.exists()) {
                partFileOwned = true
            }
            raf = RandomAccessFile(partFile, "rw")
            channel = raf.channel

            if (resumable && totalSize > 0 && canResumeExisting) {
                // Restore existing segments safely
                item.segments.forEach { s ->
                    segments.add(ActiveSegment(s.index, s.start, s.pos.coerceIn(s.start, s.end), s.end))
                }
                handle.logDiag(0, "Resume", "Resuming ${segments.size} segments (${totalSize} bytes total)")
                // Close probe stream since workers will fetch exact remaining ranges
                activeResp.close()
                initialResponse = null
            } else {
                // Fresh start
                raf.setLength(0L)
                if (totalSize > 0) {
                    val freeSpace = saveDir.usableSpace
                    if (freeSpace in 1 until totalSize) {
                        activeResp.close()
                        raf.close()
                        callbacks.onFailed(
                            "Not enough storage space (need ${totalSize / (1024 * 1024)} MB)",
                            canRetry = false,
                            0L,
                            emptyList()
                        )
                        return
                    }
                    // Pre-allocate length so positioned writes never overlap or stall
                    raf.setLength(totalSize)
                }

                if (resumable && totalSize > 0) {
                    val requested = HostLimits.effectiveLimit(finalUrl, handle.targetConnections.get())
                    val maxBySize = (totalSize / MIN_SPLIT_BYTES).toInt().coerceAtLeast(1)
                    val initialWorkers = minOf(requested, maxBySize).coerceAtLeast(1)
                    val chunkSize = ((totalSize / initialWorkers) / ALIGN_BYTES) * ALIGN_BYTES
                    val effectiveChunk = if (chunkSize < MIN_SPLIT_BYTES) totalSize else chunkSize
                    var start = 0L
                    var idx = 0
                    while (start < totalSize) {
                        val end = if (idx == initialWorkers - 1 || start + effectiveChunk >= totalSize) {
                            totalSize
                        } else {
                            start + effectiveChunk
                        }
                        segments.add(ActiveSegment(idx, start, start, end))
                        start = end
                        idx++
                    }
                    handle.logDiag(0, "Start", "HTTP 206 resumable • $totalSize bytes • ${segments.size} connection(s)")
                } else {
                    // Single-piece non-resumable download (v1.4.5 fix)
                    segments.add(ActiveSegment(0, 0L, 0L, if (totalSize > 0) totalSize else Long.MAX_VALUE))
                    handle.logDiag(
                        0,
                        "Single-piece",
                        "Server returned HTTP $activeCode without Range support — downloading in 1 connection"
                    )
                }
            }

            callbacks.onProbed(
                finalUrl = finalUrl,
                fileName = resolvedName,
                totalSize = totalSize,
                mimeType = mimeType,
                resumable = resumable,
                etag = etag,
                lastModified = lastModified,
                partFilePath = partFile.absolutePath,
                partFileOwned = partFileOwned
            )
            callbacks.onStatus(DownloadStatus.DOWNLOADING)

            val totalDownloaded = AtomicLong(segments.sumOf { (it.pos.get() - it.start).coerceAtLeast(0L) })
            val peakSpeed = AtomicLong(item.peakSpeedBps)
            val fatalError = CopyOnWriteArrayList<String>()
            val workerFailedFatal = AtomicBoolean(false)
            val activeWorkerCount = AtomicInteger(0)
            val allDone = AtomicBoolean(false)

            // Progress reporter (~4 Hz like Prism desktop)
            val progressExecutor = Executors.newSingleThreadScheduledExecutor()
            var lastTickBytes = totalDownloaded.get()
            var lastTickTime = System.currentTimeMillis()
            var smoothedSpeed = 0.0

            val progressTask = progressExecutor.scheduleAtFixedRate({
                try {
                    val now = System.currentTimeMillis()
                    val dtSec = ((now - lastTickTime).coerceAtLeast(1L)) / 1000.0
                    val curBytes = totalDownloaded.get()
                    val delta = (curBytes - lastTickBytes).coerceAtLeast(0L)
                    val instSpeed = delta / dtSec
                    smoothedSpeed = if (smoothedSpeed == 0.0) instSpeed else smoothedSpeed * 0.65 + instSpeed * 0.35
                    val speedLong = smoothedSpeed.toLong()
                    lastTickBytes = curBytes
                    lastTickTime = now

                    if (speedLong > peakSpeed.get()) peakSpeed.set(speedLong)

                    // Update per-segment speeds
                    segments.forEach { seg ->
                        val segDelta = seg.bytesThisWindow.getAndSet(0L)
                        seg.speedBps = (segDelta / dtSec).toLong()
                    }

                    val eta = if (totalSize > 0 && speedLong > 0) {
                        ((totalSize - curBytes).coerceAtLeast(0L)) / speedLong
                    } else -1L

                    callbacks.onProgress(
                        downloaded = curBytes,
                        totalSize = totalSize,
                        speedBps = speedLong,
                        peakSpeedBps = peakSpeed.get(),
                        etaSeconds = eta,
                        segments = segments.map { it.toSnapshot() },
                        diagnostics = handle.diagnostics.toList()
                    )
                } catch (_: Throwable) {
                }
            }, 250L, 250L, TimeUnit.MILLISECONDS)

            val fileChannel = channel!!

            fun writeAt(position: Long, data: ByteArray, length: Int) {
                val buf = ByteBuffer.wrap(data, 0, length)
                var offset = position
                synchronized(fileWriteLock) {
                    while (buf.hasRemaining()) {
                        offset += fileChannel.write(buf, offset)
                    }
                }
            }

            fun stealSegment(workerId: Int): ActiveSegment? {
                // First pick any unassigned incomplete segment
                segments.firstOrNull { !it.isDone() && !it.assigned.get() && it.assigned.compareAndSet(false, true) }
                    ?.let { return it }

                if (!resumable) return null

                // Work stealing: split largest remaining segment at midpoint (4 KiB aligned)
                var best: ActiveSegment? = null
                var bestRem = 0L
                for (seg in segments) {
                    val rem = seg.remaining()
                    if (rem >= MIN_SPLIT_BYTES * 2 && rem > bestRem) {
                        bestRem = rem
                        best = seg
                    }
                }
                val victim = best ?: return null
                val victimPos = victim.pos.get()
                val oldEnd = victim.end.get()
                val rawMid = victimPos + ((oldEnd - victimPos) / 2L)
                val mid = (rawMid / ALIGN_BYTES) * ALIGN_BYTES
                if (mid <= victimPos + MIN_SPLIT_BYTES || oldEnd - mid < MIN_SPLIT_BYTES) {
                    return null
                }
                if (victim.end.compareAndSet(oldEnd, mid)) {
                    val stolen = ActiveSegment(
                        index = segments.size,
                        start = mid,
                        initialPos = mid,
                        initialEnd = oldEnd
                    )
                    stolen.assigned.set(true)
                    segments.add(stolen)
                    handle.logDiag(
                        workerId,
                        "Split",
                        "Stole ${(oldEnd - mid) / 1024} KB from connection #${victim.index + 1}"
                    )
                    return stolen
                }
                return null
            }

            fun streamIntoSegment(
                workerId: Int,
                seg: ActiveSegment,
                existingResp: Response?
            ): Boolean {
                var response: Response? = existingResp
                var consecutiveFails = 0
                val buffer = ByteArray(BUFFER_SIZE)
                val workerClient = if (existingResp != null) probeClient else {
                    buildClient(item.request, globalProxyType, globalProxyHost, globalProxyPort).also {
                        handle.activeClients.add(it)
                    }
                }

                try {
                    while (!handle.isStopped() && !workerFailedFatal.get()) {
                        val curPos = seg.pos.get()
                        val curEnd = seg.end.get()
                        if (curEnd != Long.MAX_VALUE && curPos >= curEnd) {
                            seg.status = "Done"
                            seg.speedBps = 0L
                            return true
                        }

                        if (response == null) {
                            val currentTarget = handle.overrideUrl ?: finalUrl
                            seg.status = if (consecutiveFails > 0) "Retrying ($consecutiveFails)" else "Connecting"
                            val reqEnd = if (curEnd != Long.MAX_VALUE) curEnd - 1L else null
                            val req = if (resumable) {
                                buildHttpRequest(currentTarget, item.request, curPos, reqEnd, ifRange = etag ?: lastModified)
                            } else {
                                // Single-piece retry must restart from 0
                                if (curPos > 0L) {
                                    seg.pos.set(0L)
                                    totalDownloaded.set(0L)
                                    synchronized(fileWriteLock) { raf?.setLength(0L) }
                                }
                                buildHttpRequest(currentTarget, item.request, rangeStart = null)
                            }
                            try {
                                response = workerClient.newCall(req).execute()
                            } catch (e: Exception) {
                                if (handle.isStopped()) return false
                                consecutiveFails++
                                seg.retries.incrementAndGet()
                                val reason = classifyException(e)
                                seg.lastError = reason
                                handle.logDiag(workerId, "Drop", "$reason (retry $consecutiveFails/$maxRetries)", isError = true)
                                if (consecutiveFails > maxRetries) {
                                    fatalError.add("Connection #$workerId failed: $reason")
                                    return false
                                }
                                sleepBackoff(consecutiveFails, handle)
                                continue
                            }

                            val rc = response!!.code
                            if (rc == 429 || rc == 503 || (rc == 403 && workerId > 0)) {
                                val msg = "HTTP $rc from server — lowering connections"
                                handle.logDiag(workerId, "Limit", msg, isError = true)
                                HostLimits.recordLimit(currentTarget, (activeWorkerCount.get() - 1).coerceAtLeast(1))
                                response?.close()
                                response = null
                                seg.status = "Waiting"
                                seg.lastError = msg
                                // Return segment to pool so existing healthy connections can finish it
                                seg.assigned.set(false)
                                return true
                            }
                            if (rc == 404 || rc == 410 || rc == 401) {
                                val msg = "HTTP $rc ${response!!.message}"
                                handle.logDiag(workerId, "Fatal", msg, isError = true)
                                response?.close()
                                response = null
                                fatalError.add(msg)
                                workerFailedFatal.set(true)
                                return false
                            }
                            if (rc !in 200..299 && rc != 206) {
                                consecutiveFails++
                                seg.retries.incrementAndGet()
                                val msg = "HTTP $rc ${response!!.message}"
                                seg.lastError = msg
                                handle.logDiag(workerId, "HTTP Drop", msg, isError = true)
                                response?.close()
                                response = null
                                if (consecutiveFails > maxRetries) {
                                    fatalError.add(msg)
                                    return false
                                }
                                sleepBackoff(consecutiveFails, handle)
                                continue
                            }
                        }

                        // Stream body chunks into positioned file offset
                        seg.status = "Receiving"
                        val bodyStream = response?.body?.byteStream()
                        if (bodyStream == null) {
                            response?.close()
                            response = null
                            consecutiveFails++
                            handle.logDiag(workerId, "Empty Body", "Server returned empty body stream", isError = true)
                            if (consecutiveFails > maxRetries) return false
                            sleepBackoff(consecutiveFails, handle)
                            continue
                        }

                        var madeProgress = false
                        try {
                            while (!handle.isStopped() && !workerFailedFatal.get()) {
                                val currentPos = seg.pos.get()
                                val currentEnd = seg.end.get()
                                val allowedBySeg = if (currentEnd == Long.MAX_VALUE) BUFFER_SIZE.toLong()
                                else (currentEnd - currentPos).coerceAtLeast(0L)
                                if (allowedBySeg <= 0L) break

                                val toRequest = min(BUFFER_SIZE.toLong(), allowedBySeg).toInt()
                                // Apply hierarchical rate limiters: download -> queue -> global
                                val lim1 = handle.downloadLimiter.acquire(toRequest) { handle.isStopped() }
                                val lim2 = queueLimiter.acquire(lim1) { handle.isStopped() }
                                val lim3 = globalLimiter.acquire(lim2) { handle.isStopped() }
                                if (lim3 <= 0 || handle.isStopped()) break

                                val read = bodyStream.read(buffer, 0, min(lim3, allowedBySeg.toInt()))
                                if (read == -1) {
                                    // End of stream
                                    if (currentEnd == Long.MAX_VALUE) {
                                        // Unknown-length single-piece download finished cleanly!
                                        seg.end.set(seg.pos.get())
                                        totalSize = seg.pos.get()
                                    } else if (seg.pos.get() < seg.end.get()) {
                                        handle.logDiag(
                                            workerId,
                                            "Short Read",
                                            "Stream ended early at ${seg.pos.get()} / ${seg.end.get()} bytes",
                                            isError = true
                                        )
                                        throw IOException("Unexpected EOF (short read)")
                                    }
                                    break
                                }
                                if (read > 0) {
                                    // Re-check shrunk end in case another worker stole our tail
                                    val freshEnd = seg.end.get()
                                    val writeLen = if (freshEnd == Long.MAX_VALUE) read
                                    else min(read.toLong(), (freshEnd - currentPos).coerceAtLeast(0L)).toInt()
                                    if (writeLen <= 0) break

                                    writeAt(currentPos, buffer, writeLen)
                                    seg.pos.addAndGet(writeLen.toLong())
                                    seg.bytesThisWindow.addAndGet(writeLen.toLong())
                                    totalDownloaded.addAndGet(writeLen.toLong())
                                    madeProgress = true
                                    consecutiveFails = 0
                                }
                            }
                        } catch (e: Exception) {
                            if (!handle.isStopped()) {
                                if (!madeProgress) consecutiveFails++
                                seg.retries.incrementAndGet()
                                val reason = classifyException(e)
                                seg.lastError = reason
                                handle.logDiag(workerId, "Drop", "$reason", isError = true)
                                response?.close()
                                response = null
                                if (consecutiveFails > maxRetries) {
                                    fatalError.add("Connection #$workerId dropped repeatedly: $reason")
                                    return false
                                }
                                sleepBackoff(consecutiveFails, handle)
                                continue
                            }
                        } finally {
                            response?.close()
                            response = null
                        }

                        if (seg.isDone()) {
                            seg.status = "Done"
                            seg.speedBps = 0L
                            return true
                        }
                    }
                    return false
                } finally {
                    response?.close()
                }
            }

            // Spawn worker pool
            val maxWorkers = if (resumable) {
                HostLimits.effectiveLimit(finalUrl, handle.targetConnections.get()).coerceIn(1, 32)
            } else 1

            val pool = Executors.newFixedThreadPool(maxWorkers)
            val initialFirstSeg = segments.firstOrNull()?.also { it.assigned.set(true) }
            val futures = (0 until maxWorkers).map { workerIdx ->
                pool.submit {
                    activeWorkerCount.incrementAndGet()
                    try {
                        var currentSeg: ActiveSegment? = if (workerIdx == 0) initialFirstSeg else stealSegment(workerIdx)
                        var useProbeResp: Response? = if (workerIdx == 0) initialResponse else null
                        if (workerIdx == 0) initialResponse = null

                        while (!handle.isStopped() && !workerFailedFatal.get() && currentSeg != null) {
                            val ok = streamIntoSegment(workerIdx, currentSeg, useProbeResp)
                            useProbeResp = null
                            if (!ok && handle.isStopped()) break
                            currentSeg = if (ok && resumable) stealSegment(workerIdx) else null
                        }
                    } finally {
                        activeWorkerCount.decrementAndGet()
                    }
                }
            }

            // Wait for all workers to finish
            futures.forEach { it.get() }
            pool.shutdown()

            progressTask.cancel(false)
            progressExecutor.shutdownNow()

            // Flush & sync to disk before marking complete (crash-safe!)
            synchronized(fileWriteLock) {
                channel?.force(true)
                channel?.close()
                channel = null
                raf?.close()
                raf = null
            }

            if (handle.isStopped()) {
                val curBytes = totalDownloaded.get()
                callbacks.onPaused(curBytes, segments.map { it.toSnapshot() })
                return
            }

            val actuallyDone = segments.isNotEmpty() && segments.all { it.isDone() }
            if (actuallyDone && !workerFailedFatal.get()) {
                allDone.set(true)
                val finalFile = File(saveDir, FileNameResolver.uniqueFileName(saveDir, resolvedName))
                // If target name equals desired and doesn't exist, prefer exact desired name
                val exactTarget = File(saveDir, resolvedName)
                val destination = if (!exactTarget.exists() || (item.finalFileOwned && exactTarget.absolutePath == item.fullFinalPath)) {
                    exactTarget
                } else {
                    finalFile
                }

                if (destination.exists() && item.finalFileOwned) {
                    destination.delete()
                }
                val renamed = partFile.renameTo(destination)
                if (!renamed) {
                    partFile.copyTo(destination, overwrite = true)
                    partFile.delete()
                }
                val finalSize = destination.length()
                handle.logDiag(0, "Complete", "Saved ${destination.name} ($finalSize bytes)")
                callbacks.onProgress(
                    downloaded = finalSize,
                    totalSize = finalSize,
                    speedBps = 0L,
                    peakSpeedBps = peakSpeed.get(),
                    etaSeconds = 0L,
                    segments = segments.map { it.toSnapshot() },
                    diagnostics = handle.diagnostics.toList()
                )
                callbacks.onCompleted(destination.absolutePath, finalSize, finalFileOwned = true)
            } else {
                val reason = fatalError.firstOrNull() ?: "Download interrupted before completion"
                handle.logDiag(0, "Failed", reason, isError = true)
                callbacks.onFailed(
                    message = reason,
                    canRetry = true,
                    downloaded = totalDownloaded.get(),
                    segments = segments.map { it.toSnapshot() }
                )
            }
        } catch (e: Exception) {
            if (handle.isStopped()) {
                callbacks.onPaused(item.downloaded, segments.map { it.toSnapshot() })
            } else {
                val reason = classifyException(e)
                handle.logDiag(0, "Engine Error", reason, isError = true)
                callbacks.onFailed(reason, canRetry = true, item.downloaded, segments.map { it.toSnapshot() })
            }
        } finally {
            runCatching { initialResponse?.close() }
            runCatching { channel?.close() }
            runCatching { raf?.close() }
            handle.activeClients.clear()
        }
    }

    private fun ActiveSegment.isDone(): Boolean = end.get() != Long.MAX_VALUE && pos.get() >= end.get()

    private fun sleepBackoff(attempt: Int, handle: DownloadHandle) {
        val baseMs = (500.0 * 2.0.pow((attempt - 1).coerceAtMost(6))).toLong().coerceAtMost(30_000L)
        val jitter = Random.nextLong(0L, (baseMs / 4L).coerceAtLeast(1L))
        val target = baseMs + jitter
        var elapsed = 0L
        while (elapsed < target && !handle.isStopped()) {
            val step = min(200L, target - elapsed)
            try {
                Thread.sleep(step)
            } catch (_: InterruptedException) {
                return
            }
            elapsed += step
        }
    }
}
