package com.prism.downloadmanager.data

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import android.os.Environment
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * Crash-safe SQLite database (WAL mode, synchronous=NORMAL) mirroring crates/prism-core/src/db.rs.
 */
class PrismDatabase(context: Context) : SQLiteOpenHelper(context, DB_NAME, null, DB_VERSION) {

    private val defaultDownloadsDir: String = run {
        val pub = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
        File(pub, "Prism").absolutePath
    }

    override fun onConfigure(db: SQLiteDatabase) {
        super.onConfigure(db)
        db.enableWriteAheadLogging()
        runCatching { db.rawQuery("PRAGMA synchronous=NORMAL", null).close() }
    }

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS downloads (
                id TEXT PRIMARY KEY,
                url TEXT NOT NULL,
                final_url TEXT,
                file_name TEXT NOT NULL,
                save_dir TEXT NOT NULL,
                total_size INTEGER NOT NULL DEFAULT -1,
                downloaded INTEGER NOT NULL DEFAULT 0,
                peak_speed INTEGER NOT NULL DEFAULT 0,
                status TEXT NOT NULL,
                kind TEXT NOT NULL,
                category_id TEXT NOT NULL,
                queue_id TEXT NOT NULL,
                mime_type TEXT,
                resumable INTEGER NOT NULL DEFAULT 0,
                connections INTEGER NOT NULL DEFAULT 8,
                speed_limit INTEGER NOT NULL DEFAULT 0,
                etag TEXT,
                last_modified TEXT,
                description TEXT,
                error_message TEXT,
                added_at INTEGER NOT NULL,
                finished_at INTEGER,
                part_file_path TEXT,
                final_file_owned INTEGER NOT NULL DEFAULT 0,
                part_file_owned INTEGER NOT NULL DEFAULT 0,
                request_json TEXT NOT NULL,
                segments_json TEXT NOT NULL,
                verified_hash TEXT,
                hash_algo TEXT,
                hash_matches INTEGER,
                hls_completed INTEGER NOT NULL DEFAULT 0,
                hls_total INTEGER NOT NULL DEFAULT 0
            )
            """.trimIndent()
        )
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS categories (
                id TEXT PRIMARY KEY,
                name TEXT NOT NULL,
                icon_key TEXT NOT NULL,
                extensions_json TEXT NOT NULL,
                custom_save_dir TEXT,
                builtin INTEGER NOT NULL DEFAULT 0,
                position INTEGER NOT NULL DEFAULT 0
            )
            """.trimIndent()
        )
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS queues (
                id TEXT PRIMARY KEY,
                name TEXT NOT NULL,
                max_concurrent INTEGER NOT NULL DEFAULT 3,
                speed_limit INTEGER NOT NULL DEFAULT 0,
                position INTEGER NOT NULL DEFAULT 0
            )
            """.trimIndent()
        )
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS schedules (
                id TEXT PRIMARY KEY,
                queue_id TEXT NOT NULL,
                json TEXT NOT NULL
            )
            """.trimIndent()
        )
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS settings (
                key TEXT PRIMARY KEY,
                value TEXT NOT NULL
            )
            """.trimIndent()
        )

        // Seed built-in categories
        BuiltinCategories.list.forEach { cat ->
            db.insertWithOnConflict("categories", null, catToValues(cat), SQLiteDatabase.CONFLICT_IGNORE)
        }
        // Seed default queues
        val defaultQueues = listOf(
            DownloadQueue("main", "Main Queue", maxConcurrent = 3, speedLimitBps = 0L, position = 0),
            DownloadQueue("media", "Media Queue", maxConcurrent = 2, speedLimitBps = 0L, position = 1),
            DownloadQueue("night", "Night Schedule", maxConcurrent = 2, speedLimitBps = 0L, position = 2)
        )
        defaultQueues.forEach { q ->
            db.insertWithOnConflict("queues", null, queueToValues(q), SQLiteDatabase.CONFLICT_IGNORE)
        }
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        onCreate(db)
    }

    // ---- Downloads ----

    fun upsertDownload(item: DownloadItem) {
        writableDatabase.insertWithOnConflict(
            "downloads",
            null,
            downloadToValues(item),
            SQLiteDatabase.CONFLICT_REPLACE
        )
    }

    fun deleteDownload(id: String) {
        writableDatabase.delete("downloads", "id = ?", arrayOf(id))
    }

    fun getAllDownloads(): List<DownloadItem> {
        val list = mutableListOf<DownloadItem>()
        readableDatabase.rawQuery("SELECT * FROM downloads ORDER BY added_at DESC", null).use { c ->
            while (c.moveToNext()) {
                val item = cursorToDownload(c)
                // Any download left in active state after process kill becomes PAUSED cleanly
                val safeItem = if (item.status.isActive) {
                    item.copy(status = DownloadStatus.PAUSED, speedBps = 0L, etaSeconds = -1L)
                } else item
                list.add(safeItem)
            }
        }
        return list
    }

    // ---- Categories ----

    fun getCategories(): List<CategoryItem> {
        val list = mutableListOf<CategoryItem>()
        readableDatabase.rawQuery("SELECT * FROM categories ORDER BY position ASC", null).use { c ->
            while (c.moveToNext()) {
                val extsJson = JSONArray(c.getString(c.getColumnIndexOrThrow("extensions_json")))
                val exts = (0 until extsJson.length()).map { extsJson.getString(it) }
                list.add(
                    CategoryItem(
                        id = c.getString(c.getColumnIndexOrThrow("id")),
                        name = c.getString(c.getColumnIndexOrThrow("name")),
                        iconKey = c.getString(c.getColumnIndexOrThrow("icon_key")),
                        extensions = exts,
                        customSaveDir = c.getString(c.getColumnIndexOrThrow("custom_save_dir")),
                        builtin = c.getInt(c.getColumnIndexOrThrow("builtin")) == 1,
                        position = c.getInt(c.getColumnIndexOrThrow("position"))
                    )
                )
            }
        }
        return list.ifEmpty { BuiltinCategories.list }
    }

    fun upsertCategory(cat: CategoryItem) {
        writableDatabase.insertWithOnConflict("categories", null, catToValues(cat), SQLiteDatabase.CONFLICT_REPLACE)
    }

    fun deleteCategory(id: String) {
        writableDatabase.delete("categories", "id = ? AND builtin = 0", arrayOf(id))
    }

    // ---- Queues ----

    fun getQueues(): List<DownloadQueue> {
        val list = mutableListOf<DownloadQueue>()
        readableDatabase.rawQuery("SELECT * FROM queues ORDER BY position ASC", null).use { c ->
            while (c.moveToNext()) {
                list.add(
                    DownloadQueue(
                        id = c.getString(c.getColumnIndexOrThrow("id")),
                        name = c.getString(c.getColumnIndexOrThrow("name")),
                        maxConcurrent = c.getInt(c.getColumnIndexOrThrow("max_concurrent")),
                        speedLimitBps = c.getLong(c.getColumnIndexOrThrow("speed_limit")),
                        position = c.getInt(c.getColumnIndexOrThrow("position"))
                    )
                )
            }
        }
        return list.ifEmpty {
            listOf(DownloadQueue("main", "Main Queue", 3, 0L, 0))
        }
    }

    fun upsertQueue(queue: DownloadQueue) {
        writableDatabase.insertWithOnConflict("queues", null, queueToValues(queue), SQLiteDatabase.CONFLICT_REPLACE)
    }

    fun deleteQueue(id: String) {
        if (id == "main") return
        writableDatabase.delete("queues", "id = ?", arrayOf(id))
    }

    // ---- Schedules ----

    fun getSchedules(): List<ScheduleRule> {
        val list = mutableListOf<ScheduleRule>()
        readableDatabase.rawQuery("SELECT * FROM schedules", null).use { c ->
            while (c.moveToNext()) {
                runCatching {
                    val obj = JSONObject(c.getString(c.getColumnIndexOrThrow("json")))
                    val daysArr = obj.optJSONArray("days") ?: JSONArray()
                    val days = (0 until daysArr.length()).map { daysArr.getInt(it) }.toSet()
                    list.add(
                        ScheduleRule(
                            id = obj.getString("id"),
                            queueId = obj.getString("queueId"),
                            enabled = obj.optBoolean("enabled", false),
                            startHour = obj.optInt("startHour", 2),
                            startMinute = obj.optInt("startMinute", 0),
                            stopEnabled = obj.optBoolean("stopEnabled", false),
                            stopHour = obj.optInt("stopHour", 6),
                            stopMinute = obj.optInt("stopMinute", 0),
                            daysOfWeek = days.ifEmpty { setOf(1, 2, 3, 4, 5, 6, 7) },
                            wifiOnly = obj.optBoolean("wifiOnly", false)
                        )
                    )
                }
            }
        }
        return list
    }

    fun upsertSchedule(rule: ScheduleRule) {
        val obj = JSONObject().apply {
            put("id", rule.id)
            put("queueId", rule.queueId)
            put("enabled", rule.enabled)
            put("startHour", rule.startHour)
            put("startMinute", rule.startMinute)
            put("stopEnabled", rule.stopEnabled)
            put("stopHour", rule.stopHour)
            put("stopMinute", rule.stopMinute)
            put("days", JSONArray(rule.daysOfWeek.sorted()))
            put("wifiOnly", rule.wifiOnly)
        }
        val cv = ContentValues().apply {
            put("id", rule.id)
            put("queue_id", rule.queueId)
            put("json", obj.toString())
        }
        writableDatabase.insertWithOnConflict("schedules", null, cv, SQLiteDatabase.CONFLICT_REPLACE)
    }

    fun deleteSchedule(id: String) {
        writableDatabase.delete("schedules", "id = ?", arrayOf(id))
    }

    // ---- Settings ----

    fun loadSettings(): AppSettings {
        val raw = readableDatabase.rawQuery("SELECT value FROM settings WHERE key = ?", arrayOf("app_settings"))
            .use { c -> if (c.moveToFirst()) c.getString(0) else null }
        if (raw.isNullOrBlank()) {
            return AppSettings(defaultSaveDir = defaultDownloadsDir)
        }
        return runCatching {
            val o = JSONObject(raw)
            AppSettings(
                themeMode = runCatching { ThemeMode.valueOf(o.optString("themeMode", "DARK")) }.getOrDefault(ThemeMode.DARK),
                accentColor = AccentColor.fromId(o.optString("accentColor", "prism")),
                defaultSaveDir = o.optString("defaultSaveDir", "").ifBlank { defaultDownloadsDir },
                useCategorySubfolders = o.optBoolean("useCategorySubfolders", true),
                defaultConnections = o.optInt("defaultConnections", 8).coerceIn(1, 32),
                maxConcurrentDownloads = o.optInt("maxConcurrentDownloads", 3).coerceIn(1, 10),
                globalSpeedLimitBps = o.optLong("globalSpeedLimitBps", 0L).coerceAtLeast(0L),
                wifiOnly = o.optBoolean("wifiOnly", false),
                clipboardMonitor = o.optBoolean("clipboardMonitor", true),
                askBeforeDownload = o.optBoolean("askBeforeDownload", true),
                autoRetryCount = o.optInt("autoRetryCount", 5).coerceIn(0, 20),
                userAgent = o.optString("userAgent", "Prism/1.4.5 (Android)").ifBlank { "Prism/1.4.5 (Android)" },
                proxyType = o.optString("proxyType", "none"),
                proxyHost = o.optString("proxyHost", ""),
                proxyPort = o.optInt("proxyPort", 0),
                showNotifications = o.optBoolean("showNotifications", true),
                autoCheckHash = o.optBoolean("autoCheckHash", false),
                compactRows = o.optBoolean("compactRows", false),
                browserBlockAds = o.optBoolean("browserBlockAds", false),
                browserDesktopMode = o.optBoolean("browserDesktopMode", false),
                sortOrder = runCatching { SortOrder.valueOf(o.optString("sortOrder", "DATE_DESC")) }.getOrDefault(SortOrder.DATE_DESC)
            )
        }.getOrDefault(AppSettings(defaultSaveDir = defaultDownloadsDir))
    }

    fun saveSettings(s: AppSettings) {
        val o = JSONObject().apply {
            put("themeMode", s.themeMode.name)
            put("accentColor", s.accentColor.id)
            put("defaultSaveDir", s.defaultSaveDir)
            put("useCategorySubfolders", s.useCategorySubfolders)
            put("defaultConnections", s.defaultConnections)
            put("maxConcurrentDownloads", s.maxConcurrentDownloads)
            put("globalSpeedLimitBps", s.globalSpeedLimitBps)
            put("wifiOnly", s.wifiOnly)
            put("clipboardMonitor", s.clipboardMonitor)
            put("askBeforeDownload", s.askBeforeDownload)
            put("autoRetryCount", s.autoRetryCount)
            put("userAgent", s.userAgent)
            put("proxyType", s.proxyType)
            put("proxyHost", s.proxyHost)
            put("proxyPort", s.proxyPort)
            put("showNotifications", s.showNotifications)
            put("autoCheckHash", s.autoCheckHash)
            put("compactRows", s.compactRows)
            put("browserBlockAds", s.browserBlockAds)
            put("browserDesktopMode", s.browserDesktopMode)
            put("sortOrder", s.sortOrder.name)
        }
        val cv = ContentValues().apply {
            put("key", "app_settings")
            put("value", o.toString())
        }
        writableDatabase.insertWithOnConflict("settings", null, cv, SQLiteDatabase.CONFLICT_REPLACE)
    }

    // ---- Serialization helpers ----

    private fun downloadToValues(item: DownloadItem): ContentValues = ContentValues().apply {
        put("id", item.id)
        put("url", item.url)
        put("final_url", item.finalUrl)
        put("file_name", item.fileName)
        put("save_dir", item.saveDir)
        put("total_size", item.totalSize)
        put("downloaded", item.downloaded)
        put("peak_speed", item.peakSpeedBps)
        put("status", item.status.name)
        put("kind", item.kind.name)
        put("category_id", item.categoryId)
        put("queue_id", item.queueId)
        put("mime_type", item.mimeType)
        put("resumable", if (item.resumable) 1 else 0)
        put("connections", item.connections)
        put("speed_limit", item.speedLimitBps)
        put("etag", item.etag)
        put("last_modified", item.lastModified)
        put("description", item.description)
        put("error_message", item.errorMessage)
        put("added_at", item.addedAt)
        put("finished_at", item.finishedAt)
        put("part_file_path", item.partFilePath)
        put("final_file_owned", if (item.finalFileOwned) 1 else 0)
        put("part_file_owned", if (item.partFileOwned) 1 else 0)
        put("request_json", encodeRequest(item.request))
        put("segments_json", encodeSegments(item.segments))
        put("verified_hash", item.verifiedHash)
        put("hash_algo", item.hashAlgo)
        put("hash_matches", item.hashMatches?.let { if (it) 1 else 0 })
        put("hls_completed", item.hlsCompletedSegments)
        put("hls_total", item.hlsTotalSegments)
    }

    private fun cursorToDownload(c: android.database.Cursor): DownloadItem {
        val hashMatchesCol = c.getColumnIndexOrThrow("hash_matches")
        val hashMatches = if (c.isNull(hashMatchesCol)) null else c.getInt(hashMatchesCol) == 1
        return DownloadItem(
            id = c.getString(c.getColumnIndexOrThrow("id")),
            url = c.getString(c.getColumnIndexOrThrow("url")),
            finalUrl = c.getString(c.getColumnIndexOrThrow("final_url")),
            fileName = c.getString(c.getColumnIndexOrThrow("file_name")),
            saveDir = c.getString(c.getColumnIndexOrThrow("save_dir")),
            totalSize = c.getLong(c.getColumnIndexOrThrow("total_size")),
            downloaded = c.getLong(c.getColumnIndexOrThrow("downloaded")),
            peakSpeedBps = c.getLong(c.getColumnIndexOrThrow("peak_speed")),
            status = runCatching { DownloadStatus.valueOf(c.getString(c.getColumnIndexOrThrow("status"))) }
                .getOrDefault(DownloadStatus.PAUSED),
            kind = runCatching { DownloadKind.valueOf(c.getString(c.getColumnIndexOrThrow("kind"))) }
                .getOrDefault(DownloadKind.HTTP),
            categoryId = c.getString(c.getColumnIndexOrThrow("category_id")),
            queueId = c.getString(c.getColumnIndexOrThrow("queue_id")),
            mimeType = c.getString(c.getColumnIndexOrThrow("mime_type")),
            resumable = c.getInt(c.getColumnIndexOrThrow("resumable")) == 1,
            connections = c.getInt(c.getColumnIndexOrThrow("connections")),
            speedLimitBps = c.getLong(c.getColumnIndexOrThrow("speed_limit")),
            etag = c.getString(c.getColumnIndexOrThrow("etag")),
            lastModified = c.getString(c.getColumnIndexOrThrow("last_modified")),
            description = c.getString(c.getColumnIndexOrThrow("description")),
            errorMessage = c.getString(c.getColumnIndexOrThrow("error_message")),
            addedAt = c.getLong(c.getColumnIndexOrThrow("added_at")),
            finishedAt = c.getColumnIndexOrThrow("finished_at").let { if (c.isNull(it)) null else c.getLong(it) },
            partFilePath = c.getString(c.getColumnIndexOrThrow("part_file_path")),
            finalFileOwned = c.getInt(c.getColumnIndexOrThrow("final_file_owned")) == 1,
            partFileOwned = c.getInt(c.getColumnIndexOrThrow("part_file_owned")) == 1,
            request = decodeRequest(c.getString(c.getColumnIndexOrThrow("request_json"))),
            segments = decodeSegments(c.getString(c.getColumnIndexOrThrow("segments_json"))),
            verifiedHash = c.getString(c.getColumnIndexOrThrow("verified_hash")),
            hashAlgo = c.getString(c.getColumnIndexOrThrow("hash_algo")),
            hashMatches = hashMatches,
            hlsCompletedSegments = c.getInt(c.getColumnIndexOrThrow("hls_completed")),
            hlsTotalSegments = c.getInt(c.getColumnIndexOrThrow("hls_total"))
        )
    }

    private fun catToValues(cat: CategoryItem): ContentValues = ContentValues().apply {
        put("id", cat.id)
        put("name", cat.name)
        put("icon_key", cat.iconKey)
        put("extensions_json", JSONArray(cat.extensions).toString())
        put("custom_save_dir", cat.customSaveDir)
        put("builtin", if (cat.builtin) 1 else 0)
        put("position", cat.position)
    }

    private fun queueToValues(q: DownloadQueue): ContentValues = ContentValues().apply {
        put("id", q.id)
        put("name", q.name)
        put("max_concurrent", q.maxConcurrent)
        put("speed_limit", q.speedLimitBps)
        put("position", q.position)
    }

    private fun encodeRequest(r: RequestOptions): String = JSONObject().apply {
        r.referrer?.let { put("referrer", it) }
        r.cookies?.let { put("cookies", it) }
        r.userAgent?.let { put("userAgent", it) }
        r.basicAuthUser?.let { put("basicAuthUser", it) }
        r.basicAuthPass?.let { put("basicAuthPass", it) }
        r.expectedHash?.let { put("expectedHash", it) }
        put("proxyType", r.proxyType)
        r.proxyHost?.let { put("proxyHost", it) }
        put("proxyPort", r.proxyPort)
        put("headers", JSONObject(r.headers))
        put("mirrors", JSONArray(r.mirrors))
    }.toString()

    private fun decodeRequest(json: String): RequestOptions = runCatching {
        val o = JSONObject(json)
        val headersObj = o.optJSONObject("headers")
        val headers = mutableMapOf<String, String>()
        headersObj?.keys()?.forEach { k -> headers[k] = headersObj.optString(k) }
        val mirrorsArr = o.optJSONArray("mirrors")
        val mirrors = if (mirrorsArr != null) (0 until mirrorsArr.length()).map { mirrorsArr.getString(it) } else emptyList()
        RequestOptions(
            referrer = o.optString("referrer").takeIf { it.isNotBlank() },
            cookies = o.optString("cookies").takeIf { it.isNotBlank() },
            userAgent = o.optString("userAgent").takeIf { it.isNotBlank() },
            headers = headers,
            basicAuthUser = o.optString("basicAuthUser").takeIf { it.isNotBlank() },
            basicAuthPass = o.optString("basicAuthPass").takeIf { it.isNotBlank() },
            mirrors = mirrors,
            expectedHash = o.optString("expectedHash").takeIf { it.isNotBlank() },
            proxyType = o.optString("proxyType", "none"),
            proxyHost = o.optString("proxyHost").takeIf { it.isNotBlank() },
            proxyPort = o.optInt("proxyPort", 0)
        )
    }.getOrDefault(RequestOptions())

    private fun encodeSegments(list: List<SegmentState>): String {
        val arr = JSONArray()
        list.forEach { s ->
            arr.put(JSONObject().apply {
                put("i", s.index)
                put("s", s.start)
                put("p", s.pos)
                put("e", s.end)
            })
        }
        return arr.toString()
    }

    private fun decodeSegments(json: String): List<SegmentState> = runCatching {
        val arr = JSONArray(json)
        (0 until arr.length()).map { idx ->
            val o = arr.getJSONObject(idx)
            SegmentState(
                index = o.optInt("i", idx),
                start = o.optLong("s", 0L),
                pos = o.optLong("p", 0L),
                end = o.optLong("e", 0L)
            )
        }
    }.getOrDefault(emptyList())

    fun exportBackupJson(): String {
        val root = JSONObject()
        val dls = JSONArray()
        getAllDownloads().forEach { d ->
            dls.put(JSONObject().apply {
                put("url", d.url)
                put("fileName", d.fileName)
                put("categoryId", d.categoryId)
                put("queueId", d.queueId)
                put("status", d.status.name)
                put("totalSize", d.totalSize)
                put("addedAt", d.addedAt)
            })
        }
        root.put("version", "1.4.5")
        root.put("downloads", dls)
        return root.toString(2)
    }

    companion object {
        private const val DB_NAME = "prism_downloads.db"
        private const val DB_VERSION = 1
    }
}
