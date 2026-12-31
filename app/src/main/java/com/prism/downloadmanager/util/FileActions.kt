package com.prism.downloadmanager.util

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.widget.Toast
import androidx.core.content.FileProvider
import com.prism.downloadmanager.data.DownloadItem
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.util.zip.ZipInputStream

data class ZipEntryPreview(
    val name: String,
    val size: Long,
    val isDirectory: Boolean
)

object FileActions {

    fun openFile(context: Context, item: DownloadItem) {
        val file = File(item.fullFinalPath)
        if (!file.exists()) {
            Toast.makeText(context, "File not found on storage", Toast.LENGTH_SHORT).show()
            return
        }
        val uri = fileToUri(context, file)
        val mime = Formatters.guessMimeType(file.name, item.mimeType)

        if (file.extension.equals("apk", true) && Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            if (!context.packageManager.canRequestPackageInstalls()) {
                val permIntent = Intent(
                    Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                    Uri.parse("package:${context.packageName}")
                ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                context.startActivity(permIntent)
                Toast.makeText(context, "Allow installing apps from Prism, then tap Open again", Toast.LENGTH_LONG).show()
                return
            }
        }

        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, mime)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        runCatching {
            context.startActivity(intent)
        }.onFailure {
            Toast.makeText(context, "No app found to open ${file.extension.uppercase()} files", Toast.LENGTH_SHORT).show()
        }
    }

    fun shareFile(context: Context, item: DownloadItem) {
        val file = File(item.fullFinalPath)
        if (!file.exists()) {
            Toast.makeText(context, "File not found", Toast.LENGTH_SHORT).show()
            return
        }
        val uri = fileToUri(context, file)
        val mime = Formatters.guessMimeType(file.name, item.mimeType)
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = mime
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(Intent.createChooser(intent, "Share ${file.name}").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    fun copyToClipboard(context: Context, label: String, text: String) {
        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        cm.setPrimaryClip(ClipData.newPlainText(label, text))
        Toast.makeText(context, "$label copied", Toast.LENGTH_SHORT).show()
    }

    fun readClipboardUrl(context: Context): String? {
        return runCatching {
            val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            if (!cm.hasPrimaryClip()) return null
            val text = cm.primaryClip?.getItemAt(0)?.coerceToText(context)?.toString()?.trim() ?: return null
            if (Formatters.isValidHttpUrl(text)) text else null
        }.getOrNull()
    }

    fun fileToUri(context: Context, file: File): Uri {
        return FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
    }

    /**
     * Peek inside a downloaded ZIP archive (adapted from Prism's ZipContents viewer).
     */
    fun listZipEntries(zipFile: File, maxEntries: Int = 200): List<ZipEntryPreview> {
        if (!zipFile.exists()) return emptyList()
        val entries = mutableListOf<ZipEntryPreview>()
        runCatching {
            ZipInputStream(FileInputStream(zipFile)).use { zis ->
                var entry = zis.nextEntry
                while (entry != null && entries.size < maxEntries) {
                    entries.add(ZipEntryPreview(entry.name, entry.size, entry.isDirectory))
                    zis.closeEntry()
                    entry = zis.nextEntry
                }
            }
        }
        return entries
    }

    /**
     * Extract a ZIP archive safely (prevents Zip-Slip path traversal).
     */
    fun extractZip(zipFile: File, targetDir: File): Int {
        if (!targetDir.exists()) targetDir.mkdirs()
        val canonicalTarget = targetDir.canonicalPath
        var extractedCount = 0
        ZipInputStream(FileInputStream(zipFile)).use { zis ->
            var entry = zis.nextEntry
            val buffer = ByteArray(16 * 1024)
            while (entry != null) {
                val outFile = File(targetDir, entry.name)
                if (!outFile.canonicalPath.startsWith(canonicalTarget + File.separator)) {
                    throw SecurityException("Blocked unsafe ZIP entry: ${entry.name}")
                }
                if (entry.isDirectory) {
                    outFile.mkdirs()
                } else {
                    outFile.parentFile?.mkdirs()
                    FileOutputStream(outFile).use { fos ->
                        while (true) {
                            val len = zis.read(buffer)
                            if (len <= 0) break
                            fos.write(buffer, 0, len)
                        }
                    }
                    extractedCount++
                }
                zis.closeEntry()
                entry = zis.nextEntry
            }
        }
        return extractedCount
    }
}
