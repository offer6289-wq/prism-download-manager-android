package com.prism.downloadmanager.engine

import com.prism.downloadmanager.data.DownloadItem
import com.prism.downloadmanager.data.DownloadStatus
import com.prism.downloadmanager.data.HlsVariant
import com.prism.downloadmanager.data.RequestOptions
import com.prism.downloadmanager.data.SegmentState
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.net.URI
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * Pure-Kotlin HLS (.m3u8) stream downloader with master playlist variant selection,
 * parallel segment fetching, and AES-128-CBC decryption.
 */
object HlsDownloader {

    private data class HlsSegment(
        val index: Int,
        val url: String,
        val keyUrl: String? = null,
        val iv: ByteArray? = null
    )

    private fun client(): OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(25, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .build()

    private fun buildReq(url: String, opts: RequestOptions): Request {
        val b = Request.Builder().url(url).get()
        b.header("User-Agent", opts.userAgent?.takeIf { it.isNotBlank() } ?: "Prism/1.4.5 (Android)")
        opts.referrer?.takeIf { it.isNotBlank() }?.let { b.header("Referer", it) }
        opts.cookies?.takeIf { it.isNotBlank() }?.let { b.header("Cookie", it) }
        opts.headers.forEach { (k, v) -> if (k.isNotBlank() && v.isNotBlank()) b.header(k, v) }
        return b.build()
    }

    private fun resolveUrl(base: String, ref: String): String {
        return runCatching { URI(base).resolve(ref).toString() }.getOrDefault(ref)
    }

    /**
     * Fetches an .m3u8 playlist and returns quality variants if it's a master playlist.
     */
    fun fetchVariants(url: String, opts: RequestOptions): List<HlsVariant> {
        val http = client()
        val body = http.newCall(buildReq(url, opts)).execute().use { resp ->
            if (!resp.isSuccessful) throw IOException("Playlist HTTP ${resp.code}")
            resp.body?.string().orEmpty()
        }
        val lines = body.lines().map { it.trim() }.filter { it.isNotEmpty() }
        val variants = mutableListOf<HlsVariant>()
        var i = 0
        while (i < lines.size) {
            val line = lines[i]
            if (line.startsWith("#EXT-X-STREAM-INF:")) {
                val bw = Regex("""BANDWIDTH=(\d+)""").find(line)?.groupValues?.get(1)?.toLongOrNull() ?: 0L
                val res = Regex("""RESOLUTION=([0-9x]+)""").find(line)?.groupValues?.get(1)
                val nextUrlLine = lines.getOrNull(i + 1)
                if (nextUrlLine != null && !nextUrlLine.startsWith("#")) {
                    val label = buildString {
                        if (res != null) append(res) else append("Stream")
                        if (bw > 0) append(" • ${bw / 1000} kbps")
                    }
                    variants.add(HlsVariant(resolveUrl(url, nextUrlLine), bw, res, label))
                    i++
                }
            }
            i++
        }
        return variants.sortedByDescending { it.bandwidth }
    }

    fun runHlsDownload(
        item: DownloadItem,
        handle: DownloadHandle,
        globalLimiter: RateLimiter,
        callbacks: EngineCallbacks
    ) {
        val http = client()
        handle.activeClients.add(http)
        val saveDir = File(item.saveDir)
        if (!saveDir.exists() && !saveDir.mkdirs()) {
            callbacks.onFailed("Cannot create folder: ${item.saveDir}", false, 0L, emptyList())
            return
        }

        val tempDir = File(saveDir, ".prism_hls_${item.id}")
        if (!tempDir.exists()) tempDir.mkdirs()

        try {
            callbacks.onStatus(DownloadStatus.PROBING)
            handle.logDiag(0, "HLS", "Loading playlist ${item.url}")

            var playlistUrl = item.url
            var playlistText = http.newCall(buildReq(playlistUrl, item.request)).execute().use { resp ->
                if (!resp.isSuccessful) throw IOException("Playlist HTTP ${resp.code}")
                resp.body?.string().orEmpty()
            }

            // If master playlist, pick highest bandwidth variant automatically
            if (playlistText.contains("#EXT-X-STREAM-INF:")) {
                val variants = fetchVariants(playlistUrl, item.request)
                if (variants.isNotEmpty()) {
                    playlistUrl = variants.first().url
                    handle.logDiag(0, "HLS", "Selected variant: ${variants.first().label}")
                    playlistText = http.newCall(buildReq(playlistUrl, item.request)).execute().use { resp ->
                        if (!resp.isSuccessful) throw IOException("Variant HTTP ${resp.code}")
                        resp.body?.string().orEmpty()
                    }
                }
            }

            val segments = mutableListOf<HlsSegment>()
            var currentKeyUrl: String? = null
            var currentIv: ByteArray? = null
            var mediaSeq = 0
            var segIndex = 0

            val lines = playlistText.lines().map { it.trim() }
            for (line in lines) {
                when {
                    line.startsWith("#EXT-X-MEDIA-SEQUENCE:") -> {
                        mediaSeq = line.substringAfter(':').trim().toIntOrNull() ?: 0
                    }
                    line.startsWith("#EXT-X-KEY:") -> {
                        val method = Regex("""METHOD=([^,]+)""").find(line)?.groupValues?.get(1)
                        if (method.equals("AES-128", ignoreCase = true)) {
                            val uri = Regex("""URI="([^"]+)"""").find(line)?.groupValues?.get(1)
                            currentKeyUrl = uri?.let { resolveUrl(playlistUrl, it) }
                            val ivHex = Regex("""IV=0x([0-9a-fA-F]+)""").find(line)?.groupValues?.get(1)
                            currentIv = ivHex?.let { hexToBytes(it.padStart(32, '0')) }
                        } else {
                            currentKeyUrl = null
                            currentIv = null
                        }
                    }
                    line.isNotEmpty() && !line.startsWith("#") -> {
                        val iv = currentIv ?: seqToIv(mediaSeq + segIndex)
                        segments.add(
                            HlsSegment(
                                index = segIndex,
                                url = resolveUrl(playlistUrl, line),
                                keyUrl = currentKeyUrl,
                                iv = iv
                            )
                        )
                        segIndex++
                    }
                }
            }

            if (segments.isEmpty()) {
                callbacks.onFailed("No downloadable media segments found in HLS playlist", false, 0L, emptyList())
                return
            }

            var outName = item.fileName
            if (outName.endsWith(".m3u8", true) || outName.endsWith(".m3u", true)) {
                outName = outName.substringBeforeLast('.') + ".ts"
            } else if (!outName.contains('.')) {
                outName = "$outName.ts"
            }

            val partPath = File(saveDir, "$outName.prismpart").absolutePath
            callbacks.onProbed(
                finalUrl = playlistUrl,
                fileName = outName,
                totalSize = -1L,
                mimeType = "video/mp2t",
                resumable = true,
                etag = null,
                lastModified = null,
                partFilePath = partPath,
                partFileOwned = true
            )
            callbacks.onStatus(DownloadStatus.DOWNLOADING)
            handle.logDiag(0, "HLS", "Downloading ${segments.size} segments with ${handle.targetConnections.get()} threads")

            val keyCache = mutableMapOf<String, ByteArray>()
            val completedCount = AtomicInteger(0)
            val downloadedBytes = AtomicLong(0L)
            val peakSpeed = AtomicLong(0L)
            val workers = handle.targetConnections.get().coerceIn(1, 8)
            val pool = Executors.newFixedThreadPool(workers)

            val startTime = System.currentTimeMillis()
            var lastBytes = 0L
            var lastTime = startTime
            var firstError: String? = null

            val tasks = segments.map { seg ->
                pool.submit {
                    if (handle.isStopped()) return@submit
                    val segFile = File(tempDir, "seg_${seg.index.toString().padStart(6, '0')}.ts")
                    if (segFile.exists() && segFile.length() > 0) {
                        completedCount.incrementAndGet()
                        downloadedBytes.addAndGet(segFile.length())
                        return@submit
                    }

                    var attempt = 0
                    var saved = false
                    while (attempt < 4 && !handle.isStopped() && !saved) {
                        attempt++
                        try {
                            val raw = http.newCall(buildReq(seg.url, item.request)).execute().use { resp ->
                                if (!resp.isSuccessful) throw IOException("Segment ${seg.index} HTTP ${resp.code}")
                                resp.body?.bytes() ?: throw IOException("Empty segment ${seg.index}")
                            }
                            globalLimiter.acquire(raw.size) { handle.isStopped() }
                            val data = if (seg.keyUrl != null) {
                                val key = synchronized(keyCache) {
                                    keyCache.getOrPut(seg.keyUrl) {
                                        http.newCall(buildReq(seg.keyUrl, item.request)).execute().use { kr ->
                                            if (!kr.isSuccessful) throw IOException("Key HTTP ${kr.code}")
                                            kr.body?.bytes() ?: throw IOException("Empty AES key")
                                        }
                                    }
                                }
                                decryptAes128(raw, key, seg.iv ?: ByteArray(16))
                            } else raw

                            segFile.writeBytes(data)
                            downloadedBytes.addAndGet(data.size.toLong())
                            val done = completedCount.incrementAndGet()
                            saved = true

                            val now = System.currentTimeMillis()
                            if (now - lastTime >= 250 || done == segments.size) {
                                val dt = ((now - lastTime).coerceAtLeast(1L)) / 1000.0
                                val cur = downloadedBytes.get()
                                val spd = ((cur - lastBytes).coerceAtLeast(0L) / dt).toLong()
                                if (spd > peakSpeed.get()) peakSpeed.set(spd)
                                lastBytes = cur
                                lastTime = now
                                val segStates = listOf(
                                    SegmentState(0, 0L, done.toLong(), segments.size.toLong(), "HLS", spd)
                                )
                                callbacks.onProgress(cur, -1L, spd, peakSpeed.get(), -1L, segStates, handle.diagnostics.toList())
                            }
                        } catch (e: Exception) {
                            if (attempt >= 4) {
                                firstError = firstError ?: "Segment #${seg.index}: ${e.message}"
                                handle.logDiag(seg.index, "HLS Drop", e.message ?: "Segment error", isError = true)
                            }
                        }
                    }
                }
            }

            tasks.forEach { it.get() }
            pool.shutdown()

            if (handle.isStopped()) {
                callbacks.onPaused(downloadedBytes.get(), listOf(
                    SegmentState(0, 0L, completedCount.get().toLong(), segments.size.toLong(), "Paused", 0L)
                ))
                return
            }

            if (completedCount.get() < segments.size) {
                callbacks.onFailed(
                    firstError ?: "Downloaded ${completedCount.get()}/${segments.size} HLS segments",
                    true,
                    downloadedBytes.get(),
                    emptyList()
                )
                return
            }

            // Merge segments sequentially into final file
            val finalFile = File(saveDir, FileNameResolver.uniqueFileName(saveDir, outName))
            FileOutputStream(finalFile).use { out ->
                for (seg in segments) {
                    val f = File(tempDir, "seg_${seg.index.toString().padStart(6, '0')}.ts")
                    f.inputStream().use { it.copyTo(out) }
                }
                out.flush()
            }
            tempDir.deleteRecursively()
            handle.logDiag(0, "Complete", "Merged ${segments.size} HLS segments -> ${finalFile.name}")
            callbacks.onCompleted(finalFile.absolutePath, finalFile.length(), true)
        } catch (e: Exception) {
            if (handle.isStopped()) {
                callbacks.onPaused(item.downloaded, emptyList())
            } else {
                handle.logDiag(0, "HLS Error", e.message ?: "HLS failed", isError = true)
                callbacks.onFailed(e.message ?: "HLS download failed", true, item.downloaded, emptyList())
            }
        } finally {
            handle.activeClients.clear()
        }
    }

    private fun decryptAes128(data: ByteArray, key: ByteArray, iv: ByteArray): ByteArray {
        val cipher = Cipher.getInstance("AES/CBC/PKCS5Padding")
        cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), IvParameterSpec(iv))
        return cipher.doFinal(data)
    }

    private fun hexToBytes(hex: String): ByteArray {
        val clean = hex.lowercase()
        val result = ByteArray(clean.length / 2)
        for (i in result.indices) {
            result[i] = clean.substring(i * 2, i * 2 + 2).toInt(16).toByte()
        }
        return result
    }

    private fun seqToIv(seq: Int): ByteArray {
        val iv = ByteArray(16)
        iv[12] = ((seq ushr 24) and 0xFF).toByte()
        iv[13] = ((seq ushr 16) and 0xFF).toByte()
        iv[14] = ((seq ushr 8) and 0xFF).toByte()
        iv[15] = (seq and 0xFF).toByte()
        return iv
    }
}
