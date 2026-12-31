package com.prism.downloadmanager.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.net.wifi.WifiManager
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import com.prism.downloadmanager.MainActivity
import com.prism.downloadmanager.PrismApp
import com.prism.downloadmanager.R
import com.prism.downloadmanager.data.DownloadItem
import com.prism.downloadmanager.util.FileActions
import com.prism.downloadmanager.util.Formatters
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.File

/**
 * Foreground Service keeping Prism's multi-connection downloads alive in background
 * with live progress, speed, ETA, and Pause All / Resume All notification controls.
 */
class DownloadService : Service() {

    private var monitorJob: Job? = null
    private var wakeLock: PowerManager.WakeLock? = null
    private var wifiLock: WifiManager.WifiLock? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        createChannels(this)
        acquireLocks()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        startForeground(FOREGROUND_ID, buildActiveNotification(emptyList()))
        startMonitoring()
        return START_STICKY
    }

    private fun startMonitoring() {
        if (monitorJob?.isActive == true) return
        val controller = PrismApp.instance.controller
        monitorJob = CoroutineScope(Dispatchers.Default).launch {
            while (isActive) {
                val active = controller.downloads.value.filter { it.status.isActive }
                if (active.isEmpty() && controller.activeCount() == 0) {
                    stopForeground(STOP_FOREGROUND_REMOVE)
                    stopSelf()
                    break
                }
                val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
                nm.notify(FOREGROUND_ID, buildActiveNotification(active))
                delay(750L)
            }
        }
    }

    private fun buildActiveNotification(active: List<DownloadItem>): Notification {
        val openIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP
        }
        val contentPi = PendingIntent.getActivity(
            this, 0, openIntent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val pauseIntent = Intent(this, DownloadActionReceiver::class.java).apply {
            action = DownloadActionReceiver.ACTION_PAUSE_ALL
        }
        val pausePi = PendingIntent.getBroadcast(
            this, 1, pauseIntent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val totalSpeed = active.sumOf { it.speedBps }
        val title = when (active.size) {
            0 -> "Preparing download…"
            1 -> active.first().fileName
            else -> "${active.size} active downloads"
        }
        val totalBytes = active.sumOf { it.totalSize.coerceAtLeast(0L) }
        val gotBytes = active.sumOf { it.downloaded.coerceAtLeast(0L) }
        val pct = if (totalBytes > 0) ((gotBytes * 100L) / totalBytes).toInt().coerceIn(0, 100) else 0
        val text = if (active.isEmpty()) {
            "Starting Prism Engine…"
        } else {
            val speedStr = Formatters.formatSpeed(totalSpeed)
            if (totalBytes > 0) "$pct% • $speedStr • ${Formatters.formatBytes(gotBytes)} / ${Formatters.formatBytes(totalBytes)}"
            else "$speedStr • ${Formatters.formatBytes(gotBytes)}"
        }

        return NotificationCompat.Builder(this, CHANNEL_ACTIVE)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle(title)
            .setContentText(text)
            .setContentIntent(contentPi)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setProgress(100, pct, totalBytes <= 0)
            .addAction(android.R.drawable.ic_media_pause, "Pause All", pausePi)
            .build()
    }

    private fun acquireLocks() {
        runCatching {
            val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
            wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "prism:download_wakelock")
                .apply { setReferenceCounted(false); acquire(6 * 60 * 60 * 1000L) }
        }
        runCatching {
            val wm = applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
            val mode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                WifiManager.WIFI_MODE_FULL_LOW_LATENCY
            } else {
                @Suppress("DEPRECATION") WifiManager.WIFI_MODE_FULL_HIGH_PERF
            }
            wifiLock = wm.createWifiLock(mode, "prism:download_wifilock")
                .apply { setReferenceCounted(false); acquire() }
        }
    }

    override fun onDestroy() {
        monitorJob?.cancel()
        runCatching { if (wakeLock?.isHeld == true) wakeLock?.release() }
        runCatching { if (wifiLock?.isHeld == true) wifiLock?.release() }
        super.onDestroy()
    }

    companion object {
        const val CHANNEL_ACTIVE = "prism_active"
        const val CHANNEL_COMPLETED = "prism_completed"
        const val CHANNEL_ERRORS = "prism_errors"
        private const val FOREGROUND_ID = 14501

        fun start(context: Context) {
            val intent = Intent(context, DownloadService::class.java)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }

        fun createChannels(context: Context) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
                nm.createNotificationChannel(
                    NotificationChannel(CHANNEL_ACTIVE, context.getString(R.string.channel_downloads), NotificationManager.IMPORTANCE_LOW)
                )
                nm.createNotificationChannel(
                    NotificationChannel(CHANNEL_COMPLETED, context.getString(R.string.channel_completed), NotificationManager.IMPORTANCE_DEFAULT)
                )
                nm.createNotificationChannel(
                    NotificationChannel(CHANNEL_ERRORS, context.getString(R.string.channel_errors), NotificationManager.IMPORTANCE_DEFAULT)
                )
            }
        }

        fun notifyCompleted(context: Context, item: DownloadItem) {
            createChannels(context)
            val file = File(item.fullFinalPath)
            val openPi = if (file.exists()) {
                val uri = FileActions.fileToUri(context, file)
                val openIntent = Intent(Intent.ACTION_VIEW).apply {
                    setDataAndType(uri, Formatters.guessMimeType(file.name, item.mimeType))
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                PendingIntent.getActivity(
                    context, item.id.hashCode(), openIntent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )
            } else null

            val notif = NotificationCompat.Builder(context, CHANNEL_COMPLETED)
                .setSmallIcon(android.R.drawable.stat_sys_download_done)
                .setContentTitle("Download complete")
                .setContentText("${item.fileName} (${Formatters.formatBytes(item.totalSize)})")
                .setAutoCancel(true)
                .apply { if (openPi != null) setContentIntent(openPi) }
                .build()

            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            nm.notify(item.id.hashCode(), notif)
        }

        fun notifyError(context: Context, fileName: String, message: String) {
            createChannels(context)
            val notif = NotificationCompat.Builder(context, CHANNEL_ERRORS)
                .setSmallIcon(android.R.drawable.stat_notify_error)
                .setContentTitle("Download failed: $fileName")
                .setContentText(message)
                .setAutoCancel(true)
                .build()

            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            nm.notify(fileName.hashCode(), notif)
        }
    }
}
